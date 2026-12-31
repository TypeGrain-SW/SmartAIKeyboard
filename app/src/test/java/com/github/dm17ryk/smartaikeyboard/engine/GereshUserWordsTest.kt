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
        assertEquals("the uses of both", 7, store.get("ק׳ורטה")?.count)
        assertEquals("added by hand in one of them", WordSource.HAND, store.get("ק׳ורטה")?.source)
        assertEquals(1, store.removedList().size)
        // Read again from what it saves: the same.
        val again = LearnedWords.parse(store.toText())
        assertEquals(2, again.size)
        assertEquals(1, again.removedSize)
        assertEquals("added once", 7, again.get("ק׳ורטה")?.count)
        // The store of rows (#719) is read by the same rule.
        val fromRows = LearnedWords.of(listOf(store.get("ק'ורטה")!!, store.get("ק׳ורטה")!!), emptyList())
        assertEquals(1, fromRows.size)
    }

    @Test
    fun `renaming only the mark writes the word the other way, and keeps its counts`() {
        val store = LearnedWords()
        assertTrue(store.add("ק'ורטה", WordSource.HAND, now = 1, count = 4))
        assertTrue(store.rename("ק'ורטה", "ק׳ורטה", now = 2))
        assertEquals(listOf("ק׳ורטה"), store.list().map { it.word })
        assertEquals(4, store.get("ק'ורטה")!!.count)
        assertEquals("the same word is not on the Removed list", 0, store.removedSize)
        // The same spelling again is nothing to do.
        assertFalse(store.rename("ק׳ורטה", "ק׳ורטה", now = 3))
        assertTrue(store.takeChanges().words.containsAll(listOf("ק'ורטה", "ק׳ורטה")))
    }

    @Test
    fun `the personal model counts a word in both spellings`() {
        val model = PersonalModel("he").apply { learnWord(null, "ק׳ורטה"); learnWord(null, "ק'ורטה") }
        assertEquals(model.wordCount("ק'ורטה"), model.wordCount("ק׳ורטה"), 0.0)
        assertTrue(model.wordCount("ק'ורטה") >= 2.0)
        assertEquals(model.wordBonus("ק'ורטה"), model.wordBonus("ק׳ורטה"), 0.0)
    }

    private val typedBoth = both("ג'ינז")
    private val intendedBoth = both("ג'ינס")

    @Test
    fun `a learned fix is found in all four spellings of its two words`() {
        for (t in typedBoth) for (i in intendedBoth) {
            val model = PersonalModel("he").apply { learnFix(t, i) }
            for (qt in typedBoth) for (qi in intendedBoth) {
                assertEquals("learned $t -> $i, asked $qt -> $qi", 1.0, model.fixCount(qt, qi), 0.0)
                assertEquals("bonus: learned $t -> $i, asked $qt -> $qi", model.fixBonus(t, i), model.fixBonus(qt, qi), 0.0)
            }
            for (qt in typedBoth) assertTrue("$t -> $i is offered for $qt", i in model.fixesOf(qt))
        }
    }

    @Test
    fun `a learned fix is one candidate with the dictionary's word, in all four spellings, and never both marks on the strip`() {
        val plainOnly = TestData.corrector("he").correct("ג'ינז", "אכלתי")
        for (t in typedBoth) for (i in intendedBoth) {
            val he = TestData.corrector("he")
            val model = PersonalModel("he")
            repeat(3) { model.learnFix(t, i) }
            he.personal = model
            for (q in typedBoth) {
                val r = he.correct(q, "אכלתי")
                val texts = r.suggestions.map { it.text } + listOfNotNull(r.autoCorrection)
                val marks = texts.filter { it.replace(sign, '\'') == "ג'ינס" }.toSet()
                assertTrue("learned $t -> $i, typed $q: both marks offered: $texts", marks.size <= 1)
                assertTrue("learned $t -> $i, typed $q: offered: $texts", marks.isNotEmpty())
                // The user's mark comes back at the end: the one typed now, or else the one they learned the fix with.
                assertEquals("learned $t -> $i, typed $q", if (sign in q) "ג${sign}ינס" else i, marks.single())
                // The fix counts for the dictionary's word: it ranks at least as high as without it.
                val rank = r.suggestions.indexOfFirst { it.text == marks.single() }
                val without = plainOnly.suggestions.indexOfFirst { it.text == "ג'ינס" }
                assertTrue("learned $t -> $i, typed $q: rank $rank, without $without", without < 0 || rank in 0..without)
            }
        }
    }

    @Test
    fun `a word pair is found in all four spellings, one word of it with a geresh or both`() {
        val previous = both("ג'ירפ")
        for (p in previous) for (w in intendedBoth) {
            val model = PersonalModel("he").apply { learnWord(p, w) }
            for (qp in previous) for (qw in intendedBoth) {
                assertEquals("learned $p $w, asked $qp $qw", 1.0, model.pairCount(qp, qw), 0.0)
                assertEquals(model.pairBonus(p, w), model.pairBonus(qp, qw), 0.0)
            }
        }
        // One word of the pair with no geresh at all: the same, and nothing counted twice.
        for (w in intendedBoth) {
            val model = PersonalModel("he").apply { learnWord("אכלתי", w) }
            for (qw in intendedBoth) assertEquals(1.0, model.pairCount("אכלתי", qw), 0.0)
        }
    }

    @Test
    fun `data stored in both spellings is added once, never twice`() {
        val model = PersonalModel("he").apply {
            learnFix("ג׳ינז", "ג׳ינס")
            learnFix("ג'ינז", "ג'ינס")
            learnFix("ג'ינז", "ג׳ינס")
            learnWord("ג׳ירפ", "ג׳ינס")
            learnWord("ג'ירפ", "ג'ינס")
        }
        for (qt in typedBoth) for (qi in intendedBoth) assertEquals("$qt -> $qi", 3.0, model.fixCount(qt, qi), 0.0)
        for (qp in both("ג'ירפ")) for (qw in intendedBoth) assertEquals("$qp $qw", 2.0, model.pairCount(qp, qw), 0.0)
    }

    @Test
    fun `a deleted word is gone from every table in either spelling`() {
        for (stored in intendedBoth) for (asked in intendedBoth) {
            val model = PersonalModel("he").apply {
                learnFix("ג'ינז", stored)
                learnFix(stored.replace("ינס", "ינז"), "ג'ינס")
                learnWord("אכלתי", stored)
                learnWord(stored, "אכלתי")
                learnPhrase("אכלתי $stored")
            }
            model.forgetWord(asked)
            for (qt in typedBoth) for (qi in intendedBoth) assertEquals(0.0, model.fixCount(qt, qi), 0.0)
            for (qw in intendedBoth) {
                assertEquals(0.0, model.wordCount(qw), 0.0)
                assertEquals(0.0, model.pairCount("אכלתי", qw), 0.0)
                assertEquals(0.0, model.pairCount(qw, "אכלתי"), 0.0)
            }
            assertTrue("fixes to the word are gone", model.fixesOf("ג'ינז").isEmpty())
        }
    }

    @Test
    fun `a rejected correction forgets the fix whatever the spelling of its words`() {
        for (t in typedBoth) for (i in intendedBoth) for (rt in typedBoth) for (ri in intendedBoth) {
            val model = PersonalModel("he").apply { learnFix(t, i) }
            model.learnRejectedCorrection(rt, ri)
            assertEquals("learned $t -> $i, rejected $rt -> $ri", 0.0, model.fixCount(t, i), 0.0)
            assertTrue(model.fixesOf(t).isEmpty())
        }
    }

    @Test
    fun `a word kept over a correction is one count in both spellings`() {
        val model = PersonalModel("he")
        model.learnKeptOverCorrection("ג׳ינז")
        model.learnKeptOverCorrection("ג'ינז")
        assertEquals(2.0, model.keptOverCorrectionCount("ג'ינז"), 0.0)
        assertEquals(2.0, model.keptOverCorrectionCount("ג׳ינז"), 0.0)
        model.forgetKeptOverCorrection("ג'ינז")
        assertEquals(0.0, model.keptOverCorrectionCount("ג׳ינז"), 0.0)
        model.learnKeptOverCorrection("ג׳ינז")
        model.learnFix("ג'ינז", "ג'ינס") // the user fixes it after all
        assertEquals(0.0, model.keptOverCorrectionCount("ג׳ינז"), 0.0)
    }
}
