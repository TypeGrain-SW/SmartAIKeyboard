package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The word index of #644 stage 0 ([CompactWordIndex]) gives the ids the `HashMap<String, Int>` it
 * replaced gave, for every word and non-word, and the corrector's results stay the same.
 */
class WordIndexTest {

    /** The index as it was before #644: the map `Lexicon` built from its words. */
    private class HashMapIndex(words: Array<String>) : WordIndex {
        private val map = HashMap<String, Int>(words.size * 2).apply { words.forEachIndexed { i, w -> put(w, i) } }
        override fun idOf(word: String): Int = map[word] ?: WordIndex.ABSENT
    }

    @Test
    fun `every word keeps the id the old map gave it`() {
        for (lang in LANGUAGES) {
            val lexicon = TestData.lexicon(lang)
            val words = lexicon.words().toTypedArray()
            val old = HashMapIndex(words)
            for (id in words.indices) {
                val w = words[id]
                assertEquals("$lang: $w", old.idOf(w), lexicon.rank(w) ?: WordIndex.ABSENT)
                assertEquals("$lang: $w", id, lexicon.rank(w))
                assertEquals("$lang: $w", id, lexicon.idOf(w))
                assertTrue("$lang: $w", lexicon.contains(w))
                assertEquals("$lang: $w", lexicon.logProb(id), lexicon.logProb(w)!!, 0.0)
            }
        }
    }

    @Test
    fun `a word the list lacks is absent, as it was`() {
        for (lang in LANGUAGES) {
            val lexicon = TestData.lexicon(lang)
            val old = HashMapIndex(lexicon.words().toTypedArray())
            val probes = nonWordProbes(lang, lexicon)
            var absent = 0
            for (p in probes) {
                val was = old.idOf(p)
                assertEquals("$lang: $p", was, lexicon.rank(p) ?: WordIndex.ABSENT)
                assertEquals("$lang: $p", was, lexicon.idOf(p))
                assertEquals("$lang: $p", was != WordIndex.ABSENT, lexicon.contains(p))
                if (was == WordIndex.ABSENT) {
                    absent++
                    assertNull("$lang: $p", lexicon.logProb(p))
                }
            }
            assertTrue("$lang: only $absent of ${probes.size} probes are non-words", absent > probes.size / 2)
            for (p in listOf("", " ", "\u0000", "zzzzzzzzzzzzzzzzzzzz", lexicon.word(0).uppercase() + "x")) {
                assertFalse("$lang: '$p'", lexicon.contains(p))
                assertNull("$lang: '$p'", lexicon.rank(p))
            }
            // Words left out of the list (known misspellings) are not in the index either.
            for (w in lexicon.leftOut) assertFalse("$lang: left out $w", lexicon.contains(w))
        }
    }

    @Test
    fun `words that share a hash are told apart`() {
        // "Aa" and "BB" share a hash, so every string made of n such pieces has the same hash.
        val family = pieces(4)
        assertEquals(1, family.map { it.hashCode() }.distinct().size)
        val inList = family.filterIndexed { i, _ -> i % 2 == 0 }
        val lexicon = Lexicon.build(inList.withIndex().associate { (i, w) -> w to (1000L - i) })
        for ((i, w) in inList.withIndex()) {
            assertEquals(w, i, lexicon.rank(w))
            assertTrue(w, lexicon.contains(w))
        }
        for (w in family - inList.toSet()) {
            assertFalse("same hash, not in the list: $w", lexicon.contains(w))
            assertNull(w, lexicon.logProb(w))
        }
    }

    @Test
    fun `a probe that runs past the last slot goes on at the first`() {
        // 8 words with one hash (and so one tag): 7 go in the list, a table of 32 slots; the 8th stays out.
        val family = pieces(3)
        val sized = CompactWordIndex(family.dropLast(1).toTypedArray())
        assertEquals(32, sized.capacity)
        // Prefix the family until its shared hash starts at the last slot: the 7 fill slots 31, 0, ..., 5.
        val prefix = (0 until 100_000).asSequence().map { "p$it" }
            .first { p -> sized.homeSlot((p + family[0]).hashCode()) == sized.capacity - 1 }
        val all = family.map { prefix + it }
        val inList = all.dropLast(1).toTypedArray()
        val index = CompactWordIndex(inList)
        assertEquals(sized.capacity, index.capacity)
        for ((id, w) in inList.withIndex()) assertEquals(w, id, index.idOf(w))
        // The 8th has the same hash and tag: its probe compares every word of the cluster, across the
        // wrap, before it meets the empty slot 6.
        assertEquals(all.last(), WordIndex.ABSENT, index.idOf(all.last()))
        assertEquals(WordIndex.ABSENT, index.idOf(prefix))
    }

