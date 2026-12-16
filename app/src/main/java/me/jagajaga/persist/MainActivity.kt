package me.jagajaga.persist

import android.os.Bundle
import android.webkit.CookieManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import me.jagajaga.persist.ui.chat.Engines
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.navigation.NavType
import androidx.navigation.navArgument
import me.jagajaga.persist.ui.viewer.AppUriHandler
import me.jagajaga.persist.ui.viewer.UpdateCheck
import me.jagajaga.persist.ui.viewer.ViewerScreen
import me.jagajaga.persist.ui.viewer.openExternally
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import me.jagajaga.persist.net.ConnectionState
import me.jagajaga.persist.ui.ChatListScreen
import me.jagajaga.persist.ui.ConnectionBanner
import me.jagajaga.persist.ui.FeedScreen
import me.jagajaga.persist.ui.FilesScreen
import me.jagajaga.persist.ui.LoginScreen
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.PersistTheme
import me.jagajaga.persist.ui.ThemeChoice
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import me.jagajaga.persist.ui.StatsBar
import me.jagajaga.persist.ui.StatsScreen
import me.jagajaga.persist.ui.Type
import me.jagajaga.persist.ui.chat.ChatPager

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
            PersistTheme { Root(c) }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** A tapped notification: its chat, on the side that shows what it was about. */
    private fun openFrom(intent: android.content.Intent?) {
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

/** No server yet (a fresh install, or an update from a version with one built in): ask for it first. */
@Composable
private fun Root(c: Container) {
    var hasServer by remember { mutableStateOf(c.settings.hasServer) }
    if (hasServer) {
        App(c)
    } else {
        me.jagajaga.persist.ui.ServerSetupScreen(c) {
            hasServer = true
            c.onForeground()
        }
    }
}

@Composable
private fun App(c: Container) {
    me.jagajaga.persist.ui.Pulse.Driver()
    val nav = rememberNavController()
    val state by c.gateway.state.collectAsState()
    val outgoing by c.store.outgoing.collectAsState()
    val route = nav.currentBackStackEntryAsState().value?.destination?.route

    // A tapped notification: straight to its chat.
    val pending by c.pendingOpen.collectAsState()
    LaunchedEffect(pending) {
        pending?.let { id ->
            // Over whatever is open, a chat included: back to the list, then
            // that chat. "Single top" kept a chat already on screen there,
            // so a notification for another chat opened the wrong one.
            nav.navigate("chat/$id") { popUpTo("main") }
            c.pendingOpen.value = null
        }
    }

    // An expired Authelia session takes you to its login, once, by itself.
    LaunchedEffect(state) {
        if (state is ConnectionState.NeedsLogin && route != "login") nav.navigate("login")
    }

    val sending by c.store.sendStatus.collectAsState()
    val banner: @Composable () -> Unit = {
        ConnectionBanner(
            state = state,
            queued = outgoing.size,
            onLogin = { nav.navigate("login") },
            onRetry = { c.gateway.reconnectNow() },
            sending = sending,
            onSendNow = { c.store.sendNow() },
        )
    }

    val context = LocalContext.current
    val uriHandler = remember(nav) {
        AppUriHandler(
            context,
            openFile = { path, line -> nav.navigate("view?path=" + Uri.encode(path) + (line?.let { "&line=$it" } ?: "")) },
        )
    }
    // Every link in the app goes through this, whatever Compose would do with it.
    val systemHandler = LocalUriHandler.current
    DisposableEffect(uriHandler) {
        me.jagajaga.persist.ui.viewer.LinkRouter.handler = uriHandler
        me.jagajaga.persist.ui.viewer.LinkRouter.fallback = { runCatching { systemHandler.openUri(it) } }
        onDispose { if (me.jagajaga.persist.ui.viewer.LinkRouter.handler === uriHandler) me.jagajaga.persist.ui.viewer.LinkRouter.handler = null }
    }
    CompositionLocalProvider(LocalUriHandler provides uriHandler) {
    Column(Modifier.fillMaxSize().background(Palette.page).statusBarsPadding()) {
        StatsBar(c.store, onOpen = { nav.navigate("server") { launchSingleTop = true } })
        Box(Modifier.weight(1f)) {
        NavHost(nav, startDestination = "main") {
            composable("server") {
                Column(Modifier.fillMaxSize()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                        Text("Server", style = Type.title.copy(fontWeight = FontWeight.SemiBold))
                    }
                    StatsScreen(c.store)
                }
            }
            composable("move/{id}") { entry ->
                val id = entry.arguments?.getString("id") ?: return@composable
                MoveChat(c, id, nav)
            }
            composable(
                "view?path={path}&line={line}",
                arguments = listOf(
                    navArgument("path") { type = NavType.StringType },
                    navArgument("line") { type = NavType.IntType; defaultValue = 0 },
                ),
            ) { entry ->
                ViewerScreen(c, entry.arguments?.getString("path") ?: "/", line = entry.arguments?.getInt("line")?.takeIf { it > 0 }) { nav.popBackStack() }
            }
            composable("main") { MainTabs(c, nav, banner) }
            composable("chat/{id}") { entry ->
                val id = entry.arguments?.getString("id") ?: return@composable
                ChatPager(c.store, id, onBack = { nav.popBackStack() }, onMove = { sid -> nav.navigate("move/$sid") }, banner = banner)
            }
            composable("new") { NewChat(c, nav) }
            composable("login") {
                LoginScreen(c.settings.baseUrl) {
                    c.gateway.reconnectNow()
                    nav.popBackStack()
                }
            }
            composable("settings") { SettingsScreen(c, nav) }
            composable("import") { ImportScreen(c, nav) }
        }
        }
    }
    }
}

