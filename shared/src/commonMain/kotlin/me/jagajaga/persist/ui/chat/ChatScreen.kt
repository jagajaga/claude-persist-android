package me.jagajaga.persist.ui.chat

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import me.jagajaga.persist.ui.list.Tabs
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Icon
import me.jagajaga.persist.ui.IconButton
import me.jagajaga.persist.ui.OutlinedButton
import me.jagajaga.persist.ui.Button
import androidx.compose.material3.ButtonDefaults
import me.jagajaga.persist.ui.DropdownMenu
import me.jagajaga.persist.ui.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.TextFieldValue
import me.jagajaga.persist.ui.enterSends
import me.jagajaga.persist.ui.Form
import me.jagajaga.persist.ui.PaneBar
import me.jagajaga.persist.ui.hoverFill
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import me.jagajaga.persist.ui.viewer.FileKind
import me.jagajaga.persist.ui.viewer.Links
import me.jagajaga.persist.ui.viewer.LocalImage
import me.jagajaga.persist.ui.viewer.MediaPreview
import me.jagajaga.persist.ui.viewer.ServerImage
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.jagajaga.persist.data.Mcp
import me.jagajaga.persist.data.OutgoingFile
import me.jagajaga.persist.data.OutgoingImage
import me.jagajaga.persist.data.SessionInfo
import me.jagajaga.persist.data.SessionLog
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.data.ToolNames
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.StatusDot
import me.jagajaga.persist.ui.Type
import me.jagajaga.persist.ui.clock
import me.jagajaga.persist.ui.markdown.MarkdownText

/**
 * What stays put while you swipe between chats: the title bar, the strip of
 * chats and the composer, all for whichever chat is in view. Only [thread] --
 * the conversation itself -- moves under the finger.
 */
@Composable
fun ChatFrame(
    store: Store,
    sessionId: String,
    /** Back to the list; null when the list is already beside the chat, and there is no arrow. */
    onBack: (() -> Unit)?,
    /** The chats along the top, in swipe order; this one among them. */
    strip: List<SessionInfo>,
    /** Showing this chat's tasks rather than the chat. */
    tasks: Boolean,
    /** The board's reply panel is open: what you type answers it. */
    replying: Boolean,
    onView: (tasks: Boolean) -> Unit,
    /** Text to start a message with, once; [onAsked] when the composer has it. */
    ask: String?,
    onAsked: () -> Unit,
    onSelect: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    /** A tab dragged to another place in the strip. */
    onMoveTab: (String, Int) -> Unit = { _, _ -> },
    onMove: (String) -> Unit,
    banner: @Composable () -> Unit,
    thread: @Composable ColumnScope.() -> Unit,
) {
    val sessions by store.sessions.collectAsState()
    val session = sessions.firstOrNull { it.id == sessionId }
    val scope = rememberCoroutineScope()
    val c = me.jagajaga.persist.platform.LocalContainer.current

    Column(
        Modifier
            .fillMaxSize()
            // One surface from the reply panel down to the edge of the screen: no seam at the composer.
            .background(if (replying) Palette.surface else Palette.page)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        val board by store.boards.board(sessionId).collectAsState()
        val answered by store.boards.answers.collectAsState()
        val decisions = store.boards.waiting(sessionId, board, answered)
        val onStop: () -> Unit = { scope.launch { runCatching { store.interrupt(sessionId) } } }
        if (Form.desktop) {
            ChatTabs(strip, sessionId, onSelect, onCloseTab, onMoveTab, onNew = { c.commands.tryEmit(me.jagajaga.persist.AppCommand.NewChat) })
            ChatBar(session, tasks, decisions, onView, onStop, onMove = { onMove(sessionId) })
        } else {
            TopBar(session, tasks, decisions, onView, onBack, onStop, onClose = { onCloseTab(sessionId) }, onMove = { onMove(sessionId) })
            if (strip.isNotEmpty()) ChatStrip(strip, sessionId, onSelect, onCloseTab)
        }
        banner()
        thread()
        SessionComposer(store, sessionId, session, tasks, replying, ask, onAsked)
    }
}

@Composable
internal fun SessionComposer(
    store: Store, sessionId: String, session: SessionInfo?,
    tasks: Boolean = false, replying: Boolean = false, ask: String? = null, onAsked: () -> Unit = {},
) {
        val scope = rememberCoroutineScope()
        val c = me.jagajaga.persist.platform.LocalContainer.current
        val events by store.events(sessionId).collectAsState()
        val models by store.models.collectAsState()
        val geminiModels by store.geminiModels.collectAsState()
        val codexModels by store.codexModels.collectAsState()
        val allAgents by store.agents.collectAsState()
        // Where this chat is working, refreshed when it opens and as each turn ends.
        var places by remember(sessionId) { mutableStateOf<List<me.jagajaga.persist.data.WorkPlace>>(emptyList()) }
        val turns = remember(events) { events.count { ThreadModel.isResult(it) } }
        LaunchedEffect(sessionId, turns) { runCatching { store.workPlaces(sessionId) }.onSuccess { places = it } }
        var optionsOpen by remember { mutableStateOf(false) }
        var mcpOpen by remember(sessionId) { mutableStateOf(false) }
        var compactAsk by remember { mutableStateOf(false) }
        // One composer, following the chat in view; each chat keeps its own draft.
        key(sessionId) { Composer(
            session,
            draftKey = sessionId,
            oneLine = tasks,
            replying = replying,
            ask = ask,
            onAsked = onAsked,
            pill = session?.let { Engines.pill(it, models, geminiModels, codexModels) } ?: "Default",
            filesDir = store.outgoingFilesDir,
            contextFill = remember(events) { ThreadModel.contextFill(events) },
            agents = allAgents[sessionId].orEmpty(),
            places = places,
            onStopAgent = { taskId -> scope.launch { runCatching { store.stopAgent(sessionId, taskId) } } },
            onCompact = { compactAsk = true },
            onOptions = { optionsOpen = true },
            // `/mcp` is the app's to answer, as the terminal's is Claude Code's: it opens the sheet and is never sent.
            onCommand = { text -> Mcp.isCommand(text).also { if (it) mcpOpen = true } },
            onToggleBypass = {
                session?.let { s ->
                    scope.launch {
                        runCatching { store.nextPermissionLevel(s) }
                            .onSuccess { level -> c.platform.toast("${level.label}: ${level.explain}") }
                    }
                }
            },
        ) { text, images, files -> store.send(sessionId, text, images, files) } }
        if (optionsOpen && session != null) OptionsSheet(store, session) { optionsOpen = false }
        if (mcpOpen) McpSheet(store, sessionId) { mcpOpen = false }
        if (compactAsk) {
            val engineName = Engines.name(Engines.of(session))
            me.jagajaga.persist.ui.AlertDialog(
                onDismissRequest = { compactAsk = false },
                title = { Text("Compact this conversation?") },
                text = { Text("$engineName summarises the conversation so far to free context. It runs as the next turn.", style = Type.body) },
                confirmButton = { me.jagajaga.persist.ui.TextButton(onClick = { compactAsk = false; store.send(sessionId, "/compact") }) { Text("Compact") } },
                dismissButton = { me.jagajaga.persist.ui.TextButton(onClick = { compactAsk = false }) { Text("Cancel") } },
            )
        }
}

