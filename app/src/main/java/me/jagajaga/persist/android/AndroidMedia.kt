package me.jagajaga.persist.android

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.webkit.MimeTypeMap
import android.widget.VideoView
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.jagajaga.persist.ui.Media
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.Type
import java.io.File


/** Streamed straight from the server with Range requests: starts at once and seeks. */
@Composable
internal fun BoxScope.AndroidMediaPlayer(url: String, headers: Map<String, String>, active: Boolean) {
    val path = url
    var error by remember(path) { mutableStateOf<String?>(null) }
    var view by remember { mutableStateOf<VideoView?>(null) }
    var ready by remember(path) { mutableStateOf(false) }
    var playing by remember(path) { mutableStateOf(false) }
    var position by remember(path) { mutableStateOf(0) }
    var duration by remember(path) { mutableStateOf(0) }
    var dragging by remember(path) { mutableStateOf<Float?>(null) }
    var controls by remember(path) { mutableStateOf(true) }
    DisposableEffect(path) { onDispose { view?.stopPlayback() } }
    // Plays only while it is the page in view: a neighbour being laid out must not start talking.
    LaunchedEffect(active, ready) {
        val v = view ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        if (active) { v.start(); playing = true } else { v.pause(); playing = false }
    }
    LaunchedEffect(path) {
        while (true) {
            view?.let { v -> if (ready && dragging == null) { position = v.currentPosition; playing = v.isPlaying } }
            kotlinx.coroutines.delay(250)
        }
    }
    AndroidView(
        factory = { ctx ->
            VideoView(ctx).apply {
                setOnPreparedListener { mp ->
                    duration = mp.duration
                    ready = true
                }
                setOnCompletionListener { playing = false; controls = true }
                setOnErrorListener { _, what, extra ->
                    error = "Can't play this ($what/$extra). If the login expired, log in again."
                    true
                }
                setVideoURI(Uri.parse(url), headers)
                view = this
            }
        },
        modifier = Modifier.fillMaxWidth().align(Alignment.Center).clickable { controls = !controls },
    )
    if (controls && ready) {
        // The panel's player: play/pause, a bar to pick any moment, the time.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Media.scrim).padding(horizontal = 12.dp, vertical = 6.dp)) {
            androidx.compose.material3.Slider(
                value = dragging ?: position.toFloat(),
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { view?.seekTo(it.toInt()); position = it.toInt() }
                    dragging = null
                },
                valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Media.fg, activeTrackColor = Media.fg),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    view?.let { v -> if (v.isPlaying) { v.pause(); playing = false } else { v.start(); playing = true } }
                }) {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play",
                        tint = Media.fg,
                    )
                }
                Text("${mmss((dragging ?: position.toFloat()).toInt())} / ${mmss(duration)}", style = Type.small.copy(color = Media.fg))
            }
        }
    }
    error?.let { Text(it, style = Type.small.copy(color = Media.fg), modifier = Modifier.align(Alignment.TopCenter).padding(16.dp)) }
}

private fun mmss(ms: Int): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
internal fun AndroidPdfPages(file: File) {
    val renderer = remember(file) { runCatching { PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)) }.getOrNull() }
    DisposableEffect(renderer) { onDispose { renderer?.close() } }
    if (renderer == null) {
        Text("Can't open this PDF", style = Type.body, modifier = Modifier.padding(24.dp))
        return
    }
    val width = LocalContext.current.resources.displayMetrics.widthPixels
    LazyColumn(Modifier.fillMaxSize().background(Palette.page), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(renderer.pageCount) { index ->
            var page by remember(index) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(index) {
                page = withContext(Dispatchers.Default) {
                    synchronized(renderer) {
                        val p = renderer.openPage(index)
                        try {
                            val bitmap = Bitmap.createBitmap(width, (width.toFloat() * p.height / p.width).toInt(), Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(Media.paper.toArgb())
                            p.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmap
                        } finally {
                            p.close()
                        }
                    }
                }
            }
            page?.let { Image(it.asImageBitmap(), contentDescription = "Page ${index + 1}", modifier = Modifier.fillMaxWidth()) }
                ?: Box(Modifier.fillMaxWidth().padding(40.dp)) { Text("Page ${index + 1}…", style = Type.small) }
        }
    }
}

fun openExternally(context: android.content.Context, file: File, type: String? = null) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val mime = type ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(Intent.createChooser(intent, "Open with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
