package me.jagajaga.persist.ui.viewer

import androidx.compose.ui.platform.UriHandler

/**
 * Every link tapped anywhere in the app comes here: web pages to your own
 * browser, server files to the app's viewer, the rest to whatever app
 * handles them.
 */
class AppUriHandler(
    private val openExternal: (String) -> Unit,
    private val openFile: (path: String, line: Int?) -> Unit,
) : UriHandler {
    override fun openUri(uri: String) {
        when (val t = Links.target(uri)) {
            is LinkTarget.Web -> runCatching { openExternal(t.url) }
            is LinkTarget.ServerFile -> openFile(t.path, t.line)
            is LinkTarget.External -> runCatching { openExternal(t.uri) }
        }
    }
}

/**
 * [s] made safe for a route's query: every byte but the unreserved
 * `A-Z a-z 0-9 _ - ! . ~ ' ( ) *` as %XX of its UTF-8, as Android's Uri.encode does.
 */
fun uriEncode(s: String): String {
    val keep = "_-!.~'()*"
    val out = StringBuilder()
    for (b in s.toByteArray(Charsets.UTF_8)) {
        val c = (b.toInt() and 0xFF).toChar()
        if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in keep) out.append(c)
        else out.append('%').append("0123456789ABCDEF"[(b.toInt() shr 4) and 0xF]).append("0123456789ABCDEF"[b.toInt() and 0xF])
    }
    return out.toString()
}
