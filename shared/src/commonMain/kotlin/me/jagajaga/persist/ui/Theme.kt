package me.jagajaga.persist.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The looks the app can wear, as Settings offers them. */
enum class ThemeChoice(val id: String, val label: String, val scheme: Scheme) {
    Light("light", "Light", Schemes.Light),
    VsDark("vs-dark", "Dark (Visual Studio)", Schemes.VsDark);

    companion object {
        /** A stored id back to its theme; nothing stored, or an id from a later version, is Light. */
        fun of(id: String?): ThemeChoice = entries.firstOrNull { it.id == id } ?: Light
    }
}

/**
 * Every colour the app paints with, by role. Nothing outside this file names
 * a colour of its own (ThemeGuardTest fails the build if one does): a new
 * role goes here, with a value in each scheme.
 */
@Immutable
data class Scheme(
    val dark: Boolean,
    /** Behind everything: the editor. */
    val page: Color,
    /** Cards, bars, sheets: what sits on the page. */
    val surface: Color,
    val text: Color,
    /** Icons that name no colour of their own. */
    val icon: Color,
    val muted: Color,
    val faint: Color,
    val border: Color,
    /** The lightest divider, between rows of one card. */
    val hairline: Color,
    /** Links, selected icons, the blue of "this one". */
    val accent: Color,
    /** Selected or new, behind text. */
    val accentSoft: Color,
    /** A quoted paragraph, and the bar down its left. */
    val quoteBg: Color,
    val quoteBar: Color,
    /** The edge of something accentSoft. */
    val accentBorder: Color,
    /** The focus border: your own messages, the composer. */
    val focus: Color,
    /** A primary button, the send button, a pill that is on. */
    val button: Color,
    /** The sidebar and the status bar of a desktop window. */
    val sidebar: Color,
    /** Where you are, in the sidebar. */
    val sidebarSelected: Color,
    val sidebarSelectedText: Color,
    /** A field on the sidebar. */
    val field: Color,
    /** A row under the mouse. */
    val hover: Color,
    /** Text and icons on button, and on badge. */
    val onButton: Color,
    /** A count that waits on you, as a filled dot. */
    val badge: Color,
    val ok: Color,
    val okSoft: Color,
    val error: Color,
    val errorSoft: Color,
    val warn: Color,
    /** Text on a button filled with warn. */
    val onWarn: Color,
    /** A warning behind text: offline, a decision waiting on you. */
    val warnSoft: Color,
    /** Text on warnSoft. */
    val warnText: Color,
    val codeBg: Color,
    /** An empty meter, the track of a segmented switch. */
    val track: Color,
    /** A switch that is off: its thumb and edge. */
    val switchOff: Color,
    /** The grab handle on a sheet. */
    val handle: Color,
    /** Over the page behind a sheet. */
    val scrim: Color,
    /** A task's stage under way, still to come, and waiting. */
    val stageNow: Color,
    val stageTodo: Color,
    val waiting: Color,
    /** The open task's card. */
    val openBg: Color,
    /** An edit's removed and added lines. */
    val diffDelBg: Color,
    val diffDelText: Color,
    val diffAddBg: Color,
    val diffAddText: Color,
    /** Source files: the line numbers and the line a link pointed at. */
    val lineNumber: Color,
    val lineMark: Color,
    /** One colour per subagent, the same name always the same colour. */
    val agents: List<Color>,
)

/** Pictures and video are shown on black whatever the theme, as every phone gallery does. */
object Media {
    val bg = Color(0xFF000000)
    val fg = Color(0xFFFFFFFF)
    /** Controls and the play button over a picture. */
    val scrim = Color(0x99000000)
    /** Behind a PDF page: paper. */
    val paper = Color(0xFFFFFFFF)
}

