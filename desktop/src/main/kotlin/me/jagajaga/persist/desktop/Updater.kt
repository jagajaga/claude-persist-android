package me.jagajaga.persist.desktop

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Where an update stands, for whatever shows it. */
sealed interface UpdateState {
    /** Nothing to install; [note] is the answer to a check you asked for ("You have the newest version"). */
    data class Idle(val note: String? = null) : UpdateState

    /** A check you asked for is under way. */
    data object Checking : UpdateState

    /** [version] can be installed, a download of [size] bytes; with an [obstacle], only by hand, and that says why. */
    data class Available(val version: String, val size: Long, val obstacle: String? = null) : UpdateState

    data class Downloading(val version: String, val done: Long, val total: Long) : UpdateState

    /** Downloaded; being unpacked and checked. */
    data class Installing(val version: String) : UpdateState

    /** In place as soon as the app closes, which it is about to do. */
    data class Ready(val version: String) : UpdateState

    /** [version] was not installed, and the app is as it was. [Updater.install] tries again. */
    data class Failed(val message: String, val version: String?) : UpdateState
}

/** Finds newer Mac versions on GitHub and, when asked, installs one and restarts into it. */
class Updater(
    private val scope: CoroutineScope,
    private val install: MacInstall,
    private val current: MacVersion?,
    private val downloads: File,
    /** Fetch a file to disk, carrying on where a broken download stopped, and telling how far it is. */
    private val fetch: suspend (String, File, (Long, Long) -> Unit) -> Unit,
    /** Another list to read, for trying an update out. It can offer anything, but only a build signed by us is ever installed. */
    private val releases: String? = null,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var found: MacRelease? = null
    private val busy = Mutex()

    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Say how the last update went, then look for a new one now and then for as long as the app runs. */
    fun start(first: kotlin.time.Duration = 15.seconds, every: kotlin.time.Duration = 6.hours, again: kotlin.time.Duration = 10.minutes) {
        install.lastResult()?.let { result ->
            _state.value = result.fold({ UpdateState.Idle("Updated to version $it") }, { UpdateState.Failed(it.message.orEmpty(), null) })
        }
        // A development run has no version to compare.
        if (current == null) return
        scope.launch {
            delay(first)
            while (true) {
                // A Mac just woken is often not online yet: after a failed look, the next is soon.
                delay(if (look(asked = false)) every else again)
            }
        }
    }

    /** Look now, and say what came of it. */
    fun check() {
        scope.launch { look(asked = true) }
    }

    /** False when the list couldn't be had. */
    private suspend fun look(asked: Boolean): Boolean {
        if (!busy.tryLock()) return true // already looking, or installing
        val before = _state.value
        try {
            if (asked) _state.value = UpdateState.Checking
            val newest = withContext(Dispatchers.IO) { Releases.newest(get(releases ?: Releases.URL)) }
            if (newest != null && (current == null || newest.version > current)) {
                found = newest
                _state.value = available(newest)
            } else {
                found = null
                _state.value = if (asked) UpdateState.Idle("You have the newest version") else if (before is UpdateState.Available) UpdateState.Idle() else before
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Looking by itself, it keeps quiet: no network is no news.
            _state.value = if (asked) UpdateState.Idle("Couldn't check for updates. Try again in a moment.") else before
            return false
        } finally {
            busy.unlock()
        }
    }

    private fun available(release: MacRelease) = UpdateState.Available(release.version.toString(), release.size, install.obstacle())

    /** The page to get the found version from by hand. */
    val page: String get() = found?.page ?: Releases.PAGE

    /** Download the found version, check it, then call [quit]: the app closes, is replaced, and opens again. */
    fun install(quit: () -> Unit) {
        val release = found ?: return check()
        val version = release.version.toString()
        scope.launch(Dispatchers.IO) {
            if (!busy.tryLock()) return@launch
            val dmg = File(downloads, "Claude-Persist-$version.dmg")
            try {
                install.obstacle()?.let { throw UpdateRefused(it) }
                _state.value = UpdateState.Downloading(version, 0, release.size)
                downloads.mkdirs()
                fetch(resolve(release.url), dmg) { done, _ ->
                    if (done > release.size) throw UpdateRefused("The download is bigger than it should be, so it was not installed.")
                    _state.value = UpdateState.Downloading(version, done, release.size)
                }
                if (dmg.length() != release.size) throw UpdateRefused("The download is incomplete, so it was not installed.")
                _state.value = UpdateState.Installing(version)
                val prepared = install.prepare(dmg, release.version)
                try {
                    install.swapWhenClosed(prepared, release.version)
                } catch (e: Exception) {
                    install.discard(prepared)
                    throw e
                }
                _state.value = UpdateState.Ready(version)
                quit()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = UpdateState.Failed(
                    if (e is UpdateRefused) e.message.orEmpty() else "The update couldn't be downloaded: ${e.message}",
                    version,
                )
                // A refused download must not be carried on with; one cut off by the network can be.
                if (e is UpdateRefused) File(dmg.path + ".part").delete()
            } finally {
                dmg.delete()
                // Once ready, the app is closing: a second install must not start over it.
                if (_state.value !is UpdateState.Ready) busy.unlock()
            }
        }
    }

    /** The list, wherever it is now: GitHub answers for a renamed repository with a redirect. */
    private fun get(url: String): String {
        var at = url.toHttpUrl()
        repeat(5) {
            secure(at)
            at = http.newCall(request(at.toString()).header("Accept", "application/vnd.github+json").build()).execute().use { r ->
                if (r.isSuccessful) return r.body?.string().orEmpty()
                moved(r) ?: throw IOException("${r.request.url.host} answered ${r.code}")
            }
        }
        throw IOException("too many redirects")
    }

    /** Where the file really is: GitHub redirects a download to its storage. */
    private fun resolve(url: String): String {
        var at = url.toHttpUrl()
        repeat(5) {
            secure(at)
            at = http.newCall(request(at.toString()).head().build()).execute().use(::moved) ?: return at.toString()
        }
        throw IOException("too many redirects")
    }

    /** Where [r] points on to; null when it is not a redirect. */
    private fun moved(r: Response): HttpUrl? =
        if (r.code in 300..399) r.header("Location")?.let(r.request.url::resolve) ?: throw IOException("bad redirect") else null

    /** Plain http only where the trial list is, never from GitHub's. */
    private fun secure(at: HttpUrl) {
        if (!at.isHttps && releases == null) throw UpdateRefused("The download isn't over a secure connection, so it was not started.")
    }

    private fun request(url: String) = Request.Builder().url(url).header("User-Agent", "Claude-Persist-Mac/${current ?: "dev"}")
}