    @Test
    fun `the index refuses more words than its table can hold`() {
        assertEquals(30, CompactWordIndex.slotBits(CompactWordIndex.MAX_WORDS))
        for (n in listOf(CompactWordIndex.MAX_WORDS + 1, Int.MAX_VALUE, -1)) {
            val refused = try { CompactWordIndex.slotBits(n); false } catch (_: IllegalArgumentException) { true }
            assertTrue("$n words", refused)
        }
    }

    @Test
    fun `a word given twice keeps its later id, as the map's put did`() {
        val words = arrayOf("a", "b", "a", "c", "b")
        val index = CompactWordIndex(words)
        val old = HashMapIndex(words)
        for (w in words + "d") assertEquals(w, old.idOf(w), index.idOf(w))
        assertEquals(2, index.idOf("a"))
        assertEquals(4, index.idOf("b"))
    }

    @Test
    fun `an empty list has no words`() {
        val lexicon = Lexicon.build(emptyMap())
        assertEquals(0, lexicon.size)
        assertFalse(lexicon.contains(""))
        assertFalse(lexicon.contains("a"))
        assertNull(lexicon.rank("a"))
        val one = Lexicon.build(mapOf("a" to 1L))
        assertEquals(0, one.rank("a"))
        assertNull(one.rank("b"))
    }

    @Test
    fun `the index keeps the words within its load`() {
        for (n in listOf(0, 1, 2, 3, 7, 100, 1000, 274_629)) {
            val index = CompactWordIndex(Array(n) { "w$it" })
            val load = CompactWordIndex.MAX_LOAD
            assertTrue("$n words in ${index.capacity} slots", n <= index.capacity * load && index.capacity >= 2)
            assertTrue("$n words: ${index.capacity} slots is not the fewest", index.capacity == 2 || n > index.capacity / 2 * load)
        }
    }

    /**
     * The whole [Corrector.Result] (every suggestion with its score, cost and kind, the
     * auto-correction, why the word was kept) is the same with the old map and the new index, for
     * eval typos with the word before them and for rare words with and without a sentence start.
     * Every run checks [TYPOS] typos and [RARE] rare words per language; with FOOTPRINT=1 (the
     * measurement opt-in, [CorrectorFootprintTest]) it checks [FULL_TYPOS] and [FULL_RARE].
     */
    @Test
    fun `the corrector gives the same results with the old map and the new index`() {
        val full = System.getenv("FOOTPRINT") == "1"
        val typos = if (full) FULL_TYPOS else TYPOS
        for (lang in LANGUAGES) {
            val compact = TestData.lexicon(lang)
            val old = compact.withIndex(::HashMapIndex)
            val before = corrector(lang, old)
            val after = corrector(lang, compact)
            val cases = evalCases(lang, typos)
            assertTrue("$lang: ${cases.size} typos", cases.size >= typos / 2)
            var corrected = 0
            for (c in cases) {
                val a = before.correct(c.typed, c.previous)
                val b = after.correct(c.typed, c.previous)
                assertEquals("$lang: ${c.typed} after ${c.previous}", a, b)
                if (a.autoCorrection != null) corrected++
            }
            assertTrue("$lang: no typo was corrected", corrected > 0)
            for (w in heldout(lang, compact, if (full) FULL_RARE else RARE)) {
                assertEquals("$lang: $w", before.correct(w, BigramModel.START), after.correct(w, BigramModel.START))
                assertEquals("$lang: $w", before.correct(w), after.correct(w))
            }
        }
    }

