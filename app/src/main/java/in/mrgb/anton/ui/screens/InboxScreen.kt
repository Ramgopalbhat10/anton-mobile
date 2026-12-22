package `in`.mrgb.anton.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import `in`.mrgb.anton.data.api.InboxDto
import `in`.mrgb.anton.data.api.NoticeDto
import `in`.mrgb.anton.data.api.PartDto
import `in`.mrgb.anton.data.api.inboxDays
import `in`.mrgb.anton.ui.components.*
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Lucide
import `in`.mrgb.anton.ui.theme.Radius
import `in`.mrgb.anton.ui.theme.Space
import `in`.mrgb.anton.ui.theme.Type
import `in`.mrgb.anton.vm.InboxAnswer

private class Look(val label: String, val icon: ImageVector, val tint: Color)

/** src/web/components/pages/inbox-page.tsx `LOOK`. */
private fun lookOf(kind: String): Look = when (kind) {
    "question" -> Look("Asked you", Lucide.MessageCircleQuestion, Anton.Warning)
    "plan" -> Look("Plan ready", Lucide.ListTodo, Anton.Warning)
    "approval" -> Look("Needs approval", Lucide.Shield, Anton.Warning)
    "replied" -> Look("Replied", Lucide.MessageSquare, Anton.IconTertiary)
    "done" -> Look("Done", Lucide.CircleCheck, Anton.Success)
    "merged" -> Look("Merged", Lucide.GitPullRequest, Anton.Merged)
    "failed" -> Look("Failed", Lucide.X, Anton.Danger)
    "checks-failed" -> Look("Checks failed", Lucide.X, Anton.Danger)
    "budget" -> Look("Spending cap", Lucide.X, Anton.Danger)
    "sandbox-ready" -> Look("Sandbox created", Lucide.Server, Anton.IconTertiary)
    "sandbox-stopped" -> Look("Sandbox stopped", Lucide.Server, Anton.IconTertiary)
    "sandbox-failed" -> Look("Sandbox failed", Lucide.Server, Anton.Danger)
    else -> Look("Update", Lucide.Inbox, Anton.IconTertiary)
}

private val CATEGORIES = listOf("needs-you" to "Needs you", "replies" to "Replies", "done" to "Done", "failures" to "Failures", "sandboxes" to "Sandboxes")

@Composable
fun InboxScreen(
    inbox: InboxDto,
    loaded: Boolean,
    error: String?,
    placeOf: (NoticeDto) -> String,
    onRefresh: () -> Unit,
    onOpen: (NoticeDto) -> Unit,
    onReadAll: () -> Unit,
    tabIndex: Int,
    onNav: (Int) -> Unit,
    onNew: () -> Unit = {},
) {
    var unreadOnly by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf<String?>(null) }
    val rows = inbox.notifications.filter { !unreadOnly || !it.read }
    val shown = rows.filter { category == null || it.category == category }
    Column(Modifier.fillMaxSize().background(Anton.Panel)) {
        AppBar("Inbox") {
            if (inbox.notifications.any { !it.read }) AntonButton("Mark all read", onReadAll, variant = ButtonVariant.Ghost, size = ButtonSize.Sm, icon = Lucide.Check)
        }
        if (error != null && !loaded) ErrorNotice("Can't reach the server. ${error.take(120)}", Modifier.padding(horizontal = Space.Gutter, vertical = 10.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.Gutter, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Unread", null, on = unreadOnly, check = true) { unreadOnly = !unreadOnly }
            CATEGORIES.forEach { (id, label) ->
                Pill(label, rows.count { it.category == id }, on = category == id) { category = if (category == id) null else id }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            AntonRefreshBox(onRefresh, Modifier.contentWidth().fillMaxHeight()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    inboxDays(shown).forEach { (day, group) ->
                        item(key = "d-$day") { SectionLabel(day, group.size) }
                        items(group, key = { it.id }) { NoticeRow(it, placeOf(it), onOpen) }
                    }
                    if (loaded && shown.isEmpty()) item {
                        if (unreadOnly || category != null) EmptyState(Lucide.Inbox, "Nothing matches", "Clear a filter to see the rest.")
                        else EmptyState(Lucide.Inbox, "Nothing yet", "Questions, plans and finished tasks show up here.")
                    }
                }
            }
        }
        BottomBar(tabIndex, onNav, onNew)
    }
}

