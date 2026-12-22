package `in`.mrgb.anton.vm

import androidx.lifecycle.viewModelScope
import `in`.mrgb.anton.data.TaskAttachmentServer
import `in`.mrgb.anton.data.api.PLAN_APPROVED
import kotlinx.coroutines.job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlanApprovalTest {
    @Test fun leavesPlanModeOnceThenRetriesOnlyTheMessage() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            TaskAttachmentServer().use { server ->
                val vm = ThreadViewModel(server.repo, "chat-task")
                try {
                    server.admissionStatus = 503
                    vm.approvePlan().join()
                    assertNotNull(vm.approval.value?.error)
                    server.admissionStatus = 200
                    vm.approvePlan().join()
                    assertNull(vm.approval.value)
                    val writes = server.requests.filter { it.method == "PATCH" || (it.method == "POST" && it.path!!.startsWith("/api/agents/")) }
                    assertEquals(listOf("PATCH", "POST", "POST"), writes.map { it.method })
                    assertEquals(PLAN_APPROVED, server.admissions.last()["body"]!!.jsonPrimitive.content)
                } finally { vm.viewModelScope.coroutineContext.job.cancelAndJoin() }
            }
        } finally { Dispatchers.resetMain() }
    }
}
