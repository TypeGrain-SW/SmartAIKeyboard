package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One word is one word however its marks were written (#761), generated: words with one, two and three marks, in
 * every spelling of each (each mark the apostrophe or the geresh sign), written in one and asked in another, through
 * every table of the personal model and the learned words. Every spelling must give the same answer.
 */
class GereshSpellingsTest {
    private val words = listOf("ג'ינס", "ג'ורג'ינה", "א'ב'ג'דה")
    private val previous = "אכלתי"

    private fun spellings(word: String) = Lexicon.variants(word)

    private fun forEachPair(word: String, body: (String, String) -> Unit) {
        for (written in spellings(word)) for (asked in spellings(word)) body(written, asked)
    }

    @Test
    fun `the spellings of a word are every mark either way, itself first, none for a word without marks`() {
        assertEquals(listOf("אבג"), Lexicon.variants("אבג"))
        assertEquals(2, spellings("ג'ינס").size)
        assertEquals(4, spellings("ג'ורג'ינה").size)
        assertEquals(8, spellings("א'ב'ג'דה").size)
        for (w in words) {
            assertEquals(w, spellings(w).first())
            assertEquals(spellings(w).size, spellings(w).distinct().size)
            assertTrue(spellings(w).all { Lexicon.folded(it) == w })
        }
        // More than three marks is no word: itself, the apostrophes, the signs.
        val many = "א'ב'ג'ד'ה"
        assertEquals(setOf(many, many.replace('\'', '׳')), spellings(many).toSet())
        // A mixed spelling reaches every other.
        assertTrue("ג׳ורג'ינה" in spellings("ג'ורג׳ינה"))
    }

    @Test
    fun `words, pairs, fixes, kept and phrases count in every spelling`() {
        for (w in words) forEachPair(w) { written, asked ->
            val m = PersonalModel("he")
            m.learnWord(previous, written)
            m.learnWord(previous, written)
            assertEquals("word $written / $asked", 2.0, m.wordCount(asked), 0.0)
            assertEquals("bonus $written / $asked", m.wordBonus(written), m.wordBonus(asked), 0.0)
            assertEquals("pair $written / $asked", 2.0, m.pairCount(previous, asked), 0.0)
            for (p in spellings(w)) assertEquals("pair of $p after $written", 2.0, m.pairCount(previous, p), 0.0)

            m.learnKeptOverCorrection(written)
            assertEquals("kept $written / $asked", 1.0, m.keptOverCorrectionCount(asked), 0.0)

            m.learnPhrase("$previous $written")
            assertEquals("phrase $written / $asked", 1.0, m.phraseCount("$previous $asked"), 0.0)

            val typed = "צ$w"
            m.learnFix(typed, written)
            for (t in spellings(typed)) {
                assertEquals("fix $typed -> $written asked $t -> $asked", 1.0, m.fixCount(t, asked), 0.0)
                assertTrue("fixesOf $t offers $written", written in m.fixesOf(t))
            }
        }
    }

    @Test
    fun `one spelling learned after another is one row, the user's first spelling kept`() {
        for (w in words) for (first in spellings(w)) for (second in spellings(w)) {
            val m = PersonalModel("he")
            m.learnWord(previous, first)
            m.learnWord(previous, second)
            m.learnKeptOverCorrection(first)
            m.learnKeptOverCorrection(second)
            m.learnPhrase("$previous $first")
            m.learnPhrase("$previous $second")
            m.learnFix("צ$w", first)
            m.learnFix("צ$w", second)
            val keys = m.entries().filter { it.tag != PersonalModel.BOLDNESS && it.tag != PersonalModel.CONFUSION }
                .groupBy { it.tag }.mapValues { it.value.size }
            assertEquals("rows after $first then $second: $keys", setOf(1), keys.values.toSet())
            assertEquals(2.0, m.wordCount(second), 0.0)
        }
    }

    @Test
    fun `a rejected correction and a forgotten word reach every spelling, and put back counts again`() {
        for (w in words) forEachPair(w) { written, asked ->
            val m = PersonalModel("he")
            val typed = "צ$w"
            m.learnFix(typed, written)
            m.learnWord(previous, written)
            m.learnKeptOverCorrection(written)
            m.learnPhrase("$previous $written")
            val taken = m.forgetWord(asked)
            assertTrue("something taken for $written / $asked", taken.isNotEmpty())
            assertEquals(0.0, m.wordCount(written), 0.0)
            assertEquals(0.0, m.pairCount(previous, asked), 0.0)
            assertEquals(0.0, m.keptOverCorrectionCount(asked), 0.0)
            assertEquals(0.0, m.phraseCount("$previous $asked"), 0.0)
            assertEquals(0.0, m.fixCount(typed, asked), 0.0)
            m.putBack(taken)
            for (a in spellings(w)) {
                assertEquals(1.0, m.wordCount(a), 0.0)
                assertEquals(1.0, m.fixCount(typed, a), 0.0)
            }
            m.learnRejectedCorrection(typed, asked)
            assertEquals("fix rejected as $asked after $written", 0.0, m.fixCount(typed, written), 0.0)
            assertTrue(written !in m.fixesOf(typed))
            m.learnKeptOverCorrection(written)
            m.forgetKeptOverCorrection(asked)
            assertEquals(0.0, m.keptOverCorrectionCount(written), 0.0)
        }
    }

    @Test
    fun `save and load gives the same answer in every spelling`() {
        for (w in words) for (written in spellings(w)) {
            val m = PersonalModel("he")
            m.learnWord(previous, written)
            m.learnFix("צ$w", written)
            m.learnPhrase("$previous $written")
            m.learnKeptOverCorrection(written)
            val back = PersonalModel.fromEntries("he", m.entries())
            for (asked in spellings(w)) {
                assertEquals(1.0, back.wordCount(asked), 0.0)
                assertEquals(1.0, back.pairCount(previous, asked), 0.0)
                assertEquals(1.0, back.fixCount("צ$w", asked), 0.0)
                assertEquals(1.0, back.phraseCount("$previous $asked"), 0.0)
                assertEquals(1.0, back.keptOverCorrectionCount(asked), 0.0)
            }
            assertFalse("nothing to write for rows that were one", back.hasChanges)
        }
    }

    @Test
    fun `a store with a mixed spelling in each table is read as one row, the others noted gone`() {
        val w = "ג'ורג'ינה"
        val a = w
        val b = "ג׳ורג'ינה"
        val c = "ג'ורג׳ינה"
        fun e(tag: Char, key: String, v: Double) = PersonalModel.Entry(tag, key, doubleArrayOf(v))
        val entries = listOf(
            e(PersonalModel.WORD, a, 3.0), e(PersonalModel.WORD, b, 2.0), e(PersonalModel.WORD, c, 1.0),
            e(PersonalModel.PAIR, "$previous\t$a", 3.0), e(PersonalModel.PAIR, "$previous\t$c", 2.0),
            e(PersonalModel.FIX, "צ$w\t$a", 3.0), e(PersonalModel.FIX, "צ$w\t$b", 2.0),
            e(PersonalModel.KEPT, a, 3.0), e(PersonalModel.KEPT, b, 2.0),
            e(PersonalModel.PHRASE, "$previous $a", 3.0), e(PersonalModel.PHRASE, "$previous $c", 2.0),
        )
        val m = PersonalModel.fromEntries("he", entries.asSequence())
        for (asked in spellings(w)) {
            assertEquals(6.0, m.wordCount(asked), 0.0)
            assertEquals(5.0, m.pairCount(previous, asked), 0.0)
            assertEquals(5.0, m.fixCount("צ$w", asked), 0.0)
            assertEquals(5.0, m.keptOverCorrectionCount(asked), 0.0)
            assertEquals(5.0, m.phraseCount("$previous $asked"), 0.0)
        }
        val rows = m.entries().groupBy { it.tag }
        for (tag in listOf(PersonalModel.WORD, PersonalModel.PAIR, PersonalModel.FIX, PersonalModel.KEPT, PersonalModel.PHRASE)) {
            assertEquals("one row in $tag", 1, rows.getValue(tag).size)
        }
        assertTrue(m.hasChanges)
        val rowsOf = m.rowsOf(m.takeChanges())
        assertEquals("rows not kept are gone: ${rowsOf.gone}", 6, rowsOf.gone.size)
        // The kept row is written with the added count, so the save does not leave the old count in the store.
        val written = rowsOf.entries + rowsOf.tables.values.flatten()
        fun writtenValue(tag: Char) = written.filter { it.tag == tag }.also { assertEquals("one row of $tag written", 1, it.size) }.single().value
        assertEquals(6.0, writtenValue(PersonalModel.WORD), 0.0)
        assertEquals(5.0, writtenValue(PersonalModel.PAIR), 0.0)
        assertEquals(5.0, writtenValue(PersonalModel.FIX), 0.0)
        assertEquals(5.0, writtenValue(PersonalModel.KEPT), 0.0)
        assertEquals(5.0, writtenValue(PersonalModel.PHRASE), 0.0)
        // The same after the merge: a second load of what was saved finds nothing to merge.
        assertFalse(PersonalModel.fromEntries("he", m.entries()).hasChanges)
    }

    @Test
    fun `learned words keep one entry for every spelling, through remove, restore, rename and drop`() {
        for (w in words) forEachPair(w) { written, asked ->
            val store = LearnedWords()
            assertTrue(store.add(written, WordSource.HAND, now = 1))
            for (other in spellings(w)) {
                assertTrue("contains $other", other in store)
                assertNotNull(store.get(other))
                assertFalse("not added twice: $other", store.add(other, WordSource.HAND, now = 2))
            }
            assertEquals(1, store.entries().size)
            assertTrue(store.remove(asked, RemovedReason.DELETED, now = 3))
            assertEquals(0, store.entries().size)
            for (other in spellings(w)) assertTrue("removed $other", store.isRemoved(other))
            assertTrue(store.restore(asked))
            assertEquals(1, store.entries().size)
            assertTrue(store.remove(written, RemovedReason.CLEANUP, now = 4))
            assertTrue(store.dropRemoved(asked))
            assertEquals(0, store.removedEntries().size)
            for (other in spellings(w)) assertNull(store.get(other))
        }
    }

    @Test
    fun `renaming a learned word to another spelling of itself changes only the mark`() {
        for (w in words) for (from in spellings(w)) for (to in spellings(w)) {
            val store = LearnedWords()
            store.add(from, WordSource.HAND, now = 1)
            store.rename(from, to, now = 2)
            assertEquals("one word after $from to $to", 1, store.entries().size)
            assertEquals(0, store.removedEntries().size)
            for (other in spellings(w)) assertNotNull(store.get(other))
        }
    }

    @Test
    fun `rows of a learned word in several spellings are read as one, the rows not kept noted gone`() {
        val w = "ג'ורג'ינה"
        val rows = spellings(w).mapIndexed { i, s -> LearnedWord(s, WordSource.TYPED, i + 1, 1L, 1L) }
        val store = LearnedWords.of(rows, emptyList())
        assertEquals(1, store.entries().size)
        val kept = store.entries().single().word
        val gone = store.rowsOf(store.takeChanges()).goneWords
        assertEquals(spellings(w).filter { it != kept }.toSet(), gone.toSet())
    }

    @Test
    fun `a list line with the geresh sign is the word with the apostrophe, two lines add up`() {
        val lexicon = Lexicon.load("צ׳יפס\t300\nצ'יפס\t200\nשמש\t500\n".reader().buffered())
        assertTrue(lexicon.contains("צ'יפס"))
        assertTrue(lexicon.contains("צ׳יפס"))
        assertEquals(lexicon.logProb("שמש")!!, lexicon.logProb("צ'יפס")!!, 1e-12)
    }
}