object Schemes {
    /**
     * The panel's look, carried over: the same light editor surface, the blue
     * focus border on your own messages and the composer, white tool cards
     * with a green status dot, and quiet grey turn footers.
     */
    val Light = Scheme(
        dark = false,
        page = Color(0xFFF8F8F8),
        surface = Color(0xFFFFFFFF),
        text = Color(0xFF1F1F1F),
        icon = Color(0xFF000000), // Compose's default content colour, which the light app always had
        muted = Color(0xFF6B6B6B),
        faint = Color(0xFF9A9A9A),
        border = Color(0xFFDADADA),
        hairline = Color(0xFFECECEC),
        accent = Color(0xFF1E6FD9),
        accentSoft = Color(0xFFE8F0FC),
        quoteBg = Color(0xFFE8F0FC),
        quoteBar = Color.Transparent,
        accentBorder = Color(0xFFB9D3F5),
        focus = Color(0xFF1E6FD9),
        button = Color(0xFF1E6FD9),
        sidebar = Color(0xFFEFEFF1),
        sidebarSelected = Color(0xFFD5E4F9),
        sidebarSelectedText = Color(0xFF123E7C),
        field = Color(0xFFFFFFFF),
        hover = Color(0xFFE3E3E6),
        onButton = Color(0xFFFFFFFF),
        badge = Color(0xFFC62828),
        ok = Color(0xFF2E7D32),
        okSoft = Color(0xFFE8F5E9),
        error = Color(0xFFC62828),
        errorSoft = Color(0xFFFDECEA),
        warn = Color(0xFFB26A00),
        onWarn = Color(0xFFFFFFFF),
        warnSoft = Color(0xFFFFF4E5),
        warnText = Color(0xFF6F4200),
        codeBg = Color(0xFFF2F2F2),
        track = Color(0xFFEDEDED),
        switchOff = Color(0xFFDADADA), // the outline Material has always drawn it in here
        handle = Color(0xFFCDD0D5),
        scrim = Color(0x52000000),
        stageNow = Color(0xFF9CC3F2),
        stageTodo = Color(0xFFE3E5E8),
        waiting = Color(0xFFAEB4BD),
        openBg = Color(0xFFFBFCFE),
        diffDelBg = Color(0xFFFDECEC),
        diffDelText = Color(0xFFB3261E),
        diffAddBg = Color(0xFFE8F5E9),
        diffAddText = Color(0xFF1B5E20),
        lineNumber = Color(0xFF9E9E9E),
        lineMark = Color(0x33FFD54F),
        agents = listOf(
            Color(0xFF2E7D32), Color(0xFF6A1B9A), Color(0xFFC2185B), Color(0xFF00838F),
            Color(0xFFEF6C00), Color(0xFF283593), Color(0xFF558B2F), Color(0xFF8D6E63),
        ),
    )

    /**
     * VS Code's "Dark (Visual Studio)" (theme id "Visual Studio Dark",
     * theme-defaults/themes/dark_vs.json), with the workbench's dark defaults
     * for what that file leaves out, as VS Code 1.149 ships them. Each value
     * names its VS Code colour; a translucent one is flattened onto the
     * background it is drawn on (said where it is).
     */
    val VsDark = Scheme(
        dark = true,
        page = Color(0xFF1E1E1E), // editor.background
        surface = Color(0xFF252526), // sideBar.background, editorWidget.background, menu.background
        text = Color(0xFFD4D4D4), // editor.foreground
        icon = Color(0xFFC5C5C5), // icon.foreground
        muted = Color(0xFF989898), // descriptionForeground: foreground #CCCCCC at 70% on #1E1E1E
        faint = Color(0xFF757575), // disabledForeground #CCCCCC80 on #1E1E1E
        border = Color(0xFF454545), // menu.border, menu.separatorBackground
        hairline = Color(0xFF303031), // widget.border, editorGroupHeader.tabsBorder
        accent = Color(0xFF3794FF), // textLink.foreground
        accentSoft = Color(0xFF04395E), // list.activeSelectionBackground
        quoteBg = Color(0xFF222222), // textBlockQuote.background
        quoteBar = Color(0xFF114E77), // textBlockQuote.border #007ACC80 on #222222
        accentBorder = Color(0xFF007ACC), // inputValidation.infoBorder, activityBarBadge.background
        focus = Color(0xFF007FD4), // focusBorder
        button = Color(0xFF0E639C), // button.background
        sidebar = Color(0xFF252526), // sideBar.background
        sidebarSelected = Color(0xFF04395E), // list.activeSelectionBackground
        sidebarSelectedText = Color(0xFFFFFFFF), // list.activeSelectionForeground
        field = Color(0xFF3C3C3C), // input.background
        hover = Color(0xFF2A2D2E), // list.hoverBackground
        onButton = Color(0xFFFFFFFF), // button.foreground
        badge = Color(0xFFBE1100), // inputValidation.errorBorder: white on errorForeground would not read
        ok = Color(0xFF89D185), // charts.green
        okSoft = Color(0xFF373D29), // diffEditor.insertedLineBackground #9BB95533 on #1E1E1E
        error = Color(0xFFF48771), // errorForeground
        errorSoft = Color(0xFF5A1D1D), // inputValidation.errorBackground
        warn = Color(0xFFCCA700), // editorWarning.foreground
        onWarn = Color(0xFF1E1E1E), // editor.background: white on #CCA700 would not read
        warnSoft = Color(0xFF352A05), // inputValidation.warningBackground
        warnText = Color(0xFFCCCCCC), // foreground (inputValidation.warningForeground is unset)
        codeBg = Color(0xFF2D2D2D), // tab.inactiveBackground
        track = Color(0xFF3C3C3C), // input.background
        switchOff = Color(0xFF989898), // descriptionForeground: the border colour would vanish on the track
        handle = Color(0xFF5A5A5A), // editorRuler.foreground
        scrim = Color(0x99000000),
        stageNow = Color(0xFF007ACC), // statusBar.background, progress blue
        stageTodo = Color(0xFF3C3C3C), // input.background
        waiting = Color(0xFF858585), // editorLineNumber.foreground
        openBg = Color(0xFF2A2D2E), // list.hoverBackground
        diffDelBg = Color(0xFF4B1818), // diffEditor.removedLineBackground #FF000033 on #1E1E1E
        diffDelText = Color(0xFFF48771), // errorForeground
        diffAddBg = Color(0xFF373D29), // diffEditor.insertedLineBackground #9BB95533 on #1E1E1E
        diffAddText = Color(0xFF89D185), // charts.green
        lineNumber = Color(0xFF858585), // editorLineNumber.foreground
        lineMark = Color(0x26ADD6FF), // editor.selectionHighlightBackground
        // The theme's own token colours and the workbench chart colours, in the light list's hue order.
        agents = listOf(
            Color(0xFF89D185), Color(0xFFB180D7), Color(0xFFC586C0), Color(0xFF9CDCFE),
            Color(0xFFD18616), Color(0xFF569CD6), Color(0xFFB5CEA8), Color(0xFFD7BA7D),
        ),
    )

