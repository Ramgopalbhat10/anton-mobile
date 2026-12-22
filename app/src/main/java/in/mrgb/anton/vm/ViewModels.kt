package `in`.mrgb.anton.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.mrgb.anton.data.AntonRepository
import `in`.mrgb.anton.data.SettingsStore
import `in`.mrgb.anton.data.api.*
import `in`.mrgb.anton.ui.screens.TasksTab
import `in`.mrgb.anton.ui.components.MessageDraft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class TasksViewModel(private val repo: AntonRepository) : ViewModel() {
    private val _sessions = MutableStateFlow<List<SessionDto>>(emptyList())
    val sessions = _sessions.asStateFlow()
    private val _tab = MutableStateFlow(TasksTab.All)
    val tab = _tab.asStateFlow()
    private val _query = MutableStateFlow("")
    val query = _query.asStateFlow()
    val error = MutableStateFlow<String?>(null)
    val loaded = MutableStateFlow(false)
    /** The skills that wrote the most of what merged in 30 days, as Home on the web shows them. */
    private val _topSkills = MutableStateFlow<List<SkillRowDto>>(emptyList())
    val topSkills = _topSkills.asStateFlow()

    init {
        refresh()
        refreshSkills()
        viewModelScope.launch { repo.changes.collect { e -> if (e.name == "skill-insights") refreshSkills() } }
        // SSE invalidation: a `sessions` change, or a task's state, PR or settlement changing, refetches the list.
        // Poll on top so a dead stream can't leave the app stale; slowly while the stream is up.
        viewModelScope.launch {
            repo.changes.collect { e -> if (e.name == "sessions" || (e.name == "task" && e.what in LIST_WHATS)) refresh() }
        }
        viewModelScope.launch {
            while (true) { kotlinx.coroutines.delay(if (repo.live.value) SAFETY_NET_MS else 15_000); refresh() }
        }
    }

    fun refresh() = viewModelScope.launch {
        runCatching { repo.sessions() }
            .onSuccess { _sessions.value = it; loaded.value = true; error.value = null }
            .onFailure { error.value = it.message }
    }

    fun refreshSkills() = viewModelScope.launch {
        runCatching { repo.skillInsights() }.onSuccess { r -> _topSkills.value = r.skills.filter { it.mergedPrs > 0 }.take(5) }
    }

    fun setTab(t: TasksTab) { _tab.value = t }
    fun setQuery(q: String) { _query.value = q }
}

class ThreadViewModel(private val repo: AntonRepository, private val sessionId: String) : ViewModel() {
    private val _bundle = MutableStateFlow<SessionBundleDto?>(null)
    val bundle = _bundle.asStateFlow()
    private val _messages = MutableStateFlow<List<MessageDto>>(emptyList())
    val messages = _messages.asStateFlow()
    private val _settlements = MutableStateFlow<List<SettlementDto>>(emptyList())
    val settlements = _settlements.asStateFlow()
    private val _joins = MutableStateFlow<List<JoinDto>>(emptyList())
    val joins = _joins.asStateFlow()
    private val _diffs = MutableStateFlow<List<`in`.mrgb.anton.data.api.FileDiff>>(emptyList())
    val diffs = _diffs.asStateFlow()
    private val _todos = MutableStateFlow<List<TodoDto>>(emptyList())
    val todos = _todos.asStateFlow()
    private val _skills = MutableStateFlow<List<TaskSkillDto>>(emptyList())
    /** The skills the task asked for or activated, shown under its pull request. */
    val skills = _skills.asStateFlow()
    private val _models = MutableStateFlow<List<ModelDto>>(emptyList())
    val models = _models.asStateFlow()
    val draft = MessageDraft(viewModelScope)
    val error = MutableStateFlow<String?>(null)
    /** The task's reasoning level, which the facade's session row leaves out. */
    val reasoning = MutableStateFlow<String?>(null)
    /** The task runs on Auto: its row's model is the writer Auto chose. */
    val onAuto = MutableStateFlow(false)
    /** Its latest turns, and the earlier ones read as you scroll up. */
    private val window = ConversationWindow("/api/agents/coder/$sessionId")
    val older = window.older
    /** One read of the conversation at a time, so an earlier read never lands over a page read after it. */
    private val conversationLock = Mutex()
    private val bundleReads = LatestRead()
    private val joinReads = LatestRead()
    private val diffReads = LatestRead()
    private val todoReads = LatestRead()
    private val skillReads = LatestRead()
    private val _desk = MutableStateFlow(`in`.mrgb.anton.ui.components.ApprovalDesk(decide = ::decide))
    /** The connector calls and emails this task asks you to run or send. */
    val desk = _desk.asStateFlow()

