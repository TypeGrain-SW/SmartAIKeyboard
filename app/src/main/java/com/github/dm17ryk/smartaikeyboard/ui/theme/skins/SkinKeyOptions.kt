package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Glowing letters and accent Shift and Delete under a worn skin (#623), in the skin's own colours: never the
 * app's accent or the spectrum of a plain theme. Pure colour math on the skin's theme, testable on the JVM.
 */
object SkinKeyOptions {
    /**
     * How far (CIE76 ΔE) the skin's Enter must stand out from its letters to be its accent. Smoked amber's
     * Enter (ΔE 8) is only a shade off its letters; Mint chrome's deeper mint (11), Holo HUD's and Blueprint's
     * (16, 17) are colours of their own.
     */
    const val MIN_ACCENT_DE = 10.0

    /** Glowing letters under a skin without a glow of its own: this wide, at this strength (as the full backlight's). */
    const val GLOW_DP = 4f
    private const val GLOW_ALPHA = 0xBF

    /**
     * The palette of accent Shift and Delete under a skin whose theme is [theme]: its Enter's, as the skin
     * draws Enter ([KeyRole.ENTER]'s own colours, else its accent), when that stands out from the letters
     * ([MIN_ACCENT_DE]). A skin whose Enter is the letters' colour (Laser, Phosphor, Black chrome, Soap bubbles,
     * Smoked amber, the gold and the silver New Year keys) has no accent of its own: its letters' two colours swap, the
     * legend's colour as the face and the face's as the legend, so the keys stand out in the skin's colours
     * and keep the letters' contrast.
     */
    fun accent(theme: KeyboardTheme): KeyPalette {
        if (takesEnter(theme)) return enterOf(theme)
        val letter = theme.letter
        return KeyPalette(top = letter.legend, side = ThemeColors.darken(letter.legend, SWAPPED_SIDE), legend = letter.top)
    }

    /**
     * Whether accent Shift and Delete under a skin of [theme] are its Enter: its colours ([accent]) and its cap
     * effects, a picture skin's Enter glass or a Watch dial's green dial instead of the letters' (their outline,
     * decorations and New Year pictures stay their own). Otherwise they keep the letters' cap in swapped colours.
     */
    fun takesEnter(theme: KeyboardTheme): Boolean = distance(enterOf(theme).top, theme.letter.top) >= MIN_ACCENT_DE

    private fun enterOf(theme: KeyboardTheme): KeyPalette = theme.paletteFor(KeyRole.ENTER, theme.accent)

    /**
     * [palette] (an accent Shift or Delete's, [accent]) with a legend that reads on its face as the skin of
     * [theme] and [effects] draws it, wearing [capRole]'s cap: a see-through face ([CapEffect.Translucent],
     * Laser's disc, Parchment's paper) shows mostly the deck under a hint of its colour. The palette's own legend
     * when it keeps [MIN_LEGEND_CONTRAST] there, else the first of the letters' legend, the letters' face, white
     * and black that does, else the one that stands out most.
     */
    fun readable(palette: KeyPalette, theme: KeyboardTheme, effects: KeyEffects, capRole: KeyRole): KeyPalette {
        val face = faceAsDrawn(palette, theme, effects, capRole)
        if (ThemeColors.contrast(palette.legend, face) >= MIN_LEGEND_CONTRAST) return palette
        val choices = listOf(theme.letter.legend, theme.letter.top, WHITE, BLACK)
        val legend = choices.firstOrNull { ThemeColors.contrast(it, face) >= MIN_LEGEND_CONTRAST }
            ?: choices.maxBy { ThemeColors.contrast(it, face) }
        return palette.copy(legend = legend)
    }

    /** The colour [palette]'s face shows under a skin's [capRole] cap: its top, or through a clear one mostly the deck. */
    fun faceAsDrawn(palette: KeyPalette, theme: KeyboardTheme, effects: KeyEffects, capRole: KeyRole): Int {
        val clear = effects.capsFor(capRole).filterIsInstance<CapEffect.Translucent>().firstOrNull() ?: return palette.top
        return ThemeColors.mix(theme.deck or OPAQUE, palette.top or OPAQUE, clear.alpha * (palette.top ushr 24) / 255f)
    }

    /** The contrast an accent key's legend keeps on its face as drawn (WCAG AA for text). */
    const val MIN_LEGEND_CONTRAST = 4.5
    private const val OPAQUE = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()

    /**
     * Glowing letters under a skin of [theme], whose letters are [legend] on their face: [own] (the skin's glow,
     * #478) in its colour, at least [GLOW_DP] wide. A skin without one glows in its accent (its Enter's face)
     * when that is lighter than the letters' face, else in the letters' colour when they are light. A glow is
     * light round a letter, never a dark halo: dark letters on a light skin whose accent is no lighter than their
     * face (a typewriter's ink on mint or cream) glow in their face's colour paled toward white ([PALE]).
     */
    fun legendGlow(own: LegendGlow?, theme: KeyboardTheme, legend: Int): LegendGlow {
        if (own != null) return own.copy(radiusDp = maxOf(own.radiusDp, GLOW_DP))
        val face = theme.letter.top
        val accent = enterOf(theme).top
        val color = when {
            ThemeColors.luminance(accent) > ThemeColors.luminance(face) -> accent
            ThemeColors.isLight(legend) -> legend
            else -> ThemeColors.lighten(face or OPAQUE, PALE)
        }
        return LegendGlow((color and 0x00FFFFFF) or (GLOW_ALPHA shl 24), GLOW_DP)
    }

    /** How far toward white the glow round dark letters pales their face's colour. */
    const val PALE = 0.7f

    /** The CIE76 distance between two colours, alpha left out. */
    fun distance(a: Int, b: Int): Double {
        val x = lab(a)
        val y = lab(b)
        return sqrt((x[0] - y[0]).pow(2) + (x[1] - y[1]).pow(2) + (x[2] - y[2]).pow(2))
    }

    private fun lab(c: Int): DoubleArray {
        fun lin(shift: Int): Double {
            val v = ((c shr shift) and 0xFF) / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        val r = lin(16); val g = lin(8); val b = lin(0)
        val x = (0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047
        val y = 0.2126 * r + 0.7152 * g + 0.0722 * b
        val z = (0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883
        fun f(t: Double) = if (t > 0.008856) cbrt(t) else 7.787 * t + 16.0 / 116.0
        return doubleArrayOf(116 * f(y) - 16, 500 * (f(x) - f(y)), 200 * (f(y) - f(z)))
    }

    /** How much darker a swapped accent's side is than its face. */
    private const val SWAPPED_SIDE = 0.25f
}
