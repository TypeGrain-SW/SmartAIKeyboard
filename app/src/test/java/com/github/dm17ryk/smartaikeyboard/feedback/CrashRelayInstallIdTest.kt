package com.github.dm17ryk.smartaikeyboard.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A crash report carries the install id only in Debug mode (#231), whose consent names it for crash
 * reports. "Anonymous typing stats" makes the id too (#336), but for its logs only: crash reports
 * then go without it.
 */
class CrashRelayInstallIdTest {
    private val id = "11111111-2222-3333-4444-555555555555"

    @Test
    fun `in Debug mode a crash report goes under the install id`() {
        assertEquals(id, CrashRelay.idOnReport(debugMode = true) { id })
    }

    @Test
    fun `without Debug mode it goes without one, even when the stats made the id`() {
        var asked = false
        assertNull(CrashRelay.idOnReport(debugMode = false) { asked = true; id })
        assertEquals("the id is not even read", false, asked)
    }
}
