package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Glowing spectrum letters and accent Shift and Delete under a worn skin (#623): the letters take the spectrum, as
 * with no skin, kept readable on the skin's own faces; Shift and Delete take the skin's accent, never the app's.
 * Pure colour math on the skin's theme, testable on the JVM.
 */
object SkinKeyOptions {
    /**
     * How far (CIE76 ΔE) the skin's Enter must stand out from its letters to be its accent. Smoked amber's
     * Enter (ΔE 8) is only a shade off its letters; Mint chrome's deeper mint (11), Holo HUD's and Blueprint's
     * (16, 17) are colours of their own.
     */
    const val MIN_ACCENT_DE = 10.0

    /** The strength of a light tint's glow round dark letters (the full backlight's). */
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
     * The colour of a letter of [hue] under a skin with Glowing spectrum letters on: that hue, as light (or, on a
     * skin with dark letters, as dark) as it takes to read on every one of [grounds], its key's face as drawn. It
     * keeps the side of the skin's own [legend]: light letters stay light.
     */
    fun spectrumLegend(hue: Float, legend: Int, grounds: List<Int>): Int {
        val lightLetters = ThemeColors.luminance(legend) > ThemeColors.luminance(grounds.first())
        val steps = if (lightLetters) LIGHT_LETTER..LIGHTEST else DARK_LETTER downTo DARKEST
        fun reading(least: Double, last: Int): Int? = steps.asSequence()
            .takeWhile { if (lightLetters) it <= last else it >= last }
            .map { ThemeColors.hsl(hue, SPECTRUM_SATURATION, it / 100f) }
            .firstOrNull { c -> grounds.all { ThemeColors.contrast(c, it) >= least } }
        // With room to spare while the hue still shows, else with less, else as light or dark as the hue goes.
        return reading(ROOMY_CONTRAST, if (lightLetters) PALEST_HUE else DEEPEST_HUE)
            ?: reading(SPECTRUM_CONTRAST, steps.last)
            ?: ThemeColors.hsl(hue, SPECTRUM_SATURATION, steps.last / 100f)
    }

    /**
     * The glow of a letter of [hue] drawn in [legend] on [face], whose lightest part is [lightest]: light of its
     * own hue, as bright as leaves the letter readable beside its strokes, never a dark halo. Dark letters on a
     * light face glow in a light [tint] of the hue, or not at all where that would cost their contrast. Null for
     * no glow. A skin's dark shadow ([own]) that its letters need to read stays as it is (Alien crystal's, on
     * light facets); any other of its own gives way to the hue's.
     */
    fun spectrumGlow(own: LegendGlow?, hue: Float, legend: Int, face: Int, lightest: Int): LegendGlow? {
        fun reads(glow: Int, alpha: Int) =
            ThemeColors.contrast(legend, ThemeColors.mix(lightest, glow, alpha / 255f * GLOW_COVER)) >= MIN_LEGEND_CONTRAST
        fun glow(c: Int, alpha: Int) = LegendGlow((c and 0x00FFFFFF) or (alpha shl 24), SPECTRUM_GLOW_DP)
        if (ThemeColors.luminance(legend) <= ThemeColors.luminance(face)) {
            return tint(hue, face)?.takeIf { reads(it, GLOW_ALPHA) }?.let { glow(it, GLOW_ALPHA) }
        }
        val shadow = own != null && ThemeColors.luminance(own.color) < ThemeColors.luminance(face)
        if (shadow && ThemeColors.contrast(WHITE, lightest) < MIN_LEGEND_CONTRAST) return own
        // From the hue as bright as it takes to light the face up beside the strokes (a blue, or a hue across the
        // wheel from the face's, darkens it at full strength) down to the first that reads, weaker if need be.
        fun lights(c: Int, alpha: Int): Boolean {
            val lit = ThemeColors.mix(lightest, c, alpha / 255f * GLOW_COVER)
            return (ThemeColors.luminance(lit) + 0.05) / (ThemeColors.luminance(lightest) + 0.05) >= MIN_GLOW_LIGHT
        }
        var last: LegendGlow? = null
        for (alpha in listOf(SPECTRUM_GLOW_ALPHA, WEAK_GLOW_ALPHA)) {
            val brightest = (BRIGHT_GLOW..LIGHTEST).firstOrNull { lights(ThemeColors.hsl(hue, 1f, it / 100f), alpha) } ?: continue
            for (percent in brightest downTo DEEP_GLOW) {
                val c = ThemeColors.hsl(hue, 1f, percent / 100f)
                if (!lights(c, alpha)) break
                last = glow(c, alpha)
                if (reads(c, alpha)) return last
            }
        }
        return last
    }

    /**
     * A corner symbol beside a spectrum letter of [hue] drawn in [legend] on [face]: that colour, as much softer as
     * keeps the contrast of the skin's own [hint] (a glossy or see-through cap needs more than the least in its
     * corner), or lighter or darker than the letter where that takes it; the skin's own where no shade of the hue does.
     */
    fun spectrumHint(hue: Float, legend: Int, hint: Int, face: Int): Int {
        val least = maxOf(ThemeColors.contrast(hint, face), MIN_LEGEND_CONTRAST)
        for (percent in SOFTEST_HINT downTo 0 step 5) {
            val c = ThemeColors.mix(legend, face, percent / 100f)
            if (ThemeColors.contrast(c, face) >= least) return c
        }
        val light = ThemeColors.luminance(legend) > ThemeColors.luminance(face)
        for (percent in if (light) LIGHT_LETTER..LIGHTEST else DARK_LETTER downTo DARKEST) {
            val c = ThemeColors.hsl(hue, SPECTRUM_SATURATION, percent / 100f)
            if (ThemeColors.contrast(c, face) >= least) return c
        }
        return hint
    }

    /**
     * A light saturated colour of [hue] that shows on a light [face]: the lightest one [TINT_DE] from it, but never
     * darker than [MAX_TINT_CONTRAST], so it reads as coloured light and not as a shadow.
     */
    fun tint(hue: Float, face: Int): Int? {
        var tint: Int? = null
        for (percent in LIGHTEST downTo DARKEST_TINT) {
            val c = ThemeColors.hsl(hue, 1f, percent / 100f)
            val darker = ThemeColors.luminance(c) < ThemeColors.luminance(face)
            if (darker && ThemeColors.contrast(c, face) > MAX_TINT_CONTRAST) return tint
            tint = c
            if (distance(c, face) >= TINT_DE) return c
        }
        return tint
    }

    /** [face] under a soap film's rainbow ([CapEffect.Iridescent]), which lies over its middle too, under a gloss: as light as they may make it. */
    fun filmed(face: Int, effects: KeyEffects, role: KeyRole, shape: KeyShape): Int {
        val film = if (shape.rimmed) null else effects.capsFor(role).filterIsInstance<CapEffect.Iridescent>().firstOrNull()
        return film?.let { ThemeColors.mix(face or OPAQUE, WHITE, FILM_AND_GLOSS * it.midAlpha) } ?: face
    }

    /**
     * [face] where a stone or metal surface ([CapEffect.Material], #516) reads worst under [legend]: its grain, pits
     * and dents stray from its colour, lighter under light letters, darker under dark ones.
     */
    fun worn(face: Int, legend: Int, effects: KeyEffects, role: KeyRole, shape: KeyShape): Int {
        if (shape.rimmed || effects.capsFor(role).none { it is CapEffect.Material }) return face
        val span = if (ThemeColors.luminance(legend) > ThemeColors.luminance(face)) MATERIAL_SPAN else -MATERIAL_SPAN
        fun stray(shift: Int) = (((face shr shift) and 0xFF) + span).coerceIn(0, 0xFF) shl shift
        return OPAQUE or stray(16) or stray(8) or stray(0)
    }

    /** The lightest [face] of a skin's [role] key: a cut crystal's facets are lighter than its colour by up to their span. */
    fun lightestFace(face: Int, effects: KeyEffects, role: KeyRole, shape: KeyShape): Int {
        val span = if (shape.rimmed) 0 else effects.capsFor(role).filterIsInstance<Facets>().firstOrNull()?.span ?: 0
        fun up(shift: Int) = minOf(((face shr shift) and 0xFF) + span, 0xFF) shl shift
        return OPAQUE or up(16) or up(8) or up(0)
    }

    /** The spectrum's lightness, percent, on dark and light keys: as with no skin, then lighter or darker until it reads. */
    private const val LIGHT_LETTER = 68
    private const val LIGHTEST = 97
    private const val DARK_LETTER = 38
    private const val DARKEST = 8
    private const val SPECTRUM_SATURATION = 0.95f
    /** Over 4.5:1, for the gloss, film and light a skin lays on a face; the first while the letter keeps its hue. */
    private const val ROOMY_CONTRAST = 6.4
    private const val SPECTRUM_CONTRAST = 5.2
    private const val PALEST_HUE = 88
    private const val DEEPEST_HUE = 14
    private const val FILM_AND_GLOSS = 1.7f

    /** How far a spectrum glow reaches and its strength; its lightness, percent, from the brightest down. */
    const val SPECTRUM_GLOW_DP = 5f
    private const val SPECTRUM_GLOW_ALPHA = 0xE6
    private const val WEAK_GLOW_ALPHA = 0x99
    /** How much lighter than the face a glow makes the ground beside the strokes, at least. */
    private const val MIN_GLOW_LIGHT = 1.05
    private const val BRIGHT_GLOW = 60
    private const val DEEP_GLOW = 30
    /** The share of a glow's strength that lies right beside a letter's strokes, over what the keys draw (0.3, more round a typewriter's outline). */
    private const val GLOW_COVER = 0.46f

    /** How far (CIE76 dE) a [tint] stands out from its face, and how much darker than it it may be. */
    private const val TINT_DE = 40.0
    private const val MAX_TINT_CONTRAST = 1.5
    private const val DARKEST_TINT = 50
    private const val SOFTEST_HINT = 45
    /** How far a stone or metal surface strays from its colour where the letters lie, per channel. */
    private const val MATERIAL_SPAN = 12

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
