package me.jagajaga.persist.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Signing in to code-server without a WebView.
 *
 * The phone shows the login page itself and keeps whatever cookie it ends
 * with. Here the same pages are spoken to directly: the server is opened,
 * and wherever it sends you decides what is asked --
 *  - an Authelia portal in front of it: username and password through
 *    Authelia's own API, then a one-time code (or a Duo push) if it wants a
 *    second factor;
 *  - code-server's own password page: the password, posted as its form does;
 *  - neither: no login needed.
 * Each answer's cookies land in [cookies]; done is when the server itself
 * answers, not a login page.
 */
class SignIn(
    private val baseUrl: String,
    private val cookies: CookieStore,
    client: OkHttpClient = OkHttpClient(),
) {
    private val http = client.newBuilder()
        .cookieJar(cookies)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS) // a Duo push waits for the phone
        .build()

    /** What the sign-in needs next. */
    sealed interface Step {
        /** Signed in: the server answers. */
        data object Done : Step

        /** Authelia's username and password. */
        data class Password(val portal: HttpUrl, val target: String, val error: String? = null) : Step

        /** Authelia's second factor; [methods] are those the account has ("totp", "webauthn", "mobile_push"). */
        data class SecondFactor(val portal: HttpUrl, val target: String, val methods: Set<String>, val preferred: String?, val error: String? = null) : Step

        /** code-server's own password page. */
        data class CodeServerPassword(val login: HttpUrl, val fields: Map<String, String>, val error: String? = null) : Step

        /** Not a page this knows; [message] says what happened. */
        data class Failed(val message: String) : Step
    }

    /** Open the server and see where it sends you. */
    suspend fun start(): Step = io { open() }

    suspend fun password(step: Step.Password, username: String, password: String, remember: Boolean): Step = io {
        val body = buildJsonObject {
            put("username", username)
            put("password", password)
            put("keepMeLoggedIn", remember)
            put("targetURL", step.target)
            put("requestMethod", "GET")
        }
        val answer = postJson(step.portal.resolveApi("firstfactor"), body)
        if (!answer.ok) return@io step.copy(error = answer.message ?: "Couldn't sign in")
        afterFactor(step.portal, step.target)
    }

    suspend fun code(step: Step.SecondFactor, code: String): Step = io {
        val answer = postJson(step.portal.resolveApi("secondfactor/totp"), buildJsonObject {
            put("token", code.filter(Char::isDigit))
            put("targetURL", step.target)
        })
        if (!answer.ok) return@io step.copy(error = answer.message ?: "That code didn't work")
        afterFactor(step.portal, step.target)
    }

    suspend fun push(step: Step.SecondFactor): Step = io {
        val answer = postJson(step.portal.resolveApi("secondfactor/duo"), buildJsonObject { put("targetURL", step.target) })
        if (!answer.ok) return@io step.copy(error = answer.message ?: "The push was not approved")
        afterFactor(step.portal, step.target)
    }

    suspend fun codeServer(step: Step.CodeServerPassword, password: String): Step = io {
        val form = FormBody.Builder().apply {
            step.fields.forEach { (k, v) -> if (k != "password") add(k, v) }
            add("password", password)
        }.build()
        http.newCall(Request.Builder().url(step.login).post(form).build()).execute().use { it.body?.close() }
        when (val next = open()) {
            is Step.CodeServerPassword -> next.copy(error = "Wrong password")
            else -> next
        }
    }

    /** A factor was accepted: open the server again; it may still want the second one. */
    private fun afterFactor(portal: HttpUrl, target: String): Step = when (val next = open()) {
        is Step.Password -> secondFactor(portal, target)
        else -> next
    }

    private fun secondFactor(portal: HttpUrl, target: String): Step {
        val info = getJson(portal.resolveApi("user/info"))?.get("data") as? JsonObject
        fun has(key: String) = (info?.get(key) as? JsonPrimitive)?.booleanOrNull == true
        val methods = buildSet {
            if (has("has_totp")) add("totp")
            if (has("has_webauthn")) add("webauthn")
            if (has("has_duo")) add("mobile_push")
        }
        val preferred = (info?.get("method") as? JsonPrimitive)?.content
        return Step.SecondFactor(portal, target, methods.ifEmpty { setOf("totp") }, preferred)
    }

    /** Follow the server's redirects by hand, so each hop's cookies are kept and its pages recognised. */
    private fun open(): Step {
        val start = baseUrl.toHttpUrlOrNull() ?: return Step.Failed("$baseUrl is not an address")
        var url = start
        repeat(MAX_HOPS) {
            val response = try {
                // Authelia sends only something that takes a page to its portal; anything else gets a bare 401.
                http.newCall(Request.Builder().url(url).header("Accept", "text/html,*/*;q=0.8").get().build()).execute()
            } catch (e: IOException) {
                return Step.Failed("Couldn't reach ${url.host}: ${e.message}")
            }
            val code = response.code
            val location = response.header("Location")
            val body = if (code == 200 && url.encodedPath.endsWith("/login")) response.body?.string().orEmpty() else ""
            response.close()
            if (code in 300..399 && location != null) {
                url = url.resolve(location) ?: return Step.Failed("Bad redirect to $location")
                return@repeat
            }
            autheliaPortal(url)?.let { portal ->
                val target = url.queryParameter("rd") ?: baseUrl
                return Step.Password(portal, target)
            }
            if (url.host == start.host && url.encodedPath.endsWith("/login") && code == 200) {
                return Step.CodeServerPassword(url, hiddenFields(body))
            }
            if (code == 401 || code == 403) return Step.Failed("${url.host} refused the sign-in ($code)")
            if (code in 200..299 && url.toString().startsWith(baseUrl.trimEnd('/'))) return Step.Done
            return Step.Failed("Unexpected answer from ${url.host}: $code")
        }
        return Step.Failed("Too many redirects from $baseUrl")
    }

    private data class Answer(val ok: Boolean, val message: String?)

    private fun postJson(url: HttpUrl, body: JsonObject): Answer = try {
        http.newCall(
            Request.Builder().url(url).post(body.toString().toRequestBody(JSON))
                .header("Accept", "application/json")
                .header("Origin", "${url.scheme}://${url.host}")
                .build(),
        ).execute().use { r ->
            val parsed = runCatching { Json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject }.getOrNull()
            val status = (parsed?.get("status") as? JsonPrimitive)?.content
            Answer(r.isSuccessful && status != "KO", (parsed?.get("message") as? JsonPrimitive)?.content)
        }
    } catch (e: IOException) {
        Answer(false, "Couldn't reach ${url.host}: ${e.message}")
    }

    private fun getJson(url: HttpUrl): JsonObject? = runCatching {
        http.newCall(Request.Builder().url(url).header("Accept", "application/json").get().build()).execute().use { r ->
            Json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject
        }
    }.getOrNull()

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    companion object {
        private const val MAX_HOPS = 12
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /**
         * An Authelia portal's base, if [url] is one: its path runs through
         * /authelia (served under a path), or it carries Authelia's `rd`
         * return address (served at a host's root).
         */
        fun autheliaPortal(url: HttpUrl): HttpUrl? {
            val segments = url.pathSegments
            val at = segments.indexOf("authelia")
            if (at >= 0) {
                return url.newBuilder().query(null).fragment(null).encodedPath("/" + segments.take(at + 1).joinToString("/") + "/").build()
            }
            if (url.queryParameter("rd") != null) return url.newBuilder().query(null).fragment(null).encodedPath("/").build()
            return null
        }

        private fun HttpUrl.resolveApi(path: String): HttpUrl = resolve("api/$path") ?: error("bad portal $this")

        /** The form's other fields (code-server's hidden `base`), sent back with the password. */
        fun hiddenFields(html: String): Map<String, String> {
            val input = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE)
            fun attr(tag: String, name: String) = Regex("""\b$name\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)
            return input.findAll(html).mapNotNull { m ->
                val tag = m.value
                if (attr(tag, "type")?.lowercase() != "hidden") return@mapNotNull null
                val name = attr(tag, "name") ?: return@mapNotNull null
                name to (attr(tag, "value") ?: "")
            }.toMap()
        }

        /** True once code-server itself answered: back on the server, not on a login portal. */
        fun isOnServer(url: String, baseUrl: String): Boolean =
            url.startsWith(baseUrl) && !url.contains("/authelia") && !url.contains("/api/oidc") && !url.substringBefore('?').endsWith("/login")
    }
}
