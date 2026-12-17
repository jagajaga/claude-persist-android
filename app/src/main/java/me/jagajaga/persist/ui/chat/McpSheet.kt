package me.jagajaga.persist.ui.chat

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.jagajaga.persist.data.Mcp
import me.jagajaga.persist.data.McpPanel
import me.jagajaga.persist.data.McpServerRow
import me.jagajaga.persist.data.McpSignIn
import me.jagajaga.persist.data.McpState
import me.jagajaga.persist.data.Store
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.Type

/** What the sheet shows; kept apart from the requests so it can be drawn from fixed data. */
data class McpSheetState(
    val panel: McpPanel? = null,
    val loading: Boolean = true,
    /** The list couldn't be had at all. */
    val loadError: String? = null,
    /** Why the last action didn't work, under the server it was for. */
    val rowErrors: Map<String, String> = emptyMap(),
    /** Servers with an action running, and what it is doing ("Reconnecting…"). */
    val busy: Map<String, String> = emptyMap(),
    /** The sign-in under way: the page is open, the address it lands on is to be pasted. */
    val signIn: McpSignIn? = null,
    val pasted: String = "",
    val pasteError: String? = null,
    val finishing: Boolean = false,
    /** The unsigned claude.ai connectors are shown; folded again each time the sheet opens. */
    val foldOpen: Boolean = false,
)

/** What a row's buttons and the paste step ask for. */
interface McpActions {
    fun refresh()
    fun signIn(server: String)
    fun reconnect(server: String)
    fun setEnabled(server: String, enabled: Boolean)
    fun signOut(server: String)
    fun dismissRowError(server: String)
    fun paste(text: String)
    fun finishSignIn()
    fun openPageAgain()
    fun cancelSignIn()
    fun toggleFold()
}

/**
 * `/mcp` typed in a chat: the chat's MCP servers, as Claude Code's own `/mcp`
 * lists them, with sign-in, reconnect and enable/disable where the daemon
 * says they apply.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpSheet(store: Store, sessionId: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(McpSheetState()) }

    fun openInBrowser(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { state = state.copy(pasteError = "No browser could open the sign-in page.") }
    }

    fun load() {
        state = state.copy(loading = true, loadError = null)
        scope.launch {
            runCatching { store.mcpServers(sessionId) }
                .onSuccess { state = state.copy(panel = it, loading = false) }
                .onFailure { if (it !is CancellationException) state = state.copy(loading = false, loadError = Mcp.explain(it.message)) }
        }
    }

    /** One server's action: busy while it runs, then the list it answers with, and its error, if any, under it. */
    fun act(server: String, doing: String, block: suspend () -> McpPanel) {
        state = state.copy(busy = state.busy + (server to doing), rowErrors = state.rowErrors - server)
        scope.launch {
            val result = runCatching { block() }
            if (result.exceptionOrNull() is CancellationException) return@launch
            state = result.fold(
                onSuccess = { panel ->
                    state.copy(panel = panel, busy = state.busy - server, rowErrors = panel.error?.let { state.rowErrors + (server to it) } ?: state.rowErrors)
                },
                onFailure = { state.copy(busy = state.busy - server, rowErrors = state.rowErrors + (server to Mcp.explain(it.message))) },
            )
        }
    }

    LaunchedEffect(Unit) { load() }

    // While the address is awaited, watch the list: a sign-in finished elsewhere closes the step.
    val waitingOn = state.signIn?.server
    LaunchedEffect(waitingOn) {
        if (waitingOn == null) return@LaunchedEffect
        while (true) {
            delay(MCP_POLL_MS)
            val panel = runCatching { store.mcpServers(sessionId) }.getOrNull() ?: continue
            state = if (panel.servers.any { it.name == waitingOn && it.state == McpState.Connected }) {
                state.copy(panel = panel, signIn = null, pasted = "", pasteError = null)
            } else {
                state.copy(panel = panel)
            }
            if (state.signIn == null) break
        }
    }

    val actions = object : McpActions {
        override fun refresh() = load()
        override fun signIn(server: String) {
            state = state.copy(busy = state.busy + (server to "Starting sign-in…"), rowErrors = state.rowErrors - server)
            scope.launch {
                runCatching { store.mcpSignIn(sessionId, server) }
                    .onSuccess {
                        state = state.copy(busy = state.busy - server, signIn = it, pasted = "", pasteError = null)
                        openInBrowser(it.authUrl)
                    }
                    .onFailure {
                        if (it !is CancellationException) state = state.copy(busy = state.busy - server, rowErrors = state.rowErrors + (server to Mcp.explain(it.message)))
                    }
            }
        }
        override fun reconnect(server: String) = act(server, "Reconnecting…") { store.mcpReconnect(sessionId, server) }
        override fun setEnabled(server: String, enabled: Boolean) =
            act(server, if (enabled) "Enabling…" else "Disabling…") { store.mcpSetEnabled(sessionId, server, enabled) }
        override fun signOut(server: String) = act(server, "Signing out…") { store.mcpSignOut(sessionId, server) }
        override fun dismissRowError(server: String) { state = state.copy(rowErrors = state.rowErrors - server) }
        override fun paste(text: String) { state = state.copy(pasted = text, pasteError = null) }
        override fun finishSignIn() {
            val signIn = state.signIn ?: return
            if (Mcp.checkPaste(state.pasted) == Mcp.Paste.Empty) return
            state = state.copy(finishing = true, pasteError = null)
            scope.launch {
                runCatching { store.mcpSignInCallback(sessionId, signIn.server, state.pasted.trim()) }
                    .onSuccess { panel ->
                        state = state.copy(
                            panel = panel, finishing = false, signIn = null, pasted = "",
                            rowErrors = panel.error?.let { state.rowErrors + (signIn.server to it) } ?: (state.rowErrors - signIn.server),
                        )
                    }
                    .onFailure { if (it !is CancellationException) state = state.copy(finishing = false, pasteError = Mcp.explain(it.message)) }
            }
        }
        override fun openPageAgain() { state.signIn?.let { openInBrowser(it.authUrl) } }
        override fun cancelSignIn() { state = state.copy(signIn = null, pasted = "", pasteError = null, finishing = false) }
        override fun toggleFold() { state = state.copy(foldOpen = !state.foldOpen) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Palette.surface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        McpSheetContent(state, actions, Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp).navigationBarsPadding())
    }
}

