package com.github.dm17ryk.smartaikeyboard.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The automatic check runs at most once a day (#335). */
class UpdateThrottleTest {
    private val day = UpdateThrottle.DAY_MS
    private val noon = 1_767_268_800_000L // 2026-01-01 12:00 UTC

    @Test
    fun `the first check is due`() = assertTrue(UpdateThrottle.due(noon, lastCheck = 0L))

    @Test
    fun `a check within a day of the last is not due`() {
        assertFalse(UpdateThrottle.due(noon, lastCheck = noon))
        assertFalse(UpdateThrottle.due(noon + day - 1, lastCheck = noon))
    }

    @Test
    fun `a day after the last check one is due again`() {
        assertTrue(UpdateThrottle.due(noon + day, lastCheck = noon))
        assertTrue(UpdateThrottle.due(noon + 30 * day, lastCheck = noon))
    }

    @Test
    fun `a clock set back does not stop the checks`() {
        assertTrue(UpdateThrottle.due(noon - 1, lastCheck = noon))
    }
}
