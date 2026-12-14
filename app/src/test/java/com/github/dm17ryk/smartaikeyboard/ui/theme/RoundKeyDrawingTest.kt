package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Round keys as the keycap draws them: Corner rounding and 3D height change their cap and metal wall
 * (#434), and the rim's metal and finish change their pixels, a worn rim the same way on every draw (#435).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoundKeyDrawingTest {

    private val density = 3f

    private fun keycap(style: KeyboardStyle, w: Int = W, h: Int = H) = KeycapDrawable(
        style.theme.letter, style.shape, style.theme.dark, density, 100L, style.theme.morph, style.mechanical, style.metal,
        cornerRatio = style.cornerRatio, depthDp = style.depthDp, finish = style.rimFinish,
    ).apply { setBounds(0, 0, w, h) }

    private fun rim(style: KeyboardStyle) = keycap(style).restingRim()!!

    @Test
    fun `at their own rounding round keys are as round as ever, and the slider squares them off`() {
        for (shape in ROUND) {
            val own = rim(KeyboardStyle(shape = shape))
            // The cap is as tall as the key is wide here (W less the margins): round, radius half of it.
            assertEquals("$shape round", (W - 2 * density) / 2f, own.first, 0.01f)
            assertEquals("$shape square", 0f, rim(KeyboardStyle(shape = shape, cornerPct = 0)).first, 0.01f)
            val tuned = rim(KeyboardStyle(shape = shape, cornerPct = 30)).first
            assertEquals("$shape at 30% of round", own.first * 0.3f, tuned, 0.01f)
            assertEquals("$shape at 100% is its own", own.first, rim(KeyboardStyle(shape = shape, cornerPct = 100)).first, 0.01f)
        }
    }

    @Test
    fun `3D height sets the metal wall of round keys`() {
        for (shape in ROUND) {
            assertEquals("$shape own", shape.depthDp * density, rim(KeyboardStyle(shape = shape)).second, 0.01f)
            assertEquals("$shape none", 0f, rim(KeyboardStyle(shape = shape, depthPct = 0)).second, 0.01f)
            assertEquals("$shape highest", KeyboardStyle.MAX_DEPTH_DP * density, rim(KeyboardStyle(shape = shape, depthPct = 100)).second, 0.01f)
            // Realistic mechanical keycaps stand on a taller stem.
            val mechanical = rim(KeyboardStyle(shape = shape, mechanical = true)).second
            assertTrue("$shape mechanical $mechanical", mechanical > shape.depthDp * density)
        }
        assertNull("other shapes have no rim", keycap(KeyboardStyle(shape = KeyShape.SA)).restingRim())
    }

    @Test
    fun `the rim's metal and finish change the drawn key`() {
        val own = KeyboardStyle().withTheme(Themes.byId("walnut_brass"))
        val base = draw(keycap(own))
        for (c in RimColor.entries - RimColor.THEME) {
            if (c.metal == own.theme.metal) continue
            assertFalse("$c", base.sameAs(draw(keycap(own.copy(rimColor = c)))))
        }
        for (f in RimFinish.entries - RimFinish.THEME) {
            val finished = own.copy(rimFinish = f)
            assertFalse("$f", base.sameAs(draw(keycap(finished))))
            // Theme (the default color) with a finish is the theme's own metal named outright, with that finish.
            val named = RimColor.entries.single { it.metal == own.theme.metal }
            assertTrue("$f: Theme is $named", draw(keycap(finished)).sameAs(draw(keycap(finished.copy(rimColor = named)))))
        }
    }

    /**
     * At the shape's own corner and height with the theme's rim, round keys draw what they drew before
     * #434 and #435: the reference images in test resources `round_keys_master/` were drawn by master's
     * keycap (21751c10), one theme for each metal in light and dark.
     */
    @Test
    fun `at their own settings round keys draw exactly as before`() {
        val seen = mutableSetOf<Pair<Metal, Boolean>>()
        var compared = 0
        for (t in Themes.ALL) {
            if (t.morph || !seen.add(t.metal to t.dark)) continue
            for (shape in ROUND) {
                val name = "${t.id}__${shape.name}"
                val expected = javaClass.classLoader!!.getResourceAsStream("round_keys_master/$name.png").use {
                    assertNotNull("the reference $name", it)
                    BitmapFactory.decodeStream(it)
                }
                val drawn = draw(keycap(KeyboardStyle().withTheme(t).withShape(shape)))
                assertEquals("$name width", expected.width, drawn.width)
                assertEquals("$name height", expected.height, drawn.height)
                var off = 0
                for (y in 0 until H) for (x in 0 until W) {
                    if (channelDiff(expected.getPixel(x, y), drawn.getPixel(x, y)) > CHANNEL_SLACK) off++
                }
                assertTrue("$name: $off pixels differ from master's", off <= W * H * OFF_SHARE)
                compared++
            }
        }
        assertEquals("every reference compared", 14, compared)
    }

    /**
     * The largest difference of two pixels' premultiplied channels (alpha, and each colour times alpha):
     * [Bitmap.getPixel] gives colour un-premultiplied, which blows the rounding of faint edge pixels up.
     */
    private fun channelDiff(a: Int, b: Int): Int {
        val aa = a ushr 24
        val ba = b ushr 24
        fun premul(c: Int, alpha: Int, shift: Int) = ((c ushr shift and 0xFF) * alpha + 127) / 255
        return maxOf(abs(aa - ba), (0..16 step 8).maxOf { shift -> abs(premul(a, aa, shift) - premul(b, ba, shift)) })
    }

    @Test
    fun `a worn rim keeps each key's marks on every draw, and neighbours differ`() {
        val worn = KeyboardStyle(shape = KeyShape.TYPEWRITER, rimColor = RimColor.COPPER, rimFinish = RimFinish.WORN)
        fun key(seed: Int) = keycap(worn).apply { wearSeed = seed }
        val q = key('q'.code)
        val first = draw(q)
        assertTrue("redrawn the same", first.sameAs(draw(q)))
        assertTrue("a new keycap for the same key", first.sameAs(draw(key('q'.code))))
        assertFalse("another key", first.sameAs(draw(key('w'.code))))
        assertNotNull(RimPainter.patinaOf(-7)) // any seed, negative too, picks a pattern
        assertTrue(RimPainter.patinaOf('q'.code).sameAs(RimPainter.patinaPattern(Math.floorMod('q'.code, RimPainter.PATINA_KINDS))))
    }

    private fun draw(d: KeycapDrawable): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        d.draw(Canvas(bmp))
        return bmp
    }

    private companion object {
        const val W = 120
        const val H = 160
        val ROUND = listOf(KeyShape.TYPEWRITER, KeyShape.ANTIQUE)
        /** Rounding of the renderer on another machine: a channel may be this far off... */
        const val CHANNEL_SLACK = 2
        /** ...and a few edge pixels more; a changed shade or shape moves far more of the key. */
        const val OFF_SHARE = 0.002f
    }
}
