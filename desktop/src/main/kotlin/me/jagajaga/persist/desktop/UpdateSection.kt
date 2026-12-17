package me.jagajaga.persist.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.jagajaga.persist.ui.Button
import me.jagajaga.persist.ui.Form
import me.jagajaga.persist.ui.OutlinedButton
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.Type
import me.jagajaga.persist.ui.bytes

/** The app's version in Settings, and the newer one when there is one. */
@Composable
fun UpdateSection(updater: Updater, version: String, openPage: (String) -> Unit, quit: () -> Unit) {
    val state by updater.state.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("App version $version", style = Type.small)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val s = state
            val installable = (s is UpdateState.Available && s.obstacle == null) || (s is UpdateState.Failed && s.version != null)
            when {
                installable -> Primary("Update and restart") { updater.install(quit) }
                s is UpdateState.Available -> Primary("Open the download page") { openPage(updater.page) }
                s is UpdateState.Idle || s is UpdateState.Failed -> OutlinedButton(onClick = updater::check) { Text("Check for updates") }
                else -> {}
            }
            Text(describe(s), style = Type.small, modifier = Modifier.weight(1f))
        }
    }
}

/** The same at the foot of the sidebar, where it is seen without opening Settings; nothing there while there is nothing to install. */
@Composable
fun UpdateNotice(updater: Updater, openPage: (String) -> Unit, quit: () -> Unit) {
    val state by updater.state.collectAsState()
    val s = state
    if (s is UpdateState.Idle || s is UpdateState.Checking) return
    Column(
        Modifier.padding(8.dp).fillMaxWidth().border(1.dp, Palette.border, Form.card).background(Palette.surface, Form.card).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (s) {
            is UpdateState.Available -> {
                Text("Version ${s.version} is available", style = Type.small.copy(color = Palette.text))
                if (s.obstacle == null) Primary("Update and restart", Modifier.fillMaxWidth()) { updater.install(quit) }
                else {
                    Text(s.obstacle, style = Type.tiny.copy(color = Palette.muted))
                    Primary("Open the download page", Modifier.fillMaxWidth()) { openPage(updater.page) }
                }
            }
            is UpdateState.Downloading -> {
                val part = if (s.total > 0) (s.done.toFloat() / s.total).coerceIn(0f, 1f) else 0f
                Text("Downloading ${s.version}… ${(part * 100).toInt()}%", style = Type.small.copy(color = Palette.text))
                Box(Modifier.fillMaxWidth().height(4.dp).background(Palette.track, Form.card)) {
                    Box(Modifier.fillMaxWidth(part).height(4.dp).background(Palette.button, Form.card))
                }
            }
            is UpdateState.Failed -> {
                Text(s.message, style = Type.small.copy(color = Palette.error))
                OutlinedButton(onClick = { if (s.version != null) updater.install(quit) else updater.check() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (s.version != null) "Try again" else "Check for updates")
                }
            }
            else -> Text(describe(s), style = Type.small.copy(color = Palette.text))
        }
    }
}

@Composable
private fun Primary(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Button(onClick = onClick, modifier = modifier, colors = ButtonDefaults.buttonColors(containerColor = Palette.button, contentColor = Palette.onButton)) { Text(label) }

/** The state in a sentence. */
fun describe(s: UpdateState): String = when (s) {
    is UpdateState.Idle -> s.note.orEmpty()
    UpdateState.Checking -> "Checking…"
    is UpdateState.Available -> "Version ${s.version} is available, ${bytes(s.size)}." + s.obstacle?.let { " $it" }.orEmpty()
    is UpdateState.Downloading -> "Downloading ${s.version}… ${bytes(s.done)} of ${bytes(s.total)}"
    is UpdateState.Installing -> "Checking ${s.version} before installing it…"
    is UpdateState.Ready -> "Restarting into ${s.version}…"
    is UpdateState.Failed -> s.message
}