    init {
        refresh()
        refreshTodos()
        refreshSkills()
        refreshApprovals()
        viewModelScope.launch { runCatching { repo.api.sessionReasoning(sessionId) }.onSuccess { reasoning.value = it } }
        viewModelScope.launch { runCatching { repo.api.sessionOnAuto(sessionId) }.onSuccess { onAuto.value = it } }
        // The composer chip names the model from the catalog, so load it up front.
        loadModels()
        viewModelScope.launch {
            repo.changes.collect { e ->
                if (e.name.startsWith("task") && (e.id == sessionId || e.data?.contains(sessionId) == true)) {
                    // Its files changed (each write while it works): only the diff can have moved. Likewise its todo list.
                    when (e.what) {
                        "files" -> refreshDiffs()
                        "todos" -> refreshTodos()
                        "skills" -> refreshSkills()
                        "approvals", "mail" -> refreshApprovals()
                        else -> refresh(diffs = e.what == null || e.what == "state")
                    }
                }
                if (e.name == "sessions") {
                    refresh(diffs = false)
                    refreshTodos()
                    refreshApprovals()
                }
            }
        }
        // The reply is read as it is written while the agent works; SSE can also drop silently behind proxies.
        // While the stream is up and the agent is idle, every change arrives as an event, so this is a slow safety net.
        viewModelScope.launch {
            while (true) {
                val live = repo.live.value
                kotlinx.coroutines.delay(if (live && _bundle.value?.session?.working != true) SAFETY_NET_MS else 4_000)
                // A stream that is up sends `files` for every change to the diff, and `todos` for every new list.
                refresh(diffs = !repo.live.value)
                if (!repo.live.value) { refreshTodos(); refreshSkills(); refreshApprovals() }
            }
        }
    }

    /** Reads the page of turns before the earliest one shown. */
    fun loadOlder() = viewModelScope.launch {
        conversationLock.withLock {
            window.loadOlder(repo.api::getJson)?.let { _messages.value = it.messages; _settlements.value = it.settlements }
        }
    }

    private fun refreshDiffs() = viewModelScope.launch {
        val read = diffReads.begin()
        runCatching { repo.sessionDiffs(sessionId) }.onSuccess { diffReads.land(read) { _diffs.value = it } }
    }

    private fun refreshTodos() = viewModelScope.launch {
        val read = todoReads.begin()
        runCatching { repo.todos(sessionId) }.onSuccess { todoReads.land(read) { _todos.value = it } }
    }

    private fun refreshSkills() = viewModelScope.launch {
        val read = skillReads.begin()
        runCatching { repo.taskSkills(sessionId) }.onSuccess { skillReads.land(read) { _skills.value = it } }
    }

    fun refresh(diffs: Boolean = true) = viewModelScope.launch {
        val read = bundleReads.begin()
        runCatching { repo.session(sessionId) }.onSuccess { bundleReads.land(read) { _bundle.value = it } }.onFailure { error.value = it.message }
        conversationLock.withLock {
            runCatching { repo.conversation(sessionId, window) }.onSuccess { _messages.value = it.messages; _settlements.value = it.settlements }
        }
        // Only a message that joined another reply, or one sent while the agent works, can need moving.
        val joined = _settlements.value.any { it.answeredBySubmissionId != null && it.answeredBySubmissionId != it.submissionId }
        val joinRead = joinReads.begin()
        if (joined || _bundle.value?.session?.working == true) runCatching { repo.joins(sessionId) }.onSuccess { joinReads.land(joinRead) { _joins.value = it } }
        else joinReads.land(joinRead) { _joins.value = emptyList() }
        if (diffs) {
            val diffRead = diffReads.begin()
            runCatching { repo.sessionDiffs(sessionId) }.onSuccess { diffReads.land(diffRead) { _diffs.value = it } }
        }
    }

    fun loadModels() = viewModelScope.launch {
        if (_models.value.isNotEmpty()) return@launch
        runCatching { repo.models() }.onSuccess { r -> _models.value = r.models }
    }

    fun send(text: String, outgoing: OutgoingDraft = OutgoingDraft()) = submit(text, outgoing, consumeDraft = true)
    fun answer(text: String) = submit(text, OutgoingDraft(), consumeDraft = false)

