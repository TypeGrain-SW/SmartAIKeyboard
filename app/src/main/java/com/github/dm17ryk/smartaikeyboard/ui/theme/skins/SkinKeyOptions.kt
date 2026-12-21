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
        val enter = theme.paletteFor(KeyRole.ENTER, theme.accent)
        val letter = theme.letter
        if (distance(enter.top, letter.top) >= MIN_ACCENT_DE) return enter
        return KeyPalette(top = letter.legend, side = ThemeColors.darken(letter.legend, SWAPPED_SIDE), legend = letter.top)
    }

    /**
     * Glowing letters under a skin: [own] (the skin's glow, #478) in its colour, at least [GLOW_DP] wide; for a
     * skin without one, its [legend] colour round the letters.
     */
    fun legendGlow(own: LegendGlow?, legend: Int): LegendGlow =
        own?.let { it.copy(radiusDp = maxOf(it.radiusDp, GLOW_DP)) }
            ?: LegendGlow((legend and 0x00FFFFFF) or (GLOW_ALPHA shl 24), GLOW_DP)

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
