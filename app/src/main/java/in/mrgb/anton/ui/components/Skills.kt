package `in`.mrgb.anton.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.mrgb.anton.data.api.SkillRowDto
import `in`.mrgb.anton.data.api.TaskSkillDto
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Type

/** "3 merged PRs", as the web's Home card writes it. */
fun mergedPrsText(count: Int): String = "$count merged ${if (count == 1) "PR" else "PRs"}"

/** The skills loaded in the most tasks that merged, as bars; mirrors src/web/components/home/top-skills.tsx. */
@Composable
fun TopSkillsCard(rows: List<SkillRowDto>, modifier: Modifier = Modifier) {
    if (rows.isEmpty()) return
    val top = rows.maxOf { it.mergedPrs }.coerceAtLeast(1)
    Column(modifier) {
        Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Skills that shipped", style = Type.H3, color = Anton.TextPrimary, modifier = Modifier.alignByBaseline())
            Text("30 days", style = Type.Small, color = Anton.TextTertiary, modifier = Modifier.alignByBaseline())
        }
        AntonCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { row ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(row.skill, style = Type.Small, color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(112.dp))
                        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Anton.Hover)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth((row.mergedPrs.toFloat() / top).coerceIn(0.04f, 1f)).clip(RoundedCornerShape(3.dp)).background(Anton.Accent))
                        }
                        Text(mergedPrsText(row.mergedPrs), style = Type.Num, color = Anton.TextSecondary)
                    }
                }
            }
        }
    }
}

/** Chip label for a task's skill: asked for, or chosen and never activated, plus its share once the PR merged. */
fun skillChipLabel(item: TaskSkillDto): String = buildString {
    append(item.skill)
    if (!item.activated) append(" · not used")
    else if (item.trigger == "user_named") append(" · asked")
}

/** The task's skills under its pull request, in the server's order (the ones that wrote the most first), as the web's PR card lists them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrSkills(skills: List<TaskSkillDto>, modifier: Modifier = Modifier) {
    if (skills.isEmpty()) return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Skills", style = Type.Meta, color = Anton.TextTertiary, modifier = Modifier.align(Alignment.CenterVertically))
        skills.forEach { item -> Badge(skillChipLabel(item), if (item.activated) Tone.Neutral else Tone.Warning) }
    }
}
