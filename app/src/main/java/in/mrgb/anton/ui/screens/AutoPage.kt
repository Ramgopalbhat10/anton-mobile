package `in`.mrgb.anton.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.mrgb.anton.data.api.AutoViewDto
import `in`.mrgb.anton.data.api.ModelDto
import `in`.mrgb.anton.ui.components.*
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Lucide
import `in`.mrgb.anton.ui.theme.Radius
import `in`.mrgb.anton.ui.theme.Type

/** Auto's roles where a picker may offer it. Unset for coordinators and incognito chats, which do not route. */
val LocalAuto = compositionLocalOf<AutoViewDto?> { null }

/** src/web/components/composer/auto-panel.tsx: each role with its model, and the one button that picks Auto. */
@Composable
fun AutoPage(view: AutoViewDto?, models: List<ModelDto>, chosen: Boolean, modifier: Modifier = Modifier, onUse: () -> Unit) {
    val ready = view?.ready == true
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(Radius.Card)).background(Anton.AccentBg), contentAlignment = Alignment.Center) {
                Icon(Lucide.Sparkles, null, tint = Anton.AccentHover, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Auto", style = Type.BodyMedium, color = Anton.TextPrimary)
                Text("Anton picks the writer for each task from the roles you set.", style = Type.Small, color = Anton.TextTertiary)
            }
        }
        if (ready) {
            AntonCard(Modifier.fillMaxWidth()) {
                val roles = listOf(
                    Triple("Everyday", view?.everyday, "Easy, contained tasks"),
                    Triple("Strong", view?.strong, "Risky tasks; takes over a stuck one"),
                    Triple("Advisor", view?.advisor, "Answers the writer’s questions"),
                ).filter { it.second != null }
                roles.forEachIndexed { i, (label, id, does) ->
                    if (i > 0) Hairline()
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(label, style = Type.Small, color = Anton.TextTertiary, modifier = Modifier.width(64.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                ModelMark(Catalog.find(models, id!!), id, 14.dp)
                                Text(Catalog.chipLabel(models, id), style = Type.SmallMedium, color = Anton.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(does, style = Type.Meta, color = Anton.TextTertiary)
                        }
                    }
                }
            }
            Text("Change the roles on the web, in Settings › General.", style = Type.Meta, color = Anton.TextTertiary)
        } else {
            Text("Turn on an everyday and a strong writer under Auto on the web, in Settings › General.", style = Type.Small, color = Anton.TextTertiary)
        }
        AntonButton(
            if (chosen) "Using Auto" else "Use Auto", onUse, Modifier.fillMaxWidth(), size = ButtonSize.Lg, enabled = ready,
            variant = if (chosen) ButtonVariant.Outline else ButtonVariant.Primary, icon = if (chosen) Lucide.Check else null,
        )
    }
}
