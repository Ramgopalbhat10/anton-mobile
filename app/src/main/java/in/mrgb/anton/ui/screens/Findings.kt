package `in`.mrgb.anton.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.m3.Markdown
import `in`.mrgb.anton.data.api.FindingDto
import `in`.mrgb.anton.data.api.SEVERITIES
import `in`.mrgb.anton.data.api.Stance
import `in`.mrgb.anton.ui.components.*
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Lucide
import `in`.mrgb.anton.ui.theme.Radius
import `in`.mrgb.anton.ui.theme.Type
import `in`.mrgb.anton.vm.ReviewState

/* ── What a review found — src/web/components/workspace/bugs.tsx ── */

/** What a finding's row can do. */
class FindingActions(
    val fix: (FindingDto) -> Unit = {},
    val status: (FindingDto, String) -> Unit = { _, _ -> },
    val quote: (FindingDto) -> Unit = {},
)

private fun toneOf(severity: String): Color = when (severity) {
    "critical" -> Anton.Danger
    "high" -> Anton.Conflict
    "medium" -> Anton.Warning
    else -> Anton.Info
}

private fun labelOf(severity: String) = severity.replaceFirstChar { it.uppercase() }

/** Four rising bars, lit up to the severity, so it never rests on colour alone. */
@Composable
fun SeverityBars(severity: String, muted: Boolean = false, size: Dp = 12.dp) {
    val lit = 4 - SEVERITIES.indexOf(severity).coerceIn(0, 3)
    Row(
        Modifier.height(size).clearAndSetSemantics { contentDescription = "${labelOf(severity)} severity" },
        horizontalArrangement = Arrangement.spacedBy(1.5.dp), verticalAlignment = Alignment.Bottom,
    ) {
        for (bar in 1..4) Box(
            Modifier.width(2.5.dp).fillMaxHeight(0.25f * bar).clip(RoundedCornerShape(1.dp))
                .background(if (bar > lit) Anton.Pressed else if (muted) Anton.TextDisabled else toneOf(severity)),
        )
    }
}

/** One column a severity with its open count; tapping one shows only it. Flags carry no weight here. */
@Composable
fun SeverityLadder(findings: List<FindingDto>, only: String?, onOnly: (String?) -> Unit) {
    val bugs = findings.filter { !it.flag }
    AntonCard(Modifier.fillMaxWidth()) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            SEVERITIES.forEachIndexed { i, severity ->
                val all = bugs.filter { it.severity == severity }
                val left = all.count { it.open }
                val on = only == severity
                if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Anton.BorderSubtle))
                Column(
                    Modifier.weight(1f).background(if (on) Anton.Pressed else Color.Transparent)
                        .clickable(enabled = all.isNotEmpty()) { onOnly(if (on) null else severity) }
                        .semantics { selected = on }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        SeverityBars(severity, muted = left == 0, size = 10.dp)
                        Text(labelOf(severity), style = Type.Micro, color = if (on) Anton.TextPrimary else Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$left", style = Type.Title, color = if (left > 0) toneOf(severity) else Anton.TextDisabled, modifier = Modifier.alignByBaseline())
                        if (all.size > left) Text("/ ${all.size}", style = Type.Micro, color = Anton.TextTertiary, modifier = Modifier.alignByBaseline())
                    }
                }
            }
        }
    }
}

/** Findings as one card of rows; [first] starts open. */
@Composable
fun FindingRows(findings: List<FindingDto>, state: ReviewState, actions: FindingActions, first: String? = null) {
    var open by remember(first) { mutableStateOf(first) }
    AntonCard(Modifier.fillMaxWidth()) {
        findings.forEachIndexed { i, finding ->
            key(finding.id) {
                if (i > 0) Hairline()
                FindingRow(finding, state, actions, open == finding.id) { open = if (open == finding.id) null else finding.id }
            }
        }
    }
}

@Composable
private fun FindingRow(f: FindingDto, state: ReviewState, actions: FindingActions, open: Boolean, onToggle: () -> Unit) {
    val stance = state.stanceOf(f)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Collapse" else "Expand", onClick = onToggle).padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.padding(top = 5.dp).width(14.dp)) {
                if (f.flag) Icon(Lucide.Flag, null, tint = if (f.open) Anton.IconSecondary else Anton.IconDisabled, modifier = Modifier.size(13.dp))
                else SeverityBars(f.severity, muted = !f.open && stance != Stance.Queued)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(f.title, style = Type.BodyMedium, color = if (f.open) Anton.TextPrimary else Anton.TextTertiary, maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(f.ref, style = Type.Num, color = Anton.TextSecondary, maxLines = 1)
                    when {
                        f.kind == "security" -> Badge("Security", if (f.open) Tone.Danger else Tone.Neutral)
                        f.flag -> Badge(if (f.kind == "check") "Check this" else "FYI", if (f.kind == "check" && f.open) Tone.Warning else Tone.Neutral)
                    }
                    StanceBadge(f, stance)
                    f.place?.let { Text(it.substringAfterLast('/'), style = Type.Num, color = Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)) }
                }
            }
            Icon(if (open) Lucide.ChevronDown else Lucide.ChevronRight, null, tint = Anton.IconDisabled, modifier = Modifier.padding(top = 3.dp).size(15.dp))
        }
        if (open) FindingBody(f, state, stance, actions)
    }
}

