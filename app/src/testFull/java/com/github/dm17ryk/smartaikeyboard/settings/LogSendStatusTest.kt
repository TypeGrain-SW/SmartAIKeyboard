package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.LogRun
import com.github.dm17ryk.smartaikeyboard.debug.LogSendStatus
import com.github.dm17ryk.smartaikeyboard.debug.LogUploadResult
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Send logs now says what it did right under its button, not at the end of the page by Check for update
 * (#368), and its counts read right in English, Russian and Hebrew.
 */
@RunWith(RobolectricTestRunner::class)
class LogSendStatusTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private fun text(sent: Int, total: Int, dropped: Int = 0, stop: LogUploadResult? = null, turnedOff: Boolean = false) =
        LogSendStatus.of(app.resources, LogRun(sent, dropped, stop, turnedOff), total)

    @Test
    fun `English counts`() {
        assertEquals("Sent 1 log", text(1, 1))
        assertEquals("Sent 3 logs", text(3, 3))
        assertEquals("Sent 0 logs, 1 was too large to send", text(0, 1, dropped = 1))
        assertEquals("Sent 1 log, 2 were too large to send", text(1, 3, dropped = 2))
        assertEquals("Sent 0 of 1 log: HTTP 500", text(0, 1, stop = LogUploadResult.Failed("HTTP 500")))
        assertEquals(
            "Sent 1 of 3 logs: the relay's limit for today is reached, the rest go later",
            text(1, 3, stop = LogUploadResult.RateLimited("install_limit", null)),
        )
        assertEquals("Sent 2 of 5 logs: logs were turned off meanwhile", text(2, 5, turnedOff = true))
    }

    @Test
    @Config(qualifiers = "ru")
    fun `Russian counts`() {
        assertEquals("Отправлен 1 лог", text(1, 1))
        assertEquals("Отправлено 3 лога", text(3, 3))
        assertEquals("Отправлено 5 логов", text(5, 5))
        assertEquals("Отправлен 21 лог", text(21, 21))
        assertEquals("Отправлено 11 логов", text(11, 11))
        assertEquals("Отправлено 2 лога, 1 лог слишком большой для отправки", text(2, 3, dropped = 1))
        assertEquals("Отправлено 0 из 1 лога: HTTP 500", text(0, 1, stop = LogUploadResult.Failed("HTTP 500")))
        assertEquals("Отправлено 1 из 3 логов: логи тем временем выключили", text(1, 3, turnedOff = true))
        assertEquals("Отправлено 2 из 7 логов", text(2, 7, stop = LogUploadResult.TurnedOff))
    }

    @Test
    @Config(qualifiers = "iw-rIL")
    fun `Hebrew counts`() {
        assertEquals("נשלח יומן אחד", text(1, 1))
        assertEquals("נשלחו שני יומנים", text(2, 2))
        assertEquals("נשלחו 5 יומנים", text(5, 5))
        assertEquals("נשלחו 3 יומנים, יומן אחד גדול מדי לשליחה", text(3, 4, dropped = 1))
        assertEquals("נשלחו 0 מתוך 1 יומן: HTTP 500", text(0, 1, stop = LogUploadResult.Failed("HTTP 500")))
        assertEquals("נשלחו 1 מתוך 3 יומנים: היומנים כובו בינתיים", text(1, 3, turnedOff = true))
    }

    private fun debugIntent() = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.DEBUG.name)

    /** The line right after the button labelled [label] on the page. */
    private fun lineUnder(activity: SettingsActivity, label: String): TextView {
        val button = descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == label }
        val page = button.parent as ViewGroup
        return descendants(page.getChildAt(page.indexOfChild(button) + 1)).filterIsInstance<TextView>().first() // alone, or over its links (#1304)
    }

    @Test
    fun `the last send's result shows under Send logs now, not under Check for update`() {
        FirstRunHelp.step(app).markShown()
        DebugPrefs(app).logStatus = "12:00 Sent 3 logs"
        DebugPrefs(app).status = "11:00 Up to date"
        Robolectric.buildActivity(SettingsActivity::class.java, debugIntent()).use { controller ->
            val activity = controller.setup().get()
            idle()
            val logLine = lineUnder(activity, "Send logs now")
            assertEquals("12:00 Sent 3 logs", logLine.text.toString())
            assertTrue(logLine.isShown)
            assertEquals("11:00 Up to date", lineUnder(activity, "Check for update").text.toString())
        }
    }

    @Test
    fun `before anything was sent there is no empty line under Send logs now`() {
        FirstRunHelp.step(app).markShown()
        Robolectric.buildActivity(SettingsActivity::class.java, debugIntent()).use { controller ->
            val activity = controller.setup().get()
            idle()
            assertFalse(lineUnder(activity, "Send logs now").isShown)
        }
    }

    @After
    fun relay() {
        CrashRelay.urlForTests = null
    }

    @Test
    fun `tapping Send logs now answers under the button`() {
        FirstRunHelp.step(app).markShown()
        DebugPrefs(app).status = "11:00 Up to date"
        // A build without a crash relay, whatever local.properties says: the run answers at once.
        CrashRelay.urlForTests = ""
        Robolectric.buildActivity(SettingsActivity::class.java, debugIntent()).use { controller ->
            val activity = controller.setup().get()
            idle()
            descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == "Send logs now" }.performClick()
            // The answer comes from the sending thread.
            val answer = app.getString(R.string.logs_send_no_relay)
            val logLine = lineUnder(activity, "Send logs now")
            idleUntil("the send's answer") { logLine.text.toString() == answer }
            assertTrue(logLine.isShown)
            assertEquals("11:00 Up to date", lineUnder(activity, "Check for update").text.toString())
            assertTrue(DebugPrefs(app).logStatus.endsWith(answer))
        }
    }
}
