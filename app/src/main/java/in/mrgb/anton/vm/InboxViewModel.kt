package `in`.mrgb.anton.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.mrgb.anton.data.AntonRepository
import `in`.mrgb.anton.data.api.*
import `in`.mrgb.anton.ui.components.ApprovalDesk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The row open in the answer sheet and what its task waits on now. */
data class InboxAnswer(
    val notice: NoticeDto,
    val task: SessionDto? = null,
    val ask: PartDto? = null,
    val desk: ApprovalDesk = ApprovalDesk(),
    val loaded: Boolean = false,
    val sending: Boolean = false,
    val sent: String? = null,
    val error: String? = null,
)

class InboxViewModel(private val repo: AntonRepository) : ViewModel() {
    private val _inbox = MutableStateFlow(InboxDto())
    val inbox = _inbox.asStateFlow()
    val loaded = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    private val _open = MutableStateFlow<InboxAnswer?>(null)
    val open = _open.asStateFlow()
    private val reads = LatestRead()
    private var opening: Job? = null

    init {
        refresh()
        viewModelScope.launch {
            // `sessions` also marks the stream reconnecting, when a notification may have been missed.
            repo.changes.collect { e -> if (e.name == "notifications" || e.name == "sessions") refresh() }
        }
        viewModelScope.launch { while (true) { delay(if (repo.live.value) SAFETY_NET_MS else 15_000); refresh() } }
    }

    fun refresh() = viewModelScope.launch {
        val read = reads.begin()
        runCatching { repo.api.inbox() }
            .onSuccess { reads.land(read) { show(it) } }
            .onFailure { if (it is CancellationException) throw it; error.value = it.message }
    }

    private fun show(view: InboxDto) { _inbox.value = view; loaded.value = true; error.value = null }

    fun markRead(notice: NoticeDto) { if (!notice.read) mark { repo.api.markRead(ids = listOf(notice.id)) } }
    fun markTaskRead(sessionId: String) { if (_inbox.value.notifications.any { it.sessionId == sessionId && !it.read }) mark { repo.api.markRead(sessionId = sessionId) } }
    fun markAllRead() = mark { repo.api.markRead(all = true) }

    private fun mark(call: suspend () -> InboxDto) {
        viewModelScope.launch {
            val read = reads.begin()
            runCatching { call() }.onSuccess { reads.land(read) { show(it) } }
        }
    }

    fun openAnswer(notice: NoticeDto) {
        val id = notice.sessionId ?: return
        _open.value = InboxAnswer(notice, desk = ApprovalDesk(decide = { approval, yes -> decide(id, approval, yes) }))
        opening?.cancel()
        opening = viewModelScope.launch { load(id) }
    }

    fun closeAnswer() { opening?.cancel(); _open.value = null }

    private suspend fun load(id: String) {
        val task = runCatching { repo.session(id).session }.getOrElse { if (it is CancellationException) throw it; null }
        val ask = if (_open.value?.notice?.kind == "question") runCatching {
            repo.api.threadConversation(id, ConversationWindow("/api/agents/coder/$id", 1)).messages
                .lastOrNull { it.role == "assistant" }?.parts?.lastOrNull { it.type == "ask" && it.options.isNotEmpty() }
        }.getOrNull() else null
        if (_open.value?.notice?.kind == "approval") loadApprovals(id)
        change(id) { it.copy(task = task, ask = ask, loaded = true, error = if (task == null) "Couldn't read the task. Close this and try again." else it.error) }
    }

    private suspend fun loadApprovals(id: String) {
        val tools = runCatching { repo.api.toolApprovals(id) }.getOrDefault(emptyList())
        val mails = runCatching { repo.api.mailApprovals(id) }.getOrDefault(emptyList())
        change(id) { it.copy(desk = it.desk.copy(tools = tools, mails = mails)) }
    }

    /** Only while the sheet still shows that task. */
    private fun change(id: String, next: (InboxAnswer) -> InboxAnswer) = _open.update { if (it?.notice?.sessionId == id) next(it) else it }

    fun answer(text: String) = send("Sent. Anton is working on it.") { repo.api.answerNotice(it.notice.id, text.trim()) }

    fun approve() = send("Approved. Anton is building it.") { repo.api.approveNotice(it.notice.id, it.task?.plan.orEmpty()) }

    private fun send(done: String, call: suspend (InboxAnswer) -> InboxDto) {
        val current = _open.value?.takeIf { !it.sending && it.sent == null } ?: return
        val id = current.notice.sessionId ?: return
        change(id) { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            try {
                val view = call(current)
                reads.land(reads.begin()) { show(view) }
                change(id) { it.copy(sending = false, sent = done) }
                repo.changed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val moved = (e as? ApiError)?.status == 409
                change(id) { it.copy(sending = false, error = if (moved) "The task moved on since. This is where it is now." else "Couldn't send. Try again.") }
                // Refused: what the task waits on now is read again, so the sheet shows where it is.
                if (moved) { load(id); refresh() }
            }
        }
    }

    private fun decide(id: String, approval: String, yes: Boolean) {
        if (_open.value?.desk?.busy?.contains(approval) != false) return
        change(id) { it.copy(desk = it.desk.copy(busy = it.desk.busy + approval, errors = it.desk.errors - approval)) }
        viewModelScope.launch {
            try {
                if (approval.startsWith("mail_")) repo.api.decideMail(id, approval, yes) else repo.api.decideTool(id, approval, yes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                change(id) { it.copy(desk = it.desk.copy(errors = it.desk.errors + (approval to "Couldn't send your answer. Try again."))) }
            }
            loadApprovals(id)
            change(id) { it.copy(desk = it.desk.copy(busy = it.desk.busy - approval)) }
            refresh()
        }
    }
}
