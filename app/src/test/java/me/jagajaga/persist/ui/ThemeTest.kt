package me.jagajaga.persist.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    @After fun reset() { Palette.theme = ThemeChoice.Light }

    @Test
    fun `a stored id comes back as its theme, and nothing or nonsense is Light`() {
        for (choice in ThemeChoice.entries) assertEquals(choice, ThemeChoice.of(choice.id))
        assertEquals(ThemeChoice.Light, ThemeChoice.of(null))
        assertEquals(ThemeChoice.Light, ThemeChoice.of("solarized"))
        // The ids are what Settings has stored on phones: renaming one would reset everyone's choice.
        assertEquals(listOf("light", "vs-dark"), ThemeChoice.entries.map { it.id })
        assertEquals("Dark (Visual Studio)", ThemeChoice.VsDark.label)
    }

    @Test
    fun `every role and text style follows the chosen theme`() {
        Palette.theme = ThemeChoice.Light
        assertEquals(Color(0xFFF8F8F8), Palette.page)
        assertEquals(Schemes.Light.text, Type.body.color)
        assertEquals("light-plus", Palette.codeTheme)
        Palette.theme = ThemeChoice.VsDark
        assertEquals(Color(0xFF1E1E1E), Palette.page)
        assertEquals(Schemes.VsDark.text, Type.body.color)
        assertEquals(Schemes.VsDark.muted, Type.small.color)
        assertEquals("dark-vs", Palette.codeTheme)
        assertTrue(materialColors(Palette.scheme).background == Schemes.VsDark.page)
    }

    @Test
    fun `Light is the look the app always had`() {
        with(Schemes.Light) {
            assertEquals(
                listOf(0xFFF8F8F8, 0xFFFFFFFF, 0xFF1F1F1F, 0xFF6B6B6B, 0xFF9A9A9A, 0xFFDADADA, 0xFF1E6FD9, 0xFFE8F0FC,
                    0xFF2E7D32, 0xFFE8F5E9, 0xFFC62828, 0xFFFDECEA, 0xFFB26A00, 0xFFF2F2F2).map { Color(it) },
                listOf(page, surface, text, muted, faint, border, accent, accentSoft, ok, okSoft, error, errorSoft, warn, codeBg),
            )
        }
    }

    @Test
    fun `Dark (Visual Studio) wears VS Code's own colours`() {
        with(Schemes.VsDark) {
            assertEquals(Color(0xFF1E1E1E), page) // editor.background
            assertEquals(Color(0xFF252526), surface) // sideBar / editorWidget / menu
            assertEquals(Color(0xFFD4D4D4), text) // editor.foreground
            assertEquals(Color(0xFF3794FF), accent) // textLink.foreground
            assertEquals(Color(0xFF007FD4), focus) // focusBorder
            assertEquals(Color(0xFF0E639C), button) // button.background
            assertEquals(Color(0xFF04395E), accentSoft) // list.activeSelectionBackground
            assertEquals(Color(0xFFF48771), error) // errorForeground
            assertEquals(Color(0xFFCCA700), warn) // editorWarning.foreground
            assertEquals(Color(0xFF3C3C3C), track) // input.background
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    /** What has to read, on what it sits on; WCAG AA is 4.5 for text, 3 for marks and large text. */
    @Test
    fun `text reads on everything it is drawn on, in both themes`() {
        for (s in listOf(Schemes.Light, Schemes.VsDark)) {
            val name = if (s.dark) "dark" else "light"
            for (bg in listOf(s.page, s.surface, s.codeBg)) {
                assertTrue("$name text", contrast(s.text, bg) >= 7f)
                assertTrue("$name muted", contrast(s.muted, bg) >= 4.5f)
            }
            // Links: VS Code's #3794FF on its pills (#2D2D2D) is 4.4, as on its own inline code.
            for (bg in listOf(s.page, s.surface)) assertTrue("$name accent", contrast(s.accent, bg) >= 4.5f)
            assertTrue("$name accent on code", contrast(s.accent, s.codeBg) >= 4.3f)
            assertTrue("$name text on accentSoft", contrast(s.text, s.accentSoft) >= 4.5f)
            assertTrue("$name warnText on warnSoft", contrast(s.warnText, s.warnSoft) >= 4.5f)
            assertTrue("$name text on errorSoft", contrast(s.text, s.errorSoft) >= 4.5f)
            assertTrue("$name onButton on button", contrast(s.onButton, s.button) >= 4.5f)
            assertTrue("$name onButton on badge", contrast(s.onButton, s.badge) >= 4.5f)
            assertTrue("$name onWarn on warn", contrast(s.onWarn, s.warn) >= 3.5f)
            assertTrue("$name removed lines", contrast(s.diffDelText, s.diffDelBg) >= 4.5f)
            assertTrue("$name added lines", contrast(s.diffAddText, s.diffAddBg) >= 4.5f)
            // Light's orange (#EF6C00) has always been 2.9; the dark list is held to 3.
            for (a in s.agents) assertTrue("$name agent colour $a", contrast(a, s.page) >= if (s.dark) 3f else 2.8f)
            for (bg in listOf(s.page, s.surface)) assertTrue("$name faint", contrast(s.faint, bg) >= 2.5f)
        }
    }

    @Test
    fun `source line marks go with the code's own background, whatever the app wears`() {
        assertEquals(Schemes.VsDark, Schemes.forBackground(Color(0xFF1E1E1E)))
        assertEquals(Schemes.Light, Schemes.forBackground(Color(0xFFFFFFFF)))
    }
}
