package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The model's tables at their caps (#733): a table that grows past its cap has every count halved once,
 * then its lowest counts dropped down to 90% of the cap, the first in string order between equal counts;
 * the key just learned always stays. Before, the halving alone dropped nothing when every count was 1 or
 * more, and each next new word halved the whole table again, down to nothing.
 */
class PersonalModelCapTest {
    /** A model whose [tag] table holds [n] keys made by [key], each at [count]. */
    private fun model(tag: String, n: Int, count: Double, key: (Int) -> String): PersonalModel {
        val text = buildString {
            append("personal-model v1\n")
            for (i in 0 until n) append(tag).append('\t').append(key(i)).append('\t').append(count).append('\n')
        }
        return PersonalModel.load("ru", text.reader().buffered())
    }

    /** The saved lines of [m], by tag, as key -> count. */
    private fun table(m: PersonalModel, tag: String): Map<String, Double> {
        val out = StringBuilder().also(m::save)
        return out.lines().filter { it.startsWith("$tag\t") }.associate { line ->
            val f = line.split('\t')
            f.subList(1, f.size - 1).joinToString("\t") to f.last().toDouble()
        }
    }

    /** Learns [n] new words after each other; the words left after the 1st, 10th and 1000th. */
    private fun wordsLeft(m: PersonalModel): List<Int> = (1..1000).mapNotNull { i ->
        m.learnWord(null, "new" + letters(i))
        if (i in setOf(1, 10, 1000)) table(m, "w").size else null
    }

    @Test
    fun `at the cap with every count at 1, new words keep 90 percent of the table`() {
        // Before: 20001 after the 1st; the 2nd halved it down to itself, so 9 after the 10th, 999 after the 1000th.
        assertEquals(listOf(18_000, 18_009, 18_999), wordsLeft(model("w", WORDS, 1.0, ::word)))
    }

    @Test
    fun `at the cap with every count at 4, new words keep 90 percent of the table`() {
        // Before: 20001 after the 1st; the 4th halved it down to itself, so 7 after the 10th, 997 after the 1000th.
        assertEquals(listOf(18_000, 18_009, 18_999), wordsLeft(model("w", WORDS, 4.0, ::word)))
    }

    @Test
    fun `counts are halved once and the lowest go first, the first in string order between equals`() {
        // Half the table at 3, half at 1: every 1 is lower than every 3, so 2001 of the 1s go, the first ones.
        val text = buildString {
            append("personal-model v1\n")
            for (i in 0 until WORDS) append("w\t").append(word(i)).append('\t').append(if (i % 2 == 0) 3.0 else 1.0).append('\n')
        }
        val m = PersonalModel.load("ru", text.reader().buffered())
        m.learnWord(null, "new")
        val left = table(m, "w")
        assertEquals(18_000, left.size)
        assertEquals(1.5, left.getValue(word(0)), 0.0)
        assertEquals(0.5, left.getValue("new"), 0.0)
        val ones = (0 until WORDS).filter { it % 2 == 1 }.map(::word)
        assertTrue("the first 2001 of the 1s go", ones.take(2001).none { it in left })
        assertTrue("the rest of them stay", ones.drop(2001).all { left[it] == 0.5 })
    }

    @Test
    fun `what is dropped does not depend on the order the table was filled in`() {
        val forward = model("w", WORDS, 1.0, ::word)
        val backward = model("w", WORDS, 1.0) { word(WORDS - 1 - it) }
        forward.learnWord(null, "new")
        backward.learnWord(null, "new")
        assertEquals(table(forward, "w"), table(backward, "w"))
    }

    @Test
    fun `the word just learned stays, also when its count is the lowest`() {
        val m = model("w", WORDS, 4.0, ::word)
        m.learnWord(null, "new")
        assertEquals(0.5, m.wordCount("new"), 0.0)
        assertEquals(18_000, table(m, "w").size)
    }

    @Test
    fun `pairs at the cap keep 90 percent and the pair just learned`() {
        val m = model("p", PAIRS, 1.0) { "a\t" + word(it) }
        m.learnWord("b", "new")
        assertEquals(27_000, table(m, "p").size)
        assertEquals(0.5, m.pairCount("b", "new"), 0.0)
    }

    @Test
    fun `phrases and words kept over a correction at the cap keep 90 percent and the one just learned`() {
        val phrases = model("s", PHRASES, 1.0) { "${letters(it)} ok" }
        phrases.learnPhrase("brand new")
        assertEquals(1_800, table(phrases, "s").size)
        assertEquals(0.5, phrases.phraseCount("brand new"), 0.0)

        val kept = model("r", KEPT, 1.0, ::word)
        kept.learnKeptOverCorrection("new")
        assertEquals(4_500, table(kept, "r").size)
        assertEquals(0.5, kept.keptOverCorrectionCount("new"), 0.0)
    }

    @Test
    fun `fixes at the cap keep 90 percent, the confusions they counted and their targets follow`() {
        val m = PersonalModel("ru")
        // Each fix turns an "a" into a "b" at one place: the confusion "ab" counts every one of them.
        for (i in 0 until FIXES) m.learnFix("a" + letters(i), "b" + letters(i))
        m.learnFix("anew", "bnew")
        val fixes = table(m, "f")
        assertEquals(4_500, fixes.size)
        assertEquals(0.5, m.fixCount("anew", "bnew"), 0.0)
        assertEquals("the confusion is the sum of the fixes left", fixes.values.sum(), table(m, "c").getValue("ab"), 1e-9)
        assertEquals(setOf("bnew"), m.fixesOf("anew"))
        val gone = letters(0)
        assertEquals("a fix dropped has no target left", emptySet<String>(), m.fixesOf("a$gone"))
    }

    @Test
    fun `lowest takes the lowest counts, string order between equals, never the key kept`() {
        val map = mapOf("d" to 1.0, "c" to 1.0, "b" to 2.0, "a" to 1.0, "e" to 0.5)
        assertEquals(listOf("e", "a", "c"), PersonalModel.lowest(map, 3, kept = null))
        assertEquals(listOf("e", "c", "d"), PersonalModel.lowest(map, 3, kept = "a"))
        assertEquals(setOf("a", "b", "c", "d"), PersonalModel.lowest(map, 9, kept = "e").toSet())
    }

    @Test
    fun `a count that is not a number is never taken and does not break the drop`() {
        val map = mapOf("a" to Double.NaN, "b" to 1.0, "c" to 1.0)
        assertEquals(listOf("b", "c"), PersonalModel.lowest(map, 2, kept = null))
    }

    private companion object {
        const val WORDS = 20_000
        const val PAIRS = 30_000
        const val FIXES = 5_000
        const val KEPT = 5_000
        const val PHRASES = 2_000

        /** Four letters for [i], in the same order as [i]: "aaaa", "aaab", ... */
        fun letters(i: Int): String = (3 downTo 0).map { 'a' + (i / pow26(it)) % 26 }.joinToString("")

        private fun pow26(n: Int): Int = (1..n).fold(1) { acc, _ -> acc * 26 }

        fun word(i: Int): String = "w" + letters(i)
    }
}
