package me.jagajaga.persist.android

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.webkit.CookieManager
import android.widget.Toast
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import me.jagajaga.persist.Container
import me.jagajaga.persist.data.OutgoingFile
import me.jagajaga.persist.data.OutgoingImage
import me.jagajaga.persist.notify.AndroidNotices
import me.jagajaga.persist.notify.NoticeDisplay
import me.jagajaga.persist.notify.NotifyService
import me.jagajaga.persist.notify.Notifications
import me.jagajaga.persist.platform.Attach
import me.jagajaga.persist.platform.Platform
import java.io.File

/** The phone: Android's own pickers, players, notifications and WebView login. */
class AndroidPlatform(context: Context) : Platform {
    private val app: Context = context.applicationContext

    override val cacheDir: File get() = app.cacheDir
    override val desk: me.jagajaga.persist.platform.Desk? = null
    override val enterSends: Boolean = false
    override val notices: NoticeDisplay = AndroidNotices(app)

    override fun toast(text: String, long: Boolean) =
        Toast.makeText(app, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    override fun openInBrowser(url: String) =
        app.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    override fun openExternally(file: File, mime: String?) = openExternally(app, file, mime)

    override fun download(url: String, cookie: String?, name: String) {
        me.jagajaga.persist.net.SystemDownload.start(app, url, cookie, name)
    }

    /** Big photos are sampled down to what a screen can show, rather than run out of memory. */
    override fun decodeImage(file: File, maxSide: Int): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }

    override fun decodeImage(bytes: ByteArray, sample: Int): ImageBitmap? =
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { if (sample > 1) inSampleSize = sample })?.asImageBitmap()

    /** One frame near the start, read over HTTP with ranges: the video itself is not downloaded. */
    override fun videoFrame(url: String, cookie: String?): ImageBitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(url, if (cookie != null) mapOf("Cookie" to cookie) else emptyMap())
            val frame = retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val scale = minOf(1f, 900f / maxOf(frame.width, frame.height))
            (if (scale < 1f) Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt(), (frame.height * scale).toInt(), true) else frame).asImageBitmap()
        } finally {
            runCatching { retriever.release() }
        }
    }

    override fun followNotifications() = Notifications.follow(app)

    override val keepsConnection: Boolean get() = NotifyService.running

    override fun notifyExplanation(pushActive: Boolean): String =
        if (pushActive) "Delivered by Google, so they arrive with the app closed and nothing stays running."
        else "Keeps a connection open while the app is closed; Android shows a small notification for that."

    override fun logOut() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }

    @Composable
    override fun BackHandler(enabled: Boolean, onBack: () -> Unit) =
        androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)

    @Composable
    override fun LoginScreen(baseUrl: String, onLoggedIn: () -> Unit) =
        me.jagajaga.persist.ui.LoginScreen(baseUrl, onLoggedIn)

    @Composable
    override fun BoxScope.MediaPlayer(url: String, headers: Map<String, String>, name: String, active: Boolean) =
        AndroidMediaPlayer(url, headers, active)

    @Composable
    override fun PdfPages(file: File) = AndroidPdfPages(file)

    @Composable
    override fun HtmlArtifact(file: File) = OfflineHtml(file)

    @Composable
    override fun rememberAttach(dir: File, onImage: (OutgoingImage) -> Unit, onFile: (OutgoingFile) -> Unit, onError: (String) -> Unit): Attach =
        rememberAndroidAttach(dir, onImage, onFile, onError)

    @Composable
    override fun Modifier.receiveImages(dir: File, onImage: (OutgoingImage) -> Unit, onError: (String) -> Unit): Modifier =
        androidReceiveImages(dir, onImage, onError)

    /** Asked for once, the first time a notification switch goes on (Android 13 and later). */
    @Composable
    override fun rememberNotifyPermission(): ((Boolean) -> Unit) -> Unit {
        val context = LocalContext.current
        var pending by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
        val ask = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
        ) { granted -> pending?.invoke(granted); pending = null }
        return { then ->
            val needPermission = android.os.Build.VERSION.SDK_INT >= 33 &&
                androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            if (needPermission) {
                pending = then
                ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            } else {
                then(true)
            }
        }
    }

    @Composable
    override fun UpdateSection(c: Container) = AndroidUpdateSection(c)
}
