package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.debug.LogLevel
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.AgeRule
import com.github.dm17ryk.smartaikeyboard.feedback.AgeState
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.PlayAgeSignal
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.screenshots.RelayShown
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.google.android.material.button.MaterialButtonToggleGroup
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.time.Duration

/**
 * The first start's wizard (#1180) on its screen: one tap for each page, Back, a rotation and a stopped process, and
 * the consents of its help page: nothing is on before the agree button, and that writes what Help & feedback's
 * switches write. Runs in testDebugUnitTest and testPlayUnitTest.
 */
@RunWith(RobolectricTestRunner::class)
class WizardTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val open = mutableListOf<ActivityController<SettingsActivity>>()

    @Before
    fun freshInstall() {
        // A build with the crash relay, as the released ones are; this address never resolves.
        CrashRelay.urlForTests = RelayShown.URL
        FirstRunHelp.keyboardReadyForTests = false
        WizardUi.open(WizardPage.KEYBOARD)
        WizardUi.listOpened = false
        ShadowToast.reset()
        FirstRunPrefs(app).apply {
            state = HelpStep.State.PENDING
            logsOffer = LogsOffer.State.PENDING
            tutorial = TutorialStep.State.PENDING
            wizardPage = null
            languagesDue = null
        }
    }

    @After
    fun clear() {
        open.forEach { runCatching { it.pause().stop().destroy() } }
        idle()
        CrashRelay.urlForTests = null
        WizardUi.listOpened = false // the home page says something while it is set: not left to other tests
        FirstRunHelp.keyboardReadyForTests = null
        FirstRunHelp.keyboardEnabledForTests = null
        FirstRunHelp.pickerForTests = null
        AgeGate.playSignal = PlayAgeSignal.NONE
    }

    private fun launch(page: SettingsPage? = null, saved: Bundle? = null): ActivityController<SettingsActivity> {
        val intent = Intent(app, SettingsActivity::class.java)
        if (page != null) intent.putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        val controller = Robolectric.buildActivity(SettingsActivity::class.java, intent)
        if (saved == null) controller.setup() else controller.setup(saved)
        idle()
        open += controller
        focus(controller.get())
        return controller
    }

    private fun focus(activity: SettingsActivity) {
        activity.onWindowFocusChanged(true)
        idle()
    }

    /** Closed for good (swiped away), then opened again: nothing restored. */
    private fun reopen(controller: ActivityController<SettingsActivity>): ActivityController<SettingsActivity> {
        controller.pause().stop().destroy()
        open -= controller
        idle()
        return launch()
    }

    /** The process stopped in the background, then the screen restored; what was only in memory is gone. */
    private fun processDeath(controller: ActivityController<SettingsActivity>): ActivityController<SettingsActivity> {
        val saved = Bundle()
        controller.saveInstanceState(saved).pause().stop().destroy()
        open -= controller
        idle()
        WizardUi.open(WizardPage.KEYBOARD)
        WizardUi.listOpened = false
        return launch(saved = saved)
    }

    private fun texts(activity: SettingsActivity) =
        descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()

    private fun shows(activity: SettingsActivity, text: Int) = texts(activity).any { it.equals(app.getString(text), ignoreCase = true) }

    private fun assertOn(page: WizardPage, activity: SettingsActivity) {
        val title = when (page) {
            WizardPage.KEYBOARD -> R.string.wizard_keyboard_title
            WizardPage.LANGUAGES -> R.string.wizard_languages_title
            WizardPage.FEEL -> R.string.wizard_feel_title
            WizardPage.HELP -> R.string.wizard_help_title
            WizardPage.READY -> R.string.wizard_ready_title
        }
        assertTrue("not on $page: ${texts(activity)}", shows(activity, title))
    }

    private fun assertHome(activity: SettingsActivity) =
        assertTrue("not on the home list: ${texts(activity)}", shows(activity, R.string.home_settings_section))

    private fun button(activity: SettingsActivity, text: String): Button =
        descendants(activity.window.decorView).filterIsInstance<Button>().first { it.isShown && it.text.toString() == text }

    /** A tap by someone who has read the page: later than its first moment, when the answers take no tap. */
    private fun tap(activity: SettingsActivity, label: Int, vararg args: Any) {
        settle()
        button(activity, app.getString(label, *args)).performClick()
        idle()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SETTLE_MS))

    private fun agree(activity: SettingsActivity) = tap(activity, R.string.wizard_help_agree, AgeRule.MIN_AGE)
    private fun agreeTicked(activity: SettingsActivity) = tap(activity, R.string.wizard_help_agree_ticked, AgeRule.MIN_AGE)

    private fun back(activity: SettingsActivity) {
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
    }

    private fun boxes(activity: SettingsActivity) =
        descendants(activity.window.decorView).filterIsInstance<MaterialCheckBox>().filter { it.isShown }.toList()

    private fun box(activity: SettingsActivity, title: Int) = boxes(activity).single { it.text.toString() == app.getString(title) }

    private fun switchOf(activity: SettingsActivity, text: String) =
        descendants(activity.window.decorView).filterIsInstance<MaterialSwitch>().single { it.isShown && it.text.toString() == text }

    /** The wizard on its help page, reached with Next. */
    private fun toHelp(): ActivityController<SettingsActivity> {
        val controller = launch()
        repeat(3) { tap(controller.get(), R.string.wizard_next) }
        assertOn(WizardPage.HELP, controller.get())
        return controller
    }

    private fun assertNothingOn(age: AgeState = AgeState.UNANSWERED) {
        val relay = RelayPrefs(app)
        assertFalse("crash reports on", relay.autoSend)
        assertFalse("a crash consent stored", relay.consent)
        assertFalse("stats on", relay.logsAutoSend)
        assertEquals("a stats consent stored", 0, relay.logsStatsConsent)
        assertFalse("words on", relay.logsWords)
        assertEquals("a words consent stored", 0, relay.logsWordsConsent)
        assertNull("something is recorded", RelayLogs.level(app))
        assertNull("an install id was made", InstallId.of(app).current())
        assertNull("crash reports go", CrashRelay.autoSendSince(app))
        assertEquals("the age answer", age, AgeGate.state(app))
    }

    /** Exactly [kinds] are on, with all that the switches and their dialogs store. */
    private fun assertOnly(vararg kinds: HelpKind) {
        val relay = RelayPrefs(app)
        val crashes = HelpKind.CRASHES in kinds
        val stats = HelpKind.STATS in kinds
        val words = HelpKind.WORDS in kinds
        assertEquals(crashes, relay.autoSend)
        assertEquals(crashes, relay.consent)
        assertEquals(crashes, CrashRelay.autoSendSince(app) != null)
        assertEquals(stats, relay.logsAutoSend)
        assertEquals(if (stats) LogChoice.STATS_CONSENT_VERSION else 0, relay.logsStatsConsent)
        assertEquals(stats, InstallId.of(app).current() != null)
        assertEquals(words, relay.logsWords)
        assertEquals(if (words) LogChoice.WORDS_CONSENT_VERSION else 0, relay.logsWordsConsent)
        assertEquals(if (words) LogLevel.WORDS else if (stats) LogLevel.ANON else null, RelayLogs.level(app))
        assertEquals(AgeState.OLD_ENOUGH, AgeGate.state(app))
        assertEquals(AgeRule.MIN_AGE, relay.ageAsked)
        assertFalse("Debug mode", DebugPrefs(app).enabled)
        assertFalse(LogLevel.FULL in RelayLogs.sentLevels(app))
    }

    @Test
    fun `a fresh install goes through it with one tap for each page, and it never comes back`() {
        val controller = launch()
        val activity = controller.get()
        assertOn(WizardPage.KEYBOARD, activity)
        tap(activity, R.string.wizard_next)
        assertOn(WizardPage.LANGUAGES, activity)
        tap(activity, R.string.wizard_next)
        assertOn(WizardPage.FEEL, activity)
        tap(activity, R.string.wizard_next)
        assertOn(WizardPage.HELP, activity)
        assertNothingOn()
        agree(activity)
        assertNull("a dialog follows", ShadowDialog.getLatestDialog())
        assertOn(WizardPage.READY, activity)
        assertOnly(*HelpKind.entries.toTypedArray())
        tap(activity, R.string.common_done)
        assertHome(activity)
        focus(activity)
        assertHome(activity)
        assertHome(reopen(controller).get())
    }

    @Test
    fun `the page says what is sent before the button, ticks nothing, and offers no Debug mode`() {
        val activity = toHelp().get()
        for (text in listOf(R.string.wizard_help_crashes_text, R.string.wizard_help_stats_text, R.string.wizard_help_words_text, R.string.wizard_help_note)) {
            assertTrue(shows(activity, text))
        }
        assertTrue("a box before Choose", boxes(activity).isEmpty())
        assertFalse(texts(activity).any { "Debug" in it })
        tap(activity, R.string.wizard_help_choose)
        assertEquals(3, boxes(activity).size)
        assertTrue(boxes(activity).none { it.isChecked })
        assertFalse(button(activity, app.getString(R.string.wizard_help_agree_ticked, AgeRule.MIN_AGE)).isEnabled)
        assertNothingOn()
    }

    @Test
    fun `Not now is as large as the agree button and turns nothing on`() {
        val activity = toHelp().get()
        val yes = button(activity, app.getString(R.string.wizard_help_agree, AgeRule.MIN_AGE))
        val no = button(activity, app.getString(R.string.wizard_help_not_now))
        assertEquals(yes.width, no.width)
        assertEquals(yes.height, no.height)
        assertEquals(yes.textSize, no.textSize, 0f)
        tap(activity, R.string.wizard_help_not_now)
        assertOn(WizardPage.READY, activity)
        assertTrue(shows(activity, R.string.wizard_ready_not_sent))
        assertNothingOn()
    }

    @Test
    fun `Back, Home and closing the app on the help page turn nothing on`() {
        var controller = toHelp()
        back(controller.get())
        assertOn(WizardPage.FEEL, controller.get())
        assertNothingOn()
        tap(controller.get(), R.string.wizard_next)
        controller.pause().stop()
        assertNothingOn()
        controller.start().resume()
        controller = reopen(controller)
        assertOn(WizardPage.HELP, controller.get())
        assertNothingOn()
    }

    @Test
    fun `a double tap on Next does not answer the help page`() {
        val activity = launch().get()
        repeat(3) { tap(activity, R.string.wizard_next) }
        // At once, before the page was there long enough to be read.
        button(activity, app.getString(R.string.wizard_help_agree, AgeRule.MIN_AGE)).performClick()
        button(activity, app.getString(R.string.wizard_help_not_now)).performClick()
        idle()
        assertOn(WizardPage.HELP, activity)
        assertNothingOn()
    }

    /** Choose, these ticked, agreed: just they are on. */
    private fun choose(vararg kinds: HelpKind) {
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_choose)
        for (kind in kinds) box(activity, when (kind) {
            HelpKind.CRASHES -> R.string.wizard_help_crashes
            HelpKind.STATS -> R.string.wizard_help_stats
            HelpKind.WORDS -> R.string.wizard_help_words
        }).performClick()
        agreeTicked(activity)
        assertOn(WizardPage.READY, activity)
        assertOnly(*kinds)
    }

    @Test
    fun `chosen - only crash reports`() = choose(HelpKind.CRASHES)

    @Test
    fun `chosen - only the stats`() = choose(HelpKind.STATS)

    @Test
    fun `chosen - crash reports and the stats`() = choose(HelpKind.CRASHES, HelpKind.STATS)

    @Test
    fun `chosen - the stats and the words`() = choose(HelpKind.STATS, HelpKind.WORDS)

    @Test
    fun `chosen - all three`() = choose(HelpKind.CRASHES, HelpKind.STATS, HelpKind.WORDS)

    @Test
    fun `the corrected words go only on top of the stats`() {
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_choose)
        assertFalse(box(activity, R.string.wizard_help_words).isEnabled)
        box(activity, R.string.wizard_help_stats).performClick()
        assertTrue(box(activity, R.string.wizard_help_words).isEnabled)
        box(activity, R.string.wizard_help_words).performClick()
        box(activity, R.string.wizard_help_stats).performClick()
        assertFalse(box(activity, R.string.wizard_help_words).isChecked)
        assertFalse(box(activity, R.string.wizard_help_words).isEnabled)
        assertFalse(button(activity, app.getString(R.string.wizard_help_agree_ticked, AgeRule.MIN_AGE)).isEnabled)
        assertNothingOn()
        assertFalse("words alone", WizardConsents.agree(app, setOf(HelpKind.WORDS)) && RelayPrefs(app).logsWords)
    }

    @Test
    fun `leaving Choose without agreeing turns nothing on, and the ticks are gone`() {
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_choose)
        boxes(activity).forEach { it.performClick() }
        back(activity) // to the three cards
        assertTrue(boxes(activity).isEmpty())
        back(activity) // a page back
        assertNothingOn()
        tap(activity, R.string.wizard_next)
        assertTrue(boxes(activity).isEmpty())
        tap(activity, R.string.wizard_help_choose)
        assertTrue(boxes(activity).none { it.isChecked })
        boxes(activity).forEach { it.performClick() }
        tap(activity, R.string.wizard_help_not_now)
        assertNothingOn()
    }

    @Test
    fun `younger than the age keeps all off, and the page does not ask again`() {
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_choose)
        boxes(activity).forEach { it.performClick() }
        tap(activity, R.string.wizard_help_younger, AgeRule.MIN_AGE)
        assertOn(WizardPage.READY, activity)
        assertNothingOn(age = AgeState.YOUNGER)
        back(activity)
        assertTrue(app.getString(R.string.age_note_younger, AgeRule.MIN_AGE) in texts(activity))
        assertTrue(boxes(activity).isEmpty())
        assertFalse("still asks", texts(activity).contains(app.getString(R.string.wizard_help_agree, AgeRule.MIN_AGE)))
        assertFalse(WizardConsents.agree(app, HelpKind.entries.toSet()))
        assertNothingOn(age = AgeState.YOUNGER)
    }

    @Test
    fun `Google Play saying the user is too young is not overruled by the button`() {
        AgeGate.playSignal = PlayAgeSignal { true }
        val activity = toHelp().get()
        assertTrue(app.getString(R.string.age_note_play, AgeRule.MIN_AGE) in texts(activity))
        assertFalse(WizardConsents.agree(app, HelpKind.entries.toSet()))
        assertNothingOn(age = AgeState.PLAY_UNDER_AGE)
        tap(activity, R.string.wizard_next)
        assertOn(WizardPage.READY, activity)
    }

    @Test
    fun `All details shows the whole texts of the switches' dialogs`() {
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_details)
        val message = (ShadowDialog.getLatestDialog() as AlertDialog).findViewById<TextView>(android.R.id.message)!!.text.toString()
        for (text in listOf(R.string.crash_relay_consent_text, R.string.logs_stats_consent_text, R.string.logs_words_consent_text, R.string.logs_access)) {
            assertTrue(app.getString(text) in message)
        }
        assertNothingOn()
    }

    @Test
    fun `a rotation and a stopped process keep the page and the ticks`() {
        var controller = toHelp()
        tap(controller.get(), R.string.wizard_help_choose)
        box(controller.get(), R.string.wizard_help_crashes).performClick()
        controller.recreate()
        idle()
        assertTrue(box(controller.get(), R.string.wizard_help_crashes).isChecked)
        assertFalse(box(controller.get(), R.string.wizard_help_stats).isChecked)
        controller = processDeath(controller)
        assertOn(WizardPage.HELP, controller.get())
        assertTrue(box(controller.get(), R.string.wizard_help_crashes).isChecked)
        assertNothingOn()
        agreeTicked(controller.get())
        assertOnly(HelpKind.CRASHES)
        controller = processDeath(controller)
        assertOn(WizardPage.READY, controller.get())
        tap(controller.get(), R.string.common_done)
        assertHome(controller.get())
    }

    @Test
    fun `closed in the middle it goes on from the same page`() {
        val controller = launch()
        tap(controller.get(), R.string.wizard_next)
        assertOn(WizardPage.LANGUAGES, reopen(controller).get())
    }

    @Test
    fun `Back goes through the pages, and out of the first one`() {
        val controller = launch()
        val activity = controller.get()
        tap(activity, R.string.wizard_next)
        tap(activity, R.string.wizard_next)
        back(activity)
        assertOn(WizardPage.LANGUAGES, activity)
        back(activity)
        assertOn(WizardPage.KEYBOARD, activity)
        back(activity)
        assertHome(activity)
        assertHome(reopen(controller).get())
        assertNothingOn()
    }

    /** Left with Back from the page [steps] taps of Next after the first one: the help page is asked at the next start. */
    private fun leftWithBack(steps: Int) {
        FirstRunHelp.keyboardReadyForTests = true
        val controller = launch()
        val activity = controller.get()
        repeat(steps) { tap(activity, R.string.wizard_next) }
        repeat(steps + 1) { back(activity) }
        assertHome(activity)
        focus(activity) // still the same visit
        assertHome(activity)
        val next = reopen(controller)
        assertOn(WizardPage.HELP, next.get())
        assertNothingOn()
        tap(next.get(), R.string.wizard_help_not_now)
        assertHome(reopen(next).get())
        assertNothingOn()
    }

    @Test
    fun `left with Back on page 1, the help page is asked at the next start`() = leftWithBack(0)

    @Test
    fun `left with Back on page 2, the help page is asked at the next start`() = leftWithBack(1)

    @Test
    fun `left with Back on page 3, the help page is asked at the next start`() = leftWithBack(2)

    @Test
    fun `left with Back on page 4, the help page is asked at the next start`() = leftWithBack(3)

    @Test
    fun `closed on any page before the last, it still asks the help page`() {
        var controller = launch()
        for (page in listOf(WizardPage.KEYBOARD, WizardPage.LANGUAGES, WizardPage.FEEL)) {
            controller = reopen(controller)
            assertOn(page, controller.get())
            tap(controller.get(), R.string.wizard_next)
        }
        controller = reopen(controller)
        assertOn(WizardPage.HELP, controller.get())
        assertNothingOn()
    }

    /** The help page seen on two visits and left by [leave] each time: it counts as Not now, and nothing is on. */
    private fun seenTwice(leaveAgain: (SettingsActivity) -> Unit = {}, leave: (SettingsActivity) -> Unit) {
        FirstRunHelp.keyboardReadyForTests = true
        val first = toHelp()
        first.recreate() // turned: the same visit
        idle()
        assertOn(WizardPage.HELP, first.get())
        leave(first.get())
        val second = reopen(first)
        assertOn(WizardPage.HELP, second.get())
        leaveAgain(second.get())
        val third = reopen(second)
        assertHome(third.get())
        assertNothingOn()
        assertHome(reopen(third).get())
    }

    @Test
    fun `the help page closed on two visits is not asked again`() = seenTwice { }

    @Test
    fun `the help page left with Back on two visits is not asked again`() = seenTwice(
        // The second visit begins on the help page: one Back leaves it.
        leaveAgain = { activity ->
            back(activity)
            assertHome(activity)
        },
        // The first walked in from page 1: Back goes through its four pages.
        leave = { activity -> repeat(4) { back(activity) } },
    )

    /** A first visit left with Back on page 1: at the next start only the help page is asked. */
    private fun laterStart(): ActivityController<SettingsActivity> {
        FirstRunHelp.keyboardReadyForTests = true
        val first = launch()
        back(first.get())
        val next = reopen(first)
        assertOn(WizardPage.HELP, next.get())
        return next
    }

    /** One Back leaves, with the meaning it has on any page: nothing on, and the help page waits for a later start. */
    private fun oneBackLeaves(controller: ActivityController<SettingsActivity>) {
        back(controller.get())
        assertHome(controller.get())
        assertNothingOn()
        assertOn(WizardPage.HELP, reopen(controller).get())
    }

    @Test
    fun `at a later start one Back leaves the help page`() = oneBackLeaves(laterStart())

    @Test
    fun `at a later start one Back leaves, after a rotation too`() {
        val controller = laterStart()
        controller.recreate()
        idle()
        oneBackLeaves(controller)
    }

    @Test
    fun `at a later start one Back leaves, after a stopped process too`() = oneBackLeaves(processDeath(laterStart()))

    @Test
    fun `at a later start Back goes to the pages of this visit, and no further`() {
        var controller = laterStart()
        tap(controller.get(), R.string.wizard_help_not_now)
        assertOn(WizardPage.READY, controller.get())
        controller = processDeath(controller)
        back(controller.get())
        assertOn(WizardPage.HELP, controller.get())
        back(controller.get())
        assertHome(controller.get())
    }

    @Test
    fun `a visit that goes on in the middle starts its Back there`() {
        val first = launch()
        tap(first.get(), R.string.wizard_next)
        tap(first.get(), R.string.wizard_next)
        val next = reopen(first)
        assertOn(WizardPage.FEEL, next.get())
        tap(next.get(), R.string.wizard_next)
        back(next.get())
        assertOn(WizardPage.FEEL, next.get())
        back(next.get())
        assertHome(next.get())
    }

    @Test
    fun `leaving the pages before the help page does not count`() {
        FirstRunHelp.keyboardReadyForTests = true
        var controller = launch()
        repeat(4) { controller = reopen(controller) }
        assertOn(WizardPage.KEYBOARD, controller.get())
        back(controller.get())
        assertOn(WizardPage.HELP, reopen(controller).get())
    }

    @Test
    fun `after Not now it never asks again, from the boxes too`() {
        FirstRunHelp.keyboardReadyForTests = true
        val controller = toHelp()
        tap(controller.get(), R.string.wizard_help_choose)
        tap(controller.get(), R.string.wizard_help_not_now)
        assertOn(WizardPage.READY, controller.get())
        assertHome(reopen(controller).get())
        assertNothingOn()
    }

    @Test
    fun `left with Back it stays away on this visit, turned or not, and asks when the app is opened again`() {
        FirstRunHelp.keyboardReadyForTests = true
        val controller = launch()
        back(controller.get())
        controller.recreate()
        idle()
        focus(controller.get())
        assertHome(controller.get())
        controller.pause().stop().start().resume()
        focus(controller.get())
        assertOn(WizardPage.HELP, controller.get())
    }

    @Test
    fun `left with Back while the keyboard is off, it asks once the keyboard is on`() {
        val controller = launch()
        back(controller.get())
        val next = reopen(controller)
        assertHome(next.get())
        FirstRunHelp.keyboardReadyForTests = true
        assertOn(WizardPage.HELP, reopen(next).get())
    }

    @Test
    fun `the live keyboard shows the letters of the first language that is on`() {
        applyScreen(Device.PHONE, Look.LIGHT) // a short window has no live keyboard
        val activity = launch().get()
        tap(activity, R.string.wizard_next)
        LanguagesUi.languages(app).apply {
            setOn("ru", true)
            setOrder(listOf("ru", "en"))
        }
        tap(activity, R.string.wizard_next)
        assertOn(WizardPage.FEEL, activity)
        assertTrue("no Russian letters", texts(activity).any { it.equals("й", ignoreCase = true) })
        assertFalse("English letters", texts(activity).any { it.equals("q", ignoreCase = true) })
    }

    @Test
    fun `the last page puts the cursor into its field once the keyboard is chosen`() {
        applyScreen(Device.PHONE, Look.LIGHT) // in a short window the keyboard would cover the page
        fun fieldFocused(activity: SettingsActivity) =
            descendants(activity.window.decorView).filterIsInstance<EditText>().first { it.isShown }.isFocused
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_not_now)
        assertFalse("the field is focused with another keyboard", fieldFocused(activity))
        back(activity)
        FirstRunHelp.keyboardReadyForTests = true
        tap(activity, R.string.wizard_help_not_now)
        assertOn(WizardPage.READY, activity)
        assertTrue("the field is not focused", fieldFocused(activity))
    }

    @Test
    fun `the keyboard page notices by itself that the keyboard is on`() {
        val activity = launch().get()
        assertTrue(shows(activity, R.string.wizard_keyboard_turn_on))
        assertFalse(button(activity, app.getString(R.string.wizard_keyboard_choose)).isEnabled)
        FirstRunHelp.keyboardReadyForTests = true
        focus(activity)
        assertTrue(texts(activity).any { app.getString(R.string.wizard_keyboard_chosen) in it })
        assertFalse(shows(activity, R.string.wizard_keyboard_turn_on))
        assertFalse(shows(activity, R.string.wizard_keyboard_choose))
    }

    /** Android's picker as it is: a dialog that takes the focus; closed, the focus comes back. */
    private var picks = 0

    /** On page 1, "Turn on" tapped: Android's list of keyboards is over the wizard. */
    private fun inKeyboardList(): ActivityController<SettingsActivity> {
        FirstRunHelp.keyboardEnabledForTests = false
        val controller = launch()
        FirstRunHelp.pickerForTests = {
            picks++
            open.last().get().onWindowFocusChanged(false)
        }
        tap(controller.get(), R.string.wizard_keyboard_turn_on)
        assertEquals(Settings.ACTION_INPUT_METHOD_SETTINGS, shadowOf(controller.get()).nextStartedActivity.action)
        controller.get().onWindowFocusChanged(false)
        controller.pause().stop()
        return controller
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** What the wizard started by itself since the last look, or null. */
    private fun started(activity: SettingsActivity): Intent? = shadowOf(activity).nextStartedActivity

    private fun returned(controller: ActivityController<SettingsActivity>) {
        controller.start().resume()
        focus(controller.get())
        pass(3_000)
    }

    @Test
    fun `turned on in Android's list, the wizard comes back by itself, once`() {
        val activity = inKeyboardList().get()
        pass(20_000)
        assertNull("came back before the keyboard was on", started(activity))
        FirstRunHelp.keyboardEnabledForTests = true
        pass(KeyboardWatch.EVERY_MS)
        val back = checkNotNull(started(activity)) { "did not come back" }
        assertEquals(SettingsActivity::class.java.name, back.component?.className)
        // To the wizard as it stands, in its own task: no second screen.
        assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP, back.flags)
        pass(KeyboardWatch.LIMIT_MS)
        assertNull("came back twice", started(activity))
    }

    /** The first page's words for those who came back from Android's list with the keyboard still off (#1243). */
    private fun hinted(activity: SettingsActivity) = texts(activity).any { app.getString(R.string.keyboard_list_switch) in it }

    @Test
    fun `back from Android's list with the keyboard off, the page says what to tap there`() {
        FirstRunHelp.keyboardEnabledForTests = false
        assertFalse("said before the list was opened", hinted(launch().get()))
        val controller = inKeyboardList()
        returned(controller)
        assertTrue("nothing said", hinted(controller.get()))
        controller.recreate()
        idle()
        assertTrue("gone after a turn of the screen", hinted(controller.get()))
        val next = processDeath(controller)
        assertTrue("gone after the process was stopped", hinted(next.get()))
        // A tap on the name opens the app again, as a second screen.
        assertTrue("not on the screen the name opens", hinted(launch().get()))
        FirstRunHelp.keyboardEnabledForTests = true
        focus(next.get())
        assertFalse("still said with the keyboard on", hinted(next.get()))
        FirstRunHelp.keyboardEnabledForTests = false
        focus(next.get())
        assertFalse("said again without a visit to the list", hinted(next.get()))
    }

    @Test
    fun `each button that opens Android's list says over it what to tap`() {
        FirstRunHelp.keyboardEnabledForTests = false
        FirstRunHelp.wizard(app).finish() // the home list stays
        // Every button of the screens that leads to the list; the move's own way is in AppMoveTest.
        val buttons = listOf(
            SettingsPage.WIZARD to listOf(R.string.wizard_keyboard_turn_on),
            SettingsPage.WIZARD to listOf(R.string.wizard_ready_turn_on, R.string.wizard_keyboard_turn_on),
            SettingsPage.TUTORIAL to listOf(R.string.home_enable_keyboard),
            null to listOf(R.string.home_enable_keyboard),
        )
        for ((page, labels) in buttons) {
            ShadowToast.reset()
            WizardUi.listOpened = false
            WizardUi.open(if (labels.size > 1) WizardPage.READY else WizardPage.KEYBOARD)
            val activity = launch().get()
            if (page != null) activity.open(page)
            idle()
            assertEquals("said before the tap", 0, ShadowToast.shownToastCount())
            labels.forEach { tap(activity, it) }
            assertEquals("$page", Settings.ACTION_INPUT_METHOD_SETTINGS, started(activity)?.action)
            assertEquals("$page", app.getString(R.string.keyboard_list_switch), ShadowToast.getTextOfLatestToast())
            assertEquals("$page", Toast.LENGTH_LONG, ShadowToast.getLatestToast().duration)
        }
    }

    @Test
    fun `nothing else opens Android's list of keyboards by itself`() {
        val users = listOf("src/main", "src/full", "src/play").flatMap { File(it).walk().toList() }
            .filter { it.extension == "kt" && "ACTION_INPUT_METHOD_SETTINGS" in it.readText() }.map { it.name }
        assertEquals(listOf("KeyboardList.kt"), users)
    }

    @Test
    fun `back from Android's list with the keyboard off, the home page and the tutorial say it too`() {
        FirstRunHelp.keyboardEnabledForTests = false
        FirstRunHelp.wizard(app).finish() // the first steps are over: a tap on the name leads home
        val first = launch()
        assertHome(first.get())
        assertFalse("said before the list was opened", hinted(first.get()))
        tap(first.get(), R.string.home_enable_keyboard)
        first.get().onWindowFocusChanged(false)
        first.pause().stop()
        val second = launch().get()
        assertHome(second)
        assertTrue("not on the screen the name opens", hinted(second))
        returned(first)
        assertTrue("not on the home page after Back", hinted(first.get()))
        first.get().open(SettingsPage.TUTORIAL)
        idle()
        assertTrue("not on the tutorial page", hinted(first.get()))
    }

    @Test
    fun `turned on from the home page, the words do not come back without a new visit`() {
        FirstRunHelp.keyboardEnabledForTests = false
        FirstRunHelp.wizard(app).finish()
        val controller = launch()
        tap(controller.get(), R.string.home_enable_keyboard)
        controller.get().open(SettingsPage.THEMES) // a page that says nothing about the keyboard
        idle()
        controller.get().onWindowFocusChanged(false)
        controller.pause().stop()
        FirstRunHelp.keyboardEnabledForTests = true
        returned(controller)
        controller.get().onWindowFocusChanged(false)
        controller.pause().stop()
        FirstRunHelp.keyboardEnabledForTests = false
        returned(controller)
        WizardUi.open(WizardPage.KEYBOARD)
        controller.get().open(SettingsPage.WIZARD)
        idle()
        assertOn(WizardPage.KEYBOARD, controller.get())
        assertFalse("said without a visit to the list", hinted(controller.get()))
    }

    @Test
    fun `with the keyboard on already, the list opens without a word`() {
        FirstRunHelp.wizard(app).finish()
        FirstRunHelp.keyboardEnabledForTests = true
        val activity = launch().get()
        tap(activity, R.string.home_enable_keyboard)
        assertEquals(Settings.ACTION_INPUT_METHOD_SETTINGS, started(activity)?.action)
        assertEquals(0, ShadowToast.shownToastCount())
    }

    @Test
    fun `it does not come back when the person came back before, or left the wizard`() {
        val controller = inKeyboardList()
        returned(controller)
        FirstRunHelp.keyboardEnabledForTests = true
        pass(10_000)
        assertNull("the watch went on after Back", started(controller.get()))
        assertEquals(0, picks)
        back(controller.get())
        assertHome(controller.get())
        pass(10_000)
        focus(controller.get())
        pass(3_000)
        assertNull(started(controller.get()))
        assertEquals("a picker outside the wizard", 0, picks)
    }

    @Test
    fun `it does not come back once the screen was closed`() {
        val controller = inKeyboardList()
        controller.destroy()
        open -= controller
        FirstRunHelp.keyboardEnabledForTests = true
        pass(10_000)
        assertNull(started(controller.get()))
    }

    @Test
    fun `it does not come back after the watch ended, and Back still leads on`() {
        val controller = inKeyboardList()
        pass(KeyboardWatch.LIMIT_MS + KeyboardWatch.EVERY_MS)
        FirstRunHelp.keyboardEnabledForTests = true
        pass(10_000)
        assertNull(started(controller.get()))
        returned(controller)
        assertOn(WizardPage.KEYBOARD, controller.get())
        assertEquals(1, picks)
    }

    @Test
    fun `back with the keyboard on, the picker opens by itself, once, turned or not`() {
        val controller = inKeyboardList()
        FirstRunHelp.keyboardEnabledForTests = true
        returned(controller)
        assertEquals(1, picks)
        focus(controller.get()) // closed without a choice
        pass(3_000)
        controller.recreate()
        focus(controller.get())
        pass(3_000)
        assertEquals(1, picks)
        assertOn(WizardPage.KEYBOARD, controller.get())
        assertTrue(button(controller.get(), app.getString(R.string.wizard_keyboard_choose)).isEnabled)
        tap(controller.get(), R.string.wizard_keyboard_choose)
        assertEquals("the button", 2, picks)
    }

    @Test
    fun `turned right after the return, the picker still opens once`() {
        val controller = inKeyboardList()
        FirstRunHelp.keyboardEnabledForTests = true
        controller.start().resume()
        focus(controller.get())
        controller.recreate()
        focus(controller.get())
        pass(3_000)
        assertEquals(1, picks)
    }

    @Test
    fun `a picker Android ignored is asked for once more, one closed at once is not`() {
        var controller = inKeyboardList()
        FirstRunHelp.pickerForTests = { picks++ } // nothing appears: the focus stays
        FirstRunHelp.keyboardEnabledForTests = true
        returned(controller)
        pass(10_000)
        assertEquals(2, picks)
        controller.pause().stop().destroy()
        open -= controller

        WizardUi.open(WizardPage.KEYBOARD)
        picks = 0
        controller = inKeyboardList()
        FirstRunHelp.keyboardEnabledForTests = true
        controller.start().resume()
        focus(controller.get())
        pass(SettingsActivity.PICKER_AFTER_MS)
        focus(controller.get())
        pass(10_000)
        assertEquals(1, picks)
    }

    @Test
    fun `no picker when Typegrain is chosen already, or was not turned on`() {
        val controller = inKeyboardList()
        returned(controller)
        assertEquals("not turned on", 0, picks)
        FirstRunHelp.keyboardEnabledForTests = true
        FirstRunHelp.keyboardReadyForTests = true
        focus(controller.get())
        pass(3_000)
        assertEquals("chosen already", 0, picks)
        assertOn(WizardPage.KEYBOARD, controller.get())
    }

    @Test
    fun `the process stopped while Android's list is open, Back leads to page 1 and the picker`() {
        val stopped = inKeyboardList()
        val saved = Bundle()
        stopped.saveInstanceState(saved).destroy()
        open -= stopped
        WizardUi.open(WizardPage.KEYBOARD) // what was only in memory is gone
        FirstRunHelp.keyboardEnabledForTests = true
        pass(10_000)
        assertNull(started(stopped.get()))
        val controller = launch(saved = saved)
        pass(3_000)
        assertOn(WizardPage.KEYBOARD, controller.get())
        assertEquals(1, picks)
    }

    private val jobs: JobScheduler get() = app.getSystemService(JobScheduler::class.java)
    private fun waitingJob(): JobInfo? = jobs.getPendingJob(KeyboardWatchJob.ID)

    /** The system runs the job. No message of the timer runs before it, as in an app that was frozen. */
    private fun runJob() {
        Robolectric.buildService(KeyboardWatchJob::class.java).create().get().onStartJob(null)
    }

    @Test
    fun `a job watches Android's list of turned-on keyboards while it is open`() {
        inKeyboardList()
        val job = checkNotNull(waitingJob()) { "no job" }
        assertEquals(Settings.Secure.getUriFor(Settings.Secure.ENABLED_INPUT_METHODS), job.triggerContentUris!!.single().uri)
        assertTrue("slow to run: ${job.triggerContentMaxDelay}", job.triggerContentMaxDelay <= 1_000)
        val service = app.packageManager.getServiceInfo(ComponentName(app, KeyboardWatchJob::class.java), 0)
        assertFalse(service.exported)
        assertEquals("android.permission.BIND_JOB_SERVICE", service.permission)
    }

    @Test
    fun `frozen in Android's list, the job brings the wizard back, once`() {
        val activity = inKeyboardList().get()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(70))
        FirstRunHelp.keyboardEnabledForTests = true
        runJob()
        assertEquals(SettingsActivity::class.java.name, started(activity)?.component?.className)
        assertNull("the job stayed", waitingJob())
        runJob()
        pass(KeyboardWatch.LIMIT_MS)
        assertNull("came back twice", started(activity))
    }

    @Test
    fun `back by the timer, the job is cancelled and brings nothing more`() {
        val activity = inKeyboardList().get()
        FirstRunHelp.keyboardEnabledForTests = true
        pass(KeyboardWatch.EVERY_MS)
        assertNotNull(started(activity))
        assertNull(waitingJob())
        runJob()
        assertNull(started(activity))
    }

    @Test
    fun `another keyboard turned on in the list, the job waits on`() {
        val activity = inKeyboardList().get()
        jobs.cancel(KeyboardWatchJob.ID) // it ran, and a job on a content URI runs once
        runJob()
        assertNull(started(activity))
        assertNotNull("nothing watches any more", waitingJob())
        FirstRunHelp.keyboardEnabledForTests = true
        runJob()
        assertNotNull(started(activity))
    }

    @Test
    fun `the job is cancelled when the person came back or the screen was closed, and brings nothing back`() {
        var controller = inKeyboardList()
        returned(controller)
        assertNull("came back by themselves", waitingJob())
        FirstRunHelp.keyboardEnabledForTests = true
        runJob()
        assertNull(started(controller.get()))
        back(controller.get()) // out of the wizard, for good
        runJob()
        assertNull("after the person left", started(controller.get()))
        controller.pause().stop().destroy()
        open -= controller

        WizardUi.open(WizardPage.KEYBOARD)
        FirstRunPrefs(app).apply { state = HelpStep.State.PENDING; logsOffer = LogsOffer.State.PENDING; tutorial = TutorialStep.State.PENDING; wizardPage = null }
        controller = inKeyboardList()
        assertNotNull(waitingJob())
        controller.destroy()
        open -= controller
        assertNull("the screen is gone", waitingJob())
        FirstRunHelp.keyboardEnabledForTests = true
        runJob()
        assertNull(started(controller.get()))
    }

    @Test
    fun `the job brings nothing back after the watch's time, and a stopped process's job does nothing`() {
        val activity = inKeyboardList().get()
        ShadowSystemClock.advanceBy(Duration.ofMillis(KeyboardWatch.LIMIT_MS + 1))
        FirstRunHelp.keyboardEnabledForTests = true
        runJob()
        assertNull("too late", started(activity))
        assertNull(waitingJob())
        // Nothing waits, as in a process the job started anew: it schedules no other.
        runJob()
        assertNull(waitingJob())
        assertNull(started(activity))
    }

    @Test
    fun `closed on page 1 after the keyboard was chosen, the phone's languages are still set`() {
        RuntimeEnvironment.setQualifiers("+ru-rRU")
        val controller = launch()
        FirstRunHelp.keyboardReadyForTests = true // by the wizard's own first page
        val again = reopen(controller).get()
        tap(again, R.string.wizard_next)
        assertEquals(listOf("ru", "en"), KeyboardLanguages(app).enabled().map { it.id })
    }

    @Test
    fun `a keyboard in use before the wizard keeps its languages, also after it was closed`() {
        RuntimeEnvironment.setQualifiers("+ru-rRU")
        FirstRunHelp.keyboardReadyForTests = true
        val again = reopen(launch()).get()
        tap(again, R.string.wizard_next)
        assertNull(TypingPrefs(app).languages)
    }

    /** A second tap at once, on what the first one brought to the same place. */
    private fun atOnce(activity: SettingsActivity, label: Int) {
        button(activity, app.getString(label)).performClick()
        idle()
    }

    @Test
    fun `a double tap on Next does not skip a page`() {
        val activity = launch().get()
        tap(activity, R.string.wizard_next)
        atOnce(activity, R.string.wizard_next)
        assertOn(WizardPage.LANGUAGES, activity)
        tap(activity, R.string.wizard_next)
        assertOn(WizardPage.FEEL, activity)
    }

    @Test
    fun `a double tap on Not now does not press Done`() {
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_not_now)
        atOnce(activity, R.string.common_done)
        assertOn(WizardPage.READY, activity)
        tap(activity, R.string.common_done)
        assertHome(activity)
    }

    @Test
    fun `a double tap on the header's arrow goes back one page`() {
        val activity = launch().get()
        tap(activity, R.string.wizard_next)
        tap(activity, R.string.wizard_next)
        fun arrow() = descendants(activity.window.decorView).filterIsInstance<TextView>()
            .first { it.contentDescription == app.getString(R.string.activity_back) }
        settle()
        arrow().performClick()
        arrow().performClick()
        idle()
        assertOn(WizardPage.LANGUAGES, activity)
    }

    /** Both log switches on from before the stats' consent had a version (#890): the words agreed to, nothing sent. */
    private fun statsAskedAgain() = RelayPrefs(app).run {
        logsAutoSend = true
        logsWords = true
        logsWordsConsent = LogChoice.WORDS_CONSENT_VERSION
    }

    @Test
    fun `only the stats ticked, the words left on from before do not go`() {
        statsAskedAgain()
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_choose)
        box(activity, R.string.wizard_help_stats).performClick()
        agreeTicked(activity)
        assertOnly(HelpKind.STATS)
        assertEquals(setOf(LogLevel.ANON), RelayLogs.sentLevels(app))
    }

    @Test
    fun `Not now switches off what was left on from before and is not sent`() {
        statsAskedAgain()
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_not_now)
        assertFalse(RelayPrefs(app).logsAutoSend)
        assertFalse(RelayPrefs(app).logsWords)
    }

    @Test
    fun `Not now keeps what the page showed as on`() {
        WizardConsents.agree(app, setOf(HelpKind.STATS, HelpKind.WORDS))
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_not_now)
        assertEquals(setOf(LogLevel.ANON, LogLevel.WORDS), RelayLogs.sentLevels(app))
        assertTrue(RelayLogs.wordsSent(app))
    }

    @Test
    fun `a new phone starts with its own languages, one in use keeps its own`() {
        RuntimeEnvironment.setQualifiers("+ru-rRU")
        tap(launch().get(), R.string.wizard_next)
        assertEquals(listOf("ru", "en"), KeyboardLanguages(app).enabled().map { it.id })
        val activity = open.last().get()
        switchOf(activity, KeyboardLanguages(app).available().single { it.id == "he" }.name).performClick()
        idle()
        assertEquals(listOf("ru", "en", "he"), KeyboardLanguages(app).enabled().map { it.id })

        freshInstall()
        TypingPrefs(app).languages = null
        FirstRunHelp.keyboardReadyForTests = true
        tap(launch().get(), R.string.wizard_next)
        assertNull("the languages of a keyboard in use were changed", TypingPrefs(app).languages)
    }

    /** Neither first sentence that says nothing is sent yet, on the page and under Choose. */
    private fun assertNoNothingSent() {
        val activity = toHelp().get()
        assertFalse(texts(activity).toString(), shows(activity, R.string.wizard_help_intro))
        tap(activity, R.string.wizard_help_choose)
        assertFalse(texts(activity).toString(), shows(activity, R.string.wizard_help_choose_intro))
    }

    @Test
    fun `with a kind already sent, the help page does not say nothing is sent yet`() {
        RelayLogs.setStats(app, true)
        assertNoNothingSent()
    }

    @Test
    fun `with Debug mode's full log sent, the help page does not say nothing is sent yet`() {
        DebugPrefs(app).enabled = true
        RelayPrefs(app).logsFullConsent = LogChoice.FULL_CONSENT_VERSION
        if (Distribution.DEBUG_MODE) {
            assertNoNothingSent()
        } else {
            // The Play build has no Debug mode: no full log goes, and the page may say so.
            assertFalse(LogLevel.FULL in RelayLogs.sentLevels(app))
            assertTrue(shows(toHelp().get(), R.string.wizard_help_intro))
        }
    }

    @Test
    fun `on a first start, and with a switch whose consent is asked again, nothing is sent yet`() {
        RelayPrefs(app).logsAutoSend = true
        val activity = toHelp().get()
        assertTrue(shows(activity, R.string.wizard_help_intro))
        tap(activity, R.string.wizard_help_choose)
        assertTrue(shows(activity, R.string.wizard_help_choose_intro))
    }

    /** Sound and vibration off on page 3, then [between], then on: the strengths set before are back. */
    private fun strengthsComeBack(between: (ActivityController<SettingsActivity>) -> ActivityController<SettingsActivity>) {
        SoundPrefs(app).volumePct = 80
        StylePrefs.save(app, StylePrefs.load(app).copy(hapticPct = 90))
        var controller = launch()
        tap(controller.get(), R.string.wizard_next)
        tap(controller.get(), R.string.wizard_next)
        fun flip() = listOf(R.string.wizard_feel_sound, R.string.wizard_feel_vibration).forEach {
            switchOf(controller.get(), app.getString(it)).performClick()
            idle()
        }
        flip()
        assertEquals(0, SoundPrefs(app).volumePct)
        assertEquals(0, StylePrefs.load(app).hapticPct)
        controller = between(controller)
        flip()
        assertEquals(80, SoundPrefs(app).volumePct)
        assertEquals(90, StylePrefs.load(app).hapticPct)
    }

    @Test
    fun `strengths come back after a rotation or a stopped process`() = strengthsComeBack { processDeath(it) }

    @Test
    fun `strengths come back after Next and Back`() = strengthsComeBack {
        tap(it.get(), R.string.wizard_next)
        back(it.get())
        it
    }

    private fun sizeChosen(activity: SettingsActivity): String? =
        descendants(activity.window.decorView).filterIsInstance<MaterialButtonToggleGroup>().single { it.isShown }.let { row ->
            row.findViewById<Button>(row.checkedButtonId)?.text?.toString()
        }

    /** Page 3 from a fresh wizard. */
    private fun toFeel(): SettingsActivity {
        val activity = launch().get()
        tap(activity, R.string.wizard_next)
        tap(activity, R.string.wizard_next)
        return activity
    }

    private fun heightNotOffered(height: Int) {
        StylePrefs.save(app, StylePrefs.load(app).copy(heightPct = height))
        val activity = toFeel()
        assertNull(sizeChosen(activity))
        tap(activity, R.string.wizard_next)
        assertEquals(height, StylePrefs.load(app).heightPct)
        back(activity)
        assertNull(sizeChosen(activity))
        tap(activity, R.string.wizard_feel_size_standard)
        assertEquals(100, StylePrefs.load(app).heightPct)
        assertEquals(app.getString(R.string.wizard_feel_size_standard), sizeChosen(activity))
    }

    @Test
    fun `a height of 107 has no size chosen, and a tap sets one`() = heightNotOffered(107)

    @Test
    fun `a height of 125 has no size chosen, and a tap sets one`() = heightNotOffered(125)

    @Test
    fun `an offered height is shown as chosen`() {
        StylePrefs.save(app, StylePrefs.load(app).copy(heightPct = 115))
        assertEquals(app.getString(R.string.wizard_feel_size_large), sizeChosen(toFeel()))
    }

    @Test
    fun `odd strengths are on, stay when left alone and come back after off and on`() {
        SoundPrefs(app).volumePct = 37
        StylePrefs.save(app, StylePrefs.load(app).copy(hapticPct = 93))
        val activity = toFeel()
        tap(activity, R.string.wizard_next)
        assertEquals(37, SoundPrefs(app).volumePct)
        assertEquals(93, StylePrefs.load(app).hapticPct)
        back(activity)
        listOf(R.string.wizard_feel_sound, R.string.wizard_feel_vibration).forEach {
            val row = switchOf(activity, app.getString(it))
            assertTrue(row.isChecked)
            row.performClick()
            row.performClick()
            idle()
        }
        assertEquals(37, SoundPrefs(app).volumePct)
        assertEquals(93, StylePrefs.load(app).hapticPct)
    }

    /** The last page's own line, with Debug mode's full log going out. */
    @Test
    fun `the last page names the full log that is sent`() {
        DebugPrefs(app).enabled = true
        RelayPrefs(app).logsFullConsent = LogChoice.FULL_CONSENT_VERSION
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_not_now)
        assertOn(WizardPage.READY, activity)
        assertEquals(!Distribution.DEBUG_MODE, shows(activity, R.string.wizard_ready_not_sent))
        assertEquals(Distribution.DEBUG_MODE, shows(activity, R.string.wizard_ready_debug_on))
    }

    /** Under Choose, [leave] returns to the three cards with nothing ticked; returns the screen then. */
    private fun backToCards(activity: SettingsActivity, leave: (SettingsActivity) -> Unit) {
        leave(activity)
        assertOn(WizardPage.HELP, activity)
        assertTrue("boxes still shown", boxes(activity).isEmpty())
        tap(activity, R.string.wizard_help_choose)
        assertTrue("a tick stayed", boxes(activity).none { it.isChecked })
        leave(activity)
        assertNothingOn()
    }

    private fun arrowBack(activity: SettingsActivity) {
        settle()
        descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.isShown && it.text.toString() == "←" }.performClick()
        idle()
    }

    private fun chooseAndTick(activity: SettingsActivity) {
        tap(activity, R.string.wizard_help_choose)
        box(activity, R.string.wizard_help_stats).performClick()
        idle()
    }

    @Test
    fun `Back under Choose returns to the cards first, on a visit that began there too`() {
        val activity = laterStart().get()
        chooseAndTick(activity)
        backToCards(activity, ::back)
        back(activity)
        assertHome(activity)
    }

    @Test
    fun `the arrow under Choose returns to the cards first`() {
        val activity = laterStart().get()
        chooseAndTick(activity)
        backToCards(activity, ::arrowBack)
        arrowBack(activity)
        assertHome(activity)
    }

    @Test
    fun `Back under Choose returns to the cards after a stopped process, then goes a page back`() {
        var controller = toHelp()
        chooseAndTick(controller.get())
        controller = processDeath(controller)
        backToCards(controller.get(), ::back)
        back(controller.get())
        assertOn(WizardPage.FEEL, controller.get())
    }

    @Test
    fun `the help page names a kind already sent and the full log together`() {
        RelayLogs.setStats(app, true)
        RelayPrefs(app).logsStatsConsent = LogChoice.STATS_CONSENT_VERSION
        DebugPrefs(app).enabled = true
        RelayPrefs(app).logsFullConsent = LogChoice.FULL_CONSENT_VERSION
        val activity = toHelp().get()
        val some = app.getString(R.string.wizard_help_intro_some_on)
        val both = some + " " + app.getString(R.string.wizard_help_intro_also_debug)
        assertTrue(texts(activity).toString(), (if (Distribution.DEBUG_MODE) both else some) in texts(activity))
    }

    @Test
    fun `sound, vibration, size and skin are saved, and the live keyboard shows only there`() {
        val activity = launch().get()
        tap(activity, R.string.wizard_next)
        tap(activity, R.string.wizard_next)
        assertTrue(switchOf(activity, app.getString(R.string.wizard_feel_sound)).isChecked)
        assertTrue(switchOf(activity, app.getString(R.string.wizard_feel_vibration)).isChecked)
        switchOf(activity, app.getString(R.string.wizard_feel_sound)).performClick()
        switchOf(activity, app.getString(R.string.wizard_feel_vibration)).performClick()
        tap(activity, R.string.wizard_feel_size_large)
        assertEquals(0, SoundPrefs(app).volumePct)
        val skin = WIZARD_SKINS.first()
        val name = app.getString(skin.name)
        descendants(activity.window.decorView).first { it.isClickable && it.contentDescription == name }.performClick()
        idle()
        StylePrefs.load(app).let {
            assertEquals(0, it.hapticPct)
            assertEquals(WIZARD_SIZES.last(), it.heightPct)
            assertTrue(it.wears(skin))
        }
        val standard = app.getString(R.string.wizard_feel_skin_standard)
        descendants(activity.window.decorView).first { it.isClickable && it.contentDescription == standard }.performClick()
        idle()
        assertEquals(KeyboardStyle().copy(hapticPct = 0, heightPct = WIZARD_SIZES.last()), StylePrefs.load(app))
        switchOf(activity, app.getString(R.string.wizard_feel_sound)).performClick()
        assertEquals(SoundPrefs.DEFAULT_VOLUME, SoundPrefs(app).volumePct)
        assertTrue("a skin of the wizard would download a font", WIZARD_SKINS.none { it.font.font.downloadable })
    }

    @Test
    fun `the last page has a field to try, and leads to the setup while the keyboard is off`() {
        val activity = toHelp().get()
        tap(activity, R.string.wizard_help_not_now)
        assertNotNull(descendants(activity.window.decorView).filterIsInstance<EditText>().firstOrNull { it.isShown })
        assertTrue(shows(activity, R.string.wizard_ready_not_keyboard))
        tap(activity, R.string.wizard_ready_turn_on)
        assertOn(WizardPage.KEYBOARD, activity)
    }

    @Test
    fun `a build without a relay has no help page`() {
        CrashRelay.urlForTests = null
        val activity = launch().get()
        repeat(3) { tap(activity, R.string.wizard_next) }
        assertOn(WizardPage.READY, activity)
        assertFalse(shows(activity, R.string.wizard_ready_not_sent))
    }

    @Test
    fun `About opens it again and it returns there, without touching what is on`() {
        FirstRunHelp.wizard(app).finish()
        FirstRunHelp.keyboardReadyForTests = true
        WizardConsents.agree(app, setOf(HelpKind.STATS))
        val id = InstallId.of(app).current()
        val activity = launch(SettingsPage.ABOUT).get()
        val row = descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == app.getString(R.string.wizard_again) }
        generateSequence<android.view.View>(row) { it.parent as? android.view.View }.first { it.isClickable }.performClick()
        idle()
        assertOn(WizardPage.KEYBOARD, activity)
        repeat(3) { tap(activity, R.string.wizard_next) }
        tap(activity, R.string.wizard_help_not_now)
        assertOnly(HelpKind.STATS)
        assertEquals(id, InstallId.of(app).current())
        back(activity)
        agree(activity)
        assertOnly(*HelpKind.entries.toTypedArray())
        back(activity)
        assertTrue("all on, nothing to ask", shows(activity, R.string.wizard_help_all_on))
        repeat(2) { if (!shows(activity, R.string.common_done)) tap(activity, R.string.wizard_next) }
        tap(activity, R.string.common_done)
        assertTrue(shows(activity, R.string.wizard_again))
    }

    @Test
    fun `an install in use, and a link, never bring it up`() {
        assertFalse(SettingsPage.WIZARD.linkable)
        launch(SettingsPage.THEMES).get().let { assertFalse(shows(it, R.string.wizard_keyboard_title)) }
        launch(SettingsPage.WIZARD).get().let { assertOn(WizardPage.KEYBOARD, it) } // the home list, where a fresh install's opens
        FirstRunHelp.wizard(app).finish()
        FirstRunHelp.keyboardReadyForTests = true
        assertHome(launch(SettingsPage.WIZARD).get())
        assertHome(launch().get())
    }

    @Test
    fun `an old install whose logs step still waited gets the help page once`() {
        FirstRunPrefs(app).apply {
            state = HelpStep.State.DONE
            tutorial = TutorialStep.State.DONE
        }
        val controller = launch()
        assertHome(controller.get())
        FirstRunHelp.keyboardReadyForTests = true
        focus(controller.get())
        assertOn(WizardPage.HELP, controller.get())
        tap(controller.get(), R.string.wizard_help_not_now)
        assertNothingOn()
        assertHome(reopen(controller).get())
    }
}
