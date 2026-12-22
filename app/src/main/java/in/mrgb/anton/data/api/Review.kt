package `in`.mrgb.anton.data.api

import kotlinx.serialization.Serializable

/** One pull request a task opened: GET /api/sessions/:id/pulls. */
@Serializable
data class PullItemDto(
    val url: String = "",
    val repo: String = "",
    val number: Int = 0,
    val title: String = "",
    val state: String? = null,
    val current: Boolean = false,
)

@Serializable
data class PullsResponse(val pulls: List<PullItemDto> = emptyList())

@Serializable
data class CheckDto(val name: String = "", val status: String = "", val summary: String = "", val url: String = "")

@Serializable
data class CommitDto(val sha: String = "", val subject: String = "")

@Serializable
data class DiscussionDto(
    val id: String = "",
    val kind: String = "comment",
    val author: String = "",
    val body: String = "",
    val path: String? = null,
    val line: Int? = null,
    val at: String = "",
    val verdict: String? = null,
    val replyTo: String? = null,
    val outdated: Boolean = false,
    val resolved: Boolean = false,
)

/** GET /api/sessions/:id/pulls/:number, read from GitHub. */
@Serializable
data class PullDto(
    val url: String = "",
    val number: Int = 0,
    val repo: String = "",
    val title: String = "",
    val body: String = "",
    val author: String = "",
    val state: String = "open",
    val draft: Boolean = false,
    val headBranch: String = "",
    val headSha: String = "",
    val baseBranch: String = "",
    val createdAt: String = "",
    val mergedAt: String? = null,
    val mergedBy: String? = null,
    val closedAt: String? = null,
    val additions: Int = 0,
    val deletions: Int = 0,
    val changedFiles: Int = 0,
    /** Null while GitHub is still working it out. */
    val mergeable: Boolean? = null,
    val approved: Boolean = false,
    val commits: List<CommitDto> = emptyList(),
    val checks: List<CheckDto> = emptyList(),
    val discussion: List<DiscussionDto> = emptyList(),
) {
    val open: Boolean get() = state == "open" || state == "draft"

    /** Why it cannot be merged here, or null (src/web/components/workspace/pr-merge.tsx). */
    fun blocked(ownWork: Boolean): String? = when {
        draft -> "A draft cannot be merged; mark it ready on GitHub first."
        mergeable == false -> "It has conflicts with $baseBranch; ask Anton to fix them."
        !ownWork -> "This task reviews someone else's pull request; merge it on GitHub."
        else -> null
    }
}

/** "1 failing, 2 running, 5 passing" */
fun checksPhrase(checks: List<CheckDto>): String =
    listOf("failed" to "failing", "pending" to "running", "passed" to "passing")
        .mapNotNull { (status, word) -> checks.count { it.status == status }.takeIf { it > 0 }?.let { "$it $word" } }
        .joinToString(", ").ifEmpty { "No checks" }

/** Comments in time order, each with its replies under it. */
fun discussionThreads(all: List<DiscussionDto>): List<Pair<DiscussionDto, List<DiscussionDto>>> {
    val ids = all.map { it.id }.toSet()
    val replies = all.filter { it.replyTo in ids }.groupBy { it.replyTo }
    return all.filter { it.replyTo !in ids }.sortedBy { it.at }.map { it to replies[it.id].orEmpty().sortedBy { r -> r.at } }
}

/** A problem a review found in the task's change (src/web/lib/api/findings.ts). */
@Serializable
data class FindingDto(
    val id: String = "",
    /** What the agent answers it by, such as bug-3. */
    val ref: String = "",
    val number: Int = 0,
    val prUrl: String? = null,
    val severity: String = "low",
    val kind: String = "bug",
    val title: String = "",
    val body: String = "",
    val exploit: String? = null,
    val evidence: String? = null,
    val repro: String? = null,
    val second: SecondOpinionDto? = null,
    val path: String? = null,
    val line: Int? = null,
    val status: String = "open",
    val resolvedBy: String? = null,
    val note: String? = null,
    val commentId: String? = null,
    val claimedAt: String? = null,
    val url: String? = null,
) {
    /** Check this and FYI: for you to weigh, never part of Fix all. */
    val flag: Boolean get() = kind == "check" || kind == "fyi"
    val open: Boolean get() = status == "open"
    val place: String? get() = path?.let { p -> line?.let { "$p:$it" } ?: p }

    fun belongsTo(pull: PullItemDto, only: Boolean) = prUrl == pull.url || (prUrl == null && (pull.current || only))
}

