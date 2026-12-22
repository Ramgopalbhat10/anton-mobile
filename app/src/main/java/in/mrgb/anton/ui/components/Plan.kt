package `in`.mrgb.anton.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import `in`.mrgb.anton.data.api.PLAN_APPROVED
import `in`.mrgb.anton.data.api.PartDto
import `in`.mrgb.anton.data.api.str
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Lucide
import `in`.mrgb.anton.ui.theme.Radius
import `in`.mrgb.anton.ui.theme.Type

/** src/web/components/thread/plan-card.tsx: the accent's line while the plan waits on you, a plain card once approved. */
@Composable
fun PlanCard(p: PartDto, body: @Composable (String) -> Unit) {
    val plan = p.text.orEmpty()
    val approved = p.answer.str() == PLAN_APPROVED
    val shape = RoundedCornerShape(Radius.Card)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Anton.CardBg)
            .border(1.dp, if (plan.isNotBlank() && !approved) Anton.AccentBorder else Anton.CardBorder, shape),
    ) {
        Row(
            Modifier.fillMaxWidth().hairlineBottom().heightIn(min = 44.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Lucide.ListTodo, null, tint = Anton.IconTertiary, modifier = Modifier.size(15.dp))
            Text(if (approved || plan.isBlank()) "Plan" else "Proposed plan", style = Type.BodyMedium, color = Anton.TextPrimary, modifier = Modifier.weight(1f))
            when {
                plan.isBlank() -> Badge("Writing")
                approved -> Badge("Approved", Tone.Success)
                else -> Badge("Proposed", Tone.Accent)
            }
        }
        Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) { if (plan.isBlank()) Spinner(12.dp) else body(plan) }
    }
}

/** The web's ApproveBar, stacked for a phone's width. */
@Composable
fun ApproveBar(approving: Boolean, error: String?, onApprove: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Radius.Card)
    Column(
        modifier.fillMaxWidth().clip(shape).background(Anton.AccentBg).border(1.dp, Anton.AccentBorder, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(Anton.Accent))
            Text("The plan is ready. Approve it to let Anton build it, or reply to change it.", style = Type.Small, color = Anton.TextPrimary)
        }
        error?.let { Text(it, style = Type.Small, color = Anton.DangerText) }
        AntonButton(if (approving) "Approving…" else "Approve and build", onClick = onApprove, enabled = !approving, modifier = Modifier.fillMaxWidth())
    }
}
