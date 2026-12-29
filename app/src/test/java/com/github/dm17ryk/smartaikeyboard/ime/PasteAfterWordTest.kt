package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which pasted texts end the word before them (#964). */
class PasteAfterWordTest {
    @Test
    fun `white space and marks that end a word end it`() {
        val ends = mapOf(" a" to " ", "\n" to " ", "\t1" to " ", ", a" to ",", ",a" to ",", "!" to "!", "?!" to "?", ". A" to ".", "." to ".", ": a" to ":", "…" to "…")
        for ((text, mark) in ends) assertEquals(text, mark, PasteAfterWord.endingMark(text))
    }

    @Test
    fun `text that goes on with the word does not`() {
        for (text in listOf("", "a", "Б", "1", ".com", ":8080", "@x", "-x", "'s", "/a", "_b", "\u0301", "😀")) {
            assertEquals(text, null, PasteAfterWord.endingMark(text))
        }
    }
}
