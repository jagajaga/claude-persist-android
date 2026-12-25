package me.jagajaga.persist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import me.jagajaga.persist.Container
import me.jagajaga.persist.data.SessionInfo
import me.jagajaga.persist.platform.LocalContainer
import me.jagajaga.persist.ui.chat.Engines
import me.jagajaga.persist.ui.list.ChatGrouping
import me.jagajaga.persist.ui.list.ChatOrder
import androidx.compose.material.icons.automirrored.filled.ArrowBack

/** The desktop window's own state: the sidebar, how wide it is and whether it is there. */
@Stable
class DeskWindow(private val c: Container) {
    var width by mutableStateOf(Layout.sidebarWidth(c.settings.sidebarWidth.dp))
        private set
    private var wanted by mutableStateOf(c.settings.sidebarShown)

    /** The window is too narrow for a sidebar beside a chat: it comes over the chat when asked for. */
    var narrow by mutableStateOf(false)
    var over by mutableStateOf(false)

    val beside get() = wanted && !narrow

    /** Something asked to type in the search field, counted so each ask is heard. */
    var searches by mutableStateOf(0)

    fun toggle() {
        if (narrow) {
            over = !over
        } else {
            wanted = !wanted
            c.settings.sidebarShown = wanted
        }
    }

    fun search() {
        if (narrow) over = true else if (!wanted) toggle()
        searches++
    }

    fun resize(by: Dp) {
        width = Layout.sidebarWidth(width + by)
    }

    fun keepWidth() {
        c.settings.sidebarWidth = width.value.toInt()
    }
}

val LocalDeskWindow = staticCompositionLocalOf<DeskWindow?> { null }

/** Height of the row along the top of every pane: the window is dragged by it, and the traffic lights sit in it. */
val BAR_HEIGHT = 40.dp

/**
 * A desktop window: the sidebar, what is open beside it, and the server's
 * pulse along the bottom. [pane] fills whatever the sidebar leaves.
 */
@Composable
internal fun DeskShell(window: DeskWindow, sidebar: @Composable () -> Unit, status: @Composable () -> Unit, pane: @Composable () -> Unit) {
    val desk = LocalContainer.current.platform.desk ?: return
    Column(Modifier.fillMaxSize().background(Palette.page)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val narrow = !Layout.sidebarFits(maxWidth)
            SideEffect {
                window.narrow = narrow
                if (!narrow) window.over = false
            }
            Row(Modifier.fillMaxSize()) {
                if (window.beside) {
                    Box(Modifier.width(window.width).fillMaxHeight()) { sidebar() }
                    VerticalDivider(color = Palette.border)
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { pane() }
            }
            if (window.beside) {
                // A few pixels either side of the line, so it can be caught.
                val density = LocalDensity.current
                Box(
                    with(desk) { Modifier.offset(x = window.width - 3.dp).width(7.dp).fillMaxHeight().resizePointer() }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(onDragEnd = window::keepWidth) { change, by ->
                                change.consume()
                                window.resize(with(density) { by.toDp() })
                            }
                        }
                        .semantics { contentDescription = "Sidebar width" },
                )
            }
            if (window.narrow && window.over) {
                me.jagajaga.persist.platform.BackHandler { window.over = false }
                Box(Modifier.fillMaxSize().background(Palette.scrim).pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { if (it.pressed) window.over = false; it.consume() } } } })
                Row(Modifier.width(window.width).fillMaxHeight()) {
                    Box(Modifier.weight(1f)) { sidebar() }
                    VerticalDivider(color = Palette.border)
                }
            }
        }
        HorizontalDivider(color = Palette.border)
        status()
    }
}

/**
 * The row along the top of a pane. The window has no title bar, so this is
 * it: dragging it moves the window, and with the sidebar away it leaves room
 * for the window's buttons and offers the sidebar back.
 */