    private fun submit(text: String, outgoing: OutgoingDraft, consumeDraft: Boolean) = viewModelScope.launch {
        if (draft.deliver(text, outgoing, consumeDraft) { body, files -> repo.send(sessionId, body, files, draft.uploads) }) refresh()
    }

    fun refreshApprovals() = viewModelScope.launch {
        runCatching { repo.api.toolApprovals(sessionId) }.onSuccess { list -> _desk.update { it.copy(tools = list) } }
        runCatching { repo.api.mailApprovals(sessionId) }.onSuccess { list -> _desk.update { it.copy(mails = list) } }
    }

    private fun decide(id: String, yes: Boolean) {
        if (id in _desk.value.busy) return
        _desk.update { it.copy(busy = it.busy + id, errors = it.errors - id) }
        viewModelScope.launch {
            try {
                if (id.startsWith("mail_")) repo.api.decideMail(sessionId, id, yes) else repo.api.decideTool(sessionId, id, yes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _desk.update { it.copy(errors = it.errors + (id to "Couldn't send your answer. Try again.")) }
            }
            refreshApprovals().join()
            _desk.update { it.copy(busy = it.busy - id) }
        }
    }

    data class Approval(val sending: Boolean = false, val error: String? = null)
    /** Set from the press until the agent has the approval: leaving plan mode clears the server's plan, so a failed send is retried from here. */
    private val _approval = MutableStateFlow<Approval?>(null)
    val approval = _approval.asStateFlow()
    private var leftPlanMode = false

    /** Plan mode goes off first, so the agent has its full tools for the message that follows. */
    fun approvePlan() = viewModelScope.launch {
        if (_approval.value?.sending == true) return@launch
        _approval.value = Approval(sending = true)
        try {
            if (!leftPlanMode) { repo.leavePlanMode(sessionId); leftPlanMode = true }
            repo.send(sessionId, PLAN_APPROVED)
            leftPlanMode = false
            _approval.value = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _approval.value = Approval(error = "Couldn't approve the plan. Try again.")
        }
        refresh()
    }

    fun abort() = viewModelScope.launch {
        runCatching { repo.abort(sessionId) }.onFailure { error.value = it.message }
        refresh()
    }

    fun stop() = viewModelScope.launch {
        runCatching { repo.stop(sessionId) }.onFailure { error.value = it.message }
        refresh()
    }

    fun setModel(model: String, level: String?) = viewModelScope.launch {
        reasoning.value = level
        runCatching { repo.setModel(sessionId, model, level) }
            .onSuccess { onAuto.value = model == AUTO_MODEL; _bundle.value = _bundle.value?.copy(session = it); reasoning.value = it.reasoning ?: level }
            .onFailure { error.value = it.message }
    }
}

/**
 * A throwaway chat: no session record exists anywhere, so there are no SSE
 * events to ride — the transcript is polled while the screen is open, like
 * the thread's fallback. Leaving ends it: the first admitted message is what
 * makes there be anything to delete.
 */
class IncognitoViewModel(private val repo: AntonRepository, private val id: String) : ViewModel() {
    private val _messages = MutableStateFlow<List<MessageDto>>(emptyList())
    val messages = _messages.asStateFlow()
    private val _settlements = MutableStateFlow<List<SettlementDto>>(emptyList())
    val settlements = _settlements.asStateFlow()
    private val _models = MutableStateFlow<List<ModelDto>>(emptyList())
    val models = _models.asStateFlow()
    val draft = MessageDraft(viewModelScope)
    /** The pick the composer shows; primed with each send, so changes cost nothing until then. */
    val model = MutableStateFlow<String?>(null)
    val reasoning = MutableStateFlow<String?>(null)
    val error = MutableStateFlow<String?>(null)

    /** A delete that must outlive this VM: navigation and process teardown both land here. */
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var closed = false
    private val reads = LatestRead()

    init {
        refresh()
        loadModels()
        pollJob = viewModelScope.launch {
            while (true) { delay(2_000); refresh() }
        }
    }

    fun refresh() = viewModelScope.launch {
        val read = reads.begin()
        runCatching { repo.incognitoConversation(id) }
            .onSuccess { reads.land(read) { _messages.value = it.messages; _settlements.value = it.settlements } }
    }

    fun loadModels() = viewModelScope.launch {
        if (_models.value.isNotEmpty()) return@launch
        runCatching { repo.models() }.onSuccess { r ->
            _models.value = r.models
            if (model.value == null) model.value = r.default.takeUnless { it == AUTO_MODEL } ?: r.auto?.everyday
        }
    }

