package me.jagajaga.persist

import java.io.File

/**
 * The app's own sources, wherever the guards run from: the repository root
 * is found from the working directory, and every module's main code is
 * searched -- the Android app, the shared module's every source set, and the
 * desktop app. A guard that looked in one folder stopped guarding the day
 * the code moved out of it.
 */
object SourceTree {
    val root: File = generateSequence(File(".").absoluteFile) { it.parentFile }
        .firstOrNull { File(it, "settings.gradle.kts").exists() && File(it, "app").isDirectory }
        ?: error("repository root not found from ${File(".").absolutePath}")

    /** Main source folders: not tests, which may name what they guard against. */
    val mainRoots: List<File>
        get() = buildList {
            add(File(root, "app/src/main"))
            File(root, "shared/src").listFiles()?.filter { it.isDirectory && it.name.endsWith("Main") }?.sorted()?.let(::addAll)
            add(File(root, "desktop/src/main"))
        }.filter { it.isDirectory }

    /** Every Kotlin file of the app's code. */
    val kotlin: List<File>
        get() = mainRoots.flatMap { r -> r.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }

    /** Every file of the app's code and resources of the given [extensions]. */
    fun files(vararg extensions: String): List<File> =
        mainRoots.flatMap { r -> r.walkTopDown().filter { it.isFile && it.extension in extensions }.toList() }

    /** The one file whose path ends in [path] (`ui/chat/BoardScreen.kt`), wherever it lives now. */
    fun find(path: String): File = kotlin.singleOrNull { it.invariantSeparatorsPath.endsWith("/me/jagajaga/persist/$path") }
        ?: error("$path not found under ${mainRoots.map { it.path }}")

    /** A file of the Android app itself, which stays in app/ (its resources, its manifest). */
    fun android(path: String): File = File(root, "app/src/main/$path")
}
