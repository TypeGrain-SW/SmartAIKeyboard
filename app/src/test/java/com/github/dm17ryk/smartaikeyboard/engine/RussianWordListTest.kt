package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Russian word list by the lists read by hand in tools/dict_paradigms: misspelt and garbled words are out
 * (drop, #1016), no word has a letter pair Russian spelling does not have but for real names (letter_pairs,
 * #1016), and words the list had only with "е" are there with their "ё" too (yo, #1017).
 */
class RussianWordListTest {
    private val ru = TestData.corrector("ru")
    private val lexicon = TestData.lexicon("ru")

    /** The lines of tools/dict_paradigms/[name]/ru.txt without their comments. */
    private fun read(name: String): List<String> = File(TestData.moduleDir, "../tools/dict_paradigms/$name/ru.txt")
        .readLines(Charsets.UTF_8).map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

    @Test
    fun `only real names have a letter pair Russian spelling does not have`() {
        val lines = read("letter_pairs").map { it.split('\t') }
        val pairs = lines.filter { it[0] == "pair" }.map { it[1] }
        val names = lines.filter { it[0] == "name" }.map { it[1] }
        assertEquals(listOf("жы", "шы", "чя", "щя", "чю", "щю"), pairs)
        // The known misspellings are in the file too, and the build takes them out.
        val misspelled = TestData.misspellings("ru").words
        val words = TestData.source("ru").open(LanguageEntry.WORDS)!!.useLines { all ->
            all.filterNot { it.startsWith("#") }.map { it.substringBefore('\t') }.filter { word -> word !in misspelled && pairs.any { it in word } }.toList()
        }
        assertEquals(names.sorted(), words.sorted())
        for (name in names) {
            assertTrue(name, ru.isKnown(name))
            assertNull(name, ru.correct(name).autoCorrection)
        }
    }

    @Test
    fun `the dropped words are not in the list`() {
        val drop = read("drop")
        assertTrue("${drop.size}", drop.size > 900)
        assertEquals(emptyList<String>(), drop.filter { lexicon.contains(it) })
        // Names and words the same search met stay.
        for (word in listOf("декс", "кхан", "люлю", "сэмюэль", "яэль", "хемингуэя")) assertTrue(word, lexicon.contains(word))
    }

    @Test
    fun `a misspelt word that was in the list is put right`() {
        for (previous in listOf(null, BigramModel.START, "ты")) {
            assertEquals("$previous", "делаешь", ru.correct("делаешы", previous).autoCorrection)
            assertEquals("$previous", "это", ru.correct("ёто", previous).autoCorrection)
        }
    }

    @Test
    fun `a word with its yo is known and stays as typed`() {
        val yo = read("yo").map { it.substringBefore('\t') }
        assertEquals(yo.size, yo.toSet().size)
        assertEquals(emptyList<String>(), yo.filterNot { lexicon.contains(it) && lexicon.contains(it.replace('ё', 'е')) })
        assertEquals(emptyList<String>(), yo.filter { ru.correct(it).autoCorrection != null })
    }

    @Test
    fun `chyorno stays after na`() {
        assertTrue(ru.isKnown("чёрно"))
        for (previous in listOf(null, BigramModel.START, "на", "в", "было")) assertNull("$previous", ru.correct("чёрно", previous).autoCorrection)
        assertFalse(ru.correct("черно", "на").autoCorrection == "чёрном")
    }
}
