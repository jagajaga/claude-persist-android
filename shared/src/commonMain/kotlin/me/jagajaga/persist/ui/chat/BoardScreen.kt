package me.jagajaga.persist.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.jagajaga.persist.data.Board
import me.jagajaga.persist.data.BoardAgent
import me.jagajaga.persist.data.BoardChange
import me.jagajaga.persist.data.BoardChanges
import me.jagajaga.persist.data.BoardDecision
import me.jagajaga.persist.data.BoardGroup
import me.jagajaga.persist.data.BoardPlacement
import me.jagajaga.persist.data.BoardSeen
import me.jagajaga.persist.data.BoardTask
import me.jagajaga.persist.data.BoardWords
import me.jagajaga.persist.data.ChatActivity
import me.jagajaga.persist.data.OutgoingMessage
import me.jagajaga.persist.data.PlacedTask
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.data.TalkWords
import me.jagajaga.persist.data.TaskView
import me.jagajaga.persist.net.ConnectionState
import me.jagajaga.persist.ui.Form
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.hoverFill
import me.jagajaga.persist.ui.StatusDot
import me.jagajaga.persist.ui.Type
import me.jagajaga.persist.ui.clock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CARD get() = Form.cardCorner

/** How often an open task asks what its agents are doing. */
private const val AGENTS_EVERY_MS = 5_000L

/** What a group is called and coloured, wherever it is named. */
private enum class GroupLook(val group: BoardGroup, val title: String, val total: String, val color: Color) {
    Done(BoardGroup.DoneToday, "Done today", "done", Palette.ok),
    Working(BoardGroup.Working, "Working now", "working", Palette.accent),
    Waiting(BoardGroup.Waiting, "Waiting", "waiting", Palette.waiting),
    Stuck(BoardGroup.Stuck, "Stuck", "stuck", Palette.error),
    Earlier(BoardGroup.Earlier, "Earlier", "", Palette.ok),
    ;

    companion object {
        fun of(group: BoardGroup) = entries.first { it.group == group }
    }
}

/** A line of the list: everything below the totals is one of these, so each can move by itself. */
private sealed interface Line {
    val key: String

    data class Heading(val look: GroupLook, val count: Int) : Line {
        override val key get() = "g-${look.name}"
    }

    data class Task(val placed: PlacedTask) : Line {
        override val key get() = "t-${placed.task.id}"
    }

    data object OtherAgents : Line {
        override val key get() = "other-agents"
    }

    data object OtherAgentsOpen : Line {
        override val key get() = "other-agents-open"
    }
}

/** One chat's tasks, as its main agent tells them. */
@Composable
fun BoardScreen(
    store: Store,
    sessionId: String,
    onAsk: (String) -> Unit,
    onShowInChat: (seq: Int, at: Long) -> Unit,
    onOpenAgent: (BoardAgent) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val board by store.boards.board(sessionId).collectAsState()
    val sessions by store.sessions.collectAsState()
    val outgoing by store.outgoing.collectAsState()
    val unsupported by store.boards.unsupported.collectAsState()
    val talk by store.talk.state(sessionId).collectAsState()
    val connection by store.connection.collectAsState()
    val following by store.boards.following.collectAsState()
    val live = when {
        connection !is ConnectionState.Online -> if (connection is ConnectionState.Connecting) Live.Connecting else Live.Off
        following != sessionId -> Live.Connecting
        else -> Live.On
    }
    // A server that does not say what is running leaves the chat list's word for it.
    val working = talk.activity?.working ?: (sessions.firstOrNull { it.id == sessionId }?.working == true)
    val c = me.jagajaga.persist.platform.LocalContainer.current

    // Where "since you looked" starts: fixed while you read, and moved on each
    // time you leave, whether to the chat, another tab or another app.
    var since by remember(sessionId) { mutableStateOf<BoardSeen?>(null) }
    LifecycleStartEffect(sessionId) {
        val look = store.boards.opened(sessionId)
        store.markViewed(sessionId)
        me.jagajaga.persist.notify.Notices.boardSeen(c, sessionId)
        since = store.boards.board(sessionId).value?.let { store.boards.lookedAt(sessionId, it) }
        onStopOrDispose {
            store.boards.left(look)
            store.talk.keep(sessionId)
            store.markViewed(sessionId)
        }
    }
    val lastChange = board?.lastChange
    LaunchedEffect(lastChange) {
        // The first board this phone has of the chat, or one numbered afresh.
        val b = board
        val from = since
        if (b != null && (from == null || from.n > b.lastChange)) since = store.boards.lookedAt(sessionId, b)
    }

    val shown = board
    if (shown == null) {
        EmptyBoard(
            asked = outgoing.any { it.sessionId == sessionId && it.text == BoardWords.FILL_IN },
            unsupported = unsupported,
            live = live,
            onFill = { store.send(sessionId, BoardWords.FILL_IN) },
            modifier = modifier,
        )
        return
    }
    BoardList(store, sessionId, shown, since, live, talk.activity, working, outgoing.filter { it.sessionId == sessionId }, onAsk, onShowInChat, onOpenAgent, modifier)
}

