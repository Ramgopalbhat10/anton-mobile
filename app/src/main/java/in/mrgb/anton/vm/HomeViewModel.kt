package `in`.mrgb.anton.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.mrgb.anton.data.AntonRepository
import `in`.mrgb.anton.data.api.RecapEventDto
import `in`.mrgb.anton.data.api.RecapPeriod
import `in`.mrgb.anton.data.api.SessionDto
import `in`.mrgb.anton.data.api.needsYou
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What Home reads beside the task list: the recap, and the plans the list leaves out. */
class HomeViewModel(private val repo: AntonRepository) : ViewModel() {
    private val _period = MutableStateFlow(RecapPeriod.Today)
    val period = _period.asStateFlow()
    private val _events = MutableStateFlow<List<RecapEventDto>?>(null)
    /** Null until the recap was read. */
    val events = _events.asStateFlow()
    private val _plans = MutableStateFlow<Map<String, String?>>(emptyMap())
    /** By task id. */
    val plans = _plans.asStateFlow()
    private val planReads = mutableMapOf<String, String?>()
    private val reads = LatestRead()

    init {
        refresh()
        viewModelScope.launch { repo.changes.collect { e -> if (e.name == "notifications" || e.name == "sessions") refresh() } }
        viewModelScope.launch { while (true) { delay(SAFETY_NET_MS); refresh() } }
    }

    fun refresh() = viewModelScope.launch {
        val read = reads.begin()
        runCatching { repo.api.recap(_period.value.start().toString()) }.onSuccess { reads.land(read) { _events.value = it } }
    }

    fun show(period: RecapPeriod) { _period.value = period; refresh() }

    /** Reads each waiting task that is in plan mode, once per reply. */
    fun readPlans(sessions: List<SessionDto>) = sessions.filter { it.needsYou && it.planMode && !it.working }.forEach { task ->
        if (task.id in planReads && planReads[task.id] == task.lastReply) return@forEach
        planReads[task.id] = task.lastReply
        viewModelScope.launch {
            runCatching { repo.session(task.id).session.plan }
                .onSuccess { plan -> _plans.update { it + (task.id to plan) } }
                .onFailure { planReads.remove(task.id) }
        }
    }
}