/** Nothing while it simply waits for you. */
@Composable
private fun StanceBadge(f: FindingDto, stance: Stance) {
    val who = if (f.resolvedBy == "user") "you" else "Anton"
    when (stance) {
        Stance.Fixing -> Badge("Anton is fixing", Tone.Accent)
        Stance.Queued -> Badge("Next reply", Tone.Accent)
        Stance.Asks -> Badge("Asks you", Tone.Warning)
        Stance.Fixed -> Badge("Fixed by $who", Tone.Success)
        Stance.Invalid -> Badge("Invalid · $who")
        Stance.Yours -> Unit
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FindingBody(f: FindingDto, state: ReviewState, stance: Stance, actions: FindingActions) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        f.place?.let { Text(it, style = Type.Num, color = Anton.TextTertiary) }
        Markdown(f.body, colors = mdColors(Anton.TextSecondary), typography = mdType(small = true), padding = mdPadding())
        f.exploit?.let { Said("Exploit path", it, Anton.DangerText) }
        if (f.repro != null) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Reproduction · a fix must turn it green", style = Type.Meta, color = Anton.TextTertiary)
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Control)).background(Anton.WellBg).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 9.dp)) {
                Text(f.repro.trim(), style = Type.Code, color = Anton.TextSecondary, maxLines = 24, softWrap = false)
            }
        }
        f.second?.let { Said("Second opinion ${when (it.verdict) { "agree" -> "agrees"; "disagree" -> "disagrees"; else -> "is unsure" }}", it.note) }
        f.note?.let { Said(if (f.resolvedBy == "user") "Your reason" else "Anton", it) }
        when (stance) {
            Stance.Fixing -> Waiting("Anton is fixing this in the reply now. It is yours again if the reply ends without settling it.")
            Stance.Queued -> Waiting("Goes to Anton when this reply ends, in one message with any other queued fixes.")
            else -> Unit
        }
        val fixable = state.ownWork && (stance == Stance.Yours || stance == Stance.Asks || (stance == Stance.Invalid && f.resolvedBy == "agent"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (stance == Stance.Queued) AntonButton("Take out of the queue", { actions.fix(f) }, variant = ButtonVariant.Outline, size = ButtonSize.Md, icon = Lucide.RotateCcw)
            if (stance == Stance.Asks) AntonButton("Reply", { actions.quote(f) }, icon = Lucide.MessageSquare)
            if (fixable) AntonButton(
                when { state.working -> "Fix after this reply"; stance == Stance.Invalid -> "Fix anyway"; else -> "Fix with Anton" }, { actions.fix(f) },
                variant = if (stance == Stance.Yours && !f.flag) ButtonVariant.Primary else ButtonVariant.Outline, icon = Lucide.Wrench, enabled = !state.sendingFixes,
            )
            if (stance != Stance.Asks) AntonButton("Quote in chat", { actions.quote(f) }, variant = ButtonVariant.Outline, icon = Lucide.MessageSquare)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            // The reply that owns it answers it; a verdict from you meanwhile would race that answer.
            if (stance != Stance.Fixing) Segmented(listOf("open" to "Open", "fixed" to "Fixed", "invalid" to "Invalid"), f.status, { actions.status(f, it) })
            else Spacer(Modifier.width(1.dp))
            f.url?.let { url -> GhostIconButton(Lucide.Github, "View on GitHub", iconSize = 18.dp) { openLink(ctx, url) } }
        }
    }
}

@Composable
private fun Said(who: String, text: String, tone: Color = Anton.TextPrimary) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(who, style = Type.SmallMedium, color = tone)
        Text(text, style = Type.Small, color = Anton.TextSecondary)
    }
}

@Composable
private fun Waiting(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(Anton.Accent))
        Text(text, style = Type.Small, color = Anton.TextTertiary)
    }
}

internal fun openLink(ctx: android.content.Context, url: String) {
    runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
}
