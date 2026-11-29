package me.jagajaga.persist.data

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId

/** A chat's task board, as its main agent keeps it (Board in shared/src/protocol.ts). */
@Serializable
data class Board(
    val note: String? = null,
    val updatedAt: Long = 0,
    val tasks: List<BoardTask> = emptyList(),
    val decisions: List<BoardDecision> = emptyList(),
    /** The newest changes, oldest first. */
    val changes: List<BoardChange> = emptyList(),
    /** The number of the newest change there has ever been. */
    val lastChange: Int = 0,
)

@Serializable
data class BoardTask(
    val id: String,
    val title: String = "",
    val status: String = "waiting",
    val stages: List<String> = emptyList(),
    /** Which of [stages] it is at. */
    val stage: Int = 0,
    val line: String? = null,
    val about: String? = null,
    val stageNotes: Map<String, String> = emptyMap(),
    val updatedAt: Long = 0,
    val doneAt: Long? = null,
    /** How many events the chat had when this last changed: where "Show in chat" goes. */
    val chatSeq: Int = 0,
) {
    val done: Boolean get() = status == "done"
}

@Serializable
data class BoardDecision(
    val id: String,
    val title: String = "",
    val detail: String? = null,
    val options: List<String> = emptyList(),
    val askedAt: Long = 0,
    val answer: String? = null,
)

@Serializable
data class BoardChange(
    val n: Int,
    val at: Long = 0,
    val taskId: String = "",
    val title: String = "",
    val kind: String = "",
    val from: String? = null,
    val to: String? = null,
)

/** A subagent at work, and the board task it belongs to, if any. */
@Serializable
data class BoardAgent(
    val id: String,
    val description: String = "",
    val task: String? = null,
    val startedAt: Long = 0,
    val steps: Int = 0,
    val lastTool: String? = null,
)

/** What one agent has done, oldest first (AgentLog in protocol.ts). */
@Serializable
data class AgentLog(val events: List<kotlinx.serialization.json.JsonObject> = emptyList(), val done: Boolean = false, val hasEarlier: Boolean = false)

/** Which decision a message answers; sent with it, so the server marks both or neither. */
@Serializable
data class BoardAnswer(val decisionId: String, val option: String)

/** The newest change seen on this phone, and when this phone last looked. */
@Serializable
data class BoardSeen(val n: Int, val at: Long)

object BoardChanges {
    /**
     * What changed after change [since], newest first and one per task: a
     * task that went Plan, Build, Review reads "from Plan to Review". Changes
     * are told apart by number, never by a clock.
     */
    fun since(board: Board, since: Int): List<BoardChange> =
        board.changes.filter { it.n > since }
            .groupBy { it.taskId }
            .mapNotNull { (_, all) -> net(all.sortedBy { it.n }) }
            .sortedByDescending { it.n }

    /** True when some changes since then are too old for the server to have kept. */
    fun incomplete(board: Board, since: Int): Boolean = (board.changes.firstOrNull()?.n ?: (board.lastChange + 1)) > since + 1

    private val STATUS = setOf("done", "stuck", "started", "restarted")

    private fun net(all: List<BoardChange>): BoardChange? {
        val last = all.last()
        if (last.kind == "removed") return if (all.first().kind == "added") null else last
        // Removed and then added again: only what came after says anything.
        val changes = all.drop(all.indexOfLast { it.kind == "removed" } + 1)
        val statuses = changes.filter { it.kind in STATUS }
        val status = when (val now = statuses.lastOrNull()?.kind) {
            // Working, then stuck or done, then working again: nothing has come of it.
            "restarted" -> when (statuses.first().kind) {
                "started" -> "started"
                "restarted" -> "restarted"
                else -> null
            }
            else -> now
        }
        val stages = changes.filter { it.kind == "stage" }
        val from = stages.firstOrNull()?.from
        val to = stages.lastOrNull()?.to
        return when {
            status != null -> last.copy(kind = status, from = null, to = null)
            changes.any { it.kind == "added" } -> last.copy(kind = "added", from = null, to = null)
            stages.isNotEmpty() && from != to -> last.copy(kind = "stage", from = from, to = to)
            else -> null
        }
    }
}

enum class BoardGroup { Working, Stuck, Waiting, DoneToday, Earlier }

/** One task and where it is shown. [removed]: gone from the board, kept only because it is open. */
data class PlacedTask(val task: BoardTask, val group: BoardGroup, val removed: Boolean = false)

/**
 * Where each task is shown while you look.
 *
 * A row must not move from under your eyes: one that finishes stays in its
 * place, green, for a few seconds, and an open one stays until it is closed,
 * whatever happens to it.
 */
