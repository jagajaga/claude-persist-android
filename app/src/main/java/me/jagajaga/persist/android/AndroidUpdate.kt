package me.jagajaga.persist.android

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.jagajaga.persist.Container
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.Type
import me.jagajaga.persist.ui.viewer.UpdateCheck

/**
 * "Check for updates": the server fetches the newest GitHub release (with
 * its own `gh`), the phone downloads it through the gateway -- resuming if
 * the link drops -- and Android's installer takes over.
 */
@Composable
internal fun AndroidUpdateSection(c: Container) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installed = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var newer by remember { mutableStateOf<me.jagajaga.persist.data.AppRelease?>(null) }

    fun install(release: me.jagajaga.persist.data.AppRelease) {
        busy = true
        scope.launch {
            runCatching {
                status = "Fetching ${release.version} on the server…"
                val ready = c.store.appRelease(download = true)
                val path = ready.path ?: error("the server couldn't fetch it")
                val target = java.io.File(context.cacheDir, "updates/${ready.name}")
                c.downloads.download(c.settings.fileUrl(path), target) { done, total ->
                    status = "Downloading… ${me.jagajaga.persist.ui.bytes(done)} of ${me.jagajaga.persist.ui.bytes(if (total > 0) total else ready.size)}"
                }
                if (!context.packageManager.canRequestPackageInstalls()) {
                    status = "Allow this app to install updates, then tap Install again."
                    context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } else {
                    status = null
                    openExternally(context, target, "application/vnd.android.package-archive")
                }
            }.onFailure { status = "Update failed: ${it.message}" }
            busy = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("App version $installed", style = Type.small)
        val n = newer
        if (n != null) {
            Button(
                enabled = !busy,
                onClick = { install(n) },
                colors = ButtonDefaults.buttonColors(containerColor = Palette.button, contentColor = Palette.onButton),
            ) { Text("Install ${n.version}") }
        } else {
            OutlinedButton(enabled = !busy, onClick = {
                busy = true
                status = "Checking…"
                scope.launch {
                    runCatching { c.store.appRelease(download = false) }
                        .onSuccess { r ->
                            if (UpdateCheck.isNewer(r.version, installed)) { newer = r; status = "${r.version} is available" }
                            else status = "You have the newest version (${r.version})"
                        }
                        .onFailure { status = "Couldn't check: ${it.message}" }
                    busy = false
                }
            }) { Text("Check for updates") }
        }
        status?.let { Text(it, style = Type.small) }
    }
}