/** The sheet's insides: the list, or the paste step of a sign-in. Stateless, so fixed data draws it. */
@Composable
fun McpSheetContent(state: McpSheetState, actions: McpActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        val signIn = state.signIn
        if (signIn != null) {
            PasteStep(signIn, state, actions)
        } else {
            ServerList(state, actions)
        }
    }
}

@Composable
private fun ColumnScope.ServerList(state: McpSheetState, actions: McpActions) {
    val panel = state.panel
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("MCP servers", style = Type.title.copy(fontWeight = FontWeight.SemiBold))
            val summary = when {
                panel != null -> Mcp.summary(panel.servers) + if (panel.engine == "gemini") " · Antigravity" else ""
                state.loading -> "Loading…"
                else -> null
            }
            summary?.let { Text(it, style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        if (state.loading && panel != null) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Palette.accent, strokeWidth = 2.dp)
            }
        } else {
            IconButton(onClick = actions::refresh, enabled = !state.loading) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Palette.muted)
            }
        }
    }
    panel?.note?.let {
        Text(it, style = Type.small, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp))
    }

    when {
        panel == null && state.loading -> Row(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalArrangement = Arrangement.Center,
        ) { CircularProgressIndicator(Modifier.size(24.dp), color = Palette.accent, strokeWidth = 2.5.dp) }
        panel == null -> Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(state.loadError ?: "That didn't work", style = Type.small.copy(color = Palette.error))
            ActionPill("Try again", primary = false, onClick = actions::refresh)
        }
        else -> {
            state.loadError?.let {
                Text(it, style = Type.small.copy(color = Palette.error), modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp))
            }
            if (panel.servers.isEmpty()) {
                Text(
                    "No MCP servers are configured for this chat.",
                    style = Type.small,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            }
            for ((group, rows) in Mcp.groups(panel.servers)) {
                GroupHeading(group, rows.size)
                rows.forEachIndexed { i, row ->
                    if (i > 0) HorizontalDivider(color = Palette.hairline, modifier = Modifier.padding(start = 40.dp))
                    ServerRow(row, state.busy[row.name], state.rowErrors[row.name], actions)
                }
            }
            val unsigned = Mcp.unsignedConnectors(panel.servers)
            if (unsigned.isNotEmpty()) UnsignedConnectors(unsigned, state, actions)
        }
    }
}

