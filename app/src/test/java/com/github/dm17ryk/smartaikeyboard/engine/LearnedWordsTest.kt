package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnedWordsTest {

    private fun store(vararg words: Pair<String, WordSource>): LearnedWords =
        LearnedWords().apply { words.forEachIndexed { i, (w, s) -> add(w, s, now = 1_000L + i) } }

    private fun words(list: List<LearnedWord>) = list.map { it.word }

    @Test
    fun `a new word keeps its source, count and dates`() {
        val s = LearnedWords()
        assertTrue(s.add("Keeb", WordSource.TYPED, now = 100L, count = 3))
        assertEquals(LearnedWord("keeb", WordSource.TYPED, 3, 100L, 100L), s.get("KEEB"))
        assertFalse(s.add("keeb", WordSource.EDITED, now = 200L)) // already there: unchanged
        assertEquals(WordSource.TYPED, s.get("keeb")!!.source)
    }

    @Test
    fun `blank, too long and multi-word text is not a word`() {
        val s = LearnedWords()
        assertFalse(s.add("  ", WordSource.HAND, 1L))
        assertFalse(s.add("two words", WordSource.HAND, 1L))
        assertFalse(s.add("tab\tword", WordSource.HAND, 1L))
        assertFalse(s.add("x".repeat(LearnedWords.MAX_WORD_LENGTH + 1), WordSource.HAND, 1L))
        assertEquals(0, s.size)
    }

    @Test
    fun `a use bumps the count and the last-used date`() {
        val s = store("keeb" to WordSource.TYPED)
        assertTrue(s.bump("keeb", now = 5_000L))
        assertTrue(s.bump("Keeb", now = 6_000L))
        val e = s.get("keeb")!!
        assertEquals(3, e.count)
        assertEquals(6_000L, e.lastUsed)
        assertEquals(1_000L, e.added)
        assertFalse(s.bump("unknown", now = 7_000L))
    }

    @Test
    fun `a deleted word goes to the removed list and is not learned back on its own`() {
        val s = store("teh" to WordSource.EDITED)
        assertTrue(s.remove("teh", RemovedReason.DELETED, now = 9_000L))
        assertFalse("teh" in s)
        assertTrue(s.isRemoved("teh"))
        val r = s.removedList().single()
        assertEquals(RemovedReason.DELETED, r.reason)
        assertEquals(9_000L, r.removedAt)
        WordSource.entries.filter { it != WordSource.HAND }.forEach { assertFalse(s.add("teh", it, now = 10_000L)) }
        assertFalse("teh" in s)
        assertFalse(s.remove("teh", RemovedReason.DELETED, now = 11_000L)) // not a learned word any more
    }

    @Test
    fun `adding a removed word by hand brings it back and clears the removal`() {
        val s = store("keeb" to WordSource.TYPED)
        s.remove("keeb", RemovedReason.CLEANUP, now = 2_000L)
        assertTrue(s.add("keeb", WordSource.HAND, now = 3_000L))
        assertEquals(WordSource.HAND, s.get("keeb")!!.source)
        assertFalse(s.isRemoved("keeb"))
    }

    @Test
    fun `restoring brings the word back as it was`() {
        val s = LearnedWords()
        s.add("keeb", WordSource.UNDO, now = 100L, count = 4)
        s.setKept("keeb", true)
        s.remove("keeb", RemovedReason.REVIEW, now = 500L)
        assertTrue(s.restore("keeb"))
        assertEquals(LearnedWord("keeb", WordSource.UNDO, 4, 100L, 100L, kept = true), s.get("keeb"))
        assertEquals(0, s.removedSize)
        assertFalse(s.restore("keeb"))
    }

    @Test
    fun `a deleted name is on the removed list as no word, and restoring it only lifts the block (#811)`() {
        val s = store("qwimp" to WordSource.TYPED)
        assertTrue(s.removeName("Zorbex", now = 7_000L))
        assertTrue(s.isRemoved("zorbex"))
        assertFalse("it is no learned word", "zorbex" in s)
        assertEquals(RemovedReason.DELETED, s.removedList("zorb").single().reason)
        assertFalse("nothing to do twice", s.removeName("zorbex", now = 8_000L))
        assertFalse("a learned word is forgotten, not named away", s.removeName("qwimp", now = 8_000L))
        assertTrue(s.get("qwimp") != null && !s.isRemoved("qwimp"))
        // The keyboard's own learning does not bring it back, the user's hand does.
        assertFalse(s.add("zorbex", WordSource.TYPED, now = 9_000L))
        assertTrue(s.restore("zorbex"))
        assertFalse(s.isRemoved("zorbex"))
        assertNull("restoring brings back no word", s.get("zorbex"))
        s.removeName("zorbex", now = 10_000L)
        assertTrue(s.add("zorbex", WordSource.HAND, now = 11_000L))
        assertFalse(s.isRemoved("zorbex"))
    }

    @Test
    fun `a deleted name is still a name after it was saved and read again`() {
        val s = LearnedWords()
        s.removeName("zorbex", now = 7_000L)
        val again = LearnedWords.parse(s.toText())
        assertTrue(again.isRemoved("zorbex"))
        assertEquals(WordSource.NAME, again.removedEntries().single().entry.source)
        assertTrue(again.restore("zorbex"))
        assertNull(again.get("zorbex"))
    }

    @Test
    fun `the mark of a deleted name an older build wrote back as unknown still brings back no word (#831)`() {
        val s = LearnedWords()
        s.removeName("zorbex", now = 7_000L)
        // An older build keeps the row and reads the code "name" as "unknown".
        val older = LearnedWords.parse(s.toText().replace("\tname\t", "\tunknown\t"))
        assertEquals(WordSource.UNKNOWN, older.removedEntries().single().entry.source)
        assertTrue(older.restore("zorbex"))
        assertNull("it was never a word", older.get("zorbex"))
        // A word that was learned and then deleted comes back as a word.
        val word = LearnedWords()
        word.add("qwimp", WordSource.UNKNOWN, now = 1_000L)
        word.remove("qwimp", RemovedReason.DELETED, 7_000L)
        assertTrue(word.restore("qwimp"))
        assertTrue("qwimp" in word)
    }

    @Test
    fun `the uses made while a name was blocked are kept in its mark, and in no other removed word (#831)`() {
        val s = store("qwimp" to WordSource.TYPED)
        s.removeName("zorbex", now = 7_000L)
        assertEquals(0, s.blockedUses("zorbex"))
        repeat(4) { assertTrue(s.noteBlockedUse("zorbex")) }
        assertEquals(4, s.blockedUses("zorbex"))
        assertEquals("kept as written and read again", 4, LearnedWords.parse(s.toText()).blockedUses("zorbex"))
        s.remove("qwimp", RemovedReason.DELETED, 8_000L)
        assertFalse("a deleted word is no name mark", s.noteBlockedUse("qwimp"))
        assertEquals(0, s.blockedUses("qwimp"))
        assertFalse("nor is a word never removed", s.noteBlockedUse("other"))
    }

    @Test
    fun `the search of the words, the removed words and the names is one rule, any case and yo as ye`() {
        assertTrue(LearnedWords.matches("ёлка", "елка"))
        assertTrue(LearnedWords.matches("елка", "ЁЛК"))
        assertTrue(LearnedWords.matches("zorbex", " ZORB "))
        assertTrue(LearnedWords.matches("zorbex", ""))
        assertFalse(LearnedWords.matches("zorbex", "qwimp"))
        val s = store("ёлка" to WordSource.TYPED, "кот" to WordSource.TYPED)
        assertEquals(listOf("ёлка"), words(s.list("елка")))
        s.remove("ёлка", RemovedReason.DELETED, 5_000L)
        assertEquals(listOf("ёлка"), s.removedList("елка").map { it.word })
    }

    @Test
    fun `a removed word can be dropped for good`() {
        val s = store("keeb" to WordSource.TYPED)
        s.remove("keeb", RemovedReason.DELETED, now = 2_000L)
        assertTrue(s.dropRemoved("keeb"))
        assertFalse(s.isRemoved("keeb"))
        assertTrue(s.add("keeb", WordSource.TYPED, now = 3_000L)) // may be learned again
    }

    @Test
    fun `forgetting a word removes every form of it, and no note names it`() {
        val s = LearnedWords()
        s.add("ещё", WordSource.TYPED, now = 100L)
        s.add("Еще", WordSource.HAND, now = 200L)
        s.add("ещёк", WordSource.TYPED, now = 300L)
        s.add("превед", WordSource.TYPED, now = 400L)
        s.rename("превед", "ещё", now = 500L) // merged into "ещё"; "превед" removed with the note "ещё"
        assertEquals(listOf("ещё", "еще"), s.forget("ЕЩЁ", now = 600L))
        assertNull(s.get("ещё"))
        assertNull(s.get("еще"))
        assertTrue(s.isRemoved("ещё") && s.isRemoved("еще")) // not learned back on its own, in either form
        assertEquals(RemovedReason.DELETED, s.removedList().first { it.word == "еще" }.reason)
        assertNull(s.removedList().single { it.word == "превед" }.note)
        assertEquals(listOf("ещёк"), s.list().map { it.word })
    }

    @Test
    fun `dropping a removed word takes it out of the notes too`() {
        val s = LearnedWords()
        s.add("helo", WordSource.TYPED, now = 100L)
        s.rename("helo", "hello", now = 200L)
        s.remove("hello", RemovedReason.DELETED, now = 300L)
        assertEquals("hello", s.removedList().single { it.word == "helo" }.note)
        assertTrue(s.dropRemoved("Hello"))
        assertNull(s.removedList().single { it.word == "helo" }.note)
        assertEquals(listOf("helo"), s.removedList().map { it.word }) // its place and the rest stay
    }

    @Test
    fun `renaming keeps the count, source and kept mark and removes the old spelling`() {
        val s = LearnedWords()
        s.add("helo", WordSource.TYPED, now = 100L, count = 5)
        s.setKept("helo", true)
        assertTrue(s.rename("helo", "Hello", now = 900L))
        assertNull(s.get("helo"))
        assertEquals(LearnedWord("hello", WordSource.TYPED, 5, 100L, 100L, kept = true), s.get("hello"))
        val r = s.removedList().single()
        assertEquals("helo", r.word)
        assertEquals(RemovedReason.EDITED, r.reason)
        assertEquals("hello", r.note)
        assertFalse(s.add("helo", WordSource.TYPED, now = 1_000L)) // the typo is not learned back
    }

    @Test
    fun `renaming onto a learned word merges the two`() {
        val s = LearnedWords()
        s.add("colour", WordSource.HAND, now = 300L, count = 2)
        s.add("colur", WordSource.TYPED, now = 100L, count = 3)
        s.bump("colur", now = 800L)
        assertTrue(s.rename("colur", "colour", now = 900L))
        val e = s.get("colour")!!
        assertEquals(6, e.count)
        assertEquals(WordSource.HAND, e.source)
        assertEquals(100L, e.added)
        assertEquals(800L, e.lastUsed)
        assertEquals(1, s.size)
    }

    @Test
    fun `renaming onto a removed word takes it off the removed list`() {
        val s = store("keeb" to WordSource.TYPED, "keebs" to WordSource.TYPED)
        s.remove("keebs", RemovedReason.DELETED, now = 5_000L)
        assertTrue(s.rename("keeb", "keebs", now = 6_000L))
        assertTrue("keebs" in s)
        assertFalse(s.isRemoved("keebs"))
        assertTrue(s.isRemoved("keeb"))
    }

    @Test
    fun `renaming to nothing, to itself or from an unknown word changes nothing`() {
        val s = store("keeb" to WordSource.TYPED)
        assertFalse(s.rename("keeb", " ", now = 2L))
        assertFalse(s.rename("keeb", "KEEB", now = 2L))
        assertFalse(s.rename("nope", "word", now = 2L))
        assertEquals(listOf("keeb"), words(s.list()))
        assertEquals(0, s.removedSize)
    }

    @Test
    fun `the kept mark is set and cleared`() {
        val s = store("keeb" to WordSource.TYPED)
        assertTrue(s.setKept("keeb", true))
        assertFalse(s.setKept("keeb", true))
        assertTrue(s.get("keeb")!!.kept)
        assertTrue(s.setKept("keeb", false))
        assertFalse(s.get("keeb")!!.kept)
        assertFalse(s.setKept("nope", true))
    }

    @Test
    fun `newest first, and most used first with ties by newest`() {
        val s = store("alpha" to WordSource.TYPED, "beta" to WordSource.TYPED, "gamma" to WordSource.TYPED)
        assertEquals(listOf("gamma", "beta", "alpha"), words(s.list(sort = WordSort.NEWEST)))
        s.bump("alpha", 5_000L)
        s.bump("alpha", 5_001L)
        s.bump("beta", 5_002L)
        assertEquals(listOf("alpha", "beta", "gamma"), words(s.list(sort = WordSort.MOST_USED)))
        assertEquals(listOf("gamma", "beta", "alpha"), words(s.list(sort = WordSort.NEWEST)))
    }

    @Test
    fun `search filters by part of the word, in any case`() {
        val s = store("keyboard" to WordSource.TYPED, "keeb" to WordSource.TYPED, "mouse" to WordSource.TYPED)
        assertEquals(listOf("keeb", "keyboard"), words(s.list(query = "KE")))
        assertEquals(listOf("keyboard"), words(s.list(query = " board ")))
        assertEquals(emptyList<String>(), words(s.list(query = "zzz")))
        s.remove("mouse", RemovedReason.DELETED, 9L)
        assertEquals(listOf("mouse"), s.removedList("ous").map { it.word })
        assertEquals(emptyList<String>(), s.removedList("key").map { it.word })
    }

    @Test
    fun `the removed list shows the newest removal first and forgets the oldest beyond its limit`() {
        val s = LearnedWords()
        repeat(LearnedWords.MAX_REMOVED + 2) { i ->
            s.add("w$i", WordSource.TYPED, now = i.toLong())
            s.remove("w$i", RemovedReason.CLEANUP, now = i.toLong())
        }
        assertEquals(LearnedWords.MAX_REMOVED, s.removedSize)
        assertEquals("w${LearnedWords.MAX_REMOVED + 1}", s.removedList().first().word)
        assertFalse(s.isRemoved("w0"))
        assertFalse(s.isRemoved("w1"))
        assertTrue(s.isRemoved("w2"))
    }

    @Test
    fun `saved and read back, everything is the same`() {
        val s = LearnedWords()
        s.add("keeb", WordSource.TYPED, now = 100L, count = 3)
        s.add("שלום", WordSource.HAND, now = 200L)
        s.add("привкт", WordSource.UNDO, now = 300L)
        s.add("graduated", WordSource.PICKED, now = 350L)
        s.add("nano", WordSource.AI, now = 360L)
        s.bump("keeb", now = 400L)
        s.setKept("שלום", true)
        s.add("helo", WordSource.EDITED, now = 500L)
        s.rename("helo", "hello", now = 600L)
        s.add("teh", WordSource.TYPED, now = 700L)
        s.remove("teh", RemovedReason.DELETED, now = 800L)

        val back = LearnedWords.parse(s.toText())
        assertEquals(s.list(), back.list())
        assertEquals(s.removedList(), back.removedList())
        assertFalse(back.migrated)
        assertEquals(s.toText(), back.toText())
    }

    @Test
    fun `the old one-word-per-line file is read with counts from the personal model`() {
        val old = "keeb\n\n  Zorbly \nkeeb\nпривкт\r\n"
        val counts = mapOf("keeb" to 7.4, "привкт" to 0.2)
        val s = LearnedWords.parse(old) { counts[it] }
        assertTrue(s.migrated)
        assertEquals(listOf("привкт", "zorbly", "keeb"), words(s.list())) // newest first: the file's order reversed
        assertEquals(LearnedWord("keeb", WordSource.UNKNOWN, 7, 0L, 0L), s.get("keeb"))
        assertEquals(1, s.get("zorbly")!!.count) // not in the model
        assertEquals(1, s.get("привкт")!!.count) // a faded count still counts once
        assertTrue(LearnedWords.parse(s.toText()).list() == s.list()) // saved in the new format
    }

    @Test
    fun `an empty, broken or half-written file is read without failing`() {
        assertEquals(0, LearnedWords.parse("").size)
        val broken = LearnedWords.HEADER + "\n" +
            "w\tok\ttyped\t2\t10\t20\t0\n" +
            "w\tnocount\ttyped\tx\t10\t20\t0\n" +
            "w\tshort\ttyped\n" +
            "r\tgone\ttyped\t1\t10\t20\t0\n" + // no removal date
            "w\t\ttyped\t1\t1\t1\t0\n" +
            "x\twhat\n" +
            "w\tnewsource\tfrom-the-future\t1\t1\t1\t1\n" +
            "r\tcut\tundo\t1\t1\t1\t0\t30\tnew-reason\n" +
            "w\thalf\ttyp"
        val s = LearnedWords.parse(broken)
        assertEquals(listOf("cut"), s.removedList().map { it.word })
        assertEquals(RemovedReason.DELETED, s.removedList().single().reason)
        assertEquals(setOf("ok", "newsource"), words(s.list()).toSet())
        assertEquals(WordSource.UNKNOWN, s.get("newsource")!!.source)
        assertTrue(s.get("newsource")!!.kept)
    }

    @Test
    fun `old-format lines that cannot be words are skipped`() {
        val s = LearnedWords.parse("ok\nw\tbad\tline\n\u0000\u0001\n")
        assertEquals(listOf("ok"), words(s.list()))
    }
}
