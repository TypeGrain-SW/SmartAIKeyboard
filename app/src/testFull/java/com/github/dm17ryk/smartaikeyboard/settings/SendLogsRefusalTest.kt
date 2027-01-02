package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.widget.Button
import android.widget.CompoundButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.RelayShown
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog

/**
 * Send logs while something forbids it (#1304): the missing consent is asked for right there, and what is refused
 * leads to the place where it is allowed. The relay's address never resolves, so a try to send ends with "Sent 0 of ...".
 */
@RunWith(RobolectricTestRunner::class)
class SendLogsRefusalTest {

    @get:Rule
    val relay = RelayShown()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun debugModeWithoutItsConsent() {
        applyScreen(Device.PHONE, Look.LIGHT)
        FirstRunHelp.step(app).markShown()
        AgeGate.answer(app, oldEnough = true)
        DebugLog.setEnabled(app, true)
        RelayPrefs(app).logsFullConsent = 0
        DebugLog.event("before_consent", "n" to 1)
        assertTrue(RelayLogs.needsFullConsent(app))
    }

    @After
    fun clear() {
        ShadowDialog.getShownDialogs().forEach { it.dismiss() }
        DebugLog.setEnabled(app, false)
        idle()
    }

    private fun on(page: SettingsPage?, check: (SettingsActivity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java)
        if (page != null) intent.putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            check(activity)
        }
    }

    private fun questions() = ShadowDialog.getShownDialogs().filterIsInstance<AlertDialog>().filter { dialog ->
        dialog.isShowing && app.getString(R.string.debug_relay_consent_intro) in dialog.findViewById<TextView>(android.R.id.message)!!.text
    }

    private fun answer(button: Int) {
        questions().single().getButton(button).performClick()
        idle()
    }

    private fun SettingsActivity.texts() = descendants(window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()

    private fun SettingsActivity.tap(label: String) {
        descendants(window.decorView).filterIsInstance<Button>().first { it.isShown && it.text.toString() == label }.performClick()
        idle()
    }

    private fun SettingsActivity.pointedOut(label: String) =
        descendants(window.decorView).any { it is CompoundButton && it.text.toString() == label && it.foreground != null }

    @Test
    fun `without the consent a tap on Send logs asks for it, and sends nothing before the answer`() = on(null) { home ->
        home.tap(SEND)
        assertEquals(1, questions().size)
        Thread.sleep(300) // a run would have ended by now: nothing to wait for
        idle()
        assertEquals("no run", "", DebugPrefs(app).logStatus)
        assertTrue(RelayLogs.needsFullConsent(app))
    }

    @Test
    fun `Agree sends at once, and what was recorded before stays on the phone`() = on(null) { home ->
        home.tap(SEND)
        answer(AlertDialog.BUTTON_POSITIVE)
        idleUntil("the run's answer") { AGREED in home.texts() }
        assertEquals(LogChoice.FULL_CONSENT_VERSION, RelayPrefs(app).logsFullConsent)
        assertEquals("the earlier log is kept, held back", 1, DebugLog.closeAndList().size)
        assertFalse("nothing was refused", OPEN_DEBUG in home.texts())

        // What is recorded from now on goes, without a question; here the relay cannot be reached.
        DebugLog.event("after_consent", "n" to 2)
        home.tap(SEND)
        assertTrue(questions().isEmpty())
        idleUntil("the second run's answer") { home.texts().any { it.startsWith("Sent 0 of 1 log") } }
    }

    @Test
    fun `Not now sends nothing, and the line leads to the question on the Debug page`() = on(null) { home ->
        home.tap(SEND)
        answer(AlertDialog.BUTTON_NEGATIVE)
        assertTrue(app.getString(R.string.logs_send_no_consent) in home.texts())
        assertEquals("no run", "", DebugPrefs(app).logStatus)
        assertTrue(RelayLogs.needsFullConsent(app))

        home.tap(OPEN_DEBUG)
        assertTrue("Debug mode is pointed out", home.pointedOut("Debug mode"))
        assertEquals("the Debug page asks again", 1, questions().size)
    }

    @Test
    fun `Send logs now on the Debug page asks the same way`() = on(SettingsPage.DEBUG) { page ->
        answer(AlertDialog.BUTTON_NEGATIVE) // the page's own question, as it opens
        page.tap("Send logs now")
        answer(AlertDialog.BUTTON_NEGATIVE)
        assertTrue(app.getString(R.string.logs_send_no_consent) in page.texts())
        page.tap("Send logs now")
        answer(AlertDialog.BUTTON_POSITIVE)
        idleUntil("the run's answer") { AGREED in page.texts() }
    }

    @Test
    fun `with the logs off the line leads to both switches`() {
        DebugLog.setEnabled(app, false)
        for ((link, switch) in listOf(OPEN_DEBUG to "Debug mode", "Open Help & feedback" to "Anonymous typing stats")) on(SettingsPage.DEBUG) { page ->
            page.tap("Send logs now")
            idleUntil("the run's answer") { app.getString(R.string.logs_send_off) in page.texts() }
            page.tap(link)
            assertTrue("$switch is pointed out", page.pointedOut(switch))
        }
    }

    @Test
    fun `typing stats that wait for their consent are not called Debug mode's`() {
        DebugLog.setEnabled(app, false)
        RelayPrefs(app).apply { logsAutoSend = true; logsStatsConsent = 0 }
        on(SettingsPage.DEBUG) { page ->
            page.tap("Send logs now")
            idleUntil("the run's answer") { "Typing stats stay on this phone until you agree again to send them" in page.texts() }
            assertFalse(OPEN_DEBUG in page.texts())
            page.tap("Open Help & feedback")
            assertTrue(page.pointedOut("Anonymous typing stats"))
        }
    }

    @Test
    fun `Share logs with Debug mode off leads to its switch`() {
        DebugLog.setEnabled(app, false)
        on(SettingsPage.DEBUG) { page ->
            page.tap("Share logs")
            page.tap(OPEN_DEBUG)
            assertTrue(page.pointedOut("Debug mode"))
        }
    }

    @Test
    fun `Typing logs leads to Debug mode while it is on`() = on(SettingsPage.HELP) { help ->
        help.tap(OPEN_DEBUG)
        assertTrue(help.pointedOut("Debug mode"))
    }

    private companion object {
        const val SEND = "Send logs"
        const val OPEN_DEBUG = "Open Debug"
        const val AGREED = "Agreed. New logs are sent from now on; what was recorded before stays on this phone"
    }
}
