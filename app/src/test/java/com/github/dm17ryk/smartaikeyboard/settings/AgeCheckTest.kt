package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.AgeRule
import com.github.dm17ryk.smartaikeyboard.feedback.AgeState
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.PlayAgeSignal
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.RelayShown
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.materialswitch.MaterialSwitch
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog

/**
 * The age check before the opt-in data switches (#451), on Help & feedback where they are: no answer
 * keeps them disabled, "younger" keeps them disabled and turns off those already on, "16 or older"
 * lets them be turned on, and Google Play saying the user is under 16 keeps them off whatever was
 * declared. Runs in testDebugUnitTest and testPlayUnitTest.
 */
@RunWith(RobolectricTestRunner::class)
class AgeCheckTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val open = mutableListOf<ActivityController<SettingsActivity>>()

    @Before
    fun relay() {
        // A build with the crash relay, as the released ones are; this address never resolves.
        CrashRelay.urlForTests = RelayShown.URL
        // The first-run steps were shown: they never open over the page.
        FirstRunPrefs(app).apply {
            state = HelpStep.State.DONE
            logsOffer = LogsOffer.State.DONE
        }
    }

    @After
    fun clear() {
        open.forEach { runCatching { it.pause().stop().destroy() } }
        idle()
        CrashRelay.urlForTests = null
        AgeGate.playSignal = PlayAgeSignal.NONE
    }

    private fun help(): SettingsActivity {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.HELP.name)
        val controller = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup()
        idle()
        open += controller
        return controller.get()
    }

    private fun switch(activity: SettingsActivity, label: Int): MaterialSwitch =
        descendants(activity.window.decorView).filterIsInstance<MaterialSwitch>().first { it.text == activity.getString(label) }

    private fun texts(activity: SettingsActivity): List<String> =
        descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()

    private fun tap(activity: SettingsActivity, label: Int) {
        val text = activity.getString(label)
        descendants(activity.window.decorView).filterIsInstance<Button>().first { it.isShown && it.text.toString() == text }.performClick()
        idle()
    }

    private fun latestDialog(): AlertDialog? = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    private fun answer(dialog: AlertDialog, button: Int) {
        dialog.getButton(button).performClick()
        idle()
    }

    private fun note(state: AgeState) = app.getString(ageNote(state), AgeRule.MIN_AGE)

    /** Stats, words and automatic crash reports on, as an install from before #451 had them. */
    private fun switchesOn() {
        RelayPrefs(app).apply {
            consent = true
            autoSend = true
            autoSendSince = 1L
        }
        RelayLogs.setStats(app, true)
        RelayLogs.setWords(app, true)
    }

    private fun assertAllOff() {
        val relay = RelayPrefs(app)
        assertFalse("automatic crash reports on", relay.autoSend)
        assertFalse("stats on", relay.logsAutoSend)
        assertFalse("words on", relay.logsWords)
        assertNull("crashes still go by themselves", CrashRelay.autoSendSince(app))
        assertFalse(AgeGate.anyOn(app))
    }

    private fun assertSwitchesDisabled(activity: SettingsActivity) {
        listOf(R.string.crash_relay_auto_switch, R.string.logs_stats_switch, R.string.logs_words_switch).forEach {
            val switch = switch(activity, it)
            assertFalse(activity.getString(it), switch.isEnabled)
            assertFalse(activity.getString(it), switch.isChecked)
        }
    }

    @Test
    fun `one age everywhere, 16, and an answer for another age counts as none`() {
        listOf(null, "DE", "GB", "US", "IL", "RU").forEach { assertEquals(16, AgeRule.minAgeFor(it)) }
        assertEquals(AgeState.UNANSWERED, AgeRule.state(null, 0, 16, null))
        assertEquals(AgeState.OLD_ENOUGH, AgeRule.state(RelayPrefs.AGE_OLD_ENOUGH, 16, 16, null))
        assertEquals(AgeState.YOUNGER, AgeRule.state(RelayPrefs.AGE_YOUNGER, 16, 16, null))
        // "16 or older" still holds where 13 is enough; "younger than 16" does not tell 13 or older.
        assertEquals(AgeState.OLD_ENOUGH, AgeRule.state(RelayPrefs.AGE_OLD_ENOUGH, 16, 13, null))
        assertEquals(AgeState.UNANSWERED, AgeRule.state(RelayPrefs.AGE_YOUNGER, 16, 13, null))
        assertEquals(AgeState.UNANSWERED, AgeRule.state(RelayPrefs.AGE_OLD_ENOUGH, 13, 16, null))
        // Google Play's "under the age" wins over any answer; its silence changes nothing.
        assertEquals(AgeState.PLAY_UNDER_AGE, AgeRule.state(RelayPrefs.AGE_OLD_ENOUGH, 16, 16, true))
        assertEquals(AgeState.OLD_ENOUGH, AgeRule.state(RelayPrefs.AGE_OLD_ENOUGH, 16, 16, false))
    }

    @Test
    fun `no answer, the switches are disabled with a note and a way to answer`() {
        val activity = help()
        assertEquals(AgeState.UNANSWERED, AgeGate.state(app))
        assertTrue(note(AgeState.UNANSWERED) in texts(activity))
        assertTrue(app.getString(R.string.age_answer) in texts(activity))
        assertSwitchesDisabled(activity)
        // Nothing is asked by itself: nothing is on.
        assertNull(latestDialog())
        // A tap on a disabled switch does nothing.
        switch(activity, R.string.logs_stats_switch).performClick()
        idle()
        assertNull(latestDialog())
        assertAllOff()
    }

    @Test
    fun `16 or older, the switches can be turned on and still ask their own consent`() {
        val activity = help()
        tap(activity, R.string.age_answer)
        val question = latestDialog()!!
        assertTrue(question.findViewById<TextView>(android.R.id.message)!!.text.contains("16"))
        answer(question, DialogInterface.BUTTON_POSITIVE)
        assertEquals(AgeState.OLD_ENOUGH, AgeGate.state(app))
        assertEquals(RelayPrefs.AGE_OLD_ENOUGH, RelayPrefs(app).ageAnswer)
        assertEquals(16, RelayPrefs(app).ageAsked)
        assertTrue(note(AgeState.OLD_ENOUGH) in texts(activity))
        assertTrue(app.getString(R.string.age_change) in texts(activity))
        assertTrue(switch(activity, R.string.crash_relay_auto_switch).isEnabled)
        val stats = switch(activity, R.string.logs_stats_switch)
        assertTrue(stats.isEnabled)
        // Words follow the stats, as before.
        assertFalse(switch(activity, R.string.logs_words_switch).isEnabled)
        stats.performClick()
        idle()
        val consent = latestDialog()!!
        assertEquals(app.getString(R.string.logs_stats_consent_title), consent.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)!!.text.toString())
        answer(consent, DialogInterface.BUTTON_POSITIVE)
        assertTrue(RelayLogs.statsOn(app))
    }

    @Test
    fun `younger, the switches stay disabled`() {
        val activity = help()
        tap(activity, R.string.age_answer)
        answer(latestDialog()!!, DialogInterface.BUTTON_NEGATIVE)
        assertEquals(AgeState.YOUNGER, AgeGate.state(app))
        assertTrue(note(AgeState.YOUNGER) in texts(activity))
        assertSwitchesDisabled(activity)
        assertAllOff()
        // The answer can be changed in the same place.
        tap(activity, R.string.age_change)
        answer(latestDialog()!!, DialogInterface.BUTTON_POSITIVE)
        assertTrue(switch(activity, R.string.logs_stats_switch).isEnabled)
    }

    @Test
    fun `an install with switches on that never answered keeps them until it answers, then younger turns them off`() {
        switchesOn()
        // Nothing changes by itself on the upgrade: they stay on and keep going.
        assertTrue(AgeGate.needsQuestion(app))
        assertNotNull(CrashRelay.autoSendSince(app))
        assertTrue(RelayLogs.statsOn(app))
        val activity = help()
        // The page asks once, as it shows; the switches on stay on until then, and can be turned off.
        val question = latestDialog()
        assertNotNull("the age question was not asked", question)
        assertTrue(switch(activity, R.string.logs_stats_switch).isChecked)
        assertTrue(switch(activity, R.string.logs_stats_switch).isEnabled)
        answer(question!!, DialogInterface.BUTTON_NEGATIVE)
        assertAllOff()
        assertSwitchesDisabled(activity)
        assertTrue(note(AgeState.YOUNGER) in texts(activity))
    }

    @Test
    fun `an install with switches on that answers 16 or older keeps them on`() {
        switchesOn()
        val activity = help()
        answer(latestDialog()!!, DialogInterface.BUTTON_POSITIVE)
        assertTrue(RelayLogs.statsOn(app))
        assertTrue(RelayPrefs(app).autoSend)
        assertTrue(switch(activity, R.string.logs_stats_switch).isChecked)
        assertFalse(AgeGate.needsQuestion(app))
    }

    @Test
    fun `16 or older changed to younger turns the switches off`() {
        AgeGate.answer(app, oldEnough = true)
        switchesOn()
        val activity = help()
        assertNull("asked again", latestDialog())
        tap(activity, R.string.age_change)
        answer(latestDialog()!!, DialogInterface.BUTTON_NEGATIVE)
        assertAllOff()
        assertSwitchesDisabled(activity)
    }

    @Test
    fun `a Play signal of under 16 keeps the switches off whatever was declared`() {
        AgeGate.answer(app, oldEnough = true)
        switchesOn()
        AgeGate.playSignal = PlayAgeSignal { minAge -> minAge == 16 }
        // At once, before Settings opens: crashes no longer go by themselves.
        assertNull(CrashRelay.autoSendSince(app))
        assertFalse(AgeGate.allowsOptIn(app))
        val activity = help()
        assertEquals(AgeState.PLAY_UNDER_AGE, AgeGate.state(app))
        assertAllOff()
        assertSwitchesDisabled(activity)
        assertTrue(note(AgeState.PLAY_UNDER_AGE) in texts(activity))
        // No answer changes it: there is nothing to tap.
        assertFalse(app.getString(R.string.age_change) in texts(activity))
        assertFalse(app.getString(R.string.age_answer) in texts(activity))
        assertNull(latestDialog())
    }

    @Test
    fun `the keyboard hiding applies a Play signal too`() {
        AgeGate.answer(app, oldEnough = true)
        switchesOn()
        AgeGate.playSignal = PlayAgeSignal { true }
        RelayLogs.onKeyboardHidden(app)
        assertAllOff()
    }
}
