package com.github.dm17ryk.smartaikeyboard.move

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.widget.TextView
import androidx.core.view.allViews
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.RelayShown
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog

/**
 * Right after a move the new app asks by itself for the log consents the move does not carry (#474):
 * Debug mode's full-log consent, then the words' consent, each only when pending, once, when Settings
 * first comes to the screen; the request to remove the old app follows the last answer. The tests run
 * as the new id; Settings' own resume is what asks.
 */
@RunWith(RobolectricTestRunner::class)
class MoveConsentsTest {

    @get:Rule
    val relay = RelayShown()

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val old = BuildConfig.OLD_APP_ID

    @Before
    fun setUp() {
        AppMove.resetStartForTests()
        FirstRunHelp.step(app).markShown() // the first-run step is not what these tests are about
        AgeGate.answer(app, oldEnough = true) // nor the age question (#451), answered before the move
    }

    @After
    fun tearDown() {
        AppMove.resetStartForTests()
        shadowOf(app.packageManager).deletePackage(old)
    }

    /** What the move leaves pending: Debug mode on without its consent, the words on without theirs. */
    private fun pendingBoth() {
        DebugPrefs(app).enabled = true
        RelayPrefs(app).apply {
            logsAutoSend = true
            logsWords = true
            logsStatsConsent = LogChoice.STATS_CONSENT_VERSION // moved with the switch
            logsWordsConsent = 0
            logsFullConsent = 0
        }
        assertTrue(RelayLogs.needsFullConsent(app))
        assertTrue(RelayLogs.needsWordsConsent(app))
    }

    private fun moved() = MovePrefs(app).markMoved(old, 1L)

    private fun settings(): ActivityController<SettingsActivity> =
        Robolectric.buildActivity(SettingsActivity::class.java).setup().also { idle() }

    private fun showing(): List<AlertDialog> =
        ShadowDialog.getShownDialogs().filterIsInstance<AlertDialog>().filter { it.isShowing }

    private fun message(dialog: AlertDialog) = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()

    private fun isFullConsent(dialog: AlertDialog) = message(dialog).contains(app.getString(R.string.debug_relay_consent_intro))

    private fun isWordsAgain(dialog: AlertDialog) = message(dialog).contains(app.getString(R.string.logs_words_reask_intro))

    private fun press(dialog: AlertDialog, button: Int) {
        dialog.getButton(button).performClick()
        idle()
    }

    private fun installOld() {
        val info = PackageInfo().apply {
            packageName = old
            applicationInfo = ApplicationInfo().apply { packageName = old }
        }
        shadowOf(app.packageManager).installPackage(info)
    }

    @Test
    fun `after a move both consents are asked, the full log first, then the words`() {
        pendingBoth()
        moved()
        val controller = settings()

        val first = showing().single()
        assertTrue("the full-log consent first", isFullConsent(first))
        press(first, AlertDialog.BUTTON_POSITIVE)
        idleUntil("the full-log consent is stored") { !RelayLogs.needsFullConsent(app) }
        assertEquals(LogChoice.FULL_CONSENT_VERSION, RelayPrefs(app).logsFullConsent)

        val second = showing().single()
        assertTrue("then the words' consent", isWordsAgain(second))
        press(second, AlertDialog.BUTTON_POSITIVE)
        assertFalse(RelayLogs.needsWordsConsent(app))
        assertEquals(LogChoice.WORDS_CONSENT_VERSION, RelayPrefs(app).logsWordsConsent)
        assertTrue(showing().isEmpty())
        controller.close()
    }

    @Test
    fun `only the pending consents are asked`() {
        // Only the words wait: the full-log consent was given (or Debug mode is off).
        pendingBoth()
        RelayPrefs(app).logsFullConsent = LogChoice.FULL_CONSENT_VERSION
        moved()
        settings().use { assertTrue(isWordsAgain(showing().single())) }
    }

    @Test
    fun `only the full-log consent is asked when the words are not waiting`() {
        pendingBoth()
        RelayPrefs(app).logsWords = false
        moved()
        settings().use { assertTrue(isFullConsent(showing().single())) }
    }

    @Test
    fun `after a move from an app that stored no stats consent, the stats are asked, then the words`() {
        pendingBoth()
        RelayPrefs(app).apply {
            logsStatsConsent = 0
            logsFullConsent = LogChoice.FULL_CONSENT_VERSION
        }
        moved()
        settings().use {
            val first = showing().single()
            assertTrue(message(first).contains(app.getString(R.string.logs_stats_reask_intro)))
            press(first, AlertDialog.BUTTON_POSITIVE)
            assertFalse(RelayLogs.needsStatsConsent(app))
            assertTrue("then the words' consent", isWordsAgain(showing().single()))
        }
    }

    @Test
    fun `nothing is asked when nothing waits`() {
        moved()
        settings().use {
            assertTrue(showing().isEmpty())
            assertTrue("still counts as asked", MovePrefs(app).consentsAsked)
        }
    }

    @Test
    fun `the consents are asked once, not on every return to Settings`() {
        pendingBoth()
        moved()
        val controller = settings()
        val first = showing().single()
        press(first, AlertDialog.BUTTON_NEGATIVE) // Not now
        press(showing().single(), AlertDialog.BUTTON_NEGATIVE) // the words: Turn it off

        controller.pause().resume()
        idle()
        assertTrue("not asked again by itself", showing().isEmpty())
        controller.close()
    }

    @Test
    fun `nothing is asked for an install that never moved`() {
        pendingBoth()
        settings().use {
            assertTrue(showing().isEmpty())
            assertFalse(MovePrefs(app).consentsAsked)
            assertTrue(RelayLogs.needsFullConsent(app))
            assertTrue(RelayLogs.needsWordsConsent(app))
        }
    }

