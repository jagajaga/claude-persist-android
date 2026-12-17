package me.jagajaga.persist.desktop

import me.jagajaga.persist.notify.NoticeDisplay
import me.jagajaga.persist.notify.NotifyRules

/**
 * Notifications in Notification Centre. The app stays connected while it
 * runs (its window closed or not), so there is no push service to set up:
 * what the phone's background connection would notify, this shows.
 *
 * Posted through AppleScript's `display notification`, which needs no
 * signing or entitlement; it cannot be taken back once shown, so [cancel]
 * does nothing, and a click opens Script Editor's notification, not a chat.
 */
class MacNotices(private val run: (List<String>) -> Unit = ::exec) : NoticeDisplay {
    override val enabled: Boolean get() = true

    override fun show(id: Int, sessionId: String, notice: NotifyRules.Notice, tasks: Boolean) {
        run(listOf("osascript", "-e", script(notice.title, notice.text, subtitle(notice.channel))))
    }

    override fun cancel(id: Int) = Unit

    companion object {
        fun subtitle(channel: String) = if (channel == NotifyRules.ATTENTION) "Needs you" else "Finished"

        /** The AppleScript, with every text quoted so nothing in a chat's title can break out of its string. */
        fun script(title: String, text: String, subtitle: String): String =
            "display notification ${quote(text)} with title ${quote(title.ifBlank { "Claude Persist" })} subtitle ${quote(subtitle)}"

        fun quote(s: String): String = "\"" + s.take(400).replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", " ").replace("\n", " ") + "\""

        private fun exec(cmd: List<String>) {
            runCatching { ProcessBuilder(cmd).redirectErrorStream(true).start() }
        }
    }
}

/** Off a Mac (a check run on Linux): notifications go to the log. */
class LogNotices : NoticeDisplay {
    override val enabled: Boolean get() = true
    override fun show(id: Int, sessionId: String, notice: NotifyRules.Notice, tasks: Boolean) = println("notice [${notice.channel}] ${notice.title}: ${notice.text}")
    override fun cancel(id: Int) = Unit
}