private enum class Tab(val label: String) { Chats("Chats"), Feed("Feed"), Files("Files"), Server("Server") }

@Composable
private fun MainTabs(c: Container, nav: NavHostController, banner: @Composable () -> Unit) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val sessions by c.store.sessions.collectAsState()
    val feed by c.store.feed.collectAsState()
    Scaffold(
        containerColor = Palette.page,
        bottomBar = {
            NavigationBar(containerColor = Palette.surface) {
                Tab.entries.forEachIndexed { index, t ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        label = { Text(t.label) },
                        icon = {
                            Icon(
                                when (t) {
                                    Tab.Chats -> Icons.Filled.Chat
                                    Tab.Feed -> Icons.Filled.DynamicFeed
                                    Tab.Files -> Icons.Filled.Folder
                                    Tab.Server -> Icons.Filled.Memory
                                },
                                contentDescription = t.label,
                            )
                        },
                    )
                }
            }
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            Row(
                Modifier.fillMaxWidth().background(Palette.surface).padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(Tab.entries[tab].label, style = Type.title.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                if (Tab.entries[tab] == Tab.Chats) {
                    IconButton(onClick = { nav.navigate("import") }) {
                        Icon(Icons.Filled.Download, contentDescription = "Import a Claude Code session")
                    }
                }
                IconButton(onClick = { nav.navigate("settings") }) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
            }
            banner()
            when (Tab.entries[tab]) {
                Tab.Chats -> {
                    val viewed by c.store.viewed.collectAsState()
                    val usage by c.store.usage.collectAsState()
                    val geminiModels by c.store.geminiModels.collectAsState()
                    val scope = rememberCoroutineScope()
                    ChatListScreen(
                        sessions,
                        geminiModels = geminiModels,
                        onOpen = { nav.navigate("chat/${it.id}") },
                        onNew = { nav.navigate("new") },
                        viewed = viewed,
                        usage = usage?.let { u -> me.jagajaga.persist.ui.chat.Options.usageLine(u.windows) },
                        onRename = { s, title -> scope.launch { runCatching { c.store.rename(s.id, title) } } },
                        onDelete = { s -> scope.launch { runCatching { c.store.delete(s.id) } } },
                        onNewHere = { s ->
                            scope.launch {
                                // Another chat like this one: on Gemini too, when this one is.
                                runCatching { c.store.createSession(s.cwd, s.cwd.trimEnd('/').substringAfterLast('/') + "-", s.engine?.takeIf { it == Engines.GEMINI }) }
                                    .onSuccess { info -> nav.navigate("chat/${info.id}") }
                                    .onFailure { toast(context, "Couldn't start a chat: ${it.message}") }
                            }
                        },
                        onFork = { s ->
                            scope.launch {
                                runCatching { c.store.fork(s.id) }
                                    .onSuccess { info -> nav.navigate("chat/${info.id}") }
                                    .onFailure { toast(context, "Couldn't fork: ${it.message}") }
                            }
                        },
                    )
                }
                Tab.Feed -> FeedScreen(c.store, feed) { id ->
                    // What was tapped is a message, so the chat and not its tasks.
                    c.store.boards.showTasks(id, false)
                    nav.navigate("chat/$id")
                }
                Tab.Files -> FilesScreen(c.store, startPath = homeGuess(c))
                Tab.Server -> StatsScreen(c.store)
            }
        }
    }
}

