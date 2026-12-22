package `in`.mrgb.anton.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.mrgb.anton.data.AntonRepository
import `in`.mrgb.anton.data.api.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReviewState(
    val session: SessionDto? = null,
    val findings: List<FindingDto> = emptyList(),
    /** Fixes asked for while Anton was replying, by number; they go as one message when the reply ends. */
    val queue: List<Int> = emptyList(),
    val sendingFixes: Boolean = false,
    /** Null until read. */
    val pulls: List<PullItemDto>? = null,
    val pullsError: String? = null,
    val number: Int? = null,
    val pull: PullDto? = null,
    val pullError: String? = null,
    val diff: List<FileDiff>? = null,
    val diffError: String? = null,
    val merging: Boolean = false,
    /** A merge whose answer never came: it is not offered again until the pull request was read again. */
    val uncertain: Boolean = false,
    val mergeError: String? = null,
    val error: String? = null,
) {
    val working: Boolean get() = session?.let { it.working || it.status == "starting" } ?: false
    val ownWork: Boolean get() = session?.review == null
    val item: PullItemDto? get() = pulls?.firstOrNull { it.number == number }
    /** Anton ended by asking you something, so queued fixes wait: they must not answer it for you. */
    val held: Boolean get() = session?.let { !working && (!it.asking.isNullOrBlank() || it.planReady) } ?: false

    fun stanceOf(finding: FindingDto) = finding.stance(working, finding.number in queue)

    /** Open, yours and a bug rather than a flag: what Fix all hands over. */
    fun fixable(findings: List<FindingDto>) =
        if (!ownWork) emptyList() else findings.filter { !it.flag && stanceOf(it).let { s -> s == Stance.Yours || s == Stance.Asks } }

    fun bugsOf(pull: PullItemDto) = findings.filter { it.belongsTo(pull, pulls?.size == 1) }
}

/** A task's pull requests and the bugs reviews found in it, shared by its thread's dock and its pull request screen. */
class ReviewViewModel(private val repo: AntonRepository, private val sessionId: String) : ViewModel() {
    private val _state = MutableStateFlow(ReviewState())
    val state = _state.asStateFlow()
    private val sessionReads = LatestRead()
    private val findingReads = LatestRead()
    private val pullReads = LatestRead()
    /** The pull request screen is open; GitHub is read only then. */
    private var watching = false

    init {
        refresh()
        viewModelScope.launch {
            repo.changes.collect { e ->
                if (e.name == "sessions") refresh()
                else if (e.name.startsWith("task") && (e.id == sessionId || e.data?.contains(sessionId) == true)) when (e.what) {
                    "findings" -> refreshFindings()
                    "pr-metadata" -> refreshPull()
                    null, "state", "settled", "meta" -> { refreshSession(); refreshPull() }
                }
            }
        }
        viewModelScope.launch {
            while (true) {
                val live = repo.live.value
                delay(if (live) SAFETY_NET_MS else if (_state.value.queue.isNotEmpty()) 4_000 else 15_000)
                refresh()
            }
        }
    }

    fun refresh() { refreshSession(); refreshFindings(); refreshPull() }

    private fun refreshSession() = viewModelScope.launch {
        val read = sessionReads.begin()
        runCatching { repo.session(sessionId).session }.onSuccess { s -> sessionReads.land(read) { _state.update { it.copy(session = s) } } }
        sendQueued()
    }

    private fun refreshFindings() = viewModelScope.launch {
        val read = findingReads.begin()
        runCatching { repo.api.findings(sessionId) }.onSuccess { list -> findingReads.land(read) { showFindings(list) } }
        sendQueued()
    }

    /** One Anton fixed in the reply it was queued behind needs no second fix. */
    private fun showFindings(list: List<FindingDto>) = _state.update { s ->
        val settled = list.filter { it.status == "fixed" }.map { it.number }.toSet()
        s.copy(findings = list, queue = s.queue - settled)
    }

    /** Called as the pull request screen opens; before that no pull request is read from GitHub. */
    fun openPull(url: String? = null, bugs: Boolean = false) {
        watching = true
        _state.update { it.copy(mergeError = null) }
        viewModelScope.launch {
            try {
                val pulls = repo.api.pulls(sessionId)
                _state.update { it.copy(pulls = pulls, pullsError = null) }
                val state = _state.value
                val pick = pulls.firstOrNull { it.url == url }
                    ?: pulls.takeIf { bugs }?.firstOrNull { p -> state.bugsOf(p).any { it.open } }
                    ?: pulls.firstOrNull { it.number == state.number } ?: pulls.firstOrNull { it.current } ?: pulls.firstOrNull()
                pick?.let { select(it.number) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(pullsError = reasonOf(e, "Couldn't read the pull requests.")) }
            }
        }
    }

    fun closePull() { watching = false }

    fun select(number: Int) {
        _state.update {
            if (it.number == number) it
            else it.copy(number = number, pull = null, pullError = null, diff = null, diffError = null, mergeError = null, uncertain = false)
        }
        refreshPull()
    }