    @Test
    fun `Not now leaves the full-log consent unset, and the next consent is still asked`() {
        pendingBoth()
        moved()
        val controller = settings()
        press(showing().single().also { assertTrue(isFullConsent(it)) }, AlertDialog.BUTTON_NEGATIVE)

        assertTrue("its logs stay unsent", RelayLogs.needsFullConsent(app))
        assertEquals(0, RelayPrefs(app).logsFullConsent)
        assertTrue("the words' consent follows", isWordsAgain(showing().single()))
        controller.close()
    }

    @Test
    fun `closing the full-log dialog is Not now too, and the words follow`() {
        pendingBoth()
        moved()
        val controller = settings()
        showing().single().cancel()
        idle()

        assertTrue(RelayLogs.needsFullConsent(app))
        assertTrue(isWordsAgain(showing().single()))
        controller.close()
    }

    @Test
    fun `the request to remove the old app follows the last consent, never covers one`() {
        pendingBoth()
        installOld()
        moved()
        val controller = settings()
        val activity = controller.get()

        assertNull("not while a consent is asked", shadowOf(activity).nextStartedActivity)
        press(showing().single(), AlertDialog.BUTTON_NEGATIVE) // full log: Not now
        assertNull("not between the two consents", shadowOf(activity).nextStartedActivity)
        press(showing().single(), AlertDialog.BUTTON_NEGATIVE) // words: Turn it off

        val asked = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_DELETE, asked.action)
        assertEquals("package:$old", asked.dataString)
        controller.close()
    }

    @Test
    fun `with nothing to ask the old app's removal is asked on that same resume`() {
        installOld()
        moved()
        val controller = settings()
        assertEquals(Intent.ACTION_DELETE, shadowOf(controller.get()).nextStartedActivity.action)
        controller.close()
    }

    /** Turns the phone: the screen is made again, and its open dialog goes with it, unanswered. */
    private fun turn(controller: ActivityController<SettingsActivity>) {
        val open = showing()
        controller.recreate()
        idle()
        open.forEach { it.dismiss() } // its window went with the old screen: no button, no cancel
    }

    @Test
    fun `turning the phone during a consent asks it again on the new screen, and the round still ends`() {
        pendingBoth()
        installOld()
        moved()
        val controller = settings()
        assertTrue(isFullConsent(showing().single()))

        turn(controller)
        assertFalse("not counted as asked before the last answer", MovePrefs(app).consentsAsked)
        val again = showing().single()
        assertTrue("the full-log consent again", isFullConsent(again))
        press(again, AlertDialog.BUTTON_POSITIVE)
        idleUntil("the full-log consent is stored") { !RelayLogs.needsFullConsent(app) }
        press(showing().single().also { assertTrue(isWordsAgain(it)) }, AlertDialog.BUTTON_POSITIVE)

        assertTrue("asked, once all is answered", MovePrefs(app).consentsAsked)
        assertTrue(showing().isEmpty())
        assertEquals(Intent.ACTION_DELETE, shadowOf(controller.get()).nextStartedActivity.action)
        controller.close()
    }

    @Test
    fun `turning the phone after Not now goes on with the words, not the full log again`() {
        pendingBoth()
        moved()
        val controller = settings()
        press(showing().single(), AlertDialog.BUTTON_NEGATIVE) // full log: Not now
        assertTrue(isWordsAgain(showing().single()))

        turn(controller)
        assertTrue("the words again", isWordsAgain(showing().single()))
        assertFalse(MovePrefs(app).consentsAsked)
        controller.close()
    }

    @Test
    fun `a consent left unanswered is asked again at the next start`() {
        pendingBoth()
        moved()
        val first = settings()
        val open = showing().single()
        first.close() // the app went away with the full-log consent open
        open.dismiss() // unanswered, with its screen
        AppMove.resetStartForTests() // a new start of the app

        assertFalse(MovePrefs(app).consentsAsked)
        settings().use { assertTrue(isFullConsent(showing().single())) }
    }

    private fun settingsOn(page: SettingsPage): ActivityController<SettingsActivity> {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        return Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().also { idle() }
    }

    @Test
    fun `on the Debug page only the move's full-log consent shows, then the words`() {
        pendingBoth()
        moved()
        val controller = settingsOn(SettingsPage.DEBUG)

        val first = showing().single()
        assertTrue(isFullConsent(first))
        press(first, AlertDialog.BUTTON_POSITIVE)
        idleUntil("the full-log consent is stored") { !RelayLogs.needsFullConsent(app) }
        press(showing().single().also { assertTrue(isWordsAgain(it)) }, AlertDialog.BUTTON_POSITIVE)
        assertTrue(showing().isEmpty())
        controller.close()
    }

    @Test
    fun `on Help and feedback the words wait for the full-log consent, asked once`() {
        pendingBoth()
        moved()
        val controller = settingsOn(SettingsPage.HELP)

        val first = showing().single()
        assertTrue("the full log first", isFullConsent(first))
        press(first, AlertDialog.BUTTON_NEGATIVE) // Not now
        press(showing().single().also { assertTrue(isWordsAgain(it)) }, AlertDialog.BUTTON_NEGATIVE) // Turn it off
        assertTrue("the words asked once", showing().isEmpty())

        val words = controller.get().window.decorView.allViews.filterIsInstance<MaterialSwitch>()
            .single { it.text.toString() == app.getString(R.string.logs_words_switch) }
        assertFalse("its switch shows the answer", words.isChecked)
        controller.close()
    }
}
