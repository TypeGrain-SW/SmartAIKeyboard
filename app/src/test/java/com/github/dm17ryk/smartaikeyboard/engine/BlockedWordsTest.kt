package com.github.dm17ryk.smartaikeyboard.engine

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a Never suggest word (#45) matches: whole, in any case, the same in every language. */
class BlockedWordsTest {

    private val list = BlockedWords.of(listOf("Damn", "блин", "כאילו", "ΛΟΓΟΣ", "café"))

    @Test
    fun `a word matches in any case`() {
        listOf("damn", "Damn", "DAMN", "dAmN").forEach { assertTrue(it, it in list) }
        listOf("блин", "Блин", "БЛИН").forEach { assertTrue(it, it in list) }
        assertTrue("Hebrew has no case: it matches as written", "כאילו" in list)
    }

    @Test
    fun `only the whole word matches`() {
        listOf("dam", "damned", "блинчик", "אילו", "").forEach { assertFalse(it, it in list) }
    }

    @Test
    fun `the case is folded the same whatever the phone's language`() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"))
            // In Turkish "I".lowercase() is a dotless ı: the list must not depend on that.
            val turkish = BlockedWords.of(listOf("IDIOT"))
            assertTrue("idiot" in turkish)
            assertTrue("IDIOT" in turkish)
            assertTrue("Idiot" in turkish)
            assertTrue("I folds to a plain i, not a dotless ı",BlockedWords.key("I") == "i")
        } finally {
            Locale.setDefault(saved)
        }
    }

    @Test
    fun `greek final sigma and composed accents compare as one`() {
        assertTrue("λογος" in list)
        assertTrue("λογοσ" in list)
        assertTrue("café" in list) // e + combining acute
        assertTrue("CAFÉ" in list)
    }

    @Test
    fun `hits finds a word of the list in a suggestion`() {
        assertTrue(list.hits("damn"))
        assertTrue(list.hits("Damn!"))
        assertTrue(list.hits("ok,damn"))
        assertTrue("one word of a two-word suggestion", list.hits("ну блин"))
        assertTrue(list.hits("„כאילו”"))
        assertFalse(list.hits("damned"))
        assertFalse(list.hits("hello world"))
        // A word with a hyphen or an apostrophe is one word.
        assertFalse(BlockedWords.of(listOf("то")).hits("кто-то"))
        assertFalse(BlockedWords.of(listOf("t")).hits("can't"))
        assertTrue(BlockedWords.of(listOf("кто-то")).hits("кто-то"))
    }

    @Test
    fun `mask hides the words and keeps the shape of the text`() {
        assertEquals("oh ****, it's ****", list.mask("oh damn, it's БЛИН"))
        assertEquals("nothing here", list.mask("nothing here"))
        assertEquals("text", BlockedWords.EMPTY.mask("text"))
    }

    @Test
    fun `only one word can be on the list`() {
        listOf("word", "Слово", "מילה", "e-mail", "don't", "42").forEach { assertTrue(it, BlockedWords.isValid(it)) }
        listOf("", "   ", "two words", "!!!", "a\tb", "x".repeat(BlockedWords.MAX_WORD_LENGTH + 1)).forEach {
            assertFalse(it, BlockedWords.isValid(it))
        }
        assertEquals("invalid words are left out", 1, BlockedWords.of(listOf("ok", "two words", "")).size)
    }

    @Test
    fun `an empty list matches nothing and the words never show in its text`() {
        assertTrue(BlockedWords.of(emptyList()).isEmpty)
        assertFalse("damn" in BlockedWords.EMPTY)
        assertFalse(BlockedWords.EMPTY.hits("damn"))
        assertFalse(list.toString().contains("amn"))
        assertEquals(BlockedWords.of(listOf("a", "B")), BlockedWords.of(listOf("b", "A")))
    }
}
