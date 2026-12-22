package com.github.dm17ryk.smartaikeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A language whose corrector could not be built (#698) is told once while the keyboard runs. */
class CorrectionsNoticeTest {
    @Test
    fun `a language without a corrector is told once, one with a corrector never`() {
        val told = HashSet<String>()
        assertFalse("loaded: nothing to tell", CorrectionsNotice.shouldTell(told, "en", loaded = true))
        assertTrue("ru has no corrections: told", CorrectionsNotice.shouldTell(told, "ru", loaded = false))
        assertFalse("not again at the next field", CorrectionsNotice.shouldTell(told, "ru", loaded = false))
        assertTrue("another language is told on its own", CorrectionsNotice.shouldTell(told, "he", loaded = false))
        assertEquals(setOf("ru", "he"), told)
    }
}
