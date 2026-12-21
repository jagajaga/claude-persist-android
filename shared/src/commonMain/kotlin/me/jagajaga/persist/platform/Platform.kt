package me.jagajaga.persist.platform

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import me.jagajaga.persist.Container
import me.jagajaga.persist.data.OutgoingFile
import me.jagajaga.persist.data.OutgoingImage
import me.jagajaga.persist.notify.NoticeDisplay
import java.io.File

/**
 * What the app needs from the system it runs on, and nothing else: the
 * screens, the connection and the store are the same on a phone and on a
 * Mac, and reach the system only through here.
 */
interface Platform {
    /** Throwaway copies: files fetched for viewing, updates being installed. */
    val cacheDir: File

    /** What a window on a desktop adds; null on a phone, which keeps one screen at a time. */
    val desk: Desk?

    /** Enter sends a message, at a real keyboard; on a phone it starts a new line. */
    val enterSends: Boolean

    /** Posts and takes down the system's notifications. */
    val notices: NoticeDisplay

    /** A short message that goes away by itself; a [long] one stays a little longer. */
    fun toast(text: String, long: Boolean = false)

    /** A web page, in the system's browser. */
    fun openInBrowser(url: String)

    /** A file the app can't show itself, handed to one that can. */
    fun openExternally(file: File, mime: String? = null)

    /** Save a file into the system's Downloads, in the background. */
    fun download(url: String, cookie: String?, name: String)

    /** A picture from a file, sampled down by halves until neither side is over [maxSide]. */
    fun decodeImage(file: File, maxSide: Int): ImageBitmap?

    /** A picture from its bytes, every [sample]th pixel each way (1 for all of it). */
    fun decodeImage(bytes: ByteArray, sample: Int = 1): ImageBitmap?

    /** One frame near the start of a video, without downloading it; null where that can't be done. */
    fun videoFrame(url: String, cookie: String?): ImageBitmap?

    /** Run or stop whatever brings notifications while the app is closed, as the settings now say. */
    fun followNotifications()

    /** Something besides the screen needs the connection open (the phone's background service). */
    val keepsConnection: Boolean

    /** How notifications reach you here, under the switches in Settings. */
    fun notifyExplanation(pushActive: Boolean): String

    /** Forget the login, everywhere the platform keeps it. */
    fun logOut()

    /** Back (the phone's back gesture; Escape on a desktop) while [enabled], instead of leaving the screen. */
    @Composable
    fun BackHandler(enabled: Boolean, onBack: () -> Unit)

    /** Sign in to the server, ending with the login the connection then sends. */
    @Composable
    fun LoginScreen(baseUrl: String, onLoggedIn: () -> Unit)

    /** A video, streamed from [url] with [headers], playing while [active]. */
    @Composable
    fun BoxScope.MediaPlayer(url: String, headers: Map<String, String>, name: String, active: Boolean)

    /** A PDF's pages, one under the other. */
    @Composable
    fun PdfPages(file: File)

    @Composable
    fun HtmlArtifact(file: File) {
        androidx.compose.runtime.LaunchedEffect(file) { openExternally(file, "text/html") }
    }

    /** The composer's "Photo" and "File": pick, copy into [dir], and hand each over. */
    @Composable
    fun rememberAttach(dir: File, onImage: (OutgoingImage) -> Unit, onFile: (OutgoingFile) -> Unit, onError: (String) -> Unit): Attach

    /** Pictures pasted or dropped from the keyboard into the composer's text field. */
    @Composable
    fun Modifier.receiveImages(dir: File, onImage: (OutgoingImage) -> Unit, onError: (String) -> Unit): Modifier

    /** Ask the system to let the app notify, if it must; [then] gets whether it may. */
    @Composable
    fun rememberNotifyPermission(): (then: (Boolean) -> Unit) -> Unit

    /** The app's version, and how a newer one is installed here. */
    @Composable
    fun UpdateSection(c: Container)
}

/** The parts of a desktop window the app draws around: it has no title bar of its own. */
interface Desk {
    /** Left of this, along the top edge, the window's own buttons may sit (the Mac's traffic lights). */
    val buttonsInset: androidx.compose.ui.unit.Dp

    /** Dragging here moves the window; a double click zooms it, as a title bar does. */
    @Composable
    fun Modifier.movesWindow(): Modifier

    /** The pointer that says an edge can be dragged sideways. */
    fun Modifier.resizePointer(): Modifier

    /** How a window over the app is shown: as wide as it asks to be, the app behind it only slightly dimmed. */
    val dialog: androidx.compose.ui.window.DialogProperties

    /** The bar that shows where you are in something long, and is dragged. */
    @Composable
    fun BoxScope.Scrollbar(state: androidx.compose.foundation.lazy.LazyListState)

    @Composable
    fun BoxScope.Scrollbar(state: androidx.compose.foundation.ScrollState)

    /** A line for the foot of the sidebar when a newer version can be installed. */
    @Composable
    fun UpdateNotice()
}

/** Opens the system's pickers; what was picked comes back through [Platform.rememberAttach]'s callbacks. */
interface Attach {
    fun pickPhotos()
    fun pickFiles()
}

/** The app's long-lived parts, for every screen. */
val LocalContainer = staticCompositionLocalOf<Container> { error("no Container provided") }

/** Back while [enabled], through whatever the platform calls back. */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) = LocalContainer.current.platform.BackHandler(enabled, onBack)