@Composable
private fun NoticeRow(n: NoticeDto, place: String, onOpen: (NoticeDto) -> Unit) {
    val look = lookOf(n.kind)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp).clip(RoundedCornerShape(Radius.Card)).clickable { onOpen(n) }.padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(look.icon, null, tint = look.tint, modifier = Modifier.padding(top = 3.dp).size(15.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(n.title.ifBlank { "Untitled" }, style = Type.BodyMedium, color = if (n.read) Anton.TextSecondary else Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (!n.read) Box(Modifier.size(6.dp).clip(CircleShape).background(Anton.Accent))
                Text(ageOf(n.createdAt), style = Type.Num, color = Anton.TextDisabled)
            }
            if (n.body.isNotBlank()) Text(n.body, style = Type.Small, color = Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${look.label} · $place", style = Type.Meta, color = Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun InboxAnswerSheet(a: InboxAnswer, onAnswer: (String) -> Unit, onApprove: () -> Unit, onOpenTask: () -> Unit, onDismiss: () -> Unit) {
    AntonSheet(onDismiss = onDismiss, title = a.notice.title.ifBlank { "Untitled" }, subtitle = lookOf(a.notice.kind).label) {
        InboxAnswerBody(a, onAnswer, onApprove, onOpenTask)
    }
}

/** src/web/components/pages/inbox-answer.tsx, outside its sheet so screenshots can render it. */
@Composable
fun InboxAnswerBody(a: InboxAnswer, onAnswer: (String) -> Unit, onApprove: () -> Unit, onOpenTask: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val task = a.task
        val kind = a.notice.kind
        when {
            a.sent != null -> Note(a.sent, Anton.Accent)
            !a.loaded -> Spinner(14.dp)
            kind == "approval" -> {
                val tools = a.desk.tools.filter { it.state == "pending" || it.state == "running" }
                val mails = a.desk.mails.filter { it.state == "pending" || it.state == "sending" }
                if (tools.isEmpty() && mails.isEmpty()) Note("Nothing here waits on you any more.")
                else CompositionLocalProvider(LocalApprovals provides a.desk) { (tools.map { it.id } + mails.map { it.id }).forEach { key(it) { ApprovalCard(it) } } }
            }
            task == null -> Unit
            task.working -> Note("Anton is working on this task now.")
            kind == "plan" && !task.planReady -> Note("This plan was already approved or changed.")
            kind == "question" && task.asking.isNullOrBlank() -> Note("This question was already answered.")
            kind == "plan" -> {
                PlanCard(PartDto(type = "plan", text = task.plan)) { Markdown(it, colors = mdColors(), typography = mdType(), padding = mdPadding()) }
                AntonButton(if (a.sending) "Sending…" else "Approve and build", onApprove, Modifier.fillMaxWidth(), size = ButtonSize.Lg, icon = Lucide.Check, enabled = !a.sending)
                AnswerField("Ask for changes", "What should change in the plan?", "Send changes", !a.sending, onAnswer)
            }
            else -> {
                Text(a.ask?.question?.ifBlank { null } ?: task.asking.orEmpty(), style = Type.Body, color = Anton.TextPrimary)
                val options = a.ask?.options.orEmpty()
                if (options.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEachIndexed { i, option -> OptionRow(i + 1, option.label, option.hint, !a.sending) { onAnswer(option.label) } }
                }
                AnswerField(if (options.isEmpty()) "Your answer" else "Or write your own answer", "Type your answer. Anton picks up from here.", "Send answer", !a.sending, onAnswer)
            }
        }
        a.error?.let { Text(it, style = Type.Small, color = Anton.DangerText) }
        AntonButton("Open thread", onOpenTask, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost)
    }
}

@Composable
private fun Note(text: String, dot: Color = Anton.N500) {
    AntonCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(dot))
            Text(text, style = Type.Small, color = Anton.TextPrimary)
        }
    }
}

@Composable
private fun OptionRow(number: Int, label: String, hint: String?, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Radius.Card)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(shape).border(1.dp, Anton.BorderDefault, shape).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("$number", style = Type.Num, color = Anton.TextTertiary)
        Column(Modifier.weight(1f)) {
            Text(label, style = Type.Small, color = Anton.TextPrimary)
            hint?.let { Text(it, style = Type.Meta, color = Anton.TextTertiary) }
        }
    }
}

@Composable
private fun AnswerField(label: String, placeholder: String, submit: String, enabled: Boolean, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = Type.SmallMedium, color = Anton.TextSecondary)
        AntonInput(text, { text = it }, placeholder = placeholder, modifier = Modifier.fillMaxWidth())
        AntonButton(submit, { onSend(text) }, Modifier.fillMaxWidth(), variant = ButtonVariant.Outline, enabled = enabled && text.isNotBlank())
    }
}
