package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.lang.Character.UnicodeScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The word the cursor was put in (#385): where it starts and ends, and what the strip offers for it. */
class CursorWordTest {

    /** The word around the cursor in [text], the cursor at the `|`; the whole field is given. */
    private fun at(text: String, script: UnicodeScript? = null): CursorWord? {
        val cursor = text.indexOf('|')
        return CursorWord.find(text.substring(0, cursor), true, text.substring(cursor + 1), true, script)
    }

    private fun offerFor(text: String, lang: String): CursorWord.Offer? {
        val found = at(text) ?: error("no word at the cursor in \"$text\"")
        return found.offer(TestData.corrector(lang).correct(found.checked, found.context), autoCorrect = true)
    }

    @Test
    fun `a word inside an address is never found (#662)`() {
        listOf("write anna@zor|bex.qrnt ok", "write anna@zorbex.qr|nt ok", "write an|na@zorbex.qrnt ok", "write anna@|zorbex ok", "write anna@zorbex|").forEach {
            assertNull(it, at(it))
        }
        assertEquals("a word next to an address is found", "ok", at("write anna@zorbex.qrnt o|k")?.word)
    }

    @Test
    fun `the cursor at the start, in the middle or at the end of a word finds the whole word`() {
        for ((text, before) in listOf("the quick |bronw fox" to 0, "the quick br|onw fox" to 2, "the quick bronw| fox" to 5)) {
            val found = at(text) ?: error("nothing found in \"$text\"")
            assertEquals(text, "bronw", found.word)
            assertEquals(text, before, found.before)
            assertEquals(text, 5 - before, found.after)
            assertEquals(text, "quick", found.context)
            assertEquals(text, "bronw", found.checked)
        }
        assertEquals("start", at("|word")!!.at)
        assertEquals("middle", at("wo|rd")!!.at)
        assertEquals("end", at("word|")!!.at)
    }

    /** "Shell" at a sentence start is "She'll" (#921), but its "'s" stays: no "She'll's", highlighted or beside the word. */
    @Test
    fun `a word with an ending after an apostrophe is offered no second apostrophe`() {
        assertEquals("She'll", offerFor("Sh|ell", "en")?.middle)
        for (text in listOf("Sh|ell's edge", "I think we|ll's fine", "Id|'s", "the im|'s")) {
            val offered = offerFor(text, "en")?.let { it.texts + it.extra }.orEmpty().filterNotNull()
            assertEquals("$text offers $offered", emptyList<String>(), offered.filter { word -> word.count { it == '\'' } > 1 })
        }
        assertFalse(offerFor("Sh|ell's edge", "en")?.corrected ?: false)
    }

    @Test
    fun `the context is the word before, or the start of a sentence`() {
        assertEquals(BigramModel.START, at("|Bronw fox")!!.context)
        assertEquals(BigramModel.START, at("Hi. Bro|nw fox")!!.context)
        assertNull(at("a, bro|nw")!!.context)
    }

    @Test
    fun `a hyphenated word is one word`() {
        val found = at("он кт|о-то там")!!
        assertEquals("кто-то", found.word)
        assertEquals(2, found.before)
        assertEquals("кто-то", found.checked)
        assertEquals("", found.ending)
        // Right after the hyphen too.
        assertEquals("кто-то", at("кто-|то")!!.word)
    }

    @Test
    fun `a word with an apostrophe is checked as typing checks it`() {
        // A contraction: the part before the apostrophe is checked, the ending stays.
        val found = at("I dn|o't know")!!
        assertEquals("dno't", found.word)
        assertEquals("dno", found.checked)
        assertEquals("'t", found.ending)
        assertEquals("dno’t", at("I dno’|t know")!!.word)
        // A longer rest is a word of its own, left alone as typing leaves it.
        assertNull(at("nine o'clo|kc"))
        // An apostrophe that quotes the word is not part of it.
        assertEquals("brwn", at("say 'br|wn' now")!!.word)
    }

    @Test
    fun `a right-to-left word is found in the text's own order`() {
        val found = at("אני רוצה אנח|מו היום", UnicodeScript.HEBREW)!!
        assertEquals("אנחמו", found.word)
        assertEquals(3, found.before)
        assertEquals("רוצה", found.context)
    }

    @Test
    fun `no word where typing would not correct one`() {
        assertNull("between spaces", at("a | b"))
        assertNull("an empty field", at("|"))
        assertNull("a link", at("see site.c|om now"))
        assertNull("a link, before the dot", at("see sit|e.com now"))
        assertNull("an address", at("mail bob@ex|ample now"))
        assertNull("a name in code", at("call foo_b|ar now"))
        assertNull("glued to a digit", at("abc1|23"))
        assertNull("an emoji code", at("so :ro|se"))
        assertNull("an emoticon", at("ok xD|"))
        assertNull("a stress mark", at("за́м|ок"))
        assertNull("another alphabet than the keys'", at("привет wor|ld", UnicodeScript.CYRILLIC))
        assertNull("no letter", at("--|--"))
    }

    @Test
    fun `punctuation after a word or a sentence end next to it is fine`() {
        assertEquals("bronw", at("the bronw|. Next")!!.word)
        assertEquals("Note", at("No|te: this")!!.word)
        assertEquals("next", at("end. ne|xt")!!.word)
    }

    @Test
    fun `a word that may be cut off by the end of what the editor gave is not offered`() {
        assertNull(CursorWord.find("bro", false, "nw fox", true, null))
        assertNull(CursorWord.find("the bro", true, "nw", false, null))
        assertNotNull(CursorWord.find("the bro", false, "nw fox", false, null))
        assertNull("too long", at("a ${"x".repeat(CursorWord.MAX_LENGTH + 1)}|"))
    }

    @Test
    fun `a typo gets its correction, the word itself kept next to it`() {
        val offer = offerFor("the quick br|onw fox", "en")!!
        assertTrue("$offer", "brown" in offer.texts)
        assertTrue("$offer", "bronw" in offer.texts)
    }

    @Test
    fun `candidates keep the word's case`() {
        val offer = offerFor("|Bronw fox", "en")!!
        assertTrue("$offer", "Brown" in offer.texts)
    }

    @Test
    fun `a contraction gets its candidates with the ending kept`() {
        val offer = offerFor("I cn|a't go", "en")!!
        assertTrue("$offer", "can't" in offer.texts)
    }

    @Test
    fun `a hebrew typo gets its candidates`() {
        val offer = offerFor("אני רוצה אנח|מו היום", "he")!!
        assertTrue("$offer", "אנחנו" in offer.texts)
    }

    @Test
    fun `nothing better than the word offers nothing`() {
        val found = at("hel|lo")!!
        val none = Corrector.Result("hello", emptyList(), autoCorrection = null, typedIsKnown = true, typedScore = 0.0)
        assertNull(found.offer(none, autoCorrect = true))
        // The word itself among the candidates is not something better.
        val itself = none.copy(suggestions = listOf(Corrector.Suggestion("hello", 0.0, 0.0, Corrector.Kind.CORRECTION)))
        assertNull(found.offer(itself, autoCorrect = true))
    }

    @Test
    fun `a correction leads, the word kept on the left, and with autocorrect off it is only offered`() {
        val found = at("br|onw")!!
        val result = Corrector.Result(
            "bronw",
            listOf(Corrector.Suggestion("brown", 0.0, 0.0, Corrector.Kind.CORRECTION), Corrector.Suggestion("brow", 0.0, 0.0, Corrector.Kind.CORRECTION)),
            autoCorrection = "brown", typedIsKnown = false, typedScore = 0.0,
        )
        assertEquals(CursorWord.Offer("bronw", "brown", "brow", corrected = true), found.offer(result, autoCorrect = true))
        assertEquals(CursorWord.Offer("brown", "bronw", "brow", corrected = false), found.offer(result, autoCorrect = false))
    }
}
