package `in`.mrgb.anton.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HomeTest {
    private fun event(id: String, kind: String, session: String?, at: String) = RecapEventDto(id, kind, session, createdAt = at)

    @Test fun periodsStartInLocalTime() {
        val wednesday = LocalDate.of(2026, 12, 23)
        assertEquals("2026-12-23T00:00:00Z", RecapPeriod.Today.start(wednesday, ZoneOffset.UTC).toString())
        assertEquals("2026-12-20T18:30:00Z", RecapPeriod.Week.start(wednesday, ZoneOffset.ofHoursMinutes(5, 30)).toString())
        assertEquals("2026-12-01T00:00:00Z", RecapPeriod.Month.start(wednesday, ZoneOffset.UTC).toString())
    }

    @Test fun countsEachTaskOnceInAGroupByItsLatestEvent() {
        val groups = recapGroups(listOf(event("1", "question", "a", "2026-12-22T01"), event("2", "plan", "a", "2026-12-22T03"), event("3", "merged", "a", "2026-12-22T04"), event("4", "failed", null, "1"), event("5", "failed", null, "2"), event("6", "replied", "b", "1")))
        assertEquals(listOf("2"), groups.getValue(RecapGroup.Asked).map { it.id })
        assertEquals(2, groups.getValue(RecapGroup.Failed).size)
        assertEquals("1 pull request merged and 1 task asked for you." to "2 tasks failed.", recapSentence(groups, "today"))
    }

    @Test fun recapSaysWhenNothingOrOnlyFailuresHappened() {
        assertEquals("Nothing finished, merged or failed this week." to null, recapSentence(recapGroups(emptyList()), "this week"))
        assertEquals("One task failed." to null, recapSentence(recapGroups(listOf(event("1", "failed", "a", ""))), "today"))
    }

    @Test fun turnFollowsTheTasksOwnOrder() {
        val task = SessionDto("a", threadState = "waiting", asking = "Which?", planMode = true, plan = "Do it", pullRequest = PullRequestDto(checks = "failed", conflicts = true))
        assertEquals(Turn.Failed, task.copy(status = "error").turn())
        assertEquals(Turn.Plan, task.turn())
        assertEquals(Turn.Question, task.copy(plan = null).turn())
        assertEquals(Turn.Conflicts, task.copy(plan = null, asking = null).turn())
        assertEquals(Turn.Checks, task.copy(plan = null, asking = null, pullRequest = PullRequestDto(checks = "failed")).turn())
        assertEquals(Turn.Other, SessionDto("a", planMode = true).turn())
    }

    @Test fun planPreviewReadsListItemsAndDropsMarkdown() {
        assertEquals(listOf("Add an index", "Read docs"), planSteps("# Plan\n1. Add an `index`\n- **Read** [docs](https://x)\nprose"))
        assertEquals(emptyList<String>(), planSteps("Just prose."))
    }

    @Test fun serverReasonComesFromItsJson() {
        assertEquals("Head moved", ApiError(400, """{"error":"Head moved"}""").reason)
        assertNull(ApiError(502, "<html>").reason)
    }
}
