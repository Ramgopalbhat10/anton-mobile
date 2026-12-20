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
import java.util.Locale

/** Build credit as the web writes it (src/web/lib/format.ts `creditText`): merged pull requests' worth, two places below one so a 15% share does not read as 0.1. */
fun creditText(credit: Double): String = when {
    credit <= 0 -> "0"
    credit < 0.01 -> "<0.01"
    credit < 1 -> (Math.round(credit * 100) / 100.0).toString().removeSuffix(".0")
    else -> String.format(Locale.US, "%.1f", credit)
}

/** "0.15 of 1 PR", as the web's `mergedText`: build credit out of the merged pull requests the skill has lines in. */
fun mergedText(row: SkillRowDto): String =
    if (row.mergedShaped == 0) "–" else "${creditText(row.credit)} of ${row.mergedShaped} ${if (row.mergedShaped == 1) "PR" else "PRs"}"

/** The skills that wrote the most of what merged, as bars; mirrors src/web/components/home/top-skills.tsx. */
@Composable
fun TopSkillsCard(rows: List<SkillRowDto>, modifier: Modifier = Modifier) {
    if (rows.isEmpty()) return
    val top = rows.maxOf { it.credit }.coerceAtLeast(0.0001)
    Column(modifier) {
        SectionLabel("Skills that shipped · 30 days", modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 6.dp))
        AntonCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                rows.forEach { row ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(row.skill, style = Type.Small, color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(112.dp))
                        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Anton.Hover)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth((row.credit / top).toFloat().coerceIn(0.04f, 1f)).clip(RoundedCornerShape(3.dp)).background(Anton.Accent))
                        }
                        Text(mergedText(row), style = Type.Num, color = Anton.TextSecondary)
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
    item.mergedShare?.takeIf { item.activated }?.let { append(" · ${Math.round(it * 100)}%") }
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