/** Where the work lives: the common parent of the chats' folders, else /. */
private fun homeGuess(c: Container): String {
    val cwds = c.store.sessions.value.map { it.cwd }
    if (cwds.isEmpty()) return "/"
    var prefix = cwds.first()
    for (cwd in cwds) while (!cwd.startsWith(prefix)) prefix = prefix.substringBeforeLast('/', "")
    return prefix.trimEnd('/').ifEmpty { "/" }
}

/** A new chat: choose its folder on the server, then name it if you like. */
@Composable
private fun NewChat(c: Container, nav: NavHostController) {
    var folder by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    // Claude unless Gemini is picked; Gemini is offered only once Antigravity is signed in on the server.
    var engine by remember { mutableStateOf(Engines.CLAUDE) }
    val gemini by c.store.gemini.collectAsState()
    val geminiAccounts by c.store.geminiAccounts.collectAsState()
    LaunchedEffect(Unit) { c.store.refreshGemini() }
    val offerGemini = Engines.offerGemini(gemini, geminiAccounts)
    val startOn = if (offerGemini && engine == Engines.GEMINI) Engines.GEMINI else null
    val scope = rememberCoroutineScope()
    val chosen = folder
    Column(Modifier.fillMaxSize().background(Palette.page)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (chosen != null) folder = null else nav.popBackStack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(if (chosen == null) "New chat: choose its folder" else "New chat", style = Type.title.copy(fontWeight = FontWeight.SemiBold))
        }
        // Above both steps, so a folder made and started at once starts on the engine picked.
        if (offerGemini) {
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Runs on", style = Type.small)
                me.jagajaga.persist.ui.Toggle("Claude", engine == Engines.CLAUDE) { engine = Engines.CLAUDE }
                me.jagajaga.persist.ui.Toggle("Gemini", engine == Engines.GEMINI) { engine = Engines.GEMINI }
            }
        }
        if (chosen == null) {
            // Named after its folder to start with, as the panel does: "blooper2.0-".
            FilesScreen(
                c.store,
                startPath = homeGuess(c),
                pickFolder = { folder = it; if (title.isBlank()) title = it.trimEnd('/').substringAfterLast('/') + "-" },
                // A folder made for this chat: no second step, the chat starts in it at once.
                startChatIn = { made ->
                    scope.launch {
                        runCatching { c.store.createSession(made, made.trimEnd('/').substringAfterLast('/') + "-", startOn) }
                            .onSuccess { info -> nav.popBackStack(); nav.navigate("chat/${info.id}") }
                            .onFailure { folder = made; error = it.message }
                    }
                },
            )
        } else {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("In $chosen", style = Type.small)
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, style = Type.small.copy(color = Palette.error)) }
                Button(
                    onClick = {
                        scope.launch {
                            runCatching { c.store.createSession(chosen, title, startOn) }
                                .onSuccess { info ->
                                    nav.popBackStack()
                                    nav.navigate("chat/${info.id}")
                                }
                                .onFailure { error = it.message }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.button, contentColor = Palette.onButton),
                ) { Text("Start chat") }
            }
        }
    }
}

