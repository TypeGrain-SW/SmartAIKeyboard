package com.github.dm17ryk.smartaikeyboard.ui.theme

import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins

/**
 * Light or dark look of the keyboard (#46). [SYSTEM] follows the phone's dark mode; [AMOLED] is the
 * dark look with a pure black background, for OLED screens.
 */
enum class ThemeMode(val title: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED");

    /** Whether this mode wants the dark look while the phone's dark mode is [systemNight]. */
    fun night(systemNight: Boolean): Boolean = when (this) {
        SYSTEM -> systemNight
        LIGHT -> false
        DARK, AMOLED -> true
    }

    companion object {
        fun byName(name: String?): ThemeMode = entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

/**
 * What the [ThemeMode] does to a theme. Pure: no Android types, so it is tested on the JVM.
 *
 * Every gallery theme has a light and a dark side (#311, see [ThemeSides]), and the mode shows the side
 * it asks for ([ThemeMode.night]). Material You is built light or dark by [DynamicTheme] instead. With
 * [ThemeMode.AMOLED], the dark side is then made darker still: see [amoled]. The keys made for a
 * background (#163) follow the background, not the mode.
 */
object ThemeModes {
    /** Light and dark sides of one design that are two gallery themes, by theme id: light first. */
    val PAIRS: List<Pair<String, String>> = listOf(
        "paper" to "graphite",
        "snow" to "ink",
        "cloud" to "midnight",
        "ivory_brass" to "slate_bronze",
    )

    /** How much darker AMOLED draws a key with a light legend: halfway to black. */
    const val AMOLED_KEY_DARKEN = 0.5f

    private const val BLACK = 0xFF000000.toInt()

    /**
     * The mode for a style saved before modes existed, with theme id [themeId], that draws that theme
     * exactly as before: a dark theme is kept by [ThemeMode.DARK], a light one by [ThemeMode.LIGHT].
     * Material You already followed the phone and the keys of a background (#163) do not change, so
     * they get [ThemeMode.SYSTEM], as does a new install (no saved theme, [themeId] null). An unknown
     * id loads as [Themes.byId]'s fallback, and keeps that one's side.
     */
    fun keepingLook(themeId: String?): ThemeMode = when {
        themeId == null || themeId == DynamicTheme.ID || themeId.startsWith(BackdropKeys.PREFIX) -> ThemeMode.SYSTEM
        Themes.byId(themeId).dark -> ThemeMode.DARK
        else -> ThemeMode.LIGHT
    }

    /** The theme shown for the chosen [theme] in [mode] while the phone's dark mode is [systemNight]. */
    fun resolve(theme: KeyboardTheme, mode: ThemeMode, systemNight: Boolean): KeyboardTheme {
        val shown = variant(theme, mode.night(systemNight))
        return if (mode == ThemeMode.AMOLED) amoled(shown) else shown
    }

    /** The [night] side of [theme] (see [ThemeSides]); a theme outside the gallery is shown as it is. */
    fun variant(theme: KeyboardTheme, night: Boolean): KeyboardTheme {
        if (theme.dark == night) return theme
        val (light, dark) = ThemeSides.of(theme) ?: return theme
        return if (night) dark else light
    }

    /**
     * [theme] for an OLED screen: the background pure black, and every letter and function key whose
     * legend is lighter than the key darkened by [AMOLED_KEY_DARKEN], so the legends stand out more,
     * not less. Keys with a dark legend (bright keys), Enter (the theme's accent color) and all legends
     * stay as they are. Light themes are left alone (black behind light keys is not their design), and
     * so are the keys made for a background (#163), which is drawn instead of the black.
     */
    fun amoled(theme: KeyboardTheme): KeyboardTheme {
        // A skin's theme (#494) keeps its own deck and keys: they are drawn together.
        if (!theme.dark || theme.id.startsWith(BackdropKeys.PREFIX) || theme.id.startsWith(Skins.THEME_PREFIX)) return theme
        return theme.copy(
            deck = BLACK,
            letter = darker(theme.letter),
            function = darker(theme.function),
            letters = theme.letters.map(::darker),
            stripText = ThemeColors.legendOn(BLACK, theme.stripText),
        )
    }

    /** [p] darkened if its legend is the lighter of the two; glass keys are never changed. */
    private fun darker(p: KeyPalette): KeyPalette {
        if (p.glass || ThemeColors.luminance(p.legend) <= ThemeColors.luminance(p.top)) return p
        return p.copy(top = ThemeColors.darken(p.top, AMOLED_KEY_DARKEN), side = ThemeColors.darken(p.side, AMOLED_KEY_DARKEN))
    }
}