@Composable
fun PaneBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val desk = LocalContainer.current.platform.desk ?: return
    val window = LocalDeskWindow.current
    val alone = window != null && !window.beside
    Column(modifier.fillMaxWidth().background(Palette.surface)) {
        Row(
            with(desk) { Modifier.movesWindow() }.fillMaxWidth().height(BAR_HEIGHT).padding(start = if (alone) desk.buttonsInset else 0.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (alone) SidebarButton(Modifier.padding(start = 8.dp))
            content()
        }
        HorizontalDivider(color = Palette.hairline)
    }
}

@Composable
private fun SidebarButton(modifier: Modifier = Modifier) {
    val window = LocalDeskWindow.current ?: return
    IconButton(onClick = window::toggle, modifier = modifier) { SidebarIcon() }
}

/** A window with its left part marked, drawn: the icon library's nearest is a drawer's three lines. */
@Composable
private fun SidebarIcon() {
    val color = Palette.muted
    androidx.compose.foundation.Canvas(Modifier.size(16.dp).semantics { contentDescription = "Sidebar" }) {
        val line = 1.4.dp.toPx()
        val top = 2.dp.toPx()
        drawRoundRect(
            color,
            topLeft = Offset(line / 2, top),
            size = androidx.compose.ui.geometry.Size(size.width - line, size.height - 2 * top),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.5.dp.toPx()),
            style = androidx.compose.ui.graphics.drawscope.Stroke(line),
        )
        drawLine(color, Offset(size.width * 0.38f, top), Offset(size.width * 0.38f, size.height - top), line)
    }
}

/** The top of an opened file: back, and what the viewer puts after it. */
@Composable
fun ViewerBar(onClose: () -> Unit, tint: androidx.compose.ui.graphics.Color = Palette.icon, content: @Composable RowScope.() -> Unit) {
    val back: @Composable () -> Unit = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = tint) } }
    if (Form.desktop) PaneBar {
        Spacer(Modifier.width(8.dp))
        back()
        Spacer(Modifier.width(6.dp))
        content()
    } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        back()
        content()
    }
}

/**
 * The top of a screen: its name, and the way back where there is one. On a
 * desktop the sidebar is the way between screens, so [back] is drawn only for
 * one that was opened from another ([deep]).
 */