@Composable
private fun BoardList(
    store: Store,
    sessionId: String,
    board: Board,
    since: BoardSeen?,
    live: Live,
    activity: ChatActivity?,
    working: Boolean,
    outgoing: List<OutgoingMessage>,
    onAsk: (String) -> Unit,
    onShowInChat: (Int, Long) -> Unit,
    onOpenAgent: (BoardAgent) -> Unit,
    modifier: Modifier,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val answers by store.boards.answers.collectAsState()

    var open by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    var otherOpen by rememberSaveable(sessionId) { mutableStateOf(false) }
    var unfolded by rememberSaveable(sessionId) { mutableStateOf(listOf(BoardGroup.Working.name)) }
    var allChanges by rememberSaveable(sessionId) { mutableStateOf(false) }
    fun toggle(group: BoardGroup) {
        unfolded = if (group.name in unfolded) unfolded - group.name else unfolded + group.name
    }

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Once a minute, and only on screen: the day changing, and "may be out of date".
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(60_000)
            }
        }
    }
    val placement = remember(sessionId) { BoardPlacement() }
    val work = activity?.work
    val placed = remember(board, open, now, work) { placement.place(board, open, maxOf(now, System.currentTimeMillis()), work) }
    // A finished row moves on when its few seconds are up.
    LaunchedEffect(placed) {
        placement.nextMove?.let { at ->
            delay((at - System.currentTimeMillis()).coerceAtLeast(0) + 20)
            now = System.currentTimeMillis()
        }
    }
    val groups = remember(placed) { placed.groupBy { it.group } }

    // Asked for only while something that shows them is open, and the app is on screen.
    var agents by remember(sessionId) { mutableStateOf<List<BoardAgent>?>(null) }
    var agentsFailed by remember(sessionId) { mutableStateOf(false) }
    val wantAgents = open != null || otherOpen
    LaunchedEffect(sessionId, wantAgents) {
        if (!wantAgents) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                runCatching { store.boards.agents(sessionId) }
                    .onSuccess { agents = it; agentsFailed = false }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else agentsFailed = true }
                delay(AGENTS_EVERY_MS)
            }
        }
    }
    val stop: (String) -> Unit = { id -> scope.launch { runCatching { store.stopAgent(sessionId, id) } } }

    val workingRows = groups[BoardGroup.Working].orEmpty()
    val top = buildList<Line> {
        if (BoardGroup.Working.name in unfolded) workingRows.forEach { add(Line.Task(it)) }
    }
    val bottom = buildList<Line> {
        for (look in listOf(GroupLook.Stuck, GroupLook.Waiting, GroupLook.Done, GroupLook.Earlier)) {
            val rows = groups[look.group].orEmpty()
            if (rows.isEmpty()) continue
            add(Line.Heading(look, rows.size))
            if (look.group.name in unfolded) rows.forEach { add(Line.Task(it)) }
        }
        if (working || otherOpen) {
            add(Line.OtherAgents)
            if (otherOpen) add(Line.OtherAgentsOpen)
        }
    }
    val before = 2 + board.decisions.size + if (board.tasks.isEmpty()) 0 else 1
    fun jump(group: BoardGroup) {
        if (groups[group].isNullOrEmpty()) return
        val hadTop = if (BoardGroup.Working.name in unfolded) workingRows.size else 0
        val target = if (group == BoardGroup.Working) {
            before
        } else {
            // Its heading, counting what is unfolded above it; unfolding it adds only below.
            before + 1 + hadTop + bottom.indexOfFirst { it is Line.Heading && it.look.group == group }
        }
        if (group.name !in unfolded) unfolded = unfolded + group.name
        scope.launch { listState.animateScrollToItem(target) }
    }

    val line: @Composable (Line, Modifier, Boolean, Boolean) -> Unit = { item, mod, first, last ->
        CardRow(first, last, mod, background = if (item is Line.Task && item.placed.task.id == open) Palette.openBg else Palette.surface) {
            when (item) {
                is Line.Heading -> FoldRow(item.look.title, item.count, item.look.color, item.look.group.name in unfolded) { toggle(item.look.group) }
                is Line.OtherAgents -> FoldRow("Other work", null, null, otherOpen) { otherOpen = !otherOpen }
                is Line.OtherAgentsOpen -> Column(Modifier.padding(start = 13.dp, end = 13.dp, bottom = 6.dp)) {
                    val ids = board.tasks.map { it.id }.toSet()
                    val others = agents?.filter { it.task !in ids }
                    // At work, but it has not said on which task: never left out, and never guessed.
                    val lostMain = live == Live.On && activity?.running == true && work != null && work.values.none { it.main }
                    if (lostMain) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Text("Main agent", style = Type.body)
                            Text("Working, but hasn’t said on which task", style = Type.small)
                        }
                    }
                    if (!lostMain || others?.isEmpty() != true) {
                        AgentList(others, agentsFailed, "Nothing else right now", stop, onOpenAgent, lineAbove = lostMain)
                    }
                }
                is Line.Task -> {
                    val task = item.placed.task
                    val isOpen = task.id == open
                    val view = TaskView(task, work)
                    TaskRow(item.placed, view, isOpen, counted = if (work == null) activity?.byTask?.get(task.id) ?: 0 else view.work.agents) { open = if (isOpen) null else task.id }
                    if (isOpen) {
                        TaskDetail(
                            item.placed,
                            view,
                            agents?.filter { it.task == task.id },
                            agentsFailed,
                            onStop = stop,
                            onOpenAgent = onOpenAgent,
                            onAsk = { onAsk("About “${task.title}”: ") },
                            onShowInChat = { onShowInChat(task.chatSeq, task.updatedAt) },
                        )
                    }
                }
            }
        }
    }

    ReadingColumn(modifier.fillMaxWidth(), listState) { side -> LazyColumn(state = listState, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = side, end = side, top = 10.dp, bottom = 10.dp)) {
        item(key = "live") { LiveLine(live, activity, board.updatedAt) }
        item(key = "note") {
            NoteCard(board, since, stale = live == Live.On && BoardWords.stale(board, working, now), all = allChanges, onAll = { allChanges = !allChanges })
        }
        for (d in board.decisions) {
            item(key = "d-${d.id}") {
                val pending = outgoing.firstOrNull { it.boardAnswer?.decisionId == d.id }
                DecisionCard(
                    d,
                    answer = d.answer ?: pending?.boardAnswer?.option ?: answers[store.boards.key(sessionId, d)],
                    pending = pending,
                    onAnswer = { store.answerDecision(sessionId, d, it) },
                    onRetry = store::retry,
                    onDiscard = store::discard,
                    modifier = Modifier.animateItem().padding(top = 9.dp),
                )
            }
        }
        if (board.tasks.isNotEmpty()) {
            item(key = "totals") { Totals(groups.mapValues { it.value.size }, ::jump, Modifier.padding(top = 11.dp)) }
            item(key = "working") {
                SectionTitle("Working now", workingRows.size, BoardGroup.Working.name in unfolded) { toggle(BoardGroup.Working) }
            }
        }
        items(top.size, key = { top[it].key }) { i -> line(top[i], Modifier.animateItem(), i == 0, i == top.lastIndex) }
        items(bottom.size, key = { bottom[it].key }) { i ->
            line(bottom[i], Modifier.animateItem().padding(top = if (i == 0) 10.dp else 0.dp), i == 0, i == bottom.lastIndex)
        }
    } }
}

