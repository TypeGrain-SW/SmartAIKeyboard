package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Real words the cleaning of the word lists had taken for typos ("washer", "прядке", #788), read by hand in
 * tools/dict_kept: each is in the list with its own count, so a new cleaning cannot drop them unseen.
 */
class KeptWordsTest {
    private fun kept(lang: String): Map<String, Int> = File(TestData.moduleDir, "../tools/dict_kept/$lang.txt")
        .readLines(Charsets.UTF_8).map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
        .associate { it.substringBefore('\t') to it.substringAfter('\t').toInt() }

    @Test
    fun `every kept word is a counted word of its list, with its own count`() {
        for (lang in LANGUAGES) {
            val counted = File(TestData.moduleDir, "src/main/assets/dict/$lang.txt").useLines(Charsets.UTF_8) { lines ->
                lines.takeWhile { !it.startsWith("#") }.associate { it.substringBefore('\t') to it.substringAfter('\t').toInt() }
            }
            val words = kept(lang)
            assertTrue("$lang: no words", words.isNotEmpty())
            assertEquals("$lang: run tools/dict_kept/keep_words.py $lang --write", words, words.mapValues { counted[it.key] })
        }
    }

    @Test
    fun `every kept word is known and stays as typed`() {
        for (lang in LANGUAGES) {
            val corrector = TestData.corrector(lang)
            val words = kept(lang).keys
            assertEquals(lang, emptyList<String>(), words.filterNot(corrector::isKnown))
            assertEquals(lang, emptyList<String>(), words.filter { corrector.correct(it).autoCorrection != null })
        }
    }

    private companion object {
        val LANGUAGES = listOf("en", "ru")
    }
}
