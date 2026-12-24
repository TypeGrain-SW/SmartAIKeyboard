package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The model's tables at their caps (#733): a table that grows past its cap has every count halved once
 * but the one just learned, then its lowest counts dropped down to 90% of the cap; between equal counts
 * in a fixed order spread over the keys (a mixed hash). The key just learned always stays. Before, the
 * halving alone dropped nothing when every count was 1 or more, and each next new word halved the whole
 * table again, down to nothing.
 */
class PersonalModelCapTest {
    /** A model whose [tag] table holds [n] keys made by [key], each at [count]. */
    private fun model(tag: String, n: Int, count: Double, key: (Int) -> String): PersonalModel =
        load(tag, (0 until n).map { key(it) to count.toString() })

    private fun load(tag: String, lines: List<Pair<String, String>>): PersonalModel {
        val text = buildString {
            append("personal-model v1\n")
            for ((key, count) in lines) append(tag).append('\t').append(key).append('\t').append(count).append('\n')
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

    /** Learns 1,000 new words after each other; the words left after the 1st, 10th and 1000th. */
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
    fun `a table loaded far over its cap is brought back to 90 percent by the next new word`() {
        val m = model("w", 3 * WORDS, 1.0, ::word)
        m.learnWord(null, "new")
        assertEquals(18_000, table(m, "w").size)
        assertEquals(1.0, m.wordCount("new"), 0.0)
    }

    @Test
    fun `counts are halved once, the lowest go first`() {
        // Half the table at 3, half at 1: every 1 is lower than every 3, so 2001 of the 1s go, no 3.
        val m = load("w", (0 until WORDS).map { word(it) to (if (it % 2 == 0) "3.0" else "1.0") })
        m.learnWord(null, "new")
        val left = table(m, "w")
        assertEquals(18_000, left.size)
        assertTrue("every 3 stays, halved", (0 until WORDS step 2).all { left[word(it)] == 1.5 })
        assertEquals("2001 of the 1s go", WORDS / 2 - 2001, (1 until WORDS step 2).count { left[word(it)] == 0.5 })
    }

    @Test
    fun `the key just learned stays and keeps its count, also when it is the lowest`() {
        val m = model("w", WORDS, 4.0, ::word)
        m.learnWord(null, "new")
        assertEquals("not halved: a word is learned at 3 uses, read right after", 1.0, m.wordCount("new"), 0.0)
        assertEquals(18_000, table(m, "w").size)
    }

    @Test
    fun `between equal counts the words dropped are spread over the scripts and the alphabet`() {
        // A third Latin, a third Cyrillic, a third Hebrew, all used once: a tenth goes from each, and from
        // each first letter, never all of one script or one end of the alphabet.
        val scripts = listOf('a'..'z', 'а'..'я', 'א'..'ת').map { it.toList() }
        val keys = (0 until WORDS).map { i -> spelled(i / 3, scripts[i % 3]).reversed() } // the first letter changes fastest
        val m = load("w", keys.map { it to "1.0" })
        m.learnWord(null, "new")
        val left = table(m, "w")
        for (script in scripts) {
            val mine = keys.filter { it[0] in script }
            val kept = mine.count { it in left }.toDouble() / mine.size
            assertTrue("script ${script.first()}: $kept kept", kept in 0.87..0.93)
            for ((first, group) in mine.groupBy { it[0] }) {
                val share = group.count { it in left }.toDouble() / group.size
                assertTrue("${first}: $share kept", share in 0.75..1.0)
            }
        }
    }

    @Test
    fun `what is dropped does not depend on the order the table was filled in`() {
        val forward = model("w", WORDS, 1.0, ::word)
        val backward = model("w", WORDS, 1.0) { word(WORDS - 1 - it) }
        forward.learnWord(null, "new")
        backward.learnWord(null, "new")
        assertEquals(table(forward, "w"), table(backward, "w"))

        val counts = (0 until 50).associate { word(it) to (it % 3).toDouble() }
        val reversed = LinkedHashMap<String, Double>().apply { counts.entries.reversed().forEach { put(it.key, it.value) } }
        assertEquals(PersonalModel.lowest(counts, 20, kept = null).toSet(), PersonalModel.lowest(reversed, 20, kept = null).toSet())
    }

    @Test
    fun `pairs at the cap keep 90 percent and the pair just learned`() {
        val m = model("p", PAIRS, 1.0) { "a\t" + word(it) }
        m.learnWord("b", "new")
        assertEquals(27_000, table(m, "p").size)
        assertEquals(1.0, m.pairCount("b", "new"), 0.0)
    }

    @Test
    fun `phrases and words kept over a correction at the cap keep 90 percent and the one just learned`() {
        val phrases = model("s", PHRASES, 1.0) { "${letters(it)} ok" }
        phrases.learnPhrase("brand new")
        assertEquals(1_800, table(phrases, "s").size)
        assertEquals(1.0, phrases.phraseCount("brand new"), 0.0)

        val kept = model("r", KEPT, 1.0, ::word)
        assertEquals(1.0, kept.learnKeptOverCorrection("new"), 0.0)
        assertEquals(4_500, table(kept, "r").size)
    }

    @Test
    fun `fixes at the cap keep 90 percent, the confusions they counted and their targets follow`() {
        val m = PersonalModel("ru")
        // Each fix turns an "a" into a "b" at one place: the confusion "ab" counts every one of them.
        for (i in 0 until FIXES) m.learnFix("a" + letters(i), "b" + letters(i))
        m.learnFix("anew", "bnew")
        val fixes = table(m, "f")
        assertEquals(4_500, fixes.size)
        assertEquals(1.0, m.fixCount("anew", "bnew"), 0.0)
        assertEquals("the confusion is the sum of the fixes left", fixes.values.sum(), table(m, "c").getValue("ab"), 1e-9)
        assertEquals(setOf("bnew"), m.fixesOf("anew"))
        val gone = (0 until FIXES).map(::letters).filter { "a$it\tb$it" !in fixes }
        assertEquals("4500 left, the new one among them", 501, gone.size)
        assertTrue("a fix dropped has no target left", gone.all { m.fixesOf("a$it").isEmpty() })
    }

    @Test
    fun `lowest takes the lowest counts first, never the key kept`() {
        val map = mapOf("d" to 1.0, "c" to 1.0, "b" to 2.0, "a" to 1.0, "e" to 0.5)
        val three = PersonalModel.lowest(map, 3, kept = null)
        assertEquals("e", three.first())
        assertTrue("$three", three.drop(1).all { it in setOf("a", "c", "d") })
        assertTrue("e" !in PersonalModel.lowest(map, 3, kept = "e"))
        assertEquals(setOf("a", "b", "c", "d"), PersonalModel.lowest(map, 9, kept = "e").toSet())
    }

    @Test
    fun `counts that are not finite are skipped at load, so the cap still drops`() {
        val lines = (0 until WORDS).map { word(it) to (if (it % 2 == 0) "NaN" else "1.0") } +
            (0 until WORDS).map { "x" + letters(it) to "Infinity" }
        val m = load("w", lines)
        assertEquals("the broken lines are skipped", WORDS / 2, table(m, "w").size)
        assertEquals(0.0, m.wordCount(word(0)), 0.0)

        val full = load("w", (0 until WORDS).map { word(it) to "1.0" } + (0 until 100).map { "x" + letters(it) to "NaN" })
        full.learnWord(null, "new")
        assertEquals(18_000, table(full, "w").size)
    }

    @Test
    fun `a count that is not a number is never taken and does not break the drop`() {
        val map = mapOf("a" to Double.NaN, "b" to 1.0, "c" to 1.0)
        assertEquals(setOf("b", "c"), PersonalModel.lowest(map, 2, kept = null).toSet())
    }

    @Test
    fun `a table pruned at its cap is noted changed whole, and only that table`() {
        val m = model("w", WORDS, 1.0, ::word)
        m.takeChanges()
        m.learnWord(null, "new")
        val changes = m.takeChanges()
        assertEquals("the store rewrites the word table whole (#727)", setOf(PersonalModel.WORD), changes.tables)

        val fixes = PersonalModel("ru")
        for (i in 0..FIXES) fixes.learnFix("a" + letters(i), "b" + letters(i))
        assertEquals(setOf(PersonalModel.FIX, PersonalModel.CONFUSION), fixes.takeChanges().tables)
    }

    @Test
    fun `with an owner the learn call only notes the table, and the owner's pass prunes it (#736)`() {
        val m = model("w", WORDS, 1.0, ::word)
        var asked = 0
        m.pruneLater = { asked++ }
        m.takeChanges()
        m.learnWord(null, "new")
        m.learnWord(null, "newer")
        assertEquals("not pruned on the typing thread", WORDS + 2, table(m, "w").size)
        assertEquals("asked once while the table waits", 1, asked)

        m.pruneOverCaps()
        assertEquals(18_000, table(m, "w").size)
        assertEquals("the key learned last stays whole", 1.0, m.wordCount("newer"), 0.0)
        assertEquals(setOf(PersonalModel.WORD), m.takeChanges().tables)
        m.pruneOverCaps()
        assertEquals("nothing waits any more", 18_000, table(m, "w").size)

        m.learnWord(null, "newest")
        assertEquals("a table under its cap asks nothing", 1, asked)
    }

    @Test
    fun `the owner's pass on the fixes keeps the confusions and targets in step`() {
        val m = PersonalModel("ru")
        m.pruneLater = {}
        for (i in 0..FIXES) m.learnFix("a" + letters(i), "b" + letters(i))
        m.learnFix("anew", "bnew")
        assertEquals(FIXES + 2, table(m, "f").size)
        m.pruneOverCaps()
        val fixes = table(m, "f")
        assertEquals(4_500, fixes.size)
        assertEquals(1.0, m.fixCount("anew", "bnew"), 0.0)
        assertEquals("the confusion is the sum of the fixes left", fixes.values.sum(), table(m, "c").getValue("ab"), 1e-9)
        val gone = (0..FIXES).map(::letters).filter { "a$it\tb$it" !in fixes }
        assertTrue("a fix dropped has no target left", gone.all { m.fixesOf("a$it").isEmpty() })
        assertEquals(setOf(PersonalModel.FIX, PersonalModel.CONFUSION), m.takeChanges().tables)
    }

    private companion object {
        const val WORDS = 20_000
        const val PAIRS = 30_000
        const val FIXES = 5_000
        const val KEPT = 5_000
        const val PHRASES = 2_000

        /** Four letters for [i], in the same order as [i]: "aaaa", "aaab", ... */
        fun letters(i: Int): String = spelled(i, ('a'..'z').toList())

        /** [i] written with four letters of [alphabet], the first changing slowest. */
        fun spelled(i: Int, alphabet: List<Char>): String {
            val n = alphabet.size
            return (3 downTo 0).map { alphabet[(i / pow(n, it)) % n] }.joinToString("")
        }

        private fun pow(base: Int, n: Int): Int = (1..n).fold(1) { acc, _ -> acc * base }

        fun word(i: Int): String = "w" + letters(i)
    }
}
