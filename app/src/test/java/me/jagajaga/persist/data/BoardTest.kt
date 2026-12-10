package me.jagajaga.persist.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class BoardTest {
    private fun board(vararg tasks: BoardTask) = Board(tasks = tasks.toList())
    private fun task(id: String, status: String, doneAt: Long? = null) = BoardTask(id, id, status, listOf("Plan", "Build"), doneAt = doneAt)

    // ------------------------------------------------------------ changes

    private fun after(vararg steps: String, since: Int = 0): List<String> {
        val changes = steps.mapIndexed { i, step ->
            val (id, kind) = step.split(":")
            val stage = kind.split(">")
            if (stage.size == 2) BoardChange(i + 1, 0, id, id, "stage", stage[0], stage[1]) else BoardChange(i + 1, 0, id, id, kind)
        }
        return BoardChanges.since(Board(changes = changes, lastChange = changes.size), since)
            .map { it.taskId + ":" + if (it.kind == "stage") "${it.from}>${it.to}" else it.kind }
    }

    @Test
    fun `stage moves of one task read as one, and a move there and back as none`() {
        assertEquals(listOf("a:Plan>Review"), after("a:Plan>Build", "a:Build>Review"))
        assertEquals(emptyList<String>(), after("a:Plan>Build", "a:Build>Plan"))
    }

    @Test
    fun `the end wins over what led to it`() {
        assertEquals(listOf("a:done"), after("a:added", "a:started", "a:Plan>Build", "a:done"))
        assertEquals(listOf("a:stuck"), after("a:Plan>Build", "a:stuck"))
        assertEquals(listOf("a:removed"), after("a:stuck", "a:removed"))
        assertEquals(listOf("a:started"), after("a:added", "a:started"))
        assertEquals(listOf("a:added"), after("a:added", "a:Plan>Build"))
    }

    @Test
    fun `what came to nothing is not a change`() {
        assertEquals("never seen at all", emptyList<String>(), after("a:added", "a:started", "a:removed"))
        assertEquals("stuck and free again", emptyList<String>(), after("a:stuck", "a:restarted"))
        assertEquals("but its stage moved", listOf("a:Plan>Build"), after("a:stuck", "a:restarted", "a:Plan>Build"))
        assertEquals("it was stuck when you last looked", listOf("a:restarted"), after("a:restarted"))
        assertEquals("it had not started when you last looked", listOf("a:started"), after("a:started", "a:stuck", "a:restarted"))
        assertEquals("removed, then back", listOf("a:added"), after("a:stuck", "a:removed", "a:added"))
    }

    @Test
    fun `only what is new since you looked, newest first`() {
        assertEquals(listOf("c:added", "a:done"), after("a:started", "b:done", "a:done", "c:added", since = 2))
        assertEquals(emptyList<String>(), after("a:done", since = 1))
    }

    @Test
    fun `it says when older changes are no longer known`() {
        val b = Board(changes = listOf(BoardChange(11), BoardChange(12)), lastChange = 12)
        assertFalse(BoardChanges.incomplete(b, 10))
        assertTrue(BoardChanges.incomplete(b, 9))
        assertFalse(BoardChanges.incomplete(Board(lastChange = 3), 3))
    }

    // ------------------------------------------------------------ placement

    private val noon = 12 * 3_600_000L
    private fun where(placed: List<PlacedTask>) = placed.map { "${it.task.id}:${it.group}" + if (it.removed) ":gone" else "" }

    @Test
    fun `each task in its group, finished ones by the phone's own day, newest first`() {
        val p = BoardPlacement(ZoneOffset.UTC)
        val b = board(
            task("w", "working"), task("s", "stuck"), task("q", "waiting"), task("new-kind", "paused"),
            task("early", "done", noon - 1000), task("late", "done", noon), task("old", "done", -1000),
        )
        assertEquals(
            listOf("w:Working", "s:Stuck", "q:Waiting", "new-kind:Waiting", "late:DoneToday", "early:DoneToday", "old:Earlier"),
            where(p.place(b, null, noon)),
        )
    }

    @Test
    fun `a task that finishes stays in its place for five seconds, then moves`() {
        val p = BoardPlacement(ZoneOffset.UTC)
        p.place(board(task("a", "working"), task("b", "working"), task("c", "working")), null, noon)
        val done = board(task("a", "working"), task("b", "done", noon), task("c", "working"))
        assertEquals(listOf("a:Working", "b:Working", "c:Working"), where(p.place(done, null, noon)))
        assertEquals(noon + 5_000, p.nextMove)
        assertEquals(listOf("a:Working", "b:Working", "c:Working"), where(p.place(done, null, noon + 4_999)))
        assertEquals(listOf("a:Working", "c:Working", "b:DoneToday"), where(p.place(done, null, noon + 5_000)))
        assertNull(p.nextMove)
    }

    @Test
    fun `a task already finished when the board opens is not held`() {
        assertEquals(listOf("a:DoneToday"), where(BoardPlacement(ZoneOffset.UTC).place(board(task("a", "done", noon)), null, noon)))
    }

    @Test
    fun `an open task stays put however long it is read, and moves once closed`() {
        val p = BoardPlacement(ZoneOffset.UTC)
        p.place(board(task("a", "working"), task("b", "working")), "a", noon)
        val done = board(task("a", "done", noon), task("b", "working"))
        assertEquals(listOf("a:Working", "b:Working"), where(p.place(done, "a", noon)))
        assertEquals(listOf("a:Working", "b:Working"), where(p.place(done, "a", noon + 600_000)))
        assertEquals(listOf("b:Working", "a:DoneToday"), where(p.place(done, null, noon + 600_001)))
    }

    @Test
    fun `an open task that becomes stuck or is removed stays until closed`() {
        val p = BoardPlacement(ZoneOffset.UTC)
        p.place(board(task("a", "working"), task("b", "working"), task("c", "working")), "b", noon)
        assertEquals(
            listOf("a:Working", "b:Working", "c:Working"),
            where(p.place(board(task("a", "working"), task("b", "stuck"), task("c", "working")), "b", noon)),
        )
        val without = board(task("a", "working"), task("c", "working"))
        assertEquals(listOf("a:Working", "b:Working:gone", "c:Working"), where(p.place(without, "b", noon)))
        assertEquals("and again at the next update", listOf("a:Working", "b:Working:gone", "c:Working"), where(p.place(without, "b", noon)))
        assertEquals(listOf("a:Working", "c:Working"), where(p.place(without, null, noon)))
    }

    @Test
    fun `a task taken up again within its five seconds is simply working`() {
        val p = BoardPlacement(ZoneOffset.UTC)
        p.place(board(task("a", "working")), null, noon)
        p.place(board(task("a", "done", noon)), null, noon)
        p.place(board(task("a", "working")), null, noon + 1000)
        assertNull(p.nextMove)
    }

    // ------------------------------------------------------------ words and reading

    @Test
    fun `out of date only while agents work and nothing has been said for 15 minutes`() {
        val b = Board(updatedAt = noon)
        assertFalse(BoardWords.stale(b, working = true, now = noon + BoardWords.STALE_MS))
        assertTrue(BoardWords.stale(b, working = true, now = noon + BoardWords.STALE_MS + 1))
        assertFalse(BoardWords.stale(b, working = false, now = noon + 10 * BoardWords.STALE_MS))
    }

    @Test
    fun `agents are described in plain words`() {
        assertEquals("Running a command", BoardWords.doing("Bash"))
        assertEquals("Running a command", BoardWords.doing("run_command"))
        assertEquals("Editing a file", BoardWords.doing("WriteFile"))
        assertEquals("Using list_dir", BoardWords.doing("list_dir"))
        assertEquals("Using figma", BoardWords.doing("mcp__figma__get_screenshot"))
        assertEquals("Starting", BoardWords.doing(null))
        assertEquals(listOf("under 1 min", "6 min", "1 h", "1 h 5 min"), listOf(-5_000L, 6 * 60_000L, 3_600_000L, 3_900_000L).map(BoardWords::lasted))
        assertEquals(listOf("1 step", "2 steps"), listOf(1, 2).map(BoardWords::steps))
    }

    @Test
    fun `a board from a newer server still reads`() {
        val json = Json { ignoreUnknownKeys = true }
        val b = json.decodeFromString(Board.serializer(), """{"tasks":[{"id":"a","colour":"red"}],"later":1}""")
        assertEquals("a", b.tasks.single().id)
        assertEquals("waiting", b.tasks.single().status)
    }

    // ------------------------------------------------------------ what is really running

    private val services = BoardTask("s", "s", "working", listOf("Base", "Calendar", "Contacts", "Maps"), stage = 1)
    private fun view(task: BoardTask, work: TaskWork?) = TaskView(task, if (work == null) emptyMap() else mapOf(task.id to work))

    @Test
    fun `every stage with someone on it is active, whichever the task has come to`() {
        assertEquals(setOf("Maps"), view(services, TaskWork(agents = 2, stages = mapOf("Maps" to 1))).active)
        assertEquals("Maps", view(services, TaskWork(agents = 2, stages = mapOf("Maps" to 1))).stageLabel)
        val two = view(services, TaskWork(agents = 5, stages = mapOf("Maps" to 1, "Base" to 1)))
        assertEquals(setOf("Maps", "Base"), two.active)
        assertEquals("2 stages", two.stageLabel)
        assertEquals("no word on which: the one it has come to", setOf("Calendar"), view(services, TaskWork(agents = 1)).active)
        assertEquals("the main agent is on that one too", setOf("Maps", "Calendar"), view(services, TaskWork(agents = 1, main = true, stages = mapOf("Maps" to 1))).active)
    }

    @Test
    fun `nothing running means no active stage and no blue, whatever the status says`() {
        val v = view(services, null)
        assertFalse(v.busy)
        assertTrue(v.idle)
        assertEquals(emptySet<String>(), v.active)
        assertEquals("Calendar", v.stageLabel)
        assertTrue("waiting, but someone is on it", view(services.copy(status = "waiting"), TaskWork(agents = 1)).busy)
        assertTrue("a job Claude cannot see", view(services.copy(outside = "Proofs elsewhere"), null).busy)
        assertFalse(view(services.copy(status = "done"), TaskWork(agents = 1)).busy)
        val old = TaskView(services, null)
        assertTrue("a server that cannot say leaves the status's word", old.busy && !old.idle)
        assertEquals(setOf("Calendar"), old.active)
    }

    @Test
    fun `tasks are grouped by what is running, not by their status`() {
        val b = board(task("busy", "waiting"), task("blocked", "stuck"), task("said", "working"), task("stuck", "stuck"), task("main", "working"))
        val work = mapOf("busy" to TaskWork(agents = 1), "blocked" to TaskWork(agents = 2), "main" to TaskWork(main = true))
        assertEquals(
            listOf("busy:Working", "blocked:Working", "said:Waiting", "stuck:Stuck", "main:Working"),
            where(BoardPlacement(ZoneOffset.UTC).place(b, null, noon, work)),
        )
    }

    @Test
    fun `a moment with nothing running does not move a row, twenty seconds do`() {
        val p = BoardPlacement(ZoneOffset.UTC)
        val b = board(task("a", "working"))
        p.place(b, null, noon, mapOf("a" to TaskWork(main = true)))
        assertNull(p.nextMove)
        assertEquals(listOf("a:Working"), where(p.place(b, null, noon + 19_999, emptyMap())))
        assertEquals("the screen is told when to look again", noon + 20_000, p.nextMove)
        assertEquals(listOf("a:Waiting"), where(p.place(b, null, noon + 20_000, emptyMap())))
        assertNull(p.nextMove)
        assertEquals(listOf("a:Working"), where(p.place(b, null, noon + 30_000, mapOf("a" to TaskWork(commands = 1)))))
    }

    @Test
    fun `each kind of work says what it is doing`() {
        fun say(kind: String?, tool: String? = null, stage: String? = null) =
            BoardWords.doing(BoardAgent("x", stage = stage, kind = kind, startedAt = 0, steps = 3, lastTool = tool), 6 * 60_000L)
        assertEquals("Maps · Running a command · 3 steps · 6 min", say(null, "Bash", "Maps"))
        assertEquals("Thinking · 6 min", say("main"))
        assertEquals("Editing a file · 6 min", say("main", "Edit"))
        assertEquals("Background command · 6 min", say("command"))
    }

    @Test
    fun `a stage's count is of agents, commands, or both`() {
        fun of(agents: Int, commands: Int) = view(services, TaskWork(agents = agents, commands = commands)).counted
        assertEquals(TaskView.Counted.Agents, of(2, 0))
        assertEquals(TaskView.Counted.Commands, of(0, 1))
        assertEquals(TaskView.Counted.Both, of(1, 1))
    }
}
