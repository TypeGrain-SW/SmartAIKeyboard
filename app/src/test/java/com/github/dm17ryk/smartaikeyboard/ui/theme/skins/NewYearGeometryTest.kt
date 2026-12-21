package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a New Year special key's badge goes and how big it is (#535). */
class NewYearGeometryTest {
    private val density = 3f
    private fun dp(v: Float) = v * density

    private fun badge(box: OutlineShape.RoundBox): FloatArray = FloatArray(3).also { NewYearGeometry.badge(box, density, it) }

    private fun rounded(wDp: Float, hDp: Float) = OutlineShape.RoundBox(0f, 0f, dp(wDp), dp(hDp), dp(6f), dp(6f))

    private fun round(dDp: Float) = OutlineShape.RoundBox(0f, 0f, dp(dDp), dp(dDp), dp(dDp) / 2f, dp(dDp) / 2f)

    @Test
    fun `a badge grows with a large key`() {
        val r = badge(rounded(50f, 52f))[2]
        assertEquals(dp(50f) * 0.21f, r, 0.01f)
    }

    @Test
    fun `on a low keyboard a badge keeps its least size`() {
        // About 80% of the keyboard's height: a share of the key alone would fall under 7.5 dp.
        assertEquals(dp(7.5f), badge(rounded(30f, 32f))[2], 0.01f)
        assertEquals(dp(7.5f), badge(round(32f))[2], 0.01f)
    }

    @Test
    fun `a narrow key caps the least size by its width and keeps the badge on the key`() {
        // The symbols page's 123: narrow and tall.
        val box = rounded(20f, 50f)
        val (x, y, r) = badge(box).let { Triple(it[0], it[1], it[2]) }
        assertTrue("smaller than the least size: $r", r < dp(7.5f))
        assertEquals(dp(20f) * 0.26f, r, 0.01f)
        assertTrue("inside the key", x - r >= box.left && x + r <= box.right && y - r >= box.top)
    }
}
