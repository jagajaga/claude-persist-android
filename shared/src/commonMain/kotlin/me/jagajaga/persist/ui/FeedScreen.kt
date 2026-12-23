package me.jagajaga.persist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
fun FeedScreen(store: Store, items: List<FeedItem>, mainOnly: Boolean, onOpen: (String) -> Unit) {
    DisposableEffect(Unit) {
        store.wantFeed(true)
        onDispose { store.wantFeed(false) }
    }
    val sessions by store.sessions.collectAsState()
    val byId = remember(sessions) { sessions.associateBy { it.id } }
    val titles = remember(sessions) { sessions.associate { it.id to it.title } }
    val entries = remember(items, titles, mainOnly) { FeedModel.build(items, titles, mainOnly) }
    val running = remember(sessions) { FeedModel.recipients(sessions) }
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
    FeedComposer(store, replyTo, byId[replyTo], running.map { it.id }) { replyTo = null }
    }
}

@Composable
fun FeedComposer(
    store: Store,
    selected: String?,
    chat: me.jagajaga.persist.data.SessionInfo?,
    recipients: List<String>,
    clear: () -> Unit,
) {
    key(selected) {
        if (selected != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(chat?.title ?: "Chat unavailable", style = Type.small.copy(color = Palette.accent),
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = clear) { Text("Clear") }
            }
            if (chat != null) me.jagajaga.persist.ui.chat.SessionComposer(store, selected, chat)
        } else {
            me.jagajaga.persist.ui.chat.Composer(
                session = null, draftKey = "feed-all", oneLine = true, replying = false,
                ask = null, onAsked = {}, pill = "", filesDir = store.outgoingFilesDir,
                contextFill = null, agents = emptyList(), places = emptyList(), onStopAgent = {},
                onCompact = {}, onOptions = {}, onToggleBypass = {},
                enabled = recipients.isNotEmpty(), destination = "All · ${recipients.size}",
                hint = if (recipients.isEmpty()) "No running chats" else "Message all…",
            ) { text, images, files -> store.sendAll(recipients, text, images, files) }
        }
    }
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
fun MainOnlyButton(active: Boolean, toggle: () -> Unit) {
    Row(
        Modifier.heightIn(min = 48.dp).clickable(onClick = toggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.background(if (active) Palette.button else Palette.page, CircleShape)
                .border(1.dp, if (active) Palette.button else Palette.border, CircleShape)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val ink = if (active) Palette.onButton else Palette.muted
            Icon(if (active) Icons.Filled.Check else Icons.Filled.Person, null, tint = ink, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Main only", style = Type.small.copy(color = ink, fontWeight = FontWeight.SemiBold))
        }
    }
}