    fun setModel(model: String, level: String?) {
        this.model.value = model
        reasoning.value = level
    }

    fun send(text: String, outgoing: OutgoingDraft = OutgoingDraft()) = submit(text, outgoing, consumeDraft = true)
    fun answer(text: String) = submit(text, OutgoingDraft(), consumeDraft = false)

    private fun submit(text: String, outgoing: OutgoingDraft, consumeDraft: Boolean) = viewModelScope.launch {
        draft.deliver(text, outgoing, consumeDraft) { body, files ->
            repo.sendIncognito(id, body, files, model.value, reasoning.value)
        }
        refresh()
    }

    fun stop() = viewModelScope.launch {
        runCatching { repo.abortIncognito(id) }.onFailure { error.value = it.message }
        refresh()
    }

    /**
     * Back, tab switch or the app closing all land here. This screen only exists
     * because a message was already admitted, so there is always something to
     * purge; the server treats a delete of nothing as a no-op anyway.
     */
    fun close() {
        if (closed) return
        closed = true
        pollJob?.cancel()
        cleanup.launch { runCatching { repo.closeIncognito(id) } }
    }

    override fun onCleared() {
        close()
    }
}

class ProjectsViewModel(private val repo: AntonRepository) : ViewModel() {
    private val _spaces = MutableStateFlow<List<SpaceDto>>(emptyList())
    val spaces = _spaces.asStateFlow()
    private val _detail = MutableStateFlow<SpaceDto?>(null)
    val detail = _detail.asStateFlow()
    private val _threads = MutableStateFlow<List<SessionDto>>(emptyList())
    val threads = _threads.asStateFlow()
    val error = MutableStateFlow<String?>(null)
    val threadsLoaded = MutableStateFlow(false)
    val cardActions = MutableStateFlow<Map<String, ThreadCardAction>>(emptyMap())
    private var activeSpace: String? = null
    private var watching: Job? = null
    private var reloads: Channel<Unit>? = null
    private val transcriptLock = Mutex()
    private var transcriptChangedAt = 0L
    /** The open project's coordinator conversation: its latest turns, and earlier ones read as you scroll up. */
    private var coordinatorWindow: ConversationWindow? = null
    val coordinatorOlder = MutableStateFlow(ConversationWindow.Older())
    private var olderWatch: Job? = null

    private val spaceReads = LatestRead()

    init { refresh() }

    fun refresh() = viewModelScope.launch {
        val read = spaceReads.begin()
        runCatching { repo.spaces() }
            .onSuccess { spaceReads.land(read) { _spaces.value = it; error.value = null } }
            .onFailure { error.value = it.message }
    }

    val coordinatorMessages = MutableStateFlow<List<MessageDto>>(emptyList())
    val coordinatorModel = MutableStateFlow<String?>(null)
    val coordinatorReasoning = MutableStateFlow<String?>(null)
    val models = MutableStateFlow<List<ModelDto>>(emptyList())
    private val coordinatorDrafts = mutableMapOf<String, MessageDraft>()
    fun coordinatorDraft(spaceId: String) = coordinatorDrafts.getOrPut(spaceId) { MessageDraft(viewModelScope) }

    fun loadModels() = viewModelScope.launch {
        if (models.value.isNotEmpty()) return@launch
        runCatching { repo.models() }.onSuccess { models.value = it.models }
    }

    fun setCoordinatorModel(spaceId: String, model: String, reasoning: String?) = viewModelScope.launch {
        coordinatorModel.value = model
        coordinatorReasoning.value = reasoning
        runCatching { repo.api.setCoordinatorModel(spaceId, model, reasoning) }
    }