/** A row of a card whose rows are separate items of the list, so that each can move on its own. */
@Composable
private fun CardRow(first: Boolean, last: Boolean, modifier: Modifier, background: Color, content: @Composable () -> Unit) {
    fun corners(radius: androidx.compose.ui.unit.Dp) = RoundedCornerShape(
        topStart = if (first) radius else 0.dp,
        topEnd = if (first) radius else 0.dp,
        bottomStart = if (last) radius else 0.dp,
        bottomEnd = if (last) radius else 0.dp,
    )
    Column(
        modifier
            .fillMaxWidth()
            .background(Palette.border, corners(CARD))
            .padding(start = 1.dp, end = 1.dp, top = if (first) 1.dp else 0.dp, bottom = if (last) 1.dp else 0.dp)
            .clip(corners(CARD - 1.dp))
            .background(background),
    ) {
        if (!first) Spacer(Modifier.fillMaxWidth().height(1.dp).background(Palette.hairline))
        content()
    }
}

@Composable
private fun Dot(color: Color, hollow: Boolean = false, size: androidx.compose.ui.unit.Dp = 9.dp) {
    Box(if (hollow) Modifier.size(size).border(1.5.dp, color, CircleShape) else Modifier.size(size).background(color, CircleShape))
}

/** Whether what is on the board is what the server has now. */
private enum class Live { On, Connecting, Off }

