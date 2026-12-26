package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The user's own Hebrew words with a geresh (#761). They are kept as the user wrote them, with the sign
 * (U+05F3) or with the apostrophe, and every look-up reads both spellings: a word blocked, learned, picked or
 * removed in one spelling is the same word in the other.
 */
class GereshUserWordsTest {
    private val sign = '׳'

    private fun both(word: String) = listOf(word, word.replace('\'', sign))

    @Test
    fun `a word blocked with the sign is never offered with the apostrophe, and the other way round`() {
        for (blockedAs in both("צ'יפס")) {
            val he = TestData.corrector("he")
            he.blocked = BlockedWords.of(listOf(blockedAs))
            for (typed in both("צ'יפט")) {
                val r = he.correct(typed, "אכלתי")
                val texts = r.suggestions.map { it.text } + listOfNotNull(r.autoCorrection)
                assertEquals("blocked as $blockedAs, typed $typed: ${texts}", emptyList<String>(), texts.filter { it.replace(sign, '\'') == "צ'יפס" })
            }
        }
    }

    @Test
    fun `a blocked word matches in both spellings`() {
        for (blockedAs in both("צ'יפס")) {
            val list = BlockedWords.of(listOf(blockedAs))
            for (w in both("צ'יפס")) {
                assertTrue("$w contains", w in list)
                assertTrue("$w hits", list.hits(w))
            }
        }
    }

    @Test
    fun `a word learned with the sign is known when typed with the apostrophe`() {
        for (learnedAs in both("ק'ורטה")) {
            val he = TestData.corrector("he")
            assertTrue(he.addUserWord(learnedAs, WordSource.HAND))
            for (typed in both("ק'ורטה")) {
                assertTrue("$typed known after learning $learnedAs", he.isKnown(typed))
                val r = he.correct(typed, "אכלתי")
                assertTrue("$typed is known", r.typedIsKnown)
                assertNull("$typed is not changed", r.autoCorrection)
            }
            val other = both("ק'ורטה").first { it != learnedAs }
            assertFalse("the word is not learned again in the other spelling", he.addUserWord(other, WordSource.HAND))
            assertEquals(1, he.learnedWords().size)
        }
    }

    @Test
    fun `a word forgotten in one spelling is forgotten in the other`() {
        for (learnedAs in both("ק'ורטה")) {
            val he = TestData.corrector("he")
            he.addUserWord(learnedAs, WordSource.HAND)
            val other = both("ק'ורטה").first { it != learnedAs }
            assertTrue(he.removeUserWord(other))
            assertTrue(he.learnedWords().isEmpty())
        }
    }

    @Test
    fun `learned words are one word in both spellings`() {
        val store = LearnedWords()
        assertTrue(store.add("ק׳ורטה", WordSource.HAND, now = 1))
        assertFalse(store.add("ק'ורטה", WordSource.HAND, now = 2))
        assertEquals(1, store.size)
        assertTrue("ק'ורטה" in store)
        assertEquals("ק׳ורטה", store.get("ק'ורטה")?.word)
        assertTrue(store.bump("ק'ורטה", now = 3))
        assertEquals(2, store.get("ק׳ורטה")?.count)
        assertTrue(store.setKept("ק'ורטה", true))
        assertTrue(store.remove("ק'ורטה", RemovedReason.DELETED, now = 4))
        assertEquals(0, store.size)
        assertTrue(store.isRemoved("ק׳ורטה"))
        assertTrue(store.isRemoved("ק'ורטה"))
        assertFalse("not learned back on its own", store.add("ק'ורטה", WordSource.PICKED, now = 5))
        assertTrue(store.restore("ק'ורטה"))
        assertTrue("ק׳ורטה" in store)
        assertEquals(1, store.size)
        assertEquals(0, store.removedSize)
    }

    @Test
    fun `a store written before with both spellings reads as one word, and the page lists it once`() {
        val text = listOf(
            LearnedWords.HEADER,
            "w\tק׳ורטה\thand\t2\t10\t20\t0",
            "w\tק'ורטה\ttyped\t5\t11\t21\t1",
            "w\tגברת\thand\t1\t12\t22\t0",
            "r\tפ׳וקס\tdeleted\t1\t1\t1\t0\t100\tdeleted\t",
            "r\tפ'וקס\tdeleted\t1\t1\t1\t0\t101\tdeleted\t",
        ).joinToString("\n")
        val store = LearnedWords.parse(text)
        assertEquals(2, store.size)
        assertEquals(1, store.removedSize)
        assertEquals(1, store.list().count { LearnedWords.normalize(it.word).replace(sign, '\'') == "ק'ורטה" })
        assertEquals(5, store.get("ק׳ורטה")?.count)
        assertEquals(1, store.removedList().size)
        // Read again from what it saves: the same.
        val again = LearnedWords.parse(store.toText())
        assertEquals(2, again.size)
        assertEquals(1, again.removedSize)
        // The store of rows (#719) is read by the same rule.
        val fromRows = LearnedWords.of(listOf(store.get("ק'ורטה")!!, store.get("ק׳ורטה")!!), emptyList())
        assertEquals(1, fromRows.size)
    }

    @Test
    fun `the personal model counts a word in both spellings`() {
        val model = PersonalModel("he").apply { learnWord(null, "ק׳ורטה"); learnWord(null, "ק'ורטה") }
        assertEquals(model.wordCount("ק'ורטה"), model.wordCount("ק׳ורטה"), 0.0)
        assertTrue(model.wordCount("ק'ורטה") >= 2.0)
        assertEquals(model.wordBonus("ק'ורטה"), model.wordBonus("ק׳ורטה"), 0.0)
    }
}
