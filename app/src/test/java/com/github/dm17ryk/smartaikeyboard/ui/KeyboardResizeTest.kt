package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Resizing the keyboard (#25): the grabber's drag mapped to a height, and "Responsive keys", which
 * decides whether the keys grow and shrink with the height or keep their size with room below them.
 */
class KeyboardResizeTest {

    private val density = 3f

    /** What the rows that grow with the height (four rows of keys and the bottom row, 242dp at 100%) gain per percent. */
    private fun onePctPx(density: Float, fit: Float = 1f) = 242 * density * fit / 100

    // ------------------------------------------------------------ responsive keys

    @Test
    fun `responsive keys are on by default, as the keys always grew with the height`() {
        assertTrue(KeyboardStyle().responsiveKeys)
        assertTrue("a style saved before the setting", KeyboardStyle.fromMap(emptyMap()).responsiveKeys)
        val off = KeyboardStyle(heightPct = 120, responsiveKeys = false)
        assertEquals(off, KeyboardStyle.fromMap(off.toMap()))
        assertFalse(KeyboardStyle.fromMap(mapOf(KeyboardStyle.RESPONSIVE_KEYS to "false")).responsiveKeys)
    }

    @Test
    fun `with responsive keys the keys take the whole height and nothing is left below them`() {
        for (pct in KeyboardStyle.HEIGHT_RANGE) {
            val s = KeyboardStyle(heightPct = pct)
            assertEquals("$pct%", pct, KeyboardSize.keysPct(s))
            assertEquals("$pct%", 0, KeyboardSize.spaceBelowPx(s, density))
        }
    }

    @Test
    fun `without responsive keys a taller keyboard keeps its keys and adds the space below them`() {
        val default = KeyboardStyle(heightPct = 100)
        val on = KeyboardStyle(heightPct = 130)
        val off = on.copy(responsiveKeys = false)
        assertEquals(100, KeyboardSize.keysPct(off))
        assertEquals(KeyboardSize.keyRowPx(default, density), KeyboardSize.keyRowPx(off, density))
        assertEquals(KeyboardSize.bottomRowPx(default, density), KeyboardSize.bottomRowPx(off, density))
        assertEquals(KeyboardSize.pageHeightPx(default, density), KeyboardSize.pageHeightPx(off, density))
        val below = KeyboardSize.spaceBelowPx(off, density)
        assertTrue("$below px below the keys", below > 0)
        // The keyboard is as tall as with responsive keys: only the keys' share of it differs.
        assertEquals(KeyboardSize.pageHeightPx(on, density), KeyboardSize.pageHeightPx(off, density) + below)
    }

    @Test
    fun `without responsive keys a lower keyboard still shrinks its keys, having no room below to give up`() {
        val on = KeyboardStyle(heightPct = 85)
        val off = on.copy(responsiveKeys = false)
        assertEquals(85, KeyboardSize.keysPct(off))
        assertEquals(KeyboardSize.keyRowPx(on, density), KeyboardSize.keyRowPx(off, density))
        assertEquals(0, KeyboardSize.spaceBelowPx(off, density))
    }

    /** A phone upright and turned, a small tablet turned and a large one upright: density and window height in px. */
    private val screens = listOf(
        "phone upright" to (3f to 891 * 3),
        "phone turned" to (3f to 411 * 3),
        "small tablet turned" to (2f to 600 * 2),
        "large tablet upright" to (2f to 1280 * 2),
    )

    @Test
    fun `the keyboard is as tall either way, upright, turned and on tablets`() {
        for ((name, screen) in screens) {
            val (d, windowPx) = screen
            for (pct in listOf(70, 85, 100, 115, 130, 140)) for (gapDp in listOf(0, 4, 10)) {
                val on = KeyboardStyle(heightPct = pct, gapDp = gapDp)
                val off = on.copy(responsiveKeys = false)
                val what = "$name, $pct%, gap $gapDp"
                val fit = KeyboardSize.windowFit(on, d, windowPx)
                assertEquals(what, fit, KeyboardSize.windowFit(off, d, windowPx))
                assertEquals(what, KeyboardSize.backdropHeightPx(on, d, windowPx, 0), KeyboardSize.backdropHeightPx(off, d, windowPx, 0))
                assertEquals(
                    what,
                    KeyboardSize.pageHeightPx(on, d, fit),
                    KeyboardSize.pageHeightPx(off, d, fit) + KeyboardSize.spaceBelowPx(off, d, fit),
                )
                // The kept keys are never shorter than a short window lets the responsive ones be.
                val touch = KeyboardSize.keyRowPx(off, d, fit) + KeyboardSize.rowGapPx(off, d) / 2
                assertTrue("$what: $touch px", touch >= KeyboardSize.MIN_KEY_TOUCH_DP * d - 0.01f || pct < 100)
            }
        }
    }

    // ------------------------------------------------------------ the grabber's drag

    @Test
    fun `dragging up by a percent's worth of rows adds a percent, down takes one away`() {
        val one = onePctPx(density)
        assertEquals(110, KeyboardSize.heightPctAfterDrag(100, -10 * one, density))
        assertEquals(90, KeyboardSize.heightPctAfterDrag(100, 10 * one, density))
        assertEquals(125, KeyboardSize.heightPctAfterDrag(115, -10 * one, density))
    }

    @Test
    fun `no drag, or a finger's tremble, leaves the height as it was`() {
        assertEquals(100, KeyboardSize.heightPctAfterDrag(100, 0f, density))
        assertEquals(100, KeyboardSize.heightPctAfterDrag(100, -2f, density))
        assertEquals(100, KeyboardSize.heightPctAfterDrag(100, 2f, density))
    }

    @Test
    fun `a short window's fitted rows take less drag per percent`() {
        val fit = 0.8f
        assertEquals(110, KeyboardSize.heightPctAfterDrag(100, -10 * onePctPx(density, fit), density, fit))
    }

    @Test
    fun `the drag stops at the ends of the height slider`() {
        val range = KeyboardStyle.HEIGHT_RANGE
        assertEquals(range.last, KeyboardSize.heightPctAfterDrag(100, -10_000f, density))
        assertEquals(range.first, KeyboardSize.heightPctAfterDrag(100, 10_000f, density))
        // A height from outside the range starts at its nearest end.
        assertEquals(range.last, KeyboardSize.heightPctAfterDrag(200, 0f, density))
        assertEquals(range.first, KeyboardSize.heightPctAfterDrag(10, 0f, density))
    }

    @Test
    fun `the keyboard's top follows the finger, within a percent`() {
        for (d in listOf(1f, 2f, 2.625f, 3f)) for (start in listOf(70, 100, 130)) {
            val from = KeyboardSize.pageHeightPx(KeyboardStyle(heightPct = start), d)
            for (dy in -400..400 step 7) {
                val pct = KeyboardSize.heightPctAfterDrag(start, dy * d, d)
                if (pct == KeyboardStyle.HEIGHT_RANGE.first || pct == KeyboardStyle.HEIGHT_RANGE.last) continue
                val grew = KeyboardSize.pageHeightPx(KeyboardStyle(heightPct = pct), d) - from
                // The finger moved -dy (up is negative): off by the percent's rounding at most, and by
                // the rows' own, which round each of the five rows to a whole dp.
                val off = abs(grew + dy * d)
                assertTrue("density $d, from $start%, dy $dy dp: grew $grew px", off <= onePctPx(d) + 5 * d)
            }
        }
    }
}
