package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.debug.LogLevel
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.AgeRule
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.RelayShown
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.google.android.material.checkbox.MaterialCheckBox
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
import org.robolectric.shadows.ShadowToast

/**
 * The typing logs' first-run step (#455), through the real first-run flow: it follows the help step
 * opened by itself, is shown once, never from Help & feedback or a link, nothing is on before the user
 * agrees, and each answer writes the same prefs and consent records as Settings' switches
 * (RelayLogs.setStats, RelayLogs.setWords). Runs in testDebugUnitTest and testPlayUnitTest.
 */
@RunWith(RobolectricTestRunner::class)
class LogsStepTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val open = mutableListOf<ActivityController<SettingsActivity>>()

    @Before
    fun freshInstall() {
        // A build with the crash relay, as the released ones are; this address never resolves.
        CrashRelay.urlForTests = RelayShown.URL
        // Typegrain turned on and chosen, which Robolectric cannot do itself.
        FirstRunHelp.keyboardReadyForTests = true
        // As at the first start of a fresh install: both steps wait.
        FirstRunPrefs(app).apply {
            state = HelpStep.State.PENDING
            logsOffer = LogsOffer.State.PENDING
            tutorial = TutorialStep.State.DONE // seen before the keyboard was turned on (#114)
        }
        // The age question (#451) answered: these tests are about the consents after it.
        AgeGate.answer(app, oldEnough = true)
    }

    @After
    fun clear() {
        open.forEach { runCatching { it.pause().stop().destroy() } }
        idle()
        CrashRelay.urlForTests = null
        FirstRunHelp.keyboardReadyForTests = null
    }

    /** Settings opened on [page] (null: the home list), or restored from [saved]. */
    private fun launch(page: SettingsPage? = null, saved: Bundle? = null): ActivityController<SettingsActivity> {
        val intent = Intent(app, SettingsActivity::class.java)
        if (page != null) intent.putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        val controller = Robolectric.buildActivity(SettingsActivity::class.java, intent)
        if (saved == null) controller.setup() else controller.setup(saved)
        idle()
        open += controller
        return controller
    }

    /** Settings coming to the screen with the keyboard ready: where first-run steps open by themselves. */
    private fun focus(activity: SettingsActivity) {
        activity.onWindowFocusChanged(true)
        idle()
    }

    /** The app's process stopped with the screen in the background, then the screen restored. */
    private fun processDeath(controller: ActivityController<SettingsActivity>): ActivityController<SettingsActivity> {
        val saved = Bundle()
        controller.saveInstanceState(saved).pause().stop().destroy()
        open -= controller
        idle()
        return launch(saved = saved)
    }

    /** Left with Home, the app swiped away: a new screen later, nothing restored. */
    private fun leftWithHome(controller: ActivityController<SettingsActivity>) {
        controller.pause().stop().destroy()
        open -= controller
        idle()
    }

    private fun texts(activity: SettingsActivity): List<String> =
        descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()

    private fun wordsBox(activity: SettingsActivity): MaterialCheckBox? =
        descendants(activity.window.decorView).filterIsInstance<MaterialCheckBox>().firstOrNull { it.isShown }

    private fun onLogsStep(activity: SettingsActivity) = wordsBox(activity) != null
    private fun onHelpStep(activity: SettingsActivity) = app.getString(R.string.help_us_skip) in texts(activity)
    /** The home list: the app's name as the title, and its rows. */
    private fun onHome(activity: SettingsActivity) = texts(activity).let { app.getString(R.string.app_name) in it && app.getString(SettingsPage.ABOUT.titleRes) in it }

    private fun button(activity: SettingsActivity, label: Int): Button {
        val text = activity.getString(label)
        return descendants(activity.window.decorView).filterIsInstance<Button>().first { it.isShown && it.text.toString() == text }
    }

    private fun tap(activity: SettingsActivity, label: Int) {
        button(activity, label).performClick()
        idle()
    }

    /** The home list, the help step opened by itself, left with Skip: the logs step. */
    private fun toLogsStep(): ActivityController<SettingsActivity> {
        val controller = launch()
        val activity = controller.get()
        focus(activity)
        assertTrue("the help step did not open by itself", onHelpStep(activity))
        assertFalse(onLogsStep(activity))
        tap(activity, R.string.help_us_skip)
        assertTrue("the logs step did not follow the help step", onLogsStep(activity))
        return controller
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
    fun `the logs step follows the help step, alone on its screen, words unticked, nothing on before the user agrees`() {
        val activity = toLogsStep().get()
        val shown = texts(activity)
        assertTrue(app.getString(R.string.first_logs_intro) in shown)
        assertTrue(app.getString(R.string.logs_stats_switch) in shown)
        assertTrue(app.getString(R.string.logs_turn_on) in shown)
        assertTrue(app.getString(R.string.first_logs_not_now) in shown)
        // Nothing of the help step under it: it cannot be scrolled past.
        assertFalse(app.getString(R.string.help_us_intro) in shown)
        assertFalse(app.getString(R.string.help_us_skip) in shown)
        val words = wordsBox(activity)!!
        assertEquals(app.getString(R.string.logs_words_switch), words.text.toString())
        assertFalse(words.isChecked)
        assertNull("nothing is asked before Turn on", latestDialog())
        assertNothingOn()
        assertEquals("opened: shown once", LogsOffer.State.DONE, FirstRunPrefs(app).logsOffer)
    }

    @Test
    fun `Not now turns nothing on, closes the step to the home list, and it never opens again`() {
        val activity = toLogsStep().get()
        wordsBox(activity)!!.isChecked = true
        tap(activity, R.string.first_logs_not_now)
        assertNull(latestDialog())
        assertNothingOn()
        assertTrue(onHome(activity))
        assertEquals(app.getString(R.string.first_logs_later), ShadowToast.getTextOfLatestToast())
        focus(activity)
        assertTrue("opened again", onHome(activity))
    }

    @Test
    fun `Back is Not now`() {
        val activity = toLogsStep().get()
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertNothingOn()
        assertTrue(onHome(activity))
        focus(activity)
        assertFalse(onLogsStep(activity))
    }

    @Test
    fun `never answered, Turn on asks the age first, and younger turns nothing on (#451)`() {
        RelayPrefs(app).ageAnswer = null
        val activity = toLogsStep().get()
        tap(activity, R.string.logs_turn_on)
        val question = latestDialog()!!
        assertEquals(app.getString(R.string.age_question, AgeRule.MIN_AGE), message(question))
        answer(question, DialogInterface.BUTTON_NEGATIVE)
        assertNull("a consent was asked after younger", latestDialog())
        assertNothingOn()
        assertTrue("left the step", onLogsStep(activity))
        // Asked again, it says why, and still turns nothing on.
        tap(activity, R.string.logs_turn_on)
        assertNull(latestDialog())
        assertEquals(app.getString(R.string.age_note_younger, AgeRule.MIN_AGE), ShadowToast.getTextOfLatestToast())
        assertNothingOn()
    }

    @Test
    fun `never answered, 16 or older goes on to the stats' consent (#451)`() {
        RelayPrefs(app).ageAnswer = null
        val activity = toLogsStep().get()
        tap(activity, R.string.logs_turn_on)
        answer(latestDialog()!!, DialogInterface.BUTTON_POSITIVE)
        assertEquals(activity.withLogAccess(R.string.logs_stats_consent_text), message(latestDialog()!!))
        assertNothingOn()
    }

    @Test
    fun `Turn on asks the stats' own consent first, and agreeing turns on the stats only`() {
        val activity = toLogsStep().get()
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
        assertNotNull("the logs' install id", InstallId.of(app).current())
        assertTrue("the step closes once agreed", onHome(activity))
        assertEquals(app.getString(R.string.first_logs_on), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `with the corrected words ticked, Turn on asks both consents and stores the words' consent version`() {
        val activity = toLogsStep().get()
        wordsBox(activity)!!.performClick()
        assertTrue(wordsBox(activity)!!.isChecked)
        assertNothingOn()
        tap(activity, R.string.logs_turn_on)
        answer(latestDialog()!!, DialogInterface.BUTTON_POSITIVE)
        assertFalse("the words wait for their own consent", RelayPrefs(app).logsWords)
        assertTrue("still on the step while the words are asked", onLogsStep(activity))

        val words = latestDialog()!!
        assertEquals(activity.withLogAccess(R.string.logs_words_consent_text), message(words))
        // Asked for, not suggested: Turn on and Cancel, as Settings' words switch asks.
        assertEquals(app.getString(R.string.logs_turn_on), words.getButton(DialogInterface.BUTTON_POSITIVE).text.toString())
        assertEquals(app.getString(R.string.common_cancel), words.getButton(DialogInterface.BUTTON_NEGATIVE).text.toString())
        answer(words, DialogInterface.BUTTON_POSITIVE)

        val relay = RelayPrefs(app)
        assertTrue(relay.logsAutoSend)
        assertTrue(relay.logsWords)
        assertEquals(LogChoice.WORDS_CONSENT_VERSION, relay.logsWordsConsent)
        assertEquals(LogLevel.WORDS, RelayLogs.level(app))
        assertTrue(RelayLogs.wordsSent(app))
        assertFalse(RelayLogs.needsWordsConsent(app))
        assertTrue(onHome(activity))
    }

    @Test
    fun `declining the words' consent keeps the stats only`() {
        val activity = toLogsStep().get()
        wordsBox(activity)!!.isChecked = true
        tap(activity, R.string.logs_turn_on)
        answer(latestDialog()!!, DialogInterface.BUTTON_POSITIVE)
        answer(latestDialog()!!, DialogInterface.BUTTON_NEGATIVE)
        val relay = RelayPrefs(app)
        assertTrue(relay.logsAutoSend)
        assertFalse(relay.logsWords)
        assertEquals(0, relay.logsWordsConsent)
        assertEquals(LogLevel.ANON, RelayLogs.level(app))
        assertTrue(onHome(activity))
    }

    @Test
    fun `cancelling the stats' consent turns nothing on and stays on the step, Turn on working again`() {
        val activity = toLogsStep().get()
        wordsBox(activity)!!.isChecked = true
        tap(activity, R.string.logs_turn_on)
        assertFalse("Turn on while asking", button(activity, R.string.logs_turn_on).isEnabled)
        answer(latestDialog()!!, DialogInterface.BUTTON_NEGATIVE)
        assertNull("the words are not asked without the stats", latestDialog())
        assertNothingOn()
        assertTrue(onLogsStep(activity))
        assertTrue(button(activity, R.string.logs_turn_on).isEnabled)

        // Closing the dialog is no answer either.
        tap(activity, R.string.logs_turn_on)
        latestDialog()!!.cancel()
        idle()
        assertNothingOn()
        assertTrue(onLogsStep(activity))
        assertTrue(button(activity, R.string.logs_turn_on).isEnabled)
    }

    @Test
    fun `a double tap on Turn on opens one consent, not two`() {
        val activity = toLogsStep().get()
        val turnOn = button(activity, R.string.logs_turn_on)
        turnOn.performClick()
        turnOn.performClick()
        idle()
        assertFalse(turnOn.isEnabled)
        assertEquals(1, ShadowDialog.getShownDialogs().count { it.isShowing })
        answer(latestDialog()!!, DialogInterface.BUTTON_POSITIVE)
        assertEquals(0, ShadowDialog.getShownDialogs().count { it.isShowing })
        assertTrue(RelayPrefs(app).logsAutoSend)
    }

    @Test
    fun `the words' tick survives a rotation, and the step stays`() {
        val controller = toLogsStep()
        wordsBox(controller.get())!!.isChecked = true
        controller.recreate()
        idle()
        val activity = controller.get()
        assertTrue(onLogsStep(activity))
        assertTrue(wordsBox(activity)!!.isChecked)
        assertNothingOn()
    }

    @Test
    fun `the help step left with Home leads to the logs step at the next first-run opening, once`() {
        val first = launch()
        focus(first.get())
        assertTrue(onHelpStep(first.get()))
        leftWithHome(first)
        assertEquals(LogsOffer.State.PENDING, FirstRunPrefs(app).logsOffer)

        // Help & feedback never shows it, nor its help step, nor a link.
        launch(SettingsPage.HELP).get().let { assertFalse(onLogsStep(it)) }
        launch(SettingsPage.HELP_US).get().let { assertFalse(onLogsStep(it)) }
        launch(SettingsPage.LOGS_STEP).get().let {
            assertFalse("a link opened it", onLogsStep(it))
            assertTrue(onHome(it))
        }
        assertEquals(LogsOffer.State.PENDING, FirstRunPrefs(app).logsOffer)

        // The next time the home list comes on screen with the keyboard ready: the logs step, by itself.
        val again = launch()
        focus(again.get())
        assertTrue(onLogsStep(again.get()))
        leftWithHome(again)

        // Left with Home too: never again.
        val later = launch()
        focus(later.get())
        assertTrue(onHome(later.get()))
        launch(SettingsPage.HELP_US).get().let { assertFalse(onLogsStep(it)) }
        assertNothingOn()
    }

    @Test
    fun `the process stopped on the logs step restores it, and afterwards it never opens again`() {
        val restored = processDeath(toLogsStep())
        assertTrue("the same showing, restored", onLogsStep(restored.get()))
        assertNothingOn()
        leftWithHome(restored)

        val later = launch()
        focus(later.get())
        assertTrue(onHome(later.get()))
        launch(SettingsPage.HELP).get().let { assertFalse(onLogsStep(it)) }
        assertNothingOn()
    }

    @Test
    fun `the process stopped on the help step goes on to the logs step when the help step is left`() {
        val first = launch()
        focus(first.get())
        val restored = processDeath(first)
        val activity = restored.get()
        assertTrue(onHelpStep(activity))
        tap(activity, R.string.help_us_skip)
        assertTrue(onLogsStep(activity))
    }

    @Test
    fun `the help step opened from Help & feedback goes back to Help, not to the logs step`() {
        val activity = launch(SettingsPage.HELP_US).get()
        tap(activity, R.string.help_us_skip)
        assertFalse(onLogsStep(activity))
        assertEquals(LogsOffer.State.PENDING, FirstRunPrefs(app).logsOffer)
    }

    @Test
    fun `stats already on when the help step is left answer the offer, so turning them off later brings no step`() {
        RelayLogs.setStats(app, true)
        launch().get().let { activity ->
            focus(activity)
            tap(activity, R.string.help_us_skip)
            assertTrue(onHome(activity))
            assertEquals("answered by the stats on", LogsOffer.State.DONE, FirstRunPrefs(app).logsOffer)
        }
        // A week later the stats are turned off: the step does not come up by itself.
        RelayLogs.setStats(app, false)
        launch().get().let { activity ->
            focus(activity)
            assertTrue(onHome(activity))
            assertFalse(onLogsStep(activity))
        }
    }

    @Test
    fun `stats turned on with Settings' switch answer the offer, even with no first-run opening in between`() {
        // The help step opened from Help & feedback: the logs step still waits for the next first-run opening.
        launch(SettingsPage.HELP_US).get().let { tap(it, R.string.help_us_skip) }
        assertEquals(LogsOffer.State.PENDING, FirstRunPrefs(app).logsOffer)

        val help = launch(SettingsPage.HELP).get()
        val stats = descendants(help.window.decorView).filterIsInstance<MaterialSwitch>()
            .first { it.isShown && it.text.toString() == app.getString(R.string.logs_stats_switch) }
        stats.performClick()
        idle()
        answer(latestDialog()!!, DialogInterface.BUTTON_POSITIVE) // the stats' consent
        answer(latestDialog()!!, DialogInterface.BUTTON_NEGATIVE) // the words suggested: No thanks
        assertTrue(RelayPrefs(app).logsAutoSend)
        assertEquals("answered in Settings", LogsOffer.State.DONE, FirstRunPrefs(app).logsOffer)

        RelayLogs.setStats(app, false)
        launch().get().let { activity ->
            focus(activity)
            assertTrue(onHome(activity))
        }
    }

    @Test
    fun `no logs step in a build that cannot send logs`() {
        CrashRelay.urlForTests = null
        launch().get().let { activity ->
            focus(activity)
            assertTrue("the help step still opens", onHelpStep(activity))
            tap(activity, R.string.help_us_skip)
            assertTrue(onHome(activity))
            focus(activity)
            assertTrue(onHome(activity))
        }
        assertFalse(RelayPrefs(app).logsAutoSend)
    }

    @Test
    fun `a rotation while the words' consent is open keeps the stats and asks only the words, never the stats again`() {
        val controller = toLogsStep()
        wordsBox(controller.get())!!.isChecked = true
        tap(controller.get(), R.string.logs_turn_on)
        answer(latestDialog()!!, DialogInterface.BUTTON_POSITIVE) // the stats' consent
        assertTrue(RelayPrefs(app).logsAutoSend)
        latestDialog()?.dismiss() // Android does not bring this dialog back after the rotation
        controller.recreate()
        idle()

        val activity = controller.get()
        assertTrue("the step stays for the words", onLogsStep(activity))
        assertTrue(wordsBox(activity)!!.isChecked)
        assertFalse("the stats' part is done", app.getString(R.string.logs_stats_switch) in texts(activity))
        assertTrue(button(activity, R.string.logs_turn_on).isEnabled)

        tap(activity, R.string.logs_turn_on)
        val asked = latestDialog()!!
        assertEquals("only the words are asked", activity.withLogAccess(R.string.logs_words_consent_text), message(asked))
        answer(asked, DialogInterface.BUTTON_POSITIVE)
        assertEquals(LogLevel.WORDS, RelayLogs.level(app))
        assertTrue(onHome(activity))
        assertEquals(app.getString(R.string.first_logs_on), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `the process stopped after the stats were agreed to brings back only the words' part`() {
        val controller = toLogsStep()
        wordsBox(controller.get())!!.isChecked = true
        tap(controller.get(), R.string.logs_turn_on)
        answer(latestDialog()!!, DialogInterface.BUTTON_POSITIVE) // the stats' consent
        latestDialog()!!.dismiss() // the words' consent is open as the process stops; it is not restored
        val activity = processDeath(controller).get()
        assertTrue(onLogsStep(activity))
        assertFalse(app.getString(R.string.logs_stats_switch) in texts(activity))
        assertTrue(wordsBox(activity)!!.isChecked)

        // Words unticked now: Turn on asks nothing more and closes the step, the stats on.
        wordsBox(activity)!!.isChecked = false
        tap(activity, R.string.logs_turn_on)
        assertNull(latestDialog())
        assertTrue(onHome(activity))
        assertEquals(LogLevel.ANON, RelayLogs.level(app))
        assertEquals(app.getString(R.string.first_logs_on), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a double tap on Not now closes the step once and leaves Settings open on the home list`() {
        val activity = toLogsStep().get()
        val notNow = button(activity, R.string.first_logs_not_now)
        notNow.performClick()
        notNow.performClick()
        idle()
        assertTrue(onHome(activity))
        assertFalse("a second Back closed Settings", activity.isFinishing)
        assertEquals(1, ShadowToast.shownToastCount())
        assertNothingOn()
    }

    @Test
    fun `an install that already used the keyboard never gets the logs step`() {
        FirstRunPrefs(app).apply {
            state = HelpStep.State.DONE
            logsOffer = LogsOffer.State.DONE
        }
        val activity = launch().get()
        focus(activity)
        assertTrue(onHome(activity))
    }

    @Test
    fun `Settings' Typing logs switches are unchanged`() {
        val activity = launch(SettingsPage.HELP).get()
        val shown = texts(activity)
        assertTrue(app.getString(R.string.logs_stats_switch) in shown)
        assertTrue(app.getString(R.string.logs_words_switch) in shown)
        assertFalse(app.getString(R.string.first_logs_intro) in shown)
        assertNull(wordsBox(activity))
        assertNothingOn()
    }
}