/** The unsigned claude.ai connectors: one heading at the end that opens to a line each, with only Disable. */
@Composable
private fun UnsignedConnectors(rows: List<McpServerRow>, state: McpSheetState, actions: McpActions) {
    val open = state.foldOpen
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clickable(onClickLabel = if (open) "Fold" else "Show", onClick = actions::toggleFold)
            .padding(start = 14.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (open) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = Palette.muted,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            Mcp.UNSIGNED_HEADING.uppercase(),
            style = Type.tiny.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(" · ${rows.size}", style = Type.tiny)
    }
    if (!open) return
    Text(Mcp.UNSIGNED_NOTE, style = Type.small, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp))
    rows.forEachIndexed { i, row ->
        if (i > 0) HorizontalDivider(color = Palette.hairline, modifier = Modifier.padding(start = 20.dp))
        CompactRow(row, state.busy[row.name], state.rowErrors[row.name], actions)
    }
}

@Composable
private fun CompactRow(row: McpServerRow, busy: String?, actionError: String?, actions: McpActions) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 6.dp)) {
        Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                Mcp.connectorName(row.name),
                style = Type.body,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (busy != null) {
                CircularProgressIndicator(Modifier.size(14.dp), color = Palette.accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(busy, style = Type.small)
            } else if (row.canToggle) {
                ActionPill("Disable", primary = false) { actions.setEnabled(row.name, false) }
            }
        }
        actionError?.let { err ->
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Top) {
                Text(err, style = Type.small.copy(color = Palette.error), modifier = Modifier.weight(1f))
                Box(Modifier.size(24.dp).clickable { actions.dismissRowError(row.name) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, contentDescription = "Dismiss", tint = Palette.muted, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun GroupHeading(state: McpState, count: Int) {
    Row(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            state.heading.uppercase(),
            style = Type.tiny.copy(fontWeight = FontWeight.SemiBold),
        )
        Text(" · $count", style = Type.tiny)
    }
}

/** The dot's colour for each state: the same roles the rest of the app uses for ok, failing and waiting. */
private fun dotColour(state: McpState): Color = when (state) {
    McpState.Connected -> Palette.ok
    McpState.NeedsAuth -> Palette.warn
    McpState.Failed -> Palette.error
    McpState.Pending -> Palette.accent
    McpState.Disabled -> Palette.faint
    McpState.Configured -> Palette.muted
}

@Composable
private fun ServerRow(row: McpServerRow, busy: String?, actionError: String?, actions: McpActions) {
    val state = row.state
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 12.dp)) {
        // Centred on the name's first line (22sp line, 8dp dot).
        Box(Modifier.padding(top = 7.dp).size(8.dp).background(dotColour(state), CircleShape))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.name,
                    style = Type.body.copy(
                        fontWeight = FontWeight.Medium,
                        color = if (state == McpState.Disabled) Palette.muted else Palette.text,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Mcp.toolCount(row)?.let {
                    Spacer(Modifier.width(8.dp))
                    Text(it, style = Type.tiny, maxLines = 1)
                }
            }
            Mcp.origin(row)?.let { Text(it, style = Type.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            row.target?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = Type.tiny.copy(fontFamily = me.jagajaga.persist.ui.Mono), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            row.error?.takeIf { it.isNotBlank() && it != actionError }?.let { ErrorText(it) }
            row.note?.takeIf { it.isNotBlank() }?.let { Text(it, style = Type.small, modifier = Modifier.padding(top = 2.dp)) }
            actionError?.let { err ->
                Row(
                    Modifier.padding(top = 6.dp).fillMaxWidth().background(Palette.errorSoft, RoundedCornerShape(6.dp)),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        err,
                        style = Type.small.copy(color = Palette.text),
                        modifier = Modifier.weight(1f).padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
                    )
                    Box(
                        Modifier.size(32.dp).clickable { actions.dismissRowError(row.name) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Close, contentDescription = "Dismiss", tint = Palette.muted, modifier = Modifier.size(16.dp)) }
                }
            }
            if (busy != null) {
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), color = Palette.accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(busy, style = Type.small)
                }
            } else {
                val buttons = buildList<Triple<String, Boolean, () -> Unit>> {
                    if (row.canSignIn) add(Triple("Sign in", true) { actions.signIn(row.name) })
                    // Filled only where it is the way out: a failed server. A working one's Reconnect stays quiet.
                    if (row.canReconnect && state != McpState.Disabled) add(Triple("Reconnect", state == McpState.Failed) { actions.reconnect(row.name) })
                    if (row.canToggle) {
                        if (state == McpState.Disabled) add(Triple("Enable", true) { actions.setEnabled(row.name, true) })
                        else add(Triple("Disable", false) { actions.setEnabled(row.name, false) })
                    }
                }
                // Only one filled button a row: the thing this row most wants.
                val primary = buttons.indexOfFirst { it.second }
                if (buttons.isNotEmpty()) {
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        buttons.forEachIndexed { i, (label, _, onClick) -> ActionPill(label, primary = i == primary, onClick = onClick) }
                    }
                }
            }
        }
        if (row.canSignOut && busy == null) {
            Box {
                // Up by half the difference between the 40dp target and the name's 22sp line: centred on the name.
                IconButton(onClick = { menu = true }, modifier = Modifier.offset(y = (-9).dp).size(40.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More for ${row.name}", tint = Palette.muted, modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Sign out") }, onClick = { menu = false; actions.signOut(row.name) })
                }
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
    }
}