/** One chat's conversation: the part a sideways swipe moves. */
@Composable
fun ChatThread(store: Store, sessionId: String, modifier: Modifier = Modifier) {
    // Opened: its notifications have done their job.
    val c = me.jagajaga.persist.platform.LocalContainer.current
    LaunchedEffect(sessionId) { me.jagajaga.persist.notify.Notices.clearChat(c, sessionId) }
    DisposableEffect(sessionId) {
        store.openChat(sessionId)
        onDispose { store.closeChat(sessionId) }
    }
    val sessions by store.sessions.collectAsState()
    val session = sessions.firstOrNull { it.id == sessionId }
    val events by store.events(sessionId).collectAsState()
    val outgoing by store.outgoing.collectAsState()
    val streaming by store.streaming(sessionId).collectAsState()
    val thinking by store.thinking(sessionId).collectAsState()
    // A notice's "Sign in to <account>": the same dialog the model sheet opens, for that account.
    var signInTo by remember { mutableStateOf<String?>(null) }
    signInTo?.let { account -> SignInDialog(store, account = account, onDone = { signInTo = null }) }
    // A notice's "Sign in to Codex": the device-code sign-in, for that Codex account.
    var codexSignInTo by remember { mutableStateOf<String?>(null) }
    codexSignInTo?.let { account -> CodexSignInDialog(store, account = account, onDone = { codexSignInTo = null }) }
    val mine = remember(outgoing, sessionId) { outgoing.filter { it.sessionId == sessionId } }
    val built = remember(events, mine) { ThreadModel.build(events, mine) }
    // Thinking live is the newest: the last finished stretch steps aside for it.
    val thinkingLive = thinking.isNotBlank()
    val items = remember(built, thinkingLive) { if (thinkingLive) built.filter { it !is ThreadItem.Thinking } else built }
    val scope = rememberCoroutineScope()

    Column(modifier) {
        val listState = rememberLazyListState()
        val hasEarlier = (events.firstOrNull()?.let { SessionLog.seqOf(it) } ?: 0) > 0
        var loadingEarlier by remember(sessionId) { mutableStateOf(false) }
        var earlierError by remember(sessionId) { mutableStateOf<String?>(null) }
        fun loadEarlier() {
            if (loadingEarlier || !hasEarlier) return
            loadingEarlier = true
            earlierError = null
            scope.launch {
                runCatching { store.loadEarlier(sessionId) }.onFailure { earlierError = it.message ?: "failed" }
                loadingEarlier = false
            }
        }
        // Where you were in this chat last time: at the bottom (the usual), or
        // somewhere up, reading. Pinned is decided by your own scrolling only,
        // so a burst of new messages can't knock you off the bottom.
        val remembered = remember(sessionId) { ScrollMemory.get(sessionId) }
        var pinned by remember(sessionId) { mutableStateOf(remembered?.pinned ?: true) }
        var landed by remember(sessionId) { mutableStateOf(false) }
        val headerRows = if (hasEarlier) 1 else 0
        suspend fun toBottom() {
            // Past the end is clamped to the last row; the scrollBy then reaches
            // the bottom of that row even when it is taller than the screen.
            listState.scrollToItem(items.size + 3)
            listState.scrollBy(100_000f)
        }
        LaunchedEffect(sessionId, items.isNotEmpty()) {
            if (landed || items.isEmpty()) return@LaunchedEffect
            val at = remembered?.key?.let { key -> items.indexOfFirst { it.key == key } }?.takeIf { it >= 0 }
            if (!pinned && at != null) listState.scrollToItem(at + headerRows, remembered!!.offset) else toBottom()
            landed = true
        }
        LaunchedEffect(listState) {
            snapshotFlow { listState.isScrollInProgress }.collect { moving ->
                if (!moving && landed) pinned = !listState.canScrollForward
            }
        }
        DisposableEffect(sessionId) {
            onDispose {
                val first = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key is String && (it.key as String).startsWith("e") }
                ScrollMemory.put(sessionId, ScrollMemory.Place(pinned, first?.key as? String, first?.let { -it.offset } ?: 0))
            }
        }
        // Follow the conversation while pinned to the bottom.
        LaunchedEffect(items.size, streaming.length, thinking.length, session?.running) {
            if (landed && pinned) toBottom()
        }
        // The keyboard opening or closing resizes the list from below. At the
        // bottom, stay at the bottom: the newest line, the working row with its
        // Stop, sits just above the input either way. (Scrolling back by the
        // height the keyboard gave up hid exactly that row.) Reading further
        // up, keep the same lines on screen instead.
        LaunchedEffect(listState) {
            var last = 0
            snapshotFlow { listState.layoutInfo.viewportSize.height }.collect { height ->
                if (last != 0 && height != last && landed) {
                    if (pinned) toBottom() else if (height < last) listState.scrollBy((last - height).toFloat())
                }
                last = height
            }
        }
        // Reaching the top pages the earlier part in; the list keeps its place.
        LaunchedEffect(listState, hasEarlier) {
            snapshotFlow { listState.firstVisibleItemIndex }
                .collect { first -> if (landed && first <= 1 && hasEarlier) loadEarlier() }
        }
        // The prompt behind what you are reading, and every other one a tap away.
        val prompts = remember(items) { ThreadModel.prompts(items) }
        val firstVisible by remember { derivedStateOf { listState.firstVisibleItemIndex - headerRows } }
        val reading = prompts.firstOrNull { it.first <= firstVisible }?.second ?: prompts.lastOrNull()?.second
        if (reading != null) PromptBar(reading, prompts) { index -> pinned = false; scope.launch { listState.animateScrollToItem(index + headerRows) } }
        // Every picture and video here: a tapped preview opens the viewer on it, swiping through the rest.
        val media = remember(items) { ThreadModel.media(items) }
        androidx.compose.runtime.CompositionLocalProvider(me.jagajaga.persist.ui.viewer.LocalGallery provides media) {
        ReadingColumn(Modifier.weight(1f).fillMaxWidth(), listState) { side ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = side, vertical = if (Form.desktop) 18.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (Form.desktop) 12.dp else 10.dp),
        ) {
            if (hasEarlier) {
                item(key = "earlier") {
                    EarlierRow(loading = loadingEarlier, error = earlierError, onLoad = ::loadEarlier)
                }
            }
            items(items, key = { it.key }) { item ->
                ThreadItemView(
                    item,
                    onPermission = { requestId, allow ->
                        scope.launch { runCatching { store.answerPermission(sessionId, requestId, allow) } }
                    },
                    onAnswers = { requestId, answers ->
                        scope.launch { runCatching { store.answerPermission(sessionId, requestId, true, answers) } }
                    },
                    onRetry = store::retry,
                    onDiscard = store::discard,
                    onSignIn = { signInTo = it },
                    onCodexSignIn = { codexSignInTo = it },
                    onContinueOn = if (item is ThreadItem.Notice && Engines.offerContinue(item, session)) {
                        val target = item.continueOn!!
                        { scope.launch { runCatching { store.setSessionEngine(sessionId, target) }.onFailure { e -> c.platform.toast("Couldn't move the chat: ${e.message}", long = true) } } }
                    } else null,
                )
            }
            if (thinking.isNotBlank()) item(key = "thinking-live") { ThinkingCard(thinking, live = true, agent = null, key = "thinking-live") }
            if (streaming.isNotBlank()) item(key = "streaming") { StreamingText(streaming) }
            if (session?.running == true) item(key = "working") {
                WorkingRow(ThreadModel.turnStart(events), onStop = { scope.launch { runCatching { store.interrupt(sessionId) } } })
            }
        }
        }
        }
        // Waiting on you: pinned above the input so it is never scrolled past.
        val waiting = remember(items) { ThreadModel.waiting(items) }
        if (waiting.isNotEmpty()) WaitingBar(waiting, agent = Engines.name(Engines.of(session))) { index -> pinned = false; scope.launch { listState.animateScrollToItem(index + headerRows) } }
    }
}

/**
 * A list of text to read: on a wide window its lines stop growing and stay in
 * the middle, while the whole pane still scrolls and the bar stays at its edge.
 * [content] gets how far from each side its rows start.
 */
