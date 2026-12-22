package `in`.mrgb.anton.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import `in`.mrgb.anton.data.api.AUTO_MODEL
import `in`.mrgb.anton.data.api.Attachments
import `in`.mrgb.anton.data.api.FileDiff
import `in`.mrgb.anton.data.api.JoinDto
import `in`.mrgb.anton.data.api.MessageDto
import `in`.mrgb.anton.data.api.OutgoingDraft
import `in`.mrgb.anton.data.api.Outputs
import `in`.mrgb.anton.data.api.ModelDto
import `in`.mrgb.anton.data.api.PartDto
import `in`.mrgb.anton.data.api.SessionBundleDto
import `in`.mrgb.anton.data.api.SettlementDto
import `in`.mrgb.anton.data.api.TodoDto
import `in`.mrgb.anton.data.api.placeJoined
import `in`.mrgb.anton.ui.components.*
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Lucide
import `in`.mrgb.anton.ui.theme.Radius
import `in`.mrgb.anton.ui.theme.Space
import `in`.mrgb.anton.ui.theme.Type
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Lets an ask card send the picked option as the reply, wherever the transcript is shown. */
val LocalAnswer = staticCompositionLocalOf<((String) -> Unit)?> { null }
val LocalAnswerEnabled = staticCompositionLocalOf { true }

