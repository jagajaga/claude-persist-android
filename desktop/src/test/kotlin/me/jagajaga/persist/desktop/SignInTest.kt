package me.jagajaga.persist.desktop

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sign-in against stand-ins for what sits in front of code-server: an
 * Authelia portal (one factor, then two), code-server's own password page,
 * and no login at all. Each ends with the cookie the connection then sends.
 */
class SignInTest {
    private val server = MockWebServer()
    private val cookies = CookieStore(null)

    @After
    fun stop() = server.shutdown()

    private fun base() = server.url("/code/").toString().trimEnd('/')

    /** Authelia under /authelia on the same host, guarding /code; [secondFactor] asks for a TOTP code too. */
    private fun authelia(secondFactor: Boolean) {
        var level = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!
                val session = request.getHeader("Cookie").orEmpty().contains("authelia_session=s1")
                val needed = if (secondFactor) 2 else 1
                return when {
                    path.startsWith("/code") ->
                        if (session && level >= needed) MockResponse().setBody("<html>code-server</html>")
                        // As the real one does: only a request that takes a page is sent to the portal.
                        else if ("text/html" !in request.getHeader("Accept").orEmpty()) MockResponse().setResponseCode(401)
                        else MockResponse().setResponseCode(302).setHeader("Location", "/authelia/?rd=" + base() + "/")
                    path.startsWith("/authelia/api/firstfactor") -> {
                        val body = request.body.readUtf8()
                        if ("\"username\":\"ada\"" in body && "\"password\":\"right\"" in body) {
                            level = 1
                            MockResponse().setHeader("Set-Cookie", "authelia_session=s1; Path=/; HttpOnly").setBody("""{"status":"OK"}""")
                        } else {
                            MockResponse().setResponseCode(401).setBody("""{"status":"KO","message":"Authentication failed. Check your credentials."}""")
                        }
                    }
                    path.startsWith("/authelia/api/user/info") -> MockResponse().setBody("""{"status":"OK","data":{"method":"totp","has_totp":true,"has_webauthn":false,"has_duo":false}}""")
                    path.startsWith("/authelia/api/secondfactor/totp") ->
                        if ("123456" in request.body.readUtf8() && session) { level = 2; MockResponse().setBody("""{"status":"OK"}""") }
                        else MockResponse().setResponseCode(401).setBody("""{"status":"KO","message":"Authentication failed, please retry later."}""")
                    path.startsWith("/authelia") -> MockResponse().setBody("<html>portal</html>")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    @Test
    fun `authelia with a password signs in and keeps its session for the server`() = runBlocking {
        authelia(secondFactor = false)
        val signIn = SignIn(base(), cookies)
        val first = signIn.start()
        assertTrue("$first", first is SignIn.Step.Password)
        first as SignIn.Step.Password
        assertEquals("/authelia/", first.portal.encodedPath)
        assertEquals(base() + "/", first.target)

        val wrong = signIn.password(first, "ada", "wrong", remember = true)
        assertEquals("Authentication failed. Check your credentials.", (wrong as SignIn.Step.Password).error)

        assertEquals(SignIn.Step.Done, signIn.password(first, "ada", "right", remember = true))
        assertEquals("authelia_session=s1", cookies.header(base()))
    }

    @Test
    fun `authelia asks for the one-time code when the server wants two factors`() = runBlocking {
        authelia(secondFactor = true)
        val signIn = SignIn(base(), cookies)
        val first = signIn.start() as SignIn.Step.Password
        val second = signIn.password(first, "ada", "right", remember = false)
        assertTrue("$second", second is SignIn.Step.SecondFactor)
        second as SignIn.Step.SecondFactor
        assertEquals(setOf("totp"), second.methods)
        assertEquals("Authentication failed, please retry later.", (signIn.code(second, "000000") as SignIn.Step.SecondFactor).error)
        assertEquals(SignIn.Step.Done, signIn.code(second, "123 456"))
    }

    @Test
    fun `code-server's own password page is posted as its form does`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val ok = request.getHeader("Cookie").orEmpty().contains("code-server-session=abc")
                return when {
                    request.path == "/code/login" && request.method == "POST" -> {
                        val form = request.body.readUtf8()
                        if ("password=hunter2" in form && "base=." in form) MockResponse().setResponseCode(302).setHeader("Location", "./").setHeader("Set-Cookie", "code-server-session=abc; Path=/code")
                        else MockResponse().setResponseCode(302).setHeader("Location", "./login")
                    }
                    request.path == "/code/login" -> MockResponse().setBody("""<form method="post"><input type="hidden" name="base" value="."><input name="password" type="password"></form>""")
                    ok -> MockResponse().setBody("code-server")
                    else -> MockResponse().setResponseCode(302).setHeader("Location", "/code/login")
                }
            }
        }
        val signIn = SignIn(base(), cookies)
        val page = signIn.start()
        assertTrue("$page", page is SignIn.Step.CodeServerPassword)
        page as SignIn.Step.CodeServerPassword
        assertEquals(mapOf("base" to "."), page.fields)
        assertEquals("Wrong password", (signIn.codeServer(page, "nope") as SignIn.Step.CodeServerPassword).error)
        assertEquals(SignIn.Step.Done, signIn.codeServer(page, "hunter2"))
        assertEquals("code-server-session=abc", cookies.header(base() + "/proxy/7790/ws"))
    }

    @Test
    fun `a server without a login is signed in at once`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("code-server")
        }
        assertEquals(SignIn.Step.Done, SignIn(base(), cookies).start())
    }

    @Test
    fun `an unreachable server says so instead of hanging`() = runBlocking {
        val step = SignIn("http://127.0.0.1:1", cookies).start()
        assertTrue("$step", step is SignIn.Step.Failed)
    }

    @Test
    fun `authelia portals are found under a path and at a host's root`() {
        assertEquals("https://sso.example.com/authelia/", SignIn.autheliaPortal("https://sso.example.com/authelia/?rd=https%3A%2F%2Fcode.example.com%2F".toHttpUrl()).toString())
        assertEquals("https://auth.example.com/", SignIn.autheliaPortal("https://auth.example.com/?rd=https%3A%2F%2Fcode.example.com%2F&rm=GET".toHttpUrl()).toString())
        assertNull(SignIn.autheliaPortal("https://code.example.com/login".toHttpUrl()))
        assertNotNull(SignIn.autheliaPortal("https://example.com/authelia/api/state".toHttpUrl()))
    }
}
