package me.jagajaga.persist.ui.chat

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.launch
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.ui.Form
import me.jagajaga.persist.ui.list.Tabs

/** What the keyboard can do to the open chats' tabs. */
class TabKeys {
    var close: () -> Unit = {}
    var step: (Int) -> Unit = {}
    /** Cmd+1 to Cmd+9: that tab, 9 the last. */
    var pick: (Int) -> Unit = {}
    /** Cmd+Shift+T: the last tab closed, back where it was. */
    var reopen: () -> Unit = {}
}

/**
 * Your open chats as tabs, a swipe apart. Opening a chat adds its tab; the
 * ✕ on a tab, or the one at top right for the tab in view, closes it. Closing
 * the last returns to the list.
 *
 * [beside] is for a chat shown next to the list: it has no back arrow.
 * [onShown] hears which chat is in view, by a swipe or a closed tab too.
 */
@Composable
fun ChatPager(
    store: Store,
    startId: String,
    onBack: () -> Unit,
    onMove: (String) -> Unit,
    onShown: (String) -> Unit = {},
    /** The tabs' keys while this is on screen, then null. */
    onTabs: (TabKeys?) -> Unit = {},
    banner: @Composable () -> Unit,
) {
    val sessions by store.sessions.collectAsState()
    val saved by store.tabs.collectAsState()
    // Saveable, not remember: leaving this screen (to open an image, a link)
    // and coming back reset both, which put a closed start tab back and
    // jumped you to it.
    var startSaved by rememberSaveable(startId) { mutableStateOf(false) }
    LaunchedEffect(startId) {
        store.setTabs(Tabs.open(store.tabs.value, startId))
        startSaved = true
    }
    val known = remember(sessions) { sessions.map { it.id }.toSet() }
    val ids = Tabs.visible(saved, startId, startSaved, known).ifEmpty { listOf(startId) }
    var current by rememberSaveable { mutableStateOf(startId) }
    val pager = rememberPagerState(initialPage = ids.indexOf(startId).coerceAtLeast(0)) { ids.size }
    val scope = rememberCoroutineScope()

    // The tab in view is followed by its id, so tabs opening or closing never
    // leave a different chat on screen.
    LaunchedEffect(ids, current) {
        val at = ids.indexOf(current)
        if (at >= 0 && at != pager.currentPage) pager.scrollToPage(at)
    }
    LaunchedEffect(pager, ids) {
        snapshotFlow { pager.settledPage }.collect { page -> ids.getOrNull(page)?.let { current = it } }
    }

    // The tabs as they are now, not as they were when this was drawn: a click
    // handled before the redraw (a second x in a row) worked from the old list
    // and put back the tab closed a moment before.
    fun liveIds(): List<String> = Tabs.visible(store.tabs.value, startId, startSaved, known).ifEmpty { listOf(startId) }

    fun close(id: String) {
        val ids = liveIds()
        store.tabClosed(id, ids.indexOf(id))
        val (left, next) = Tabs.close(ids, id, current)
        store.setTabs(left)
        if (next == null) onBack() else current = next
    }

    LaunchedEffect(current) { onShown(current) }

    val keys = remember { TabKeys() }
    androidx.compose.runtime.SideEffect {
        keys.close = { close(current) }
        keys.step = { by -> liveIds().let { ids -> if (ids.size > 1) current = ids[(ids.indexOf(current) + by).mod(ids.size)] } }
        keys.pick = { n -> Tabs.pick(liveIds(), n)?.let { current = it } }
        keys.reopen = {
            store.reopenTab()?.let { (id, at) ->
                store.setTabs(Tabs.reopen(liveIds(), id, at))
                current = id
            }
        }
    }
    DisposableEffect(Unit) {
        onTabs(keys)
        onDispose { onTabs(null) }
    }

    val tasksView by store.boards.tasksView.collectAsState()
    // What "Ask about this" puts in the composer, until it has.
    var ask by remember { mutableStateOf<String?>(null) }
    // Where "Show in chat" went, until you go back to the latest.
    var moments by remember { mutableStateOf<Map<String, Moment>>(emptyMap()) }
    // An agent opened from a chat's board, by chat.
    var agentOpen by remember { mutableStateOf<Map<String, me.jagajaga.persist.data.BoardAgent>>(emptyMap()) }
    // The chats whose replies are open over their board.
    var talking by rememberSaveable { mutableStateOf(listOf<String>()) }
    fun openTalk(id: String, open: Boolean) {
        talking = if (open) talking + id else talking - id
    }
    // Seen in the chat is read, whichever view it is read in.
    val talk by store.talk.state(current).collectAsState()
    val newest = talk.replies.lastOrNull()?.seq
    val inChat = current !in tasksView && moments[current] == null
    LifecycleStartEffect(current, inChat, newest) {
        if (inChat && newest != null) store.talk.markRead(current, newest)
        onStopOrDispose {}
    }
    // The badge needs the board in either view, but only for the chat in view and only on screen.
    LifecycleStartEffect(current) {
        val follow = store.boards.follow(current)
        onStopOrDispose { store.boards.unfollow(follow) }
    }

    ChatFrame(
        store,
        current,
        tasks = current in tasksView,
        replying = current in tasksView && current in talking,
        onView = { tasks ->
            moments = moments - current
            agentOpen = agentOpen - current
            store.boards.showTasks(current, tasks)
        },
        ask = ask,
        onAsked = { ask = null },
        onBack = if (Form.desktop) null else onBack,
        strip = ids.mapNotNull { id -> sessions.firstOrNull { it.id == id } },
        onSelect = { id -> ids.indexOf(id).takeIf { it >= 0 }?.let { if (Form.desktop) current = ids[it] else scope.launch { pager.animateScrollToPage(it) } } },
        onCloseTab = ::close,
        onMoveTab = { id, to -> store.setTabs(Tabs.move(liveIds(), id, to)) },
        onMove = onMove,
        banner = banner,
    ) {
        HorizontalPager(
            state = pager,
            key = { ids[it] },
            beyondViewportPageCount = 0,
            // A sideways flick of the trackpad is for code and tables, not for changing chat.
            userScrollEnabled = !Form.desktop,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { page ->
            val id = ids[page]
            val moment = moments[id]
            when {
                id in tasksView && agentOpen[id] != null -> AgentView(store, id, agentOpen.getValue(id), onClose = { agentOpen = agentOpen - id }, Modifier.fillMaxSize())
                id in tasksView -> {
                    val showInChat: (Int, Long) -> Unit = { seq, at ->
                        moments = moments + (id to Moment(seq, at))
                        store.boards.showTasks(id, false)
                    }
                    BoardWithTalk(
                        store,
                        id,
                        open = id in talking,
                        onOpen = { openTalk(id, it) },
                        onOpenInChat = { seq, at ->
                            openTalk(id, false)
                            showInChat(seq, at)
                        },
                        Modifier.fillMaxSize(),
                    ) { modifier -> BoardScreen(store, id, onAsk = { ask = it }, onShowInChat = showInChat, onOpenAgent = { agentOpen = agentOpen + (id to it) }, modifier = modifier) }
                }
                moment != null -> ChatMoment(store, id, moment, onLatest = { moments = moments - id }, Modifier.fillMaxSize())
                else -> ChatThread(store, id, Modifier.fillMaxSize())
            }
        }
    }
}
