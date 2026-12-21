package com.github.dm17ryk.smartaikeyboard.ui.theme

import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins

/**
 * Colors of one kind of key: the top surface, the side (skirt) under it and the legend.
 *
 * [glass] marks the see-through keys of a background (#163). Their legends are made readable on the
 * glass over the background alone, so the keycap draws no shading or gloss over their face: a bright
 * gloss or a dark rim on top could take that contrast away.
 */
data class KeyPalette(val top: Int, val side: Int, val legend: Int, val glass: Boolean = false) {
    /**
     * The face of a rimmed key (see [KeyShape.rimmed]), [darken] of the way toward the side (a press):
     * always solid. That face lies on the key's metal rim, not on the background, so the see-through
     * glass of a background's keys (#163) would show the rim's bright or dark metal under the legend,
     * which the legend was not chosen for; the solid glass color is.
     */
    fun rimmedFace(darken: Float): Int = ThemeColors.mix(top, side, darken)
}

/**
 * Colors of the whole keyboard. Pure data (ARGB ints), no Android types, so it can be tested on the JVM.
 *
 * - [letter]: letters, digits and the space bar.
 * - [function]: Shift, Delete, mode switches and other function keys.
 * - [accent]: Enter.
 */
data class KeyboardTheme(
    val id: String,
    val name: String,
    val dark: Boolean,
    val deck: Int,
    val letter: KeyPalette,
    val function: KeyPalette,
    val accent: KeyPalette,
    /** Long-press symbol shown in the corner of a letter key. */
    val hint: Int,
    /** Suggestion strip text; the strip itself is drawn on [deck]. */
    val stripText: Int,
    val popup: Int,
    val popupText: Int,
    /** Gallery section the theme is listed under. */
    val collection: String = "Essentials",
    /** More letter-key palettes spread over the keyboard by [spread]; empty means every letter uses [letter]. */
    val letters: List<KeyPalette> = emptyList(),
    val spread: Spread = Spread.ROWS,
    /** Keys are raised out of the deck by light and shadow instead of having sides. */
    val morph: Boolean = false,
    /** Rim and wall of rimmed keycaps (see [KeyShape.rimmed]). */
    val metal: Metal = Metal.CHROME,
    /** Key shape, font and case the theme is designed for; null leaves the user's own. */
    val skin: ThemeSkin? = null,
    /**
     * A skin's own colors for some kinds of key (#494), over [letter], [function] and [accent]; empty for
     * every built-in theme, which draws each kind as before.
     */
    val roles: Map<KeyRole, KeyPalette> = emptyMap(),
    /** The lines between the suggestions (#494); 0 draws them in the letters' side color, as every built-in theme. */
    val stripDivider: Int = 0,
    /**
     * Corner symbols in each key's own legend color, not a softer one (#535): a skin whose caps are lightened
     * where the symbols lie (gloss, a light face) would take a softer one under 4.5:1. False for every
     * built-in theme.
     */
    val fullHints: Boolean = false,
) {
    /** The palette of a key of [role] that would otherwise be drawn in [default]. */
    fun paletteFor(role: KeyRole, default: KeyPalette): KeyPalette = roles[role] ?: default

    enum class Spread {
        /** One palette per row, repeating. */
        ROWS,
        /** Vertical stripes: the keyboard width is split evenly between the palettes. */
        STRIPES,
        /** Colors flow smoothly from the left edge to the right edge. */
        GRADIENT,
        /** Each key picks one by its place, so the colors look scattered: a jar of mixed sweets (#494). */
        SCATTER,
    }

    /** Palette of a letter key in row [row] whose center is at [x] (0 = left edge, 1 = right edge). */
    fun letterAt(row: Int, x: Float): KeyPalette {
        if (letters.isEmpty()) return letter
        val n = letters.size
        return when (spread) {
            Spread.ROWS -> letters[((row % n) + n) % n]
            Spread.STRIPES -> letters[(x.coerceIn(0f, 1f) * n).toInt().coerceAtMost(n - 1)]
            Spread.GRADIENT -> {
                if (n == 1) return letters[0]
                val pos = x.coerceIn(0f, 1f) * (n - 1)
                val i = pos.toInt().coerceAtMost(n - 2)
                val t = pos - i
                val a = letters[i]; val b = letters[i + 1]
                val top = ThemeColors.mix(a.top, b.top, t)
                KeyPalette(top, ThemeColors.mix(a.side, b.side, t), ThemeColors.legendOn(top, ThemeColors.mix(a.legend, b.legend, t)))
            }
            Spread.SCATTER -> {
                // The same key always gets the same color; its neighbours mostly another.
                val h = (row * SCATTER_ROW + (x.coerceIn(0f, 1f) * SCATTER_STEPS).toInt() * SCATTER_COL) and 0x7FFFFFFF
                letters[h % n]
            }
        }
    }

    private companion object {
        const val SCATTER_ROW = 7
        const val SCATTER_COL = 5
        /** Places across a row told apart: more than any row has keys. */
        const val SCATTER_STEPS = 40
    }

    /** Corner-symbol color for a key drawn with [palette]. */
    fun hintFor(palette: KeyPalette): Int = when {
        fullHints -> palette.legend
        palette == letter -> hint
        else -> ThemeColors.hintOn(palette.top, palette.legend)
    }
}

/**
 * Built-in themes, as the gallery lists them. Colors are our own; every legend keeps at least 4.5:1
 * contrast (see KeyboardThemeTest). Each theme also has a side of the other brightness: see [ThemeSides].
 */
