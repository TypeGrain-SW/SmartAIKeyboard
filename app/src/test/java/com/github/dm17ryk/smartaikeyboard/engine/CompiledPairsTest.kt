package com.github.dm17ryk.smartaikeyboard.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The word pairs compiled into the word list's file and mapped ([BigramModel.compiled], #644 stage 2)
 * are the pairs the text gives ([BigramModel.load]): every pair's count, every context's total and
 * number of words, every entry of the pair table in the same order (so the frequent pairs too),
 * the corrector's glued pairs, and the endings' log ratios ([Endings]), bit for bit, in Russian,
 * English and Hebrew.
 */
class CompiledPairsTest {

    @Test
    fun `the compiled pairs are the pairs the text gives`() {
        for (lang in LANGUAGES) {
            val textLexicon = TestData.textLexicon(lang)
            val text = TestData.textBigrams(lang, textLexicon)
            val mapped = TestData.bigrams(lang)
            val heap = text.pairs as BigramModel.HeapPairs
            assertTrue(lang, mapped.pairs is MappedPairs)
            val contexts = textLexicon.size + 1
            for (c in 0 until contexts) {
                assertEquals("$lang total $c", heap.total(c), mapped.pairs.total(c))
                assertEquals("$lang types $c", heap.types(c), mapped.pairs.types(c))
                assertEquals("$lang unseen $c", text.unseenLogWeight(c).toRawBits(), mapped.unseenLogWeight(c).toRawBits())
            }
            var pairs = 0
            heap.map.forEach { key, count ->
                val c = (key ushr 32).toInt()
                val id = key.toInt()
                assertEquals("$lang pair $c $id", count, mapped.pairs.count(c, id))
                assertEquals("$lang logProb $c $id", text.logProb(c, id).toRawBits(), mapped.logProb(c, id).toRawBits())
                assertEquals("$lang formLogProb $c $id", text.formLogProb(c, id).toRawBits(), mapped.formLogProb(c, id).toRawBits())
                assertEquals("$lang without $c $id", text.logProbWithout(c, id, 0.01).toRawBits(), mapped.logProbWithout(c, id, 0.01).toRawBits())
                pairs++
            }
            // The very entries in the very order: what the frequent pairs, and the glued pairs, are read in.
            assertTrue(lang, entries(heap.map) == entries(mapped.pairs.map))
            for (share in listOf(1e-6, 1e-5, 1e-4, 1e-3)) {
                assertEquals("$lang frequent $share", text.frequentPairs(share), mapped.frequentPairs(share))
            }
            assertTrue(lang, text.frequentPairs(1e-5).size > 10_000)
            println("$lang: $pairs pairs, ${text.frequentPairs(1e-5).size} frequent, all equal")
        }
    }

    @Test
    fun `the corrector glues the same pairs from the file as from the text`() {
        for (lang in LANGUAGES) {
            val textLexicon = TestData.textLexicon(lang)
            val fromText = corrector(lang, textLexicon, TestData.textBigrams(lang, textLexicon)).gluedPairList()
            val fromFile = corrector(lang, TestData.lexicon(lang), TestData.bigrams(lang)).gluedPairList()
            assertTrue(lang, fromText.size > 1000)
            assertEquals(lang, fromText, fromFile)
            println("$lang: ${fromText.size} glued pairs, all equal")
        }
    }

    @Test
    fun `the endings read from the file are those built from the text`() {
        for (lang in LANGUAGES) {
            val lexicon = TestData.textLexicon(lang)
            val text = TestData.textBigrams(lang, lexicon)
            val mapped = TestData.bigrams(lang)
            val heap = text.endings as Endings.HeapEndings
            val random = Random(SEED)
            // A word of each ending and a context of each class.
            val endingWord = HashMap<Int, Int>()
            for (id in 0 until lexicon.size) endingWord.putIfAbsent(heap.endingOfWord[id], id)
            val classContext = HashMap<Int, Int>()
            for (c in 0..lexicon.size) classContext.putIfAbsent(heap.classOfContext[c], c)
            val endingWords = endingWord.values.toIntArray()
            var checked = 0
            fun same(c: Int, id: Int) {
                assertEquals("$lang ending of $id after $c", text.endings.logRatio(c, id).toRawBits(), mapped.endings.logRatio(c, id).toRawBits())
                checked++
            }
            // Every context with a few endings, and the sentence start with all.
            for (c in 0..lexicon.size) repeat(3) { same(c, endingWords[random.nextInt(endingWords.size)]) }
            for (id in endingWords) same(lexicon.size, id)
            // Every (class, ending) the pairs count, and a few they do not, for one context of the class.
            heap.byClass.forEach { key, _ -> same(classContext.getValue((key ushr 32).toInt()), endingWord.getValue(key.toInt())) }
            for (c in classContext.values) repeat(10) { same(c, endingWords[random.nextInt(endingWords.size)]) }
            // Every (context, ending) of the contexts judged by their own pairs, and a few others.
            heap.byWord.forEach { key, _ -> same((key ushr 32).toInt(), endingWord.getValue(key.toInt())) }
            for (c in heap.wordTotals.indices) if (heap.wordTotals[c] > 0) repeat(10) { same(c, endingWords[random.nextInt(endingWords.size)]) }
            // Words the dictionary may lack, by their letters.
            for (w in listOf("", "a", "zz", "qqqzz", lexicon.word(0) + "ов", lexicon.word(5) + "ים", "😀x")) {
                for (c in listOf(0, 1, 100, lexicon.size)) {
                    assertEquals("$lang '$w' after $c", text.endingLogRatio(c, w).toRawBits(), mapped.endingLogRatio(c, w).toRawBits())
                }
            }
            println("$lang: $checked ending ratios, all equal")
        }
    }

