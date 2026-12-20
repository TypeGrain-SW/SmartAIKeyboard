package com.github.dm17ryk.smartaikeyboard.sticker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CutSessionTest {
    private val red = 0xFFFF0000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    private fun picture(w: Int, h: Int, color: (Int, Int) -> Int) = IntArray(w * h) { color(it % w, it / w) }

    /** A red [size] square from [from] on white, with a white dot in its middle. */
    private fun squareOnWhite(w: Int = 10, from: Int = 3, size: Int = 4) = picture(w, w) { x, y ->
        val inside = x in from until from + size && y in from until from + size
        if (inside && !(x == from + 1 && y == from + 1)) red else white
    }

    @Test
    fun `a new session keeps the whole picture and has nothing to undo`() {
        val s = CutSession(IntArray(12) { red }, 4, 3)
        assertEquals(12, s.mask.kept)
        assertFalse(s.canUndo)
        assertFalse(s.canRedo)
    }

    @Test
    fun `the lasso keeps only what is inside it`() {
        val s = CutSession(IntArray(100) { red }, 10, 10)
        s.lasso(floatArrayOf(2f, 2f, 8f, 2f, 8f, 8f, 2f, 8f))
        assertEquals(36, s.mask.kept)
        assertEquals(255, s.mask.at(2, 2))
        assertEquals(255, s.mask.at(7, 7))
        assertEquals(0, s.mask.at(1, 5))
        assertEquals(0, s.mask.at(8, 5))
        assertTrue(s.canUndo)
    }

    @Test
    fun `the lasso never brings back what was cut away before`() {
        val s = CutSession(IntArray(100) { red }, 10, 10)
        s.brush(5f, 5f, 1.2f, keep = false)
        val cut = 100 - s.mask.kept
        s.lasso(floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f))
        assertEquals(100 - cut, s.mask.kept)
        assertEquals(0, s.mask.at(5, 5))
    }

    @Test
    fun `a lasso of fewer than three points changes nothing`() {
        val s = CutSession(IntArray(100) { red }, 10, 10)
        s.lasso(floatArrayOf(2f, 2f, 8f, 8f))
        assertEquals(100, s.mask.kept)
        assertFalse(s.canUndo)
    }

    @Test
    fun `the erase brush cuts a disc and the restore brush puts it back`() {
        val s = CutSession(IntArray(400) { red }, 20, 20)
        s.brush(10f, 10f, 3f, keep = false)
        assertEquals(0, s.mask.at(10, 10))
        assertEquals(0, s.mask.at(12, 10))
        assertEquals(255, s.mask.at(15, 10))
        assertEquals(255, s.mask.at(0, 0))
        s.brush(10f, 10f, 3f, keep = true)
        assertEquals(400, s.mask.kept)
    }

    @Test
    fun `a stroke of several dabs is one step`() {
        val s = CutSession(IntArray(400) { red }, 20, 20)
        s.beginStroke()
        s.brush(5f, 5f, 2f, keep = false)
        s.brush(10f, 5f, 2f, keep = false)
        s.brush(15f, 5f, 2f, keep = false)
        s.endStroke()
        s.undo()
        assertEquals(400, s.mask.kept)
        assertFalse(s.canUndo)
    }

    @Test
    fun `a tap on a plain background removes it, never a part of the same color inside the object`() {
        val s = CutSession(squareOnWhite(), 10, 10)
        val removed = s.removeColor(0, 0, tolerance = 30)
        assertEquals(84, removed)
        assertEquals(16, s.mask.kept)
        assertEquals(255, s.mask.at(4, 4)) // the white dot inside the red square stays
        assertEquals(255, s.mask.at(3, 3))
    }

    @Test
    fun `a color close to the tapped one goes too, a different one stays`() {
        val nearWhite = 0xFFF6F4F8.toInt()
        val pic = picture(10, 10) { x, y -> if (x in 4..5 && y in 4..5) red else if ((x + y) % 2 == 0) white else nearWhite }
        val s = CutSession(pic, 10, 10)
        assertEquals(96, s.removeColor(9, 9, tolerance = 30))
        assertEquals(4, s.mask.kept)
    }

    @Test
    fun `a tap on a pixel already cut away removes nothing and adds no step`() {
        val s = CutSession(squareOnWhite(), 10, 10)
        s.removeColor(0, 0, tolerance = 30)
        assertEquals(0, s.removeColor(1, 1, tolerance = 30))
        s.undo()
        assertFalse(s.canUndo)
        assertEquals(100, s.mask.kept)
    }

    @Test
    fun `a tap outside the picture removes nothing`() {
        val s = CutSession(squareOnWhite(), 10, 10)
        assertEquals(0, s.removeColor(-1, 3, tolerance = 30))
        assertEquals(0, s.removeColor(3, 10, tolerance = 30))
        assertFalse(s.canUndo)
    }

    @Test
    fun `undo and redo step through the edits, and a new edit drops the redo`() {
        val s = CutSession(IntArray(100) { red }, 10, 10)
        s.brush(2f, 2f, 1f, keep = false)
        val one = s.mask.kept
        s.brush(7f, 7f, 1f, keep = false)
        val two = s.mask.kept
        s.undo()
        assertEquals(one, s.mask.kept)
        assertTrue(s.canRedo)
        s.redo()
        assertEquals(two, s.mask.kept)
        s.undo()
        s.brush(5f, 2f, 1f, keep = false)
        assertFalse(s.canRedo)
    }

    @Test
    fun `the history keeps the last steps only`() {
        val s = CutSession(IntArray(100 * 100) { red }, 100, 100)
        repeat(CutSession.MAX_STEPS + 5) { s.brush((it * 3 % 100).toFloat(), (it * 7 % 100).toFloat(), 1f, keep = false) }
        var undone = 0
        while (s.canUndo) { s.undo(); undone++ }
        assertEquals(CutSession.MAX_STEPS, undone)
    }

    @Test
    fun `keep all brings the whole picture back as one step`() {
        val s = CutSession(squareOnWhite(), 10, 10)
        s.removeColor(0, 0, tolerance = 30)
        s.keepAll()
        assertEquals(100, s.mask.kept)
        s.undo()
        assertEquals(16, s.mask.kept)
    }

    @Test
    fun `bounds are those of the kept pixels`() {
        val s = CutSession(squareOnWhite(), 10, 10)
        s.removeColor(0, 0, tolerance = 30)
        assertEquals(listOf(3, 3, 6, 6), s.mask.bounds()?.toList())
        s.lasso(floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f))
        assertEquals(null, s.mask.bounds())
    }
}
