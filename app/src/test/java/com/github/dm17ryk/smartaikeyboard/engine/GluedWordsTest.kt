package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Words glued by a lost space in the subtitles the lists are made from: "aboutyou", "aboutthe" (#931), "воттак",
 * "אנילא" (#954). tools/dict_glued takes them out by two lists read by hand, drop/<lang>.txt and keep/<lang>.txt.
 */
class GluedWordsTest {
    private val en = TestData.corrector("en")

    private fun read(name: String, lang: String = "en"): List<String> = File(TestData.moduleDir, "../tools/dict_glued/$name/$lang.txt")
        .readLines(Charsets.UTF_8).map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

    @Test
    fun `the dropped words are not in the list and the kept ones are`() {
        for ((lang, count) in listOf("en" to 847, "ru" to 17, "he" to 10)) {
            val lexicon = TestData.lexicon(lang)
            val drop = read("drop", lang)
            assertEquals(lang, count, drop.size)
            assertEquals("$lang: still in the list", emptyList<String>(), drop.filter { lexicon.contains(it) })
            val corrected = TestData.misspellings(lang).words
            val gone = read("keep", lang).filter { !lexicon.contains(it) && it !in corrected }
            assertEquals("$lang: gone from the list", emptyList<String>(), gone)
        }
    }

    @Test
    fun `a lost space between two common words is put back`() {
        val glued = listOf("about the", "about you", "over the", "after the", "under the", "with the", "when you", "like you")
        for (pair in glued) for (previous in listOf(null, BigramModel.START)) {
            assertEquals(pair, en.correct(pair.replace(" ", ""), previous).autoCorrection)
        }
    }

    @Test
    fun `a lost space is put back in Russian and Hebrew too`() {
        val ru = TestData.corrector("ru")
        for (pair in listOf("вот так", "вот тебе", "вот ты", "как ты", "как дела", "почему ты", "не были", "будет так")) {
            for (previous in listOf(null, BigramModel.START)) {
                assertEquals(pair, ru.correct(pair.replace(" ", ""), previous).autoCorrection)
            }
        }
        val he = TestData.corrector("he")
        for (pair in listOf("אני לא", "אבל אני", "אחר כך", "אז מה", "מי זה")) {
            assertEquals(pair, he.correct(pair.replace(" ", ""), BigramModel.START).autoCorrection)
        }
    }

    @Test
    fun `real Russian and Hebrew words that read as two stay as typed`() {
        val words = mapOf(
            "ru" to listOf("такты", "задень", "туже", "незнаком", "неуверен", "пошлина", "загород"),
            "he" to listOf("הואשם", "שלאבא", "לאשמים", "לאחזר", "מהשם"),
        )
        for ((lang, own) in words) {
            val c = TestData.corrector(lang)
            for (word in own) {
                assertTrue(word, c.isKnown(word))
                assertNull(word, c.correct(word).autoCorrection)
            }
        }
    }

    @Test
    fun `the strip of a common word does not offer it glued to another`() {
        for (word in listOf("about", "over", "after", "under", "with", "when")) {
            val dropped = read("drop").toSet()
            assertEquals(word, emptyList<String>(), en.correct(word).suggestions.map { it.text }.filter { it in dropped })
        }
    }

    @Test
    fun `real words that read as two stay as typed`() {
        for (word in listOf("into", "cannot", "another", "however", "herewith", "therein", "notable", "thankyou", "backdoor")) {
            assertTrue(word, en.isKnown(word))
            assertNull(word, en.correct(word).autoCorrection)
        }
        assertFalse(en.isKnown("aboutthe"))
    }
}