object Themes {
    val PAPER = KeyboardTheme(
        id = "paper", name = "Paper", dark = false,
        deck = 0xFFE6E2DA.toInt(),
        letter = KeyPalette(0xFFFBFAF7.toInt(), 0xFFC9C3B8.toInt(), 0xFF1F1D1A.toInt()),
        function = KeyPalette(0xFFD3CEC4.toInt(), 0xFFA9A296.toInt(), 0xFF1F1D1A.toInt()),
        accent = KeyPalette(0xFFC2410C.toInt(), 0xFF8A2E08.toInt(), 0xFFFFFFFF.toInt()),
        hint = 0xFF6B655B.toInt(), stripText = 0xFF1F1D1A.toInt(),
        popup = 0xFFFFFFFF.toInt(), popupText = 0xFF1F1D1A.toInt(),
    )

    val GRAPHITE = KeyboardTheme(
        id = "graphite", name = "Graphite", dark = true,
        deck = 0xFF1A1A19.toInt(),
        letter = KeyPalette(0xFF3A3A37.toInt(), 0xFF232321.toInt(), 0xFFF1EFE9.toInt()),
        function = KeyPalette(0xFF2B2B29.toInt(), 0xFF161615.toInt(), 0xFFE4E1D9.toInt()),
        accent = KeyPalette(0xFFC2410C.toInt(), 0xFF7C2D12.toInt(), 0xFFFFFFFF.toInt()),
        hint = 0xFFC4C0B6.toInt(), stripText = 0xFFF1EFE9.toInt(),
        popup = 0xFF4A4A46.toInt(), popupText = 0xFFFFFFFF.toInt(),
    )

    val CARBON = KeyboardTheme(
        id = "carbon", name = "Carbon", dark = true,
        deck = 0xFF000000.toInt(),
        letter = KeyPalette(0xFF1C1C1C.toInt(), 0xFF0A0A0A.toInt(), 0xFFF5F5F5.toInt()),
        function = KeyPalette(0xFF141414.toInt(), 0xFF050505.toInt(), 0xFFD8D8D8.toInt()),
        accent = KeyPalette(0xFF1D4ED8.toInt(), 0xFF1E3A8A.toInt(), 0xFFFFFFFF.toInt()),
        hint = 0xFFA3A3A3.toInt(), stripText = 0xFFF5F5F5.toInt(),
        popup = 0xFF2A2A2A.toInt(), popupText = 0xFFFFFFFF.toInt(),
    )

    val SAGE = KeyboardTheme(
        id = "sage", name = "Sage", dark = false,
        deck = 0xFFDCE3DA.toInt(),
        letter = KeyPalette(0xFFF6F8F4.toInt(), 0xFFB8C4B4.toInt(), 0xFF1E2A1F.toInt()),
        function = KeyPalette(0xFFC4D0C0.toInt(), 0xFF9AAA95.toInt(), 0xFF1E2A1F.toInt()),
        accent = KeyPalette(0xFF2F6B3A.toInt(), 0xFF1F4A28.toInt(), 0xFFFFFFFF.toInt()),
        hint = 0xFF56655A.toInt(), stripText = 0xFF1E2A1F.toInt(),
        popup = 0xFFFFFFFF.toInt(), popupText = 0xFF1E2A1F.toInt(),
    )

    val OCEAN = KeyboardTheme(
        id = "ocean", name = "Ocean", dark = true,
        deck = 0xFF0F1B2A.toInt(),
        letter = KeyPalette(0xFF22344A.toInt(), 0xFF121F2E.toInt(), 0xFFEAF2FB.toInt()),
        function = KeyPalette(0xFF1A2A3D.toInt(), 0xFF0C1724.toInt(), 0xFFCFE0F2.toInt()),
        accent = KeyPalette(0xFF38BDF8.toInt(), 0xFF0369A1.toInt(), 0xFF062033.toInt()),
        hint = 0xFFA9C0D6.toInt(), stripText = 0xFFEAF2FB.toInt(),
        popup = 0xFF2C4560.toInt(), popupText = 0xFFFFFFFF.toInt(),
    )

    val RETRO = KeyboardTheme(
        id = "retro", name = "Retro", dark = false,
        deck = 0xFFCFC6B4.toInt(),
        letter = KeyPalette(0xFFEDE6D6.toInt(), 0xFFB8AD97.toInt(), 0xFF2B2620.toInt()),
        function = KeyPalette(0xFF6F695D.toInt(), 0xFF4E493F.toInt(), 0xFFF4EFE4.toInt()),
        accent = KeyPalette(0xFFB23A2E.toInt(), 0xFF7E271F.toInt(), 0xFFFFFFFF.toInt()),
        hint = 0xFF645B4C.toInt(), stripText = 0xFF2B2620.toInt(),
        popup = 0xFFF7F2E7.toInt(), popupText = 0xFF2B2620.toInt(),
    )

    val ESSENTIALS: List<KeyboardTheme> = listOf(PAPER, GRAPHITE, CARBON, SAGE, OCEAN, RETRO)

    val ALL: List<KeyboardTheme> = ESSENTIALS + ThemeCatalog.ALL

    /** Collections in gallery order with their themes. */
    val COLLECTIONS: List<Pair<String, List<KeyboardTheme>>> =
        ALL.groupBy { it.collection }.toList()

    /** The theme [id]: a gallery theme, a skin's own theme (#494), or Graphite. */
    fun byId(id: String?): KeyboardTheme = ALL.firstOrNull { it.id == id } ?: Skins.themeById(id) ?: GRAPHITE
}