@Composable
fun ThreadScreen(
    bundle: SessionBundleDto?,
    messages: List<MessageDto>,
    diffs: List<FileDiff>,
    models: List<ModelDto>,
    reasoning: String?,
    sending: Boolean,
    webUrl: String,
    joins: List<JoinDto> = emptyList(),
    settlements: List<SettlementDto> = emptyList(),
    todos: List<TodoDto> = emptyList(),
    skills: List<`in`.mrgb.anton.data.api.TaskSkillDto> = emptyList(),
    onBack: () -> Unit,
    onSend: (String, OutgoingDraft) -> Unit,
    onAbort: () -> Unit,
    onStop: () -> Unit,
    onModel: (model: String, reasoning: String?) -> Unit,
    onLoadModels: () -> Unit,
    draft: MessageDraft = remember { MessageDraft() },
    onAnswer: (String) -> Unit = { onSend(it, OutgoingDraft()) },
    initialShowDiffs: Boolean = false,
    older: `in`.mrgb.anton.data.api.ConversationWindow.Older = `in`.mrgb.anton.data.api.ConversationWindow.Older(),
    onLoadOlder: () -> Unit = {},
    approval: `in`.mrgb.anton.vm.ThreadViewModel.Approval? = null,
    onApprovePlan: () -> Unit = {},
    desk: ApprovalDesk = ApprovalDesk(),
    onAuto: Boolean = false,
    review: `in`.mrgb.anton.vm.ReviewState = `in`.mrgb.anton.vm.ReviewState(),
    findingActions: FindingActions = FindingActions(),
    onOpenPull: (url: String?, bugs: Boolean) -> Unit = { _, _ -> },
    onSendQueue: () -> Unit = {},
    onClearQueue: () -> Unit = {},
) {
    val s = bundle?.session
    var menu by remember { mutableStateOf(false) }
    var showDiffs by remember(initialShowDiffs) { mutableStateOf(initialShowDiffs) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val short = typingInShortWindow()
    Column(Modifier.fillMaxSize().background(Anton.Panel)) {
        if (!short) Row(
            Modifier.fillMaxWidth().hairlineBottom().heightIn(min = 56.dp).padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GhostIconButton(Lucide.ChevronLeft, "Back", tint = Anton.IconSecondary, iconSize = 20.dp, onClick = onBack)
            Spacer(Modifier.width(4.dp))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                s?.let {
                    StateGlyph(it.glyph())
                    Spacer(Modifier.width(8.dp))
                    Text(it.title.ifBlank { "Untitled" }, style = Type.BodyMedium.copy(fontSize = 15.5.sp), color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    Text(it.glyph().label, style = Type.Meta, color = Anton.TextTertiary, maxLines = 1)
                }
            }
            Box {
                GhostIconButton(Lucide.Ellipsis, "More", tint = if (menu) Anton.TextPrimary else Anton.IconTertiary) { menu = true }
                AntonDropdown(expanded = menu, onDismiss = { menu = false }, alignEnd = true, minWidth = 200.dp) {
                    val taskMenu = LocalTaskMenu.current
                    if (s != null && taskMenu != null) {
                        MenuItem("Rename, pin, move…", icon = Lucide.Pencil, onClick = { menu = false; taskMenu(s) })
                        MenuSeparator()
                    }
                    MenuItem("Open in web", icon = Lucide.ExternalLink, onClick = {
                        menu = false
                        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(webUrl)))
                    })
                    MenuItem("Copy link", icon = Lucide.Copy, onClick = {
                        menu = false
                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("task", webUrl))
                    })
                    if (s?.working == true || (s?.working != true && s?.status != "stopped")) MenuSeparator()
                    if (s?.working == true) MenuItem("Stop replying", icon = Lucide.CircleStop, destructive = true, onClick = { menu = false; onAbort() })
                    if (s?.working != true && s?.status != "stopped") MenuItem("Stop task", icon = Lucide.Square, destructive = true, onClick = { menu = false; onStop() })
                }
            }
        }
        if (showDiffs) ChangesView(diffs) { showDiffs = false }
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        val working = s?.working == true
        // The reply being written: the last assistant message, until the runtime stamps its usage.
        val liveReply = if (working) messages.lastOrNull { it.role == "assistant" && !it.hasUsage } else null
        val answeredBy = remember(settlements) { settlements.associate { it.submissionId to it.answeredBySubmissionId } }
        // Messages sent while the agent worked move into the reply it was writing, where it read them.
        val rows = remember(messages, joins, answeredBy, liveReply) { placeJoined(messages, joins, answeredBy, liveReply) }
        // Keep the tail of the transcript visible as messages arrive and stream in; earlier turns going in above don't move it.
        val tailSize = rows.lastOrNull().let { r -> Triple(r?.key, r?.parts?.size ?: 0, r?.parts?.sumOf { it.text?.length ?: 0 } ?: 0) }
        val rowKeys = remember(rows) { rows.map { it.key.ifBlank { it.message.hashCode().toString() } } }
        LaunchedEffect(tailSize) { if (listState.layoutInfo.totalItemsCount > 0) listState.animateScrollToItem(listState.layoutInfo.totalItemsCount - 1) }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            CompositionLocalProvider(
                LocalAnswer provides onAnswer,
                LocalApprovals provides desk,
                LocalAnswerEnabled provides (!sending && !draft.sending && !draft.attachments.reading),
                LocalRuns provides bundle?.runs.orEmpty(),
                LocalFilePlace provides FilePlace(sessionId = s?.id, spaceId = s?.spaceId),
            ) {
            LazyColumn(state = listState, modifier = Modifier.contentWidth().fillMaxHeight(), contentPadding = PaddingValues(horizontal = Space.Gutter, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(Space.Turn)) {
                items(rows, key = { it.key.ifBlank { it.message.hashCode().toString() } }) { row ->
                    val m = row.message
                    when {
                        m.role == "user" -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            UserMessage(m)
                            if (row.joined) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Lucide.CornerDownRight, null, tint = Anton.TextDisabled, modifier = Modifier.size(11.dp).scale(1f, -1f))
                                    Text("Sent while Anton worked — read here", style = Type.Meta, color = Anton.TextTertiary)
                                }
                            }
                        }
                        else -> AgentMessage(m, parts = row.parts, live = liveReply != null && row.last && (m === liveReply || (liveReply.id.isNotBlank() && m.id == liveReply.id)), durationMs = if (row.last) m.durationMs else null)
                    }
                }
                bundle?.pullRequest?.let { pr -> item { PrCard(pr, s, skills) { onOpenPull(it, false) } } }
                bundle?.waiting?.lastOrNull()?.let { w ->
                    item { QueuedNote(w.text) }
                }
                if (working && liveReply == null) {
                    item { TraceRow("Working on your reply…", live = true) }
                }
            }
            }
            EarlierMessages(listState, older, rowKeys, onLoadOlder)
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.contentWidth()) {
                if (!short && (s?.planReady == true || approval != null)) {
                    ApproveBar(approval?.sending == true, approval?.error, onApprovePlan, Modifier.padding(horizontal = 14.dp).padding(top = 8.dp))
                }
                Composer(
                    working = s?.working == true,
                    sending = sending,
                    dock = {
                        if (!short) ComposerDock(
                            todos, s?.working == true, diffs, review, findingActions, onChanges = { showDiffs = true },
                            onAllBugs = s?.prUrl?.let { { onOpenPull(null, true) } }, onSendQueue = onSendQueue, onClearQueue = onClearQueue,
                        )
                    },
                    draft = draft,
                    onSend = onSend,
                    onStop = onAbort,
                    model = if (onAuto) AUTO_MODEL else s?.model ?: "",
                    writer = s?.model.takeIf { onAuto },
                    reasoning = reasoning,
                    models = models,
                    onModel = onModel,
                    onLoadModels = onLoadModels,
                )
            }
        }
    }
}