@Composable
internal fun ReadingColumn(modifier: Modifier, state: androidx.compose.foundation.lazy.LazyListState, content: @Composable (side: androidx.compose.ui.unit.Dp) -> Unit) {
    if (!Form.desktop) return Box(modifier) { content(Form.edge) }
    val desk = me.jagajaga.persist.platform.LocalContainer.current.platform.desk
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        content(maxOf(Form.edge, (maxWidth - Form.readingWidth) / 2))
        desk?.run { Scrollbar(state) }
    }
}

/** One item of a thread, drawn the same in a chat and in the feed. */
@Composable
fun ThreadItemView(
    item: ThreadItem,
    onPermission: (requestId: String, allow: Boolean) -> Unit,
    onAnswers: (requestId: String, answers: Map<String, String>) -> Unit,
    onRetry: (clientMessageId: String) -> Unit = {},
    onDiscard: (clientMessageId: String) -> Unit = {},
    onSignIn: (account: String) -> Unit = {},
    onCodexSignIn: (account: String) -> Unit = {},
    /** Null where moving the chat to another engine isn't on offer (it is there already, or this isn't a chat). */
    onContinueOn: (() -> Unit)? = null,
) {
    when (item) {
        is ThreadItem.User -> UserBubble(item, onRetry, onDiscard)
        is ThreadItem.Assistant -> AssistantText(item)
        is ThreadItem.Tool -> ToolCard(item)
        is ThreadItem.Thinking -> ThinkingCard(item.text, live = false, agent = item.agent, key = item.key)
        is ThreadItem.Footer -> Footer(item)
        is ThreadItem.Permission -> PermissionCard(item) { allow -> onPermission(item.requestId, allow) }
        is ThreadItem.Question -> QuestionCard(item) { answers -> onAnswers(item.requestId, answers) }
        is ThreadItem.Notice -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.text, style = Type.small.copy(color = if (item.error) Palette.error else Palette.muted))
            // A login that failed: sign in again right here, as the panel offers.
            item.signIn?.let { account ->
                NoticeButton(if (account == "default") "Sign in to Claude" else "Sign in to $account") { onSignIn(account) }
            }
            item.codexSignIn?.let { account ->
                NoticeButton(if (account == "default") "Sign in to Codex" else "Sign in to Codex ($account)") { onCodexSignIn(account) }
            }
            // One engine is out: carry on with another.
            val target = item.continueOn
            if (onContinueOn != null && target != null) NoticeButton(Engines.continueLabel(target), onContinueOn)
        }
    }
}

/** What a notice offers to do about itself, as one pill. */
@Composable
private fun NoticeButton(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = Type.small.copy(color = Palette.onButton, fontWeight = FontWeight.SemiBold),
        modifier = Modifier
            .background(Palette.button, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
private fun EarlierRow(loading: Boolean, error: String?, onLoad: () -> Unit) {
    Box(Modifier.fillMaxWidth().clickable(enabled = !loading, onClick = onLoad).padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(
            when {
                loading -> "Loading earlier messages…"
                error != null -> "Couldn't load earlier messages — tap to retry"
                else -> "Load earlier messages"
            },
            style = Type.small.copy(color = if (error != null) Palette.error else Palette.accent),
        )
    }
}

/** Your open chats as tabs: tap one, or swipe the chat sideways; ✕ closes it. */
@Composable
private fun ChatStrip(strip: List<SessionInfo>, current: String, onSelect: (String) -> Unit, onClose: (String) -> Unit) {
    val state = rememberLazyListState()
    val index = strip.indexOfFirst { it.id == current }
    LaunchedEffect(index) { if (index >= 0) state.animateScrollToItem((index - 1).coerceAtLeast(0)) }
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().background(Palette.surface),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(strip, key = { it.id }) { s ->
            val on = s.id == current
            Row(
                Modifier
                    .background(if (on) Palette.accentSoft else Palette.surface, RoundedCornerShape(50))
                    .border(1.dp, if (on) Palette.focus else Palette.border, RoundedCornerShape(50))
                    .clickable(enabled = !on) { onSelect(s.id) }
                    .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusDot(working = s.working, error = s.status == "error")
                Spacer(Modifier.width(6.dp))
                Text(s.title, style = Type.tiny.copy(color = Palette.text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp))
                Engines.tag(s)?.let { Spacer(Modifier.width(5.dp)); me.jagajaga.persist.ui.Badge(it, Palette.accent) }
                // A finger-sized target, not just the glyph.
                Box(Modifier.size(26.dp).clickable { onClose(s.id) }, contentAlignment = Alignment.Center) {
                    Text("✕", style = Type.tiny.copy(color = Palette.muted))
                }
            }
        }
    }
}

@Composable
private fun TopBar(session: SessionInfo?, tasks: Boolean, decisions: Int, onView: (Boolean) -> Unit, onBack: (() -> Unit)?, onStop: () -> Unit, onClose: () -> Unit, onMove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Palette.surface).padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        }
        Column(if (onBack != null) Modifier.weight(1f) else Modifier.weight(1f).padding(start = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(session?.title ?: "", style = Type.title.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                session?.let { Engines.tag(it) }?.let { androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp)); me.jagajaga.persist.ui.Badge(it, Palette.accent) }
            }
            // The folder: tap to move the chat somewhere else.
            Text(
                (session?.cwd ?: "") + "  ✎",
                style = Type.tiny.copy(color = Palette.accent),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(enabled = session != null, onClick = onMove),
            )
        }
        ViewSwitch(tasks, decisions, onView)
        if (session?.running == true) {
            IconButton(onClick = onStop) { Icon(Icons.Filled.Stop, contentDescription = "Stop", tint = Palette.error) }
        }
        // Close this tab: the chat goes on running on the server, it just leaves your tabs.
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close tab") }
    }
}

/**
 * The open chats as tabs, as Firefox has them. All the same width, sharing
 * the bar until they reach their narrowest, then the strip scrolls. A tab is
 * picked as the button goes down, and dragged sideways to move it. The
 * middle button closes one. Closing with the mouse keeps the others' width
 * until the pointer leaves the strip, so the next tab's x comes under the
 * pointer and a row of tabs closes click by click. The x shows on every tab
 * wide enough for it, otherwise only on the one in view. + opens a new chat.
 */