    /**
     * Opt-in (FOOTPRINT=1, see [CorrectorFootprintTest]): the old map and the new index side by side in
     * one JVM. The heap each adds over the same words; then their exact lookup time and the time of
     * `correct()` with each, taking turns round by round so that neither always runs on a warmer or
     * quieter machine.
     */
    @Test
    fun `index heap and lookup time, old map and new index (opt in)`() {
        assumeTrue("set FOOTPRINT=1 to measure", System.getenv("FOOTPRINT") == "1")
        val text = StringBuilder("# Word index: old HashMap vs CompactWordIndex, one JVM, taking turns (median / min)\n")
        for (lang in listOf("ru", "en")) {
            val lexicon = TestData.lexicon(lang)
            val words = lexicon.words().toTypedArray()
            fun heap(make: () -> WordIndex): Pair<Long, WordIndex> {
                val g0 = CorrectorFootprintTest.usedAfterGc()
                val index = make()
                return (CorrectorFootprintTest.usedAfterGc() - g0) to index
            }
            val (oldBytes, old) = heap { HashMapIndex(words) }
            val (newBytes, new) = heap { CompactWordIndex(words) }
            val cases = evalCases(lang, CorrectorFootprintTest.CASES)
            val queries = cases.flatMap { listOf(it.typed, it.intended, it.previous) }
            var sink = 0
            val lookup = takeTurns(mapOf("old" to old, "new" to new), LOOKUP_TURNS) { index ->
                repeat(LOOKUP_REPEATS) { for (q in queries) sink += index.idOf(q) }
                LOOKUP_REPEATS * queries.size
            }
            val correctors = mapOf("old" to corrector(lang, lexicon.withIndex(::HashMapIndex)), "new" to corrector(lang, lexicon))
            val warm = CorrectorFootprintTest.evalCases(lang, CorrectorFootprintTest.WARM_CASES, SEED + 1)
            for (c in correctors.values) for (w in warm) c.correct(w.typed, w.previous)
            val correct = takeTurns(correctors, CORRECT_TURNS) { c ->
                for (x in cases) c.correct(x.typed, x.previous)
                cases.size
            }
            fun row(times: Map<String, List<Double>>, unit: Double, format: String) =
                times.entries.joinToString("; ") { (k, t) -> "$k ${format.format(t[t.size / 2] / unit)} / ${format.format(t[0] / unit)}" }
            text.append("- $lang, ${words.size} words: heap old %.1f MB, new %.1f MB\n".format(oldBytes / 1048576.0, newBytes / 1048576.0))
            text.append("  - exact lookup, ns (${queries.size} words x $LOOKUP_REPEATS, $LOOKUP_TURNS turns): ${row(lookup, 1.0, "%.1f")}\n")
            text.append("  - correct(), ms per word (${cases.size} typos, $CORRECT_TURNS turns): ${row(correct, 1e6, "%.3f")}\n")
            if (sink == 42) text.append("")
        }
        File(TestData.moduleDir, "build/footprint").apply { mkdirs() }.resolve("index.txt").writeText(text.toString())
        println(text)
    }

    /** Runs [run] on each of [subjects] in turn, [turns] times, the first one moving each turn: sorted nanos per unit [run] returns. */
    private fun <T> takeTurns(subjects: Map<String, T>, turns: Int, run: (T) -> Int): Map<String, List<Double>> {
        val names = subjects.keys.toList()
        val times = names.associateWith { ArrayList<Double>() }
        for (turn in 0 until turns + 1) for (k in names.indices) {
            val name = names[(k + turn) % names.size]
            val t = System.nanoTime()
            val units = run(subjects.getValue(name))
            if (turn > 0) times.getValue(name) += (System.nanoTime() - t).toDouble() / units // turn 0 warms up
        }
        return times.mapValues { it.value.sorted() }
    }

    private fun corrector(lang: String, lexicon: Lexicon): Corrector {
        val misspellings = TestData.misspellings(lang)
        return Languages.buildCorrector(
            TestData.source(lang).rules, lexicon, TestData.letterRows(lang), TestData.shiftKey(lang),
            charModel = Languages.charModel(lexicon, misspellings),
            bigrams = TestData.source(lang).open(LanguageEntry.BIGRAMS)!!.use { BigramModel.load(it, lexicon) },
            abbreviations = TestData.abbreviations(lang),
            misspellings = misspellings,
            properNouns = TestData.properNouns(lang),
            spellingSlips = TestData.spellingSlips(lang),
        )
    }

    private fun evalCases(lang: String, n: Int) = CorrectorFootprintTest.evalCases(lang, n, SEED)

    /** Typos, the words with a letter more or less, and random letter strings. */
    private fun nonWordProbes(lang: String, lexicon: Lexicon): List<String> {
        val rnd = Random(SEED)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val out = ArrayList<String>()
        out += evalCases(lang, 3000).map { it.typed }
        for (k in 0 until 3000) {
            val w = lexicon.word(rnd.nextInt(lexicon.size))
            out += w + letters.random(rnd)
            if (w.length > 1) out += w.dropLast(1)
            out += String(CharArray(2 + rnd.nextInt(8)) { letters.random(rnd) })
        }
        return out
    }

    private fun heldout(lang: String, lexicon: Lexicon, n: Int): List<String> =
        File(TestData.resourceDir, "eval/heldout_$lang.txt").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !lexicon.contains(it) }.take(n)

    /** All 2^[n] strings of [n] pieces "Aa" or "BB": they share one hash. */
    private fun pieces(n: Int): List<String> =
        (0 until (1 shl n)).map { bits -> (0 until n).joinToString("") { if (bits shr it and 1 == 0) "Aa" else "BB" } }

    private companion object {
        val LANGUAGES = listOf("ru", "en", "he")
        const val SEED = 644
        const val TYPOS = 500
        const val RARE = 100
        const val FULL_TYPOS = 2000
        const val FULL_RARE = 300
        const val LOOKUP_TURNS = 40
        const val LOOKUP_REPEATS = 40
        const val CORRECT_TURNS = 8
    }
}