    fun refreshPull() = viewModelScope.launch {
        val number = _state.value.number?.takeIf { watching } ?: return@launch
        val read = pullReads.begin()
        try {
            val pull = repo.api.pull(sessionId, number)
            pullReads.land(read) { show(pull) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            pullReads.land(read) { onPull(number) { it.copy(pullError = reasonOf(e, "Couldn't read the pull request.")) } }
        }
    }

    /** A new head makes the diff in hand stale. A merge is final, so a read that GitHub answers from before it is dropped. */
    private fun show(pull: PullDto) = onPull(pull.number) {
        if (it.pull?.state == "merged" && pull.state != "merged") return@onPull it
        val moved = it.pull != null && it.pull.headSha != pull.headSha
        it.copy(pull = pull, pullError = null, uncertain = false, diff = if (moved) null else it.diff, diffError = null)
    }

    private fun onPull(number: Int, next: (ReviewState) -> ReviewState) = _state.update { if (it.number == number) next(it) else it }

    fun loadDiff() = viewModelScope.launch {
        val number = _state.value.number ?: return@launch
        onPull(number) { it.copy(diffError = null) }
        try {
            val diff = repo.api.pullDiff(sessionId, number)
            onPull(number) { it.copy(diff = diff) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onPull(number) { it.copy(diffError = reasonOf(e, "Couldn't read the diff.")) }
        }
    }

    /** [pull] is the one you were shown: its head goes along, so commits you have not seen are never merged. */
    fun merge(pull: PullDto, method: String) {
        if (_state.value.merging || _state.value.uncertain) return
        onPull(pull.number) { it.copy(merging = true, mergeError = null) }
        viewModelScope.launch {
            try {
                val merged = repo.api.mergePull(sessionId, pull.number, method, pull.headSha)
                pullReads.land(pullReads.begin()) { show(merged) }
                _state.update { it.copy(merging = false) }
                repo.changed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // No answer, or one that says it merged: GitHub has the truth, so read it before offering Merge again.
                val unknown = (e as? ApiError)?.let { it.status == 0 || (it.status >= 500 && it.reason == null) || it.reason?.startsWith("Merged,") == true } ?: true
                _state.update { it.copy(merging = false) }
                onPull(pull.number) {
                    it.copy(uncertain = unknown, mergeError = if (unknown) "No answer came back, so it may have merged. This shows where it is on GitHub now." else reasonOf(e, "Couldn't merge."))
                }
                refreshPull()
            }
        }
    }

    /** While Anton replies a fix waits for the next reply, or leaves the queue; otherwise it is sent now. */
    fun fix(finding: FindingDto) {
        val s = _state.value
        if (s.working || finding.number in s.queue)
            _state.update { it.copy(queue = if (finding.number in it.queue) it.queue - finding.number else it.queue + finding.number) }
        else send(listOf(finding))
    }

    fun fixAll(findings: List<FindingDto>) {
        val ready = _state.value.fixable(findings).bySeverity()
        if (ready.isEmpty()) return
        if (_state.value.working) _state.update { it.copy(queue = (it.queue + ready.map { f -> f.number }).distinct()) } else send(ready)
    }

    fun clearQueue() = _state.update { it.copy(queue = emptyList()) }

    fun sendQueueNow() = sendQueued(force = true)

    private fun sendQueued(force: Boolean = false) {
        val s = _state.value
        if (s.queue.isEmpty() || s.session == null || s.working || (s.held && !force)) return
        val items = s.queue.mapNotNull { n -> s.findings.firstOrNull { it.number == n } }
        if (items.isNotEmpty()) send(items) else if (s.findings.isNotEmpty()) clearQueue()
    }

    private fun send(findings: List<FindingDto>) {
        if (_state.value.sendingFixes) return
        val batch = findings.take(MAX_CLAIM)
        val numbers = batch.map { it.number }
        _state.update { it.copy(sendingFixes = true, error = null) }
        viewModelScope.launch {
            try {
                // Only says whose the findings are; a fix goes out without it.
                runCatching { repo.api.claimFindings(sessionId, numbers) }.onSuccess { list -> findingReads.land(findingReads.begin()) { showFindings(list) } }
                repo.send(sessionId, fixesMessage(batch))
                // Until the server says so itself, so the next Fix waits instead of joining this reply.
                _state.update { it.copy(sendingFixes = false, queue = it.queue - numbers.toSet(), session = it.session?.copy(working = true)) }
                repo.changed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Out of the queue too: a send that keeps failing must not repeat on every refresh.
                _state.update { it.copy(sendingFixes = false, queue = it.queue - numbers.toSet(), error = "Couldn't ask Anton to fix ${if (batch.size == 1) batch[0].ref else "these"}. Try again.") }
            }
        }
    }

    fun setStatus(finding: FindingDto, status: String) {
        if (finding.status == status || _state.value.stanceOf(finding) == Stance.Fixing) return
        fun put(f: FindingDto) = _state.update { s -> s.copy(findings = s.findings.map { if (it.number == f.number) f else it }) }
        _state.update { it.copy(error = null, queue = if (status == "open") it.queue else it.queue - finding.number) }
        put(finding.copy(status = status, resolvedBy = if (status == "open") null else "user", claimedAt = null))
        viewModelScope.launch {
            val read = findingReads.begin()
            try {
                val list = repo.api.setFinding(sessionId, finding.number, status)
                findingReads.land(read) { showFindings(list) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                put(finding)
                _state.update { it.copy(error = "Couldn't change ${finding.ref}. Try again.") }
            }
        }
    }

    private fun reasonOf(e: Exception, failed: String) = (e as? ApiError)?.reason ?: "$failed Try again."

    private companion object {
        /** What the server takes in one claim. */
        const val MAX_CLAIM = 50
    }
}
