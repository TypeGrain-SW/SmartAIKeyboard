package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ui.DeleteHold.Companion.INITIAL_DELAY_MS
import com.github.dm17ryk.smartaikeyboard.ui.DeleteHold.Companion.LETTER_REPEAT_MS
import com.github.dm17ryk.smartaikeyboard.ui.DeleteHold.Companion.SENTENCES_AFTER_MS
import com.github.dm17ryk.smartaikeyboard.ui.DeleteHold.Companion.WORDS_AFTER_LETTERS
import com.github.dm17ryk.smartaikeyboard.ui.DeleteHold.Companion.WORDS_AFTER_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A held Delete speeds up (#407): letters, then words, then sentences; the setting off keeps letters. */
class DeleteHoldTest {
    /** Runs the repeats of a hold that went down at 0 as the key's handler times them, until [untilMs]. */
    private fun steps(faster: Boolean, untilMs: Long): List<Pair<Long, DeleteHold.Step>> {
        val hold = DeleteHold(faster, downAt = 0L)
        val out = mutableListOf<Pair<Long, DeleteHold.Step>>()
        var t = INITIAL_DELAY_MS
        while (t <= untilMs) {
            val step = hold.next(t)
            out += t to step
            t += step.delayMs
        }
        return out
    }

    @Test
    fun `letters first, at today's pace`() {
        val first = steps(faster = true, untilMs = 1000L)
        assertTrue(first.all { it.second.unit == DeleteUnit.LETTER })
        assertEquals(INITIAL_DELAY_MS, first.first().first)
        assertEquals(LETTER_REPEAT_MS, first.first().second.delayMs)
        assertFalse(first.first().second.newStage)
    }

    @Test
    fun `after enough letters each repeat takes a word, more slowly`() {
        val all = steps(faster = true, untilMs = 3000L)
        val letters = all.takeWhile { it.second.unit == DeleteUnit.LETTER }
        assertEquals(WORDS_AFTER_LETTERS, letters.size)
        val firstWord = all[letters.size]
        assertEquals(DeleteUnit.WORD, firstWord.second.unit)
        assertTrue("a stronger tick marks the change", firstWord.second.newStage)
        assertTrue(firstWord.first < WORDS_AFTER_MS)
        assertTrue(firstWord.second.delayMs in 250L..400L)
        assertFalse(all[letters.size + 1].second.newStage)
    }

    @Test
    fun `then each repeat takes a sentence, about two seconds after the words began`() {
        val all = steps(faster = true, untilMs = 6000L)
        val firstWord = all.first { it.second.unit == DeleteUnit.WORD }.first
        val firstSentence = all.first { it.second.unit == DeleteUnit.SENTENCE }
        assertTrue(firstSentence.second.newStage)
        assertTrue(firstSentence.first - firstWord >= SENTENCES_AFTER_MS)
        assertTrue(firstSentence.first - firstWord < SENTENCES_AFTER_MS + 400L)
        assertTrue(firstSentence.second.delayMs in 250L..400L)
        // And it stays at sentences.
        assertTrue(all.dropWhile { it.second.unit != DeleteUnit.SENTENCE }.all { it.second.unit == DeleteUnit.SENTENCE })
        assertEquals(1, all.count { it.second.newStage && it.second.unit == DeleteUnit.SENTENCE })
    }

    @Test
    fun `a long hold moves on to words by time even with few letters`() {
        // The handler ran late (a busy phone): few letters, but the hold is long.
        val hold = DeleteHold(faster = true, downAt = 0L)
        assertEquals(DeleteUnit.LETTER, hold.next(INITIAL_DELAY_MS).unit)
        assertEquals(DeleteUnit.LETTER, hold.next(WORDS_AFTER_MS - 1).unit)
        assertEquals(DeleteUnit.WORD, hold.next(WORDS_AFTER_MS).unit)
    }

    @Test
    fun `with the setting off every repeat is a letter, as before`() {
        val all = steps(faster = false, untilMs = 10_000L)
        assertTrue(all.size > 100)
        assertTrue(all.all { it.second.unit == DeleteUnit.LETTER && it.second.delayMs == LETTER_REPEAT_MS && !it.second.newStage })
    }
}
