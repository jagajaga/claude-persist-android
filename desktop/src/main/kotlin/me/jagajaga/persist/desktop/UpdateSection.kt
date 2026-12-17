package me.jagajaga.persist.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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

@Composable
private fun Primary(label: String, onClick: () -> Unit) =
    Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = Palette.button, contentColor = Palette.onButton)) { Text(label) }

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
