package me.jagajaga.persist.data

/**
 * Claude's name for a tool, whoever called it. Gemini chats run on
 * Antigravity, whose tools are `run_command`, `RunCommand` or `write_file`
 * (or only an ACP kind such as `execute`); seen through this they get the
 * same card, label, diff and board words as Claude's Bash or Write. Codex
 * chats need nothing here: the server already names their tools as Claude's.
 */
object ToolNames {
    private val CLAUDE = mapOf(
        "runcommand" to "Bash", "execute" to "Bash",
        "readfile" to "Read", "viewfile" to "Read", "read" to "Read",
        "writefile" to "Write", "writetofile" to "Write",
        "editfile" to "Edit", "replacefilecontent" to "Edit", "edit" to "Edit",
        "multireplacefilecontent" to "MultiEdit",
        "grepsearch" to "Grep", "search" to "Grep",
        "findbyname" to "Glob",
        "searchweb" to "WebSearch",
        "readurlcontent" to "WebFetch", "fetch" to "WebFetch",
        "invokesubagent" to "Agent",
    )

    /** Claude's own names pass through; Antigravity's, in either case style, map onto them. */
    fun claude(name: String): String = CLAUDE[name.lowercase().replace("_", "")] ?: name
}
