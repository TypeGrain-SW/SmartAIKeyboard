package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keys that interlock in a honeycomb (#482): which rows, which way, and how far the keycaps reach. */
class HoneycombTest {

    /** The Russian letters page: ten digits, three rows of eleven keys, the bottom row. */
    private val russian = listOf(
        Honeycomb.Row(10, alike = true),
        Honeycomb.Row(11, alike = true),
        Honeycomb.Row(11, alike = true),
        Honeycomb.Row(11, alike = true),
        Honeycomb.Row(6, alike = false),
    )

    @Test
    fun `alike rows of as many keys interlock, left, right, left`() {
        val plan = Honeycomb.plan(russian, GAP_X, GAP_Y)
        assertTrue("the digits have another pitch", stays(plan[0]))
        assertEquals(-Honeycomb.STAGGER, plan[1].first().stagger)
        assertEquals(Honeycomb.STAGGER, plan[2].first().stagger)
        assertEquals(-Honeycomb.STAGGER, plan[3].first().stagger)
        assertTrue("the bottom row stays as it is", stays(plan[4]))
        // The points reach only toward a row they interlock with.
        assertTrue(plan[1].all { !it.up && it.down })
        assertTrue(plan[2].all { it.up && it.down })
        assertTrue(plan[3].all { it.up && !it.down })
    }

    @Test
    fun `a row of other keys or another count stays as it is`() {
        val plan = Honeycomb.plan(listOf(Honeycomb.Row(10, true), Honeycomb.Row(9, true), Honeycomb.Row(9, false), Honeycomb.Row(5, false)), GAP_X, GAP_Y)
        assertTrue(plan.all(::stays))
        assertEquals(listOf(10, 9, 9, 5), plan.map { it.size })
        // The last row never interlocks, even when it is alike.
        assertTrue(Honeycomb.plan(listOf(Honeycomb.Row(10, true), Honeycomb.Row(10, true)), GAP_X, GAP_Y).all(::stays))
    }

    @Test
    fun `neighbouring rows are half a key apart, and the end keys stay whole in the keyboard`() {
        val plan = Honeycomb.plan(russian, GAP_X, GAP_Y)
        val w = 80f
        val h = 120f
        val out = FloatArray(4)
        val cell = w + GAP_X
        val keys = 11
        // Eleven hexagons and half of one share the row's room (#593).
        val pitch = cell * keys / (keys + 0.5f)
        val trim = Honeycomb.TRIM * h
        // Row 1 moves left: its first key keeps its left edge, its last one ends half a hexagon short.
        Honeycomb.reach(plan[1].first(), w, h, out)
        assertEquals(trim, out[0], EPS)
        Honeycomb.reach(plan[1].last(), w, h, out)
        assertEquals(-pitch / 2f - trim, out[2], EPS)
        // Row 2 moves right: its last key keeps its right edge, its first one starts half a hexagon in.
        Honeycomb.reach(plan[2].last(), w, h, out)
        assertEquals(-trim, out[2], EPS)
        Honeycomb.reach(plan[2].first(), w, h, out)
        assertEquals(pitch / 2f + trim, out[0], EPS)
        // Every hexagon of a staggered row is as wide, the end ones too: none looks cut by the screen's edge.
        for (row in listOf(plan[1], plan[2], plan[3])) for (key in row) {
            Honeycomb.reach(key, w, h, out)
            assertEquals("key ${key.index}", pitch - GAP_X - 2f * trim, w + out[2] - out[0], EPS)
        }
        // The same key of the next row is half a hexagon to the right.
        val left = FloatArray(4)
        Honeycomb.reach(plan[1][5], w, h, left)
        Honeycomb.reach(plan[2][5], w, h, out)
        assertEquals("half a key apart", pitch / 2f, out[0] - left[0], EPS)
    }

    @Test
    fun `a row that stays as it is only stands a little narrower`() {
        val out = FloatArray(4)
        val h = 120f
        Honeycomb.reach(Honeycomb.plan(russian, GAP_X, GAP_Y)[0][3], 90f, h, out)
        val trim = Honeycomb.TRIM * h
        assertEquals(trim, out[0], EPS)
        assertEquals(-trim, out[2], EPS)
        assertEquals(0f, out[1], EPS)
        assertEquals(0f, out[3], EPS)
    }

    @Test
    fun `the points close the gap between the rows to the gap beside a key`() {
        val plan = Honeycomb.plan(russian, GAP_X, GAP_Y)
        val w = 80f
        val h = 120f
        val above = FloatArray(4)
        val below = FloatArray(4)
        Honeycomb.reach(plan[1][3], w, h, above)
        Honeycomb.reach(plan[2][3], w, h, below)
        val trim = Honeycomb.TRIM * h
        // The staggered hexagons' own width (#593): eleven of them and half of one share the row.
        val drawn = (w + GAP_X) * 11 / 11.5f - GAP_X
        val point = CraftOutlines.hexPoint(drawn - 2f * trim, h)
        // From the notch between two keys above to the point of the key below it: as wide as the space
        // between two hexagons side by side (the gap and the trim of both).
        val gap = GAP_Y - above[3] - below[1] + point
        assertEquals(GAP_X + 2f * trim, gap, EPS)
    }

    private fun stays(row: List<Honeycomb.Interlock>) = row.all { it.stagger == 0f && !it.up && !it.down }

    private companion object {
        const val GAP_X = 6
        const val GAP_Y = 10
        const val EPS = 0.01f
    }
}
