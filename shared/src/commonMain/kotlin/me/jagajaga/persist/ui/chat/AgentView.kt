package me.jagajaga.persist.ui.chat

import me.jagajaga.persist.platform.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import me.jagajaga.persist.data.BoardAgent
import me.jagajaga.persist.data.BoardWords
import me.jagajaga.persist.data.SessionLog
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.StatusDot
import me.jagajaga.persist.ui.Type

/** How often an open agent asks for what it has done since. */
private const val AGENT_EVERY_MS = 2_000L

/**
 * Everything one agent is doing: its words, its thinking and every tool it
 * calls, as the chat would show them, without anyone else's.
 */
@Composable
fun AgentView(store: Store, sessionId: String, agent: BoardAgent, onClose: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onClose)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var events by remember(agent.id) { mutableStateOf<List<JsonObject>>(emptyList()) }
    var loaded by remember(agent.id) { mutableStateOf(false) }
    var done by remember(agent.id) { mutableStateOf(false) }
    var earlier by remember(agent.id) { mutableStateOf(false) }
    var failed by remember(agent.id) { mutableStateOf(false) }
    // Asked for only while it is on screen; once it has finished there is nothing more to ask.
    LaunchedEffect(agent.id) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val since = events.lastOrNull()?.let { SessionLog.seqOf(it) } ?: -1
                runCatching { store.agentLog(sessionId, agent.id, since) }
                    .onSuccess { log ->
                        if (log.events.isNotEmpty()) events = (events + log.events).distinctBy { SessionLog.seqOf(it) }
                        if (!loaded) earlier = log.hasEarlier
                        done = log.done
                        loaded = true
                        failed = false
                    }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else failed = true }
                if (done) break
                delay(AGENT_EVERY_MS)
            }
        }
    }
    // Each card would otherwise carry this agent's name; here every one is its.
    val items = remember(events) { ThreadModel.build(events.map(::withoutAgent), emptyList()) }
    val list = rememberLazyListState()
    var following by remember(agent.id) { mutableStateOf(true) }
    LaunchedEffect(list) {
        androidx.compose.runtime.snapshotFlow { list.isScrollInProgress }.collect { moving -> if (!moving) following = !list.canScrollForward }
    }
    LaunchedEffect(items.size) { if (following && items.isNotEmpty()) list.scrollToItem(items.size) }

    Column(modifier.background(Palette.page)) {
        Row(Modifier.fillMaxWidth().background(Palette.surface).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to tasks") }
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(agent.description, style = Type.body.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!done) {
                        StatusDot(working = true)
                        Spacer(Modifier.width(6.dp))
                    }
                    val steps = items.count { it is ThreadItem.Tool }.coerceAtLeast(agent.steps)
                    Text(
                        (if (done) "Finished" else "Working") + " · " + BoardWords.steps(steps) + " · " + BoardWords.lasted(System.currentTimeMillis() - agent.startedAt),
                        style = Type.small,
                    )
                }
            }
            if (!done) {
                Text(
                    "Stop",
                    style = Type.body.copy(color = Palette.error),
                    modifier = Modifier.clickable { scope.launch { runCatching { store.stopAgent(sessionId, agent.id) } } }.padding(10.dp),
                )
            }
        }
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(Palette.border))
        when {
            !loaded && failed -> Note("Can't reach the server right now")
            !loaded -> Note("Loading…")
            items.isEmpty() -> Note(if (done) "Nothing of this agent's work is kept." else "Nothing yet. Its first steps appear here.")
            else -> LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (earlier) item(key = "earlier") { Text("Only its latest steps are kept.", style = Type.small) }
                items(items, key = { it.key }) { item -> ThreadItemView(item, onPermission = { _, _ -> }, onAnswers = { _, _ -> }) }
                if (failed) item(key = "failed") { Text("Can't reach the server right now; showing what came before.", style = Type.small.copy(color = Palette.warn)) }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) { Text(text, style = Type.body.copy(color = Palette.muted)) }
}

private fun withoutAgent(stored: JsonObject): JsonObject {
    val event = stored["event"] as? JsonObject ?: return stored
    if ("agent" !in event) return stored
    return JsonObject(stored + ("event" to JsonObject(event - "agent")))
}