@Composable
fun ScreenTitle(title: String, back: (() -> Unit)?, deep: Boolean = true, detail: String? = null, action: (@Composable () -> Unit)? = null) {
    val words: @Composable () -> Unit = {
        Column {
            Text(title, style = Type.title.copy(fontWeight = FontWeight.SemiBold))
            detail?.let { Text(it, style = Type.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    val arrow: @Composable () -> Unit = {
        if (back != null) IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
    }
    if (Form.desktop) {
        PaneBar {
            Spacer(Modifier.width(if (deep && back != null) 8.dp else 16.dp))
            if (deep) arrow()
            if (deep && back != null) Spacer(Modifier.width(6.dp))
            words()
            if (action != null) {
                Spacer(Modifier.weight(1f))
                action()
                Spacer(Modifier.width(8.dp))
            }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            arrow()
            words()
            if (action != null) {
                Spacer(Modifier.weight(1f))
                action()
            }
        }
    }
}

/** What the sidebar can ask for. */
class SidebarActions(
    val go: (String) -> Unit,
    val open: (SessionInfo) -> Unit,
    val newChat: () -> Unit,
    val newHere: (SessionInfo) -> Unit,
    val fork: (SessionInfo) -> Unit,
    val rename: (SessionInfo, String) -> Unit,
    val delete: (SessionInfo) -> Unit,
)

/** The way around the app: its places, then every chat, then Settings. */
@Composable
internal fun Sidebar(c: Container, route: String?, selected: String?, actions: SidebarActions, banner: @Composable () -> Unit) {
    val desk = c.platform.desk ?: return
    val window = LocalDeskWindow.current ?: return
    val sessions by c.store.sessions.collectAsState()
    val viewed by c.store.viewed.collectAsState()
    val geminiModels by c.store.geminiModels.collectAsState()
    val codexModels by c.store.codexModels.collectAsState()
    var query by remember { mutableStateOf("") }
    var grouping by remember { mutableStateOf(ChatGrouping.entries.firstOrNull { it.name == c.settings.chatGrouping } ?: ChatGrouping.Recent) }
    var renaming by remember { mutableStateOf<SessionInfo?>(null) }
    var deleting by remember { mutableStateOf<SessionInfo?>(null) }
    val found = remember(sessions, query) { ChatOrder.matching(sessions, query) }
    val list = rememberLazyListState()

    Column(Modifier.fillMaxSize().background(Palette.sidebar)) {
        Row(
            with(desk) { Modifier.movesWindow() }.fillMaxWidth().height(BAR_HEIGHT).padding(end = 8.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) { SidebarButton() }
        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Place("New chat", Icons.Filled.Add, route == "new", actions.newChat)
            Place("Feed", Icons.Filled.DynamicFeed, route == "feed") { actions.go("feed") }
            Place("Files", Icons.Filled.Folder, route == "files") { actions.go("files") }
            Place("Server", Icons.Filled.Memory, route == "server") { actions.go("server") }
        }
        Spacer(Modifier.height(10.dp))
        SearchField(query, { query = it }, asked = window.searches, onEnter = { found.firstOrNull()?.let(actions.open) }, Modifier.padding(horizontal = 10.dp))
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Chats", style = Type.tiny.copy(color = Palette.muted, fontWeight = FontWeight.SemiBold))
            Spacer(Modifier.weight(1f))
            for (choice in ChatGrouping.entries) {
                val on = choice == grouping
                Text(
                    if (choice == ChatGrouping.Recent) "Recent" else "By project",
                    style = Type.tiny.copy(color = if (on) Palette.text else Palette.faint, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).hoverFill().clickable {
                        grouping = choice
                        c.settings.chatGrouping = choice.name
                    }.semantics { this.selected = on }.padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (found.isEmpty()) {
                Text(if (sessions.isEmpty()) "No chats yet" else "No chat matches", style = Type.small, modifier = Modifier.align(Alignment.TopCenter).padding(top = 20.dp))
            }
            val row: @Composable (SessionInfo, Boolean) -> Unit = { s, folder ->
                SidebarChat(
                    s,
                    detail = listOfNotNull(if (folder) s.folder else null, Engines.listModel(s, geminiModels, codexModels)).joinToString(" · "),
                    unread = s.lastActivityAt > (viewed[s.id] ?: 0L) && viewed.isNotEmpty(),
                    selected = s.id == selected && route == "main",
                    onOpen = { actions.open(s) },
                ) { close ->
                    MenuLine("New chat in this folder") { close(); actions.newHere(s) }
                    MenuLine("Fork") { close(); actions.fork(s) }
                    MenuLine("Rename…") { close(); renaming = s }
                    HorizontalDivider(color = Palette.hairline, modifier = Modifier.padding(vertical = 4.dp))
                    MenuLine("Delete…", danger = true) { close(); deleting = s }
                }
            }
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 8.dp, end = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                if (grouping == ChatGrouping.Recent) {
                    items(ChatOrder.recent(found), key = { it.id }) { row(it, true) }
                } else for ((folder, chats) in ChatOrder.byProject(found)) {
                    item(key = "h:$folder") {
                        Text(folder, style = Type.tiny.copy(color = Palette.muted, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 3.dp))
                    }
                    items(chats, key = { it.id }) { row(it, false) }
                }
            }
            with(desk) { Scrollbar(list) }
        }
        banner()
        desk.UpdateNotice()
        // Import and Settings are in the menu bar (File, and the app menu's Settings…), as in any Mac app.
    }
    ChatEditDialogs(renaming, { renaming = null }, actions.rename, deleting, { deleting = null }, actions.delete)
}

/** One of the sidebar's places to go. */
@Composable
private fun Place(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .clip(RoundedCornerShape(6.dp))
            .then(if (selected) Modifier.background(Palette.sidebarSelected) else Modifier.hoverFill())
            .clickable(onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) Palette.sidebarSelectedText else Palette.muted, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(9.dp))
        Text(label, style = Type.small.copy(color = if (selected) Palette.sidebarSelectedText else Palette.text), maxLines = 1)
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, asked: Int, onEnter: () -> Unit, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(asked) { if (asked > 0) runCatching { focus.requestFocus() } }
    Row(
        modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(6.dp)).background(Palette.field).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = Palette.faint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text("Search chats", style = Type.small.copy(color = Palette.faint))
            BasicTextField(
                query,
                onQuery,
                singleLine = true,
                textStyle = Type.small.copy(color = Palette.text),
                cursorBrush = SolidColor(Palette.accent),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).enterConfirms(query.isNotBlank(), onEnter).semantics { contentDescription = "Search chats" },
            )
        }
        if (query.isNotEmpty()) {
            Box(Modifier.size(18.dp).clickable { onQuery("") }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = Palette.muted, modifier = Modifier.size(12.dp))
            }
        }
    }
}

