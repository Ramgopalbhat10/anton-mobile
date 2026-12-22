package `in`.mrgb.anton.ui.components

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import `in`.mrgb.anton.data.api.MailApprovalDto
import `in`.mrgb.anton.data.api.ToolApprovalDto
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Lucide
import `in`.mrgb.anton.ui.theme.Radius
import `in`.mrgb.anton.ui.theme.Type

/** What a thread's approval cards read and call; [busy] and [errors] are by approval id. */
data class ApprovalDesk(
    val tools: List<ToolApprovalDto> = emptyList(),
    val mails: List<MailApprovalDto> = emptyList(),
    val busy: Set<String> = emptySet(),
    val errors: Map<String, String> = emptyMap(),
    val decide: (id: String, yes: Boolean) -> Unit = { _, _ -> },
)

val LocalApprovals = compositionLocalOf { ApprovalDesk() }

@Composable
fun ApprovalCard(id: String) {
    val desk = LocalApprovals.current
    val busy = id in desk.busy
    desk.tools.firstOrNull { it.id == id }?.let { ToolApprovalCard(it, busy, desk.errors[id]) { yes -> desk.decide(id, yes) } }
    desk.mails.firstOrNull { it.id == id }?.let { MailApprovalCard(it, busy, desk.errors[id]) { yes -> desk.decide(id, yes) } }
}

/** src/web/components/thread/tool-approval-card.tsx */
@Composable
fun ToolApprovalCard(a: ToolApprovalDto, busy: Boolean, error: String?, onDecide: (Boolean) -> Unit) {
    if (a.state != "pending" && a.state != "running") return SettledTool(a)
    val running = busy || a.state == "running"
    Callout(waiting = true) {
        Head(Lucide.Plug, "Run this on ${a.service}?", a.action, mono = true)
        Well(a.argsText, 180.dp, mono = true)
        Text(error ?: "Nothing runs until you press Run.", style = Type.Small, color = if (error != null) Anton.DangerText else Anton.TextTertiary)
        Answers("Don't run", if (running) "Running…" else "Run", !running, onDecide)
    }
}

/** src/web/components/thread/mail-card.tsx */
@Composable
fun MailApprovalCard(a: MailApprovalDto, busy: Boolean, error: String?, onDecide: (Boolean) -> Unit) {
    val pending = a.state == "pending" || a.state == "sending"
    val sending = busy || a.state == "sending"
    Callout(waiting = pending) {
        Head(Lucide.Send, a.subject.ifBlank { "(no subject)" }, if (pending) "The agent asks to send this from Gmail" else "Email from Gmail")
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Address("To", a.to); Address("Cc", a.cc); Address("Bcc", a.bcc)
        }
        Well(a.body, if (pending) 320.dp else 120.dp)
        error?.let { Text(it, style = Type.Small, color = Anton.DangerText) }
        when (a.state) {
            "sent" -> Text("Sent", style = Type.Small, color = Anton.SuccessText)
            "declined" -> Text("Not sent", style = Type.Small, color = Anton.TextTertiary)
            "changed" -> Text("The draft changed after you were shown it, so it was not sent.", style = Type.Small, color = Anton.WarningText)
        }
        if (pending) Answers("Don't send", if (sending) "Sending…" else "Send", !sending, onDecide)
    }
}

@Composable
private fun Callout(waiting: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(Radius.Card)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (waiting) Anton.WarningBg else Anton.CardBg)
            .border(1.dp, if (waiting) Anton.WarningBorder else Anton.CardBorder, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
    )
}

@Composable
private fun Head(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, mono: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, null, tint = Anton.IconSecondary, modifier = Modifier.padding(top = 2.dp).size(18.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.BodyMedium, color = Anton.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, style = if (mono) Type.Num else Type.Small, color = Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Address(label: String, who: List<String>) {
    if (who.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = Type.Small, color = Anton.TextTertiary, modifier = Modifier.width(32.dp))
        Text(who.joinToString(", "), style = Type.Small, color = Anton.TextPrimary, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Well(text: String, max: Dp, mono: Boolean = false, color: Color = Anton.TextSecondary) {
    val shape = RoundedCornerShape(Radius.Control)
    Box(Modifier.fillMaxWidth().heightIn(max = max).clip(shape).background(Anton.Panel).border(1.dp, Anton.BorderSubtle, shape).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 9.dp)) {
        Text(text, style = if (mono) Type.Code else Type.Small, color = color)
    }
}

@Composable
private fun Answers(no: String, yes: String, enabled: Boolean, onDecide: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AntonButton(no, { onDecide(false) }, Modifier.weight(1f), variant = ButtonVariant.Outline, size = ButtonSize.Lg, enabled = enabled)
        AntonButton(yes, { onDecide(true) }, Modifier.weight(1f), size = ButtonSize.Lg, enabled = enabled)
    }
}

/** Once answered it folds to one line; what was sent and what came back open on demand. */
@Composable
private fun SettledTool(a: ToolApprovalDto) {
    var open by remember(a.id) { mutableStateOf(false) }
    val (verb, icon, tone) = when (a.state) {
        "done" -> Triple("Ran", Lucide.Check, Anton.SuccessText)
        "declined" -> Triple("Did not run", Lucide.X, Anton.TextTertiary)
        else -> Triple("Failed to run", Lucide.X, Anton.DangerText)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Control)).clickable { open = !open }.heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, null, tint = tone, modifier = Modifier.size(14.dp))
            Text("$verb ${a.action} on ${a.service}", style = Type.Small, color = Anton.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(if (open) Lucide.ChevronDown else Lucide.ChevronRight, if (open) "Collapse" else "Expand", tint = Anton.IconTertiary, modifier = Modifier.size(14.dp))
        }
        if (open) {
            Text("Sent", style = Type.Meta, color = Anton.TextTertiary)
            Well(a.argsText, 240.dp, mono = true)
            if (a.state == "done") a.result?.let { Text("Result", style = Type.Meta, color = Anton.TextTertiary); Well(it, 240.dp, mono = true) }
            if (a.state == "failed") { Text("Error", style = Type.Meta, color = Anton.TextTertiary); Well(a.error ?: "No reason given.", 240.dp, mono = true, color = Anton.DangerText) }
        }
    }
}