/** A server's error: often long, so four lines, and the rest on a tap. */
@Composable
private fun ErrorText(text: String) {
    var open by remember(text) { mutableStateOf(false) }
    val style = Type.small.copy(color = Palette.error)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    // Measured here, not reported after the first layout: "Show all" is there in the first frame.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.padding(top = 2.dp)) {
        val cut = remember(text, style, constraints.maxWidth) {
            measurer.measure(text, style, maxLines = ERROR_LINES, constraints = androidx.compose.ui.unit.Constraints(maxWidth = constraints.maxWidth)).hasVisualOverflow
        }
        Column(Modifier.clickable(enabled = cut) { open = !open }) {
            Text(text, style = style, maxLines = if (open) Int.MAX_VALUE else ERROR_LINES, overflow = TextOverflow.Ellipsis)
            if (cut) Text(if (open) "Show less" else "Show all", style = Type.tiny.copy(color = Palette.accent, fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun ActionPill(label: String, primary: Boolean, onClick: () -> Unit) {
    val padding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
    val shape = RoundedCornerShape(8.dp)
    if (primary) {
        Button(
            onClick = onClick,
            shape = shape,
            contentPadding = padding,
            modifier = Modifier.height(32.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Palette.button, contentColor = Palette.onButton),
        ) { Text(label, style = Type.small.copy(color = Palette.onButton, fontWeight = FontWeight.Medium)) }
    } else {
        OutlinedButton(
            onClick = onClick,
            shape = shape,
            contentPadding = padding,
            modifier = Modifier.height(32.dp),
            border = BorderStroke(1.dp, Palette.border),
        ) { Text(label, style = Type.small.copy(color = Palette.text, fontWeight = FontWeight.Medium)) }
    }
}

@Composable
private fun PasteStep(signIn: McpSignIn, state: McpSheetState, actions: McpActions) {
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Sign in to ${signIn.server}", style = Type.title.copy(fontWeight = FontWeight.SemiBold))
        Text(
            "After you approve, your browser lands on a page that won't load (localhost…). Copy that page's address and paste it here.",
            style = Type.body.copy(color = Palette.muted),
        )
        val check = Mcp.checkPaste(state.pasted)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = state.pasted,
                onValueChange = actions::paste,
                label = { Text("Address from the browser") },
                placeholder = { Text("localhost:…/callback?code=…", style = Type.small.copy(color = Palette.faint)) },
                textStyle = Type.small.copy(color = Palette.text),
                maxLines = 4,
                isError = state.pasteError != null,
                enabled = !state.finishing,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            )
            when {
                state.pasteError != null -> Text(state.pasteError, style = Type.small.copy(color = Palette.error))
                // Muted, not warn: a hint, and light warn is too faint for small text.
                check is Mcp.Paste.Doubtful -> Text(check.hint, style = Type.small)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = actions::finishSignIn,
                enabled = !state.finishing && check != Mcp.Paste.Empty,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Palette.button,
                    contentColor = Palette.onButton,
                    disabledContainerColor = Palette.track,
                    disabledContentColor = Palette.faint,
                ),
            ) {
                if (state.finishing) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = Palette.faint, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Finishing…")
                } else {
                    Text("Finish sign-in")
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = actions::cancelSignIn) { Text("Cancel", color = Palette.muted) }
        }
        Text(
            "Open the page again",
            style = Type.small.copy(color = Palette.accent, fontWeight = FontWeight.Medium),
            modifier = Modifier.clickable(onClick = actions::openPageAgain).padding(vertical = 4.dp),
        )
    }
}

/** How often the list is asked for while a sign-in waits on the pasted address. */
private const val MCP_POLL_MS = 4_000L

/** A server's error is cut to this many lines until tapped. */
private const val ERROR_LINES = 4
