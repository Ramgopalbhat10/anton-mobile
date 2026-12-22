package `in`.mrgb.anton.vm

import androidx.lifecycle.viewModelScope
import `in`.mrgb.anton.data.TaskAttachmentServer
import `in`.mrgb.anton.data.api.NoticeDto
import `in`.mrgb.anton.data.api.inboxDays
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
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
class InboxTest {
    private fun run(test: suspend (TaskAttachmentServer, InboxViewModel) -> Unit) = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            TaskAttachmentServer().use { server ->
                val vm = InboxViewModel(server.repo)
                try { withTimeout(20_000) { test(server, vm) } } finally { vm.viewModelScope.coroutineContext.job.cancelAndJoin() }
            }
        } finally { Dispatchers.resetMain() }
    }

    private fun answers(server: TaskAttachmentServer) = server.requests.filter { it.path!!.endsWith("/answer") }.map { it.path to it.body.readUtf8() }

    @Test fun approvingSendsThePlanThatWasShown() = run { server, vm ->
        server.sessionBundle = """{"session":{"id":"chat-task","planMode":true,"plan":"1. Do it"}}"""
        vm.openAnswer(NoticeDto("n", "plan", sessionId = "chat-task"))
        vm.open.first { it?.loaded == true }
        vm.approve()
        vm.open.first { it?.sent != null }
        assertEquals(listOf("/api/notifications/n/answer" to """{"approve":true,"plan":"1. Do it"}"""), answers(server))
    }

    @Test fun aRefusedAnswerKeepsTheSheetOpenOnWhereTheTaskIsNow() = run { server, vm ->
        server.sessionBundle = """{"session":{"id":"chat-task","asking":"Which?"}}"""
        vm.openAnswer(NoticeDto("n", "question", sessionId = "chat-task"))
        vm.open.first { it?.loaded == true }
        server.answerStatus = 409
        server.sessionBundle = """{"session":{"id":"chat-task","working":true}}"""
        vm.answer(" The first ")
        val now = vm.open.first { it?.task?.working == true }!!
        assertNull(now.sent)
        assertNotNull(now.error)
        assertEquals("""{"text":"The first"}""", answers(server).single().second)
    }

    @Test fun rowsGroupByDayNewestFirst() {
        fun at(id: String, time: String) = NoticeDto(id, createdAt = time)
        val days = inboxDays(
            listOf(at("old", "2026-12-01T10:00:00Z"), at("a", "2026-12-22T08:00:00Z"), at("y", "2026-12-21T23:59:00Z"), at("b", "2026-12-22T09:00:00Z"), at("w", "2026-12-17T10:00:00Z")),
            LocalDate.of(2026, 12, 22), ZoneOffset.UTC,
        )
        assertEquals(listOf("Today" to listOf("b", "a"), "Yesterday" to listOf("y"), "This week" to listOf("w"), "Older" to listOf("old")), days.map { (day, rows) -> day to rows.map { it.id } })
    }
}
