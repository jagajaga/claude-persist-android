package me.jagajaga.persist.ui.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.jagajaga.persist.Container
import me.jagajaga.persist.ui.Media
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.TextFileViewer
import me.jagajaga.persist.ui.Type
import me.jagajaga.persist.ui.bytes
import java.io.File

/**
 * A server file, shown in the app: images to pinch and pan, video and audio
 * streamed and seekable, PDFs page by page, text as text. Anything else is
 * fetched and offered to whichever app on the phone opens it.
 */
@Composable
fun ViewerScreen(c: Container, path: String, line: Int? = null, onClose: () -> Unit) {
    // Opened from a chat's preview: swipe through every picture and video in it.
    val gallery = Gallery.items
    val at = gallery.indexOf(path)
    if (at >= 0 && gallery.size > 1) {
        GalleryViewer(c, gallery, at, onClose)
        return
    }
    when (Links.kind(path.substringBefore('?'))) {
        // Source and markdown: coloured as VS Code colours them, markdown rendered.
        FileKind.Text -> SourceViewer(c, path, line, onClose)
        FileKind.Video, FileKind.Audio -> Frame(path, onClose, dark = true) { MediaPlayer(c, path, active = true) }
        FileKind.Image -> Frame(path, onClose, dark = true) { Fetched(c, path) { ZoomableImage(it) {} } }
        FileKind.Pdf -> Frame(path, onClose) { Fetched(c, path) { PdfPages(it) } }
        FileKind.Other -> Frame(path, onClose) { Fetched(c, path) { OpenWith(it) } }
    }
}

/** Swipe through a chat's pictures and videos, as the panel's lightbox does. */
@Composable
private fun GalleryViewer(c: Container, items: List<String>, start: Int, onClose: () -> Unit) {
    val pager = rememberPagerState(initialPage = start) { items.size }
    // A zoomed picture pans under the finger; only at 1x does a swipe change picture.
    var zoomed by remember { mutableStateOf(false) }
    val current = items[pager.currentPage]
    Frame(current, onClose, dark = true, title = "${current.substringBefore('?').substringAfterLast('/')}  ·  ${pager.currentPage + 1}/${items.size}") {
        HorizontalPager(state = pager, userScrollEnabled = !zoomed, key = { items[it] }, beyondViewportPageCount = 1) { page ->
            val item = items[page]
            Box(Modifier.fillMaxSize()) {
                if (Links.kind(item.substringBefore('?')) == FileKind.Video) {
                    MediaPlayer(c, item, active = page == pager.currentPage)
                } else {
                    Fetched(c, item) { file -> ZoomableImage(file) { if (page == pager.currentPage) zoomed = it } }
                }
            }
        }
    }
}

@Composable
private fun Frame(path: String, onClose: () -> Unit, dark: Boolean = false, title: String? = null, content: @Composable BoxScope.() -> Unit) {
    val fg = if (dark) Media.fg else Palette.text
    Column(Modifier.fillMaxSize().background(if (dark) Media.bg else Palette.surface)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = fg) }
            Text(title ?: path.substringBefore('?').substringAfterLast('/'), style = Type.title.copy(color = fg), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            // Save it to the phone's Downloads.
            val c = me.jagajaga.persist.platform.LocalContainer.current
            IconButton(onClick = {
                val web = path.startsWith("http://") || path.startsWith("https://")
                val url = if (web) path else c.settings.fileUrl(path)
                val name = path.substringBefore('?').substringAfterLast('/')
                runCatching { c.platform.download(url, if (web && !c.settings.isOurs(path)) null else c.downloads.cookieHeader(), name) }
                    .onSuccess { c.platform.toast("Downloading $name") }
            }) { Icon(androidx.compose.material.icons.Icons.Filled.Download, contentDescription = "Download", tint = fg) }
        }
        Box(Modifier.fillMaxSize()) { content() }
    }
}

/** Download first (resuming if the link drops), then show. */
@Composable
private fun BoxScope.Fetched(c: Container, path: String, show: @Composable BoxScope.(File) -> Unit) {
    var file by remember(path) { mutableStateOf<File?>(null) }
    var progress by remember(path) { mutableStateOf(0L to 0L) }
    var error by remember(path) { mutableStateOf<String?>(null) }
    var attempt by remember(path) { mutableStateOf(0) }
    LaunchedEffect(path, attempt) {
        error = null
        val web = path.startsWith("http://") || path.startsWith("https://")
        val url = if (web) path else c.settings.fileUrl(path)
        val target = File(c.platform.cacheDir, "viewer/${path.hashCode().toUInt()}-${path.substringBefore('?').substringAfterLast('/')}")
        // Our own server gets the login; another site never sees it.
        runCatching { c.downloads.download(url, target, withLogin = !web || c.settings.isOurs(path)) { done, total -> progress = done to total } }
            .onSuccess { file = it }
            .onFailure { error = it.message ?: "Couldn't open it" }
    }
    val f = file
    when {
        f != null -> show(f)
        error != null -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(error!!, style = Type.body.copy(color = Palette.error))
            Button(onClick = { attempt++ }, colors = ButtonDefaults.buttonColors(containerColor = Palette.button, contentColor = Palette.onButton)) { Text("Try again") }
        }
        else -> Text(
            if (progress.second > 0) "Loading… ${bytes(progress.first)} of ${bytes(progress.second)}" else "Loading…",
            style = Type.small.copy(color = Palette.faint),
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

@Composable
private fun BoxScope.ZoomableImage(file: File, onZoomed: (Boolean) -> Unit) {
    val platform = me.jagajaga.persist.platform.LocalContainer.current.platform
    val bitmap = remember(file) { platform.decodeImage(file, 4096) }
    if (bitmap == null) {
        Text("Can't show this image", style = Type.body.copy(color = Media.fg), modifier = Modifier.align(Alignment.Center))
        return
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(scale > 1f) { onZoomed(scale > 1f) }
    Image(
        bitmap,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            // Double-tap: 2.5x and back, as in the panel's lightbox.
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                })
            }
            // Pinch always zooms; one finger pans only when zoomed in, and is
            // otherwise left alone so the gallery can swipe to the next picture.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers > 1 || scale > 1f) {
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 8f)
                            offset = if (scale == 1f) Offset.Zero else offset + event.calculatePan()
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
    )
}

/** Streamed straight from the server with Range requests: starts at once and seeks. */
@Composable
private fun BoxScope.MediaPlayer(c: Container, path: String, active: Boolean) {
    val web = path.startsWith("http://") || path.startsWith("https://")
    val url = if (web) path else c.settings.fileUrl(path)
    val headers = if (!web || c.settings.isOurs(path)) mapOf("Cookie" to c.downloads.cookieHeader()) else emptyMap()
    with(c.platform) { MediaPlayer(url, headers, path.substringBefore('?').substringAfterLast('/'), active) }
}

@Composable
private fun PdfPages(file: File) = me.jagajaga.persist.platform.LocalContainer.current.platform.PdfPages(file)

/** Something the app can't show itself: hand it to one that can. */
@Composable
private fun BoxScope.OpenWith(file: File) {
    val platform = me.jagajaga.persist.platform.LocalContainer.current.platform
    Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${file.name.substringAfter('-')} · ${bytes(file.length())}", style = Type.body)
        Button(onClick = { platform.openExternally(file) }, colors = ButtonDefaults.buttonColors(containerColor = Palette.button, contentColor = Palette.onButton)) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
            Text("  Open with…")
        }
    }
}

