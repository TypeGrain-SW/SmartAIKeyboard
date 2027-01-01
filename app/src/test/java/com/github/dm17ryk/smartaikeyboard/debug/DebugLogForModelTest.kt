package com.github.dm17ryk.smartaikeyboard.debug

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A log file says whether it was begun under a consent that names the model of typing (#1179): one recorded while the
 * consent is still to be asked says no, and what follows the answer starts a file of its own.
 */
@RunWith(RobolectricTestRunner::class)
class DebugLogForModelTest {
    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        RelayLogs.setStats(app, false)
        CrashRelay.urlForTests = null
    }

    @Test
    fun `the file begun before the answer is marked no, the one after it yes`() {
        CrashRelay.urlForTests = "https://crash-relay.invalid/v1/crash"
        RelayPrefs(app).apply {
            logsAutoSend = true
            logsStatsConsent = 1
        }
        DebugLog.init(app)
        DebugLog.closeAndList().forEach { it.delete() }
        DebugLog.event("gap", "dx" to 1)
        RelayLogs.setStats(app, true)
        DebugLog.event("gap", "dx" to 2)
        val starts = DebugLog.closeAndList().flatMap { it.readLines() }.filter { "\"log_start\"" in it }
        assertEquals(listOf(false, true), starts.map { "\"forModel\":true" in it })
    }
}