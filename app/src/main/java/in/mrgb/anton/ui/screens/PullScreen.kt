package `in`.mrgb.anton.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.m3.Markdown
import `in`.mrgb.anton.data.api.CheckDto
import `in`.mrgb.anton.data.api.DiscussionDto
import `in`.mrgb.anton.data.api.FindingDto
import `in`.mrgb.anton.data.api.PullDto
import `in`.mrgb.anton.data.api.bySeverity
import `in`.mrgb.anton.data.api.checksPhrase
import `in`.mrgb.anton.data.api.discussionThreads
import `in`.mrgb.anton.ui.components.*
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Lucide
import `in`.mrgb.anton.ui.theme.Radius
import `in`.mrgb.anton.ui.theme.Space
import `in`.mrgb.anton.ui.theme.Type
import `in`.mrgb.anton.vm.ReviewState

enum class PullTab { Overview, Bugs, Discussion, Changes }

private val METHODS = listOf("squash" to "Squash and merge", "merge" to "Create a merge commit", "rebase" to "Rebase and merge")

fun prTone(state: String?): Pair<Tone, String> = when (state) {
    "merged" -> Tone.Merged to "Merged"
    "closed" -> Tone.Danger to "Closed"
    "draft" -> Tone.Neutral to "Draft"
    "open" -> Tone.Success to "Open"
    else -> Tone.Neutral to "Unknown"
}

/** A task's pull request: src/web/components/workspace/pr-tab.tsx, with Merge held at the thumb. */
@Composable
fun PullScreen(
    state: ReviewState,
    onBack: () -> Unit,
    onSelect: (Int) -> Unit,
    onRefresh: () -> Unit,
    onLoadDiff: () -> Unit,
    onMerge: (PullDto, String) -> Unit,
    onFixAll: (List<FindingDto>) -> Unit,
    actions: FindingActions,
    initialTab: PullTab = PullTab.Overview,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var tab by remember { mutableStateOf(initialTab) }
    var confirming by remember { mutableStateOf<PullDto?>(null) }
    val item = state.item
    val pull = state.pull
    val bugs = remember(state.findings, state.pulls, item) { item?.let(state::bugsOf).orEmpty() }
    if (tab == PullTab.Changes) LaunchedEffect(state.number, state.diff == null) { if (state.diff == null) onLoadDiff() }
    Column(Modifier.fillMaxSize().background(Anton.Panel)) {
        AppBar(
            item?.let { "Pull request #${it.number}" } ?: "Pull request", subtitle = item?.repo, onBack = onBack, divider = true,
            actions = {
                val pulls = state.pulls.orEmpty()
                if (pulls.size > 1) AntonSelect(
                    pulls.map { SelectOption(it.number, "#${it.number} ${it.title}", prTone(it.state).second) }, item?.number ?: 0, onSelect,
                    label = "${pulls.indexOf(item) + 1} of ${pulls.size}", alignEnd = true,
                )
                item?.let { GhostIconButton(Lucide.ExternalLink, "Open on GitHub", iconSize = 18.dp) { openLink(ctx, it.url) } }
            },
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            when {
                state.pulls?.isEmpty() == true -> EmptyState(Lucide.GitPullRequest, "No pull request yet", "When Anton opens one, it shows here with its checks, discussion and Merge.")
                pull == null -> (state.pullError ?: state.pullsError)?.let { Failed(it, onRefresh) } ?: Reading("Reading the pull request from GitHub")
                else -> AntonRefreshBox(onRefresh, Modifier.contentWidth().fillMaxHeight()) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        item(key = "head") { PullHead(pull) }
                        item(key = "tabs") {
                            Box(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.Gutter).padding(bottom = 14.dp)) {
                                val tabs = PullTab.entries.filter { it != PullTab.Bugs || bugs.isNotEmpty() }
                                Segmented(
                                    tabs.map { it to it.name }, tab, { tab = it },
                                    counts = mapOf(PullTab.Bugs to bugs.count { it.open }, PullTab.Discussion to pull.discussion.size, PullTab.Changes to pull.changedFiles),
                                )
                            }
                        }
                        when (tab) {
                            PullTab.Overview -> overview(pull) { openLink(ctx, it) }
                            PullTab.Bugs -> item(key = "bugs") { Bugs(bugs, state, actions) }
                            PullTab.Discussion -> discussion(pull)
                            PullTab.Changes -> changes(state, onLoadDiff)
                        }
                    }
                }
            }
        }
        if (pull != null) {
            val fixable = state.fixable(bugs)
            if (tab == PullTab.Bugs && pull.open && fixable.isNotEmpty()) FixBar(fixable.size, state) { onFixAll(bugs) }
            else MergeBar(pull, state) { confirming = pull }
        }
    }
    confirming?.let { shown ->
        AntonSheet({ confirming = null }, "Merge #${shown.number} into ${shown.baseBranch}?", shown.title) {
            MergeConfirm(shown, { confirming = null }) { method -> confirming = null; onMerge(shown, method) }
        }
    }
}

