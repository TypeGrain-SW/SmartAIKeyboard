package com.github.dm17ryk.smartaikeyboard.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reflections and the pressed-key color (#48), the app color, and how they are stored. */
class LightingTest {

    private fun alpha(c: Int) = c ushr 24
    private fun red(c: Int) = (c shr 16) and 0xFF
    private fun blue(c: Int) = c and 0xFF

    // ---- reflections

    @Test
    fun `reflections fade with distance and stop at their reach`() {
        assertEquals(1f, Reflections.falloff(0f, 100f), 1e-6f)
        val near = Reflections.falloff(10f, 100f)
        val mid = Reflections.falloff(50f, 100f)
        val far = Reflections.falloff(90f, 100f)
        assertTrue(near > mid && mid > far && far > 0f)
        assertEquals(0f, Reflections.falloff(100f, 100f), 0f)
        assertEquals(0f, Reflections.falloff(150f, 100f), 0f)
    }

    @Test
    fun `light lands on the side facing its source`() {
        val out = FloatArray(4)
        Reflections.sides(5f, 0f, out, 0)
        assertEquals(1f, out[Reflections.RIGHT], 1e-6f)
        assertEquals(0f, out[Reflections.LEFT] + out[Reflections.TOP] + out[Reflections.BOTTOM], 1e-6f)
        Reflections.sides(0f, -3f, out, 0)
        assertEquals(1f, out[Reflections.TOP], 1e-6f)
        // A diagonal neighbour splits its light between the two sides it faces.
        Reflections.sides(-2f, 2f, out, 0)
        assertEquals(0.5f, out[Reflections.LEFT], 1e-6f)
        assertEquals(0.5f, out[Reflections.BOTTOM], 1e-6f)
        assertEquals(1f, out.sum(), 1e-6f)
    }

    /** Four keys 40 px wide with 4 px gaps in a row, 50 px tall. */
    private fun row(n: Int = 4): Reflections.Map {
        val cx = FloatArray(n) { 20f + it * 44f }
        return Reflections.map(cx, FloatArray(n) { 25f }, FloatArray(n) { 40f }, FloatArray(n) { 50f }, n, unit = 50f)
    }

    @Test
    fun `a lit key washes its neighbours on their near side, the next key less`() {
        val map = row()
        val emit = intArrayOf(0, 0xFFFF0000.toInt(), 0, 0) // the second key glows red
        val out = IntArray(16)
        Reflections.shine(map, emit, 1f, out, FloatArray(16))
        // The first key gets it on its right side, the third on its left; neither on the far side.
        val firstRight = out[4 * 0 + Reflections.RIGHT]
        val thirdLeft = out[4 * 2 + Reflections.LEFT]
        assertTrue(alpha(firstRight) > 0 && red(firstRight) == 255 && blue(firstRight) == 0)
        assertTrue(alpha(thirdLeft) > 0)
        assertEquals(0, out[4 * 0 + Reflections.LEFT])
        assertEquals(0, out[4 * 2 + Reflections.RIGHT])
        // The lit key does not reflect itself, and the fourth key, one key further away, gets less.
        assertEquals(0, (0..3).sumOf { alpha(out[4 * 1 + it]) })
        assertTrue(alpha(out[4 * 3 + Reflections.LEFT]) < alpha(thirdLeft))
    }

    @Test
    fun `reflection strength scales the wash and zero turns it off`() {
        val map = row()
        val emit = intArrayOf(0, 0xFF00FF00.toInt(), 0, 0)
        val full = IntArray(16); val half = IntArray(16); val none = IntArray(16)
        Reflections.shine(map, emit, 1f, full, FloatArray(16))
        Reflections.shine(map, emit, 0.5f, half, FloatArray(16))
        Reflections.shine(map, emit, 0f, none, FloatArray(16))
        val side = 4 * 0 + Reflections.RIGHT
        assertTrue(alpha(full[side]) > alpha(half[side]) && alpha(half[side]) > 0)
        assertTrue(alpha(full[side]) <= (Reflections.MAX_ALPHA * 255).toInt() + 1)
        assertTrue(none.all { it == 0 })
    }

    @Test
    fun `a key whose neighbours went dark keeps no wash (#1120)`() {
        val map = row()
        val out = IntArray(16)
        Reflections.shine(map, intArrayOf(0, 0xFF00FF00.toInt(), 0, 0), 1f, out, FloatArray(16))
        assertTrue(out.any { it != 0 })
        Reflections.shine(map, IntArray(4), 1f, out, FloatArray(16))
        assertTrue(out.all { it == 0 })
    }

    @Test
    fun `colored keys cast their color, grey ones nothing`() {
        assertEquals(0, Reflections.surfaceGlow(0xFF808080.toInt()))
        val blue = Reflections.surfaceGlow(0xFF2060FF.toInt())
        assertTrue(alpha(blue) > 0)
        assertEquals(0x2060FF, blue and 0x00FFFFFF)
    }

    /**
     * A letter face 100 x 124 px (about 36 x 45 dp) with a 10 sp corner symbol (a box 16 x 36 px) 12 px below
     * its top and 14 px in from its right, as the keyboard places it.
     */
    private fun cornerShares(): FloatArray = FloatArray(4).also { Reflections.shares(0f, 0f, 100f, 124f, 70f, 12f, 86f, 48f, it) }

    /** [top] with [wash] (ARGB, alpha = strength at the edge) laid over it as drawn [share] of the way in, top then right. */
    private fun drawnFace(top: Int, wash: Int, share: FloatArray): Int {
        val a = (wash ushr 24) / 255f
        val afterTop = ThemeColors.mix(top, wash, a * share[Reflections.TOP])
        return ThemeColors.mix(afterTop, wash, a * share[Reflections.RIGHT])
    }

    @Test
    fun `the wash reaching a symbol fades with its distance from each edge, as drawn`() {
        // The profile the keycap draws: full at the edge, gone at its reach.
        assertEquals(1f, Reflections.wash(0f), 0f)
        assertEquals(0.25f, Reflections.wash(0.5f), 1e-6f)
        assertEquals(0f, Reflections.wash(1f), 0f)
        val corner = cornerShares()
        // The symbol's middle is 30 of 74.4 px of reach from the top and 22 of 60 px from the right: well under
        // the edge's strength. The left and bottom washes do not reach it.
        assertEquals((1f - 30f / 74.4f).let { it * it }, corner[Reflections.TOP], 1e-5f)
        assertEquals((1f - 22f / 60f).let { it * it }, corner[Reflections.RIGHT], 1e-5f)
        assertTrue(corner[Reflections.TOP] < 0.5f && corner[Reflections.RIGHT] < 0.5f)
        assertEquals(0f, corner[Reflections.LEFT], 0f)
        assertEquals(0f, corner[Reflections.BOTTOM], 0f)
        // On round keys the symbol sits top centre, out of reach of the side washes.
        val onTop = FloatArray(4).also { Reflections.shares(0f, 0f, 100f, 124f, 42f, 12f, 58f, 48f, it) }
        assertTrue(onTop[Reflections.TOP] > 0.3f)
        assertTrue(onTop[Reflections.RIGHT] < 0.05f && onTop[Reflections.LEFT] < 0.05f)
        // Washes are laid over the face at their share.
        val shine = intArrayOf(0, 0x80FFFFFF.toInt(), 0, 0)
        val half = floatArrayOf(0f, 0.5f, 0f, 0f)
        assertEquals(ThemeColors.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0x80 / 255f * 0.5f), Reflections.under(0xFF000000.toInt(), shine, 0, half))
    }

    @Test
    fun `corner symbols stay readable under a bright reflection and keep a dimmed backlight`() {
        val wash = 0xCCFFFF66.toInt() // a bright yellow reflection at full strength
        val shine = IntArray(4).also { it[Reflections.TOP] = wash; it[Reflections.RIGHT] = wash }
        val share = cornerShares()
        for (t in ThemeSides.EVERY_SIDE) {
            val p = t.letter
            val hint = t.hintFor(p)
            // Nothing reflected: the hint the key is built with, at any backlight.
            for (pct in listOf(0, 50, 100)) {
                assertEquals(Backlight.legend(p.top, hint, pct), KeyLights.reflectedHint(p, hint, pct, false, IntArray(4), 0, share))
            }
            for (down in listOf(false, true)) {
                val top = if (down) ThemeColors.mix(p.top, p.side, KeyLights.PRESS_DARKEN) else p.top
                val face = drawnFace(top, wash, share)
                val shown = KeyLights.reflectedHint(p, hint, 50, down, shine, 0, share)
                val contrast = ThemeColors.contrast(shown, face)
                assertTrue("${t.id} down=$down contrast $contrast", contrast >= 4.5)
                // A switched-off backlight stays off: a reflection cannot make the hint readable again.
                val dim = ThemeColors.contrast(KeyLights.reflectedHint(p, hint, 0, down, shine, 0, share), face)
                assertTrue("${t.id} down=$down dim contrast $dim", dim < 1.6)
            }
        }
    }

    @Test
    fun `a light hint on a dark key stays light under a moderate reflection`() {
        // Graphite letters with a warm white light reflected at 30%.
        val p = Themes.ALL.first { it.letter.top == 0xFF3A3A37.toInt() }.letter
        val hint = 0xFFC4C0B6.toInt()
        val wash = KeyLights.scaled(0xFFFFF1DC.toInt(), 0.3f * Reflections.MAX_ALPHA)
        val shine = IntArray(4).also { it[Reflections.TOP] = wash; it[Reflections.RIGHT] = wash }
        val share = cornerShares()
        val face = drawnFace(p.top, wash, share)
        val shown = KeyLights.reflectedHint(p, hint, 50, false, shine, 0, share)
        assertTrue(Integer.toHexString(shown), ThemeColors.luminance(shown) > ThemeColors.luminance(face))
        assertTrue(ThemeColors.contrast(shown, face) >= maxOf(4.5, ThemeColors.contrast(hint, face)))
    }

    // ---- pressed-key color

    @Test
    fun `the pressed-key color comes from a swatch, the accent or the app`() {
        val accent = 0xFF1565C0.toInt()
        val app = 0xFFE53935.toInt()
        assertEquals(PressColors.SWATCHES[3], PressColors.choose(PressFrom.SWATCH, 3, accent, app))
        assertEquals(PressColors.vivid(accent), PressColors.choose(PressFrom.ACCENT, 3, accent, app))
        assertEquals(PressColors.vivid(app), PressColors.choose(PressFrom.APP, 3, accent, app))
        // An app without a color of its own falls back to the accent.
        assertEquals(PressColors.vivid(accent), PressColors.choose(PressFrom.APP, 3, accent, null))
        // A swatch index from elsewhere is kept in range.
        assertEquals(PressColors.SWATCHES.last(), PressColors.choose(PressFrom.SWATCH, 99, accent, null))
    }

    @Test
    fun `there are about two dozen swatches with white and a full hue wheel`() {
        assertEquals(24, PressColors.SWATCHES.size)
        assertTrue(0xFFFFFFFF.toInt() in PressColors.SWATCHES)
        assertEquals(PressColors.SWATCHES.size, PressColors.SWATCHES.toSet().size)
    }

    @Test
    fun `a dark accent becomes a light bright enough to see`() {
        val dark = 0xFF0D2A4A.toInt()
        val light = PressColors.vivid(dark)
        assertTrue(ThemeColors.luminance(light) > ThemeColors.luminance(dark))
        val (h0, _, _) = PressColors.hsl(dark)
        val (h1, s1, _) = PressColors.hsl(light)
        assertEquals(h0, h1, 2f)
        assertTrue(s1 >= 0.59f)
        // Grey stays grey, as a soft white.
        val (_, s, l) = PressColors.hsl(PressColors.vivid(0xFF505050.toInt()))
        assertTrue(s < 0.05f && l >= 0.8f)
    }

    @Test
    fun `a pressed key glows while held and fades out after release`() {
        assertEquals(1f, PressColors.level(lit = true, releasedAt = 0L, now = 5000L), 0f)
        assertEquals(0f, PressColors.level(lit = false, releasedAt = 0L, now = 5000L), 0f)
        val early = PressColors.level(false, 1000L, 1100L)
        val late = PressColors.level(false, 1000L, 1300L)
        assertTrue(early in 0f..1f && late < early && late > 0f)
        assertEquals(0f, PressColors.level(false, 1000L, 1000L + PressColors.FADE_MS), 0f)
        assertTrue(PressColors.fading(false, 1000L, 1100L))
        assertTrue(!PressColors.fading(false, 1000L, 1000L + PressColors.FADE_MS))
        assertTrue(!PressColors.fading(true, 1000L, 1100L))
    }

    @Test
    fun `a pressed letter stays dim at a 0 percent backlight through its fade, alone or over an effect`() {
        val effect = KeyLights.light(LightEffect.WAVE, 0.3f, 0.5f, 1000L)
        val released = 1000L
        // Held, then a few points through the fade after release, then after it.
        val levels = listOf(1f) + listOf(0L, 100L, 225L, 400L, PressColors.FADE_MS).map { PressColors.level(false, released, released + it) }
        for (t in ThemeSides.EVERY_SIDE) for (swatch in PressColors.SWATCHES) for (level in levels) for (fx in listOf(0, effect)) {
            val p = t.letter
            val light = KeyLights.combine(fx, KeyLights.scaled(swatch, level))
            val dim = ThemeColors.contrast(KeyLights.backlitLegend(p, light, 0), KeyLights.litFace(p.top, light))
            assertTrue("${t.id} swatch ${Integer.toHexString(swatch)} level $level contrast $dim", dim < 1.6)
            // Full backlight: the legend is lit exactly as before the fix.
            val backlit = p.copy(legend = Backlight.legend(p.top, p.legend, 100))
            assertEquals(KeyLights.litLegend(backlit, light), KeyLights.backlitLegend(p, light, 100))
        }
    }

    @Test
    fun `Shift stays lit only while it is on and the user asked for it`() {
        assertTrue(PressColors.keepsShiftLit(keepShiftLit = true, shiftOn = true))
        assertTrue(!PressColors.keepsShiftLit(keepShiftLit = true, shiftOn = false))
        assertTrue(!PressColors.keepsShiftLit(keepShiftLit = false, shiftOn = true))
    }

    @Test
    fun `an effect and the pressed-key color combine by strength`() {
        val red = 0x80FF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        assertEquals(red, KeyLights.combine(red, 0))
        assertEquals(blue, KeyLights.combine(0, blue))
        val both = KeyLights.combine(red, blue)
        assertEquals(0xFF, alpha(both))
        assertTrue(blue(both) > red(both)) // the stronger light wins the color
        assertEquals(0, KeyLights.scaled(blue, 0f))
        assertEquals(0x80, alpha(KeyLights.scaled(blue, 0.5f)))
    }

    // ---- app color

    @Test
    fun `an icon's main color is its most colorful hue`() {
        val red = 0xFFE0281E.toInt()
        val pixels = IntArray(400) { i ->
            when {
                i < 150 -> 0 // transparent corners
                i < 300 -> red
                i < 330 -> 0xFF1E3CE0.toInt() // a little blue
                else -> 0xFFFFFFFF.toInt() // white glyph
            }
        }
        val c = IconColor.dominant(pixels)!!
        assertTrue(red(c) > 200 && blue(c) < 60)
    }

    @Test
    fun `a small vivid detail does not hide a larger softer color`() {
        // 3% pure red outweighs 10% soft blue by colorfulness, but covers too little of the icon to count.
        val softBlue = 0xFFA0A0D7.toInt()
        val pixels = IntArray(100) { i ->
            when {
                i < 3 -> 0xFFFF0000.toInt()
                i < 13 -> softBlue
                else -> 0xFFFFFFFF.toInt()
            }
        }
        val c = IconColor.dominant(pixels)!!
        assertTrue(Integer.toHexString(c), blue(c) > 200 && red(c) in 150..170)
        // Too little color of any hue is still none.
        assertNull(IconColor.dominant(IntArray(100) { if (it < 3) 0xFFFF0000.toInt() else 0xFFFFFFFF.toInt() }))
    }

    @Test
    fun `a black and white icon has no color`() {
        assertNull(IconColor.dominant(IntArray(100) { if (it % 2 == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }))
        assertNull(IconColor.dominant(IntArray(100)))
    }

    // ---- storage

    @Test
    fun `lighting settings are stored, clamped, and old settings load the defaults`() {
        val l = LightingStyle(backlightPct = 80, functionLegendPct = 30, reflections = false, reflectionPct = 70,
            pressColor = true, pressFrom = PressFrom.APP, pressSwatch = 5, keepShiftLit = false)
        val style = KeyboardStyle(lighting = l)
        assertEquals(style, KeyboardStyle.fromMap(style.toMap()))
        assertEquals(LightingStyle(), KeyboardStyle.fromMap(emptyMap()).lighting)
        val broken = LightingStyle.fromMap(mapOf(LightingStyle.BACKLIGHT to "300", LightingStyle.PRESS_SWATCH to "77",
            LightingStyle.PRESS_FROM to "RAINBOW", LightingStyle.REFLECTIONS to "maybe"))
        assertEquals(100, broken.backlightPct)
        assertEquals(PressColors.SWATCHES.lastIndex, broken.pressSwatch)
        assertEquals(PressFrom.SWATCH, broken.pressFrom)
        assertTrue(broken.reflections)
        assertTrue(l.usesAppColor)
        assertEquals(0f, l.reflectionStrength, 0f)
    }
}
