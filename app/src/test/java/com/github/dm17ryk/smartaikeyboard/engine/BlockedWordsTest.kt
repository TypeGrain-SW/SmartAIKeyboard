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
    fun `mask looks inside compounds, hits does not`() {
        listOf("damn-it" to "****-it", "damn_it" to "****_it", "damn'd" to "****'d", "damn’d" to "****’d", "кто-блин" to "кто-****")
            .forEach { (text, masked) -> assertEquals(text, masked, list.mask(text)) }
        assertEquals("Hebrew's maqaf joins a compound too", "****־*****", list.mask("damn־כאילו"))
        assertFalse("one word for the strip: a compound is not the word", list.hits("damn-it"))
    }

    @Test
    fun `mask with prefixes hides the start of a word of the list too`() {
        assertEquals("*** dog ****", list.mask("dam dog damn", prefixes = true))
        assertEquals("dam dog ****", list.mask("dam dog damn"))
        assertEquals("a dog", list.mask("a dog", prefixes = true))
        assertEquals("one letter is left", "d ** ******", list.mask("d da damned", prefixes = true))
    }

    @Test
    fun `a very long token is looked at as a short one is`() {
        val tail = "x".repeat(20_000)
        assertTrue("it begins with a word of the list", list.beginsWithWord("damn$tail"))
        assertFalse(list.beginsWithWord("dam$tail"))
        assertFalse("longer than any word of the list: no start of one", list.startsWord("dam$tail"))
        assertEquals("*".repeat(4 + tail.length), list.mask("damn$tail", prefixes = true))
        assertEquals("dam$tail", list.mask("dam$tail", prefixes = true))
        assertEquals("ok ${"*".repeat(4 + tail.length)}", list.mask("ok damn$tail", prefixes = true))
    }

    @Test
    fun `startsWord sees the word being typed on its way to one of the list`() {
        listOf("d", "Da", "DAM", "damn", "бли", "כא").forEach { assertTrue(it, list.startsWord(it)) }
        listOf("", "x", "damns", "dmn", "!").forEach { assertFalse(it, list.startsWord(it)) }
        assertFalse(BlockedWords.EMPTY.startsWord("d"))
    }

    @Test
    fun `beginsWithWord sees a completion of a word of the list`() {
        listOf("damn", "Damned", "DAMNATION", "блинчик").forEach { assertTrue(it, list.beginsWithWord(it)) }
        listOf("", "dam", "dame", "adamn").forEach { assertFalse(it, list.beginsWithWord(it)) }
        assertFalse(BlockedWords.EMPTY.beginsWithWord("damned"))
    }

    @Test
    fun `the punctuation around a word is not part of it`() {
        assertEquals("damn", BlockedWords.key("damn!"))
        assertEquals("damn", BlockedWords.key("«Damn»"))
        assertEquals("кто-то", BlockedWords.key("(кто-то)"))
        val saved = BlockedWords.of(listOf("damn!"))
        assertTrue("saved with its punctuation, it still matches the word", "damn" in saved)
        assertTrue(saved.hits("damn"))
    }

    @Test
    fun `yo and ye are one letter, as the dictionary compares them`() {
        val yo = BlockedWords.of(listOf("ёлки"))
        assertTrue("елки" in yo)
        assertTrue("Ёлки" in yo)
        assertTrue(BlockedWords.of(listOf("елки")).hits("ёлки"))
    }

    @Test
    fun `the typographic apostrophe is the plain one`() {
        val dont = BlockedWords.of(listOf("don’t"))
        assertTrue("don't" in dont)
        assertTrue(BlockedWords.of(listOf("don't")).hits("don’t"))
    }

    @Test
    fun `a Hebrew word with a geresh or gershayim is one word`() {
        val tsahal = BlockedWords.of(listOf("צה״ל"))
        assertTrue(tsahal.hits("צה״ל"))
        assertTrue(tsahal.hits("ו צה״ל"))
        assertFalse("not the letters before the gershayim", BlockedWords.of(listOf("צה")).hits("צה״ל"))
        assertFalse(BlockedWords.of(listOf("ג")).hits("ג׳ירפה"))
    }

    @Test
    fun `only one word can be on the list`() {
        listOf("word", "Слово", "מילה", "e-mail", "don't", "42", "damn!", "צה״ל").forEach { assertTrue(it, BlockedWords.isValid(it)) }
        listOf("", "   ", "two words", "!!!", "a\tb", "x".repeat(BlockedWords.MAX_WORD_LENGTH + 1)).forEach {
            assertFalse(it, BlockedWords.isValid(it))
        }
        assertEquals("invalid words are left out", 1, BlockedWords.of(listOf("ok", "two words", "")).size)
    }

    @Test
    fun `a word that cannot go on the list says why`() {
        assertEquals(BlockedWords.Problem.NO_LETTERS, BlockedWords.problem("!!!"))
        assertEquals(BlockedWords.Problem.NO_LETTERS, BlockedWords.problem("  "))
        assertEquals(BlockedWords.Problem.NOT_ONE_WORD, BlockedWords.problem("two words"))
        assertEquals(BlockedWords.Problem.TOO_LONG, BlockedWords.problem("x".repeat(BlockedWords.MAX_WORD_LENGTH + 1)))
        assertEquals(null, BlockedWords.problem("x".repeat(BlockedWords.MAX_WORD_LENGTH)))
    }

    @Test
    fun `the log hides a word as any language reads it, in every case (#1110)`() {
        for (written in listOf("Irmak", "ırmak")) {
            val list = BlockedWords.of(emptyList(), listOf(written))
            for (typed in listOf("ırmak", "Irmak", "IRMAK")) {
                assertEquals("$written: $typed", "*****", list.mask(typed))
                assertEquals("$written: $typed", "***", list.mask(typed.take(3), prefixes = true))
                assertTrue("$written: $typed", list.startsWord(typed.take(2)) && list.beginsWithWord(typed + "lar"))
            }
        }
        assertFalse("not in the list of another word", "Irmak" in BlockedWords.of(emptyList(), listOf("ırmak")))
    }

    @Test
    fun `a word with a capital I is blocked beside an Arabic page too, and an Arabic one in every code (#1291)`() {
        val blocked = BlockedWords.of(listOf("old"), listOf("Internet", "IRAK", "كتابي"))
        for (lang in listOf("ar", "fa", "ur", "en")) {
            val casing = Casing.of(lang)
            for (word in listOf("Internet", "internet", "INTERNET", "irak", "Old", "كتابي", "کتابی", "كِتابي")) {
                assertTrue("$lang $word", blocked.contains(word, casing))
                assertTrue("$lang $word", blocked.hits("ok $word", casing))
            }
        }
        assertTrue(blocked.contains("ırak", Casing.of("tr")))
        assertFalse(blocked.contains("irak", Casing.of("tr")))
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
