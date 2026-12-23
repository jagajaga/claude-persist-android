package me.jagajaga.persist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.jagajaga.persist.data.FeedItem
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.ui.chat.Engines
import me.jagajaga.persist.ui.chat.FeedEntry
import me.jagajaga.persist.ui.chat.FeedModel
import me.jagajaga.persist.ui.chat.ThreadItemView

/**
 * Every agent's conversation as one chat: what each is saying and doing, in
 * the order it happens, with the chat's name above each run of its messages.
 * Drawn with the chat screen's own pieces, so a tool card or a permission
 * reads -- and answers -- the same here as there.
 */
@Composable
fun FeedScreen(store: Store, items: List<FeedItem>, onOpen: (String) -> Unit) {
    DisposableEffect(Unit) {
        store.wantFeed(true)
        onDispose { store.wantFeed(false) }
    }
    val sessions by store.sessions.collectAsState()
    val byId = remember(sessions) { sessions.associateBy { it.id } }
    val titles = remember(sessions) { sessions.associate { it.id to it.title } }
    var mainOnly by rememberSaveable { mutableStateOf(false) }
    val entries = remember(items, titles, mainOnly) { FeedModel.build(items, titles, mainOnly) }
    val running = remember(sessions) { FeedModel.recipients(sessions) }
    var broadcast by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    // The chat a reply goes to: picked by tapping any of its messages or its name.
    var replyTo by remember { mutableStateOf<String?>(null) }

    // Like a chat: open on the newest, then follow while you are at the bottom.
    var landed by remember(mainOnly) { mutableStateOf(false) }
    LaunchedEffect(entries.size, mainOnly) {
        if (entries.isEmpty()) return@LaunchedEffect
        val last = listState.layoutInfo.totalItemsCount - 1
        val atBottom = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= last - 3 } ?: true
        if (!landed || atBottom) listState.scrollToItem(entries.size + 1)
        landed = true
    }

    Column(Modifier.fillMaxSize().background(Palette.page).imePadding()) {
    FeedActions(mainOnly, { mainOnly = !mainOnly }, running.size) { broadcast = true }
    if (broadcast) {
        BroadcastDialog(running, { broadcast = false }) { id, text -> store.send(id, text) }
    } }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        if (entries.isEmpty()) Text("Nothing yet", style = Type.small, modifier = Modifier.align(Alignment.Center))
        me.jagajaga.persist.ui.chat.ReadingColumn(Modifier.fillMaxSize(), listState) { side ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = side, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(entries, key = { it.key }) { entry ->
                when (entry) {
                    is FeedEntry.Header -> {
                        val session = byId[entry.sessionId]
                        ChatHeader(
                            entry,
                            working = session?.working == true,
                            tag = Engines.tag(session),
                            picked = entry.sessionId == replyTo,
                            onPick = { replyTo = entry.sessionId },
                            onOpen = { onOpen(entry.sessionId) },
                        )
                    }
                    is FeedEntry.Item -> {
                        val picked = entry.sessionId == replyTo
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clickable { replyTo = entry.sessionId }
                                .then(if (picked) Modifier.drawBehind { drawRect(Palette.accent, size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)) }.padding(start = 9.dp) else Modifier),
                        ) {
                            ThreadItemView(
                                entry.item,
                                onPermission = { requestId, allow ->
                                    scope.launch { runCatching { store.answerPermission(entry.sessionId, requestId, allow) } }
                                },
                                onAnswers = { requestId, answers ->
                                    scope.launch { runCatching { store.answerPermission(entry.sessionId, requestId, true, answers) } }
                                },
                            )
                        }
                    }
                }
            }
        }
        }
    }
    replyTo?.let { id -> key(id) {
        ReplyBar(titles[id] ?: "chat", onCancel = { replyTo = null }) { text -> store.send(id, text) }
    } }
    }
}

