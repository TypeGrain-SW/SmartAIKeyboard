package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey.CURSOR_DOWN
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey.CURSOR_LEFT
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey.CURSOR_RIGHT
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey.CURSOR_UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceCursorTest {
    private val cursor = SpaceCursor(0f, 0f, characterPx = 11, linePx = 48)

    private fun move(x: Int, y: Int) = buildList<SpecialKey> {
        cursor.move(x.toFloat(), y.toFloat()) { add(it) }
    }

    @Test
    fun `horizontal steps keep the remainder and reverse at eleven pixels`() {
        assertTrue(move(10, 0).isEmpty())
        assertEquals(listOf(CURSOR_RIGHT, CURSOR_RIGHT), move(32, 0))
        assertEquals(listOf(CURSOR_RIGHT), move(33, 0))
        assertEquals(listOf(CURSOR_LEFT, CURSOR_LEFT, CURSOR_LEFT), move(0, 0))
        assertFalse(cursor.spaceOnRelease)
    }

    @Test
    fun `vertical steps keep the remainder and ignore sideways drift even past a character`() {
        assertTrue(move(14, -47).isEmpty())
        assertEquals(listOf(CURSOR_UP, CURSOR_UP), move(16, -143))
        assertEquals(listOf(CURSOR_UP), move(16, -144))
        assertEquals(listOf(CURSOR_DOWN, CURSOR_DOWN), move(16, -48))
        assertFalse(cursor.spaceOnRelease)
    }

    @Test
    fun `diagonal drift never adds up to a line and a deliberate turn works both ways`() {
        for (i in 1..20) assertEquals(listOf(CURSOR_RIGHT), move(i * 11, i * 4))
        assertEquals(List(5) { CURSOR_LEFT }, move(165, 129))
        assertTrue(move(165, 176).isEmpty())
        assertEquals(listOf(CURSOR_DOWN), move(165, 177))
        assertEquals(listOf(CURSOR_LEFT), move(154, 177))
    }

    @Test
    fun `in a field of one line a vertical slide never steps and sideways moves as before`() {
        val single = SpaceCursor(0f, 0f, characterPx = 11, linePx = 48, lines = false)
        val keys = mutableListOf<SpecialKey>()
        single.move(0f, -200f) { keys.add(it) }
        assertTrue(keys.isEmpty())
        assertTrue(single.spaceOnRelease)
        // A steep slide still moves by its sideways part, as the horizontal-only cursor did.
        single.move(23f, -300f) { keys.add(it) }
        assertEquals(listOf(CURSOR_RIGHT, CURSOR_RIGHT), keys)
    }

    @Test
    fun `a line step is never shorter than a character step`() {
        val flat = SpaceCursor(0f, 0f, characterPx = 11, linePx = 0)
        val keys = mutableListOf<SpecialKey>()
        flat.move(0f, 30f) { keys.add(it) }
        assertEquals(listOf(CURSOR_DOWN, CURSOR_DOWN), keys)
    }

    @Test
    fun `a hold with no movement or only jitter still types a space`() {
        assertTrue(cursor.spaceOnRelease)
        assertTrue(move(-10, 3).isEmpty())
        assertTrue(move(2, 47).isEmpty())
        assertTrue(cursor.spaceOnRelease)
    }
}