@Composable
internal fun mdColors(text: androidx.compose.ui.graphics.Color = Anton.TextPrimary) = markdownColor(
    text = text,
    codeText = Anton.TextSecondary,
    inlineCodeText = Anton.AccentHover,
    codeBackground = Anton.Inset,
    inlineCodeBackground = Anton.Raised,
    dividerColor = Anton.BorderDefault,
    linkText = Anton.Accent,
)

/** Room between paragraphs, lists and list items in a reply. */
@Composable
internal fun mdPadding() = com.mikepenz.markdown.model.markdownPadding(block = 6.dp, list = 2.dp, listItemBottom = 4.dp)

/** The transcript's Markdown type; `small` for the words between steps in a work card. */
@Composable
internal fun mdType(small: Boolean = false): com.mikepenz.markdown.model.MarkdownTypography {
    val body = if (small) Type.Small.copy(fontSize = 13.5.sp, lineHeight = 21.sp) else Type.Body.copy(lineHeight = 22.sp)
    return markdownTypography(
        text = body,
        h1 = Type.Heading,
        h2 = Type.BodyMedium.copy(fontSize = 15.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        h3 = Type.BodyMedium,
        h4 = Type.BodyMedium,
        h5 = Type.BodyMedium,
        h6 = Type.BodyMedium,
        code = Type.Code,
        inlineCode = Type.Code.copy(fontSize = 13.sp),
        list = body,
        bullet = body,
        quote = body.copy(color = Anton.TextSecondary),
        paragraph = body,
        link = body.copy(color = Anton.Accent),
        ordered = body,
    )
}

@Composable
fun UserMessage(m: MessageDto) {
    val shape = RoundedCornerShape(12.dp, 12.dp, 4.dp, 12.dp)
    // Attached files show as chips; the text they carry is the agent's to read.
    val split = Attachments.split(m.parts.filter { it.type == "text" }.joinToString("") { it.text.orEmpty() })
    val images = Attachments.inlineImages(m.parts, split.files)
    Column(Modifier.fillMaxWidth().padding(start = 40.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (images.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                images.forEach { img -> ImageCard(img.url!!, img.title ?: img.path ?: "Attached image", height = 120.dp, caption = false) }
            }
        }
        if (split.text.isNotBlank()) {
            Box(
                Modifier
                    .clip(shape)
                    .background(Anton.Overlay)
                    .border(1.dp, Anton.CardBorder, shape)
                    .padding(horizontal = 15.dp, vertical = 11.dp),
            ) {
                Text(split.text, style = Type.Body.copy(lineHeight = 21.sp), color = Anton.TextPrimary)
            }
        }
        SentAttachments(split.files)
    }
}

/**
 * A reply: one parent card for everything it did (thoughts, tools, subagents
 * and the words between them), then what it said after the last step — the
 * real response — then what it made for you.
 */
@Composable
fun AgentMessage(m: MessageDto, parts: List<PartDto> = m.parts, live: Boolean = false, durationMs: Long? = m.durationMs) {
    val (work, rest) = remember(parts) { splitReply(parts) }
    val outputs = remember(parts) { Outputs.ofReply(parts) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (work.isNotEmpty()) {
            WorkCard(work, live = live && parts.lastOrNull()?.type in setOf("reasoning", "tool"), durationMs = durationMs) { text ->
                Markdown(text, colors = mdColors(Anton.TextSecondary), typography = mdType(small = true), padding = mdPadding())
            }
        }
        rest.forEach { PartView(it) }
        if (outputs.isNotEmpty()) ReplyOutputs(outputs)
    }
}

@Composable
private fun PartView(p: PartDto) {
    when (p.type) {
        "text" -> Markdown(p.text.orEmpty(), colors = mdColors(), typography = mdType(), padding = mdPadding())
        "ask" -> AskCard(p)
        "approval" -> p.path?.let { ApprovalCard(it) }
        "plan" -> PlanCard(p) { Markdown(it, colors = mdColors(), typography = mdType(), padding = mdPadding()) }
        "thread" -> ThreadCard(p)
        "file" -> (p.title ?: p.path)?.let { name ->
            val image = p.mediaType?.startsWith("image/") == true && !p.url.isNullOrBlank()
            val viewer = LocalViewer.current
            FileChip(
                name.substringAfterLast('/'), p.mediaType, imageUrl = if (image) p.url else null,
                onOpen = p.url?.let { u -> { viewer?.invoke(listOf(Artifact(name.substringAfterLast('/'), u, if (image) Artifact.Kind.Image else null)), 0) } },
            )
        }
        else -> p.text?.let { Text(it, style = Type.Small, color = Anton.TextSecondary) }
    }
}

/** A coordinator thread card — in-card anatomy: state dot + title + state badge, report below. */
@Composable
fun ThreadCard(p: PartDto) {
    val working = p.state == "working"
    AntonCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 13.dp, bottom = if (p.text != null || p.question != null) 4.dp else 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (working) Anton.Accent else Anton.Success))
            Text(p.title ?: "Thread", style = Type.BodyMedium, color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            p.state?.let { Badge(it, if (working) Tone.Accent else Tone.Neutral, mono = true) }
        }
        if (p.text != null || p.question != null) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                p.text?.let { Markdown(it, colors = mdColors(), typography = mdType(), padding = mdPadding()) }
                p.question?.let {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Lucide.CircleHelp, null, tint = Anton.Warning, modifier = Modifier.size(14.dp).padding(top = 2.dp))
                        Text(it, style = Type.Small, color = Anton.WarningText)
                    }
                }
            }
        }
    }
}

