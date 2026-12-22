package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.ime.CorrectorRepository.Failure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A language whose word list could not be read (#698) is told once while the keyboard runs; one that
 * ran out of memory or failed otherwise is not told to update or reinstall.
 */
class CorrectionsNoticeTest {
    @Test
    fun `a language whose word list is unreadable is told once, one with a corrector never`() {
        val told = HashSet<String>()
        assertFalse("loaded: nothing to tell", CorrectionsNotice.shouldTell(told, "en", loaded = true, failure = null))
        assertTrue("ru has no corrections: told", CorrectionsNotice.shouldTell(told, "ru", loaded = false, Failure.UNREADABLE))
        assertFalse("not again at the next field", CorrectionsNotice.shouldTell(told, "ru", loaded = false, Failure.UNREADABLE))
        assertTrue("another language is told on its own", CorrectionsNotice.shouldTell(told, "he", loaded = false, Failure.UNREADABLE))
        assertEquals(setOf("ru", "he"), told)
    }

    @Test
    fun `out of memory or another failure is not told`() {
        val told = HashSet<String>()
        assertFalse("out of memory", CorrectionsNotice.shouldTell(told, "ru", loaded = false, Failure.OUT_OF_MEMORY))
        assertFalse("another failure", CorrectionsNotice.shouldTell(told, "ru", loaded = false, Failure.ERROR))
        assertFalse("no reason known", CorrectionsNotice.shouldTell(told, "ru", loaded = false, failure = null))
        assertEquals(emptySet<String>(), told)
        assertTrue("then unreadable: told", CorrectionsNotice.shouldTell(told, "ru", loaded = false, Failure.UNREADABLE))
    }
}
