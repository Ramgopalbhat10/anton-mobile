package `in`.mrgb.anton.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.mrgb.anton.data.api.*
import `in`.mrgb.anton.ui.components.*
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Lucide
import `in`.mrgb.anton.ui.theme.Radius
import `in`.mrgb.anton.ui.theme.Space
import `in`.mrgb.anton.ui.theme.Type
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sign

class HomeActions(
    val open: (SessionDto) -> Unit = {},
    val answer: (SessionDto, String) -> Unit = { _, _ -> },
    val approve: (SessionDto) -> Unit = {},
    val checks: (SessionDto) -> Unit = {},
    val openId: (String) -> Unit = {},
    val allRunning: () -> Unit = {},
)

/** src/web/components/pages/home-dashboard.tsx: what waits on you, what runs, what happened. */
@Composable
fun HomeScreen(
    sessions: List<SessionDto>,
    loaded: Boolean,
    error: String?,
    placeOf: (SessionDto) -> String,
    period: RecapPeriod,
    events: List<RecapEventDto>?,
    topSkills: List<SkillRowDto>,
    actions: HomeActions,
    onPeriod: (RecapPeriod) -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onNew: () -> Unit,
    onNav: (Int) -> Unit,
) {
    val needs = sessions.filter { it.needsYou }.sortedByDescending { it.createdAt }
    val running = sessions.filter { it.running && !it.needsYou }.sortedByDescending { it.createdAt }
    Column(Modifier.fillMaxSize().background(Anton.Panel)) {
        AppBar("Home", subtitle = if (sessions.isEmpty()) null else homeSummary(needs.size, running.size)) {
            GhostIconButton(Lucide.Settings, "Settings", onClick = onSettings)
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            AntonRefreshBox(onRefresh, Modifier.contentWidth().fillMaxHeight()) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Space.Gutter, end = Space.Gutter, top = 8.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(26.dp)) {
                    if (error != null && sessions.isEmpty()) item(key = "error") { ErrorNotice("Can't reach the server. ${error.take(120)}") }
                    if (loaded && sessions.isEmpty()) item(key = "empty") {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            EmptyState(Lucide.ListTodo, "Start with one outcome", "Say what you want in plain words. Anton works on its own branch and shows you the result before it lands.")
                            AntonButton("New task", onNew, icon = Lucide.Plus)
                        }
                    }
                    if (needs.isNotEmpty()) item(key = "turn") { YourTurn(needs, placeOf, actions) }
                    if (running.isNotEmpty()) item(key = "running") { Running(running, placeOf, actions) }
                    if (sessions.isNotEmpty()) item(key = "recap") { Recap(period, events, onPeriod, actions.openId) }
                    if (topSkills.isNotEmpty()) item(key = "skills") { TopSkillsCard(topSkills) }
                }
            }
        }
        BottomBar(0, onNav, onNew)
    }
}

@Composable
private fun Heading(title: String, count: Int? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = Type.H3, color = Anton.TextPrimary)
        count?.let { Text("$it", style = Type.Num, color = Anton.TextTertiary) }
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/* ── Your turn — src/web/components/home/your-turn-deck.tsx ── */

private class TurnLook(val label: String, val tone: Tone, val open: String)

private fun lookOf(turn: Turn): TurnLook = when (turn) {
    Turn.Question -> TurnLook("Question", Tone.Warning, "Open task")
    Turn.Plan -> TurnLook("Plan to approve", Tone.Warning, "Review plan")
    Turn.Failed -> TurnLook("Failed", Tone.Danger, "Open task")
    Turn.Checks -> TurnLook("Checks failed", Tone.Danger, "Open task")
    Turn.Conflicts -> TurnLook("Conflicts", Tone.Conflict, "Resolve conflicts")
    Turn.Other -> TurnLook("Needs you", Tone.Warning, "Open task")
}

/** How far each card behind the front one shows under it. */
private val PEEK = 8.dp

