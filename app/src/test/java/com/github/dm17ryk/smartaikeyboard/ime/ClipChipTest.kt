package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipChipTest {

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
        assertEquals("Paste the newest copy, 11 characters", ClipChip.describe("hello world", sensitive = false))
        assertEquals("Paste the newest copy, 1 character", ClipChip.describe("a", sensitive = false))
        // An emoji is one character, as the clipboard cards count it.
        assertEquals("Paste the newest copy, 3 characters", ClipChip.describe("ab😀", sensitive = false))
    }

    @Test
    fun `a sensitive copy's description does not give its length`() {
        assertEquals("Paste the newest copy, hidden", ClipChip.describe("open sesame", sensitive = true))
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
    fun `a copy is offered for an hour`() {
        val copied = 1_000_000L
        assertTrue(ClipChip.isFresh(copied, copied))
        assertTrue(ClipChip.isFresh(copied, copied + ClipChip.FRESH_MS - 1))
        assertFalse(ClipChip.isFresh(copied, copied + ClipChip.FRESH_MS))
        assertFalse(ClipChip.isFresh(copied, copied - 1)) // a clock that went back
    }

    @Test
    fun `the chip is never offered longer than the history keeps the copy`() {
        val quarter = ClipKeep.MIN_15.ms
        assertEquals(quarter, ClipChip.window(historyOn = true, keepMs = quarter))
        assertEquals(ClipChip.FRESH_MS, ClipChip.window(historyOn = true, keepMs = ClipKeep.HOURS_6.ms))
        assertEquals(ClipChip.FRESH_MS, ClipChip.window(historyOn = false, keepMs = quarter))
        val copied = 1_000_000L
        assertFalse(ClipChip.isFresh(copied, copied + quarter, ClipChip.window(true, quarter)))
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