/** A chat in the sidebar: its menu is the right button, or the dots that come with the mouse. */
@Composable
private fun SidebarChat(s: SessionInfo, detail: String, unread: Boolean, selected: Boolean, onOpen: () -> Unit, menu: @Composable (close: () -> Unit) -> Unit) {
    var menuAt by remember { mutableStateOf<DpOffset?>(null) }
    val density = LocalDensity.current
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    val lit = over || menuAt != null
    val main = if (selected) Palette.sidebarSelectedText else Palette.text
    val quiet = if (selected) Palette.sidebarSelectedText.copy(alpha = 0.75f) else Palette.muted
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .hoverable(source)
                .background(if (selected) Palette.sidebarSelected else if (lit) Palette.hover else Color.Transparent)
                .onRightClick(s.id) { at -> menuAt = with(density) { DpOffset(at.x.toDp(), at.y.toDp()) } }
                .clickable(onClick = onOpen)
                .semantics { this.selected = selected }
                .height(42.dp)
                .padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Only what wants a look: working, or failed. A dot on every idle chat says nothing.
            Box(Modifier.size(7.dp)) { if (s.working || s.status == "error") StatusDot(working = s.working, error = s.status == "error", modifier = Modifier.size(7.dp)) }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        s.title.ifBlank { "Untitled chat" },
                        style = Type.small.copy(color = main, fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Engines.tag(s)?.let { Spacer(Modifier.width(5.dp)); Badge(it, if (selected) main else Palette.accent) }
                }
                if (detail.isNotEmpty()) Text(detail, style = Type.tiny.copy(color = quiet), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            if (lit) {
                Box(Modifier.size(24.dp).clip(RoundedCornerShape(4.dp)).clickable { menuAt = DpOffset(Dp.Infinity, 0.dp) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Chat menu", tint = quiet, modifier = Modifier.size(15.dp))
                }
            } else {
                Text(ago(s.lastActivityAt), style = Type.tiny.copy(color = if (unread && !selected) Palette.accent else quiet), maxLines = 1, modifier = Modifier.padding(end = 4.dp))
            }
        }
        menuAt?.let { at ->
            // Under the pointer for a right click; under the dots for a click on them.
            val fromDots = at.x == Dp.Infinity
            Box(if (fromDots) Modifier.align(Alignment.BottomEnd) else Modifier.align(Alignment.TopStart).offset(at.x, at.y)) {
                DropdownMenu(expanded = true, onDismissRequest = { menuAt = null }) { menu { menuAt = null } }
            }
        }
    }
}