/** The task's pull request — reply-cards anatomy: icon tile, PR title, branch → base, checks, action. */
@Composable
private fun PrCard(pr: kotlinx.serialization.json.JsonObject, s: `in`.mrgb.anton.data.api.SessionDto?, skills: List<`in`.mrgb.anton.data.api.TaskSkillDto> = emptyList(), onOpen: (String) -> Unit = {}) {
    val url = (pr["url"] as? JsonPrimitive)?.content.orEmpty()
    val state = (pr["state"] as? JsonPrimitive)?.content.orEmpty()
    if (url.isBlank()) return
    val number = Regex("/pull/(\\d+)").find(url)?.groupValues?.get(1) ?: ""
    val prState = s?.pullRequest
    val (tone, label) = prTone(state.ifBlank { "open" })
    AntonCard(Modifier.fillMaxWidth().clickable { onOpen(url) }) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(24.dp).clip(RoundedCornerShape(Radius.Control)).background(Anton.SuccessBg).border(1.dp, Anton.SuccessBorder, RoundedCornerShape(Radius.Control)),
                contentAlignment = Alignment.Center,
            ) { Icon(Lucide.GitPullRequest, null, tint = Anton.Success, modifier = Modifier.size(14.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        (if (number.isNotBlank()) "PR #$number · " else "") + (s?.title?.ifBlank { "Pull request" } ?: "Pull request"),
                        style = Type.BodyMedium, color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                val head = s?.branch.orEmpty()
                val base = s?.baseBranch.orEmpty()
                if (head.isNotBlank()) Text("$head → ${base.ifBlank { "main" }}", style = Type.Num, color = Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Badge(label, tone)
        }
        val runs = prState?.runs.orEmpty()
        if (runs.isNotEmpty() || prState?.approved == true) {
            Row(Modifier.padding(start = 52.dp, end = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val ok = runs.count { it.status == "passed" }
                val bad = runs.count { it.status == "failed" }
                if (runs.isNotEmpty()) {
                    Icon(if (bad > 0) Lucide.X else Lucide.Check, null, tint = if (bad > 0) Anton.Danger else Anton.Success, modifier = Modifier.size(13.dp))
                    Text("$ok/${runs.size} checks" + if (bad > 0) " · $bad failed" else "", style = Type.Meta, color = if (bad > 0) Anton.DangerText else Anton.TextTertiary)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        runs.take(8).forEach { run ->
                            Box(Modifier.size(4.dp).clip(RoundedCornerShape(1.5.dp)).background(
                                when (run.status) { "passed" -> Anton.Success; "failed" -> Anton.Danger; else -> Anton.N500 }
                            ))
                        }
                    }
                }
                if (prState?.approved == true) Text("Approved", style = Type.Meta, color = Anton.SuccessText)
            }
        }
        PrSkills(skills, Modifier.padding(start = 52.dp, end = 16.dp, bottom = 12.dp))
        Row(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
            AntonButton(if (state == "merged" || state == "closed") "View pull request" else "Review and merge", onClick = { onOpen(url) }, variant = ButtonVariant.Outline, icon = Lucide.GitPullRequest, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** reply-cards.tsx anatomy: dashed accent icon + question + numbered options; picking one sends it. */
@Composable
private fun AskCard(p: PartDto) {
    val answered = p.answer != null && p.answer !is kotlinx.serialization.json.JsonNull
    val answeredLabel = (p.answer as? JsonPrimitive)?.content
    val recommended = (p.recommended as? JsonPrimitive)?.let { r -> r.intOrNull ?: p.options.indexOfFirst { it.label == r.content }.takeIf { it >= 0 } }
    var picked by remember(p) { mutableStateOf(if (answered) p.options.indexOfFirst { it.label == answeredLabel } else recommended ?: -1) }
    val answer = LocalAnswer.current
    val answerEnabled = LocalAnswerEnabled.current
    AntonCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 12.dp, end = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(22.dp).clip(RoundedCornerShape(Radius.Control)).border(1.dp, Anton.AccentBorder, RoundedCornerShape(Radius.Control)),
                contentAlignment = Alignment.Center,
            ) { Icon(Lucide.MessageCircleQuestion, null, tint = Anton.Accent, modifier = Modifier.size(14.dp)) }
            Column(Modifier.weight(1f)) {
                Text(p.question.orEmpty(), style = Type.BodyMedium.copy(lineHeight = 22.sp), color = Anton.TextPrimary)
                Text(
                    if (answered) "Answered" else if (p.options.isEmpty()) "Answer below to reply" else "Pick an answer, or reply below",
                    style = Type.Meta, color = Anton.TextTertiary,
                )
            }
        }
        if (p.options.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 10.dp).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                p.options.forEachIndexed { i, opt ->
                    val on = i == picked
                    val shape = RoundedCornerShape(Radius.Card)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(shape)
                            .background(if (on) Anton.AccentBg else Color.Transparent)
                            .border(1.dp, if (on) Anton.AccentBorder else Anton.BorderSubtle, shape)
                            .clickable(enabled = !answered) { picked = i }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            Modifier.size(20.dp).clip(RoundedCornerShape(6.dp))
                                .background(if (on) Anton.Accent else Color.Transparent)
                                .border(1.dp, if (on) Color.Transparent else Anton.BorderDefault, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (on) Icon(Lucide.Check, null, tint = Anton.AccentFg, modifier = Modifier.size(13.dp))
                            else Text("${i + 1}", style = Type.Num.copy(fontSize = 11.5.sp), color = Anton.TextTertiary)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(opt.label, style = Type.Body.copy(fontSize = 13.5.sp, lineHeight = 20.sp), color = Anton.TextPrimary)
                            opt.hint?.let { Text(it, style = Type.Meta, color = Anton.TextTertiary) }
                        }
                        if (i == recommended) Badge("Recommended", Tone.Accent)
                    }
                }
                if (!answered && answer != null) {
                    AntonButton(
                        "Send answer",
                        onClick = { p.options.getOrNull(picked)?.let { answer(it.label) } },
                        enabled = answerEnabled && picked in p.options.indices,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QueuedNote(text: String) {
    Column(Modifier.fillMaxWidth().padding(start = 40.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val shape = RoundedCornerShape(12.dp, 12.dp, 4.dp, 12.dp)
        Box(
            Modifier.clip(shape).border(1.dp, Anton.BorderDefault, shape).padding(horizontal = 15.dp, vertical = 11.dp),
        ) { Text(text, style = Type.Body.copy(lineHeight = 21.sp), color = Anton.TextTertiary, maxLines = 4, overflow = TextOverflow.Ellipsis) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(4.dp).clip(CircleShape).background(Anton.N500))
            Text("Queued — joins when this turn finishes", style = Type.Meta, color = Anton.TextDisabled)
        }
    }
}

@Composable
internal fun Composer(
    working: Boolean, sending: Boolean,
    onSend: (String, OutgoingDraft) -> Unit, onStop: () -> Unit,
    model: String, reasoning: String?, models: List<ModelDto>,
    onModel: (String, String?) -> Unit, onLoadModels: () -> Unit,
    draft: MessageDraft,
    idlePlaceholder: String = "Reply to Anton",
    writer: String? = null,
    dock: @Composable () -> Unit = {},
) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
    Column(Modifier.contentWidth().padding(horizontal = 14.dp).padding(top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(-DockTuck)) {
        dock()
        AntonComposer(
            placeholder = if (working) "Add to what the agent is doing" else idlePlaceholder,
            working = working, sending = sending,
            model = if (model.isBlank()) "" else Catalog.chipLabel(models, model) + writer?.let { " · ${Catalog.chipLabel(models, it)}" }.orEmpty(),
            modelIcon = if (model.isBlank()) null else ({ ModelMark(Catalog.find(models, model), model, 13.dp) }),
            modelFacts = if (model.isBlank()) null else ({ ModelFacts(models, model, reasoning) }),
            onSend = onSend, onStop = onStop, draft = draft,
            seesImages = Catalog.find(models, writer ?: model)?.vision != false,
            onOpenModel = onLoadModels,
            modelPicker = { dismiss ->
                ModelPickerSheet(models = models, selected = model, reasoning = reasoning, onPick = { id, level -> dismiss(); onModel(id, level) }, onDismiss = dismiss)
            },
        )
    }
    }
}