    /**
     * Keeps the open project fresh while its screen is started; the caller cancels
     * the job when the screen stops. A new watch cancels the old one, so a late
     * response from another project can never land.
     */
    fun watch(id: String): Job {
        watching?.cancel()
        if (activeSpace != id) {
            activeSpace = id
            _detail.value = null
            _threads.value = emptyList()
            threadsLoaded.value = false
            coordinatorMessages.value = emptyList()
            olderWatch?.cancel()
            coordinatorWindow = ConversationWindow("/api/agents/coordinator/$id").also { w ->
                olderWatch = viewModelScope.launch { w.older.collect { coordinatorOlder.value = it } }
            }
            coordinatorModel.value = null
            coordinatorReasoning.value = null
        }
        cardActions.value = emptyMap()
        return viewModelScope.launch {
            loadModels()
            val signals = Channel<Unit>(Channel.CONFLATED).also { reloads = it }
            launch {
                repo.changes.collect { e ->
                    if (e.name == "sessions" || e.name == "spaces" ||
                        (e.name == "space" && (e.id == null || e.id == id)) ||
                        (e.name == "task" && (e.id == null || _threads.value.any { it.id == e.id }))) signals.trySend(Unit)
                }
            }
            // The event stream doesn't carry the coordinator's reply as it's written, so poll
            // just its transcript while a reply is in flight. A full reload every 16s covers
            // an event stream that dropped without telling us; every minute or so while it is up.
            launch {
                var tick = 0
                while (true) {
                    delay(2_000)
                    if (++tick % (if (repo.live.value) 32 else 8) == 0) signals.trySend(Unit)
                    else if (coordinatorReplying()) quietly { loadTranscript(id) }
                }
            }
            signals.trySend(Unit)
            for (ignored in signals) loadProject(id)
        }.also { watching = it }
    }

    /** A reply is in flight: yours has no answer yet, or the last answer has no usage stamped. Give up after a quiet minute. */
    private fun coordinatorReplying(): Boolean {
        val last = coordinatorMessages.value.lastOrNull()
        val open = last == null || last.role == "user" || !last.hasUsage
        return open && System.currentTimeMillis() - transcriptChangedAt < 60_000
    }

    private suspend fun loadTranscript(id: String) = transcriptLock.withLock {
        val messages = repo.api.spaceMessages(id, coordinatorWindow.takeIf { activeSpace == id })
        if (activeSpace == id && messages != coordinatorMessages.value) {
            coordinatorMessages.value = messages
            transcriptChangedAt = System.currentTimeMillis()
        }
    }

    private suspend fun loadProject(id: String) {
        var failed = false
        suspend fun read(load: suspend () -> Unit) {
            if (!quietly(load)) failed = true
        }
        read { repo.space(id).let { if (activeSpace == id) { _detail.value = it; coordinatorModel.value = it.coordinatorModel; coordinatorReasoning.value = it.coordinatorReasoning } } }
        read { repo.sessions().let { if (activeSpace == id) { _threads.value = it.filter { row -> row.spaceId == id }; threadsLoaded.value = true } } }
        read { loadTranscript(id) }
        if (!failed) error.value = null
    }

    /** Runs a load, keeping the last good data and showing the error if it fails. */
    private suspend fun quietly(load: suspend () -> Unit): Boolean = try {
        load()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        error.value = e.message
        false
    }

    /** Reads the page of the coordinator's turns before the earliest one shown. */
    fun loadOlderCoordinator(id: String) = viewModelScope.launch {
        val window = coordinatorWindow.takeIf { activeSpace == id } ?: return@launch
        transcriptLock.withLock {
            val conversation = window.loadOlder(repo.api::getJson) ?: return@withLock
            if (activeSpace == id && coordinatorWindow === window) coordinatorMessages.value = conversation.messages
        }
    }

    fun stopCoordinatorThread(threadId: String) = viewModelScope.launch {
        val thread = _threads.value.firstOrNull { it.id == threadId } ?: return@launch
        if (thread.threadState != "working" && !thread.working) return@launch
        if (cardActions.value[threadId]?.pending == true) return@launch
        cardActions.update { it + (threadId to ThreadCardAction(pending = true)) }
        try {
            repo.abort(threadId)
            cardActions.update { it + (threadId to ThreadCardAction()) }
            reloads?.trySend(Unit)
        } catch (e: CancellationException) {
            cardActions.update { it - threadId }
            throw e
        } catch (e: Exception) {
            cardActions.update { it + (threadId to ThreadCardAction(error = "Couldn't stop replying. Try again.")) }
        }
    }

    fun refreshCoordinator(id: String) = viewModelScope.launch {
        if (activeSpace != id) return@launch
        transcriptChangedAt = System.currentTimeMillis() // A send just went in: poll for its reply.
        reloads?.trySend(Unit)
    }

    fun sendCoordinator(id: String, text: String, outgoing: OutgoingDraft = OutgoingDraft()) = submitCoordinator(id, text, outgoing, consumeDraft = true)
    fun answerCoordinator(id: String, text: String) = submitCoordinator(id, text, OutgoingDraft(), consumeDraft = false)

