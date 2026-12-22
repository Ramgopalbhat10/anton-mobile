package `in`.mrgb.anton.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.mrgb.anton.ui.components.*
import `in`.mrgb.anton.ui.theme.Anton
import `in`.mrgb.anton.ui.theme.Lucide
import `in`.mrgb.anton.ui.theme.Space
import `in`.mrgb.anton.ui.theme.Type

@Composable
fun SettingsScreen(
    baseUrl: String,
    cfId: String,
    cfSecret: String,
    push: `in`.mrgb.anton.push.PushState,
    pushFinished: Boolean?,
    pushNote: String?,
    planFirst: Boolean,
    defaultModel: String?,
    onServer: (String, String, String) -> Unit,
    onPush: (Boolean) -> Unit,
    onPushFinished: (Boolean) -> Unit,
    onPushTest: () -> Unit,
    onTogglePlanFirst: (Boolean) -> Unit,
    tabIndex: Int,
    onNav: (Int) -> Unit,
    onNew: () -> Unit = {},
    models: List<`in`.mrgb.anton.data.api.ModelDto> = emptyList(),
    onDefaultModel: (String) -> Unit = {},
    onLoadModels: () -> Unit = {},
) {
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val host = baseUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
    Column(Modifier.fillMaxSize().background(Anton.Panel)) {
        AppBar("Settings")
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.contentWidth().fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = Space.Gutter).padding(bottom = 32.dp),
        ) {
            GroupLabel("Server")
            AntonCard(Modifier.fillMaxWidth()) {
                ListRow(
                    host.ifBlank { "No server" },
                    subtitle = if (baseUrl.isBlank()) "tap to add your Anton URL" else baseUrl.substringBefore("://", "https") + " · tap to edit",
                    icon = Lucide.Server,
                    monoSubtitle = true,
                    onClick = { editing = true },
                    trailing = { if (baseUrl.isBlank()) Badge("Not set", Tone.Warning) else Badge("Saved", Tone.Success) },
                )
                Hairline()
                ListRow(
                    "Cloudflare Access",
                    subtitle = if (cfId.isBlank()) "no service token" else "service token · ${cfId.take(10)}…",
                    icon = Lucide.Shield,
                    monoSubtitle = true,
                    onClick = { editing = true },
                    trailing = { if (cfId.isBlank() || cfSecret.isBlank()) Badge("Not set", Tone.Neutral) else Badge("Service auth", Tone.Accent) },
                )
            }
            GroupLabel("Notify me")
            AntonCard(Modifier.fillMaxWidth()) {
                val on = push != `in`.mrgb.anton.push.PushState.Off
                ToggleRow(
                    "Notifications on this phone",
                    when (push) {
                        `in`.mrgb.anton.push.PushState.Off -> "questions, plans and failures"
                        `in`.mrgb.anton.push.PushState.Connecting -> "connecting…"
                        `in`.mrgb.anton.push.PushState.On -> "on for questions, plans and failures"
                        `in`.mrgb.anton.push.PushState.Failed -> "couldn't connect; turn off and on to retry"
                    },
                    on, onPush,
                )
                if (push == `in`.mrgb.anton.push.PushState.On) {
                    pushFinished?.let { finished ->
                        Hairline()
                        ToggleRow("Finished tasks too", "applies to all your devices", finished, onPushFinished)
                    }
                    Hairline()
                    ListRow("Send a test", onClick = onPushTest)
                }
            }
            pushNote?.let { Text(it, style = Type.Small, color = Anton.TextSecondary, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
            GroupLabel("Defaults")
            AntonCard(Modifier.fillMaxWidth()) {
                ListRow("Model", onClick = { onLoadModels(); picking = true }, trailing = {
                    Text(defaultModel?.let { Catalog.chipLabel(models, it) } ?: "server default", style = Type.Small, color = Anton.TextTertiary)
                })
                Hairline()
                ToggleRow("Plan first", "new tasks open in plan mode", planFirst, onTogglePlanFirst)
            }
            Text(
                "Anton for Android",
                style = Type.Num, color = Anton.TextDisabled,
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
            )
        }
        }
        BottomBar(tabIndex, onNav, onNew)
    }
    if (picking) {
        ModelPickerSheet(models, defaultModel.orEmpty(), onPick = { id, _ -> onDefaultModel(id); picking = false }, onDismiss = { picking = false })
    }
    if (editing) {
        ServerSheet(baseUrl, cfId, cfSecret, onSave = { u, i, s -> onServer(u, i, s); editing = false }, onDismiss = { editing = false })
    }
}

@Composable
private fun GroupLabel(text: String) = SectionLabel(text, modifier = Modifier.padding(start = 4.dp, top = 24.dp, bottom = 10.dp))

@Composable
private fun ToggleRow(label: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListRow(label, subtitle = hint, onClick = { onChange(!checked) }, trailing = { AntonSwitch(checked, onChange) })
}

/** Server + Cloudflare service token, edited together and saved on Save — a shadcn form in a sheet. */
@Composable
private fun ServerSheet(
    baseUrl: String, cfId: String, cfSecret: String,
    onSave: (String, String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var url by remember { mutableStateOf(baseUrl) }
    var id by remember { mutableStateOf(cfId) }
    var secret by remember { mutableStateOf(cfSecret) }
    AntonSheet(onDismiss = onDismiss, title = "Server", subtitle = "Every request carries the service token, including the live stream.") {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Field("Server URL") {
                AntonInput(
                    url, { url = it.trim() }, placeholder = "https://code.mrgb.in", mono = true, leadingIcon = Lucide.Server,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Field("CF-Access-Client-Id") {
                AntonInput(
                    id, { id = it.trim() }, placeholder = "xxxxxxxx.access", mono = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Field("CF-Access-Client-Secret", hint = "Stored on this device only. Rotate it from the Zero Trust dashboard if the phone is lost.") {
                AntonInput(
                    secret, { secret = it.trim() }, placeholder = "service token secret", mono = true, secret = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AntonButton("Cancel", onClick = onDismiss, variant = ButtonVariant.Outline, size = ButtonSize.Lg, modifier = Modifier.weight(1f))
                AntonButton("Save", onClick = { onSave(url, id, secret) }, size = ButtonSize.Lg, modifier = Modifier.weight(1f))
            }
        }
    }
}
