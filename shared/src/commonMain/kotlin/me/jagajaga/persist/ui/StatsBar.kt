package me.jagajaga.persist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import me.jagajaga.persist.data.ServerStats
import me.jagajaga.persist.data.Store
import java.util.Locale
import me.jagajaga.persist.data.*
import me.jagajaga.persist.ui.chat.Engines
import me.jagajaga.persist.ui.chat.Options

internal fun chatLimit(
    chat: SessionInfo, accounts: List<AccountInfo>, codex: List<CodexAccountInfo>, gemini: List<GeminiAccountInfo>,
    usage: UsageSnapshot?,
): Pair<String, Double>? = when (Engines.of(chat)) {
    Engines.CODEX -> Engines.chatCodexAccount(chat, codex)?.lastUsage?.limits
        ?.maxByOrNull { it.usedPercent }?.let { Engines.codexWindowLabel(it) to it.usedPercent }
    Engines.GEMINI -> Engines.chatGeminiAccount(chat, gemini)?.lastUsage?.quotas
        ?.minByOrNull { it.remaining }?.let { Engines.windowLabel(it.window) to (100.0 - it.remaining) }
    else -> {
        val account = accounts.firstOrNull {
            if (chat.account == null) it.active else it.configDir == chat.accountDir && it.name == chat.account
        }
        val windows = if (account?.active == true) usage?.windows?.takeIf { it.isNotEmpty() } else null
        (account?.lastUsage?.windows ?: windows)?.let(Options::nearest)
    }
}

internal fun TokenFlow.rateFor(id: String?): Long? =
    if (id == null) lastMinute.processed else minuteBySession?.getOrDefault(id, 0L)


/**
 * The server's pulse, always in view: CPU, memory and load in one thin line
 * across the top of every screen. Tap for the full Server view.
 */
@Composable
fun StatsBar(store: Store, chatId: String?, onOpen: () -> Unit) {
    var stats by remember { mutableStateOf<ServerStats?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            // Only while the app is on screen: no point waking the radio for a line nobody sees.
            if (me.jagajaga.persist.notify.AppVisibility.visible) runCatching { store.stats() }.onSuccess { stats = it }
            delay(5_000)
        }
    }
    val usage by store.usage.collectAsState()
    val sessions by store.sessions.collectAsState()
    val accounts by store.accounts.collectAsState()
    val codex by store.codexAccounts.collectAsState()
    val gemini by store.geminiAccounts.collectAsState()
    val limit = if (chatId == null) usage?.let { Options.nearest(it.windows) }
        else sessions.firstOrNull { it.id == chatId }?.let { chatLimit(it, accounts, codex, gemini, usage) }
    val s = stats ?: return
    val usedMem = s.memory.totalBytes - s.memory.availableBytes
    val memFrac = if (s.memory.totalBytes > 0) usedMem.toDouble() / s.memory.totalBytes else 0.0
    val cpu = s.cpuPercent ?: 0.0
    val loadFrac = if (s.cores > 0) (s.load.firstOrNull() ?: 0.0) / s.cores else 0.0
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (Form.desktop) Palette.sidebar else Palette.page)
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = if (Form.desktop) 4.dp else 2.dp),
        // Spread across the whole width, first reading at the left edge, last at the right; on a wide window, together.
        horizontalArrangement = if (Form.desktop) Arrangement.spacedBy(18.dp) else Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Reading("CPU", String.format(Locale.ROOT, "%.0f%%", cpu), cpu / 100)
        Reading("RAM", "${gib(usedMem)}/${gib(s.memory.totalBytes)}G", memFrac)
        s.network?.let { n -> Reading("", "↓${rate(n.rxBytesPerSec)} ↑${rate(n.txBytesPerSec)}", 0.0) }
        limit?.let { (window, pct) ->
            Reading("✦", "$window ${pct.toInt()}%", pct / 100)
        }
        s.tokens?.rateFor(chatId)?.let { Reading("↯", "${compactCount(it)}/min", 0.0) }
        Reading("load", String.format(Locale.ROOT, "%.1f", s.load.firstOrNull() ?: 0.0), loadFrac)
        if (s.swap.totalBytes > 0 && s.swap.totalBytes - s.swap.freeBytes > 0) {
            val used = s.swap.totalBytes - s.swap.freeBytes
            Reading("swap", "${gib(used)} GB", used.toDouble() / s.swap.totalBytes)
        }
    }
}

@Composable
private fun Reading(label: String, value: String, fraction: Double) {
    val color = when {
        fraction > 0.9 -> Palette.error
        fraction > 0.75 -> Palette.warn
        else -> Palette.muted
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (label.isNotEmpty()) Text("$label ", style = Type.tiny.copy(fontSize = 11.sp, color = Palette.faint), maxLines = 1, softWrap = false)
        Text(value, style = Type.tiny.copy(fontSize = 11.sp, color = if (color == Palette.muted) Palette.text else color), maxLines = 1, softWrap = false)
    }
}

/** "13k", "1.2M", "940": a token count, short enough for the bar. */
internal fun compactCount(n: Long): String = when {
    n >= 1_000_000 -> String.format(Locale.ROOT, "%.1fM", n / 1_000_000.0)
    n >= 10_000 -> String.format(Locale.ROOT, "%.0fk", n / 1_000.0)
    n >= 1_000 -> String.format(Locale.ROOT, "%.1fk", n / 1_000.0)
    else -> n.toString()
}

/** "1.2M", "340K", "12B": a rate per second, short enough for the bar. */
internal fun rate(bytesPerSec: Double): String = when {
    bytesPerSec >= 1_048_576 -> String.format(Locale.ROOT, "%.1fM", bytesPerSec / 1_048_576)
    bytesPerSec >= 1024 -> String.format(Locale.ROOT, "%.0fK", bytesPerSec / 1024)
    else -> String.format(Locale.ROOT, "%.0fB", bytesPerSec)
}

private fun gib(bytes: Long): String = String.format(Locale.ROOT, "%.1f", bytes / 1073741824.0)
