package `in`.mrgb.anton.vm

import androidx.lifecycle.viewModelScope
import `in`.mrgb.anton.data.TaskAttachmentServer
import kotlinx.coroutines.job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskActionsTest {
    private fun run(test: suspend (TaskAttachmentServer, TaskActionsViewModel) -> Unit) = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            TaskAttachmentServer().use { server ->
                val vm = TaskActionsViewModel(server.repo)
                try { test(server, vm) } finally { vm.viewModelScope.coroutineContext.job.cancelAndJoin() }
            }
        } finally { Dispatchers.resetMain() }
    }

    @Test fun eachActionChangesOnlyItsOwnField() = run { server, vm ->
        vm.rename("t", " New name ").join()
        vm.pin("t", true).join()
        vm.resolve("t", false).join()
        vm.move("t", "space").join()
        vm.move("t", null).join()
        assertEquals(
            listOf("""{"title":"New name"}""", """{"pinned":true}""", """{"resolved":false}""", """{"spaceId":"space"}""", """{"spaceId":null}"""),
            server.requests.filter { it.method == "PATCH" }.map { it.body.readUtf8() },
        )
        assertNull(vm.error.value)
    }

    @Test fun aDeletedTaskHidesAtOnceAndComesBackIfTheServerRefuses() = run { server, vm ->
        server.deleteStatus = 500
        vm.delete("t")
        assertEquals(setOf("t"), vm.hidden.value)
        withTimeout(10_000) { vm.error.first { it != null } }
        assertEquals(emptySet<String>(), vm.hidden.value)
    }
}
