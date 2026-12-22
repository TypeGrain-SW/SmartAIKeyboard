package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ClipBookTest {
    @Test
    fun `only the copy key, first appearance and paste count survive until forgotten`() {
        val storage = FakeStorage()
        val progress = ClipChip.Progress(ClipHistory.eventKey(100, 4)).shown(200).pasted()
        ClipBook(storage).saveChip(progress)
        val reopened = ClipBook(storage)
        assertEquals(progress, reopened.chip())
        assertEquals(1L, reopened.chip()!!.remaining(60_199, 100, null, limit = ClipPastes.TWO))
        assertEquals(0L, reopened.chip()!!.remaining(60_200, 100, null, limit = ClipPastes.TWO))
        reopened.forget()
        assertNull(ClipBook(storage).chip())
    }

    @Test
    fun `turning history off drops the cards without resetting the preview`() {
        val storage = FakeStorage()
        val book = ClipBook(storage)
        val key = ClipHistory.eventKey(100, 4)
        book.record("blue", 100, key, copied = true)
        book.saveChip(ClipChip.Progress(key, 200, 1))
        book.forgetHistory()
        val reopened = ClipBook(storage)
        assertTrue(reopened.items().isEmpty())
        assertFalse(storage.saved!!.contains("blue"))
        assertEquals(ClipChip.Progress(key, 200, 1), reopened.chip())
    }

    /** A history file in memory; [failReads] read errors come first. */
    private class FakeStorage(var saved: String? = null, var failReads: Int = 0) : ClipStorage {
        var reads = 0
        var deletes = 0

        override fun read(): String? {
            reads++
            if (failReads > 0) {
                failReads--
                throw IOException("disk busy")
            }
            return saved
        }

        override fun write(text: String) {
            saved = text
        }

        override fun delete() {
            deletes++
            saved = null
        }
    }

    @Test
    fun `turning the history off erases the cards, the last copy seen and the file`() {
        val storage = FakeStorage()
        val book = ClipBook(storage)
        book.record("kept", 1000, ClipHistory.eventKey(1000, 4), copied = false)
        book.update { ClipHistory.togglePin(it, "kept", 1000) }
        book.dismiss(ClipHistory.eventKey(1000, 4))
        book.forget()
        assertNull(book.dismissed())
        assertTrue(book.items().isEmpty())
        assertNull(storage.saved)
        assertEquals(1, storage.deletes)
        // On again: the copy still on the clipboard is recorded, not taken as already seen.
        assertTrue(book.record("kept", 1000, ClipHistory.eventKey(1000, 4), copied = false))
        assertEquals(listOf("kept"), book.items().map { it.text })
    }

    @Test
    fun `nothing saved yet is an empty history, read once`() {
        val storage = FakeStorage()
        val book = ClipBook(storage)
        assertTrue(book.items().isEmpty())
        book.items()
        assertEquals(1, storage.reads)
    }

    @Test
    fun `a read error is reported and tried again, and the saved history is not overwritten meanwhile`() {
        val original = FakeStorage().also { s ->
            val b = ClipBook(s)
            b.record("old", 1000, ClipHistory.eventKey(1000, 3), copied = false)
        }.saved
        val storage = FakeStorage(saved = original, failReads = 1)
        val errors = mutableListOf<IOException>()
        val book = ClipBook(storage) { errors += it }

        assertTrue(book.record("new", 2000, ClipHistory.eventKey(2000, 3), copied = true))
        assertEquals(1, errors.size)
        assertEquals(original, storage.saved) // not replaced by a history of only the new copy

        // Read again, this time it works: the copy made meanwhile is added to what was saved.
        assertEquals(listOf("new", "old"), book.items().map { it.text })
        assertEquals(2, storage.reads)
        assertEquals(listOf("new", "old"), ClipBook(storage).items().map { it.text })
    }

    @Test
    fun `changes made while the file cannot be read are made again on it once read`() {
        val original = FakeStorage().also { s ->
            val b = ClipBook(s)
            b.record("a", 1000, ClipHistory.eventKey(1000, 1), copied = false)
            b.record("b", 2000, ClipHistory.eventKey(2000, 1), copied = false)
        }.saved
        val storage = FakeStorage(saved = original, failReads = 3)
        val book = ClipBook(storage)
        val keyA = ClipHistory.eventKey(1000, 1)
        assertTrue(book.record("a", 1000, keyA, copied = false)) // the card the panel shows meanwhile
        book.update { ClipHistory.delete(it, "a") }
        book.dismiss(keyA)
        assertEquals(3, book.unsavedCount)
        assertEquals(original, storage.saved)

        assertEquals(listOf("b"), book.items().map { it.text }) // the fourth read works
        assertEquals(0, book.unsavedCount)
        val again = ClipBook(storage)
        assertEquals(listOf("b"), again.items().map { it.text })
        assertEquals(keyA, again.dismissed())
        assertFalse(again.record("a", 1000, keyA, copied = false)) // the deleted card stays deleted
    }

    @Test
    fun `while the file cannot be read, edits that change nothing and prunes are not kept`() {
        val storage = FakeStorage(saved = "@\n", failReads = Int.MAX_VALUE)
        val book = ClipBook(storage)
        val key = ClipHistory.eventKey(1000, 1)
        book.record("x", 1000, key, copied = false)
        repeat(10) {
            assertFalse(book.record("x", 1000, key, copied = false)) // the same copy seen on each open
            book.skip(key)
            book.dismiss(null)
            book.update { ClipHistory.delete(it, "not there") }
            book.prune(1500, 60_000) // nothing expired
        }
        book.prune(1000 + 60_000, 60_000) // "x" expires: shown no more, but not kept to make again
        assertTrue(book.items().isEmpty())
        assertEquals(1, book.unsavedCount)
    }

    @Test
    fun `at most a hundred changes wait while the file cannot be read, the newest`() {
        val storage = FakeStorage(saved = "@\n", failReads = 151)
        val book = ClipBook(storage)
        book.dismiss(ClipHistory.eventKey(1, 1)) // the oldest change
        for (i in 0 until 150) book.record("t$i", i.toLong(), null, copied = true)
        assertEquals(100, book.unsavedCount)
        assertEquals("t149", book.items().first().text) // the read works now
        assertNull(book.dismissed()) // dropped from the queue, so not made again
        assertEquals(0, book.unsavedCount)
    }

    @Test
    fun `a pin made again on the history read later gives the same result`() {
        val storage = FakeStorage(saved = "@\n1000\t1\tx\n", failReads = 2) // "x" is pinned in the file
        val book = ClipBook(storage)
        book.record("x", 2000, ClipHistory.eventKey(2000, 1), copied = true) // unpinned in memory
        book.update { ClipHistory.setPin(it, "x", pinned = true, now = 2000) }
        assertTrue(book.items().first().pinned) // read, and the pin made again: still pinned, not flipped
        assertTrue(ClipBook(storage).items().first { it.text == "x" }.pinned)
    }

    @Test
    fun `a failed read ahead of time keeps changes made meanwhile for the next read`() {
        val storage = FakeStorage(saved = "@\n1000\t0\told\n")
        val book = ClipBook(storage)
        book.preloaded(Result.failure(IOException("disk busy")))
        storage.failReads = 1
        book.record("new", 2000, ClipHistory.eventKey(2000, 3), copied = true)
        book.preloaded(Result.success(storage.saved))
        assertEquals(listOf("new", "old"), book.items().map { it.text })
    }

    @Test
    fun `the dismissed copy survives a restart and is saved without its text`() {
        val storage = FakeStorage()
        val key = ClipHistory.eventKey(1000, 6)
        val book = ClipBook(storage)
        book.record("secret", 1000, key, copied = false)
        book.update { ClipHistory.delete(it, "secret") }
        book.dismiss(key)
        assertEquals("@$key\n!$key\n", storage.saved) // time and length only, like the last copy seen
        assertEquals(key, ClipBook(storage).dismissed())
    }

    @Test
    fun `a file saved before the dismissed copy was kept reads with none`() {
        val storage = FakeStorage(saved = "@1000:3\n1000\t0\tabc\n")
        val book = ClipBook(storage)
        assertNull(book.dismissed())
        assertEquals(listOf("abc"), book.items().map { it.text })
        assertFalse(book.record("abc", 1000, "1000:3", copied = false)) // the last copy seen is still read
    }

    @Test
    fun `a new copy clears the dismissed one`() {
        val storage = FakeStorage()
        val book = ClipBook(storage)
        book.dismiss(ClipHistory.eventKey(1000, 1))
        book.dismiss(null)
        assertNull(book.dismissed())
        assertEquals("@\n", storage.saved)
        assertNull(ClipBook(storage).dismissed())
    }

    @Test
    fun `a history read ahead of time is used without reading again`() {
        val storage = FakeStorage(saved = "@\n1000\t0\tearly\n")
        val book = ClipBook(storage)
        assertTrue(book.preloaded(Result.success(storage.read())))
        assertEquals(listOf("early"), book.items().map { it.text })
        assertEquals(1, storage.reads) // only the read made ahead of time
    }

    @Test
    fun `a late read ahead of time does not undo changes made since`() {
        val storage = FakeStorage(saved = "@\n1000\t0\told\n")
        val stale = Result.success(storage.read())
        val book = ClipBook(storage)
        book.update { ClipHistory.delete(it, "old") } // read here, at once
        assertTrue(book.preloaded(stale)) // already in memory
        assertTrue(book.items().isEmpty())
    }

    @Test
    fun `a failed read ahead of time is reported and the next use reads again`() {
        val storage = FakeStorage(saved = "@\n1000\t0\tkept\n")
        val errors = mutableListOf<IOException>()
        val book = ClipBook(storage) { errors += it }
        // Not in memory, so the keyboard does not prune (and read again on the main thread) right away.
        assertFalse(book.preloaded(Result.failure(IOException("disk busy"))))
        assertEquals(0, storage.reads)
        assertEquals(1, errors.size)
        assertEquals(listOf("kept"), book.items().map { it.text })
    }

    @Test
    fun `a copy without a key saves no identity and is always recorded`() {
        val storage = FakeStorage(saved = "@c7:12345\n") // a fingerprint an earlier build saved
        val book = ClipBook(storage)
        assertTrue(book.record("a", 1000, key = null, copied = true))
        assertTrue(storage.saved!!.startsWith("@\n"))
        assertTrue(book.record("b", 2000, key = null, copied = true))
        assertEquals(listOf("b", "a"), book.items().map { it.text })
    }

    @Test
    fun `the same copy seen again on opening is not recorded twice`() {
        val book = ClipBook(FakeStorage())
        val key = ClipHistory.eventKey(1000, 1)
        assertTrue(book.record("a", 1000, key, copied = false))
        book.update { ClipHistory.delete(it, "a") }
        assertFalse(book.record("a", 1000, key, copied = false)) // a deleted card stays deleted
        assertTrue(book.record("a", 3000, ClipHistory.eventKey(3000, 1), copied = true))
    }

    @Test
    fun `the history and the last copy seen survive a restart`() {
        val storage = FakeStorage()
        val key = ClipHistory.eventKey(1000, 1)
        ClipBook(storage).record("a", 1000, key, copied = false)
        val again = ClipBook(storage)
        assertEquals(listOf("a"), again.items().map { it.text })
        again.update { ClipHistory.delete(it, "a") }
        assertFalse(again.record("a", 1000, key, copied = false))
    }
}
