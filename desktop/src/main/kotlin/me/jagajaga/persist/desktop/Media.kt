package me.jagajaga.persist.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.jagajaga.persist.ui.Media
import me.jagajaga.persist.ui.Palette
import me.jagajaga.persist.ui.Type
import me.jagajaga.persist.ui.bytes
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.io.File

/** A PDF's pages one under the other, drawn by PDFBox at the width of the window. */
@Composable
fun PdfPagesView(file: File) {
    val doc = remember(file) { runCatching { Loader.loadPDF(file) }.getOrNull() }
    DisposableEffect(doc) { onDispose { runCatching { doc?.close() } } }
    if (doc == null) {
        Text("Can't open this PDF", style = Type.body, modifier = Modifier.padding(24.dp))
        return
    }
    val renderer = remember(doc) { PDFRenderer(doc) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.page)) {
        // Pages no wider than reads well, drawn at the screen's own pixel density.
        val pageWidth = minOf(maxWidth, 900.dp)
        val px = with(LocalDensity.current) { pageWidth.toPx() }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            items(doc.numberOfPages) { index ->
                var page by remember(index, px) { mutableStateOf<ImageBitmap?>(null) }
                LaunchedEffect(index, px) {
                    page = withContext(Dispatchers.Default) { renderPage(doc, renderer, index, px) }
                }
                page?.let { Image(it, contentDescription = "Page ${index + 1}", modifier = Modifier.widthIn(max = pageWidth).fillMaxWidth()) }
                    ?: Box(Modifier.widthIn(max = pageWidth).fillMaxWidth().padding(40.dp)) { Text("Page ${index + 1}…", style = Type.small) }
            }
        }
    }
}

private fun renderPage(doc: PDDocument, renderer: PDFRenderer, index: Int, widthPx: Float): ImageBitmap? = runCatching {
    synchronized(doc) {
        val points = doc.getPage(index).mediaBox.width.coerceAtLeast(1f)
        renderer.renderImage(index, widthPx / points, ImageType.RGB).toComposeImageBitmap()
    }
}.getOrNull()

/**
 * A video or a song. Without a player of its own the Mac app hands it to the
 * one the system uses for it (QuickTime Player, Music): fetched with the
 * login first, since that app can't sign in to the server.
 */
@Composable
fun BoxScope.ExternalPlayer(url: String, headers: Map<String, String>, name: String, cacheDir: File, open: (File) -> Unit) {
    val scope = rememberCoroutineScope()
    var progress by remember(url) { mutableStateOf<Pair<Long, Long>?>(null) }
    var error by remember(url) { mutableStateOf<String?>(null) }
    Column(
        Modifier.align(Alignment.Center).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(72.dp).background(Media.scrim, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Media.fg, modifier = Modifier.size(44.dp))
        }
        Text(name, style = Type.body.copy(color = Media.fg))
        val p = progress
        if (p != null) {
            Text(if (p.second > 0) "Fetching… ${bytes(p.first)} of ${bytes(p.second)}" else "Fetching… ${bytes(p.first)}", style = Type.small.copy(color = Media.fg))
        } else {
            Button(
                onClick = {
                    error = null
                    progress = 0L to 0L
                    scope.launch {
                        runCatching { fetch(url, headers, File(cacheDir, "media/${url.hashCode().toUInt()}-$name")) { done, total -> progress = done to total } }
                            .onSuccess { open(it) }
                            .onFailure { error = it.message ?: "Couldn't fetch it" }
                        progress = null
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Palette.button, contentColor = Palette.onButton),
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                Text("  Play in the default app")
            }
        }
        error?.let { Text(it, style = Type.small.copy(color = Media.fg)) }
    }
}

private val client by lazy { OkHttpClient() }

private suspend fun fetch(url: String, headers: Map<String, String>, target: File, onProgress: (Long, Long) -> Unit): File = withContext(Dispatchers.IO) {
    if (target.exists() && target.length() > 0) return@withContext target
    target.parentFile?.mkdirs()
    val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
    client.newCall(request).execute().use { r ->
        if (!r.isSuccessful) error("The server answered ${r.code}. If the login expired, sign in again.")
        val body = r.body ?: error("Nothing came back")
        val total = body.contentLength()
        val part = File(target.parentFile, target.name + ".part")
        part.outputStream().use { out ->
            val input = body.byteStream()
            val buf = ByteArray(64 * 1024)
            var done = 0L
            var last = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                done += n
                if (done - last > 512 * 1024) { last = done; withContext(Dispatchers.Main) { onProgress(done, total) } }
            }
        }
        part.renameTo(target)
    }
    target
}
