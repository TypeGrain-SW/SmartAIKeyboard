package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The rude word lists (#907): how a list is read, and that the shipped ones are well formed. */
class RudeWordsTest {

    // Made-up entries: the real words stay in the asset files.
    private fun list(vararg lines: String, prefixes: List<String> = emptyList()) =
        RudeWords.load(lines.joinToString("\n").reader(), prefixes)

    @Test
    fun `a word matches in any case and only whole, a stem with any ending`() {
        val rude = list("# a comment", "", "zorb", "quix*")
        listOf("zorb", "Zorb", "ZORB", "quix", "quixes", "Quixing").forEach { assertTrue(it, it in rude) }
        listOf("zorbs", "azorb", "qui", "aquix", "").forEach { assertFalse(it, it in rude) }
    }

    @Test
    fun `an exception wins over a stem`() {
        val rude = list("quix*", "!quixote", "!quixotic*")
        listOf("quixote", "Quixote", "quixotically").forEach { assertFalse(it, it in rude) }
        assertTrue("quixotes" in rude)
    }

    @Test
    fun `yo is ye`() {
        val rude = list("клён*")
        assertTrue("кленом" in rude)
        assertTrue("Клёны" in rude)
    }

    @Test
    fun `an attached prefix is looked past, but not down to a letter or two`() {
        val rude = list("בלבל", "קט", prefixes = listOf("ה", "וה"))
        listOf("בלבל", "הבלבל", "והבלבל").forEach { assertTrue(it, it in rude) }
        assertFalse("הקט" in rude)
    }

    @Test
    fun `a text gives its rude words, those inside a compound too`() {
        val rude = list("zorb", "quix*", "!quix-fern*")
        assertEquals(listOf("zorb"), rude.rudeIn("Zorb"))
        assertEquals(listOf("zorb"), rude.rudeIn("the zorb"))
        assertEquals(listOf("zorb"), rude.rudeIn("kiss-zorb"))
        assertEquals(emptyList<String>(), rude.rudeIn("quix-ferny"))
        assertEquals(emptyList<String>(), rude.rudeIn("the fern"))
        assertEquals(emptyList<String>(), rude.rudeIn(""))
    }

    @Test
    fun `an empty list has nothing`() {
        assertTrue(RudeWords.EMPTY.isEmpty)
        assertFalse("zorb" in RudeWords.EMPTY)
        assertTrue(list("# only a comment").isEmpty)
    }

    @Test
    fun `every shipped language has a list, each entry once and in lower case`() {
        for (lang in TestData.shippedLanguages) {
            assertFalse(lang, TestData.rudeWords(lang).isEmpty)
            val entries = File(TestData.assetsDir, "rude/$lang.txt").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
            assertEquals("$lang: an entry twice", entries.size, entries.toSet().size)
            entries.forEachIndexed { i, e ->
                assertTrue("$lang: entry $i", Regex("""!?[\p{Ll}\p{Lo}'"\- ]+\*?""").matches(e))
            }
        }
    }

    @Test
    fun `no phrase or emoji word the keyboard ships is rude`() {
        for (lang in TestData.shippedLanguages) {
            val rude = TestData.rudeWords(lang)
            for (folder in listOf("phrases", "emoji")) {
                File(TestData.assetsDir, "$folder/$lang.txt").readLines().filter { !it.startsWith("#") }.forEachIndexed { i, line ->
                    val words = Regex("""[\p{L}\p{M}'-]+""").findAll(line).map { it.value }.filter { it in rude }.toList()
                    assertTrue("$folder/$lang.txt line $i", words.isEmpty())
                }
            }
        }
    }
}