/** "Live · 12 agents working", or that it is not live and how old it is. */
@Composable
private fun LiveLine(live: Live, activity: ChatActivity?, updatedAt: Long) {
    Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            live != Live.On -> Dot(Palette.waiting)
            activity?.working == true -> StatusDot(working = true)
            else -> Dot(Palette.ok)
        }
        Spacer(Modifier.width(7.dp))
        Text(
            when (live) {
                Live.On -> "Live"
                Live.Connecting -> "Connecting…"
                Live.Off -> "Not connected"
            },
            style = Type.small.copy(
                color = if (live != Live.On) Palette.muted else if (activity?.working == true) Palette.accent else Palette.ok,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            when {
                live != Live.On -> "Last updated ${moment(updatedAt)}"
                activity != null -> TalkWords.running(activity)
                else -> ""
            },
            style = Type.small,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NoteCard(board: Board, since: BoardSeen?, stale: Boolean, all: Boolean, onAll: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, Palette.border, RoundedCornerShape(CARD))
            .background(Palette.surface, RoundedCornerShape(CARD))
            .padding(horizontal = 13.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Main agent’s note", style = Type.body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
            if (stale) Text("May be out of date · ", style = Type.small.copy(color = Palette.warn))
            Text(moment(board.updatedAt), style = Type.small)
        }
        board.note?.let { Text(it, style = Type.body, modifier = Modifier.padding(top = 2.dp)) }
        val changes = remember(board, since) { since?.let { BoardChanges.since(board, it.n) }.orEmpty() }
        if (since != null && changes.isNotEmpty()) {
            Spacer(Modifier.padding(top = 9.dp).fillMaxWidth().height(1.dp).background(Palette.hairline))
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Since ${moment(since.at)}", style = Type.body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                val more = if (BoardChanges.incomplete(board, since.n)) "+" else ""
                Text(if (changes.size == 1 && more.isEmpty()) "1 change" else "${changes.size}$more changes", style = Type.small)
            }
            for (c in if (all) changes else changes.take(NEWEST)) ChangeLine(c)
            if (changes.size > NEWEST) {
                Text(
                    if (all) "Show fewer" else "Show all",
                    style = Type.small.copy(color = Palette.accent, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.clickable(onClick = onAll).padding(vertical = 8.dp),
                )
            }
        }
    }
}

private const val NEWEST = 3