@Composable
private fun SettingsScreen(c: Container, nav: NavHostController) {
    Column(
        Modifier.fillMaxSize().background(Palette.page).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("Settings", style = Type.title.copy(fontWeight = FontWeight.SemiBold))
        }
        me.jagajaga.persist.ui.ServerForm(c, buttonLabel = "Save") {
            c.gateway.reconnectNow()
            nav.popBackStack()
        }
        OutlinedButton(onClick = { nav.navigate("login") }) { Text("Log in again") }
        ThemeSection(c)
        NotifySection(c)
        AccountsSection(c)
        GeminiSection(c)
        UpdateSection(c)
        OutlinedButton(onClick = {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            c.gateway.reconnectNow()
        }) { Text("Log out") }
    }
}

/**
 * Claude accounts on the server: sign an expired one in again, or make a
 * long-lived token for a bot. Neither switches the account in use, so running
 * chats are not interrupted.
 */
@Composable
private fun AccountsSection(c: Container) {
    val accounts by c.store.accounts.collectAsState()
    LaunchedEffect(Unit) { c.store.refreshOptions() }
    var signIn by remember { mutableStateOf<String?>(null) }
    var token by remember { mutableStateOf<String?>(null) }
    var refreshAfter by remember { mutableStateOf(false) }
    LaunchedEffect(refreshAfter) { if (refreshAfter) { c.store.refreshOptions(); refreshAfter = false } }
    fun nameOf(a: me.jagajaga.persist.data.AccountInfo) = if (a.configDir == null) "default" else a.name
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Claude accounts", style = Type.small.copy(fontWeight = FontWeight.SemiBold))
        if (accounts.isEmpty()) Text("Loading…", style = Type.tiny)
        for (a in accounts) {
            val dead = !a.signedIn || a.loginExpired
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.name + if (a.active) " · in use" else "", style = Type.body)
                    a.email?.let { Text(it, style = Type.small.copy(color = Palette.muted), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                    // Its limits: each window's use and when it resets; a used-up one in red.
                    for (line in me.jagajaga.persist.ui.chat.Options.limitLines(a, System.currentTimeMillis())) {
                        Text(
                            "${line.label} ${line.percent}%" + (line.resets?.let { " · $it" } ?: ""),
                            style = Type.tiny.copy(color = if (line.full) Palette.error else Palette.muted),
                        )
                    }
                    Text(
                        when {
                            !a.signedIn -> "Not signed in"
                            a.loginExpired -> "Login expired"
                            else -> "Signed in"
                        },
                        style = Type.tiny.copy(color = if (dead) Palette.error else Palette.muted),
                    )
                }
                if (dead) TextButton(onClick = { signIn = nameOf(a) }) { Text("Sign in again") }
                TextButton(onClick = { token = nameOf(a) }) { Text("Token for a bot") }
            }
        }
        Text("Signing in again or making a token leaves the account in use as it is, so running chats keep going.", style = Type.tiny)
    }
    signIn?.let { name -> me.jagajaga.persist.ui.chat.SignInDialog(c.store, onDone = { signIn = null; refreshAfter = true }, account = name) }
    token?.let { name -> me.jagajaga.persist.ui.chat.SignInDialog(c.store, onDone = { token = null }, account = name, forToken = true) }
}

/**
 * Gemini, through Antigravity on the server: all known Google accounts, their
 * active marker and quotas, and adding/re-signing into accounts. Falls back
 * gracefully to single-account `geminiStatus` on older servers.
 */
