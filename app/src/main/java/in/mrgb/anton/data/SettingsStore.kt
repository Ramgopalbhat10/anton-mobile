package `in`.mrgb.anton.data

import android.content.Context
import `in`.mrgb.anton.data.api.ServerConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.io.File
import java.nio.ByteBuffer

/**
 * Server connection + task defaults, in the app's private preferences. The Cloudflare Access service-token
 * pair lives here; the app allows no backup. (If the device is lost, rotate the token in the Zero Trust dashboard.)
 */
class SettingsStore(context: Context) {
    private data class Saved(val config: ServerConfig, val defaultModel: String?, val planFirst: Boolean)

    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val saved: MutableStateFlow<Saved>

    init {
        val old = File(context.filesDir, "datastore/anton.preferences_pb")
        if (old.exists()) {
            val edit = prefs.edit()
            runCatching { dataStoreValues(old.readBytes()) }.getOrDefault(emptyMap()).forEach { (key, value) ->
                if (value is Boolean) edit.putBoolean(key, value) else edit.putString(key, value as String)
            }
            if (edit.commit()) old.delete()
        }
        saved = MutableStateFlow(read())
    }

    private fun read() = Saved(
        ServerConfig(
            baseUrl = prefs.getString("base_url", null) ?: "https://code.mrgb.in",
            cfClientId = prefs.getString("cf_client_id", null) ?: "",
            cfClientSecret = prefs.getString("cf_client_secret", null) ?: "",
        ),
        prefs.getString("default_model", null),
        prefs.getBoolean("plan_first", true),
    )

    val config: Flow<ServerConfig> = saved.map { it.config }
    val defaultModel: Flow<String?> = saved.map { it.defaultModel }
    val planFirst: Flow<Boolean> = saved.map { it.planFirst }

    fun setServer(url: String, cfId: String, cfSecret: String) =
        edit { putString("base_url", url).putString("cf_client_id", cfId).putString("cf_client_secret", cfSecret) }

    fun setDefaultModel(v: String) = edit { putString("default_model", v) }
    fun setPlanFirst(v: Boolean) = edit { putBoolean("plan_first", v) }

    private fun edit(change: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(change).apply()
        saved.value = read()
    }
}

/**
 * The strings and booleans in a Preferences DataStore file, where the app kept its settings before: a protobuf map of
 * `{1: key, 2: {1: boolean | 5: string}}` entries.
 */
internal fun dataStoreValues(bytes: ByteArray): Map<String, Any> = buildMap {
    fields(ByteBuffer.wrap(bytes)) { _, entry ->
        var key: String? = null
        fields(entry as ByteBuffer) { field, value ->
            if (field == 1) key = (value as ByteBuffer).text()
            else fields(value as ByteBuffer) { kind, v ->
                val name = key ?: return@fields
                if (kind == 1) put(name, v != 0L) else if (kind == 5) put(name, (v as ByteBuffer).text())
            }
        }
    }
}

private fun ByteBuffer.text() = ByteArray(remaining()).also(::get).decodeToString()

private fun ByteBuffer.varint(): Long {
    var value = 0L
    var shift = 0
    while (true) {
        val byte = get().toLong()
        value = value or ((byte and 0x7f) shl shift)
        if (byte >= 0) return value
        shift += 7
    }
}

/** Each field's number with its value: a Long for a varint, its bytes for a message or string. */
private fun fields(buffer: ByteBuffer, each: (Int, Any) -> Unit) {
    while (buffer.hasRemaining()) {
        val tag = buffer.varint().toInt()
        val value: Any = when (tag and 7) {
            0 -> buffer.varint()
            1 -> buffer.getLong()
            5 -> buffer.getInt().toLong()
            else -> {
                val size = buffer.varint().toInt()
                buffer.slice().also { it.limit(size); buffer.position(buffer.position() + size) } as ByteBuffer
            }
        }
        each(tag ushr 3, value)
    }
}
