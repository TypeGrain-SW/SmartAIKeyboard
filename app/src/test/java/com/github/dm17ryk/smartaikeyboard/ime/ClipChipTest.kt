package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClipChipTest {
    private val words = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun `a cut never splits an emoji`() {
        val text = "ab😀cd" // a, b, one emoji (two chars), c, d
        assertEquals("ab", ClipChip.cut(text, 3))
        assertEquals("ab😀", ClipChip.cut(text, 4))
        assertEquals(text, ClipChip.cut(text, 10))
        assertEquals("", ClipChip.cut(text, 0))
    }

    @Test
    fun `the chip's description gives the length, never the text`() {
        assertEquals("Paste the newest copy, 11 characters", ClipChip.describe("hello world", sensitive = false, words))
        assertEquals("Paste the newest copy, 1 character", ClipChip.describe("a", sensitive = false, words))
        // An emoji is one character, as the clipboard cards count it.
        assertEquals("Paste the newest copy, 3 characters", ClipChip.describe("ab😀", sensitive = false, words))
    }

    @Test
    fun `a sensitive copy's description does not give its length`() {
        assertEquals("Paste the newest copy, hidden", ClipChip.describe("open sesame", sensitive = true, words))
    }

    @Test
    fun `the chip shows the copied text on one line`() {
        assertEquals("Привет, как дела?", ClipChip.label("  Привет,\n  как   дела?\t", sensitive = false))
    }

    @Test
    fun `long text is shortened with an ellipsis`() {
        val label = ClipChip.label("a".repeat(100), sensitive = false)!!
        assertEquals(ClipChip.MAX_LABEL, label.length)
        assertTrue(label.endsWith("…"))
    }

    @Test
    fun `text of exactly the limit is shown whole`() {
        val exact = "b".repeat(ClipChip.MAX_LABEL)
        assertEquals(exact, ClipChip.label(exact, sensitive = false))
        val over = ClipChip.label("b".repeat(ClipChip.MAX_LABEL + 1), sensitive = false)!!
        assertEquals(ClipChip.MAX_LABEL, over.length)
        assertTrue(over.endsWith("…"))
    }

    @Test
    fun `an emoji at the cut is not split in half`() {
        val text = "a".repeat(ClipChip.MAX_LABEL - 2) + "😀" + "tail"
        val label = ClipChip.label(text, sensitive = false)!!
        assertFalse(label.dropLast(1).last().isHighSurrogate())
        assertTrue(label.endsWith("…"))
    }

    @Test
    fun `a huge copy is only looked at in part`() {
        val huge = "word ".repeat(100_000)
        val label = ClipChip.label(huge, sensitive = false)!!
        assertTrue(label.length <= ClipChip.MAX_LABEL)
        assertTrue(label.endsWith("…"))
    }

    @Test
    fun `a short start of a long copy still shows that there is more`() {
        val text = " ".repeat(ClipChip.SCAN_CHARS - 3) + "abc" + " more text"
        assertEquals("abc…", ClipChip.label(text, sensitive = false))
    }

    @Test
    fun `sensitive text is hidden`() {
        assertEquals(ClipChip.HIDDEN, ClipChip.label("hunter2", sensitive = true))
    }

    @Test
    fun `nothing to paste gives no chip`() {
        assertNull(ClipChip.label(null, sensitive = false))
        assertNull(ClipChip.label(" \n\t ", sensitive = false))
        assertNull(ClipChip.label("", sensitive = true))
    }

    @Test
    fun `a late first appearance gets a minute even for a copy more than an hour old`() {
        val copied = 1_000_000L
        val seen = copied + ClipTime.HOUR_1.ms + 1
        val chip = ClipChip.Progress("k").shown(seen)
        fun left(now: Long) = chip.remaining(now, copied, ClipKeep.HOURS_6.ms)
        assertEquals(60_000L, left(seen))
        assertEquals(1L, left(seen + 59_999))
        assertEquals(0L, left(seen + 60_000))
        assertEquals(0L, left(seen - 1)) // a clock that went back
        assertEquals(0L, chip.remaining(copied - 1, copied, null))
        assertEquals(chip, chip.shown(seen + 50_000))
    }

    @Test
    fun `the chip is never offered longer than the history keeps the copy`() {
        val quarter = ClipKeep.MIN_15.ms
        val copied = 1_000_000L
        val seen = copied + quarter - 500
        val chip = ClipChip.Progress("k").shown(seen)
        fun left(now: Long, keep: Long?) = chip.remaining(now, copied, keep, ClipTime.HOUR_1)
        assertEquals(500L, left(seen, quarter))
        assertEquals(0L, left(copied + quarter, quarter))
        assertEquals(3_600_000L, left(seen, ClipKeep.HOURS_6.ms))
        assertEquals(3_600_000L, left(seen, null))
        assertEquals(1L, left(seen + 3_599_999, null))
        assertEquals(0L, left(seen + 3_600_000, null))
        assertEquals(0L, ClipChip.Progress("k").remaining(copied + quarter, copied, quarter))
    }

    @Test
    fun `each paste limit and the time limit independently end an offer`() {
        assertEquals(listOf(30L, 60L, 300L, 900L, 3600L), ClipTime.entries.map { it.ms / 1000 })
        assertEquals(listOf(1, 2, 3, 5, null), ClipPastes.entries.map { it.count })
        for (time in ClipTime.entries) for (limit in ClipPastes.entries) {
            var chip = ClipChip.Progress("k").shown(1000)
            repeat(7) { count ->
                val left = chip.remaining(999 + time.ms, 100, null, time, limit)
                assertEquals(if (count < (limit.count ?: 99)) 1L else 0L, left)
                assertEquals(0L, chip.remaining(1000 + time.ms, 100, null, time, limit))
                chip = chip.pasted()
            }
        }
    }

    @Test
    fun `a matching text card is identified by the event key, including after unpinning`() {
        val chip = ClipChip.Progress(ClipHistory.eventKey(100, 4))
        assertTrue(chip.matches(ClipItem("blue", 100)))
        assertFalse(chip.matches(ClipItem("blue", 101)))
        assertFalse(chip.matches(ClipItem("red", 100)))
        val unpinned = chip.copy(unpinnedAt = 200)
        assertTrue(unpinned.matches(ClipItem("blue", 200)))
        assertFalse(unpinned.matches(ClipItem("blue", 201)))
    }

    @Test
    fun `with the history on a copy too long for it is not offered`() {
        assertTrue(ClipChip.fits(historyOn = true, length = ClipHistory.MAX_CHARS))
        assertFalse(ClipChip.fits(historyOn = true, length = ClipHistory.MAX_CHARS + 1))
        // With the history off there is no panel to disagree with.
        assertTrue(ClipChip.fits(historyOn = false, length = ClipHistory.MAX_CHARS + 1))
    }

    @Test
    fun `a deleted, cleared or pasted copy leaves the chip until it is copied again`() {
        assertFalse(ClipChip.offered("k1", dismissedKey = "k1", copied = false))
        assertTrue(ClipChip.offered("k2", dismissedKey = "k1", copied = false))
        assertTrue(ClipChip.offered("k1", dismissedKey = "k1", copied = true))
        assertTrue(ClipChip.offered("k1", dismissedKey = null, copied = false))
    }
}