@Composable
private fun GeminiSection(c: Container) {
    val status by c.store.gemini.collectAsState()
    val accounts by c.store.geminiAccounts.collectAsState()
    var signInTarget by remember { mutableStateOf<String?>(null) }
    var addAccount by remember { mutableStateOf(false) }
    var refreshAfter by remember { mutableStateOf(false) }
    LaunchedEffect(refreshAfter) { if (refreshAfter) { c.store.refreshGemini(); refreshAfter = false } }
    val s = status
    if (s == null && accounts.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Gemini (Antigravity)", style = Type.small.copy(fontWeight = FontWeight.SemiBold))
        if (accounts.isNotEmpty()) {
            if (s?.installed == false) {
                Text("Antigravity isn't installed on the server", style = Type.tiny.copy(color = Palette.error))
            } else {
                val now = System.currentTimeMillis()
                for (a in accounts) {
                    val dead = !a.signedIn || a.loginExpired
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.name + if (a.active) " · in use" else "", style = Type.body)
                            a.email?.let { Text(it, style = Type.small.copy(color = Palette.muted), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                            for (line in Engines.quotaLines(a, now)) {
                                Text(line.text, style = Type.tiny.copy(color = if (line.empty) Palette.error else Palette.muted))
                            }
                            Text(
                                when {
                                    !a.signedIn -> "Not signed in"
                                    a.loginExpired -> "Login expired"
                                    else -> "Signed in"
                                },
                                style = Type.tiny.copy(color = if (dead) Palette.error else Palette.muted),
                            )
                        }
                        if (dead) {
                            TextButton(onClick = { signInTarget = if (a.configDir == null) "default" else a.name }) {
                                Text(if (!a.signedIn) "Sign in to Gemini" else "Sign in again")
                            }
                        }
                    }
                }
                OutlinedButton(onClick = { addAccount = true }) { Text("Add Google account…") }
            }
        } else if (s != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    s.email?.let { Text(it, style = Type.body, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                    for (line in Engines.quotaLines(s, System.currentTimeMillis())) {
                        Text(line.text, style = Type.tiny.copy(color = if (line.empty) Palette.error else Palette.muted))
                    }
                    Text(
                        when {
                            !s.installed -> "Antigravity isn't installed on the server"
                            s.signedIn -> "Signed in"
                            else -> "Not signed in"
                        },
                        style = Type.tiny.copy(color = if (s.signedIn) Palette.muted else Palette.error),
                    )
                }
                if (s.installed && !s.signedIn) TextButton(onClick = { signInTarget = "default" }) { Text("Sign in to Gemini") }
            }
        }
    }
    signInTarget?.let { target ->
        me.jagajaga.persist.ui.chat.GeminiSignInDialog(c.store, account = target, onDone = { signInTarget = null; refreshAfter = true })
    }
    if (addAccount) {
        me.jagajaga.persist.ui.chat.GeminiSignInDialog(c.store, onDone = { addAccount = false; refreshAfter = true })
    }
}

/**
 * "Check for updates": the server fetches the newest GitHub release (with
 * its own `gh`), the phone downloads it through the gateway -- resuming if
 * the link drops -- and Android's installer takes over.
 */
@Composable
private fun UpdateSection(c: Container) {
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

/**
 * Two switches: when a chat needs you (a permission like "Allow Bash?", or a
 * question), and when a turn finishes. They arrive through Google when the
 * server sends them that way, and over a background connection otherwise.
 */
@Composable
private fun NotifySection(c: Container) {
    val context = LocalContext.current
    var needsMe by remember { mutableStateOf(c.settings.notifyNeedsMe) }
    var done by remember { mutableStateOf(c.settings.notifyDone) }
    fun apply() {
        c.settings.notifyNeedsMe = needsMe
        c.settings.notifyDone = done
        me.jagajaga.persist.notify.Notifications.follow(context)
        c.pushPreferencesChanged()
    }
    // Asked for once, the first time either switch goes on.
    var pendingSwitch by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted -> pendingSwitch?.invoke(granted); pendingSwitch = null; apply() }
    fun switch(want: Boolean, set: (Boolean) -> Unit) {
        val needPermission = want && android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        if (needPermission) {
            pendingSwitch = set
            ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            set(want)
            apply()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Notifications", style = Type.small.copy(fontWeight = FontWeight.SemiBold))
        NotifyRow("When a chat needs me", "A permission to allow (\"Allow Bash?\") or a question to answer", needsMe) { want -> switch(want) { needsMe = it } }
        NotifyRow("When a turn finishes", "With the first line of what it did", done) { want -> switch(want) { done = it } }
        if (needsMe || done) {
            Text(
                if (c.settings.pushActive) "Delivered by Google, so they arrive with the app closed and nothing stays running."
                else "Keeps a connection open while the app is closed; Android shows a small notification for that.",
                style = Type.tiny,
            )
        }
    }
}

/** Light, or VS Code's Dark (Visual Studio): every screen repaints at once. */
@Composable
private fun ThemeSection(c: Container) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Theme", style = Type.small.copy(fontWeight = FontWeight.SemiBold))
        for (choice in ThemeChoice.entries) {
            val selected = Palette.theme == choice
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        c.settings.theme = choice.id
                        Palette.theme = choice
                    }
                    .semantics { this.selected = selected },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 10.dp, top = 10.dp, bottom = 10.dp))
                Text(choice.label, style = Type.body)
            }
        }
    }
}