    private fun submitCoordinator(id: String, text: String, outgoing: OutgoingDraft, consumeDraft: Boolean) = viewModelScope.launch {
        val draft = coordinatorDraft(id)
        if (draft.deliver(text, outgoing, consumeDraft) { body, files -> repo.sendCoordinator(id, body, files, draft.uploads) }) refreshCoordinator(id)
    }
}

class SettingsViewModel(private val store: SettingsStore, private val repo: AntonRepository, private val push: `in`.mrgb.anton.push.Push) : ViewModel() {
    val pushState = push.state
    /** Whether finished tasks notify too: one choice for every device, kept on the server. Null until read. */
    val pushFinished = MutableStateFlow<Boolean?>(null)
    val pushNote = MutableStateFlow<String?>(null)

    fun loadPush() = viewModelScope.launch { runCatching { repo.api.push() }.onSuccess { pushFinished.value = it.finished } }

    fun turnPushOn(distributor: String) = pushing("Couldn't turn notifications on. Try again.") { push.turnOn(distributor) }
    fun turnPushOff() = pushing("Couldn't turn notifications off. Try again.") { push.turnOff() }
    fun testPush() = pushing("Couldn't send the test. Try again.") { push.sendTest(); pushNote.value = "Test sent. It should arrive in a few seconds." }
    fun setPushFinished(on: Boolean) = pushing("Couldn't save that. Try again.") { repo.api.setPushFinished(on); pushFinished.value = on }

    private fun pushing(failed: String, run: suspend () -> Unit) = viewModelScope.launch {
        pushNote.value = null
        try { run() } catch (e: CancellationException) { throw e } catch (e: Exception) { pushNote.value = failed }
    }

    val models = MutableStateFlow<List<ModelDto>>(emptyList())

    fun loadModels() = viewModelScope.launch {
        if (models.value.isEmpty()) runCatching { repo.models() }.onSuccess { models.value = it.models }
    }

    fun setDefaultModel(id: String) = viewModelScope.launch { store.setDefaultModel(id) }

    val config = store.config.stateIn(viewModelScope, SharingStarted.Eagerly, ServerConfig(""))
    val planFirst = store.planFirst.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val defaultModel = store.defaultModel.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setServer(url: String, id: String, secret: String) = viewModelScope.launch { store.setServer(url, id, secret) }
    fun setPlanFirst(v: Boolean) = viewModelScope.launch { store.setPlanFirst(v) }
}

class NewTaskViewModel(private val repo: AntonRepository, private val store: SettingsStore) : ViewModel() {
    val repos = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val branches = MutableStateFlow<List<String>>(emptyList())
    val defaultBranch = MutableStateFlow<String?>(null)
    private var repoDefaults = mapOf<String, String>()
    val models = MutableStateFlow<List<ModelDto>>(emptyList())
    val startModel = MutableStateFlow<String?>(null)
    val creation = TaskCreation(viewModelScope)
    val planFirst = store.planFirst.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    init {
        viewModelScope.launch {
            runCatching { repo.api.projects() }.onSuccess { list ->
                repoDefaults = list.associate { it.id to it.defaultBranch }
                repos.value = list.map { it.id to it.repoFullName }
                defaultBranch.value = list.firstOrNull()?.defaultBranch
                repos.value.firstOrNull()?.first?.let { pickRepo(it) }
            }
            runCatching { repo.models() }.onSuccess { r ->
                models.value = r.models
                store.defaultModel.collect { startModel.value = r.startsOn(it) }
            }
        }
    }

    fun pickRepo(projectId: String?) = viewModelScope.launch {
        branches.value = emptyList()
        defaultBranch.value = repoDefaults[projectId]
        if (projectId == null) return@launch
        runCatching { repo.api.branches(projectId) }.onSuccess { branches.value = it }
    }

    fun setPlanFirst(v: Boolean) = viewModelScope.launch { store.setPlanFirst(v) }

    fun start() = viewModelScope.launch {
        if (creation.incognito) {
            creation.startIncognito { id, text, outgoing ->
                repo.sendIncognito(id, text, outgoing, incognitoModel(creation.model, repo.auto.value), creation.reasoning)
            }
        } else {
            creation.start(planFirst.value, repo.api::createSession) { id, text, outgoing ->
                repo.send(id, text, outgoing, creation.draft.uploads)
            }
        }
    }
}

/** How often a screen reads again while the event stream is up and nothing is under way: a safety net. */
internal const val SAFETY_NET_MS = 60_000L

/** Task changes that show in the task list: its state and reply, its pull request, a settled message. */
private val LIST_WHATS = setOf("state", "pr-metadata", "settled")
