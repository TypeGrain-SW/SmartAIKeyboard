package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The learner's window of a field ([FieldWindow]) and what the debug log's `text` event shows of it (#45). */
class FieldWindowTest {

    @Test
    fun `a short field is the window whole`() {
        val w = FieldWindow.of("oh damn it", " ok", chars = 16)
        assertEquals("oh damn it ok", w.text)
        assertFalse(w.cutStart)
        assertFalse(w.cutEnd)
        assertEquals("oh damn it ok", w.forLog())
    }

    @Test
    fun `a window cut inside a word leaves that word out of the log`() {
        // "damn is it now ok" is 17 characters: the window of 16 starts inside "damn", as "amn".
        val w = FieldWindow.of("damn is it now ok", " damn more", chars = 16)
        assertEquals("the learner's text is as before", "amn is it now ok dam", w.text)
        assertTrue(w.cutStart)
        assertTrue(w.cutEnd)
        assertEquals(" is it now ok ", w.forLog())
    }

    @Test
    fun `a window with no space in it logs nothing when cut`() {
        val w = FieldWindow.of("x".repeat(20) + "damn", null, chars = 16)
        assertEquals("", w.forLog())
    }

    @Test
    fun `a window cut inside a token drops the cut parts also with no list`() {
        // A field over the window: "...anna@example.com hello" cut inside the address on both sides.
        val w = FieldWindow.of("a@example.com is it now example.co", "m ok example.org tail", chars = 30)
        assertTrue(w.cutStart)
        assertTrue(w.cutEnd)
        assertEquals(" is it now example.com ok ", w.forLog())
    }

    @Test
    fun `a window whole is logged whole`() {
        val w = FieldWindow.of("anna@example.com", " ok", chars = 100)
        assertEquals(w.text, w.forLog())
    }
}