@Composable
private fun NotifyRow(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.body)
            Text(detail, style = Type.tiny)
        }
        androidx.compose.material3.Switch(
            checked = on,
            onCheckedChange = onChange,
            colors = androidx.compose.material3.SwitchDefaults.colors(uncheckedThumbColor = Palette.switchOff, uncheckedBorderColor = Palette.switchOff),
        )
    }
}

/** Bring an existing Claude Code conversation on the server in as a chat, as the panel's Import does. */
@Composable
private fun ImportScreen(c: Container, nav: NavHostController) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<me.jagajaga.persist.data.ClaudeSessionCandidate>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching { c.store.claudeSessions() }.onSuccess { list = it.sortedByDescending { s -> s.mtimeMs } }.onFailure { error = it.message }
    }
    Column(Modifier.fillMaxSize().background(Palette.page)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text("Import a Claude Code session", style = Type.title.copy(fontWeight = FontWeight.SemiBold))
        }
        error?.let { Text(it, style = Type.small.copy(color = Palette.error), modifier = Modifier.padding(16.dp)) }
        val items = list
        if (items == null && error == null) Text("Looking…", style = Type.small, modifier = Modifier.padding(16.dp))
        if (items != null && items.isEmpty()) Text("No Claude Code sessions on the server", style = Type.small, modifier = Modifier.padding(16.dp))
        androidx.compose.foundation.lazy.LazyColumn {
            items(items.orEmpty().size) { i ->
                val s = items!![i]
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Palette.surface)
                        .clickable(enabled = !busy) {
                            busy = true
                            scope.launch {
                                runCatching { c.store.importClaudeSession(s.file) }
                                    .onSuccess { info -> nav.popBackStack(); nav.navigate("chat/${info.id}") }
                                    .onFailure { error = it.message }
                                busy = false
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(s.title.ifBlank { s.sdkSessionId }, style = Type.body, maxLines = 2)
                    Text("${me.jagajaga.persist.ui.ago(s.mtimeMs.toLong())} · ${s.cwd}", style = Type.tiny, maxLines = 1)
                }
                androidx.compose.material3.HorizontalDivider(color = Palette.border)
            }
        }
    }
}

/** Pick a new folder for a chat; its next turn runs there, conversation intact. */
@Composable
private fun MoveChat(c: Container, sessionId: String, nav: NavHostController) {
    val sessions by c.store.sessions.collectAsState()
    val session = sessions.firstOrNull { it.id == sessionId }
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(Palette.page)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Column {
                Text("Move chat to another folder", style = Type.title.copy(fontWeight = FontWeight.SemiBold))
                Text("Now in ${session?.cwd ?: "…"}", style = Type.tiny)
            }
        }
        error?.let { Text(it, style = Type.small.copy(color = Palette.error), modifier = Modifier.padding(horizontal = 16.dp)) }
        FilesScreen(c.store, startPath = session?.cwd ?: homeGuess(c), pickFolder = { target = it })
    }
    target?.let { to ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { target = null },
            title = { Text("Move this chat?") },
            text = { Text("The next message runs in $to, with the whole conversation so far.", style = Type.body) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    target = null
                    scope.launch {
                        runCatching { c.store.setSessionCwd(sessionId, to) }
                            .onSuccess { nav.popBackStack() }
                            .onFailure { error = it.message }
                    }
                }) { Text("Move") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { target = null }) { Text("Cancel") } },
        )
    }
}

private fun toast(context: android.content.Context, text: String) =
    android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
