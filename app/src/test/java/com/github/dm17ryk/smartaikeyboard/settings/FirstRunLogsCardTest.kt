package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.debug.LogLevel
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.RelayShown
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.checkbox.MaterialCheckBox
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog

/**
 * The typing logs' card at the end of the first-run step (#455), on the real step: shown once, nothing
 * on before the user agrees, and each answer writes the same prefs and consent records as Settings'
 * switches (RelayLogs.setStats, RelayLogs.setWords). Runs in testDebugUnitTest and testPlayUnitTest.
 */
@RunWith(RobolectricTestRunner::class)
class FirstRunLogsCardTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun freshInstall() {
        // A build with the crash relay, as the released ones are; this address never resolves.
        CrashRelay.urlForTests = RelayShown.URL
        // As at the first start of a fresh install: the step and its card wait.
        FirstRunPrefs(app).apply {
            state = HelpStep.State.PENDING
            logsOffer = LogsOffer.State.PENDING
        }
    }

    @After
    fun clear() {
        CrashRelay.urlForTests = null
    }

    /** Opens the first-run step and runs [check] on it. */
    private fun step(check: (SettingsActivity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.HELP_US.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            check(activity)
        }
        idle()
    }

    private fun texts(activity: SettingsActivity): List<String> =
        descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()

    private fun wordsBox(activity: SettingsActivity): MaterialCheckBox? =
        descendants(activity.window.decorView).filterIsInstance<MaterialCheckBox>().firstOrNull()

    /** The card: the frame around the words' box. */
    private fun card(activity: SettingsActivity): ViewGroup = wordsBox(activity)!!.parent as ViewGroup

    private fun tap(activity: SettingsActivity, label: Int) {
        val text = activity.getString(label)
        descendants(card(activity)).filterIsInstance<Button>().first { it.text.toString() == text }.performClick()
        idle()
    }

    private fun latestDialog(): AlertDialog? = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    private fun message(dialog: AlertDialog): String = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()

    private fun answer(dialog: AlertDialog, button: Int) {
        dialog.getButton(button).performClick()
        idle()
    }

    private fun assertNothingOn() {
        val relay = RelayPrefs(app)
        assertFalse("stats on", relay.logsAutoSend)
        assertFalse("words on", relay.logsWords)
        assertEquals("a words consent stored", 0, relay.logsWordsConsent)
        assertNull("something is recorded", RelayLogs.level(app))
        assertNull("an install id was made", InstallId.of(app).current())
    }

    @Test
    fun `the step ends with the card, the words unticked, and nothing is on before the user agrees`() = step { activity ->
        val shown = texts(activity)
        assertTrue(app.getString(R.string.help_us_intro_logs) in shown)
        assertFalse(app.getString(R.string.help_us_intro) in shown)
        val intro = shown.indexOf(app.getString(R.string.first_logs_intro))
        assertTrue("no card: $shown", intro >= 0)
        assertTrue("the card is not after the feedback part", intro > shown.indexOf(app.getString(R.string.help_us_feedback_section).uppercase()))
        assertTrue(app.getString(R.string.logs_stats_switch) in shown)
        assertTrue(app.getString(R.string.logs_turn_on) in shown)
        assertTrue(app.getString(R.string.first_logs_not_now) in shown)
        val words = wordsBox(activity)!!
        assertEquals(app.getString(R.string.logs_words_switch), words.text.toString())
        assertFalse(words.isChecked)
        assertNull("nothing is asked before Turn on", latestDialog())
        assertNothingOn()
        assertEquals(LogsOffer.State.PENDING, FirstRunPrefs(app).logsOffer)
    }

    @Test
    fun `Not now turns nothing on, and the card never shows again`() {
        step { activity ->
            wordsBox(activity)!!.isChecked = true
            tap(activity, R.string.first_logs_not_now)
            assertNull(latestDialog())
            assertNothingOn()
            assertEquals(LogsOffer.State.DONE, FirstRunPrefs(app).logsOffer)
            assertTrue(app.getString(R.string.first_logs_later) in texts(activity))
            assertNull("the card's choices are gone", wordsBox(activity))
        }
        step { activity ->
            assertNull("asked again", wordsBox(activity))
            assertFalse(app.getString(R.string.first_logs_intro) in texts(activity))
            assertTrue(app.getString(R.string.help_us_intro) in texts(activity))
        }
    }

    @Test
    fun `Turn on asks the stats' own consent first, and agreeing turns on the stats only`() = step { activity ->
        tap(activity, R.string.logs_turn_on)
        val dialog = latestDialog()!!
        assertEquals(activity.withLogAccess(R.string.logs_stats_consent_text), message(dialog))
        assertNothingOn()

        answer(dialog, DialogInterface.BUTTON_POSITIVE)
        assertNull("the words were not ticked: not asked", latestDialog())
        val relay = RelayPrefs(app)
        assertTrue(relay.logsAutoSend)
        assertFalse(relay.logsWords)
        assertEquals(0, relay.logsWordsConsent)
        assertEquals(LogLevel.ANON, RelayLogs.level(app))
        assertTrue(RelayLogs.statsOn(app))
        assertFalse(RelayLogs.wordsOn(app))
        assertNotNull("the logs' install id", InstallId.of(app).current())
        assertEquals(LogsOffer.State.DONE, FirstRunPrefs(app).logsOffer)
        assertTrue(("✅ " + app.getString(R.string.first_logs_on)) in texts(activity))
    }

    @Test
    fun `with the corrected words ticked, Turn on asks both consents and stores the words' consent version`() = step { activity ->
        wordsBox(activity)!!.performClick()
        assertTrue(wordsBox(activity)!!.isChecked)
        assertNothingOn()
        tap(activity, R.string.logs_turn_on)
        answer(latestDialog()!!, DialogInterface.BUTTON_POSITIVE)
        assertFalse("the words wait for their own consent", RelayPrefs(app).logsWords)

        val words = latestDialog()!!
        assertEquals(activity.withLogAccess(R.string.logs_words_consent_text), message(words))
        // Asked for, not suggested: Turn on and Cancel, as Settings' words switch asks.
        assertEquals(app.getString(R.string.logs_turn_on), words.getButton(DialogInterface.BUTTON_POSITIVE).text.toString())
        assertEquals(app.getString(R.string.logs_cancel), words.getButton(DialogInterface.BUTTON_NEGATIVE).text.toString())
        answer(words, DialogInterface.BUTTON_POSITIVE)

        val relay = RelayPrefs(app)
        assertTrue(relay.logsAutoSend)
        assertTrue(relay.logsWords)
        assertEquals(LogChoice.WORDS_CONSENT_VERSION, relay.logsWordsConsent)
        assertEquals(LogLevel.WORDS, RelayLogs.level(app))
        assertTrue(RelayLogs.wordsSent(app))
        assertFalse(RelayLogs.needsWordsConsent(app))
        assertEquals(LogsOffer.State.DONE, FirstRunPrefs(app).logsOffer)
        assertTrue(("✅ " + app.getString(R.string.first_logs_on)) in texts(activity))
    }

    @Test
    fun `declining the words' consent keeps the stats only`() = step { activity ->
        wordsBox(activity)!!.isChecked = true
        tap(activity, R.string.logs_turn_on)
        answer(latestDialog()!!, DialogInterface.BUTTON_POSITIVE)
        answer(latestDialog()!!, DialogInterface.BUTTON_NEGATIVE)
        val relay = RelayPrefs(app)
        assertTrue(relay.logsAutoSend)
        assertFalse(relay.logsWords)
        assertEquals(0, relay.logsWordsConsent)
        assertEquals(LogLevel.ANON, RelayLogs.level(app))
        assertEquals(LogsOffer.State.DONE, FirstRunPrefs(app).logsOffer)
    }

    @Test
    fun `cancelling the stats' consent turns nothing on and keeps the card`() = step { activity ->
        wordsBox(activity)!!.isChecked = true
        tap(activity, R.string.logs_turn_on)
        answer(latestDialog()!!, DialogInterface.BUTTON_NEGATIVE)
        assertNull("the words are not asked without the stats", latestDialog())
        assertNothingOn()
        assertEquals(LogsOffer.State.PENDING, FirstRunPrefs(app).logsOffer)
        assertNotNull("the card stays", wordsBox(activity))

        // Closing the dialog is no answer either.
        tap(activity, R.string.logs_turn_on)
        latestDialog()!!.cancel()
        idle()
        assertNothingOn()
        assertNotNull(wordsBox(activity))
    }

    @Test
    fun `leaving the step without an answer leaves the card - it is shown once`() {
        step { activity ->
            assertNotNull(wordsBox(activity))
            val skip = activity.getString(R.string.help_us_skip)
            descendants(activity.window.decorView).filterIsInstance<Button>().first { it.text.toString() == skip }.performClick()
            idle()
            assertNothingOn()
            assertEquals(LogsOffer.State.DONE, FirstRunPrefs(app).logsOffer)
        }
        step { activity -> assertNull("shown again", wordsBox(activity)) }
    }

    @Test
    fun `no card while the stats are already on, and none in a build that cannot send logs`() {
        RelayLogs.setStats(app, true)
        step { activity -> assertNull(wordsBox(activity)) }
        RelayLogs.setStats(app, false)
        CrashRelay.urlForTests = null
        step { activity ->
            assertNull(wordsBox(activity))
            assertFalse(app.getString(R.string.first_logs_intro) in texts(activity))
            assertTrue(app.getString(R.string.help_us_intro) in texts(activity))
        }
        assertFalse(RelayPrefs(app).logsAutoSend)
    }

    @Test
    fun `the card is in the step only - the Settings switches and Help are unchanged`() {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.HELP.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val shown = texts(activity)
            assertTrue(app.getString(R.string.logs_stats_switch) in shown)
            assertFalse(app.getString(R.string.first_logs_intro) in shown)
            assertNull(wordsBox(activity))
        }
        idle()
        assertNothingOn()
        assertEquals("Help is not the step: the card still waits", LogsOffer.State.PENDING, FirstRunPrefs(app).logsOffer)
    }
}
