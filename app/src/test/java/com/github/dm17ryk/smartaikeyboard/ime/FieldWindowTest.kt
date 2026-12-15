package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The learner's window of a field ([FieldWindow]) and what the debug log's `text` event shows of it (#45). */
class FieldWindowTest {

    private val list = BlockedWords.of(listOf("damn"))

    @Test
    fun `a short field is the window whole`() {
        val w = FieldWindow.of("oh damn it", " ok", chars = 16)
        assertEquals("oh damn it ok", w.text)
        assertFalse(w.cutStart)
        assertFalse(w.cutEnd)
        assertEquals("oh damn it ok", w.forLog(list))
    }

    @Test
    fun `a window cut inside a word leaves that word out of the log`() {
        // "damn is it now ok" is 17 characters: the window of 16 starts inside "damn", as "amn".
        val w = FieldWindow.of("damn is it now ok", " damn more", chars = 16)
        assertEquals("the learner's text is as before", "amn is it now ok dam", w.text)
        assertTrue(w.cutStart)
        assertTrue(w.cutEnd)
        assertEquals(" is it now ok ", w.forLog(list))
    }

    @Test
    fun `a window with no space in it logs nothing when cut`() {
        val w = FieldWindow.of("x".repeat(20) + "damn", null, chars = 16)
        assertEquals("", w.forLog(list))
    }

    @Test
    fun `with no list the log has the window as before`() {
        val w = FieldWindow.of("damn is it now ok", " damn more", chars = 16)
        assertEquals(w.text, w.forLog(BlockedWords.EMPTY))
    }
}
