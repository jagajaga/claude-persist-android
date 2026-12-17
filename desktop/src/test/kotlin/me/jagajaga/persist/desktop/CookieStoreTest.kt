package me.jagajaga.persist.desktop

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class CookieStoreTest {
    private val dir = Files.createTempDirectory("cookies").toFile()
    private val url = "https://code.example.com/".toHttpUrl()

    private fun cookie(name: String, value: String, domain: String = "example.com", path: String = "/", expires: Long = Long.MAX_VALUE) =
        Cookie.Builder().name(name).value(value).domain(domain).path(path).expiresAt(expires).secure().httpOnly().build()

    @Test
    fun `a login survives a restart and is readable by the user alone`() {
        val file = dir.resolve("cookies.json")
        CookieStore(file).saveFromResponse(url, listOf(cookie("authelia_session", "s1")))
        assertEquals("authelia_session=s1", CookieStore(file).header("https://code.example.com"))
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
    }

    @Test
    fun `a cookie goes only where it was set for`() {
        val store = CookieStore(null)
        store.saveFromResponse(url, listOf(cookie("a", "1", path = "/code")))
        assertNull(store.header("https://code.example.com/other"))
        assertEquals("a=1", store.header("https://code.example.com/code/proxy/7790/ws"))
        assertNull(store.header("https://elsewhere.invalid/code"))
        assertNull(store.header("http://code.example.com/code")) // secure: never over plain http
    }

    @Test
    fun `a newer cookie replaces the old, an expired one is dropped, log out forgets all`() {
        var now = 1_000L
        val store = CookieStore(null) { now }
        store.saveFromResponse(url, listOf(cookie("s", "old", expires = 5_000)))
        store.saveFromResponse(url, listOf(cookie("s", "new", expires = 5_000), cookie("t", "x", expires = 2_000)))
        assertEquals("s=new; t=x", store.header(url.toString()))
        now = 3_000
        assertEquals("s=new", store.header(url.toString()))
        store.clear()
        assertNull(store.header(url.toString()))
    }
}