@Composable
private fun ChangeLine(change: BoardChange) {
    val (icon: ImageVector, tint: Color) = when (change.kind) {
        "done" -> Icons.Filled.Check to Palette.ok
        "stuck" -> Icons.Filled.Stop to Palette.error
        "stage" -> Icons.Filled.ArrowUpward to Palette.accent
        "added" -> Icons.Filled.Add to Palette.accent
        "removed" -> Icons.Filled.Remove to Palette.muted
        else -> Icons.Filled.PlayArrow to Palette.accent
    }
    Row(Modifier.heightIn(min = 27.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(9.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(change.title) }
                append(" " + BoardWords.change(change))
            },
            style = Type.body,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(vertical = 2.dp),
        )
    }
}

/** Every button on the board: the same weight for each, so that none of them looks like the right answer. */
@Composable
private fun BoardButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = if (Form.desktop) Form.pill else RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .border(1.dp, Palette.border, shape)
            .background(Palette.surface, shape)
            .hoverFill()
            .clickable(onClick = onClick)
            .heightIn(min = if (Form.desktop) 30.dp else 40.dp)
            .padding(horizontal = if (Form.desktop) 14.dp else 12.dp, vertical = if (Form.desktop) 4.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.body.copy(color = Palette.accent, fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DecisionCard(
    decision: BoardDecision,
    answer: String?,
    pending: OutgoingMessage?,
    onAnswer: (String) -> Unit,
    onRetry: (String) -> Unit,
    onDiscard: (String) -> Unit,
    modifier: Modifier,
) {
    Column(modifier.fillMaxWidth().background(Palette.warnSoft, RoundedCornerShape(CARD)).padding(horizontal = 13.dp, vertical = 10.dp)) {
        Text("Your call: ${decision.title}", style = Type.body.copy(color = Palette.warnText, fontWeight = FontWeight.SemiBold))
        decision.detail?.let { Text(it, style = Type.body.copy(color = Palette.warnText), modifier = Modifier.padding(top = 2.dp)) }
        Spacer(Modifier.height(9.dp))
        when {
            pending?.failed != null -> {
                Text("“$answer” was not sent: ${pending.failed}", style = Type.small.copy(color = Palette.error))
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BoardButton("Retry", Modifier.weight(1f)) { onRetry(pending.clientMessageId) }
                    BoardButton("Discard", Modifier.weight(1f)) { onDiscard(pending.clientMessageId) }
                }
            }
            answer != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                val sending = pending != null
                if (!sending) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = Palette.ok, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (sending) "Sending: $answer" else "Sent: $answer", style = Type.body.copy(color = Palette.warnText))
            }
            // A wide window has room for them all, each as wide as its words.
            Form.desktop -> androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in decision.options) BoardButton(option) { onAnswer(option) }
            }
            // Side by side when both fit on one line; otherwise one under another.
            decision.options.size == 2 && decision.options.all { it.length <= 14 } ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in decision.options) BoardButton(option, Modifier.weight(1f)) { onAnswer(option) }
                }
            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in decision.options) BoardButton(option, Modifier.fillMaxWidth()) { onAnswer(option) }
            }
        }
    }
}