@Composable
private fun PullHead(pull: PullDto) {
    val (tone, label) = prTone(pull.state)
    Column(Modifier.padding(horizontal = Space.Gutter).padding(top = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(pull.title, style = Type.Title, color = Anton.TextPrimary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Badge(label, tone)
            if (pull.approved && pull.open) Badge("Approved", Tone.Success)
            Text(pull.author, style = Type.Small, color = Anton.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(ageOf(pull.createdAt), style = Type.Num, color = Anton.TextTertiary)
            DiffNums(pull.additions, pull.deletions)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Lucide.GitBranch, null, tint = Anton.IconTertiary, modifier = Modifier.size(13.dp))
            Text(pull.headBranch, style = Type.Num, color = Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text("→ ${pull.baseBranch}", style = Type.Num, color = Anton.TextTertiary, maxLines = 1)
        }
    }
}

/** Failing first, then running: what needs you leads. */
private val CHECK_ORDER = listOf("failed", "pending", "passed", "skipped")

private fun LazyListScope.overview(pull: PullDto, onLink: (String) -> Unit) {
    if (pull.checks.isNotEmpty()) item(key = "checks") { Checks(pull.checks, onLink) }
    item(key = "description") {
        Column(Modifier.padding(horizontal = Space.Gutter).padding(top = 18.dp)) {
            Text("Description", style = Type.H3, color = Anton.TextPrimary, modifier = Modifier.padding(bottom = 8.dp))
            if (pull.body.isBlank()) Text("The pull request was opened without one.", style = Type.Small, color = Anton.TextTertiary)
            else Markdown(pull.body, colors = mdColors(Anton.TextSecondary), typography = mdType(), padding = mdPadding())
        }
    }
    if (pull.commits.isNotEmpty()) item(key = "commits") {
        Column(Modifier.padding(horizontal = Space.Gutter).padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Commits", style = Type.H3, color = Anton.TextPrimary)
            AntonCard(Modifier.fillMaxWidth()) {
                pull.commits.forEachIndexed { i, commit ->
                    if (i > 0) Hairline()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(commit.subject, style = Type.Small, color = Anton.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(commit.sha.take(7), style = Type.Num, color = Anton.TextTertiary)
                    }
                }
            }
        }
    }
}

@Composable
private fun Checks(checks: List<CheckDto>, onLink: (String) -> Unit) {
    var all by remember { mutableStateOf(false) }
    val sorted = checks.sortedBy { CHECK_ORDER.indexOf(it.status) }
    // Passing checks fold once there are many: they are not why you came.
    val shown = if (all || sorted.size <= 5) sorted else sorted.take(maxOf(3, sorted.count { it.status == "failed" || it.status == "pending" }))
    Column(Modifier.padding(horizontal = Space.Gutter), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Checks", style = Type.H3, color = Anton.TextPrimary, modifier = Modifier.alignByBaseline())
            Text(checksPhrase(checks), style = Type.Small, color = Anton.TextTertiary, modifier = Modifier.alignByBaseline())
        }
        AntonCard(Modifier.fillMaxWidth()) {
            shown.forEachIndexed { i, check ->
                if (i > 0) Hairline()
                val (icon, tint) = when (check.status) {
                    "passed" -> Lucide.CircleCheck to Anton.Success
                    "failed" -> Lucide.CircleX to Anton.Danger
                    "pending" -> Lucide.CircleDot to Anton.Warning
                    else -> Lucide.CircleDot to Anton.IconDisabled
                }
                Row(
                    Modifier.fillMaxWidth().then(if (check.url.isNotBlank()) Modifier.clickable(onClickLabel = "Open details") { onLink(check.url) } else Modifier)
                        .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(icon, check.status, tint = tint, modifier = Modifier.size(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(check.name, style = Type.Small, color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (check.summary.isNotBlank()) Text(check.summary, style = Type.Meta, color = Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (check.url.isNotBlank()) Icon(Lucide.ExternalLink, null, tint = Anton.IconDisabled, modifier = Modifier.size(13.dp))
                }
            }
            if (shown.size < sorted.size) {
                Hairline()
                Text("Show all ${sorted.size}", style = Type.SmallMedium, color = Anton.TextSecondary, modifier = Modifier.fillMaxWidth().clickable { all = true }.padding(horizontal = 14.dp, vertical = 13.dp))
            }
        }
    }
}

private enum class BugView { Open, Settled, All }

@Composable
private fun Bugs(bugs: List<FindingDto>, state: ReviewState, actions: FindingActions) {
    var view by remember { mutableStateOf(if (bugs.any { it.open }) BugView.Open else BugView.All) }
    var only by remember { mutableStateOf<String?>(null) }
    val open = bugs.count { it.open }
    val shown = bugs
        .filter { view == BugView.All || it.open == (view == BugView.Open) }
        .filter { only == null || (it.severity == only && !it.flag) }
        .bySeverity().sortedBy { !it.open }
    Column(Modifier.padding(horizontal = Space.Gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SeverityLadder(bugs, only) { only = it }
        Segmented(BugView.entries.map { it to it.name }, view, { view = it }, counts = mapOf(BugView.Open to open, BugView.Settled to bugs.size - open, BugView.All to bugs.size))
        state.error?.let { ErrorNotice(it) }
        if (shown.isNotEmpty()) FindingRows(shown, state, actions)
        else AntonCard(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Lucide.CircleCheck, null, tint = Anton.Success, modifier = Modifier.size(16.dp))
                Text(
                    when { only != null -> "None at this severity here."; view == BugView.Open -> "Nothing needs you: all ${bugs.size} settled."; else -> "Nothing settled yet." },
                    style = Type.Small, color = Anton.TextSecondary,
                )
            }
        }
    }
}

private fun LazyListScope.discussion(pull: PullDto) {
    if (pull.discussion.isEmpty()) item { EmptyState(Lucide.MessageSquare, "No discussion yet", "Comments and reviews on GitHub show up here.") }
    items(discussionThreads(pull.discussion), key = { it.first.id }) { (entry, replies) ->
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.Gutter).padding(bottom = 10.dp)) {
            AntonCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Entry(entry)
                    replies.forEach { Entry(it, Modifier.padding(start = 20.dp)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Entry(e: DiscussionDto, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(Anton.N500), contentAlignment = Alignment.Center) {
                Text(e.author.take(1).uppercase(), style = Type.Micro, color = Anton.TextPrimary)
            }
            Text(e.author, style = Type.SmallMedium, color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(ageOf(e.at), style = Type.Num, color = Anton.TextTertiary)
        }
        if (e.verdict != null || e.outdated || e.resolved) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            e.verdict?.let { Badge(it.replaceFirstChar { c -> c.uppercase() }, if (it == "approved") Tone.Success else Tone.Warning) }
            if (e.resolved) Badge("Resolved", Tone.Success)
            if (e.outdated) Badge("Outdated", Tone.Warning)
        }
        e.path?.takeIf { e.replyTo == null }?.let { Text(it.substringAfterLast('/') + e.line?.let { l -> ":$l" }.orEmpty(), style = Type.Num, color = Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (e.body.isNotBlank()) Markdown(e.body, colors = mdColors(Anton.TextSecondary), typography = mdType(small = true), padding = mdPadding())
    }
}

private fun LazyListScope.changes(state: ReviewState, onRetry: () -> Unit) {
    val files = state.diff
    when {
        files == null -> item { state.diffError?.let { Failed(it, onRetry) } ?: Reading("Reading the diff from GitHub") }
        files.isEmpty() -> item { EmptyState(Lucide.FileDiff, "No changes", "This pull request changes no files.") }
        else -> items(files, key = { it.path }) { file ->
            var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(files.size <= 2) }
            DiffFileSection(file, open) { open = !open }
        }
    }
}

@Composable
private fun Reading(text: String) {
    Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Spinner(14.dp)
        Text(text, style = Type.Small, color = Anton.TextTertiary)
    }
}

@Composable
private fun Failed(text: String, onRetry: () -> Unit) {
    Column(Modifier.padding(Space.Gutter), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ErrorNotice(text)
        AntonButton("Try again", onRetry, variant = ButtonVariant.Outline, icon = Lucide.RotateCcw)
    }
}

/* ── The bar at the bottom ── */

@Composable
private fun ActionBar(icon: ImageVector, tint: Color, title: String, sub: String, subColor: Color = Anton.TextTertiary, button: (@Composable () -> Unit)? = null) {
    Box(Modifier.fillMaxWidth().background(Anton.Panel).hairlineTop(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.contentWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(icon, null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(18.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = Type.BodyMedium, color = Anton.TextPrimary)
                    if (sub.isNotBlank()) Text(sub, style = Type.Small, color = subColor)
                }
            }
            button?.invoke()
        }
    }
}

@Composable
fun MergeBar(pull: PullDto, state: ReviewState, onMerge: () -> Unit) {
    if (pull.state == "merged") return ActionBar(
        Lucide.GitMerge, Anton.Merged, "Merged" + pull.mergedBy?.let { " by $it" }.orEmpty() + pull.mergedAt?.let { " · ${ageOf(it)}" }.orEmpty(), "${pull.headBranch} went into ${pull.baseBranch}.",
    )
    if (pull.state == "closed") return ActionBar(Lucide.CircleX, Anton.Danger, "Closed without merging", "")
    val blocked = pull.blocked(state.ownWork)
    val failing = pull.checks.any { it.status == "failed" }
    val running = pull.checks.any { it.status == "pending" }
    val (icon, tint, title) = when {
        state.mergeError != null -> Triple(Lucide.CircleAlert, Anton.Danger, if (state.uncertain) "Checking the merge" else "Not merged")
        blocked != null -> Triple(Lucide.CircleAlert, if (pull.mergeable == false && !pull.draft) Anton.Conflict else Anton.IconTertiary, "Not ready to merge")
        failing -> Triple(Lucide.CircleAlert, Anton.Danger, "Checks are failing")
        running -> Triple(Lucide.CircleDot, Anton.Warning, "Checks are running")
        else -> Triple(Lucide.CircleCheck, Anton.Success, "Ready to merge")
    }
    val sub = state.mergeError ?: blocked ?: (checksPhrase(pull.checks) + if (pull.approved) " · Approved" else "")
    ActionBar(icon, tint, title, sub, if (state.mergeError != null) Anton.DangerText else Anton.TextTertiary) {
        AntonButton(
            if (state.merging) "Merging…" else "Merge…", onMerge, Modifier.fillMaxWidth(), variant = if (failing || running) ButtonVariant.Outline else ButtonVariant.Primary,
            size = ButtonSize.Lg, icon = Lucide.GitMerge, enabled = blocked == null && !state.merging && !state.uncertain,
        )
    }
}

@Composable
private fun FixBar(count: Int, state: ReviewState, onFix: () -> Unit) {
    val bugs = if (count == 1) "1 bug to fix" else "$count bugs to fix"
    ActionBar(Lucide.Wrench, Anton.IconSecondary, bugs, if (state.working) "Anton is replying, so they wait for the next reply." else "Anton checks each one first, then fixes the ones that hold.") {
        AntonButton(
            when { state.sendingFixes -> "Sending…"; state.working -> "Queue all for the next reply"; count == 1 -> "Fix with Anton"; else -> "Fix all $count" }, onFix,
            Modifier.fillMaxWidth(), size = ButtonSize.Lg, icon = Lucide.Wrench, enabled = !state.sendingFixes,
        )
    }
}

/** A merge cannot be undone, so it is confirmed with its method in sight. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MergeConfirm(pull: PullDto, onCancel: () -> Unit, onMerge: (String) -> Unit) {
    var method by remember { mutableStateOf("squash") }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AntonCard(Modifier.fillMaxWidth()) {
            METHODS.forEachIndexed { i, (id, label) ->
                if (i > 0) Hairline()
                Row(
                    Modifier.fillMaxWidth().background(if (method == id) Anton.Pressed else Color.Transparent)
                        .clickable(role = androidx.compose.ui.semantics.Role.RadioButton) { method = id }.heightIn(min = 48.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, style = Type.Body, color = Anton.TextPrimary, modifier = Modifier.weight(1f))
                    if (method == id) Icon(Lucide.Check, "Selected", tint = Anton.Accent, modifier = Modifier.size(16.dp))
                }
            }
        }
        val failed = pull.checks.count { it.status == "failed" }
        val running = pull.checks.count { it.status == "pending" }
        if (failed > 0) ErrorNotice(if (failed == 1) "1 check is failing." else "$failed checks are failing.")
        else if (running > 0) Text(if (running == 1) "1 check is still running." else "$running checks are still running.", style = Type.Small, color = Anton.WarningText)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AntonButton("Cancel", onCancel, Modifier.weight(1f), variant = ButtonVariant.Outline, size = ButtonSize.Lg)
            AntonButton(when (method) { "squash" -> "Squash and merge"; "rebase" -> "Rebase and merge"; else -> "Merge" }, { onMerge(method) }, Modifier.weight(2.2f), size = ButtonSize.Lg)
        }
    }
}
