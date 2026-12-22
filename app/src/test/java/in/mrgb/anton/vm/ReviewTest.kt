package `in`.mrgb.anton.vm

import androidx.lifecycle.viewModelScope
import `in`.mrgb.anton.data.AntonRepository
import `in`.mrgb.anton.data.TaskAttachmentServer
import `in`.mrgb.anton.data.api.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewTest {
    private val base = "/api/sessions/chat-task"
    private val url = "https://github.com/a/b/pull/7"
    private var findings = """[{"id":"1","ref":"bug-1","number":1,"severity":"high","title":"One","body":"First"},{"id":"2","ref":"bug-2","number":2,"severity":"critical","title":"Two","body":"Second","path":"a.kt","line":3},{"id":"3","ref":"bug-3","number":3,"kind":"check","title":"Three","body":"Third"}]"""

    private fun ok(body: String) = MockResponse().setBody(body)
    private fun session(extra: String = "") = """{"session":{"id":"chat-task","status":"running"$extra}}"""
    private fun pull(sha: String = "a", state: String = "open") = """{"url":"$url","number":7,"state":"$state","headSha":"${sha.repeat(40)}","baseBranch":"main","mergeable":true}"""

    private fun with(block: suspend (TaskAttachmentServer, ReviewViewModel, MutableSharedFlow<EventsStream.Event.Change>) -> Unit) = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            TaskAttachmentServer().use { server ->
                server.sessionBundle = session()
                server.route("$base/findings") { ok("""{"findings":$findings}""") }
                server.route("$base/findings/claim") { ok("""{"findings":$findings}""") }
                server.route("$base/pulls") { ok("""{"pulls":[{"url":"$url","number":7,"current":true}]}""") }
                server.route("$base/pulls/7") { ok(pull()) }
                val events = MutableSharedFlow<EventsStream.Event.Change>(extraBufferCapacity = 8)
                val vm = ReviewViewModel(AntonRepository(server.api, events), "chat-task")
                try {
                    until { vm.state.value.let { it.session != null && it.findings.isNotEmpty() } }
                    block(server, vm, events)
                } finally { vm.viewModelScope.coroutineContext.job.cancelAndJoin() }
            }
        } finally { Dispatchers.resetMain() }
    }

    private suspend fun until(done: () -> Boolean) = withTimeout(5_000) { while (!done()) delay(10) }
    private fun TaskAttachmentServer.posts(path: String) = requests.filter { it.method == "POST" && it.path == "$base/$path" }
    private fun TaskAttachmentServer.sent(at: Int = 0) = admissions[at]["body"]!!.jsonPrimitive.content

    @Test fun fixAllClaimsThenSendsOneMessageWithoutFlags() = with { server, vm, _ ->
        vm.fixAll(vm.state.value.findings)
        until { server.admissions.isNotEmpty() && !vm.state.value.sendingFixes }
        assertEquals("""{"numbers":[2, 1]}""", server.posts("findings/claim").single().body.readUtf8())
        assertEquals(1, server.admissions.size)
        assertTrue(server.sent().startsWith("Fix these 2 findings.\n\nbug-2: Two (critical, `a.kt:3`).\nSecond\n\nbug-1: One (high).\nFirst\n\nCheck each"))
        assertTrue(server.sent().endsWith("then answer bug-2, bug-1 with answer_review_comment."))
    }

    @Test fun aFixWhileAntonRepliesWaitsForTheReplyToEnd() = with { server, vm, events ->
        server.sessionBundle = session(""","working":true""")
        events.emit(EventsStream.Event.Change("task", null, "chat-task", "state"))
        until { vm.state.value.working }
        vm.fix(vm.state.value.findings[0])
        assertEquals(listOf(1), vm.state.value.queue)
        delay(100)
        assertTrue(server.admissions.isEmpty())
        // It ends by asking you something: the queue must not answer that.
        server.sessionBundle = session(""","asking":"Which?"""")
        events.emit(EventsStream.Event.Change("task", null, "chat-task", "state"))
        until { vm.state.value.held }
        delay(100)
        assertTrue(server.admissions.isEmpty())
        server.sessionBundle = session()
        events.emit(EventsStream.Event.Change("task", null, "chat-task", "state"))
        until { server.admissions.isNotEmpty() && vm.state.value.queue.isEmpty() }
        assertTrue(server.sent().startsWith("Fix bug-1: One (high)."))
        assertEquals(1, server.admissions.size)
    }

    @Test fun aFailedFixSaysSoAndIsNotRepeated() = with { server, vm, events ->
        server.admissionStatus = 503
        vm.fix(vm.state.value.findings[0])
        until { vm.state.value.error != null }
        events.emit(EventsStream.Event.Change("sessions", null))
        delay(150)
        assertEquals(1, server.admissions.size)
        assertFalse(vm.state.value.sendingFixes)
    }

    @Test fun aRefusedVerdictGoesBack() = with { server, vm, _ ->
        server.route("$base/findings/1") { MockResponse().setResponseCode(500) }
        vm.setStatus(vm.state.value.findings[0], "invalid")
        until { vm.state.value.error != null }
        assertEquals("open", vm.state.value.findings[0].status)
    }

    @Test fun mergesTheHeadThatWasShown() = with { server, vm, _ ->
        vm.openPull()
        until { vm.state.value.pull != null }
        server.route("$base/pulls/7/merge") { ok(pull(state = "merged")) }
        vm.merge(vm.state.value.pull!!, "squash")
        until { vm.state.value.pull?.state == "merged" }
        assertEquals("""{"method":"squash","sha":"${"a".repeat(40)}"}""", server.posts("pulls/7/merge").single().body.readUtf8())
    }

    @Test fun aRefusedMergeShowsWhyAndReadsThePullAgain() = with { server, vm, _ ->
        vm.openPull()
        until { vm.state.value.pull != null }
        server.route("$base/pulls/7") { ok(pull("b")) }
        server.route("$base/pulls/7/merge") { MockResponse().setResponseCode(400).setBody("""{"error":"GitHub did not merge it: Head branch was modified"}""") }
        vm.merge(vm.state.value.pull!!, "squash")
        until { vm.state.value.pull?.headSha?.startsWith("b") == true }
        assertEquals("GitHub did not merge it: Head branch was modified", vm.state.value.mergeError)
        assertFalse(vm.state.value.uncertain)
    }

    @Test fun aMergeWithNoAnswerIsNotOfferedUntilReadAgain() = with { server, vm, _ ->
        vm.openPull()
        until { vm.state.value.pull != null }
        server.route("$base/pulls/7") { MockResponse().setResponseCode(502) }
        server.route("$base/pulls/7/merge") { MockResponse().setResponseCode(504) }
        vm.merge(vm.state.value.pull!!, "squash")
        until { vm.state.value.pullError != null }
        assertTrue(vm.state.value.uncertain)
        vm.merge(vm.state.value.pull!!, "squash")
        assertEquals(1, server.posts("pulls/7/merge").size)
        server.route("$base/pulls/7") { ok(pull(state = "merged")) }
        vm.refreshPull()
        until { vm.state.value.pull?.state == "merged" }
        assertFalse(vm.state.value.uncertain)
    }

    @Test fun readsGitHubOnlyWhileThePullIsOpen() = with { server, vm, events ->
        events.emit(EventsStream.Event.Change("task", null, "chat-task", "pr-metadata"))
        delay(100)
        assertTrue(server.requests.none { it.path!!.contains("/pulls") })
        vm.openPull()
        until { vm.state.value.pull != null }
        vm.closePull()
        val before = server.requests.count { it.path!!.contains("/pulls/7") }
        events.emit(EventsStream.Event.Change("task", null, "chat-task", "pr-metadata"))
        delay(100)
        assertEquals(before, server.requests.count { it.path!!.contains("/pulls/7") })
    }
}
