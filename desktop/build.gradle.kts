// Claude Persist for macOS: the shared app in a desktop window.
// Run: gradle :desktop:run.  Package (on a Mac): gradle :desktop:packageDmg,
// or scripts/build-mac.sh, which also signs and notarizes it when APPLE_TEAM_ID is set.
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    // PDFs drawn page by page, as the phone's PdfRenderer does.
    implementation("org.apache.pdfbox:pdfbox:3.0.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation(compose.desktop.uiTestJUnit4)
    testImplementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    testImplementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
}

// The version a Mac shows in Finder and About; macOS wants it to start at 1 or more.
val macVersion: String = System.getenv("MAC_VERSION")?.takeIf { it.isNotBlank() } ?: "1.0.0"

compose.desktop {
    application {
        mainClass = "me.jagajaga.persist.desktop.MainKt"
        jvmArgs += listOf("-Xmx1g", "-Dapple.awt.application.name=Claude Persist")
        nativeDistributions {
            targetFormats(TargetFormat.Dmg)
            packageName = "Claude Persist"
            packageVersion = macVersion
            description = "Your Claude Persist chats on your Mac"
            vendor = "Claude Persist"
            // java.net.http and friends are not needed; jdk.unsupported is for Skiko, java.naming for OkHttp's TLS.
            modules("java.naming", "jdk.unsupported", "java.desktop", "java.prefs", "jdk.crypto.ec")
            macOS {
                bundleID = "me.jagajaga.persist"
                appCategory = "public.app-category.developer-tools"
                dockName = "Claude Persist"
                iconFile.set(project.file("icons/app.icns"))
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSHumanReadableCopyright</key>
                        <string>Claude Persist</string>
                        <key>LSMinimumSystemVersion</key>
                        <string>12.0</string>
                    """.trimIndent()
                }
            }
        }
    }
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = true
        showCauses = true
    }
}

// The app ships only what it can use: of the icon library (11,000 icons, 38 MB) just the icons some class names,
// and Skia for this Mac's processor alone. Icons are found by reading the bundled classes, so a newly used icon
// is picked up by itself.
tasks.matching { it.name == "createDistributable" || it.name == "createReleaseDistributable" }.configureEach {
    doLast {
        val jars = outputs.files.asFileTree.matching { include("**/Contents/app/*.jar") }.files
        if (jars.isEmpty()) return@doLast
        slimIcons(jars)
        val otherArch = if (System.getProperty("os.arch") == "aarch64") "x64" else "arm64"
        jars.filter { it.name.startsWith("skiko-awt-runtime-macos") }.forEach { jar ->
            rewriteJar(jar) { !it.startsWith("libskiko-macos-$otherArch") }
        }
    }
}

fun slimIcons(jars: Set<File>) {
    val iconName = Regex("androidx/compose/material/icons/[A-Za-z0-9_/$]+")
    fun named(bytes: ByteArray) = iconName.findAll(String(bytes, Charsets.ISO_8859_1)).map { it.value + ".class" }
    val library = jars.single { it.name.startsWith("material-icons-extended") }
    val icons = ZipFile(library).use { zip ->
        zip.entries().asSequence().filter { it.name.endsWith(".class") }.associate { it.name to zip.getInputStream(it).readBytes() }
    }
    val todo = ArrayDeque<String>()
    (jars - library).forEach { jar ->
        ZipFile(jar).use { zip ->
            zip.entries().asSequence().filter { it.name.endsWith(".class") }
                .forEach { todo += named(zip.getInputStream(it).readBytes()) }
        }
    }
    val used = mutableSetOf<String>()
    while (todo.isNotEmpty()) {
        val name = todo.removeFirst()
        val bytes = icons[name] ?: continue
        if (used.add(name)) todo += named(bytes)
    }
    check(used.isNotEmpty()) { "no icon of ${library.name} is used: the search is broken" }
    rewriteJar(library) { !it.endsWith(".class") || it in used }
    logger.lifecycle("kept ${used.size} of ${icons.size} icon classes")
}

fun rewriteJar(jar: File, keep: (String) -> Boolean) {
    val slim = File(jar.parentFile, jar.name + ".slim")
    ZipFile(jar).use { from ->
        ZipOutputStream(slim.outputStream().buffered()).use { to ->
            from.entries().asSequence().filter { !it.isDirectory && keep(it.name) }.forEach { entry ->
                to.putNextEntry(ZipEntry(entry.name).apply { time = entry.time })
                from.getInputStream(entry).use { it.copyTo(to) }
                to.closeEntry()
            }
        }
    }
    check(jar.delete() && slim.renameTo(jar)) { "could not replace $jar" }
}
