package me.jagajaga.persist.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Why an update was not installed, in words for the user. */
class UpdateRefused(message: String) : Exception(message)

/**
 * Puts a downloaded version in the place of the running one.
 *
 * The new app is copied beside the installed one and the copy is checked, not
 * the download: what was checked is then what is moved into place. Until the
 * copy has passed, nothing touches the installed app. The move itself waits
 * for this process to end, so it is done by a small script left behind.
 */
class MacInstall(
    /** The installed app, the bundle this process runs from; null when it doesn't run from one. */
    val installed: File?,
    private val current: MacVersion?,
    /** The script, its answer for the next launch, and the disk image's mount point. */
    private val work: File,
    private val run: (List<String>) -> Ran = ::runCommand,
) {
    data class Ran(val code: Int, val output: String)

    private val resultFile = File(work, "result")

    /** Why this app can't replace itself, or null when it can. */
    fun obstacle(): String? {
        val app = installed ?: return "This copy isn't an installed app, so it can't update itself."
        val folder = app.parentFile
        return when {
            "/AppTranslocation/" in app.path || app.path.startsWith("/Volumes/") && !writable(folder) ->
                "Claude Persist is running from the disk image or the Downloads folder. Drag it into Applications and open it there, and it can update itself."
            !writable(folder) -> "Claude Persist can't change its own folder (${folder.path}), so it can't update itself."
            else -> null
        }
    }

    private fun writable(folder: File) = Files.isWritable(folder.toPath()) &&
        !runCatching { Files.getFileStore(folder.toPath()).isReadOnly }.getOrDefault(false)

    /** A checked copy of the new version, waiting beside the installed app. */
    class Prepared internal constructor(internal val stage: File, internal val app: File)

    /** Copy [version] out of [dmg] and check it. Throws [UpdateRefused], leaving nothing behind, if it isn't what it should be. */
    fun prepare(dmg: File, version: MacVersion): Prepared {
        obstacle()?.let { throw UpdateRefused(it) }
        val target = installed!!
        sweep()
        val stage = File(target.parentFile, STAGE + UUID.randomUUID())
        Files.createDirectory(stage.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
        try {
            val copy = File(stage, APP)
            copyOut(dmg, copy)
            check(copy, version)
            return Prepared(stage, copy)
        } catch (e: Exception) {
            delete(stage)
            throw if (e is UpdateRefused) e else UpdateRefused("The update couldn't be unpacked: ${e.message}")
        }
    }

    private fun copyOut(dmg: File, copy: File) {
        work.mkdirs()
        val mount = Files.createTempDirectory(work.toPath(), "mount").toFile()
        try {
            val attached = run(listOf("/usr/bin/hdiutil", "attach", "-readonly", "-nobrowse", "-noautoopen", "-mountpoint", mount.path, dmg.path))
            if (attached.code != 0) throw UpdateRefused("The downloaded update couldn't be opened.")
            val inside = File(mount, APP)
            if (!Files.isDirectory(inside.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) throw UpdateRefused("The downloaded update has no app in it.")
            val copied = run(listOf("/usr/bin/ditto", inside.path, copy.path))
            if (copied.code != 0) throw UpdateRefused("The update couldn't be copied. Is the disk full?")
        } finally {
            val detach = listOf("/usr/bin/hdiutil", "detach", mount.path)
            if (run(detach).code != 0) run(detach + "-force")
            mount.delete() // empty once detached; never a recursive delete, in case it isn't
        }
    }

    /** Ours, approved by Apple, the version that was announced, and newer than this one. */
    private fun check(app: File, version: MacVersion) {
        if (run(listOf("/usr/bin/codesign", "--verify", "--deep", "--strict", "-R=$REQUIREMENT", app.path)).code != 0) {
            throw UpdateRefused("The update isn't signed by Claude Persist's developer, so it was not installed.")
        }
        val gatekeeper = run(listOf("/usr/sbin/spctl", "--assess", "--type", "execute", "-vv", app.path))
        if (gatekeeper.code != 0 || gatekeeper.output.lines().none { it.trim() == "source=Notarized Developer ID" }) {
            throw UpdateRefused("Apple hasn't approved the update, so it was not installed.")
        }
        val found = run(listOf("/usr/bin/plutil", "-extract", "CFBundleShortVersionString", "raw", "-o", "-", File(app, "Contents/Info.plist").path))
        val actual = MacVersion.of(found.output).takeIf { found.code == 0 }
        if (actual != version) throw UpdateRefused("The update says it is version ${actual ?: "unknown"}, not $version, so it was not installed.")
        // An old build, genuinely ours, must not be passed off as an update.
        if (current == null || actual <= current) throw UpdateRefused("The update isn't newer than this version, so it was not installed.")
    }

    /** Leave the script that moves [prepared] into place once this process has ended, and opens it. The caller then quits. */
    fun swapWhenClosed(prepared: Prepared, version: MacVersion, pid: Long = ProcessHandle.current().pid(), opener: String = "/usr/bin/open"): Process {
        val target = installed!!
        work.mkdirs()
        resultFile.delete()
        val script = File(work, "swap.sh")
        script.writeText(MacInstall::class.java.getResource("/swap.sh")!!.readText())
        return ProcessBuilder(
            "/bin/sh", script.path, pid.toString(), target.path, prepared.app.path,
            File(target.parentFile, OLD + UUID.randomUUID()).path, prepared.stage.path, resultFile.path, version.toString(), opener,
        )
            .directory(File("/"))
            .redirectInput(File("/dev/null"))
            .redirectErrorStream(true)
            .redirectOutput(File(work, "swap.log"))
            .start()
    }

    fun discard(prepared: Prepared) = delete(prepared.stage)

    /** What became of the swap this app was started by, read once: the version installed, or why it wasn't. */
    fun lastResult(): Result<String>? {
        val text = runCatching { resultFile.readText().trim() }.getOrNull() ?: return null
        resultFile.delete()
        return if (text.startsWith("ok ")) Result.success(text.removePrefix("ok ")) else Result.failure(UpdateRefused(text.removePrefix("failed ")))
    }

    /** Copies left by an update that was cut short. */
    private fun sweep() {
        installed?.parentFile?.listFiles { f -> f.name.startsWith(STAGE) }?.forEach(::delete)
    }

    private fun delete(dir: File) {
        // Not File.deleteRecursively: it follows a link to a folder into that folder.
        runCatching { run(listOf("/bin/rm", "-rf", dir.path)) }
    }

    companion object {
        const val APP = "Claude Persist.app"
        const val STAGE = ".Claude Persist.update-"
        const val OLD = ".Claude Persist.old-"

        /** A Developer ID app of this team with this name, whose certificate Apple issued. */
        const val REQUIREMENT = "identifier \"me.jagajaga.persist\" and anchor apple generic " +
            "and certificate 1[field.1.2.840.113635.100.6.2.6] exists " +
            "and certificate leaf[field.1.2.840.113635.100.6.1.13] exists " +
            "and certificate leaf[subject.OU] = \"P7VZX463FJ\""

        /** The bundle a packaged app runs from; its launcher says where that is. */
        fun running(launcher: String? = System.getProperty("jpackage.app-path")): File? =
            launcher?.let { File(it).parentFile?.parentFile?.parentFile }?.takeIf { it.name.endsWith(".app") && it.isDirectory }

        private fun runCommand(command: List<String>): Ran {
            val p = ProcessBuilder(command).redirectErrorStream(true).redirectInput(File("/dev/null")).start()
            val output = p.inputStream.bufferedReader().readText()
            p.waitFor(1, TimeUnit.MINUTES)
            return Ran(p.exitValue(), output)
        }
    }
}
