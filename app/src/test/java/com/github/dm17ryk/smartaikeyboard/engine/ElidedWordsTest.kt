package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where a word stands behind an elided part (#1051). */
class ElidedWordsTest {
    private val parts = setOf("l", "qu", "dell", "all")

    private fun endOf(text: String, atFieldStart: Boolean = true, parts: Set<String> = this.parts) = ElidedPart.endOf(text, atFieldStart, parts)

    @Test
    fun `a part is found with either apostrophe and a capital`() {
        assertEquals("l", endOf("l'"))
        assertEquals("l", endOf("dans l\u2019"))
        assertEquals("l", endOf("L'"))
        assertEquals("dell", endOf("(dell'"))
    }

    @Test
    fun `the end of a longer word or token is no part`() {
        for (text in listOf("Hall'", "\u00E9l'", "3l'", "qu'l'", "l", "l' ", "'", "", "didn'", "o'")) assertNull(text, endOf(text))
        assertNull("the text before may go on", endOf("l'", atFieldStart = false))
        assertEquals("l", endOf(" l'", atFieldStart = false))
    }

    @Test
    fun `a language without parts has none`() {
        assertNull(endOf("l'", parts = emptySet()))
    }
}
