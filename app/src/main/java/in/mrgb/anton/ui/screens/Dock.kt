package `in`.mrgb.anton.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.mrgb.anton.data.api.FileDiff
import `in`.mrgb.anton.data.api.Stance
import `in`.mrgb.anton.data.api.TodoDto
import `in`.mrgb.anton.data.api.bySeverity
import `in`.mrgb.anton.ui.components.*
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Lucide
import `in`.mrgb.anton.ui.theme.Radius
import `in`.mrgb.anton.ui.theme.Type
import `in`.mrgb.anton.vm.ReviewState

private enum class Drawer { Todos, Bugs, Queue }

/** How far the dock's ledge runs under the composer, so the two read as one piece. */
val DockTuck = 12.dp

/**
 * What the task has in hand, on a ledge tucked under the composer (src/web/components/composer/composer-dock.tsx):
 * the step under way on the left, then its changes, its open bugs and the fixes queued for the next reply.
 */
@Composable
fun ComposerDock(
    todos: List<TodoDto>,
    working: Boolean,
    diffs: List<FileDiff>,
    review: ReviewState,
    actions: FindingActions,
    onChanges: () -> Unit,
    onAllBugs: (() -> Unit)?,
    onSendQueue: () -> Unit,
    onClearQueue: () -> Unit,
) {
    val bugs = review.findings.filter { it.open }.bySeverity()
    if (todos.isEmpty() && diffs.isEmpty() && bugs.isEmpty() && review.queue.isEmpty()) return
    var open by remember { mutableStateOf<Drawer?>(null) }
    val done = todos.count { it.status == "completed" }
    val current = todos.firstOrNull { it.status == "in_progress" }
    val shape = RoundedCornerShape(topStart = Radius.Dialog, topEnd = Radius.Dialog)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Anton.Canvas).border(1.dp, Anton.BorderSubtle, shape).padding(start = 4.dp, end = 4.dp, bottom = DockTuck).height(42.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (todos.isNotEmpty()) DockItem("To-dos: $done of ${todos.size} done" + current?.let { ". Now: ${it.content}" }.orEmpty(), { open = Drawer.Todos }, if (current != null) Modifier.weight(1f) else Modifier) {
            TodoProgress(done, todos.size)
            Text("$done/${todos.size}", style = Type.Num, color = Anton.TextSecondary, maxLines = 1)
            current?.let { Text(it.content, style = Type.Small, color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (current == null) Spacer(Modifier.weight(1f))
        if (diffs.isNotEmpty()) {
            val added = diffs.sumOf { it.added }
            val removed = diffs.sumOf { it.removed }
            DockItem("Changes: ${diffs.size} ${if (diffs.size == 1) "file" else "files"}, $added additions, $removed deletions", onChanges) {
                Icon(Lucide.FileDiff, null, tint = Anton.IconTertiary, modifier = Modifier.size(14.dp))
                DiffNums(added, removed)
            }
        }
        if (bugs.isNotEmpty()) DockItem("Open bugs: ${bugs.size}", { open = Drawer.Bugs }) {
            SeverityBars(bugs.first().severity)
            Text("${bugs.size}", style = Type.Num, color = Anton.TextSecondary)
        }
        if (review.queue.isNotEmpty()) DockItem("Queued fixes: ${review.queue.size}" + if (review.held) ", waiting for you" else "", { open = Drawer.Queue }) {
            val tint = if (review.held) Anton.Warning else Anton.AccentHover
            Icon(Lucide.Wrench, null, tint = tint, modifier = Modifier.size(14.dp))
            Text("${review.queue.size}", style = Type.Num, color = tint)
        }
    }
    when (open) {
        Drawer.Todos -> if (todos.isNotEmpty()) AntonSheet({ open = null }, "To-dos", "$done of ${todos.size} done") { TodoList(todos, working) }
        Drawer.Bugs -> if (bugs.isNotEmpty()) AntonSheet({ open = null }, "Open bugs", bugs.count { review.stanceOf(it) == Stance.Fixing }.takeIf { it > 0 }?.let { "Anton is fixing $it" }) {
            BugsDrawer(review, FindingActions(actions.fix, actions.status) { open = null; actions.quote(it) }, onAllBugs?.let { all -> { open = null; all() } })
        }
        Drawer.Queue -> if (review.queue.isNotEmpty()) AntonSheet(
            { open = null }, if (review.held) "Anton asked you something first" else "Queued for the next reply",
            if (review.held) "Answer it, or send these now." else "They go to Anton as one message when this reply ends.",
        ) { QueueDrawer(review, actions, onSendQueue, onClearQueue) }
        null -> Unit
    }
}

/** The bugs sheet's body, apart from the sheet so snapshots can render it. */
@Composable
fun ColumnScope.BugsDrawer(review: ReviewState, actions: FindingActions, onAll: (() -> Unit)?) {
    Column(
        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        review.error?.let { ErrorNotice(it) }
        FindingRows(review.findings.filter { it.open }.bySeverity(), review, actions)
        onAll?.let { AntonButton("See all in the pull request", it, Modifier.fillMaxWidth(), variant = ButtonVariant.Outline, icon = Lucide.GitPullRequest) }
    }
}

@Composable
private fun ColumnScope.QueueDrawer(review: ReviewState, actions: FindingActions, onSend: () -> Unit, onClear: () -> Unit) {
    Column(
        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AntonCard(Modifier.fillMaxWidth()) {
            review.queue.mapNotNull { n -> review.findings.firstOrNull { it.number == n } }.forEachIndexed { i, f ->
                if (i > 0) Hairline()
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SeverityBars(f.severity)
                    Text(f.ref, style = Type.Num, color = Anton.TextTertiary)
                    Text(f.title, style = Type.Small, color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    GhostIconButton(Lucide.X, "Take ${f.ref} out of the queue", iconSize = 16.dp) { actions.fix(f) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AntonButton("Clear", onClear, Modifier.weight(1f), variant = ButtonVariant.Outline)
            if (review.held) AntonButton("Send now", onSend, Modifier.weight(1f), enabled = !review.sendingFixes)
        }
    }
}

@Composable
private fun DockItem(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxHeight().clip(RoundedCornerShape(Radius.Control)).clickable(onClick = onClick)
            .clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { onClick(); true } }
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp), content = content,
    )
}