@Composable
private fun ChatTabs(
    strip: List<SessionInfo>,
    current: String,
    onSelect: (String) -> Unit,
    onClose: (String) -> Unit,
    onMoveTab: (String, Int) -> Unit,
    onNew: () -> Unit,
) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    // The width tabs keep while you close them with the mouse.
    var frozen by remember { mutableStateOf<Dp?>(null) }
    // The tab being dragged, and how far from its place.
    var dragged by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    val order by rememberUpdatedState(strip.map { it.id })
    // The gesture outlives a redraw: it must call today's, not the first.
    val select by rememberUpdatedState(onSelect)
    val close by rememberUpdatedState(onClose)
    val move by rememberUpdatedState(onMoveTab)
    PaneBar {
        BoxWithConstraints(
            Modifier.weight(1f).padding(start = 8.dp).pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) if (awaitPointerEvent().type == PointerEventType.Exit) frozen = null
                }
            },
        ) {
            val fit = Tabs.width((maxWidth - NEW_TAB - TAB_GAP).value, strip.size, TAB_MIN.value, TAB_MAX.value, TAB_GAP.value).dp
            val width = frozen?.let { minOf(it, fit) } ?: fit
            val step = with(density) { (width + TAB_GAP).toPx() }
            val index = strip.indexOfFirst { it.id == current }
            LaunchedEffect(index, strip.size, width, scroll.viewportSize) {
                // Before the strip is laid out it has no width, and everything would look out of sight.
                if (index < 0 || scroll.viewportSize == 0) return@LaunchedEffect
                val start = (index * step).toInt()
                val end = start + with(density) { width.roundToPx() }
                when {
                    start < scroll.value -> scroll.animateScrollTo(start)
                    end > scroll.value + scroll.viewportSize -> scroll.animateScrollTo(end - scroll.viewportSize)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f, fill = false).horizontalScroll(scroll),
                    horizontalArrangement = Arrangement.spacedBy(TAB_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (s in strip) key(s.id) {
                        val on = s.id == current
                        val lifted = dragged == s.id
                        val closeByMouse by rememberUpdatedState {
                            frozen = width
                            close(s.id)
                        }
                        Row(
                            Modifier
                                .testTag("tab")
                                .zIndex(if (lifted) 1f else 0f)
                                .graphicsLayer { translationX = if (lifted) dragOffset else 0f }
                                .width(width)
                                .height(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                // The gesture comes before the look: a tab's look changes as the press
                                // picks it, and a change in the chain before it throws the gesture away
                                // half done, so a tab not in view could not be dragged.
                                .semantics {
                                    role = Role.Tab
                                    selected = on
                                    onClick { select(s.id); true }
                                }
                                .pointerInput(s.id, step) {
                                    awaitEachGesture {
                                        // A press of any button, and not one the x took. (awaitFirstDown
                                        // misses the middle button: it is not a "down" to it.)
                                        val first = awaitPointerEvent()
                                        if (first.type != PointerEventType.Press) return@awaitEachGesture
                                        val down = first.changes.firstOrNull { !it.isConsumed } ?: return@awaitEachGesture
                                        val buttons = first.buttons
                                        if (buttons.isTertiaryPressed) {
                                            down.consume()
                                            closeByMouse()
                                            return@awaitEachGesture
                                        }
                                        if (!buttons.isPrimaryPressed) return@awaitEachGesture
                                        // Taken here, so the bar under it does not move the window.
                                        down.consume()
                                        select(s.id)
                                        var moved = 0f
                                        var at = order.indexOf(s.id)
                                        while (true) {
                                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                            if (!change.pressed) break
                                            moved += change.positionChange().x
                                            change.consume()
                                            if (dragged == null && kotlin.math.abs(moved) < viewConfiguration.touchSlop) continue
                                            dragged = s.id
                                            var offset = moved
                                            // Past half the next tab, it changes places with it.
                                            while (offset > step / 2 && at < order.size - 1) {
                                                at++
                                                moved -= step
                                                offset -= step
                                                move(s.id, at)
                                            }
                                            while (offset < -step / 2 && at > 0) {
                                                at--
                                                moved += step
                                                offset += step
                                                move(s.id, at)
                                            }
                                            dragOffset = offset
                                        }
                                        dragged = null
                                        dragOffset = 0f
                                    }
                                }
                                .then(if (on || lifted) Modifier.background(Palette.track) else Modifier.hoverFill())
                                .padding(start = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StatusDot(working = s.working, error = s.status == "error", modifier = Modifier.size(7.dp))
                            Spacer(Modifier.width(7.dp))
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    s.title.ifBlank { "Untitled chat" },
                                    style = Type.small.copy(color = if (on) Palette.text else Palette.muted),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (width >= TAB_ROOMY) Engines.tag(s)?.let { Spacer(Modifier.width(5.dp)); me.jagajaga.persist.ui.Badge(it, Palette.accent) }
                            }
                            if (on || width >= TAB_ROOMY) {
                                Spacer(Modifier.width(3.dp))
                                Box(
                                    Modifier.size(18.dp).clip(RoundedCornerShape(4.dp)).hoverFill()
                                        .semantics { role = Role.Button; onClick { closeByMouse(); true } }
                                        // The press is the x's alone: the tab under it never sees it, so
                                        // closing another tab does not pick it first and leave you on its
                                        // neighbour instead of where you were.
                                        .pointerInput(Unit) {
                                            awaitEachGesture {
                                                val press = awaitPointerEvent()
                                                if (press.type != PointerEventType.Press || !press.buttons.isPrimaryPressed) return@awaitEachGesture
                                                val down = press.changes.firstOrNull() ?: return@awaitEachGesture
                                                down.consume()
                                                while (true) {
                                                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                                    change.consume()
                                                    if (!change.pressed) {
                                                        val p = change.position
                                                        if (p.x in 0f..size.width.toFloat() && p.y in 0f..size.height.toFloat()) closeByMouse()
                                                        break
                                                    }
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Close tab", tint = Palette.muted, modifier = Modifier.size(12.dp))
                                }
                            } else {
                                Spacer(Modifier.width(6.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.width(TAB_GAP))
                Box(
                    Modifier.testTag("new-tab").size(NEW_TAB).clip(RoundedCornerShape(6.dp)).hoverFill().clickable(onClickLabel = "New chat", onClick = onNew),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "New chat", tint = Palette.muted, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/** Firefox's: tabs share the bar between these widths. */
internal val TAB_MIN = 76.dp
internal val TAB_MAX = 225.dp
private val TAB_GAP = 2.dp
/** From this width a tab has room for its x and its Gemini mark; narrower, only the tab in view has the x. */
internal val TAB_ROOMY = 120.dp
private val NEW_TAB = 28.dp

/** Under the tabs: where the chat works, and the chat or its tasks. */
@Composable
private fun ChatBar(session: SessionInfo?, tasks: Boolean, decisions: Int, onView: (Boolean) -> Unit, onStop: () -> Unit, onMove: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Palette.surface)) {
        Row(Modifier.fillMaxWidth().height(34.dp).padding(start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                session?.cwd.orEmpty(),
                style = Type.tiny.copy(color = Palette.muted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)).hoverFill()
                    .clickable(enabled = session != null, onClickLabel = "Move to another folder", onClick = onMove)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
            Spacer(Modifier.weight(1f))
            if (session?.running == true) {
                Text("Stop", style = Type.tiny.copy(color = Palette.error, fontWeight = FontWeight.SemiBold), modifier = Modifier.clip(RoundedCornerShape(4.dp)).hoverFill().clickable(onClick = onStop).padding(horizontal = 8.dp, vertical = 4.dp))
                Spacer(Modifier.width(8.dp))
            }
            Row(Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.track).padding(2.dp)) {
                for (side in listOf(false, true)) {
                    val on = side == tasks
                    Row(
                        Modifier.height(20.dp).clip(RoundedCornerShape(5.dp)).background(if (on) Palette.surface else Color.Transparent)
                            .clickable(enabled = !on) { onView(side) }.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (side) "Tasks" else "Chat", style = Type.tiny.copy(color = if (on) Palette.text else Palette.muted, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal))
                        if (side && decisions > 0) {
                            Spacer(Modifier.width(5.dp))
                            Text("$decisions", style = Type.tiny.copy(color = Palette.onButton, fontWeight = FontWeight.SemiBold), modifier = Modifier.background(Palette.badge, CircleShape).padding(horizontal = 5.dp))
                        }
                    }
                }
            }
        }
        androidx.compose.material3.HorizontalDivider(color = Palette.hairline)
    }
}

/** The chat or its tasks; in the chat, the tasks side counts the decisions waiting on you. */
@Composable
private fun ViewSwitch(tasks: Boolean, decisions: Int, onView: (Boolean) -> Unit) {
    Row(Modifier.padding(start = 6.dp).background(Palette.track, RoundedCornerShape(12.dp)).padding(2.dp)) {
        for (side in listOf(false, true)) {
            val on = side == tasks
            Box(
                Modifier
                    .size(width = 40.dp, height = 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (on) Palette.surface else Color.Transparent)
                    .clickable(enabled = !on) { onView(side) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (side) Icons.Filled.Checklist else Icons.Outlined.ChatBubbleOutline,
                    contentDescription = if (side) (if (decisions > 0) "Tasks, $decisions waiting on you" else "Tasks") else "Chat",
                    tint = if (on) Palette.accent else Palette.muted,
                    modifier = Modifier.size(if (side) 23.dp else 20.dp),
                )
                if (side && !on && decisions > 0) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(2.dp).size(16.dp).background(Palette.badge, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        // In dp, not sp: it has to stay inside its circle whatever the text size.
                        val size = with(androidx.compose.ui.platform.LocalDensity.current) { 10.dp.toSp() }
                        Text("$decisions", style = Type.tiny.copy(color = Palette.onButton, fontWeight = FontWeight.SemiBold, fontSize = size, lineHeight = size))
                    }
                }
            }
        }
    }
}

/** "☰ What was the problem?" -- which exchange you are reading. */
@Composable
private fun PromptBar(text: String, prompts: List<Pair<Int, String>>, onJump: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().background(Palette.surface).clickable { open = true }.padding(horizontal = if (Form.desktop) 18.dp else 14.dp, vertical = if (Form.desktop) 5.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Menu, contentDescription = "Jump to a prompt", tint = Palette.accent, modifier = Modifier.size(if (Form.desktop) 14.dp else 18.dp))
            Spacer(Modifier.width(6.dp))
            Text(text.replace('\n', ' '), style = Type.small.copy(color = Palette.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 420.dp)) {
            for ((index, prompt) in prompts) {
                DropdownMenuItem(
                    text = {
                        Text(
                            (if (prompt == text) "✓ " else "   ") + prompt.replace('\n', ' '),
                            style = Type.small.copy(color = Palette.text),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = { open = false; onJump(index) },
                )
            }
        }
    }
}

/** "? Allow Bash?  +1 more  Show": what is waiting on you, above the input. */
@Composable
private fun WaitingBar(waiting: List<Pair<Int, ThreadItem>>, agent: String = "Claude", onShow: (Int) -> Unit) {
    val (index, first) = waiting.first()
    val label = when (first) {
        is ThreadItem.Permission -> "Allow ${first.toolName}?"
        is ThreadItem.Question -> first.questions.firstOrNull()?.question ?: "$agent asked a question"
        else -> ""
    }
    Row(
        Modifier.fillMaxWidth().background(Palette.accentSoft).padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("? ", style = Type.body.copy(color = Palette.warn, fontWeight = FontWeight.SemiBold))
        Text(label, style = Type.small.copy(color = Palette.text), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (waiting.size > 1) Text("+${waiting.size - 1} more  ", style = Type.tiny)
        Text("Show", style = Type.small.copy(color = Palette.accent, fontWeight = FontWeight.SemiBold), modifier = Modifier.clickable { onShow(index) }.padding(6.dp))
    }
}

/** The panel's branch chip: "⎇ main", a worktree's name, or "⋔ 3"; tap for every place, the current one ticked. */
@Composable
private fun PlacesChip(places: List<me.jagajaga.persist.data.WorkPlace>) {
    var open by remember { mutableStateOf(false) }
    val one = places.singleOrNull()
    val text = if (one != null) (if (one.worktree) "⋔ " else "⎇ ") + one.name else "⋔ ${places.size}"
    Box {
        Text(
            text,
            style = Type.tiny.copy(color = Palette.muted),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .widthIn(max = 110.dp)
                .border(1.dp, Palette.border, RoundedCornerShape(50))
                .clickable { open = true }
                .padding(horizontal = 9.dp, vertical = 6.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (p in places) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text((if (p.current) "✓ " else "   ") + (if (p.worktree) "⋔ " else "⎇ ") + p.name, style = Type.small.copy(color = Palette.text))
                            p.branch?.takeIf { it != p.name }?.let { Text("on $it", style = Type.tiny) }
                            Text(p.path, style = Type.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    onClick = { open = false },
                )
            }
        }
    }
}

/** The subagents working, as a count; tap for the list, each with a stop. */
@Composable
private fun AgentsChip(agents: List<me.jagajaga.persist.data.ActiveAgent>, onStop: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .border(1.dp, Palette.ok, RoundedCornerShape(50))
                .clickable { open = true }
                .padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(working = true)
            Spacer(Modifier.width(4.dp))
            Text("${agents.size}", style = Type.small.copy(color = Palette.ok))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (a in agents) {
                DropdownMenuItem(
                    text = { Text(a.description.ifBlank { a.kind ?: "subagent" }, style = Type.small.copy(color = Palette.text), maxLines = 2) },
                    trailingIcon = {
                        val task = a.taskId
                        if (task != null) Text("×", style = Type.title.copy(color = Palette.error), modifier = Modifier.clickable { onStop(task); open = false }.padding(6.dp))
                    },
                    onClick = {},
                )
            }
        }
    }
}

@Composable
private fun UserBubble(item: ThreadItem.User, onRetry: (String) -> Unit, onDiscard: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .border(if (Form.desktop) 1.dp else 1.5.dp, Palette.focus, Form.card)
                .background(Palette.surface, Form.card)
                .padding(horizontal = if (Form.desktop) 14.dp else 16.dp, vertical = if (Form.desktop) 9.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Long-press to select and copy, as in Claude's answers.
            if (item.text.isNotBlank()) androidx.compose.foundation.text.selection.SelectionContainer { Text(item.text, style = Type.body) }
            MediaRow(remember(item.text) { Links.mediaIn(item.text) })
            if (item.images.isNotEmpty()) {
                // Pictures as pictures; anything else (or a picture with no copy on the server) as a chip.
                val uri = LocalUriHandler.current
                item.images.forEachIndexed { i, name ->
                    val path = item.paths.getOrNull(i)
                    if (path != null && Links.kind(path) == FileKind.Image) {
                        ServerImage(path)
                    } else {
                        Chip("▣ $name", onClick = path?.let { p -> { uri.openUri(p) } })
                    }
                }
            }
        }
        val id = item.clientMessageId
        if (item.failed != null && id != null) {
            // Refused, not lost: say why, and let you decide.
            Row(Modifier.align(Alignment.End).padding(top = 3.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Not sent: ${item.failed}", style = Type.tiny.copy(color = Palette.error), maxLines = 2, modifier = Modifier.weight(1f, fill = false))
                Text("  Retry", style = Type.small.copy(color = Palette.accent, fontWeight = FontWeight.SemiBold), modifier = Modifier.clickable { onRetry(id) }.padding(4.dp))
                Text("Discard", style = Type.small.copy(color = Palette.muted), modifier = Modifier.clickable { onDiscard(id) }.padding(4.dp))
            }
        } else if (item.sending) {
            Text("sending…", style = Type.tiny, modifier = Modifier.align(Alignment.End).padding(top = 3.dp, end = 4.dp))
        }
    }
}

@Composable
private fun AssistantText(item: ThreadItem.Assistant) {
    Column(Modifier.agentStripe(item.agent).padding(start = if (item.agent != null) 10.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item.agent?.let { AgentChip(it) }
        MarkdownText(item.text)
        MediaRow(remember(item.text) { Links.mediaIn(item.text) })
    }
}

private fun elapsed(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s < 60) "${s}s" else if (s < 3600) "${s / 60}m ${s % 60}s" else "${s / 3600}h ${(s % 3600) / 60}m"
}

/** TodoWrite as the panel shows it: done struck through, the active one named by what it is doing. */
@Composable
private fun TodoList(todos: List<Todo>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (t in todos) {
            val done = t.status == "completed"
            val active = t.status == "in_progress"
            Row(verticalAlignment = Alignment.Top) {
                Text(if (done) "☑" else if (active) "◐" else "☐", style = Type.body.copy(color = if (active) Palette.accent else Palette.muted), modifier = Modifier.width(22.dp))
                Text(
                    if (active) t.activeForm ?: t.content else t.content,
                    style = Type.small.copy(
                        color = if (done) Palette.faint else Palette.text,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        textDecoration = if (done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                    ),
                )
            }
        }
    }
}

/** An edit's removed lines in red and added lines in green. */
@Composable
private fun DiffBlock(label: String, lines: List<DiffLine>) {
    Column {
        Text(label, style = Type.tiny.copy(fontWeight = FontWeight.SemiBold))
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .background(Palette.codeBg, RoundedCornerShape(6.dp))
                .clip(RoundedCornerShape(6.dp)),
        ) {
        // Each line's colour runs the width of the block (or of the longest
        // line, scrolled), not ragged at its own last character.
        Column(
            Modifier
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 6.dp)
                .widthIn(min = maxWidth)
                .width(androidx.compose.foundation.layout.IntrinsicSize.Max),
        ) {
            for (line in lines.take(2_000)) {
                val (bg, fg) = when (line.sign) {
                    '-' -> Palette.diffDelBg to Palette.diffDelText
                    '+' -> Palette.diffAddBg to Palette.diffAddText
                    else -> Color.Transparent to Palette.muted
                }
                Text(
                    "${line.sign} ${line.text}",
                    style = Type.code.copy(color = fg),
                    softWrap = false,
                    modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 8.dp),
                )
            }
        }
        }
    }
}

/** A reply as it arrives, with the panel's blinking caret at its end. */
@Composable
private fun StreamingText(text: String) {
    // A steady cursor: blinking it was part of the text, so every blink
    // re-read and laid out the whole answer so far, twice a second.
    MarkdownText("$text ▍")
}

/** Previews of the pictures and videos a message names, one under another. */
@Composable
private fun MediaRow(media: List<String>, maxHeight: androidx.compose.ui.unit.Dp = 240.dp) {
    if (media.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (m in media) MediaPreview(m, maxHeight = maxHeight)
    }
}

@Composable
private fun AgentChip(name: String) {
    val color = agentColor(name)
    Text(
        name,
        style = Type.tiny.copy(color = color),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .border(1.dp, color, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** Each subagent its own colour, as the panel gives them: the same name always the same colour. */
internal fun agentColor(name: String, colors: List<Color> = Palette.agents): Color = colors[Math.floorMod(name.hashCode(), colors.size)]

/** The coloured stripe down the left of a subagent's message or tool card. */
private fun Modifier.agentStripe(agent: String?): Modifier =
    if (agent == null) this else this.drawBehind {
        drawRect(agentColor(agent), size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height))
    }

@Composable
private fun Chip(text: String, onClick: (() -> Unit)? = null) {
    Text(
        text,
        style = Type.tiny.copy(color = if (onClick != null) Palette.accent else Palette.text),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .background(Palette.codeBg, RoundedCornerShape(50))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

/** Like the panel's: dot, agent, bold tool name, the command or path in mono. Tap for detail. */
/**
 * The frame of a card in the thread -- a tool call, a stretch of thinking:
 * one shape for one kind of thing, so restyling it restyles them all.
 */
@Composable
private fun CardFrame(agent: String?, onTap: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, agent?.let { agentColor(it).copy(alpha = 0.6f) } ?: Palette.border, Form.card)
            .background(Palette.surface, Form.card)
            .clip(Form.card)
            .agentStripe(agent)
            .clickable(onClick = onTap)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        content = content,
    )
}

/**
 * Claude's thinking, as the summary Claude gives of it: one line -- the
 * latest of it while it streams -- and the whole of it on a tap.
 */
@Composable
private fun ThinkingCard(text: String, live: Boolean, agent: String?, key: String) {
    var open by remember(key) { mutableStateOf(false) }
    val line = remember(text, live) {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        (if (live) lines.lastOrNull() else lines.firstOrNull()).orEmpty().replace("**", "")
    }
    CardFrame(agent, onTap = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Live, it pulses like anything working; done, a quiet grey dot: neither success nor failure.
            if (live) StatusDot(working = true) else Box(Modifier.size(9.dp).background(Palette.faint, CircleShape))
            agent?.let { AgentChip(it) }
            Text("Thinking", style = Type.body.copy(fontWeight = FontWeight.SemiBold))
            // Open, the text below says it all: the same line here would read twice.
            Text(
                if (open) "" else line,
                style = Type.small.copy(color = Palette.muted, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (open) {
            Spacer(Modifier.size(8.dp))
            if (live) Text(text.trim(), style = Type.body.copy(color = Palette.muted))
            else MarkdownText(text, tone = Palette.muted)
        }
    }
}

@Composable
private fun ToolCard(item: ThreadItem.Tool) {
    var open by remember(item.key) { mutableStateOf(false) }
    CardFrame(item.agent, onTap = { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusDot(working = !item.done, error = item.isError)
            item.agent?.let { AgentChip(it) }
            Text(item.name, style = Type.body.copy(fontWeight = FontWeight.SemiBold))
            Text(item.label, style = Type.code.copy(color = Palette.muted), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        // The model looking at a picture: show the picture. And whatever pictures
        // or videos the call made or named -- a screenshot saved, a clip cut.
        val readsImage = ThreadModel.readsImage(item)
        if (readsImage) {
            Spacer(Modifier.size(8.dp))
            ServerImage(item.label, maxHeight = 200.dp)
        }
        item.todos?.let { Spacer(Modifier.size(8.dp)); TodoList(it) }
        if (item.done) {
            val media = remember(item.input, item.result) {
                Links.mediaIn(item.input + "\n" + (item.result ?: ""), max = 4).filter { !(readsImage && it == item.label) }
            }
            if (media.isNotEmpty()) {
                Spacer(Modifier.size(8.dp))
                MediaRow(media, maxHeight = 180.dp)
            }
        }
        if (open) {
            if (ThreadModel.opensFile(item)) {
                val uri = LocalUriHandler.current
                Text(
                    "Open ${item.label.substringAfterLast('/')}",
                    style = Type.small.copy(color = Palette.accent),
                    modifier = Modifier.padding(top = 8.dp).clickable { uri.openUri(item.label) },
                )
            }
            Spacer(Modifier.size(8.dp))
            val diff = item.diff
            if (diff != null) DiffBlock(if (ToolNames.claude(item.name) == "Write") "NEW" else "DIFF", diff) else DetailBlock("IN", item.input)
            item.result?.let {
                Spacer(Modifier.size(6.dp))
                DetailBlock("OUT", it, error = item.isError)
            }
        }
    }
}

@Composable
private fun DetailBlock(label: String, body: String, error: Boolean = false) {
    Column {
        Text(label, style = Type.tiny.copy(fontWeight = FontWeight.SemiBold))
        // Paths in a tool's output -- a screenshot it saved, a log it wrote -- open on tap.
        val linkColor = Palette.accent
        val shown = remember(body, linkColor) {
            buildAnnotatedString {
                for ((piece, link) in Links.segments(body.take(20_000))) {
                    if (link == null) append(piece)
                    else withLink(me.jagajaga.persist.ui.viewer.LinkRouter.link(link, TextLinkStyles(SpanStyle(color = linkColor)))) { append(piece) }
                }
            }
        }
        Text(
            shown,
            style = Type.code.copy(color = if (error) Palette.error else Palette.text),
            modifier = Modifier
                .fillMaxWidth()
                .background(Palette.codeBg, RoundedCornerShape(6.dp))
                .heightIn(max = 320.dp)
                .horizontalScroll(rememberScrollState())
                .padding(8.dp),
        )
    }
}

@Composable
private fun Footer(item: ThreadItem.Footer) {
    Text(
        ThreadModel.footerText(item) { clock(it) },
        style = Type.tiny,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
private fun PermissionCard(item: ThreadItem.Permission, onAnswer: (Boolean) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.5.dp, if (item.resolved) Palette.border else Palette.warn, Form.card)
            .background(Palette.surface, Form.card)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Allow ${item.toolName}?", style = Type.body.copy(fontWeight = FontWeight.SemiBold))
        if (item.detail.isNotBlank()) Text(item.detail, style = Type.code.copy(color = Palette.muted))
        if (item.resolved) {
            Text(if (item.allowed == true) "Allowed" else "Denied", style = Type.small)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { onAnswer(true) }, colors = ButtonDefaults.buttonColors(containerColor = Palette.button, contentColor = Palette.onButton)) { Text("Allow") }
                OutlinedButton(onClick = { onAnswer(false) }) { Text("Deny") }
            }
        }
    }
}

@Composable
private fun QuestionCard(item: ThreadItem.Question, onAnswer: (Map<String, String>) -> Unit) {
    // Per question: the options picked (several, for multi-select) and any "Other…" text.
    val picked = remember(item.key) { mutableStateMapOf<String, Set<String>>() }
    val other = remember(item.key) { mutableStateMapOf<String, TextFieldValue>() }
    val otherOpen = remember(item.key) { mutableStateMapOf<String, Boolean>() }
    fun answerFor(q: Q): String? {
        val typed = other[q.question]?.text?.trim().orEmpty().takeIf { otherOpen[q.question] == true && it.isNotEmpty() }
        val chosen = picked[q.question].orEmpty()
        return (chosen.toList() + listOfNotNull(typed)).takeIf { it.isNotEmpty() }?.joinToString(", ")
    }
    fun submit() {
        val answers = item.questions.associate { it.question to (answerFor(it) ?: return) }
        onAnswer(answers)
    }
    // One single-choice question: a tap is the answer, as in the panel.
    val oneTap = item.questions.size == 1 && !item.questions[0].multiSelect
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.5.dp, if (item.resolved) Palette.border else Palette.focus, Form.card)
            .background(Palette.surface, Form.card)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (q in item.questions) {
            Text(q.header.uppercase(), style = Type.tiny.copy(fontWeight = FontWeight.SemiBold))
            Text(q.question, style = Type.body)
            val answered = item.answers[q.question]
            for ((label, description) in q.options) {
                val selected = if (answered != null) answered.split(", ").contains(label) else label in picked[q.question].orEmpty()
                Column(
                    Modifier
                        .fillMaxWidth()
                        .border(1.dp, if (selected) Palette.focus else Palette.border, Form.card)
                        .background(if (selected) Palette.accentSoft else Palette.surface, Form.card)
                        .clickable(enabled = !item.resolved) {
                            if (oneTap) {
                                onAnswer(mapOf(q.question to label))
                            } else {
                                val now = picked[q.question].orEmpty()
                                picked[q.question] = if (q.multiSelect) (if (label in now) now - label else now + label) else setOf(label)
                                if (!q.multiSelect) otherOpen[q.question] = false
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Text((if (q.multiSelect) (if (selected) "☑ " else "☐ ") else "") + label, style = Type.body.copy(fontWeight = FontWeight.Medium))
                    description?.let { Text(it, style = Type.small) }
                }
            }
            if (!item.resolved) {
                if (otherOpen[q.question] == true) {
                    androidx.compose.material3.OutlinedTextField(
                        value = other[q.question] ?: TextFieldValue(),
                        onValueChange = { other[q.question] = it },
                        placeholder = { Text("Your answer") },
                        modifier = Modifier.fillMaxWidth()
                            .enterSends(other[q.question] ?: TextFieldValue(), { other[q.question] = it }, ::submit),
                    )
                } else {
                    Text(
                        "Other…",
                        style = Type.body.copy(color = Palette.accent),
                        modifier = Modifier.clickable {
                            otherOpen[q.question] = true
                            if (!q.multiSelect) picked[q.question] = emptySet()
                        }.padding(vertical = 4.dp),
                    )
                }
            } else if (answered != null && q.options.none { answered.split(", ").contains(it.first) }) {
                Text("Answered: $answered", style = Type.small)
            }
        }
        if (!item.resolved && (!oneTap || otherOpen[item.questions[0].question] == true)) {
            val ready = item.questions.all { answerFor(it) != null }
            Button(
                onClick = ::submit,
                enabled = ready,
                colors = ButtonDefaults.buttonColors(containerColor = Palette.button, contentColor = Palette.onButton),
            ) { Text("Answer") }
        }
    }
}

@Composable
private fun WorkingRow(startedAt: Long?, onStop: () -> Unit) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1_000) } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        StatusDot(working = true)
        Spacer(Modifier.width(8.dp))
        // "Working… 14:02 · 1m 12s", as the panel's row: when it began and how long so far.
        val since = startedAt?.let { " ${clock(it)} · ${elapsed(now - it)}" } ?: ""
        Text("Working…$since", style = Type.small, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onStop, border = BorderStroke(1.dp, Palette.border)) { Text("Stop", color = Palette.text) }
    }
}

/** The panel's composer: a rounded box with + and the model pill, and the blue send button. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Composer(
    session: SessionInfo?,
    draftKey: String,
    /** On the task board: just the text, what to attach and Send. */
    oneLine: Boolean,
    replying: Boolean,
    ask: String?,
    onAsked: () -> Unit,
    pill: String,
    filesDir: java.io.File,
    contextFill: Double?,
    agents: List<me.jagajaga.persist.data.ActiveAgent>,
    places: List<me.jagajaga.persist.data.WorkPlace>,
    onStopAgent: (String) -> Unit,
    onCompact: () -> Unit,
    onOptions: () -> Unit,
    onToggleBypass: () -> Unit,
    /** A command the app answers itself (`/mcp`): true when it took the text, which then is not sent. */
    onCommand: (String) -> Boolean = { false },
    hint: String? = null,
    destination: String? = null,
    enabled: Boolean = true,
    onSend: (String, List<OutgoingImage>, List<OutgoingFile>) -> Unit,
) {
    // Each chat keeps what you had typed into it, across swipes to other chats.
    val textState = rememberTextFieldState(Drafts.get(draftKey))
    DisposableEffect(draftKey) { onDispose { Drafts.put(draftKey, textState.text.toString()) } }
    // As you type too, a moment after you pause: the app may be quit from here.
    LaunchedEffect(draftKey) {
        androidx.compose.runtime.snapshotFlow { textState.text.toString() }.collectLatest {
            kotlinx.coroutines.delay(400)
            Drafts.put(draftKey, it)
        }
    }
    val text = textState.text.toString()
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(ask) {
        if (ask == null) return@LaunchedEffect
        // Added to what you had already typed, never instead of it.
        textState.edit {
            if (length > 0 && !toString().endsWith("\n")) append("\n")
            append(ask)
            placeCursorAtEnd()
        }
        runCatching { focus.requestFocus() }
        onAsked()
    }
    val images = remember { mutableStateListOf<OutgoingImage>() }
    val files = remember { mutableStateListOf<OutgoingFile>() }
    var attachMenu by remember { mutableStateOf(false) }
    var attachError by remember { mutableStateOf<String?>(null) }
    val platform = me.jagajaga.persist.platform.LocalContainer.current.platform
    // Off the main thread: shrinking a 12 MP photo froze the app for seconds; a file may be large.
    val pickers = platform.rememberAttach(
        filesDir,
        onImage = { images += it },
        onFile = { files += it },
        onError = { attachError = it },
    )
    fun submit() {
        if (!enabled) return
        val typed = textState.text.toString()
        if (typed.isBlank() && images.isEmpty() && files.isEmpty()) return
        // Only the text goes: what is attached stays for the next message.
        if (onCommand(typed)) {
            textState.clearText()
            return
        }
        onSend(typed.trim(), images.toList(), files.toList())
        textState.clearText()
        Drafts.put(draftKey, "")
        images.clear()
        files.clear()
    }
    // The same three parts in both layouts, so the board's composer is the chat's, only shorter.
    val field: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.heightIn(min = 28.dp, max = 220.dp), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text(hint ?: Engines.placeholder(session, replying, oneLine), style = Type.body.copy(color = Palette.faint))
            BasicTextField(
                state = textState,
                textStyle = Type.body,
                cursorBrush = SolidColor(Palette.accent),
                // Images from the keyboard (Gboard's clipboard, stickers) and from a
                // paste: without a receiver the keyboard says the app can't take them.
                modifier = with(platform) {
                    Modifier.fillMaxWidth().focusRequester(focus).receiveImages(filesDir, onImage = { images += it }, onError = { attachError = it })
                        .enterSends(textState, ::submit)
                },
            )
        }
    }
    val attach: @Composable () -> Unit = {
        Box {
            Box(
                Modifier
                    .size(if (Form.desktop) 28.dp else 36.dp)
                    .border(1.dp, Palette.border, RoundedCornerShape(if (Form.desktop) 7.dp else 10.dp))
                    .clickable { attachMenu = true },
                contentAlignment = Alignment.Center,
            ) { Text("+", style = Type.title) }
            DropdownMenu(expanded = attachMenu, onDismissRequest = { attachMenu = false }) {
                DropdownMenuItem(text = { Text("Photo") }, onClick = {
                    attachMenu = false
                    pickers.pickPhotos()
                })
                DropdownMenuItem(text = { Text("File") }, onClick = {
                    attachMenu = false
                    attachError = null
                    pickers.pickFiles()
                })
            }
        }
    }
    val send: @Composable (androidx.compose.ui.unit.Dp) -> Unit = { size ->
        val canSend = enabled && (text.isNotBlank() || images.isNotEmpty() || files.isNotEmpty())
        Box(
            Modifier
                .size(size)
                .background(if (canSend) Palette.button else Palette.border, CircleShape)
                .clickable(enabled = canSend, onClick = ::submit),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.ArrowUpward, contentDescription = "Send", tint = Palette.onButton, modifier = Modifier.size(size * 0.54f)) }
    }
    val round = RoundedCornerShape(if (Form.desktop) 10.dp else 16.dp)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Column(
        Modifier
            // Its edges are the conversation's, on a window of any width.
            .widthIn(max = Form.readingWidth + Form.edge * 2)
            .fillMaxWidth()
            .padding(horizontal = if (Form.desktop) Form.edge else 10.dp, vertical = if (Form.desktop) 12.dp else 10.dp)
            .border(if (Form.desktop) 1.dp else 1.5.dp, Palette.focus, round)
            .background(Palette.surface, round)
            .padding(horizontal = if (oneLine) 8.dp else 12.dp, vertical = if (oneLine) 6.dp else 10.dp),
    ) {
        attachError?.let { Text(it, style = Type.tiny.copy(color = Palette.error), modifier = Modifier.padding(bottom = 4.dp)) }
        if (images.isNotEmpty() || files.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                files.toList().forEach { file ->
                    Row(
                        Modifier.background(Palette.codeBg, RoundedCornerShape(50)).padding(start = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("▤ ${file.name}", style = Type.tiny.copy(color = Palette.text), maxLines = 1)
                        Box(Modifier.size(32.dp).clickable { files.remove(file); java.io.File(file.localPath).delete() }, contentAlignment = Alignment.Center) {
                            Text("×", style = Type.body)
                        }
                    }
                }
                images.toList().forEach { image ->
                    Row(
                        Modifier.background(Palette.codeBg, RoundedCornerShape(50)).padding(start = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LocalImage(image, 36.dp)
                        // A real target for a finger, not the glyph.
                        Box(Modifier.size(32.dp).clickable { images.remove(image); image.localPath?.let { java.io.File(it).delete() } }, contentAlignment = Alignment.Center) {
                            Text("×", style = Type.body)
                        }
                    }
                }
            }
        }
        if (oneLine) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                attach()
                field(Modifier.weight(1f))
                destination?.let { Text(it, style = Type.tiny.copy(color = Palette.accent)) }
                send(if (Form.desktop) 30.dp else 44.dp)
            }
        } else {
            field(Modifier.fillMaxWidth())
            Spacer(Modifier.size(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                attach()
                Text(
                    pill,
                    style = Type.small.copy(color = Palette.text),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = if (Form.desktop) 320.dp else 150.dp)
                        .border(1.dp, Palette.border, RoundedCornerShape(50))
                        .clickable(enabled = session != null, onClick = onOptions)
                        .padding(horizontal = 12.dp, vertical = if (Form.desktop) 4.dp else 7.dp),
                )
                contextFill?.let { Box(Modifier.clickable(onClick = onCompact).padding(4.dp)) { ContextRing(it) } }
                if (places.isNotEmpty()) PlacesChip(places)
                // Everything after this sits at the right edge, as in the panel.
                Spacer(Modifier.weight(1f))
                if (agents.isNotEmpty()) AgentsChip(agents, onStopAgent)
                // Permissions: the panel's shield, as an icon only. A tap moves
                // ask -> bypass (orange) -> super bypass (red, with a bolt) -> ask.
                val level = session?.let { me.jagajaga.persist.data.PermissionLevel.of(it) } ?: me.jagajaga.persist.data.PermissionLevel.Ask
                val fill = when (level) {
                    me.jagajaga.persist.data.PermissionLevel.Ask -> Palette.surface
                    me.jagajaga.persist.data.PermissionLevel.Bypass -> Palette.warn
                    me.jagajaga.persist.data.PermissionLevel.SuperBypass -> Palette.error
                }
                Box(
                    Modifier
                        .size(if (Form.desktop) 30.dp else 40.dp)
                        .background(fill, CircleShape)
                        .border(1.dp, if (level == me.jagajaga.persist.data.PermissionLevel.Ask) Palette.border else fill, CircleShape)
                        .clickable(enabled = session != null, onClick = onToggleBypass),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (level == me.jagajaga.persist.data.PermissionLevel.SuperBypass) Icons.Filled.Bolt else Icons.Filled.Shield,
                        contentDescription = "Permissions: ${level.label}",
                        tint = if (level == me.jagajaga.persist.data.PermissionLevel.Ask) Palette.muted else Palette.onButton,
                        modifier = Modifier.size(if (Form.desktop) 16.dp else 20.dp),
                    )
                }
                send(if (Form.desktop) 30.dp else 52.dp)
            }
        }
    } }
}

/** How full the context window is, as the panel's ring. */
@Composable
private fun ContextRing(fill: Double) {
    val color = when {
        fill > 0.9 -> Palette.error
        fill > 0.75 -> Palette.warn
        else -> Palette.accent
    }
    androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx())
        drawCircle(Palette.border, style = stroke, radius = size.minDimension / 2 - stroke.width)
        drawArc(
            color,
            startAngle = -90f,
            sweepAngle = (360 * fill).toFloat(),
            useCenter = false,
            style = stroke,
            topLeft = androidx.compose.ui.geometry.Offset(stroke.width, stroke.width),
            size = androidx.compose.ui.geometry.Size(size.width - 2 * stroke.width, size.height - 2 * stroke.width),
        )
    }
}
