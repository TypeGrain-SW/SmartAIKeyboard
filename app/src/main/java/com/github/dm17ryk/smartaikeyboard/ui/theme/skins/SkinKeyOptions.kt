package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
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
    fun readable(palette: KeyPalette, theme: KeyboardTheme, effects: KeyEffects, capRole: KeyRole, shape: KeyShape): KeyPalette {
        val face = faceAsDrawn(palette, theme, effects, capRole, shape)
        if (ThemeColors.contrast(palette.legend, face) >= MIN_LEGEND_CONTRAST) return palette
        val choices = listOf(theme.letter.legend, theme.letter.top, WHITE, BLACK)
        val legend = choices.firstOrNull { ThemeColors.contrast(it, face) >= MIN_LEGEND_CONTRAST }
            ?: choices.maxBy { ThemeColors.contrast(it, face) }
        return palette.copy(legend = legend)
    }

    /**
     * The colour [palette]'s face shows under a skin's [capRole] cap: its top, or through a clear one mostly the
     * deck. A rimmed [shape] (a typewriter key the user picked) draws its own solid face, never a clear one.
     */
    fun faceAsDrawn(palette: KeyPalette, theme: KeyboardTheme, effects: KeyEffects, capRole: KeyRole, shape: KeyShape): Int {
        if (shape.rimmed) return palette.top
        val clear = effects.capsFor(capRole).filterIsInstance<CapEffect.Translucent>().firstOrNull() ?: return palette.top
        return ThemeColors.mix(theme.deck or OPAQUE, palette.top or OPAQUE, clear.alpha * (palette.top ushr 24) / 255f)
    }

    /** The contrast an accent key's legend keeps on its face as drawn (WCAG AA for text). */
    const val MIN_LEGEND_CONTRAST = 4.5
    private const val OPAQUE = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()

    /**
     * Glowing letters under a skin of [theme], [legend] on a key whose face is drawn in [face] ([faceAsDrawn]). A
     * glow is light round a letter, never a dark halo, so the first of these clearly lighter than that face
     * ([MIN_LIGHT_CONTRAST]): the skin's [own] glow (#478), at least [GLOW_DP] wide (Smoked amber's, Alien
     * crystal's and Blueprint's is a dark shadow, no glow), the skin's accent (its Enter's face), light letters'
     * own colour. Dark letters on a light face glow in that face's colour paled toward white ([PALE]), or in a
     * light [tint] of the accent's hue where the face is too near white for a paler one to show. A glow in light
     * letters' way is weaker, so they still read ([strength], on [lightest], the face's lightest part); where even
     * that is too much and the skin has a shadow to keep its letters readable (Alien crystal's white ones on light
     * facets), the shadow stays as it is.
     */
    fun legendGlow(own: LegendGlow?, theme: KeyboardTheme, face: Int, legend: Int, lightest: Int = face): LegendGlow {
        fun light(c: Int) = ThemeColors.luminance(c) > ThemeColors.luminance(face) && ThemeColors.contrast(c, face) >= MIN_LIGHT_CONTRAST
        if (own != null && light(own.color)) return own.copy(radiusDp = maxOf(own.radiusDp, GLOW_DP))
        val accent = enterOf(theme).top
        val color = when {
            light(accent) -> accent
            light(legend) -> legend
            else -> {
                val pale = ThemeColors.lighten(face or OPAQUE, PALE)
                if (ThemeColors.contrast(pale, face) >= MIN_PALE_CONTRAST) pale else tint(accent, face) ?: pale
            }
        }
        val alpha = strength(color, lightest, legend)
        if (alpha == null && own != null) return own
        return LegendGlow((color and 0x00FFFFFF) or ((alpha ?: MIN_GLOW_ALPHA) shl 24), GLOW_DP)
    }

    /** The alpha, up to [GLOW_ALPHA], at which [legend] keeps [MIN_LEGEND_CONTRAST] on [ground] beside its strokes, lit by a [glow]; null when it does not even at [MIN_GLOW_ALPHA]. */
    private fun strength(glow: Int, ground: Int, legend: Int): Int? {
        for (alpha in GLOW_ALPHA downTo MIN_GLOW_ALPHA step GLOW_ALPHA_STEP) {
            val lit = ThemeColors.mix(ground or OPAQUE, glow or OPAQUE, alpha / 255f * GLOW_COVER)
            if (ThemeColors.contrast(legend, lit) >= MIN_LEGEND_CONTRAST) return alpha
        }
        return null
    }

    /**
     * A light saturated colour of [accent]'s hue that shows on a near-white [face]: the lightest one [TINT_DE] from
     * it, but never darker than [MAX_TINT_CONTRAST], so it reads as coloured light and not as a shadow. Null when
     * the accent has no hue.
     */
    fun tint(accent: Int, face: Int): Int? {
        val r = (accent shr 16) and 0xFF; val g = (accent shr 8) and 0xFF; val b = accent and 0xFF
        val most = maxOf(r, g, b)
        val spread = (most - minOf(r, g, b)).toFloat()
        if (spread < MIN_HUE_SPREAD) return null
        val hue = 60f * when (most) {
            r -> (g - b) / spread
            g -> 2f + (b - r) / spread
            else -> 4f + (r - g) / spread
        }
        var tint: Int? = null
        for (percent in LIGHTEST_TINT downTo DARKEST_TINT) {
            val c = ThemeColors.hsl(hue, 1f, percent / 100f)
            val darker = ThemeColors.luminance(c) < ThemeColors.luminance(face)
            if (darker && ThemeColors.contrast(c, face) > MAX_TINT_CONTRAST) return tint
            tint = c
            if (distance(c, face) >= TINT_DE) return c
        }
        return tint
    }

    /** The lightest [face] of a skin's [role] key: a cut crystal's facets are lighter than its colour by up to their span. */
    fun lightestFace(face: Int, effects: KeyEffects, role: KeyRole, shape: KeyShape): Int {
        val span = if (shape.rimmed) 0 else effects.capsFor(role).filterIsInstance<Facets>().firstOrNull()?.span ?: 0
        fun up(shift: Int) = minOf(((face shr shift) and 0xFF) + span, 0xFF) shl shift
        return OPAQUE or up(16) or up(8) or up(0)
    }

    /** A glow stands out from the face by this much, or it does not show, or shows as a darker ring on a glossy face. */
    const val MIN_LIGHT_CONTRAST = 2.0
    /** The share of a glow's strength that lies right beside a letter's strokes, a little over what the keys draw (0.3). */
    private const val GLOW_COVER = 0.4f
    /** The weakest glow, where the letters have no contrast to spare (Candy pink's white on pink). */
    private const val MIN_GLOW_ALPHA = 0x47
    private const val GLOW_ALPHA_STEP = 8

    /** How far toward white the glow round dark letters pales their face's colour. */
    const val PALE = 0.7f
    /** A paled glow under this contrast to its face hardly shows (Honeycomb light, Ivory, Vintage: 1.02 to 1.10). */
    const val MIN_PALE_CONTRAST = 1.35
    /** How far (CIE76 dE) a [tint] stands out from its near-white face, and how much darker than it it may be. */
    const val TINT_DE = 40.0
    const val MAX_TINT_CONTRAST = 1.5
    private const val LIGHTEST_TINT = 97
    private const val DARKEST_TINT = 50
    /** An accent whose channels are closer than this is a grey: it has no hue to tint with. */
    private const val MIN_HUE_SPREAD = 24f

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
