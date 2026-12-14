package com.github.dm17ryk.smartaikeyboard.ui.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardThemeTest {

    @Test
    fun `every legend is readable on its key`() {
        for (t in ThemeSides.EVERY_SIDE) {
            for ((name, p) in listOf("letter" to t.letter, "function" to t.function, "accent" to t.accent)) {
                val c = contrast(p.legend, p.top)
                assertTrue("${t.id} $name legend contrast $c", c >= MIN_CONTRAST)
            }
            assertTrue("${t.id} hint contrast", contrast(t.hint, t.letter.top) >= MIN_CONTRAST)
            assertTrue("${t.id} strip text contrast", contrast(t.stripText, t.deck) >= MIN_CONTRAST)
            assertTrue("${t.id} popup text contrast", contrast(t.popupText, t.popup) >= MIN_CONTRAST)
        }
    }

    @Test
    fun `every letter key of every theme is readable wherever it sits`() {
        for (t in ThemeSides.EVERY_SIDE) for (row in 0..4) for (step in 0..20) {
            val p = t.letterAt(row, step / 20f)
            assertTrue("${t.id} row $row x $step legend", contrast(p.legend, p.top) >= MIN_CONTRAST)
            assertTrue("${t.id} row $row x $step hint", contrast(t.hintFor(p), p.top) >= MIN_CONTRAST)
        }
    }

    @Test
    fun `there are many themes in several collections`() {
        assertTrue(Themes.ALL.size >= 50)
        assertTrue(Themes.COLLECTIONS.size >= 10)
        assertEquals("Essentials", Themes.COLLECTIONS.first().first)
    }

    @Test
    fun `letter palettes spread by rows, stripes and gradient`() {
        val a = ThemeColors.key(ThemeColors.rgb(0xFF0000)); val b = ThemeColors.key(ThemeColors.rgb(0x0000FF))
        val rows = Themes.PAPER.copy(letters = listOf(a, b), spread = KeyboardTheme.Spread.ROWS)
        assertEquals(a, rows.letterAt(0, 0.9f)); assertEquals(b, rows.letterAt(1, 0.1f)); assertEquals(a, rows.letterAt(2, 0.5f))
        val stripes = rows.copy(spread = KeyboardTheme.Spread.STRIPES)
        assertEquals(a, stripes.letterAt(3, 0.2f)); assertEquals(b, stripes.letterAt(0, 0.8f)); assertEquals(b, stripes.letterAt(0, 1f))
        val gradient = rows.copy(spread = KeyboardTheme.Spread.GRADIENT)
        assertEquals(a.top, gradient.letterAt(0, 0f).top); assertEquals(b.top, gradient.letterAt(0, 1f).top)
        assertEquals(ThemeColors.mix(a.top, b.top, 0.5f), gradient.letterAt(0, 0.5f).top)
        assertEquals(Themes.PAPER.letter, Themes.PAPER.letterAt(1, 0.5f))
    }

    @Test
    fun `theme ids are unique and unknown ids fall back`() {
        assertEquals(Themes.ALL.size, Themes.ALL.map { it.id }.toSet().size)
        assertEquals(Themes.GRAPHITE, Themes.byId("no-such-theme"))
        assertEquals(Themes.PAPER, Themes.byId("paper"))
    }

    @Test
    fun `style survives a round trip through storage`() {
        val style = KeyboardStyle(Themes.SAGE, KeyShape.PILL, heightPct = 120, legendPct = 90, springPct = 30,
            gapDp = 6, uppercaseLegends = true, showHints = false, keyPreview = false,
            accentKeys = true, glowLegends = true, lights = LightEffect.RIPPLE, lightPct = 55,
            autoCaps = false, doubleSpacePeriod = false, spaceCursor = false,
            mechanical = true, case = KeyboardCase.ALUMINIUM, hapticPct = 35, releaseHaptic = false,
            spaceHapticOwn = true, spaceHapticPct = 15, cursorTicks = false, deleteTicks = false, fasterDelete = false, entrance = false)
        assertEquals(style, KeyboardStyle.fromMap(style.toMap()))
        assertTrue("the entrance animation is on by default", KeyboardStyle.fromMap(emptyMap()).entrance)
        val vintage = style.copy(shape = KeyShape.ANTIQUE, case = KeyboardCase.WOOD, font = LegendFont.TYPEWRITER, lights = LightEffect.WHITE)
        assertEquals(vintage, KeyboardStyle.fromMap(vintage.toMap()))
    }

    @Test
    fun `a theme with a skin brings its keys, font and case, other themes keep the user's`() {
        val mine = KeyboardStyle(shape = KeyShape.SA, font = LegendFont.SERIF, case = KeyboardCase.PLATE)
        val walnut = Themes.byId("walnut_brass")
        val skinned = mine.withTheme(walnut)
        assertEquals(walnut, skinned.theme)
        assertEquals(KeyShape.ANTIQUE, skinned.shape)
        assertEquals(LegendFont.TYPEWRITER, skinned.font)
        assertEquals(KeyboardCase.WOOD, skinned.case)
        assertEquals(mine.copy(theme = Themes.SAGE), mine.withTheme(Themes.SAGE))
    }

    @Test
    fun `vintage themes use rimmed keys and an unknown font falls back`() {
        val vintage = Themes.ALL.filter { it.collection == "Vintage" }
        assertTrue(vintage.size >= 6)
        for (t in vintage) assertTrue(t.id, t.skin?.shape?.rimmed == true)
        assertEquals(LegendFont.SANS, KeyboardStyle.fromMap(mapOf(KeyboardStyle.FONT to "COMIC")).font)
    }

    @Test
    fun `every vintage skin is saved and loaded whole`() {
        val vintage = Themes.ALL.filter { it.collection == "Vintage" }
        for (t in vintage) {
            val style = KeyboardStyle().withTheme(t)
            assertEquals(t.id, style, KeyboardStyle.fromMap(style.toMap()))
        }
        // The metal of the rim tells the vintage themes apart: not one shared look.
        assertTrue(vintage.map { it.metal }.toSet().size >= 4)
    }

    @Test
    fun `a shape or case from a newer version falls back`() {
        val style = KeyboardStyle.fromMap(mapOf(KeyboardStyle.SHAPE to "BUBBLE", KeyboardStyle.CASE to "MARBLE"))
        assertEquals(KeyboardStyle().shape, style.shape)
        assertEquals(KeyboardStyle().case, style.case)
    }

    @Test
    fun `the space bar follows the key strength unless it has its own`() {
        val keys = KeyboardStyle(hapticPct = 40, spaceHapticPct = 90)
        assertEquals(40, keys.keyHapticPct(isSpaceBar = false))
        assertEquals(40, keys.keyHapticPct(isSpaceBar = true))
        val own = keys.copy(spaceHapticOwn = true)
        assertEquals(40, own.keyHapticPct(isSpaceBar = false))
        assertEquals(90, own.keyHapticPct(isSpaceBar = true))
        assertEquals(0, own.copy(spaceHapticPct = 0).keyHapticPct(isSpaceBar = true))
    }

    @Test
    fun `settings saved before the vibration options load with the old behaviour`() {
        assertEquals(KeyboardStyle(), KeyboardStyle.fromMap(emptyMap()))
        // What an older version saved: its own vibration settings, none of the new keys.
        val loaded = KeyboardStyle.fromMap(mapOf(KeyboardStyle.HAPTIC to "35", KeyboardStyle.RELEASE_HAPTIC to "false"))
        assertEquals(35, loaded.hapticPct)
        assertEquals(false, loaded.releaseHaptic)
        assertEquals(35, loaded.keyHapticPct(isSpaceBar = true))
        assertEquals(false, loaded.spaceHapticOwn)
        assertEquals(true, loaded.cursorTicks)
        assertEquals(true, loaded.deleteTicks)
        assertEquals("faster delete is on by default (#407)", true, loaded.fasterDelete)
    }

    @Test
    fun `the long-press time is 300 ms by default, also for settings saved before it (#39)`() {
        assertEquals(300, KeyboardStyle().longPressMs)
        assertEquals(300, KeyboardStyle.fromMap(emptyMap()).longPressMs)
        assertEquals(300, KeyboardStyle.fromMap(mapOf(KeyboardStyle.LONG_PRESS to "soon")).longPressMs)
        assertEquals(150..800, KeyboardStyle.LONG_PRESS_RANGE)
        assertEquals(50, KeyboardStyle.LONG_PRESS_STEP)
    }

    @Test
    fun `the long-press time is saved, and a stored one off the slider goes to its nearest step (#39)`() {
        val style = KeyboardStyle(longPressMs = 550)
        assertEquals(style, KeyboardStyle.fromMap(style.toMap()))
        fun loaded(raw: String) = KeyboardStyle.fromMap(mapOf(KeyboardStyle.LONG_PRESS to raw)).longPressMs
        assertEquals(150, loaded("20"))
        assertEquals(800, loaded("5000"))
        assertEquals(300, loaded("310"))
        assertEquals(350, loaded("330"))
        // Every value the slider can stop at survives as it is.
        for (ms in KeyboardStyle.LONG_PRESS_RANGE step KeyboardStyle.LONG_PRESS_STEP) assertEquals(ms, loaded("$ms"))
    }

    @Test
    fun `space bar strength is clamped`() {
        assertEquals(KeyboardStyle.HAPTIC_RANGE.last, KeyboardStyle.fromMap(mapOf(KeyboardStyle.SPACE_HAPTIC_PCT to "250")).spaceHapticPct)
    }

    @Test
    fun `space bar gestures follow the space bar strength and the cursor switch`() {
        val s = KeyboardStyle(hapticPct = 60)
        assertTrue(s.spaceGestureVibrates(cursorStep = false))
        assertTrue(s.spaceGestureVibrates(cursorStep = true))
        assertFalse(s.copy(cursorTicks = false).spaceGestureVibrates(cursorStep = true))
        assertTrue(s.copy(cursorTicks = false).spaceGestureVibrates(cursorStep = false))
        val silentSpace = s.copy(spaceHapticOwn = true, spaceHapticPct = 0)
        assertFalse(silentSpace.spaceGestureVibrates(cursorStep = false))
        assertFalse(silentSpace.spaceGestureVibrates(cursorStep = true))
    }

    @Test
    fun `broken stored values fall back or are clamped`() {
        val style = KeyboardStyle.fromMap(mapOf(
            KeyboardStyle.THEME to "gone", KeyboardStyle.SHAPE to "TRIANGLE",
            KeyboardStyle.HEIGHT to "999", KeyboardStyle.SPRING to "abc", KeyboardStyle.HINTS to "maybe",
        ))
        assertEquals(KeyboardStyle().theme, style.theme)
        assertEquals(KeyboardStyle().shape, style.shape)
        assertEquals(KeyboardStyle.HEIGHT_RANGE.last, style.heightPct)
        assertEquals(KeyboardStyle().springPct, style.springPct)
        assertEquals(KeyboardStyle().showHints, style.showHints)
    }

    @Test
    fun `a snappier spring releases faster`() {
        assertTrue(KeyboardStyle.releaseMs(100) < KeyboardStyle.releaseMs(0))
        assertTrue(KeyboardStyle.releaseMs(100) > 0)
    }

    /** WCAG 2 contrast ratio. */
    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun `corner and 3D height follow the shape until set, and a new shape resets them`() {
        val own = KeyboardStyle(shape = KeyShape.SA)
        assertEquals(KeyShape.SA.cornerRatio, own.cornerRatio, 1e-6f)
        assertEquals(KeyShape.SA.depthDp, own.depthDp, 1e-6f)
        assertEquals(48, own.cornerSliderPct) // 0.24 of the side is 48% of fully round
        assertEquals(50, own.depthSliderPct) // 5 dp of 10

        val set = own.copy(cornerPct = 100, depthPct = 0)
        assertEquals(0.5f, set.cornerRatio, 1e-6f)
        assertEquals(0f, set.depthDp, 1e-6f)
        assertTrue(set.hintOnTop) // fully round now, so the hint moves to the top
        assertFalse(own.hintOnTop)

        val other = set.withShape(KeyShape.MT3)
        assertEquals(KeyboardStyle.OWN, other.cornerPct)
        assertEquals(KeyShape.MT3.depthDp, other.depthDp, 1e-6f)
    }

    @Test
    fun `round keys take the corner and 3D height sliders, and reset to their own look (#434)`() {
        for (shape in listOf(KeyShape.TYPEWRITER, KeyShape.ANTIQUE)) {
            val own = KeyboardStyle(shape = shape)
            assertEquals(shape.cornerRatio, own.cornerRatio, 1e-6f)
            assertEquals(shape.depthDp, own.depthDp, 1e-6f)
            assertEquals("$shape is fully round by its own", 100, own.cornerSliderPct)
            assertFalse("a fully round cap has no corner for a symbol", own.cornerHints)
            assertFalse(own.hintOnTop)

            val tuned = own.copy(cornerPct = 30, depthPct = 90)
            assertEquals(0.15f, tuned.cornerRatio, 1e-6f)
            assertEquals(9f, tuned.depthDp, 1e-6f)
            assertTrue("a rounded square has corners for the symbols", tuned.cornerHints)
            assertFalse(tuned.hintOnTop)
            assertEquals(tuned, KeyboardStyle.fromMap(tuned.toMap()))
            // "Reset to the shape's own" and choosing the shape again bring back its look.
            assertEquals(own, tuned.copy(cornerPct = KeyboardStyle.OWN, depthPct = KeyboardStyle.OWN))
            assertEquals(own, tuned.withShape(shape))
        }
        assertTrue(KeyboardStyle(shape = KeyShape.PILL).cornerHints)
    }

    @Test
    fun `the rim is the theme's own by default, also for settings saved before the choice (#435)`() {
        assertEquals(RimColor.THEME, KeyboardStyle().rimColor)
        assertEquals(RimFinish.THEME, KeyboardStyle().rimFinish)
        val walnut = Themes.byId("walnut_brass")
        val vintage = KeyboardStyle().withTheme(walnut)
        assertEquals(walnut.metal, vintage.metal)
        // What an older version saved: no rim keys at all.
        val old = KeyboardStyle.fromMap(vintage.toMap() - KeyboardStyle.RIM_COLOR - KeyboardStyle.RIM_FINISH)
        assertEquals(vintage, old)
        assertEquals(walnut.metal, old.metal)
        val broken = KeyboardStyle.fromMap(mapOf(KeyboardStyle.RIM_COLOR to "UNOBTAINIUM", KeyboardStyle.RIM_FINISH to "rusty"))
        assertEquals(RimColor.THEME, broken.rimColor)
        assertEquals(RimFinish.THEME, broken.rimFinish)
    }

    @Test
    fun `every rim color and finish is stored and loaded, and a chosen metal replaces the theme's (#435)`() {
        val vintage = KeyboardStyle().withTheme(Themes.byId("walnut_brass"))
        for (c in RimColor.entries) for (f in RimFinish.entries) {
            val style = vintage.copy(rimColor = c, rimFinish = f)
            assertEquals("$c $f", style, KeyboardStyle.fromMap(style.toMap()))
            assertEquals(c.metal ?: vintage.theme.metal, style.metal)
        }
        assertEquals(Metal.GOLD, vintage.copy(rimColor = RimColor.GOLD).metal)
        assertEquals(Metal.CHROME, vintage.copy(rimColor = RimColor.SILVER).metal)
        // Another round shape keeps the chosen rim; a theme with its own keys brings its own rim back.
        val gold = vintage.copy(rimColor = RimColor.GOLD, rimFinish = RimFinish.WORN)
        assertEquals(RimColor.GOLD, gold.withShape(KeyShape.TYPEWRITER).rimColor)
        assertEquals(RimFinish.WORN, gold.withShape(KeyShape.TYPEWRITER).rimFinish)
        val reskinned = gold.withTheme(Themes.byId("walnut_brass"))
        assertEquals(RimColor.THEME, reskinned.rimColor)
        assertEquals(RimFinish.THEME, reskinned.rimFinish)
        assertTrue("the picker offers at least the asked metals", RimColor.entries.size >= 8)
    }

    @Test
    fun `the theme's own finish draws the metal as it always was, the others change it (#435)`() {
        for (m in Metal.entries) {
            assertEquals(listOf(m.light, m.mid, m.dark), RimPainter.shades(m, RimFinish.THEME).toList())
            for (f in RimFinish.entries - RimFinish.THEME) {
                assertTrue("$m $f", RimPainter.shades(m, f).toList() != listOf(m.light, m.mid, m.dark))
            }
            // Worn metal is duller and darker than polished.
            val worn = RimPainter.shades(m, RimFinish.WORN)
            assertTrue("$m worn shadow", luminance(worn[2]) <= luminance(m.dark))
            assertTrue("$m worn highlight", luminance(worn[0]) <= luminance(m.light))
        }
    }

    @Test
    fun `legends on round keys sit on an opaque face, so no rim color or finish shows under them (#435)`() {
        // The legend is drawn on the face inside the rim, never on the metal. The face is opaque, so
        // the rim's color and finish cannot change what the legend is read against. That holds for the
        // see-through glass keys of a background (#163) too: on a round key their face is the solid glass color.
        val glass = Backdrop.BUILT_IN.map(BackdropKeys::forBackdrop) +
            listOf(0, 50, 85).map { BackdropKeys.forPhoto(0xFF808080.toInt(), it) }
        assertTrue("the backgrounds' keys are glass", glass.all { it.letter.glass })
        assertTrue("and see-through", glass.any { (it.letter.top ushr 24) < 0xFF })
        for (t in ThemeSides.EVERY_SIDE + glass) for (p in listOf(t.letter, t.function, t.accent)) {
            val face = p.rimmedFace(0f)
            assertEquals("${t.id}: the round key's face is opaque", 0xFF, face ushr 24)
            val ratio = contrast(p.legend, face)
            assertTrue("${t.id}: legend contrast $ratio on the face", ratio >= MIN_CONTRAST)
        }
    }

    @Test
    fun `shape settings and key width are stored, clamped, and missing ones follow the shape`() {
        val style = KeyboardStyle(cornerPct = 30, depthPct = 70, widthPct = 80)
        assertEquals(style, KeyboardStyle.fromMap(style.toMap()))
        val loaded = KeyboardStyle.fromMap(
            mapOf(KeyboardStyle.CORNER to "500", KeyboardStyle.DEPTH to "-7", KeyboardStyle.WIDTH to "10"),
        )
        assertEquals(KeyboardStyle.CORNER_RANGE.last, loaded.cornerPct)
        assertEquals(KeyboardStyle.DEPTH_RANGE.first, loaded.depthPct)
        assertEquals(KeyboardStyle.WIDTH_RANGE.first, loaded.widthPct)
        val old = KeyboardStyle.fromMap(emptyMap())
        assertEquals(KeyboardStyle.OWN, old.cornerPct)
        assertEquals(KeyboardStyle.OWN, old.depthPct)
        assertEquals(100, old.widthPct)
    }

    @Test
    fun `a skin theme brings its shape as designed`() {
        val skin = Themes.ALL.first { it.skin != null }
        val styled = KeyboardStyle(cornerPct = 0, depthPct = 0).withTheme(skin)
        assertEquals(KeyboardStyle.OWN, styled.cornerPct)
        assertEquals(KeyboardStyle.OWN, styled.depthPct)
    }

    private fun luminance(argb: Int): Double {
        fun ch(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
    }

    private companion object {
        const val MIN_CONTRAST = 4.5
    }
}