class BoardPlacement(private val zone: ZoneId = ZoneId.systemDefault()) {
    private var shown = LinkedHashMap<String, PlacedTask>()
    private val heldUntil = HashMap<String, Long>()

    /** When a held row is next due to move; null when none is. */
    val nextMove: Long? get() = heldUntil.values.minOrNull()

    fun place(board: Board, open: String?, now: Long): List<PlacedTask> {
        heldUntil.values.removeAll { it <= now }
        val next = LinkedHashMap<String, PlacedTask>()
        for (task in board.tasks) {
            val before = shown[task.id]
            if (task.done && before != null && !before.task.done && !before.removed) heldUntil[task.id] = now + HOLD_MS
            if (!task.done) heldUntil.remove(task.id)
            val stays = before != null && (task.id == open || task.id in heldUntil)
            next[task.id] = PlacedTask(task, if (stays) before!!.group else groupOf(task, now))
        }
        heldUntil.keys.retainAll(next.keys)
        var result = next.values.toList()
        val gone = open?.takeIf { it !in next }?.let { shown[it] }
        if (gone != null) {
            // Back where it was: after the nearest earlier row of its group that is still there.
            val kept = gone.copy(removed = true)
            val earlier = shown.values.takeWhile { it.task.id != open }.filter { it.group == gone.group }.map { it.task.id }
            val at = result.indexOfLast { it.task.id in earlier } + 1
            result = result.take(at) + kept + result.drop(at)
        }
        // Finished ones newest first. Held rows keep the order they had among the others.
        result = result.filter { it.group < BoardGroup.DoneToday } +
            result.filter { it.group >= BoardGroup.DoneToday }.sortedByDescending { it.task.doneAt ?: it.task.updatedAt }
        shown = LinkedHashMap(result.associateBy { it.task.id })
        return result
    }

    private fun groupOf(task: BoardTask, now: Long): BoardGroup = when (task.status) {
        "working" -> BoardGroup.Working
        "stuck" -> BoardGroup.Stuck
        "done" -> if (day(task.doneAt ?: task.updatedAt) == day(now)) BoardGroup.DoneToday else BoardGroup.Earlier
        else -> BoardGroup.Waiting
    }

    private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    companion object {
        const val HOLD_MS = 5_000L
    }
}

/** What the board says in words. Kept apart from the screen so it can be tested. */
object BoardWords {
    /** Agents at work and no word from the main agent for this long: what it says may be old. */
    const val STALE_MS = 15 * 60_000L

    fun stale(board: Board, working: Boolean, now: Long): Boolean = working && now - board.updatedAt > STALE_MS

    fun change(c: BoardChange): String = when (c.kind) {
        "added" -> "was added"
        "started" -> "has started"
        "restarted" -> "has started again"
        "stuck" -> "is stuck"
        "done" -> "is done"
        "removed" -> "was removed"
        "stage" -> "moved from ${c.from} to ${c.to}"
        else -> "changed"
    }

    /** What an agent is doing, from the tool it used last. */
    fun doing(tool: String?): String = when {
        tool == null -> "Starting"
        tool == "Bash" || tool == "BashOutput" || tool == "Monitor" -> "Running a command"
        tool == "Edit" || tool == "MultiEdit" || tool == "Write" || tool == "NotebookEdit" -> "Editing a file"
        tool == "Read" -> "Reading a file"
        tool == "Grep" || tool == "Glob" || tool == "ToolSearch" -> "Searching"
        tool == "WebFetch" || tool == "WebSearch" -> "Looking online"
        tool == "Agent" || tool == "Task" -> "Working with another agent"
        tool == "Skill" -> "Reading instructions"
        tool.startsWith("mcp__") -> "Using " + tool.removePrefix("mcp__").substringBefore("__").replace('_', ' ')
        else -> "Using $tool"
    }

    fun steps(n: Int): String = if (n == 1) "1 step" else "$n steps"

    fun lasted(ms: Long): String {
        val minutes = ms.coerceAtLeast(0) / 60_000
        return when {
            minutes < 1 -> "under 1 min"
            minutes < 60 -> "$minutes min"
            minutes % 60 == 0L -> "${minutes / 60} h"
            else -> "${minutes / 60} h ${minutes % 60} min"
        }
    }

    fun answer(decision: BoardDecision, option: String): String = "${decision.title}\n$option"

    const val FILL_IN = "Please put your current work on the task board: each task with its status, its stage and a short line, plus a note with the overall picture."
}
