package me.jagajaga.persist.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

/**
 * The login, as a browser keeps it: the cookies the sign-in pages set, sent
 * back to the hosts and paths they were set for, kept across restarts in a
 * file only the user can read. The connection sends [header] for the server,
 * exactly as the phone sends what its WebView's cookie jar holds.
 */
class CookieStore(private val file: File?, private val now: () -> Long = System::currentTimeMillis) : CookieJar {
    private val cookies = mutableListOf<Cookie>()

    init {
        file?.takeIf { it.exists() }?.let { f ->
            runCatching { json.decodeFromString(ListSerializer(Stored.serializer()), f.readText()) }
                .getOrDefault(emptyList())
                .mapNotNull { it.toCookie() }
                .let(cookies::addAll)
        }
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (c in cookies) {
            this.cookies.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
            if (c.expiresAt > now()) this.cookies += c
        }
        save()
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val time = now()
        if (cookies.removeAll { it.expiresAt <= time }) save()
        return cookies.filter { it.matches(url) }
    }

    /** The Cookie header a request to [url] carries, or null when there is no login for it. */
    fun header(url: String): String? {
        val u = url.toHttpUrlOrNull() ?: return null
        return loadForRequest(u).joinToString("; ") { "${it.name}=${it.value}" }.ifEmpty { null }
    }

    @Synchronized
    fun clear() {
        cookies.clear()
        save()
    }

    @Synchronized
    fun all(): List<Cookie> = cookies.toList()

    private fun save() {
        val f = file ?: return
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, ".${f.name}.tmp")
        tmp.writeText(json.encodeToString(ListSerializer(Stored.serializer()), cookies.map(Stored::of)))
        Private.restrict(tmp)
        java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }

    @Serializable
    private data class Stored(
        val name: String,
        val value: String,
        val expiresAt: Long,
        val domain: String,
        val path: String,
        val secure: Boolean,
        val httpOnly: Boolean,
        val hostOnly: Boolean,
    ) {
        fun toCookie(): Cookie? = runCatching {
            Cookie.Builder().name(name).value(value).expiresAt(expiresAt).path(path)
                .apply { if (hostOnly) hostOnlyDomain(domain) else domain(domain) }
                .apply { if (secure) secure() }
                .apply { if (httpOnly) httpOnly() }
                .build()
        }.getOrNull()

        companion object {
            fun of(c: Cookie) = Stored(c.name, c.value, c.expiresAt, c.domain, c.path, c.secure, c.httpOnly, c.hostOnly)
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
