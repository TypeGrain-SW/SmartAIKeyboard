package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * English contractions typed without their apostrophe (#921, assets/misspell/en.txt): "dont" is always "don't"; "were" and the
 * others that are words of their own change only after a word that asks for the contraction.
 */
class ContractionsTest {
    private val en = TestData.corrector("en")
    private val table = TestData.misspellings("en")
    private val always = table.words.filter { '\'' in table.fixOf(it)!! && '-' !in it }

    private fun typed(word: String, previous: String?) = en.correct(word, previous).autoCorrection

    @Test
    fun `a contraction that is no word of its own always gets its apostrophe`() {
        assertTrue("${always.size}", always.size >= 45)
        for (word in always) {
            val right = table.written(table.fixOf(word)!!)
            assertEquals("only the apostrophe is put in", word, right.lowercase().replace("'", ""))
            for (previous in listOf(null, BigramModel.START, "usually", "tom", "and", "that")) {
                assertEquals("$word after $previous", right, typed(word, previous))
            }
            assertEquals(right.replaceFirstChar { it.uppercaseChar() }, typed(word.replaceFirstChar { it.uppercaseChar() }, BigramModel.START))
            assertEquals(right.uppercase(), typed(word.uppercase(), "and"))
            assertFalse(word, en.isKnown(word))
        }
    }

    @Test
    fun `the contractions of I are written with their capital`() {
        assertEquals("I'm", typed("im", "usually"))
        assertEquals("I'm", en.correct("im", "usually").suggestions.first().text)
        assertEquals("I've", typed("ive", "and"))
        assertEquals("I'll", typed("ill", "think"))
        assertEquals("I'd", typed("Id", BigramModel.START))
    }

    @Test
    fun `a word of its own becomes a contraction after a word that asks for it`() {
        for ((previous, word, right) in listOf(
            Triple("think", "were", "we're"), Triple("hope", "well", "we'll"), Triple("think", "shell", "she'll"),
            Triple("wish", "wed", "we'd"), Triple(BigramModel.START, "its", "it's"), Triple("I", "cant", "can't"),
            Triple("it", "wont", "won't"), Triple(BigramModel.START, "lets", "let's"),
        )) assertEquals("$previous $word", right, typed(word, previous))
    }

    @Test
    fun `a word of its own stays where the word before does not ask for a contraction`() {
        for ((previous, word) in listOf(
            "we" to "were", "they" to "were", "you" to "were", BigramModel.START to "were", "very" to "well", "as" to "well",
            BigramModel.START to "well", "is" to "ill", "was" to "ill", "the" to "shell", "a" to "shell", "were" to "wed", "your" to "id",
            "the" to "id", "if" to "id", "of" to "its", "in" to "its", "and" to "its", "the" to "cant", "his" to "wont", "is" to "wont", "he" to "lets",
        )) {
            assertNull("$previous $word", typed(word, previous))
            assertTrue(word, en.isKnown(word))
        }
        for (word in listOf("were", "well", "ill", "shell", "wed", "id", "its", "cant", "wont", "lets")) assertNull(word, typed(word, null))
    }

    @Test
    fun `a word typed in capitals is not a contraction by the word before`() {
        assertNull(typed("ID", "know"))
        assertNull(typed("ID", BigramModel.START))
    }

    @Test
    fun `a contraction the user kept as typed stays`() {
        val kept = TestData.corrector("en")
        for (word in listOf("im", "its")) assertTrue(word, kept.addUserWord(word, WordSource.HAND))
        assertNull(kept.correct("im", "usually").autoCorrection)
        assertNull(kept.correct("its", BigramModel.START).autoCorrection)
    }
}
