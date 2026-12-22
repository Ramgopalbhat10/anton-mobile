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
class ApprovalsTest {
    @Test fun answersGoToTheirOwnEndpointAndAFailureCanBeRetried() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            TaskAttachmentServer().use { server ->
                val vm = ThreadViewModel(server.repo, "chat-task")
                suspend fun answer(id: String, yes: Boolean) {
                    vm.desk.value.decide(id, yes)
                    withTimeout(10_000) { vm.desk.first { id !in it.busy } }
                }
                try {
                    server.decisionStatus = 503
                    answer("tool_1", true)
                    assertNotNull(vm.desk.value.errors["tool_1"])
                    server.decisionStatus = 200
                    answer("tool_1", true)
                    assertNull(vm.desk.value.errors["tool_1"])
                    answer("mail_1", false)
                    val sent = server.requests.filter { it.method == "POST" }.map { it.path to it.body.readUtf8() }
                    assertEquals(
                        listOf(
                            "/api/sessions/chat-task/tool-approvals/tool_1" to """{"run":true}""",
                            "/api/sessions/chat-task/tool-approvals/tool_1" to """{"run":true}""",
                            "/api/sessions/chat-task/mail/mail_1" to """{"send":false}""",
                        ),
                        sent,
                    )
                } finally { vm.viewModelScope.coroutineContext.job.cancelAndJoin() }
            }
        } finally { Dispatchers.resetMain() }
    }
}