    /** The scheme a highlighted file's own background belongs with: an older server colours in Light+ whatever was asked. */
    fun forBackground(bg: Color): Scheme = if (bg.luminance() < 0.3f) VsDark else Light
}

/**
 * The colours in use. Every role reads the current theme from Compose state,
 * so choosing another theme repaints every screen without a restart.
 */
object Palette {
    var theme: ThemeChoice by mutableStateOf(ThemeChoice.Light)
    val scheme: Scheme get() = theme.scheme

    val dark get() = scheme.dark
    val page get() = scheme.page
    val surface get() = scheme.surface
    val text get() = scheme.text
    val icon get() = scheme.icon
    val quoteBg get() = scheme.quoteBg
    val quoteBar get() = scheme.quoteBar
    val muted get() = scheme.muted
    val faint get() = scheme.faint
    val border get() = scheme.border
    val hairline get() = scheme.hairline
    val accent get() = scheme.accent
    val accentSoft get() = scheme.accentSoft
    val accentBorder get() = scheme.accentBorder
    val focus get() = scheme.focus
    val button get() = scheme.button
    val sidebar get() = scheme.sidebar
    val hover get() = scheme.hover
    val sidebarSelected get() = scheme.sidebarSelected
    val sidebarSelectedText get() = scheme.sidebarSelectedText
    val field get() = scheme.field
    val onButton get() = scheme.onButton
    val badge get() = scheme.badge
    val onWarn get() = scheme.onWarn
    val ok get() = scheme.ok
    val okSoft get() = scheme.okSoft
    val error get() = scheme.error
    val errorSoft get() = scheme.errorSoft
    val warn get() = scheme.warn
    val warnSoft get() = scheme.warnSoft
    val warnText get() = scheme.warnText
    val codeBg get() = scheme.codeBg
    val track get() = scheme.track
    val switchOff get() = scheme.switchOff
    val handle get() = scheme.handle
    /** A desktop dims what is behind a window only enough to set it apart. */
    val scrim get() = if (Form.desktop) scheme.scrim.copy(alpha = if (dark) 0.4f else 0.2f) else scheme.scrim
    val stageNow get() = scheme.stageNow
    val stageTodo get() = scheme.stageTodo
    val waiting get() = scheme.waiting
    val openBg get() = scheme.openBg
    val diffDelBg get() = scheme.diffDelBg
    val diffDelText get() = scheme.diffDelText
    val diffAddBg get() = scheme.diffAddBg
    val diffAddText get() = scheme.diffAddText
    val agents get() = scheme.agents