/** "Replying to blp|Jean": a message to the picked chat, without leaving the feed. */
@Composable
private fun ReplyBar(title: String, onCancel: () -> Unit, onSend: (String) -> Unit) {
    val state = rememberTextFieldState()
    val text = state.text.toString()
    fun submit() {
        val typed = state.text.trim().toString()
        if (typed.isEmpty()) return
        onSend(typed)
        state.clearText()
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Column(
        Modifier
            .widthIn(max = Form.readingWidth + Form.edge * 2)
            .fillMaxWidth()
            .padding(horizontal = if (Form.desktop) Form.edge else 10.dp, vertical = 10.dp)
            .border(1.5.dp, Palette.focus, RoundedCornerShape(16.dp))
            .background(Palette.surface, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Replying to ", style = Type.tiny)
            Text(title, style = Type.tiny.copy(color = Palette.accent, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Box(Modifier.size(28.dp).clickable(onClick = onCancel), contentAlignment = Alignment.Center) { Text("✕", style = Type.small) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).heightIn(min = 28.dp, max = 160.dp)) {
                if (text.isEmpty()) Text("Message this chat…", style = Type.body.copy(color = Palette.faint))
                BasicTextField(state = state, textStyle = Type.body, cursorBrush = SolidColor(Palette.accent), modifier = Modifier.fillMaxWidth().enterSends(state, ::submit))
            }
            Spacer(Modifier.width(8.dp))
            val canSend = text.isNotBlank()
            Box(
                Modifier
                    .size(if (Form.desktop) 30.dp else 44.dp)
                    .background(if (canSend) Palette.button else Palette.border, CircleShape)
                    .clickable(enabled = canSend, onClick = ::submit),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.ArrowUpward, contentDescription = "Send", tint = Palette.onButton, modifier = Modifier.size(if (Form.desktop) 16.dp else 24.dp)) }
        }
    } }
}

/** Whose messages follow: tap the name to open that chat; tap a message to reply from here. */
@Composable
private fun ChatHeader(entry: FeedEntry.Header, working: Boolean, tag: String?, picked: Boolean, onPick: () -> Unit, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(working = working)
        Spacer(Modifier.width(8.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                entry.title.ifBlank { "Untitled chat" },
                style = Type.small.copy(color = Palette.accent, fontWeight = if (picked) FontWeight.Bold else FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            tag?.let {
                Spacer(Modifier.width(6.dp))
                Badge(it, Palette.accent)
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(clock(entry.ts), style = Type.tiny)
        Spacer(Modifier.width(6.dp))
        Text("Reply", style = Type.tiny.copy(color = if (picked) Palette.accent else Palette.muted, fontWeight = FontWeight.SemiBold), modifier = Modifier.clickable(onClick = onPick).padding(horizontal = 6.dp, vertical = 8.dp))
        Text("Open ›", style = Type.tiny.copy(color = Palette.accent, fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(start = 2.dp, top = 8.dp, bottom = 8.dp))
    }
    HorizontalDivider(color = Palette.border)
}

@Composable
fun FeedActions(mainOnly: Boolean, toggle: () -> Unit, count: Int, broadcast: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Palette.surface).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.weight(1f).clickable(onClick = toggle), verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = mainOnly, onCheckedChange = { toggle() })
            Spacer(Modifier.width(6.dp))
            Text("Main only", style = Type.small)
        }
        TextButton(onClick = broadcast, enabled = count > 0) {
            Text("Message all ($count)")
        }
    }
}

@Composable
fun BroadcastDialog(
    running: List<me.jagajaga.persist.data.SessionInfo>,
    close: () -> Unit,
    send: (String, String) -> Unit,
) {
    // A chat that starts while typing must never receive the draft by surprise.
    val initial = remember { running.map { it.id }.toSet() }
    val targets = running.filter { it.id in initial }
    val draft = rememberTextFieldState()
    fun submit() {
        val text = draft.text.toString().trim()
        if (text.isEmpty() || targets.isEmpty()) return
        draft.clearText()
        targets.forEach { send(it.id, text) }
        close()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Message running chats") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.heightIn(max = 140.dp).verticalScroll(rememberScrollState())) {
                    if (targets.isEmpty()) Text("No chats still running", style = Type.small)
                    targets.forEach { Text(it.title, style = Type.small) }
                }
                Box(Modifier.fillMaxWidth().border(1.dp, Palette.focus, RoundedCornerShape(12.dp)).padding(12.dp)) {
                    if (draft.text.isEmpty()) Text("Message…", style = Type.body.copy(color = Palette.faint))
                    BasicTextField(state = draft, textStyle = Type.body, cursorBrush = SolidColor(Palette.accent),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp, max = 140.dp))
                }
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
        confirmButton = {
            Button(onClick = ::submit, enabled = targets.isNotEmpty() && draft.text.isNotBlank()) {
                Text("Send to ${targets.size}")
            }
        },
    )
}
