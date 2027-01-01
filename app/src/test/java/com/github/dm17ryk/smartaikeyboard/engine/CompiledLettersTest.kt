package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The letter model compiled into the word list's file (#644 stage 3) against the one trained on the words at every load,
 * as before it: the same maps, the same probabilities to the last bit and the same corrections.
 */
class CompiledLettersTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `the letter model in the file is the one the words give, in every bundled language`() {
        for (lang in LANGUAGES) {
            val trained = trained(TestData.textLexicon(lang), TestData.misspellings(lang))
            val compiled = CharModel.compiled(TestData.lexicon(lang))
            assertNotNull(lang, compiled)
            same(lang, trained, compiled!!, TestData.lexicon(lang), CorrectorFootprintTest.evalCases(lang, 2000, SEED).map { it.typed })
            // What the app takes is the compiled one: a model trained again would hold maps of the heap.
            assertTrue(lang, Languages.charModel(TestData.lexicon(lang), TestData.misspellings(lang)).tables().all { it is MappedLongIntMap })
        }
    }

    @Test
    fun `the corrections are the same with the compiled model`() {
        for (lang in LANGUAGES) {
            val before = corrector(lang, trained(TestData.lexicon(lang), TestData.misspellings(lang)))
            val after = corrector(lang, CharModel.compiled(TestData.lexicon(lang))!!)
            for (c in CorrectorFootprintTest.evalCases(lang, 400, SEED + 1)) {
                assertEquals("$lang ${c.previous} ${c.typed}", before.correct(c.typed, c.previous).toString(), after.correct(c.typed, c.previous).toString())
            }
        }
    }

    /** A pack is compiled on the phone in two steps: the words with the model, then the pairs over that file. */
    @Test
    fun `a list compiled on the phone has the model of its words`() {
        val words = "ışık\t50\nistanbul\t40\nkedi\t9\nkedı\t8\nev\t7\n#generated\nevler\t1\n"
        comparePack({ words.reader().buffered() }, { "ışık ev\t5\nkedi ev\t2\n".reader().buffered() }, setOf("kedı", "none"), Casing.of("tr"), "pack")
        comparePack({ words.reader().buffered() }, null, emptySet(), Casing.of("tr"), "pack without pairs")
        comparePack({ "no list\n".reader().buffered() }, null, emptySet(), Casing.PLAIN, "empty")
    }

    /** With TYPEGRAIN_PACK, the zip of a published language pack: its words and pairs, as the phone compiles them. */
    @Test
    fun `a downloaded pack has the model of its words (opt in)`() {
        val path = System.getenv("TYPEGRAIN_PACK")
        assumeTrue("set TYPEGRAIN_PACK to a language pack's zip", path != null)
        ZipFile(path).use { zip ->
            fun open(name: String): (() -> BufferedReader)? = zip.getEntry(name)?.let { e -> { zip.getInputStream(e).bufferedReader() } }
            val lang = Regex("\"id\"\\s*:\\s*\"(\\w+)\"").find(open("manifest.json")!!().use { it.readText() })!!.groupValues[1]
            val casing = Casing.of(lang)
            val exclude = open("misspell.tsv")?.let { text -> text().use { Misspellings.load(it, casing) }.leftOut } ?: emptySet()
            val size = comparePack(open("words.tsv")!!, open("bigrams.tsv"), exclude, casing, lang)
            assertTrue("$lang: $size words", size > 1000)
            println("$lang: $size words, the letter models are equal")
        }
    }

    @Test
    fun `without the file, or with other words left out, the model is trained on the words`() {
        val text = "the\t100\ncat\t50\nteh\t3\n"
        val lexicon = Lexicon.load(text.reader().buffered(), setOf("teh"))
        assertNull(CharModel.compiled(lexicon))
        val mapped = LexiconFile.open(ByteBuffer.wrap(LexiconFile.write(lexicon, setOf("teh"))), setOf("teh"))
        // The file's model learned from "teh"; asked without that misspelling, the words alone count, as before.
        same("without teh", CharModel.train(listOf("the", "cat")), Languages.charModel(mapped), mapped, listOf("teh", "tha"))
    }

    /** The checks let such a file through only if it is damaged after them: it gives other numbers, and nothing else. */
    @Test
    fun `a damaged letter table never throws or loops`() {
        val lexicon = Lexicon.load("the\t100\ncat\t50\ndog\t45\nsat\t40\non\t30\n".reader().buffered())
        val good = LexiconFile.write(lexicon, emptySet())
        for (value in listOf(-1L, Long.MIN_VALUE, 0L, 0x7FFFFFFF7FFFFFFFL)) {
            val bytes = good.copyOf()
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            for (section in LexiconFile.Section.entries) {
                if (section.table !in LexiconFile.LETTER_TABLES) continue
                val at = b.getInt(LexiconFile.TABLE_AT + 8 * section.ordinal)
                val size = b.getInt(LexiconFile.TABLE_AT + 8 * section.ordinal + 4)
                for (k in 0 until size / 8) b.putLong(at + 8 * k, value)
            }
            val damaged = CharModel.compiled(LexiconFile.open(ByteBuffer.wrap(bytes), emptySet(), checkBody = false))!!
            for (word in listOf("", "the", "xyz", "עברית", "😀")) damaged.logProb(word)
        }
    }

    /** Compares the model of a list compiled as [LexiconFile.compile] does on the phone with that of its text; the number of its words. */
    private fun comparePack(words: () -> BufferedReader, pairs: (() -> BufferedReader)?, exclude: Set<String>, casing: Casing, name: String): Int {
        val file = File(temp.newFolder(), "words.lex")
        LexiconFile.compile(words, pairs, exclude, File(file.path + ".part"), file, casing)
        // Read, not mapped: Windows deletes no mapped file.
        val lexicon = LexiconFile.open(ByteBuffer.wrap(file.readBytes()), exclude)
        val text = words().use { Lexicon.load(it, exclude, casing) }
        same(name, CharModel.train((text.countedWordSequence() + exclude.asSequence().filter { it in text.leftOut }).asIterable()),
            CharModel.compiled(lexicon)!!, lexicon, emptyList())
        return lexicon.size
    }

    /** The model as every load made it before stage 3. */
    private fun trained(lexicon: Lexicon, misspellings: Misspellings): CharModel =
        CharModel.train((lexicon.countedWordSequence() + misspellings.leftOut.asSequence().filter { it in lexicon.leftOut }).asIterable())

    private fun same(name: String, want: CharModel, got: CharModel, lexicon: Lexicon, typed: List<String>) {
        assertEquals("$name letters", want.alphabetSize, got.alphabetSize)
        for ((k, tables) in want.tables().zip(got.tables()).withIndex()) assertEquals("$name table $k", entries(tables.first), entries(tables.second))
        assertEquals(want.tables().size, got.tables().size)
        for (w in (0 until lexicon.size).asSequence().map(lexicon::word) + typed + listOf("", "qqqq", "😀", "\u0000\u0000", "жzא")) {
            assertEquals("$name $w", want.logProb(w).toRawBits(), got.logProb(w).toRawBits())
        }
    }

    private fun entries(map: LongIntTable): Map<Long, Int> = HashMap<Long, Int>().also { out -> map.forEach { k, v -> out[k] = v } }

    private fun corrector(lang: String, letters: CharModel) = Languages.buildCorrector(
        TestData.source(lang).rules, TestData.lexicon(lang), TestData.letterRows(lang), TestData.shiftKey(lang),
        charModel = letters, bigrams = TestData.bigrams(lang), misspellings = TestData.misspellings(lang), spellingSlips = TestData.spellingSlips(lang),
    )

    private companion object {
        val LANGUAGES = listOf("en", "ru", "he")
        const val SEED = 6443
    }
}
