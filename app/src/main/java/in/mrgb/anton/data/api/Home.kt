package `in`.mrgb.anton.data.api

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** One moment of GET /api/recap: a task that merged, finished, asked or failed. */
@Serializable
data class RecapEventDto(
    val id: String = "",
    val kind: String = "",
    val sessionId: String? = null,
    val title: String = "",
    val createdAt: String = "",
)

@Serializable
data class RecapResponse(val events: List<RecapEventDto> = emptyList())

enum class RecapPeriod(val label: String, val words: String) {
    Today("Today", "today"), Week("Week", "this week"), Month("Month", "this month");

    /** Midnight, Monday's midnight, or the first of the month, in local time. */
    fun start(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Instant = when (this) {
        Today -> today
        Week -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        Month -> today.withDayOfMonth(1)
    }.atStartOfDay(zone).toInstant()
}

enum class RecapGroup(val label: String, val kinds: Set<String>) {
    Merged("Merged", setOf("merged")),
    Finished("Finished", setOf("done")),
    Asked("Asked you", setOf("question", "plan", "approval")),
    Failed("Failed", setOf("failed", "checks-failed", "sandbox-failed")),
}

/** Each task once in a group, by its latest event there; newest first. */
fun recapGroups(events: List<RecapEventDto>): Map<RecapGroup, List<RecapEventDto>> = RecapGroup.entries.associateWith { group ->
    events.filter { it.kind in group.kinds }.sortedByDescending { it.createdAt }.distinctBy { it.sessionId ?: "event:${it.id}" }
}

/** What landed and what asked for you, then failures in a quieter voice; src/web/components/home/recap.tsx `recapSentence`. */
fun recapSentence(groups: Map<RecapGroup, List<RecapEventDto>>, words: String): Pair<String, String?> {
    fun part(group: RecapGroup, one: String, many: String) = groups[group].orEmpty().size.takeIf { it > 0 }?.let { "$it ${if (it == 1) one else many}" }
    val parts = listOfNotNull(
        part(RecapGroup.Merged, "pull request merged", "pull requests merged"),
        part(RecapGroup.Finished, "task finished", "tasks finished"),
        part(RecapGroup.Asked, "task asked for you", "tasks asked for you"),
    )
    val failed = groups[RecapGroup.Failed].orEmpty().size
    val aside = if (failed == 0) null else "${if (failed == 1) "One task" else "$failed tasks"} failed."
    if (parts.isEmpty()) return (aside ?: "Nothing finished, merged or failed $words.") to null
    val lead = if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " and ${parts.last()}"
    return "$lead." to aside
}

/** What a waiting task wants from you, in the order its own page would raise it (your-turn-deck.tsx `turnOf`). */
enum class Turn { Question, Plan, Failed, Checks, Conflicts, Other }

fun SessionDto.turn(): Turn = when {
    status == "error" -> Turn.Failed
    planReady -> Turn.Plan
    !asking.isNullOrBlank() -> Turn.Question
    pullRequest?.conflicts == true -> Turn.Conflicts
    pullRequest?.checks == "failed" -> Turn.Checks
    else -> Turn.Other
}

val SessionDto.running: Boolean get() = working || status == "starting"
val SessionDto.needsYou: Boolean get() = threadState == "waiting" || (threadState == null && status == "error")

fun homeSummary(needs: Int, running: Int): String {
    fun count(n: Int) = "$n ${if (n == 1) "task is" else "tasks are"}"
    return when {
        needs > 0 && running > 0 -> "${count(needs)} waiting on you, $running running"
        needs > 0 -> "${count(needs)} waiting on you"
        running > 0 -> "${count(running)} running"
        else -> "Nothing is waiting on you"
    }
}

/** A plan's list items as plain lines; empty when the plan is prose. */
fun planSteps(plan: String): List<String> =
    plan.lines().mapNotNull { Regex("^\\s{0,3}(?:\\d+[.)]|[-*+])\\s+(.+)").find(it)?.groupValues?.get(1) }.map(::plainPreview).filter { it.isNotEmpty() }

/** Markdown as one plain line, for a preview. */
fun plainPreview(markdown: String): String = markdown
    .replace(Regex("```[\\s\\S]*?```"), " ")
    .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
    .replace(Regex("(?m)^\\s{0,3}(#{1,6}|>|[-*+]|\\d+[.)])\\s+"), "")
    .replace(Regex("(?<!\\w)(\\*\\*|__|\\*|_|`)(?=\\S)([^*`]*?\\S)\\1(?!\\w)"), "$2")
    .replace(Regex("[`*]|#{2,}"), "")
    .replace(Regex("\\s+"), " ")
    .trim()