    @Test
    fun `small pairs come back whole, large counts, a pair given twice and the sentence start included`() {
        val lexicon = Lexicon.load((0 until 60).joinToString("") { "w$it\t${1000 - it}\n" }.reader().buffered())
        val pairsText = (0 until 50).joinToString("") { "w$it w${it + 1}\t${it % 5 + 1}\n" } +
            "w0 w2\t70000\nw1 w3\t300\nw2 w4\t2000000000\nw5 w6\t7\n<s> w0\t90\n<s> w7\t2\n"
        val text = BigramModel.load(pairsText.reader().buffered(), lexicon)
        val bytes = LexiconFile.write(lexicon, emptySet(), text)
        val mapped = BigramModel.compiled(LexiconFile.open(ByteBuffer.wrap(bytes), emptySet()))
        assertNotNull(mapped)
        mapped!!
        for (c in 0..lexicon.size) {
            assertEquals("total $c", text.pairs.total(c), mapped.pairs.total(c))
            assertEquals("types $c", text.pairs.types(c), mapped.pairs.types(c))
            for (id in 0 until lexicon.size) {
                assertEquals("$c $id", text.pairs.count(c, id), mapped.pairs.count(c, id))
                assertEquals("$c $id", text.formLogProb(c, id).toRawBits(), mapped.formLogProb(c, id).toRawBits())
            }
        }
        assertEquals(70000, mapped.pairs.count(lexicon.idOf("w0"), lexicon.idOf("w2")))
        assertEquals(2_000_000_000, mapped.pairs.count(lexicon.idOf("w2"), lexicon.idOf("w4")))
        // Given twice: summed, and counted as two words after w5, as the text counts it.
        assertEquals(1 + 7, mapped.pairs.count(lexicon.idOf("w5"), lexicon.idOf("w6")))
        assertEquals(2, mapped.pairs.types(lexicon.idOf("w5")))
        assertTrue(entries(text.pairs.map) == entries(mapped.pairs.map))
        for (share in listOf(0.0, 1e-5, 0.01)) assertEquals(text.frequentPairs(share), mapped.frequentPairs(share))
        assertFalse(mapped.hasPair(lexicon.size, lexicon.idOf("w1")))
        assertTrue(mapped.hasPair(lexicon.size, lexicon.idOf("w7")))
    }

    @Test
    fun `a file without pairs gives none, and the text is read`() {
        val lexicon = Lexicon.load("the\t100\ncat\t50\n".reader().buffered())
        val read = LexiconFile.open(ByteBuffer.wrap(LexiconFile.write(lexicon, emptySet())), emptySet())
        assertNull(BigramModel.compiled(read))
        assertNull(BigramModel.compiled(lexicon))
    }

    /** A damaged copy reads wrong counts, but never throws or loops while the user types. */
    @Test(timeout = 10_000)
    fun `a damaged pair table reads as other counts, never throws or loops`() {
        val lexicon = Lexicon.load("the\t100\ncat\t50\ndog\t45\nsat\t40\non\t30\n".reader().buffered())
        val text = BigramModel.load("the cat\t7\nthe dog\t3\ncat sat\t2\ndog on\t1\n".reader().buffered(), lexicon)
        val bytes = LexiconFile.write(lexicon, emptySet(), text)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun section(s: LexiconFile.Section) = b.getInt(LexiconFile.TABLE_AT + 8 * s.ordinal)
        fun size(s: LexiconFile.Section) = b.getInt(LexiconFile.TABLE_AT + 8 * s.ordinal + 4)
        // Every slot taken: a key that is not there would be looked for round and round.
        for (k in 0 until size(LexiconFile.Section.PAIR_USED) / 8) b.putLong(section(LexiconFile.Section.PAIR_USED) + 8 * k, -1L)
        for (k in 0 until size(LexiconFile.Section.BY_CLASS_USED) / 8) b.putLong(section(LexiconFile.Section.BY_CLASS_USED) + 8 * k, -1L)
        b.putInt(section(LexiconFile.Section.ENDING_OF_WORD), 1_000_000)
        b.putInt(section(LexiconFile.Section.CLASS_OF_CONTEXT) + 4, -7)
        b.putInt(section(LexiconFile.Section.ENDING_KEY_STARTS) + 4, 1_000_000)
        val damaged = BigramModel.compiled(LexiconFile.open(ByteBuffer.wrap(bytes), emptySet(), checkBody = false))!!
        for (c in 0..lexicon.size) for (id in 0 until lexicon.size) {
            damaged.logProb(c, id)
            damaged.formLogProb(c, id)
            damaged.unseenLogWeight(c)
        }
        assertEquals(0, damaged.pairs.count(lexicon.size, 0)) // no "<s> the": looked for up to the longest probe, then given up
        damaged.frequentPairs(0.01)
        damaged.endingLogRatio(0, "xyzat")
        damaged.pairs.total(-1)
        damaged.pairs.types(1_000_000)
    }

