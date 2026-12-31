package com.github.dm17ryk.smartaikeyboard.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitLayoutTest {

    private fun halves(row: String, doubled: Boolean) =
        SplitLayout.halves(row.toList(), doubled).let { h -> "${h.left.joinToString("")}|${h.right.joinToString("")}" }

    @Test
    fun `the middle letters stand on both halves`() {
        assertEquals("qwerty|tyuiop", halves("qwertyuiop", true))
        assertEquals("asdfg|ghjkl", halves("asdfghjkl", true))
        assertEquals("йцукенг|нгшщзхъ", halves("йцукенгшщзхъ", true))
        assertEquals("фывапр|ролджэ", halves("фывапролджэ", true))
    }

    @Test
    fun `without doubling every key is there once`() {
        assertEquals("qwert|yuiop", halves("qwertyuiop", false))
        assertEquals("asdfg|hjkl", halves("asdfghjkl", false))
        assertEquals("a|", halves("a", true))
    }

    @Test
    fun `the gap follows its setting until the halves would be too narrow`() {
        assertEquals(350, SplitLayout.halfPx(1000, 1f, 30))
        assertEquals(266, SplitLayout.halfPx(600, 1f, 30))
        assertEquals("never wider than half the row", 200, SplitLayout.halfPx(400, 1f, 30))
        for (width in 600..1400 step 50) for (gap in SplitLayout.GAP_RANGE) {
            assertTrue("$width $gap", 2 * SplitLayout.halfPx(width, 1f, gap) < width)
        }
    }

    @Test
    fun `offered from 600 dp`() {
        assertEquals(false, SplitLayout.fits(599.9f))
        assertEquals(true, SplitLayout.fits(600f))
    }

    @Test
    fun `a half takes presses one key into the gap, never past its middle`() {
        assertEquals(40, SplitLayout.reachPx(gapPx = 300, keyPx = 40))
        assertEquals(20, SplitLayout.reachPx(gapPx = 40, keyPx = 40))
        assertEquals(0, SplitLayout.reachPx(gapPx = 0, keyPx = 40))
    }
}
