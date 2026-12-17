package me.jagajaga.persist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import me.jagajaga.persist.data.ServerStats
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.ui.processes.ProcessesSection
import java.util.Locale

/** The server's CPU, memory, swap, load and disk, refreshed every two seconds while open. */
@Composable
fun StatsScreen(store: Store) {
    var stats by remember { mutableStateOf<ServerStats?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            // Only while the app is on screen: off screen this asked the server every 2 s.
            if (me.jagajaga.persist.notify.AppVisibility.visible) {
                runCatching { store.stats() }
                    .onSuccess { stats = it; error = null }
                    .onFailure { error = it.message }
            }
            delay(2000)
        }
    }
    val scroll = rememberScrollState()
    val desk = me.jagajaga.persist.platform.LocalContainer.current.platform.desk
    Box(Modifier.fillMaxSize().background(Palette.page)) { Box(Modifier.fillMaxSize().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) { Column(
        if (Form.desktop) Modifier.widthIn(max = 960.dp).fillMaxWidth().padding(horizontal = Form.edge, vertical = 16.dp) else Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The process list comes regardless: on an overloaded host the stats
        // can time out while killing the culprit is exactly what is needed.
        val s = stats
        if (s == null) {
            Text(error ?: "Loading…", style = Type.small)
        } else {
            val sessions by store.sessions.collectAsState()
            Gauges(s, error, remember(sessions) { sessions.associate { it.id to it.title } })
        }
        ProcessesSection(store)
    } }
    desk?.run { Scrollbar(scroll) } }
}

@Composable
private fun Gauges(s: ServerStats, error: String?, titles: Map<String, String> = emptyMap()) {
    val all = mutableListOf<@Composable () -> Unit>()
    error?.let { Text("Last update failed: $it", style = Type.tiny.copy(color = Palette.warn)) }
    val cpu = s.cpuPercent
    all += { Meter("CPU", cpu?.let { String.format(Locale.ROOT, "%.0f%%", it) } ?: "…", "${s.cores} cores", (cpu ?: 0.0) / 100) }
    all += { Meter(
        "Load",
        s.load.joinToString("  ") { String.format(Locale.ROOT, "%.2f", it) },
        "1, 5, 15 min",
        if (s.cores > 0) s.load.firstOrNull()?.div(s.cores) ?: 0.0 else 0.0,
    ) }
    val usedMem = s.memory.totalBytes - s.memory.availableBytes
    all += { Meter("Memory", "${bytes(usedMem)} of ${bytes(s.memory.totalBytes)}", "${bytes(s.memory.availableBytes)} available", ratio(usedMem, s.memory.totalBytes)) }
    if (s.swap.totalBytes > 0) {
        val usedSwap = s.swap.totalBytes - s.swap.freeBytes
        all += { Meter("Swap", "${bytes(usedSwap)} of ${bytes(s.swap.totalBytes)}", "", ratio(usedSwap, s.swap.totalBytes)) }
    }
    s.disk?.let { d ->
        val used = d.totalBytes - d.freeBytes
        all += { Meter("Disk", "${bytes(used)} of ${bytes(d.totalBytes)}", d.path, ratio(used, d.totalBytes)) }
    }
    val tokens: @Composable () -> Unit = { s.tokens?.let { TokensCard(it, titles) } }
    val up: @Composable () -> Unit = {
        Card {
            if (Form.desktop) {
                Text("Uptime", style = Type.small.copy(fontWeight = FontWeight.SemiBold))
                Text(uptime(s.uptimeSeconds), style = Type.title.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium))
            } else {
                Text("Uptime ${uptime(s.uptimeSeconds)}", style = Type.body)
            }
            s.processes?.let { Text("$it processes", style = Type.small) }
        }
    }
    if (!Form.desktop) {
        for (one in all) one()
        tokens()
        up()
        return
    }
    BoxWithConstraints {
        val across = if (maxWidth >= 560.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (line in (all + up).chunked(across)) {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (one in line) Box(Modifier.weight(1f).fillMaxHeight(), propagateMinConstraints = true) { one() }
                }
            }
        }
    }
    tokens()
}

private fun ratio(part: Long, whole: Long): Double = if (whole > 0) part.toDouble() / whole else 0.0

private fun uptime(seconds: Double): String {
    val s = seconds.toLong()
    val d = s / 86400
    val h = (s % 86400) / 3600
    val m = (s % 3600) / 60
    return if (d > 0) "${d}d ${h}h" else "${h}h ${m}m"
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, Palette.border, Form.card)
            .background(Palette.surface, Form.card)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
private fun Meter(title: String, value: String, note: String, fraction: Double) {
    val f = fraction.coerceIn(0.0, 1.0).toFloat()
    val color = when {
        f > 0.9f -> Palette.error
        f > 0.75f -> Palette.warn
        else -> Palette.accent
    }
    Card {
        Row {
            Text(title, style = Type.small.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
            Text(note, style = Type.tiny)
        }
        Text(value, style = Type.title.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium))
        Box(Modifier.fillMaxWidth().height(6.dp).background(Palette.track, RoundedCornerShape(3.dp))) {
            Box(Modifier.fillMaxWidth(f).height(6.dp).background(color, RoundedCornerShape(3.dp)))
        }
    }
}

/**
 * Tokens through Claude, every chat together. "Processed" is the new work:
 * fresh input, cache writes and output. Cache reads -- the conversation read
 * again from cache at each step, typically nineteen in twenty of all tokens
 * -- are shown beside it, not folded in.
 */
@Composable
private fun TokensCard(t: me.jagajaga.persist.data.TokenFlow, titles: Map<String, String>) {
    Card {
        Row {
            Text("Tokens", style = Type.small.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
            Text("${t.calls.lastMinute} calls/min · ${t.calls.lastHour} in the hour", style = Type.tiny)
        }
        Text("${compactCount(t.lastMinute.processed)}/min processed", style = Type.title.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium))
        TokenRow("Last minute", t.lastMinute)
        TokenRow("Last hour", t.lastHour)
        if (t.bySession.isNotEmpty()) {
            Text("Busiest chats, last 5 min", style = Type.tiny.copy(fontWeight = FontWeight.SemiBold))
            for (s in t.bySession) {
                Row {
                    Text(titles[s.sessionId] ?: s.sessionId.take(8), style = Type.small.copy(color = Palette.text), maxLines = 1, modifier = Modifier.weight(1f))
                    Text(compactCount(s.processed), style = Type.small)
                }
            }
        }
    }
}

@Composable
private fun TokenRow(label: String, c: me.jagajaga.persist.data.TokenCounts) {
    Column {
        Text(label, style = Type.tiny)
        Text(
            "in ${compactCount(c.input)} · cache write ${compactCount(c.cacheWrite)} · out ${compactCount(c.output)} · cache read ${compactCount(c.cacheRead)}",
            style = Type.small.copy(color = Palette.text),
        )
    }
}
