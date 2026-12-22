package `in`.mrgb.anton.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.mrgb.anton.data.api.SessionDto
import `in`.mrgb.anton.data.api.SpaceDto
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Lucide
import `in`.mrgb.anton.ui.theme.Type

/** Opens a task's actions: a row's long press, or More on its own screen. Null where there are none. */
val LocalTaskMenu = staticCompositionLocalOf<((SessionDto) -> Unit)?> { null }

/** What the menu can do to its task. */
class TaskMenuActions(
    val rename: (String) -> Unit = {},
    val pin: (Boolean) -> Unit = {},
    val resolve: (Boolean) -> Unit = {},
    val move: (String?) -> Unit = {},
    val delete: () -> Unit = {},
)

enum class TaskMenuPage { Actions, Rename, Move, Delete }

@Composable
fun TaskMenuSheet(task: SessionDto, spaces: List<SpaceDto>, actions: TaskMenuActions, onDismiss: () -> Unit) {
    var page by remember(task.id) { mutableStateOf(TaskMenuPage.Actions) }
    val title = when (page) {
        TaskMenuPage.Actions -> task.title.ifBlank { "Untitled" }
        TaskMenuPage.Rename -> "Rename task"
        TaskMenuPage.Move -> if (task.spaceId != null) "Move to another project" else "Move to project"
        TaskMenuPage.Delete -> "Delete this task?"
    }
    AntonSheet(onDismiss = onDismiss, title = title) { TaskMenu(task, spaces, actions, page, { page = it }, onDismiss) }
}

/** The menu's body, outside its sheet so screenshots can render it; src/web/components/shell/task-actions.tsx. */
@Composable
fun TaskMenu(task: SessionDto, spaces: List<SpaceDto>, actions: TaskMenuActions, page: TaskMenuPage, onPage: (TaskMenuPage) -> Unit, onDone: () -> Unit) {
    val others = spaces.filter { it.id != task.spaceId && it.state != "archived" }
    fun act(run: () -> Unit) = { run(); onDone() }
    when (page) {
        TaskMenuPage.Actions -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
            val inProject = task.spaceId != null
            MenuItem("Rename", { onPage(TaskMenuPage.Rename) }, icon = Lucide.Pencil)
            MenuItem(if (task.pinnedAt != null) "Unpin" else "Pin", act { actions.pin(task.pinnedAt == null) }, icon = Lucide.Pin)
            MenuItem(
                if (task.resolvedAt == null) "Mark done" else if (inProject) "Reopen thread" else "Reopen",
                act { actions.resolve(task.resolvedAt == null) },
                icon = if (task.resolvedAt == null) Lucide.CircleCheck else Lucide.RotateCcw,
            )
            if (others.isNotEmpty()) MenuItem(if (inProject) "Move to another project" else "Move to project", { onPage(TaskMenuPage.Move) }, icon = Lucide.Folder)
            if (inProject) MenuItem("Remove from project", act { actions.move(null) }, icon = Lucide.X)
            MenuSeparator()
            MenuItem("Delete", { onPage(TaskMenuPage.Delete) }, icon = Lucide.Trash2, destructive = true)
        }
        TaskMenuPage.Rename -> Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            var name by remember { mutableStateOf(task.title) }
            val save = { if (name.trim() != task.title) actions.rename(name); onDone() }
            AntonInput(name, { name = it.take(200) }, placeholder = "Task title", onDone = { if (name.isNotBlank()) save() }, modifier = Modifier.fillMaxWidth())
            Answer("Save", ButtonVariant.Primary, enabled = name.isNotBlank(), onCancel = onDone, onYes = save)
        }
        TaskMenuPage.Move -> Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
            others.forEach { space -> MenuItem(space.name.ifBlank { space.id }, act { actions.move(space.id) }, icon = Lucide.Folder) }
        }
        TaskMenuPage.Delete -> Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("“${task.title.ifBlank { "Untitled" }}” and its conversation are deleted. This cannot be undone.", style = Type.Small, color = Anton.TextSecondary)
            Answer("Delete", ButtonVariant.Destructive, onCancel = onDone) { actions.delete(); onDone() }
        }
    }
}

@Composable
private fun Answer(yes: String, variant: ButtonVariant, enabled: Boolean = true, onCancel: () -> Unit, onYes: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AntonButton("Cancel", onCancel, Modifier.weight(1f), variant = ButtonVariant.Outline, size = ButtonSize.Lg)
        AntonButton(yes, onYes, Modifier.weight(1f), variant = variant, size = ButtonSize.Lg, enabled = enabled)
    }
}
