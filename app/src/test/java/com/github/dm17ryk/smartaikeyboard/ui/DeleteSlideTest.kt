package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ui.DeleteSlide.Pick
import org.junit.Assert.assertEquals
import org.junit.Test

/** The slide from Delete (#38, #406): left for words, up for sentences, cancel above the keys. */
class DeleteSlideTest {
    // Delete pressed at (500, 300); words from 24 px on, one per 28 px; a key row is 60 px.
    private fun slide() = DeleteSlide(downX = 500f, downY = 300f, wordStartPx = 24, wordStepPx = 28, rowPx = 60)

    @Test
    fun `left selects one more word per step, as before`() {
        val s = slide()
        assertEquals(Pick.NONE, s.at(490f, 300f, aboveKeys = false))
        assertEquals(Pick(DeleteUnit.WORD, 1), s.at(476f, 300f, aboveKeys = false))
        assertEquals(Pick(DeleteUnit.WORD, 1), s.at(449f, 300f, aboveKeys = false))
        assertEquals(Pick(DeleteUnit.WORD, 2), s.at(448f, 300f, aboveKeys = false))
        assertEquals(Pick(DeleteUnit.WORD, 4), s.at(390f, 320f, aboveKeys = false))
    }

    @Test
    fun `up selects one more sentence per key row, down again fewer`() {
        val s = slide()
        assertEquals(Pick.NONE, s.at(500f, 250f, aboveKeys = false))
        assertEquals(Pick(DeleteUnit.SENTENCE, 1), s.at(500f, 240f, aboveKeys = false))
        assertEquals(Pick(DeleteUnit.SENTENCE, 2), s.at(500f, 180f, aboveKeys = false))
        assertEquals(Pick(DeleteUnit.SENTENCE, 3), s.at(500f, 110f, aboveKeys = false))
        assertEquals(Pick(DeleteUnit.SENTENCE, 1), s.at(500f, 200f, aboveKeys = false))
        assertEquals(Pick.NONE, s.at(500f, 290f, aboveKeys = false))
    }

    @Test
    fun `from one row up the vertical axis takes over, below it the words count again`() {
        val s = slide()
        // Far left and a row up: sentences, the words are not counted.
        assertEquals(Pick(DeleteUnit.SENTENCE, 1), s.at(300f, 230f, aboveKeys = false))
        // Back below one row, still far left: words.
        assertEquals(Pick(DeleteUnit.WORD, 7), s.at(300f, 250f, aboveKeys = false))
    }

    @Test
    fun `the keys area counts as up, above the keys cancels`() {
        val s = slide()
        assertEquals(Pick(DeleteUnit.SENTENCE, 4), s.at(500f, 50f, aboveKeys = false))
        assertEquals(Pick.NONE, s.at(500f, 10f, aboveKeys = true))
        assertEquals(Pick.NONE, s.at(400f, 300f, aboveKeys = true))
    }

    @Test
    fun `back on Delete or down below it selects nothing`() {
        val s = slide()
        assertEquals(Pick(DeleteUnit.WORD, 3), s.at(420f, 300f, aboveKeys = false))
        assertEquals(Pick.NONE, s.at(500f, 300f, aboveKeys = false))
        assertEquals(Pick.NONE, s.at(520f, 400f, aboveKeys = false))
    }

    @Test
    fun `a zero row or step never divides by zero`() {
        val s = DeleteSlide(0f, 0f, wordStartPx = 0, wordStepPx = 0, rowPx = 0)
        assertEquals(Pick(DeleteUnit.SENTENCE, 5), s.at(0f, -5f, aboveKeys = false))
        assertEquals(Pick(DeleteUnit.WORD, 4), s.at(-3f, 0f, aboveKeys = false))
    }
}