/** One card at a time on a stack: swipe, or the arrows, to turn to the next. */
@Composable
private fun YourTurn(tasks: List<SessionDto>, placeOf: (SessionDto) -> String, actions: HomeActions) {
    var frontId by rememberSaveable { mutableStateOf<String?>(null) }
    val index = tasks.indexOfFirst { it.id == frontId }.coerceAtLeast(0)
    val front = tasks[index]
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    val far = with(LocalDensity.current) { 90.dp.toPx() }
    // The front card leaves the way it was pushed; the one behind it steps forward.
    val turn: (Int) -> Unit = { step ->
        if (tasks.size > 1 && !shift.isRunning) scope.launch {
            launch { fade.animateTo(0f, tween(130)) }
            shift.animateTo(-step * far * 1.6f, tween(150))
            frontId = tasks[(index + step + tasks.size) % tasks.size].id
            shift.snapTo(0f)
            fade.animateTo(1f, tween(180))
        }
    }
    Column {
        Heading("Your turn", tasks.size) {
            if (tasks.size > 1) {
                if (tasks.size <= 6) tasks.indices.forEach { i ->
                    Box(Modifier.height(6.dp).width(if (i == index) 16.dp else 6.dp).clip(CircleShape).background(if (i == index) Anton.TextSecondary else Anton.N400))
                } else Text("${index + 1} of ${tasks.size}", style = Type.Num, color = Anton.TextTertiary)
                Spacer(Modifier.width(4.dp))
                GhostIconButton(Lucide.ChevronLeft, "Previous card") { turn(-1) }
                GhostIconButton(Lucide.ChevronRight, "Next card") { turn(1) }
            }
        }
        val behind = minOf(2, tasks.size - 1)
        Box(Modifier.padding(bottom = PEEK * behind)) {
            val shape = RoundedCornerShape(Radius.Card)
            for (depth in behind downTo 1) Box(
                Modifier.matchParentSize().offset(y = PEEK * depth).padding(horizontal = 10.dp * depth).clip(shape)
                    .background(if (depth == 1) Anton.N750 else Anton.Surface).border(1.dp, Anton.CardBorder, shape),
            )
            Box(
                Modifier.graphicsLayer {
                    translationX = shift.value
                    alpha = fade.value
                    val scale = 0.97f + 0.03f * fade.value
                    scaleX = scale; scaleY = scale
                }.draggable(
                    rememberDraggableState { dx -> if (tasks.size > 1) scope.launch { shift.snapTo(shift.value + dx * 0.7f) } },
                    Orientation.Horizontal, enabled = tasks.size > 1,
                    onDragStopped = { speed ->
                        val dx = shift.value
                        if (abs(dx) > far * 0.6f || abs(speed) > 1200f) turn(-(if (abs(speed) > 1200f) speed else dx).sign.toInt())
                        else shift.animateTo(0f, tween(160))
                    },
                ),
            ) { key(front.id) { TurnCard(front, placeOf(front), actions) } }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TurnCard(task: SessionDto, place: String, actions: HomeActions) {
    val turn = task.turn()
    val look = lookOf(turn)
    var answering by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    AntonCard(Modifier.fillMaxWidth().animateContentSize(tween(160))) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(look.label, look.tone)
                Spacer(Modifier.weight(1f))
                Text(ageOf(task.createdAt), style = Type.Num, color = Anton.TextTertiary)
            }
            Column {
                Text(task.title.ifBlank { "Untitled" }, style = Type.H3, color = Anton.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(place, style = Type.Small, color = Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TurnBody(task, turn)
            if (answering) {
                AntonInput(draft, { draft = it }, Modifier.fillMaxWidth(), placeholder = "Type your answer", singleLine = false)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AntonButton("Cancel", { answering = false }, Modifier.weight(1f), variant = ButtonVariant.Outline)
                    AntonButton("Send and open", { actions.answer(task, draft.trim()) }, Modifier.weight(1.5f), enabled = draft.isNotBlank())
                }
            } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val paired = turn == Turn.Question || turn == Turn.Plan || turn == Turn.Checks
                AntonButton(look.open, { actions.open(task) }, Modifier.weight(1f), variant = if (paired) ButtonVariant.Outline else ButtonVariant.Primary)
                when (turn) {
                    Turn.Question -> AntonButton("Answer", { answering = true }, Modifier.weight(1f))
                    Turn.Plan -> AntonButton("Approve and build", { actions.approve(task) }, Modifier.weight(1.5f))
                    Turn.Checks -> AntonButton("See checks", { actions.checks(task) }, Modifier.weight(1f))
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun TurnBody(task: SessionDto, turn: Turn) {
    val body = Type.Body
    when (turn) {
        Turn.Question -> Text(plainPreview(task.asking.orEmpty()), style = body, color = Anton.TextPrimary, maxLines = 5, overflow = TextOverflow.Ellipsis)
        Turn.Plan -> {
            val steps = remember(task.plan) { planSteps(task.plan.orEmpty()) }
            if (steps.isEmpty()) Text(plainPreview(task.plan.orEmpty()), style = body, color = Anton.TextSecondary, maxLines = 4, overflow = TextOverflow.Ellipsis)
            else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                steps.take(3).forEachIndexed { i, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("${i + 1}", style = Type.Num, color = Anton.TextTertiary, modifier = Modifier.alignByBaseline())
                        Text(step, style = body, color = Anton.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline())
                    }
                }
                if (steps.size > 3) Text("${steps.size - 3} more in the plan", style = Type.Small, color = Anton.TextTertiary)
            }
        }
        Turn.Failed -> Text(
            task.errorMessage?.ifBlank { null } ?: "The task failed.", style = Type.Code, color = Anton.TextPrimary, maxLines = 4, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.Control)).background(Anton.DangerBg).padding(horizontal = 12.dp, vertical = 9.dp),
        )
        Turn.Checks -> {
            val failing = task.pullRequest?.runs.orEmpty().filter { it.status == "failed" }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                failing.take(3).forEach { run ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.CircleX, null, tint = Anton.Danger, modifier = Modifier.size(14.dp))
                        Text(run.name, style = body, color = Anton.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (failing.size > 3) Text("${failing.size - 3} more failed", style = Type.Small, color = Anton.TextTertiary)
                if (failing.isEmpty()) Text("A check on the pull request failed.", style = body, color = Anton.TextSecondary)
            }
        }
        Turn.Conflicts, Turn.Other -> plainPreview(task.lastReply.orEmpty()).takeIf { it.isNotEmpty() }?.let {
            Text(it, style = body, color = Anton.TextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/* ── Running ── */

private const val RUNNING_SHOWN = 5

@Composable
private fun Running(tasks: List<SessionDto>, placeOf: (SessionDto) -> String, actions: HomeActions) {
    Column {
        Heading("Running", tasks.size) {
            if (tasks.size > RUNNING_SHOWN) AntonButton("See all", actions.allRunning, variant = ButtonVariant.Ghost, size = ButtonSize.Sm)
        }
        AntonCard(Modifier.fillMaxWidth()) {
            tasks.take(RUNNING_SHOWN).forEachIndexed { i, task ->
                if (i > 0) Hairline()
                Row(
                    Modifier.fillMaxWidth().clickable { actions.open(task) }.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StateGlyph(task.glyph())
                    Column(Modifier.weight(1f)) {
                        Text(task.title.ifBlank { "Untitled" }, style = Type.BodyMedium, color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val note = remember(task.lastReply) { plainPreview(task.lastReply.orEmpty()) }
                        Text(note.ifEmpty { placeOf(task) }, style = Type.Small, color = Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text((if (task.usage.cost > 0) String.format(Locale.US, "$%.2f · ", task.usage.cost) else "") + ageOf(task.createdAt), style = Type.Num, color = Anton.TextTertiary)
                }
            }
        }
    }
}

/* ── Recap — src/web/components/home/recap.tsx ── */

private fun markOf(group: RecapGroup): Pair<ImageVector, Color> = when (group) {
    RecapGroup.Merged -> Lucide.GitMerge to Anton.Merged
    RecapGroup.Finished -> Lucide.CircleCheck to Anton.Success
    RecapGroup.Asked -> Lucide.MessageCircleQuestion to Anton.Warning
    RecapGroup.Failed -> Lucide.CircleX to Anton.Danger
}

@Composable
private fun Recap(period: RecapPeriod, events: List<RecapEventDto>?, onPeriod: (RecapPeriod) -> Unit, onOpen: (String) -> Unit) {
    var picked by rememberSaveable { mutableStateOf<RecapGroup?>(null) }
    val groups = remember(events) { recapGroups(events.orEmpty()) }
    val shown = picked?.takeIf { groups.getValue(it).isNotEmpty() } ?: RecapGroup.entries.firstOrNull { groups.getValue(it).isNotEmpty() }
    Column {
        Heading("Recap") { Segmented(RecapPeriod.entries.map { it to it.label }, period, onPeriod) }
        AntonCard(Modifier.fillMaxWidth()) {
            val (lead, aside) = recapSentence(groups, period.words)
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
                Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        append(if (events == null) "Reading what happened…" else lead)
                        if (events != null && aside != null) { pushStyle(androidx.compose.ui.text.SpanStyle(color = Anton.TextTertiary)); append(" $aside"); pop() }
                    },
                    style = Type.BodyMedium, color = if (events == null) Anton.TextTertiary else Anton.TextPrimary,
                )
            }
            if (shown == null) return@AntonCard
            Hairline()
            Row(Modifier.height(IntrinsicSize.Min)) {
                RecapGroup.entries.forEachIndexed { i, group ->
                    val count = groups.getValue(group).size
                    val on = group == shown
                    if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Anton.BorderSubtle))
                    Column(
                        Modifier.weight(1f).background(if (on) Anton.Pressed else Color.Transparent).clickable(enabled = count > 0) { picked = group }
                            .semantics { selected = on }.padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(group.label, style = Type.Micro, color = if (on) Anton.TextPrimary else Anton.TextTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val (icon, tint) = markOf(group)
                            Icon(icon, null, tint = if (count > 0) tint else Anton.IconDisabled, modifier = Modifier.size(14.dp))
                            Text("$count", style = Type.Heading, color = if (count > 0) Anton.TextPrimary else Anton.TextDisabled)
                        }
                    }
                }
            }
            groups.getValue(shown).take(6).forEach { event ->
                Hairline()
                Row(
                    Modifier.fillMaxWidth().then(event.sessionId?.let { id -> Modifier.clickable { onOpen(id) } } ?: Modifier).heightIn(min = 46.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(event.title.ifBlank { "Untitled" }, style = Type.Small, color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(ageOf(event.createdAt), style = Type.Num, color = Anton.TextTertiary)
                }
            }
        }
    }
}
