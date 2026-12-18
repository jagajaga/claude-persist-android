package me.jagajaga.persist

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.net.GatewayClient
import me.jagajaga.persist.platform.Platform
import java.io.File

/**
 * The app's long-lived parts: one connection and one store for the process.
 *
 * [cookie] is the login the connection sends: whatever the platform's sign-in
 * left in its cookie jar for the server.
 */
class Container(
    val settings: Settings,
    dataDir: File,
    val platform: Platform,
    cookie: () -> String?,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val gateway = GatewayClient(
        scope = scope,
        wsUrl = { settings.wsUrl },
        cookie = cookie,
    )

    val store = Store(
        gateway,
        dataDir,
        scope,
        http = me.jagajaga.persist.net.HttpUploader(
            baseUrl = { settings.httpBase },
            cookie = cookie,
        ),
    )

    /** A chat a tapped notification asked for, until the UI has opened it. */
    val pendingOpen = MutableStateFlow<String?>(null)

    /** What the menu bar and its shortcuts ask of the screens (a desktop's File > New Chat). */
    val commands = MutableSharedFlow<AppCommand>(extraBufferCapacity = 8)

    val downloads = me.jagajaga.persist.net.Downloads(cookie = cookie)

    init {
        me.jagajaga.persist.ui.Form.desktop = platform.desk != null
        // Not started here: a push from Google starts the process too, and
        // must not open a connection that then streams every chat to a phone
        // in a pocket. The screen, or the background service, starts it.
        // Every connect: the server may be new, or may have lost the token.
        scope.launch { gateway.connected.collect { registerPush() } }
    }

    @Volatile
    private var onScreen = false
    private var pauseJob: kotlinx.coroutines.Job? = null

    /** The app came to the front: connect now. */
    fun onForeground() {
        onScreen = true
        pauseJob?.cancel()
        startGateway()
        gateway.reconnectNow()
    }

    /** Connect, once there is a server to connect to. */
    fun startGateway() {
        if (settings.hasServer) gateway.start()
    }

    /**
     * The app left the screen. Unless the background service is what brings
     * notifications, the connection closes: open, it carried every word of
     * every open chat to a phone nobody was looking at, and kept its radio
     * awake for hours. It waits a little first -- switching apps for a moment
     * should not reconnect -- and for anything still being sent.
     */
    fun onBackground() {
        onScreen = false
        pauseJob?.cancel()
        pauseJob = scope.launch {
            kotlinx.coroutines.delay(BACKGROUND_GRACE_MS)
            kotlinx.coroutines.withTimeoutOrNull(SEND_GRACE_MS) { store.outgoing.first { list -> list.none { it.failed == null } } }
            pauseIfIdle()
        }
    }

    /** Close the connection if neither the screen nor the background service needs it. */
    fun pauseIfIdle() {
        if (!onScreen && !platform.keepsConnection) gateway.stop()
    }

    /** A notification switch changed: tell the server which kinds to send. */
    fun pushPreferencesChanged() {
        scope.launch { registerPush() }
    }

    /** Google gave this phone a token (first launch, or a new one): tell the server. */
    fun pushToken(token: String) {
        if (settings.pushToken == token && settings.pushActive) return
        settings.pushToken = token
        scope.launch { registerPush() }
    }

    /**
     * Hand the token to the server. It answers whether it can send through
     * Google; an older server does not know the request at all. Either way
     * the background connection runs exactly when Google will not do.
     */
    private suspend fun registerPush() {
        val token = settings.pushToken ?: return
        val active = try {
            // Only the kinds switched on: the server sends no others, so a
            // switched-off kind no longer wakes the phone to be thrown away.
            val kinds = buildList {
                if (settings.notifyNeedsMe) add(kotlinx.serialization.json.JsonPrimitive("attention"))
                if (settings.notifyDone) add(kotlinx.serialization.json.JsonPrimitive("done"))
            }
            val answer = gateway.request(
                "registerPush",
                mapOf("token" to kotlinx.serialization.json.JsonPrimitive(token), "kinds" to kotlinx.serialization.json.JsonArray(kinds)),
            )
            ((answer as? kotlinx.serialization.json.JsonObject)?.get("enabled") as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
        } catch (e: me.jagajaga.persist.net.GatewayException) {
            false
        } catch (e: Exception) {
            return // no answer: try again on the next connect
        }
        if (active == settings.pushActive) return
        settings.pushActive = active
        // Starting a foreground service from the background can be refused; the next launch sorts it out.
        runCatching { platform.followNotifications() }
    }
}

/** Asked of the screens from outside them: the menu bar, a keyboard shortcut. */
enum class AppCommand {
    NewChat, Settings, Import, CloseChat, Back, SignIn, ToggleSidebar, Search, NextChat, PreviousChat, Feed, Files, Server,
    /** The last chat tab closed, back. */
    ReopenChat,
    /** Cmd+1 to Cmd+8: that tab. */
    Tab1, Tab2, Tab3, Tab4, Tab5, Tab6, Tab7, Tab8,
    /** Cmd+9: the last tab. */
    LastTab,
    ;

    /** Which tab a Tab command picks, 1 to 9 (9 the last); null for the others. */
    val tab: Int? get() = when (this) {
        Tab1 -> 1; Tab2 -> 2; Tab3 -> 3; Tab4 -> 4; Tab5 -> 5; Tab6 -> 6; Tab7 -> 7; Tab8 -> 8; LastTab -> 9
        else -> null
    }
}

private const val BACKGROUND_GRACE_MS = 30_000L
private const val SEND_GRACE_MS = 5 * 60_000L