/** Every open task and those done today, by how they stand; tap a total for its tasks. */
@Composable
private fun Totals(counts: Map<BoardGroup, Int>, onJump: (BoardGroup) -> Unit, modifier: Modifier) {
    val looks = listOf(GroupLook.Done, GroupLook.Working, GroupLook.Waiting, GroupLook.Stuck)
    Column(modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
        if (looks.any { (counts[it.group] ?: 0) > 0 }) {
            Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (look in looks) {
                    val n = counts[look.group] ?: 0
                    if (n > 0) Box(Modifier.weight(n.toFloat()).height(8.dp).background(look.color))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (Form.desktop) Arrangement.spacedBy(18.dp) else Arrangement.SpaceBetween) {
            for (look in looks) {
                val n = counts[look.group] ?: 0
                Row(
                    Modifier.clickable(enabled = n > 0) { onJump(look.group) }.heightIn(min = 36.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(9.dp).background(look.color, RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(5.dp))
                    Text("$n ${look.total}", style = Type.small, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, count: Int, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).heightIn(min = 38.dp).padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = Type.body.copy(fontWeight = FontWeight.SemiBold))
        Spacer(Modifier.width(7.dp))
        Text("$count", style = Type.body.copy(color = Palette.muted))
        Spacer(Modifier.weight(1f))
        Chevron(open)
    }
}

@Composable
private fun Chevron(open: Boolean) {
    Icon(
        if (open) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowRight,
        contentDescription = if (open) "Hide" else "Show",
        tint = Palette.muted,
        modifier = Modifier.size(20.dp),
    )
}

@Composable
private fun FoldRow(title: String, count: Int?, color: Color?, open: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).heightIn(min = 44.dp).padding(start = 13.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (color != null) {
            Box(Modifier.size(9.dp).background(color, RoundedCornerShape(2.dp)))
            Spacer(Modifier.width(9.dp))
        }
        Text(title, style = Type.body.copy(fontWeight = FontWeight.SemiBold))
        count?.let { Text("  $it", style = Type.body.copy(color = Palette.muted)) }
        Spacer(Modifier.weight(1f))
        Chevron(open)
    }
}

@Composable
private fun TaskRow(placed: PlacedTask, view: TaskView, open: Boolean, counted: Int, onTap: () -> Unit) {
    val task = placed.task
    // Finished but still in its place, so that you see it finish.
    val justDone = task.done && placed.group < BoardGroup.DoneToday && !placed.removed
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (justDone) Palette.okSoft else Color.Transparent)
            .clickable(onClick = onTap)
            .heightIn(min = 50.dp)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Blue is something running, never only a status that says so.
        when {
            task.done -> Dot(Palette.ok)
            view.busy || (placed.group == BoardGroup.Working && !view.idle) -> Dot(Palette.accent)
            task.status == "stuck" -> Dot(Palette.error)
            else -> Dot(Palette.waiting, hollow = true)
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    task.title,
                    style = Type.body.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = if (open) 4 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                WorkPills(task, view, counted)
            }
            // Said once it has left Working now: between two turns it would only flicker.
            val idle = view.idle && placed.group != BoardGroup.Working
            val line = when {
                placed.removed -> "No longer on the board"
                idle -> "Nothing running" + (task.line?.let { " · $it" } ?: "")
                else -> task.line
            }
            line?.let { Text(it, style = Type.small, maxLines = if (open) 4 else 1, overflow = TextOverflow.Ellipsis) }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.width(92.dp), horizontalAlignment = Alignment.End) {
            StageBar(task, view)
            Spacer(Modifier.height(3.dp))
            Text(
                view.stageLabel,
                style = Type.small.copy(color = if (justDone) Palette.ok else Palette.muted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** How many agents are at work on a task: the same blue as working, and nothing at all when none are. */
@Composable
internal fun AgentCount(count: Int, modifier: Modifier = Modifier) =
    WorkPill(Icons.Outlined.SmartToy, "$count", if (count == 1) "1 agent working" else "$count agents working", modifier)

/** One kind of thing at work on a task; every kind looks the same but for its icon. */
@Composable
private fun WorkPill(icon: ImageVector, text: String?, spoken: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(Palette.accentSoft, RoundedCornerShape(50))
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .padding(start = 5.dp, end = if (text == null) 5.dp else 7.dp, top = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // As tall as a pill with a number, so that a row of them lines up.
        Icon(icon, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(13.dp))
        Text(text?.let { " $it" } ?: "\u200B", style = Type.small.copy(color = Palette.accent, fontWeight = FontWeight.SemiBold))
    }
}

/** How much is running on one stage, with the icon of what that is. */
@Composable
private fun StageCount(count: Int, what: TaskView.Counted, modifier: Modifier) = when (what) {
    TaskView.Counted.Agents -> AgentCount(count, modifier)
    TaskView.Counted.Commands -> CommandCount(count, modifier)
    TaskView.Counted.Both -> WorkPill(Icons.Outlined.PlayCircle, "$count", "$count running", modifier)
}

@Composable
private fun CommandCount(count: Int, modifier: Modifier) =
    WorkPill(Icons.Outlined.Terminal, "$count", if (count == 1) "1 command running" else "$count commands running", modifier)

/** Everything at work on a task: agents, the main agent, its commands, and a job Claude cannot see. */
@Composable
private fun WorkPills(task: BoardTask, view: TaskView, agents: Int) {
    val gap = Modifier.padding(start = 5.dp)
    if (agents > 0) AgentCount(agents, gap)
    if (view.work.main) WorkPill(Icons.Outlined.Person, null, "Main agent working", gap)
    if (view.work.commands > 0) CommandCount(view.work.commands, gap)
    if (!task.done && task.outside != null) WorkPill(Icons.Outlined.Dns, null, "A job outside this chat", gap)
}

/**
 * One segment for each of this task's own stages. Every one being worked on is
 * paler, never part filled: nobody measures that. With nothing running, the
 * one it has come to is grey.
 */
@Composable
private fun StageBar(task: BoardTask, view: TaskView) {
    Row(
        Modifier.fillMaxWidth().semantics { contentDescription = if (task.done) "Done" else "Stage ${task.stage + 1} of ${task.stages.size}" },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (i in task.stages.indices) {
            val color = when {
                task.done -> Palette.ok
                task.stages[i] in view.active -> Palette.stageNow
                i < task.stage -> Palette.accent
                i == task.stage -> Palette.waiting
                else -> Palette.stageTodo
            }
            Box(Modifier.weight(1f).height(5.dp).background(color, RoundedCornerShape(2.dp)))
        }
    }
}

@Composable
private fun TaskDetail(
    placed: PlacedTask,
    view: TaskView,
    agents: List<BoardAgent>?,
    agentsFailed: Boolean,
    onStop: (String) -> Unit,
    onOpenAgent: (BoardAgent) -> Unit,
    onAsk: () -> Unit,
    onShowInChat: () -> Unit,
) {
    val task = placed.task
    // Below a row that is green because it has just finished, the text needs air.
    val top = if (task.done && placed.group < BoardGroup.DoneToday) 9.dp else 0.dp
    // Every name in one column, as wide as this task's longest.
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val names = remember(task.stages, density) {
        val widest = task.stages.maxOfOrNull { measurer.measure(it, Type.body.copy(fontWeight = FontWeight.SemiBold), density = density).size.width } ?: 0
        with(density) { widest.toDp() } + 1.dp
    }
    Column(Modifier.fillMaxWidth().padding(start = 33.dp, end = 13.dp, top = top, bottom = 13.dp)) {
        task.about?.let { Text(it, style = Type.body, modifier = Modifier.padding(bottom = 9.dp)) }
        task.stages.forEachIndexed { i, stage -> StageLine(task, view, i, stage, names) }
        Text("Working on this now", style = Type.body.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(top = 12.dp, bottom = 5.dp))
        task.outside?.takeIf { !task.done }?.let { OutsideJob(it, task.outsideAt) }
        // With a job outside Claude listed above, "nothing" below it would be wrong.
        if (task.outside == null || agents?.isEmpty() != true) AgentList(agents, agentsFailed, "Nothing right now", onStop, onOpenAgent)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BoardButton("Ask about this", Modifier.weight(1f), onAsk)
            BoardButton("Show in chat", Modifier.weight(1f), onShowInChat)
        }
    }
}

@Composable
private fun StageLine(task: BoardTask, view: TaskView, index: Int, stage: String, nameWidth: androidx.compose.ui.unit.Dp) {
    // Being worked on comes first: work can go back to a stage the task has passed.
    val active = stage in view.active
    val passed = !active && (task.done || index < task.stage)
    val color = when {
        active -> Palette.accent
        !passed && index == task.stage && task.status == "stuck" -> Palette.error
        else -> null
    }
    val weight = if (color != null) FontWeight.SemiBold else FontWeight.Normal
    Row(Modifier.heightIn(min = 27.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(17.dp), contentAlignment = Alignment.Center) {
            when {
                passed -> Icon(Icons.Filled.Check, contentDescription = "Done", tint = Palette.ok, modifier = Modifier.size(15.dp))
                color != null -> Dot(color)
                else -> Dot(Palette.waiting, hollow = true)
            }
        }
        Text(
            stage,
            style = Type.body.copy(color = color ?: Palette.text, fontWeight = weight),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 5.dp).width(nameWidth),
        )
        Text(
            task.stageNotes[stage].orEmpty(),
            style = Type.body.copy(color = color ?: Palette.muted, fontWeight = weight),
            modifier = Modifier.weight(1f).padding(start = 16.dp, top = 2.dp, bottom = 2.dp),
        )
        val here = view.work.stages[stage] ?: 0
        if (here > 0 && !task.done) StageCount(here, view.counted, Modifier.padding(start = 8.dp))
    }
}

/** A job Claude cannot see. Only the main agent can vouch for it, so when it last did is always shown. */
@Composable
private fun OutsideJob(what: String, checkedAt: Long?) {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(Palette.hairline))
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(what, style = Type.body)
        Text("Outside this chat" + (checkedAt?.let { " · last checked ${moment(it)}" } ?: ""), style = Type.small)
    }
}

@Composable
private fun AgentList(agents: List<BoardAgent>?, failed: Boolean, none: String, onStop: (String) -> Unit, onOpen: (BoardAgent) -> Unit, lineAbove: Boolean = true) {
    when {
        // Out of reach: what was last heard could be long over, so it is not shown as happening now.
        failed -> Text("Can't reach the server right now", style = Type.small, modifier = Modifier.padding(vertical = 4.dp))
        agents == null -> Text("Checking…", style = Type.small, modifier = Modifier.padding(vertical = 4.dp))
        agents.isEmpty() -> Text(none, style = Type.small, modifier = Modifier.padding(vertical = 4.dp))
        else -> for ((i, a) in agents.withIndex()) {
            // In "Other agents" the row above has drawn the first line already.
            if (i > 0 || lineAbove) Spacer(Modifier.fillMaxWidth().height(1.dp).background(Palette.hairline))
            Row(Modifier.heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                // Only an agent has work of its own to open: the main agent's is the chat.
                val opens = a.kind == null
                Column(Modifier.weight(1f).clickable(enabled = opens) { onOpen(a) }.padding(vertical = 5.dp)) {
                    Text(a.description, style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        BoardWords.doing(a, System.currentTimeMillis()),
                        style = Type.small,
                    )
                }
                if (opens) Icon(Icons.Filled.KeyboardArrowRight, contentDescription = "Open ${a.description}", tint = Palette.muted, modifier = Modifier.clickable { onOpen(a) }.padding(start = 6.dp).size(20.dp))
                // The main agent has the Stop at the top of the chat.
                if (a.kind != "main") Text("Stop", style = Type.body.copy(color = Palette.error), modifier = Modifier.clickable { onStop(a.id) }.padding(start = 12.dp, top = 12.dp, bottom = 12.dp))
            }
        }
    }
}

@Composable
private fun EmptyBoard(asked: Boolean, unsupported: Boolean, live: Live, onFill: () -> Unit, modifier: Modifier) {
    // Kept past the moment the message is sent, until a board arrives.
    var tapped by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        // Empty only once the server has said so: until then, whether there are tasks is not known.
        if (live != Live.On && !unsupported) {
            Text(if (live == Live.Off) "Not connected" else "Connecting…", style = Type.body.copy(color = Palette.muted))
        } else {
            Text("No tasks yet", style = Type.title.copy(fontWeight = FontWeight.SemiBold))
            Text(
                when {
                    unsupported -> "The server needs an update before it can show tasks."
                    asked || tapped -> "Asked. Tasks appear here as soon as the main agent adds them."
                    else -> "For bigger jobs the main agent starts a list by itself."
                },
                style = Type.body.copy(color = Palette.muted),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp, bottom = 16.dp),
            )
            if (!unsupported && !asked && !tapped) BoardButton("Ask the main agent to fill this in") { tapped = true; onFill() }
        }
    }
}

private val dayAndTime = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())
private val dayOnly = SimpleDateFormat("yyyyMMdd", Locale.ROOT)

/** "06:49" today, "28 Nov, 06:49" any other day. */
internal fun moment(ms: Long, now: Long = System.currentTimeMillis()): String =
    if (dayOnly.format(Date(ms)) == dayOnly.format(Date(now))) clock(ms) else dayAndTime.format(Date(ms))
