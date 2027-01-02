package com.github.dm17ryk.smartaikeyboard.voice.own

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where speech is cut, with a detector that answers as the test says; a window's samples are its number. */
class PiecesTest {
    private val chances = ArrayDeque<Float>()
    private var began = 0
    private val found = mutableListOf<IntRange>()
    private var windows = 0

    private val pieces = Pieces(
        object : SpeechDetector {
            override fun speech(window: FloatArray) = chances.removeFirst()
            override fun reset() = Unit
        },
        began = { began++ },
        piece = { found += number(it.first())..number(it.last()) },
    )

    private fun number(sample: Float) = Math.round(sample * 10_000)

    private fun hear(count: Int, chance: Float) = repeat(count) {
        chances += chance
        val number = windows++
        pieces.add(FloatArray(SpeechDetector.WINDOW) { number / 10_000f })
    }

    @Test
    fun `a piece has some sound before and after the speech`() {
        hear(50, 0.1f)
        hear(30, 0.9f)
        hear(Pieces.PAUSE, 0.1f)
        assertEquals(listOf(50 - Pieces.BEFORE..79 + Pieces.AFTER), found)
        assertEquals(1, began)
    }

    @Test
    fun `a click is no speech, and a short pause no end`() {
        hear(Pieces.BEGIN - 1, 0.9f)
        hear(50, 0.1f)
        assertEquals(0, began)
        hear(20, 0.9f)
        hear(Pieces.PAUSE - 1, 0.1f)
        hear(20, 0.9f)
        assertTrue(found.isEmpty())
        pieces.finish()
        assertEquals(1, found.size)
        assertEquals("up to the last sound", windows - 1, found.single().last)
    }

    @Test
    fun `long speech is cut where it is quietest near the end, without a gap`() {
        hear(Pieces.MAX - 60, 0.9f)
        hear(1, 0.4f)
        hear(400, 0.9f)
        pieces.finish()
        assertEquals(listOf(0..Pieces.MAX - 60, Pieces.MAX - 59..windows - 1), found)
        assertEquals(2, began)
    }

    @Test
    fun `sound after a pause does not belong to two pieces`() {
        hear(30, 0.9f)
        hear(Pieces.PAUSE, 0.1f)
        hear(30, 0.9f)
        hear(Pieces.PAUSE, 0.1f)
        assertEquals(2, found.size)
        assertTrue("$found", found[1].first > found[0].last)
    }
}
