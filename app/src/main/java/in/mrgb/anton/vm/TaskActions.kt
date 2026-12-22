package `in`.mrgb.anton.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.mrgb.anton.data.AntonRepository
import `in`.mrgb.anton.data.api.SpaceDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the task menu does to a task from any list or from its own screen. */
class TaskActionsViewModel(private val repo: AntonRepository) : ViewModel() {
    private val _hidden = MutableStateFlow<Set<String>>(emptySet())
    /** Tasks being deleted: gone from every list at once, back if the server refuses. */
    val hidden = _hidden.asStateFlow()
    val error = MutableStateFlow<String?>(null)
    val spaces = MutableStateFlow<List<SpaceDto>>(emptyList())

    fun loadSpaces() = viewModelScope.launch { runCatching { repo.spaces() }.onSuccess { spaces.value = it } }

    fun rename(id: String, title: String) = act("Couldn't rename the task.") { repo.api.editTask(id, title = title.trim()) }
    fun pin(id: String, on: Boolean) = act("Couldn't ${if (on) "pin" else "unpin"} the task.") { repo.api.editTask(id, pinned = on) }
    fun resolve(id: String, done: Boolean) = act("Couldn't ${if (done) "mark the task done" else "reopen the task"}.") { repo.api.editTask(id, resolved = done) }
    fun move(id: String, spaceId: String?) = act("Couldn't move the task.") { repo.api.moveTask(id, spaceId) }

    fun delete(id: String) {
        _hidden.update { it + id }
        act("Couldn't delete the task.", onFailure = { _hidden.update { it - id } }) { repo.api.deleteSession(id) }
    }

    private fun act(failed: String, onFailure: () -> Unit = {}, run: suspend () -> Unit) = viewModelScope.launch {
        error.value = null
        try {
            run()
            repo.changed()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onFailure()
            error.value = "$failed Try again."
        }
    }
}
