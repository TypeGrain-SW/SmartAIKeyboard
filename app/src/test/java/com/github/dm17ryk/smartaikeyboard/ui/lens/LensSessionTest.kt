package com.github.dm17ryk.smartaikeyboard.ui.lens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One touch in lens mode (#401): the focus follows the finger, a hold opens the extras, the lift types or cancels. */
class LensSessionTest {

    // Keys 1000 x 400 px: a row of ten keys, 100 px each, at the bottom of a taller keyboard.
    private val keyboard = LensRect(0f, 0f, 1000f, 400f)
    private val row = (0 until 10).map { LensRect(it * 100f, 300f, it * 100f + 100f, 400f) }

    private fun session(start: LensPoint = LensPoint(450f, 350f)) = LensSession(row, keyboard, start)

    @Test
    fun `the focus starts on the key under the finger`() {
        val s = session()
        assertEquals(4, s.focused)
        assertEquals(LensPoint(450f, 350f), s.finger)
        assertFalse(s.outside)
    }

    @Test
    fun `the focus follows the finger one to one`() {
        val s = session()
        assertEquals(LensChange.NONE, s.move(LensPoint(480f, 360f)))
        assertEquals(4, s.focused)
        assertEquals(LensChange.KEY, s.move(LensPoint(720f, 360f)))
        assertEquals(7, s.focused)
        assertEquals(LensChange.KEY, s.move(LensPoint(10f, 390f)))
        assertEquals(0, s.focused)
        assertEquals("each change counted", 2, s.changes)
    }

    @Test
    fun `lifting types the key in focus`() {
        val s = session()
        s.move(LensPoint(250f, 350f))
        assertEquals(LensOutcome.TYPE to 2, s.release(LensPoint(260f, 340f)))
    }

    @Test
    fun `lifting off the keys cancels`() {
        val s = session()
        assertEquals(LensOutcome.CANCEL_OUTSIDE to null, s.release(LensPoint(450f, -20f)))
        assertTrue(s.outside)
    }

    @Test
    fun `with the extra characters open, the finger picks among them`() {
        val s = session()
        val grid = LensExtrasGrid.layout(3, row[4], 100f, 100f, 0f, keyboard)
        s.openExtras(grid)
        assertEquals("the finger is still on the key, below them", -1, s.extraFocused)
        assertEquals(LensChange.EXTRA, s.move(grid.cells[1].centre))
        assertEquals(1, s.extraFocused)
        assertEquals("the key in focus stays", 4, s.focused)
        assertEquals(LensOutcome.EXTRA to 1, s.release(grid.cells[1].centre))
    }

    @Test
    fun `lifting away from the extra characters cancels`() {
        val s = session()
        val grid = LensExtrasGrid.layout(3, row[4], 100f, 100f, 0f, keyboard)
        s.openExtras(grid)
        s.move(grid.cells[0].centre)
        val (outcome, picked) = s.release(LensPoint(900f, 350f))
        assertEquals(LensOutcome.CANCEL_EXTRAS, outcome)
        assertNull(picked)
    }

    @Test
    fun `an extra character drawn outside the key rows is still typed`() {
        // Only the row counts as keys: the extra characters open above it, outside.
        val s = LensSession(row, LensRect(0f, 300f, 1000f, 400f), LensPoint(450f, 350f))
        val grid = LensExtrasGrid.layout(3, row[4], 100f, 100f, 0f, keyboard)
        s.openExtras(grid)
        val cell = grid.cells[2].centre
        assertTrue("above the row", cell.y < 300f)
        assertEquals(LensOutcome.EXTRA to 2, s.release(cell))
    }

    @Test
    fun `extra characters opened under the finger - lifting in place types none, moving off and back picks it`() {
        // Three rows of tall cells fit neither above nor below the key: drawn from the top, one under the finger.
        val s = session()
        val grid = LensExtrasGrid.layout(15, row[4], 100f, 120f, 0f, keyboard)
        val under = grid.at(s.finger)
        assertTrue("an option under the finger: the case to guard", under >= 0)
        s.openExtras(grid)
        assertEquals(-1, s.extraFocused)
        assertEquals(LensChange.NONE, s.move(LensPoint(s.finger.x + 2f, s.finger.y + 1f)))
        assertEquals(LensOutcome.CANCEL_EXTRAS to null, s.release(s.finger))

        val again = session()
        again.openExtras(grid)
        val other = (under + 1) % grid.cells.size
        again.move(grid.cells[other].centre)
        assertEquals(other, again.extraFocused)
        again.move(grid.cells[under].centre)
        assertEquals("left once, it can be picked", under, again.extraFocused)
        assertEquals(LensOutcome.EXTRA to under, again.release(grid.cells[under].centre))
    }

    @Test
    fun `off the keys no key is in focus, and coming back focuses it again`() {
        val s = LensSession(row, LensRect(0f, 300f, 1000f, 400f), LensPoint(450f, 350f))
        assertEquals(4, s.focused)
        assertEquals(LensChange.KEY, s.move(LensPoint(450f, 250f)))
        assertEquals(-1, s.focused)
        assertTrue(s.outside)
        assertEquals(LensChange.KEY, s.move(LensPoint(450f, 350f)))
        assertEquals(4, s.focused)
    }

    @Test
    fun `the lens shows a cancel only where lifting cancels - with the extras open, away from them`() {
        val s = LensSession(row, LensRect(0f, 300f, 1000f, 400f), LensPoint(450f, 350f))
        assertFalse(s.cancelling)
        s.move(LensPoint(450f, 250f))
        assertTrue("off the keys", s.cancelling)
        s.move(LensPoint(450f, 350f))
        assertFalse(s.cancelling)
        val grid = LensExtrasGrid.layout(3, row[4], 100f, 100f, 0f, keyboard)
        s.openExtras(grid)
        s.move(grid.cells[2].centre)
        assertTrue("drawn off the key rows", s.outside)
        assertFalse("an extra in focus there is typed, so no cancel is shown", s.cancelling)
        s.move(LensPoint(900f, 350f))
        assertTrue("on the keys but away from the extras: lifting cancels them", s.cancelling)
    }

    @Test
    fun `no keys, nothing typed`() {
        val s = LensSession(emptyList(), keyboard, LensPoint(10f, 10f))
        assertEquals(-1, s.focused)
        assertEquals(LensOutcome.CANCEL_OUTSIDE to null, s.release(LensPoint(10f, 10f)))
    }
}
