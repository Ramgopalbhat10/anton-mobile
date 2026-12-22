package `in`.mrgb.anton.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.putJsonArray
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

/** Static config the api client reads on every call — Settings edits take effect immediately. */
data class ServerConfig(
    val baseUrl: String,
    val cfClientId: String = "",
    val cfClientSecret: String = "",
) {
    val normalized: String
        get() {
            var u = baseUrl.trim().removeSuffix("/")
            if (u.isBlank()) u = "https://code.mrgb.in"
            if (!u.startsWith("http")) u = "https://$u"
            return u
        }
}

/**
 * [cacheDir], when given, keeps an HTTP cache there: the server tags its JSON reads, so reading something unchanged
 * again is an empty 304 that the cache answers from its copy. Nothing is taken from it without asking the server.
 */
class AntonApi(cacheDir: File? = null, private val config: () -> ServerConfig) {

    val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    val http = OkHttpClient.Builder()
        .apply { cacheDir?.let { cache(Cache(it, HTTP_CACHE_BYTES)) } }
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        // Network interceptors run for every exchange, including each redirect hop.
        // Never rely on OkHttp stripping custom authentication headers on redirects.
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val c = request.tag(ServerConfig::class.java)
            val origin = c?.normalized?.toHttpUrlOrNull()
            val safe = request.newBuilder()
                .removeHeader("CF-Access-Client-Id")
                .removeHeader("CF-Access-Client-Secret")
            if (c != null && origin != null && request.url.sameOrigin(origin)) {
                c.cfClientId.trim().takeIf { it.isNotEmpty() }?.let { safe.header("CF-Access-Client-Id", it) }
                c.cfClientSecret.trim().takeIf { it.isNotEmpty() }?.let { safe.header("CF-Access-Client-Secret", it) }
            }
            chain.proceed(safe.build())
        }
        .build()

    /**
     * The event stream lives as long as the app does, but the server writes a heartbeat every 25 s, so a minute of
     * silence means the connection died without saying so: it is dropped and opened again, which reads everything
     * again. The stream is never cached.
     */
    val sseHttp = http.newBuilder().cache(null).readTimeout(SSE_SILENCE_SECONDS, TimeUnit.SECONDS).build()

    /** Snapshot credentials for this call; the per-hop origin check attaches them on the wire. */
    private fun Request.Builder.withAuth(c: ServerConfig = config()): Request.Builder =
        tag(ServerConfig::class.java, c).header("Accept", "application/json")

    fun url(path: String) = config().normalized + path

    /** An authenticated GET request for the SSE factory (auth headers live inside this class). */
    fun sseRequest(path: String): Request =
        Request.Builder().url(url(path)).withAuth().header("Accept", "text/event-stream").build()

    private suspend inline fun <reified T> get(path: String, cacheControl: CacheControl? = null): T = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(url(path)).withAuth()
                .apply { cacheControl?.let { cacheControl(it) } }
                .build()
            http.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw ApiError(res.code, text)
                json.decodeFromString<T>(text)
            }
        } catch (e: ApiError) { throw e }
        catch (e: Exception) { throw ApiError(0, "$path: ${e.message}") }
    }

    private suspend inline fun <reified T> post(path: String, bodyJson: String = "{}"): T = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(url(path)).withAuth()
                .post(bodyJson.toRequestBody("application/json".toMediaType())).build()
            http.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw ApiError(res.code, text)
                if (text.isBlank()) JsonObject(emptyMap()) as T else json.decodeFromString<T>(text)
            }
        } catch (e: ApiError) { throw e }
        catch (e: Exception) { throw ApiError(0, "$path: ${e.message}") }
    }

    /** Any JSON read, for callers that parse it themselves. */
    suspend fun getJson(path: String): kotlinx.serialization.json.JsonElement = get(path)

    suspend fun sessions() = get<SessionsResponse>("/api/mobile/sessions").sessions

    suspend fun sessionBundle(id: String) = get<SessionBundleDto>("/api/mobile/sessions/$id")

    suspend fun messages(id: String) = get<MessagesResponse>("/api/mobile/sessions/$id/messages").messages

    suspend fun spaces() = get<SpacesResponse>("/api/mobile/spaces").spaces

    suspend fun space(id: String) = get<SpaceDto>("/api/mobile/spaces/$id")

    suspend fun models() = get<ModelsResponse>("/api/models").marked()

    suspend fun projects() = get<ProjectsResponse>("/api/projects").projects

    suspend fun branches(projectId: String) = get<BranchesResponse>("/api/projects/$projectId/branches").branches

    suspend fun createSession(input: CreateSessionRequest): SessionDto {
        val body = post<JsonObject>("/api/sessions", json.encodeToString(CreateSessionRequest.serializer(), input))
        return json.decodeFromJsonElement(SessionDto.serializer(), body["session"] ?: body)
    }

    /**
     * A project's coordinator conversation, from the same public agent router the
     * web hits, flattened by [Transcript].
     */
    suspend fun spaceMessages(spaceId: String, window: ConversationWindow? = null): List<MessageDto> =
        if (window != null) runCatching { window.read(::getJson).messages }.getOrElse { e ->
            if (e is kotlinx.coroutines.CancellationException) throw e
            spaceMessages(spaceId)
        }
        else Transcript.messagesOf(get<kotlinx.serialization.json.JsonElement>("/api/agents/coordinator/$spaceId"))

    /**
     * A task's conversation as the web reads it (flue's own shape, with tool
     * call ids, errors, reply durations and its settlements); the facade's
     * trimmed copy when the agent router can't be reached.
     */
    suspend fun threadConversation(id: String, window: ConversationWindow? = null): ConversationDto {
        // Its latest turns when the screen keeps a window; the whole conversation if that read fails.
        if (window != null) {
            val read = runCatching { window.read(::getJson) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                .getOrNull()
            // An empty window is an empty conversation: only the facade's copy is left to try.
            if (read != null) return read.takeIf { it.messages.isNotEmpty() } ?: ConversationDto(messages(id))
        }
        return runCatching { Transcript.conversationOf(get<kotlinx.serialization.json.JsonElement>("/api/agents/coder/$id")) }
            .getOrNull()?.takeIf { it.messages.isNotEmpty() } ?: ConversationDto(messages(id))
    }

    /** Where the agent read each message sent while it worked, so the thread can show it there. */
    suspend fun skillInsights(days: Int = 30) = get<SkillInsightsDto>("/api/insights/skills?days=$days")

    suspend fun taskSkills(id: String) = get<TaskSkillsResponse>("/api/sessions/$id/skill-usage").skills

    suspend fun sessionJoins(id: String): List<JoinDto> = get<JoinsResponse>("/api/sessions/$id/joins").joins

    suspend fun push() = get<PushViewDto>("/api/push")

    suspend fun addPushDevice(endpoint: String, keys: `in`.mrgb.anton.push.WebPushKeys, name: String, replaces: String?) =
        post<PushViewDto>("/api/push/devices", kotlinx.serialization.json.buildJsonObject {
            put("endpoint", kotlinx.serialization.json.JsonPrimitive(endpoint))
            put("keys", JsonObject(mapOf("p256dh" to kotlinx.serialization.json.JsonPrimitive(keys.p256dh), "auth" to kotlinx.serialization.json.JsonPrimitive(keys.authSecret))))
            put("name", kotlinx.serialization.json.JsonPrimitive(name.take(100)))
            replaces?.let { put("replaces", kotlinx.serialization.json.JsonPrimitive(it)) }
        }.toString())

    /** The server names a device by the start of its endpoint's hash. */
    private fun deviceId(endpoint: String) = java.util.Base64.getUrlEncoder().withoutPadding()
        .encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(endpoint.toByteArray())).take(16)

    suspend fun removePushDevice(endpoint: String) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/push/devices/${deviceId(endpoint)}")).withAuth().delete().build()
        http.newCall(req).execute().use { if (!it.isSuccessful) throw ApiError(it.code, it.body?.string().orEmpty()) }
    }

    suspend fun testPush(endpoint: String) = post<JsonObject>("/api/push/test", """{"device":"${deviceId(endpoint)}"}""")

    suspend fun setPushFinished(on: Boolean) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/push/options")).withAuth()
            .put("""{"finished":$on}""".toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { if (!it.isSuccessful) throw ApiError(it.code, it.body?.string().orEmpty()) }
    }

    suspend fun inbox() = get<InboxDto>("/api/notifications")

    /** Marks rows read by id, by task, or all of them; answers with the Inbox as it is then. */
    suspend fun markRead(ids: List<String>? = null, sessionId: String? = null, all: Boolean = false) =
        post<InboxDto>("/api/notifications/read", kotlinx.serialization.json.buildJsonObject {
            ids?.let { list -> put("ids", kotlinx.serialization.json.JsonArray(list.map { kotlinx.serialization.json.JsonPrimitive(it) })) }
            sessionId?.let { put("sessionId", kotlinx.serialization.json.JsonPrimitive(it)) }
            if (all) put("all", kotlinx.serialization.json.JsonPrimitive(true))
        }.toString())

    /** Refused with 409 once the task no longer waits on what the row shows. */
    suspend fun answerNotice(id: String, text: String) = post<InboxDto>(
        "/api/notifications/$id/answer", JsonObject(mapOf("text" to kotlinx.serialization.json.JsonPrimitive(text))).toString(),
    )

    suspend fun approveNotice(id: String, plan: String) = post<InboxDto>(
        "/api/notifications/$id/answer",
        JsonObject(mapOf("approve" to kotlinx.serialization.json.JsonPrimitive(true), "plan" to kotlinx.serialization.json.JsonPrimitive(plan))).toString(),
    )

    suspend fun toolApprovals(id: String) = get<ToolApprovalsResponse>("/api/sessions/$id/tool-approvals").approvals

    suspend fun mailApprovals(id: String) = get<MailApprovalsResponse>("/api/sessions/$id/mail").approvals

    suspend fun decideTool(id: String, approval: String, run: Boolean) =
        post<ToolApprovalDto>("/api/sessions/$id/tool-approvals/$approval", """{"run":$run}""")

    suspend fun decideMail(id: String, approval: String, send: Boolean) =
        post<MailApprovalDto>("/api/sessions/$id/mail/$approval", """{"send":$send}""")

    /** The agent's todo list for the task — the list the web's composer pill shows. */
    suspend fun sessionTodos(id: String): List<TodoDto> = get<TodosResponse>("/api/sessions/$id/todos").list?.todos.orEmpty()

    suspend fun recap(since: String) = get<RecapResponse>("/api/recap?since=$since").events

    suspend fun pulls(id: String) = get<PullsResponse>("/api/sessions/$id/pulls").pulls

    suspend fun pull(id: String, number: Int) = get<PullDto>("/api/sessions/$id/pulls/$number")

    suspend fun pullDiff(id: String, number: Int) = parsePatch(get<ChangesResponse>("/api/sessions/$id/pulls/$number/diff").patch)

    /** Refused when the pull request's head is no longer [sha], the one shown. */
    suspend fun mergePull(id: String, number: Int, method: String, sha: String) =
        post<PullDto>("/api/sessions/$id/pulls/$number/merge", """{"method":"$method","sha":"$sha"}""")

    suspend fun findings(id: String) = get<FindingsResponse>("/api/sessions/$id/findings").findings

    /** Before a fix is asked for, so the list shows those findings as that reply's. */
    suspend fun claimFindings(id: String, numbers: List<Int>) =
        post<FindingsResponse>("/api/sessions/$id/findings/claim", """{"numbers":$numbers}""").findings

    suspend fun setFinding(id: String, number: Int, status: String): List<FindingDto> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/sessions/$id/findings/$number")).withAuth()
            .patch("""{"status":"$status"}""".toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) throw ApiError(res.code, text)
            json.decodeFromString<FindingsResponse>(text).findings
        }
    }

    /** The task's workspace diff as a unified patch — the same route the web's Changes tab reads. */
    suspend fun sessionChanges(id: String, branch: Boolean = false): ChangesResponse =
        get("/api/sessions/$id/changes" + if (branch) "?scope=branch" else "")

    /** The full session row, for what the facade trims off (its reasoning level). */
    /** Whether the task runs on Auto, which the facade's row leaves out. */
    suspend fun sessionOnAuto(id: String): Boolean = get<JsonObject>("/api/sessions/$id")["auto"] is JsonObject

    suspend fun sessionReasoning(id: String): String? =
        get<JsonObject>("/api/sessions/$id")["reasoning"].str()

    /** Library/attachment bytes. External URLs are allowed, but never receive server credentials. */
    suspend fun bytes(path: String): ByteArray = withContext(Dispatchers.IO) {
        val c = config()
        // App-relative paths must retain a configured reverse-proxy prefix (e.g. /anton).
        val root = (c.normalized + "/").toHttpUrl()
        val reference = if (path.startsWith("//")) path else path.removePrefix("/")
        val target = root.resolve(reference) ?: throw IllegalArgumentException("Invalid file URL")
        val req = Request.Builder().url(target).withAuth(c).header("Accept", "*/*").build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw ApiError(res.code, "")
            res.body?.bytes() ?: ByteArray(0)
        }
    }

    /** The web's space PATCH — here it only ever sets the coordinator's model and reasoning level. */
    suspend fun setCoordinatorModel(spaceId: String, model: String, reasoning: String? = null) =
        withContext(Dispatchers.IO) {
            val body = kotlinx.serialization.json.buildJsonObject {
                put("coordinatorModel", kotlinx.serialization.json.JsonPrimitive(model))
                put("coordinatorReasoning", reasoning?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
            }.toString()
            val req = Request.Builder().url(url("/api/spaces/$spaceId")).withAuth()
                .patch(body.toRequestBody("application/json".toMediaType())).build()
            http.newCall(req).execute().use { if (!it.isSuccessful) throw ApiError(it.code, it.body?.string().orEmpty()) }
        }

    /**
     * The flue admission body: {kind:'user', body, attachments?} — images the
     * model sees go inline as base64, as the web's sendMessage delivers them.
     */
    private fun admissionBody(text: String, images: List<PendingUpload>): String =
        kotlinx.serialization.json.buildJsonObject {
            put("kind", kotlinx.serialization.json.JsonPrimitive("user"))
            put("body", kotlinx.serialization.json.JsonPrimitive(text))
            if (images.isNotEmpty()) {
                putJsonArray("attachments") {
                    images.forEach { img ->
                        addJsonObject {
                            put("type", kotlinx.serialization.json.JsonPrimitive("image"))
                            put("data", kotlinx.serialization.json.JsonPrimitive(java.util.Base64.getEncoder().encodeToString(img.bytes)))
                            put("mimeType", kotlinx.serialization.json.JsonPrimitive(img.mime))
                            put("filename", kotlinx.serialization.json.JsonPrimitive(img.name))
                        }
                    }
                }
            }
        }.toString()

    /** Message the project's coordinator — the flue admission body, same as a task prompt. */
    suspend fun sendCoordinator(spaceId: String, text: String, images: List<PendingUpload> = emptyList()) =
        post<JsonObject>("/api/agents/coordinator/$spaceId", admissionBody(text, images))

    suspend fun sendMessage(sessionId: String, text: String, images: List<PendingUpload> = emptyList()) =
        post<JsonObject>("/api/agents/coder/$sessionId", admissionBody(text, images))

    /**
     * An incognito chat's conversation — the same agent router shape a task's
     * thread reads. Never read from or write to the app's on-disk HTTP cache.
     */
    suspend fun incognitoConversation(id: String): ConversationDto =
        Transcript.conversationOf(get<kotlinx.serialization.json.JsonElement>(
            "/api/agents/incognito/$id", CacheControl.Builder().noCache().noStore().build(),
        ))

    /** The incognito chat's model choice, primed in memory — there is no session record. */
    suspend fun chooseIncognito(id: String, model: String?, reasoning: String?) =
        post<JsonObject>("/api/incognito/$id", kotlinx.serialization.json.buildJsonObject {
            model?.let { put("model", kotlinx.serialization.json.JsonPrimitive(it)) }
            put("reasoning", reasoning?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
        }.toString())

    /** A file for an incognito message: read as text, never stored. */
    suspend fun attachIncognito(file: PendingUpload) = attach("/api/incognito/attach", file)

    suspend fun sendIncognito(id: String, text: String, images: List<PendingUpload> = emptyList()) =
        post<JsonObject>("/api/agents/incognito/$id", admissionBody(text, images))

    /** What the web's composer Stop calls for an incognito chat: aborts the reply. */
    suspend fun abortIncognito(id: String) = post<JsonObject>("/api/agents/incognito/$id/abort")

    /** Ends an incognito chat: aborts its reply and purges everything it kept in memory. */
    suspend fun closeIncognito(id: String) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/incognito/$id")).withAuth().delete().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw ApiError(res.code, res.body?.string().orEmpty())
        }
    }

    /** What the web's composer Stop calls: stops the reply, keeps the sandbox. */
    suspend fun abortSession(id: String) = post<JsonObject>("/api/agents/coder/$id/abort")

    suspend fun stopSession(id: String) = post<JsonObject>("/api/sessions/$id/stop")

    suspend fun resumeSession(id: String) = post<JsonObject>("/api/sessions/$id/resume")

    /** [reasoning] is sent only with [setReasoning]: null there means the model's default. */
    suspend fun updateSession(id: String, model: String? = null, resolved: Boolean? = null, reasoning: String? = null, setReasoning: Boolean = false, planMode: Boolean? = null): SessionDto =
        withContext(Dispatchers.IO) {
            val bodyJson = kotlinx.serialization.json.buildJsonObject {
                model?.let { put("model", kotlinx.serialization.json.JsonPrimitive(it)) }
                if (setReasoning) put("reasoning", reasoning?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
                planMode?.let { put("planMode", kotlinx.serialization.json.JsonPrimitive(it)) }
                resolved?.let { put("resolved", kotlinx.serialization.json.JsonPrimitive(it)) }
            }.toString()
            val req = Request.Builder().url(url("/api/sessions/$id")).withAuth()
                .patch(bodyJson.toRequestBody("application/json".toMediaType())).build()
            http.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw ApiError(res.code, text)
                json.decodeFromString<SessionDto>(text.ifBlank { "{}" }.let { if (it == "{}") "{\"id\":\"$id\"}" else it })
            }
        }

    private suspend fun patchSession(id: String, change: JsonObject) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/sessions/$id")).withAuth()
            .patch(change.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { if (!it.isSuccessful) throw ApiError(it.code, it.body?.string().orEmpty()) }
    }

    suspend fun editTask(id: String, title: String? = null, pinned: Boolean? = null, resolved: Boolean? = null) =
        patchSession(id, kotlinx.serialization.json.buildJsonObject {
            title?.let { put("title", kotlinx.serialization.json.JsonPrimitive(it)) }
            pinned?.let { put("pinned", kotlinx.serialization.json.JsonPrimitive(it)) }
            resolved?.let { put("resolved", kotlinx.serialization.json.JsonPrimitive(it)) }
        })

    /** Null takes the task out of its project. */
    suspend fun moveTask(id: String, spaceId: String?) =
        patchSession(id, JsonObject(mapOf("spaceId" to kotlinx.serialization.json.JsonPrimitive(spaceId))))

    suspend fun deleteSession(id: String) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url("/api/sessions/$id")).withAuth().delete().build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw ApiError(res.code, res.body?.string().orEmpty())
        }
    }

    /**
     * A picked file saved where the agent reaches it, returned with the text
     * Anton read from it — the web's attachToTask/attachToProject.
     */
    private suspend fun attach(path: String, file: PendingUpload): AttachedFileDto =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url("$path?name=${java.net.URLEncoder.encode(file.name, "UTF-8")}"))
                .withAuth()
                .post(file.bytes.toRequestBody(file.mime.ifBlank { "application/octet-stream" }.toMediaType()))
                .build()
            http.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) throw ApiError(res.code, text)
                json.decodeFromString<AttachedFileDto>(text.ifBlank { "{}" })
            }
        }

    /** Saved to the task's Library under uploads/ — a thread composer's files. */
    suspend fun attachToTask(sessionId: String, file: PendingUpload) = attach("/api/sessions/$sessionId/attachments", file)

    /** Saved to the project's Library — a coordinator message's files, which its threads can then be handed. */
    suspend fun attachToProject(spaceId: String, file: PendingUpload) = attach("/api/spaces/$spaceId/attachments", file)
}

/** A web origin includes the scheme and effective port, not just a hostname prefix. */
internal fun HttpUrl.sameOrigin(other: HttpUrl): Boolean =
    scheme == other.scheme && host == other.host && port == other.port

/** Room for the tagged reads the app asks again: lists, conversation windows, images. */
internal const val HTTP_CACHE_BYTES = 20L * 1024 * 1024
/** Over twice the server's 25 s heartbeat. */
internal const val SSE_SILENCE_SECONDS = 60L

class ApiError(val status: Int, body: String) : Exception("HTTP $status: ${body.take(160)}") {
    /** The server's own words for what went wrong, when it gave any. */
    val reason: String? = runCatching { (Json.parseToJsonElement(body) as JsonObject)["error"].str() }.getOrNull()
}
