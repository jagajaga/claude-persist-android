package me.jagajaga.persist.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.jagajaga.persist.data.SessionLog
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.Type

/** A point in a chat a task leads to. */
data class Moment(val seq: Int, val at: Long)

/**
 * The chat as it was at [moment]. Only that stretch is loaded: scrolling back
 * to it through a busy chat would mean loading thousands of events first.
 */
@Composable
fun ChatMoment(store: Store, sessionId: String, moment: Moment, onLatest: () -> Unit, modifier: Modifier = Modifier) {
    var items by remember(sessionId, moment) { mutableStateOf<List<ThreadItem>?>(null) }
    var failed by remember(sessionId, moment) { mutableStateOf(false) }
    var attempt by remember(sessionId, moment) { mutableStateOf(0) }
    val list = rememberLazyListState()
    LaunchedEffect(sessionId, moment, attempt) {
        failed = false
        runCatching { store.around(sessionId, moment.seq) }
            .onSuccess { events ->
                val reached = events.any { (SessionLog.seqOf(it) ?: -1) >= moment.seq - 1 }
                // Buttons on an old request would answer something long settled, so requests are left out here.
                val built = if (!reached) emptyList() else ThreadModel.build(events, emptyList()).filter { it !is ThreadItem.Permission && it !is ThreadItem.Question }
                items = built
                val at = built.indexOfLast { (it.key.removePrefix("e").toIntOrNull() ?: Int.MAX_VALUE) <= moment.seq }
                if (at > 0) list.scrollToItem(at)
            }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else failed = true }
    }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().background(Palette.accentSoft).padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Chat at ${moment(moment.at)}", style = Type.small.copy(color = Palette.text), modifier = Modifier.weight(1f))
            Text(
                "Latest",
                style = Type.small.copy(color = Palette.accent, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.clickable(onClick = onLatest).padding(horizontal = 14.dp, vertical = 11.dp),
            )
        }
        val shown = items
        when {
            failed -> Message("Couldn't load this part of the chat. Tap to try again.") { attempt++ }
            shown == null -> Message("Loading…")
            shown.isEmpty() -> Message("This part of the chat is no longer available.")
            else -> LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(shown, key = { it.key }) { item -> ThreadItemView(item, onPermission = { _, _ -> }, onAnswers = { _, _ -> }) }
            }
        }
    }
}

@Composable
private fun Message(text: String, onTap: (() -> Unit)? = null) {
    Box(
        Modifier.fillMaxSize().then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier).padding(28.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Type.body.copy(color = if (onTap != null) Palette.accent else Palette.muted)) }
}