@Serializable
data class SecondOpinionDto(val verdict: String = "", val note: String = "", val model: String = "")

@Serializable
data class FindingsResponse(val findings: List<FindingDto> = emptyList())

val SEVERITIES = listOf("critical", "high", "medium", "low")

fun List<FindingDto>.bySeverity(): List<FindingDto> = sortedWith(compareBy({ SEVERITIES.indexOf(it.severity) }, { it.number }))

/** Who a finding is with, so it is never in two hands; the web's `stanceOf`. */
enum class Stance { Fixing, Queued, Asks, Yours, Fixed, Invalid }

fun FindingDto.stance(working: Boolean, queued: Boolean): Stance = when {
    status == "fixed" -> Stance.Fixed
    queued -> Stance.Queued
    status == "invalid" -> Stance.Invalid
    claimedAt != null && working -> Stance.Fixing
    note != null && resolvedBy == null -> Stance.Asks
    else -> Stance.Yours
}

private const val REPRO_RULE =
    "A finding with a reproduction is fixed only when it passes: add it as a test (or run its command) first and see it fail, fix the code, run it again, and answer the finding fixed only once it passes."

private fun fence(text: String) = "`".repeat(maxOf(3, (Regex("`+").findAll(text).maxOfOrNull { it.value.length } ?: 0) + 1))

/** The message that asks the agent to fix these: the web's `fixesMessage`, word for word. */
fun fixesMessage(findings: List<FindingDto>): String {
    fun head(f: FindingDto): String {
        val level = when (f.kind) { "check" -> "check this"; "fyi" -> "fyi"; else -> f.severity }
        return "${f.ref}: ${f.title} ($level${f.place?.let { ", `$it`" }.orEmpty()})."
    }
    fun repro(f: FindingDto) = f.repro?.let { listOf("Reproduction (a fix must turn it green):", fence(it), it.trim(), fence(it)) }.orEmpty()
    fun answerId(f: FindingDto) = f.commentId ?: f.ref
    val rule = if (findings.any { it.repro != null }) " $REPRO_RULE" else ""
    findings.singleOrNull()?.let { f ->
        return buildList {
            add("Fix ${head(f)}"); add(""); add(f.body.trim())
            f.exploit?.let { add(""); add("Exploit path: ${it.trim()}") }
            if (f.repro != null) { add(""); addAll(repro(f)) }
            add(""); add("Check it against the code first. If it holds, fix it with a test that covers it; then answer ${answerId(f)} with answer_review_comment.$rule")
        }.joinToString("\n")
    }
    return buildList {
        add("Fix these ${findings.size} findings.")
        findings.forEach { f ->
            add(""); add(head(f)); add(f.body.trim())
            f.exploit?.let { add("Exploit path: ${it.trim()}") }
            addAll(repro(f))
        }
        add(""); add("Check each against the code first. Fix each that holds with a test that covers it, and decline one that does not with why; then answer ${findings.joinToString(", ", transform = ::answerId)} with answer_review_comment.$rule")
    }.joinToString("\n")
}

/** The finding as a quote to write under in the composer. */
fun FindingDto.quote(): String =
    (listOf("**$ref · ${severity.replaceFirstChar { it.uppercase() }}**${place?.let { " · `$it`" }.orEmpty()}: $title") + body.trim().split('\n'))
        .joinToString("\n") { "> $it".trimEnd() } + "\n\n"
