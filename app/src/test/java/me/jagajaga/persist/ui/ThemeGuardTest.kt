package me.jagajaga.persist.ui

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every colour lives in Theme.kt, by role, with a value in each theme. A
 * colour written anywhere else is one the dark theme cannot reach: it stays
 * light on a dark screen (or the reverse), which is exactly what the owner
 * finds first. Add a role to [Scheme] instead.
 */
class ThemeGuardTest {
    private val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.toList()

    /** A fixed colour by any of the ways Kotlin on Android can write one. */
    private val fixedColour = Regex(
        """Color\(\s*0x|Color\.(White|Black|Red|Green|Blue|Gray|LightGray|DarkGray|Yellow|Cyan|Magenta)\b|""" +
            """graphics\.Color\.(WHITE|BLACK|RED|GREEN|BLUE|GRAY|LTGRAY|DKGRAY|YELLOW|CYAN|MAGENTA)\b|parseColor\(|\bColor\(\s*(red|0\.|[0-9]+f?\s*,)""",
    )

    /**
     * Files that may still name a colour, and why. Theme.kt is the palette;
     * nothing else needs to: pictures on black and PDF paper are [Media] roles there.
     */
    private val allowed = mapOf(
        "ui/Theme.kt" to "the palette itself",
    )

    @Test
    fun `no colour is named outside the palette`() {
        assertTrue("sources not found from ${File(".").absolutePath}", sources.size > 20)
        val offenders = sources
            .filter { f -> allowed.keys.none { f.invariantSeparatorsPath.endsWith("persist/$it") } }
            .flatMap { f ->
                f.readLines().mapIndexedNotNull { i, line ->
                    if (fixedColour.containsMatchIn(line.substringBefore("//"))) "${f.path}:${i + 1}: ${line.trim()}" else null
                }
            }
        assertEquals("give these a role in Theme.kt's Scheme", emptyList<String>(), offenders)
    }

    @Test
    fun `the guard sees each way of naming a colour`() {
        for (line in listOf(
            "Color(0xFFEEEEEE)", "tint = Color.White", "Color.Black", "android.graphics.Color.WHITE",
            "AndroidColor.parseColor(\"#fff\")", "Color(red = 1f, green = 0f, blue = 0f)", "Color(0.5f, 0.5f, 0.5f)",
        )) assertTrue(line, fixedColour.containsMatchIn(line))
        for (line in listOf("Color.Transparent", "Color.Unspecified", "AndroidColor.TRANSPARENT", "Palette.text", "colors = ButtonDefaults"))
            assertTrue(line, !fixedColour.containsMatchIn(line))
    }

    /** The launch screen is drawn from resources before any code runs: it must be each theme's page. */
    @Test
    fun `the launch window is each theme's page colour`() {
        fun windowColour(file: String, item: String): String =
            Regex("""name="android:$item">#([0-9A-Fa-f]{8})<""").find(File(file).readText())!!.groupValues[1].uppercase()
        fun argb(c: androidx.compose.ui.graphics.Color) = "%08X".format(c.toArgb())
        assertEquals(argb(Schemes.Light.page), windowColour("src/main/res/values/themes.xml", "statusBarColor"))
        assertEquals(argb(Schemes.VsDark.page), windowColour("src/main/res/values-night-v31/themes.xml", "statusBarColor"))
        assertEquals(argb(Schemes.VsDark.page), windowColour("src/main/res/values-night-v31/themes.xml", "windowSplashScreenBackground"))
    }
}
