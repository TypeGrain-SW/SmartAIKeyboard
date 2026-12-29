package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * English words glued by a lost space in the subtitles the list is made from (#931): "aboutyou", "aboutthe".
 * tools/dict_glued takes them out by two lists read by hand, drop/en.txt and keep/en.txt.
 */
class GluedWordsTest {
    private val en = TestData.corrector("en")
    private val lexicon = TestData.lexicon("en")

    private fun read(name: String): List<String> = File(TestData.moduleDir, "../tools/dict_glued/$name/en.txt")
        .readLines(Charsets.UTF_8).map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

    @Test
    fun `the dropped words are not in the list and the kept ones are`() {
        val drop = read("drop")
        assertTrue("${drop.size} words", drop.size > 800)
        assertEquals("still in the list", emptyList<String>(), drop.filter { lexicon.contains(it) })
        val corrected = TestData.misspellings("en").words
        assertEquals("gone from the list", emptyList<String>(), read("keep").filter { !lexicon.contains(it) && it !in corrected })
    }

    @Test
    fun `a lost space between two common words is put back`() {
        val glued = listOf("about the", "about you", "over the", "after the", "under the", "with the", "when you", "like you")
        for (pair in glued) for (previous in listOf(null, BigramModel.START)) {
            assertEquals(pair, en.correct(pair.replace(" ", ""), previous).autoCorrection)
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