    /** Even with every slot marked used, a lookup stops after the longest probe the map itself needed. */
    @Test
    fun `a lookup in a damaged table visits no more slots than the map needed`() {
        val lexicon = Lexicon.load((0 until 60).joinToString("") { "w$it\t${1000 - it}\n" }.reader().buffered())
        val text = BigramModel.load((0 until 59).joinToString("") { "w$it w${it + 1}\t${it + 1}\n" }.reader().buffered(), lexicon)
        val heap = text.pairs.map as LongIntMap
        val bytes = LexiconFile.write(lexicon, emptySet(), text)
        val longest = heap.longestProbe()
        assertTrue("longest probe $longest of ${heap.capacity} slots", longest in 1 until heap.capacity)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val used = b.getInt(LexiconFile.TABLE_AT + 8 * LexiconFile.Section.PAIR_USED.ordinal)
        val usedBytes = b.getInt(LexiconFile.TABLE_AT + 8 * LexiconFile.Section.PAIR_USED.ordinal + 4)
        for (k in 0 until usedBytes / 8) b.putLong(used + 8 * k, -1L)
        val damaged = BigramModel.compiled(LexiconFile.open(ByteBuffer.wrap(bytes), emptySet(), checkBody = false))!!
        val map = damaged.pairs.map as MappedLongIntMap
        val keys = (0..lexicon.size).flatMap { c -> (0 until lexicon.size).map { id -> BigramModel.key(c, id) } }
        // Every key there is still found where it was, and no lookup goes past the longest probe.
        heap.forEach { key, count -> assertEquals(count, map[key]) }
        assertEquals(longest, keys.maxOf { map.probes(it) })
    }

    /** A damaged key whose ids are not the dictionary's is left out of the frequent pairs, so the corrector is built. */
    @Test
    fun `a damaged pair key is skipped and the corrector is still built`() {
        val lexicon = Lexicon.load("the\t100\ncat\t50\ndog\t45\nsat\t40\non\t30\n".reader().buffered())
        val text = BigramModel.load("the cat\t7\nthe dog\t3\ncat sat\t2\ndog on\t1\n".reader().buffered(), lexicon)
        val heap = text.pairs.map as LongIntMap
        val bytes = LexiconFile.write(lexicon, emptySet(), text)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val keys = b.getInt(LexiconFile.TABLE_AT + 8 * LexiconFile.Section.PAIR_KEYS.ordinal)
        val slots = (0 until heap.capacity).filter { heap.isUsed(it) }
        b.putLong(keys + 8 * slots[0], BigramModel.key(3, 9_999_999))
        b.putLong(keys + 8 * slots[1], BigramModel.key(-5, 1))
        val damaged = BigramModel.compiled(LexiconFile.open(ByteBuffer.wrap(bytes), emptySet(), checkBody = false))!!
        val frequent = damaged.frequentPairs(0.0)
        assertEquals(slots.size - 2, frequent.size)
        assertTrue(frequent.all { (a, b, _) -> a in 0 until lexicon.size && b in 0 until lexicon.size })
        corrector("en", lexicon, damaged)
    }

    /** Every entry of [map] in the order it walks them. */
    private fun entries(map: LongIntTable): List<Pair<Long, Int>> = ArrayList<Pair<Long, Int>>().also { out -> map.forEach { k, v -> out += k to v } }
    private fun corrector(lang: String, lexicon: Lexicon, bigrams: BigramModel): Corrector {
        val misspellings = TestData.misspellings(lang)
        return Languages.buildCorrector(
            TestData.source(lang).rules, lexicon, TestData.letterRows(lang), TestData.shiftKey(lang),
            charModel = Languages.charModel(lexicon, misspellings),
            bigrams = bigrams,
            misspellings = misspellings,
        )
    }

    private companion object {
        val LANGUAGES = listOf("ru", "en", "he")
        const val SEED = 6872L
    }
}
