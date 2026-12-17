package me.jagajaga.persist.ui.chat

import me.jagajaga.persist.platform.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import me.jagajaga.persist.ui.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.jagajaga.persist.data.OutgoingMessage
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.data.TalkBox
import me.jagajaga.persist.data.TalkMessage
import me.jagajaga.persist.data.TalkState
import me.jagajaga.persist.data.TalkWords
import me.jagajaga.persist.ui.Form
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.hoverFill
import me.jagajaga.persist.ui.StatusDot
import me.jagajaga.persist.ui.Type


/**
 * A chat's tasks with what its main agent says to you: one box under the
 * board, replaced each time, and the whole of it over the board on a tap.
 */
@Composable
fun BoardWithTalk(
    store: Store,
    sessionId: String,
    /** The reply panel is open. */
    open: Boolean,
    onOpen: (Boolean) -> Unit,
    onOpenInChat: (seq: Int, at: Long) -> Unit,
    modifier: Modifier = Modifier,
    board: @Composable (Modifier) -> Unit,
) {
    val state by store.talk.state(sessionId).collectAsState()
    val readBy by store.talk.read.collectAsState()
    val allOutgoing by store.outgoing.collectAsState()
    val outgoing = allOutgoing.filter { it.sessionId == sessionId }
    val box = TalkBox.of(state, readBy[sessionId], outgoing)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(0.dp)).background(Palette.page)) {
            board(Modifier.fillMaxSize())
            androidx.compose.animation.AnimatedVisibility(visible = open, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Palette.scrim)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onOpen(false) },
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = open,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                TalkSheet(store, sessionId, state, readBy[sessionId], outgoing, onClose = { onOpen(false) }, onOpenInChat = onOpenInChat)
            }
        }
        if (open) Spacer(Modifier.fillMaxWidth().height(1.dp).background(Palette.hairline))
        else if (box != null) TalkTray(box, onOpen = { onOpen(true) })
    }
}

