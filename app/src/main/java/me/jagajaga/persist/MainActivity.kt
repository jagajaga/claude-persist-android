package me.jagajaga.persist

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.Text
import me.jagajaga.persist.ui.TextButton
import me.jagajaga.persist.android.AndroidUpdateSection
import me.jagajaga.persist.notify.UpdateAlerts
import me.jagajaga.persist.ui.AlertDialog
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb
import me.jagajaga.persist.platform.LocalContainer
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.PersistTheme
import me.jagajaga.persist.ui.Root
import me.jagajaga.persist.ui.ThemeChoice
import android.graphics.Color as AndroidColor

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = container
        // The chosen theme before the first frame, so nothing flashes light first.
        Palette.theme = ThemeChoice.of(c.settings.theme)
        applyTheme(Palette.theme)
        // Only a fresh launch: an activity recreated (rotation, back from recents)
        // still carries the old notification's intent and would jump there again.
        if (savedInstanceState == null) openFrom(intent)
        me.jagajaga.persist.notify.Notifications.follow(this)
        me.jagajaga.persist.notify.Push.fetchToken(applicationContext) { c.pushToken(it) }
        setContent {
            // Bars and window follow a theme chosen in Settings, at once.
            val theme = Palette.theme
            LaunchedEffect(theme) { applyTheme(theme) }
            PersistTheme { CompositionLocalProvider(LocalContainer provides c) {
                Root(c)
                UpdateAlerts.pending.collectAsState().value?.let { version ->
                    val close = { UpdateAlerts.pending.value = null }
                    AlertDialog(
                        onDismissRequest = close,
                        title = { Text("Update available") },
                        text = { AndroidUpdateSection(c, version) },
                        confirmButton = { TextButton(onClick = close) { Text("Later") } },
                    )
                }
            } }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** A tapped notification: its chat, on the side that shows what it was about. */
    private fun openFrom(intent: android.content.Intent?) {
        if (intent?.action == UpdateAlerts.ACTION) {
            UpdateAlerts.open(this)
            return
        }
        val id = intent?.getStringExtra(me.jagajaga.persist.notify.Notifications.EXTRA_CHAT) ?: return
        container.store.boards.showTasks(id, intent.getBooleanExtra(me.jagajaga.persist.notify.Notifications.EXTRA_TASKS, false))
        container.pendingOpen.value = id
    }

    override fun onStart() {
        super.onStart()
        me.jagajaga.persist.notify.AppVisibility.visible = true
        container.onForeground()
    }

    override fun onStop() {
        me.jagajaga.persist.notify.AppVisibility.visible = false
        container.onBackground()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Back from the background: the socket may well have died while we were
        // away, and there is no reason to wait out a backoff to find out.
        container.gateway.reconnectNow()
    }
}

/**
 * The window around the app in [theme]: system bar icons that read on its
 * page (the default follows the phone, which drew a dark phone's white clock
 * on the light app's white bar), the window behind the first frame, and on
 * Android 12 and later the launch screen itself, which the system draws
 * from the app's night resources before any of our code runs.
 */
private fun ComponentActivity.applyTheme(theme: ThemeChoice) {
    val dark = theme.scheme.dark
    val bars = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
    else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
    enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(theme.scheme.page.toArgb()))
    if (android.os.Build.VERSION.SDK_INT >= 31) {
        val night = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        val want = if (dark) android.content.res.Configuration.UI_MODE_NIGHT_YES else android.content.res.Configuration.UI_MODE_NIGHT_NO
        // Only on a change: it is remembered by the system, and recreates the activity.
        if (night != want) {
            getSystemService(android.app.UiModeManager::class.java).setApplicationNightMode(
                if (dark) android.app.UiModeManager.MODE_NIGHT_YES else android.app.UiModeManager.MODE_NIGHT_NO,
            )
        }
    }
}
