package com.github.dm17ryk.smartaikeyboard.ui.lens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One hold of the lens key (#401): the lens moves over the keys, picks the key under it, and the lift types it or cancels. */
class LensSessionTest {

    // A keyboard 1000 x 400 px: a row of ten keys, 100 px each, on top; the lens key at the bottom left.
    private val keyboard = LensRect(0f, 0f, 1000f, 400f)
    private val row = (0 until 10).map { LensRect(it * 100f, 0f, it * 100f + 100f, 100f) }
    private val lensKey = LensRect(0f, 300f, 100f, 400f)
    private val onLensKey = LensPoint(50f, 350f)

    /** The lens moves right 1 px per ms while the finger is off; down offsets move it down. */
    private val steady = LensMotion { focus, dx, dy, dtMs ->
        LensPoint(focus.x + kotlin.math.sign(dx) * dtMs, focus.y + kotlin.math.sign(dy) * dtMs)
    }

    private fun session(start: LensPoint = LensPoint(450f, 50f)) =
        LensSession(row, LensGesture(lensKey, keyboard), steady, start)

    @Test
    fun `the lens starts over the key under its start`() {
        val s = session()
        assertEquals(4, s.selected)
        assertEquals(LensPoint(450f, 50f), s.focus)
    }

    @Test
    fun `a start off the keys is moved onto them`() {
        val s = session(LensPoint(450f, 380f))
        assertEquals(LensPoint(450f, 100f), s.focus)
        assertEquals(4, s.selected)
    }

    @Test
    fun `steering moves the lens and tells when the key under it changes`() {
        val s = session()
        assertFalse(s.step(onLensKey, 10f, 0f, 40)) // 490: still the fifth key
        assertTrue(s.step(onLensKey, 10f, 0f, 20)) // 510: the sixth
        assertEquals(5, s.selected)
        assertEquals(1, s.changes)
    }

    @Test
    fun `the lens stays over the keys`() {
        val s = session()
        s.step(onLensKey, 10f, 10f, 2000)
        assertEquals(LensPoint(1000f, 100f), s.focus)
        assertEquals(9, s.selected)
    }

    @Test
    fun `lifting on the keyboard types the key under the lens`() {
        val s = session()
        s.step(LensPoint(200f, 300f), 150f, 0f, 120) // the finger slid off the lens key: 570
        assertEquals(LensOutcome.TYPE to 5, s.release(LensPoint(200f, 300f)))
    }

    @Test
    fun `lifting without moving types the key the lens opened over`() {
        assertEquals(LensOutcome.TYPE to 4, session().release(onLensKey))
    }

    @Test
    fun `lifting above the keyboard cancels`() {
        val s = session()
        val (outcome, key) = s.release(LensPoint(300f, -20f))
        assertEquals(LensOutcome.CANCEL_OUTSIDE, outcome)
        assertNull(key)
    }

    @Test
    fun `lifting beside or below the keyboard cancels`() {
        assertEquals(LensOutcome.CANCEL_OUTSIDE, session().release(LensPoint(-1f, 350f)).first)
        assertEquals(LensOutcome.CANCEL_OUTSIDE, session().release(LensPoint(500f, 400f)).first)
    }

    @Test
    fun `back on the lens key after leaving it, the lens stops and lifting cancels`() {
        val s = session()
        s.step(LensPoint(160f, 350f), 110f, 0f, 30) // off the lens key: 480
        assertFalse(s.home)
        s.step(LensPoint(60f, 350f), 10f, 0f, 500) // home again: the lens stays at 480
        assertTrue(s.home)
        assertEquals(LensPoint(480f, 50f), s.focus)
        val (outcome, key) = s.release(LensPoint(60f, 350f))
        assertEquals(LensOutcome.CANCEL_HOME, outcome)
        assertNull(key)
    }

    @Test
    fun `leaving home again moves the lens and types`() {
        val s = session()
        s.step(LensPoint(160f, 350f), 110f, 0f, 30)
        s.step(LensPoint(60f, 350f), 10f, 0f, 30)
        s.step(LensPoint(170f, 350f), 120f, 0f, 40) // out again: 520
        assertFalse(s.home)
        assertEquals(LensOutcome.TYPE to 5, s.release(LensPoint(170f, 350f)))
    }

    @Test
    fun `slow steering that never leaves the lens key types`() {
        val s = session()
        s.step(LensPoint(80f, 350f), 30f, 0f, 60) // 510, the finger still on the lens key
        assertEquals(LensOutcome.TYPE to 5, s.release(LensPoint(80f, 350f)))
    }

    @Test
    fun `the gesture alone follows the same rules`() {
        val g = LensGesture(lensKey, keyboard)
        assertFalse(g.move(onLensKey))
        assertFalse(g.move(LensPoint(500f, 200f)))
        assertTrue(g.move(onLensKey))
        assertEquals(LensOutcome.CANCEL_HOME, g.release(onLensKey))
        assertEquals(LensOutcome.TYPE, LensGesture(lensKey, keyboard).release(LensPoint(500f, 200f)))
    }

    @Test
    fun `with no keys there is nothing to type`() {
        val s = LensSession(emptyList(), LensGesture(lensKey, keyboard), steady, LensPoint(10f, 10f))
        assertEquals(-1, s.selected)
        assertFalse(s.step(LensPoint(500f, 200f), 10f, 0f, 16))
        assertEquals(LensOutcome.TYPE to null, s.release(LensPoint(500f, 200f)))
    }
}
