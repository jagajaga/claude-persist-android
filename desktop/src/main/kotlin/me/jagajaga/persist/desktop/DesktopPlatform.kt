package me.jagajaga.persist.desktop

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.jagajaga.persist.Container
import me.jagajaga.persist.data.OutgoingFile
import me.jagajaga.persist.data.OutgoingImage
import me.jagajaga.persist.notify.NoticeDisplay
import me.jagajaga.persist.platform.Attach
import me.jagajaga.persist.platform.Platform
import me.jagajaga.persist.ui.Type
import okhttp3.OkHttpClient
import okhttp3.Request
import java.awt.Desktop
import java.io.File
import java.net.URI

/** The Mac (or any desktop): Finder's dialogs, the default apps, Notification Centre, the app's own sign-in. */
class DesktopPlatform(
    private val paths: DesktopPaths,
    private val cookies: CookieStore,
    override val notices: NoticeDisplay = if (paths.isMac) MacNotices() else LogNotices(),
) : Platform {
    override val cacheDir: File get() = paths.cache.also { it.mkdirs() }
    override val twoPane: Boolean = true
    override val enterSends: Boolean = true

    override fun toast(text: String, long: Boolean) = Toasts.show(text, long)

    override fun openInBrowser(url: String) {
        runCatching { Desktop.getDesktop().browse(URI(url)) }
            .recoverCatching { if (paths.isMac) ProcessBuilder("open", url).start() else throw it }
            .onFailure { toast("Couldn't open $url", long = true) }
    }

    override fun openExternally(file: File, mime: String?) {
        runCatching { Desktop.getDesktop().open(file) }
            .recoverCatching { if (paths.isMac) ProcessBuilder("open", file.path).start() else throw it }
            .onFailure { toast("No app here opens ${file.name}", long = true) }
    }

    /** Into ~/Downloads, under a name not yet taken there, then shown in Finder. */
    override fun download(url: String, cookie: String?, name: String) {
        Thread {
            runCatching {
                val dir = paths.downloads.also { it.mkdirs() }
                val target = Downloads.freeName(dir, name)
                val request = Request.Builder().url(url).apply { if (cookie != null) header("Cookie", cookie) }.build()
                http.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) error("the server answered ${r.code}")
                    r.body!!.byteStream().use { input -> target.outputStream().use { input.copyTo(it) } }
                }
                target
            }.onSuccess { f ->
                toast("Saved ${f.name} to Downloads")
                if (paths.isMac) runCatching { ProcessBuilder("open", "-R", f.path).start() }
            }.onFailure { toast("Couldn't download $name: ${it.message}", long = true) }
        }.apply { isDaemon = true }.start()
    }

    override fun decodeImage(file: File, maxSide: Int): ImageBitmap? = runCatching { Images.decode(file.readBytes(), maxSide) }.getOrNull()

    override fun decodeImage(bytes: ByteArray, sample: Int): ImageBitmap? = Images.decodeSampled(bytes, sample)

    /** No video decoder on the desktop: the preview shows the file's name instead of a frame. */
    override fun videoFrame(url: String, cookie: String?): ImageBitmap? = null

    /** The app stays connected while it runs; there is nothing else to start. */
    override fun followNotifications() = Unit

    override val keepsConnection: Boolean get() = true

    override fun notifyExplanation(pushActive: Boolean): String =
        "Shown in Notification Centre while the app is running, its window open or closed. Quit it (Cmd+Q) and they stop."

    override fun logOut() = cookies.clear()

    @Composable
    override fun BackHandler(enabled: Boolean, onBack: () -> Unit) = BackDispatch.Register(enabled, onBack)

    @Composable
    override fun LoginScreen(baseUrl: String, onLoggedIn: () -> Unit) = DesktopLoginScreen(baseUrl, cookies, onLoggedIn)

    @Composable
    override fun BoxScope.MediaPlayer(url: String, headers: Map<String, String>, name: String, active: Boolean) =
        ExternalPlayer(url, headers, name, cacheDir) { openExternally(it) }

    @Composable
    override fun PdfPages(file: File) = PdfPagesView(file)

    @Composable
    override fun rememberAttach(dir: File, onImage: (OutgoingImage) -> Unit, onFile: (OutgoingFile) -> Unit, onError: (String) -> Unit): Attach {
        val scope = rememberCoroutineScope()
        return remember(dir) {
            object : Attach {
                override fun pickPhotos() {
                    val picked = Attachments.pick("Attach photos", imagesOnly = true)
                    scope.launch {
                        for (f in picked) {
                            withContext(Dispatchers.IO) { Attachments.imageFile(f, dir) }?.let(onImage) ?: onError("Couldn't read ${f.name}")
                        }
                    }
                }

                override fun pickFiles() {
                    val picked = Attachments.pick("Attach files", imagesOnly = false)
                    scope.launch {
                        for (f in picked) {
                            withContext(Dispatchers.IO) { Attachments.copyFile(f, dir) }
                                .onSuccess(onFile).onFailure { onError(it.message ?: "Couldn't read ${f.name}") }
                        }
                    }
                }
            }
        }
    }

    /** Cmd+V with a picture on the clipboard attaches it; with text, the field pastes as usual. */
    @Composable
    override fun Modifier.receiveImages(dir: File, onImage: (OutgoingImage) -> Unit, onError: (String) -> Unit): Modifier {
        val scope = rememberCoroutineScope()
        return onPreviewKeyEvent { event ->
            if (!Attachments.isPaste(event)) return@onPreviewKeyEvent false
            val png = Attachments.clipboardImage() ?: return@onPreviewKeyEvent false
            scope.launch {
                withContext(Dispatchers.IO) { Attachments.image(png, "pasted.png", "image/png", dir) }?.let(onImage)
                    ?: onError("Couldn't read that image")
            }
            true
        }
    }

    /** macOS asks the user itself the first time a notification is shown. */
    @Composable
    override fun rememberNotifyPermission(): ((Boolean) -> Unit) -> Unit = remember { { then -> then(true) } }

    @Composable
    override fun UpdateSection(c: Container) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("App version ${appVersion()}", style = Type.small)
            Text("New Mac versions come as a .dmg; open it and drag the app over the old one.", style = Type.tiny)
        }
    }

    companion object {
        private val http by lazy { OkHttpClient() }

        /** Set by the packaged app's launcher; "dev" when run from Gradle. */
        fun appVersion(): String = System.getProperty("jpackage.app-version") ?: "dev"
    }
}

object Downloads {
    /** [name] in [dir], or "name (2).ext", "name (3).ext"… if taken. */
    fun freeName(dir: File, name: String): File {
        val safe = name.replace('/', '_').ifBlank { "download" }
        var f = File(dir, safe)
        var n = 2
        val base = safe.substringBeforeLast('.', safe)
        val ext = safe.substringAfterLast('.', "").let { if (it.isEmpty() || it == safe) "" else ".$it" }
        while (f.exists()) f = File(dir, "$base ($n)$ext").also { n++ }
        return f
    }
}