    /** The name Shiki knows the matching editor theme by, for source files. */
    val codeTheme: String get() = if (dark) "dark-vs" else "light-plus"
}

val Mono = FontFamily.Monospace

/** Text styles; read each time, so their colours follow the theme. */
object Type {
    val body get() = sized(15, 22, desk = 14, deskLine = 21, Palette.text)
    val small get() = sized(13, 18, desk = 13, deskLine = 18, Palette.muted)
    val tiny get() = sized(12, 16, desk = 11, deskLine = 15, Palette.faint)
    val code get() = sized(13, 19, desk = 12, deskLine = 18, Palette.text).copy(fontFamily = Mono)
    val title get() = sized(16, 22, desk = 14, deskLine = 20, Palette.text)

    /** A phone is read at arm's length; a desktop's text is a little smaller and closer set. */
    private fun sized(size: Int, line: Int, desk: Int, deskLine: Int, color: Color) =
        if (Form.desktop) TextStyle(fontSize = desk.sp, lineHeight = deskLine.sp, color = color)
        else TextStyle(fontSize = size.sp, lineHeight = line.sp, color = color)
}

/** Material's colours for a scheme: switches, dialogs, sheets, menus and fields take theirs from here. */
fun materialColors(s: Scheme): ColorScheme = if (!s.dark) {
    // Exactly what the light app has always passed.
    lightColorScheme(
        primary = s.accent,
        onPrimary = s.onButton,
        background = s.page,
        surface = s.surface,
        onSurface = s.text,
        onBackground = s.text,
        error = s.error,
        outline = s.border,
    ).let {
        // A desktop's menus and dialogs are plain, without Material's own lilac.
        if (!Form.desktop) it else it.copy(
            onSurfaceVariant = s.muted,
            surfaceVariant = s.track,
            surfaceTint = s.surface,
            surfaceContainerLow = s.surface,
            surfaceContainer = s.surface,
            surfaceContainerHigh = s.surface,
            surfaceContainerHighest = s.track,
            outlineVariant = s.hairline,
        )
    }
} else {
    darkColorScheme(
        primary = s.accent,
        onPrimary = s.onButton,
        primaryContainer = s.button,
        onPrimaryContainer = s.onButton,
        secondary = s.accent,
        onSecondary = s.onButton,
        // The navigation bar's pill: the selected list row.
        secondaryContainer = s.accentSoft,
        onSecondaryContainer = s.onButton,
        tertiary = s.accent,
        onTertiary = s.onButton,
        background = s.page,
        onBackground = s.text,
        surface = s.surface,
        onSurface = s.text,
        surfaceVariant = s.track,
        onSurfaceVariant = s.muted,
        // Dialogs, sheets and menus: VS Code draws every widget on #252526.
        surfaceTint = s.surface,
        surfaceBright = s.surface,
        surfaceDim = s.page,
        surfaceContainerLowest = s.page,
        surfaceContainerLow = s.surface,
        surfaceContainer = s.surface,
        surfaceContainerHigh = s.surface,
        surfaceContainerHighest = s.track,
        inverseSurface = s.text,
        inverseOnSurface = s.page,
        inversePrimary = s.button,
        error = s.error,
        onError = s.page,
        errorContainer = s.errorSoft,
        onErrorContainer = s.text,
        outline = s.border,
        outlineVariant = s.hairline,
        scrim = s.scrim,
    )
}

/** Dialogs, menus and fields on a desktop: smaller corners and text than a phone's. */
private val DeskShapes = androidx.compose.material3.Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
)
private val DeskTypography = androidx.compose.material3.Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.sp),
        bodySmall = bodySmall.copy(fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp),
    )
}

@Composable
fun PersistTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = materialColors(Palette.scheme),
        shapes = if (Form.desktop) DeskShapes else MaterialTheme.shapes,
        typography = if (Form.desktop) DeskTypography else MaterialTheme.typography,
    ) {
        // Icons outside any Material surface take this, not Compose's black.
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides Palette.icon,
            // A finger needs 48 dp to hit; a mouse does not.
            androidx.compose.material3.LocalMinimumInteractiveComponentSize provides if (Form.desktop) 0.dp else 48.dp,
            content = content,
        )
    }
}