@Composable
private fun TalkTray(box: TalkBox, onOpen: () -> Unit) {
    val new = box is TalkBox.Unread
    Column(
        Modifier
            .padding(start = if (Form.desktop) Form.edge else 10.dp, end = if (Form.desktop) Form.edge else 10.dp, top = 8.dp)
            .widthIn(max = Form.readingWidth)
            .fillMaxWidth()
            .clip(Form.tray)
            .background(if (new) Palette.accentSoft else Palette.surface)
            .border(1.dp, if (new) Palette.accentBorder else Palette.border, Form.tray)
            .hoverFill()
            .clickable(onClick = onOpen)
            .padding(horizontal = 13.dp, vertical = 10.dp),
    ) {
        val (title, at, text) = when (box) {
            is TalkBox.NotSent -> Triple("Not sent", box.message.createdAt, "You: ${box.message.text}")
            is TalkBox.Unread -> Triple(if (box.count == 1) "New reply" else "${box.count} new replies", box.newest.at, TalkWords.preview(box.newest.text))
            is TalkBox.Sending -> Triple("Sending", box.message.createdAt, "You: ${box.message.text}")
            is TalkBox.Waiting -> Triple(if (box.running) "Working on your message" else "No reply yet", box.message.at, "You: ${TalkWords.said(box.message)}")
            is TalkBox.Last -> Triple("Last reply", box.reply.at, null)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                new -> Box(Modifier.size(9.dp).background(Palette.accent, CircleShape))
                box is TalkBox.NotSent -> Box(Modifier.size(9.dp).background(Palette.error, CircleShape))
                box is TalkBox.Waiting && box.running -> StatusDot(working = true)
            }
            if (new || box is TalkBox.NotSent || (box is TalkBox.Waiting && box.running)) Spacer(Modifier.width(7.dp))
            Text(title, style = Type.body.copy(fontWeight = FontWeight.SemiBold))
            Spacer(Modifier.width(7.dp))
            Text(moment(at), style = Type.small)
            Spacer(Modifier.weight(1f))
            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Open", tint = Palette.muted, modifier = Modifier.size(20.dp))
        }
        if (text != null) Text(text, style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

/** A message of yours or a reply, with when it was said. */
private data class Said(val key: String, val label: String, val item: ThreadItem)

@Composable
private fun TalkSheet(
    store: Store,
    sessionId: String,
    state: TalkState,
    read: Int?,
    outgoing: List<OutgoingMessage>,
    onClose: () -> Unit,
    onOpenInChat: (Int, Long) -> Unit,
) {
    val c = me.jagajaga.persist.platform.LocalContainer.current
    BackHandler(onBack = onClose)
    // Every reply you had not read when it was opened, or the last one; and
    // whatever comes while it is open. Fixed at opening: reading them must
    // not make them go.
    val from = remember(sessionId) { (state.unread(read).firstOrNull() ?: state.replies.lastOrNull())?.seq ?: -1 }
    val shown = state.replies.filter { it.seq >= from }
    val newest = shown.lastOrNull()
    LaunchedEffect(newest?.seq) {
        newest?.let { store.talk.markRead(sessionId, it.seq) }
        me.jagajaga.persist.notify.Notices.repliesSeen(c, sessionId)
    }
    val lines = remember(shown, state.asked, outgoing) {
        fun you(m: TalkMessage) = Said("m${m.seq}", "You, ${moment(m.at)}", ThreadItem.User("m${m.seq}", TalkWords.said(m), emptyList(), sending = false))
        buildList {
            for (r in shown) {
                r.prompts.forEach { add(you(it)) }
                add(Said("r${r.seq}", (if (r.prompts.isEmpty()) "Main agent, " else "Reply, ") + moment(r.at), ThreadItem.Assistant("r${r.seq}", r.text, null)))
            }
            state.asked.forEach { add(you(it)) }
            for (m in outgoing.filter { it.boardAnswer == null }) {
                add(
                    Said(
                        m.clientMessageId,
                        "You, ${moment(m.createdAt)}",
                        ThreadItem.User(m.clientMessageId, m.text, m.images.map { it.name } + m.files.map { it.name }, sending = m.failed == null, clientMessageId = m.clientMessageId, failed = m.failed),
                    ),
                )
            }
        }
    }
    val list = rememberLazyListState()
    // What you send is shown as it goes. A reply that arrives is added below and moves nothing.
    var sent by remember { mutableStateOf(outgoing.size) }
    LaunchedEffect(outgoing.size) {
        if (outgoing.size > sent) list.animateScrollToItem(lines.size)
        sent = outgoing.size
    }
    var dragged by remember { mutableStateOf(0f) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 72.dp)
            .fillMaxSize()
            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .background(Palette.surface)
            // A tap that misses a link must not reach the board behind.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(
            Modifier.pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragEnd = { if (dragged > 40.dp.toPx()) onClose() },
                ) { _, by -> dragged += by }
            },
        ) {
            Box(Modifier.padding(top = 8.dp).size(width = 36.dp, height = 4.dp).background(Palette.handle, RoundedCornerShape(2.dp)).align(Alignment.CenterHorizontally))
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Main agent", style = Type.title.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                if (newest != null) {
                    Text(
                        "Open in chat",
                        style = Type.body.copy(color = Palette.accent, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.clickable { onOpenInChat(newest.seq + 1, newest.at) }.padding(10.dp),
                    )
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close replies") }
            }
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(Palette.hairline))
        }
        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(lines, key = { it.key }) { said ->
                Column {
                    Text(said.label, style = Type.small, modifier = Modifier.padding(bottom = 5.dp))
                    ThreadItemView(said.item, onPermission = { _, _ -> }, onAnswers = { _, _ -> }, onRetry = store::retry, onDiscard = store::discard)
                }
            }
            if (state.asked.isNotEmpty()) {
                item(key = "status") {
                    val running = state.activity?.running == true
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (running) {
                            StatusDot(working = true)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (running) "Working on your message" else "No reply yet", style = Type.small)
                    }
                }
            }
        }
    }
}
