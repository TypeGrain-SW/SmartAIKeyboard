package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController

/** The tutorial (#114): once by itself on a fresh install, before the keyboard is turned on, and again from About. */
@RunWith(RobolectricTestRunner::class)
class TutorialTest {

    private class MemoryStore : TutorialStep.Store {
        override var tutorial: TutorialStep.State? = null
    }

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val open = mutableListOf<ActivityController<SettingsActivity>>()

    @Before
    fun freshInstall() {
        FirstRunHelp.keyboardReadyForTests = false
        FirstRunPrefs(app).apply {
            state = HelpStep.State.PENDING
            logsOffer = LogsOffer.State.DONE
            tutorial = TutorialStep.State.PENDING
        }
    }

    @After
    fun clear() {
        open.forEach { runCatching { it.pause().stop().destroy() } }
        idle()
        FirstRunHelp.keyboardReadyForTests = null
    }

    private fun launch(page: SettingsPage? = null, saved: Bundle? = null): ActivityController<SettingsActivity> {
        val intent = Intent(app, SettingsActivity::class.java)
        if (page != null) intent.putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        val controller = Robolectric.buildActivity(SettingsActivity::class.java, intent)
        if (saved == null) controller.setup() else controller.setup(saved)
        idle()
        open += controller
        if (saved == null) focus(controller.get())
        return controller
    }

    private fun focus(activity: SettingsActivity) {
        activity.onWindowFocusChanged(true)
        idle()
    }

    private fun back(activity: SettingsActivity) {
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
    }

    private fun texts(activity: SettingsActivity) =
        descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()

    /** Section titles are drawn in capitals, so the case does not count. */
    private fun shows(activity: SettingsActivity, text: Int) = texts(activity).any { it.equals(app.getString(text), ignoreCase = true) }
    private fun onTutorial(activity: SettingsActivity) = shows(activity, R.string.tutorial_tricks_section)
    private fun onHome(activity: SettingsActivity) = shows(activity, R.string.home_settings_section)

    @Test
    fun `only the first look decides, and only a fresh install waits`() {
        val store = MemoryStore()
        val step = TutorialStep(store)
        assertFalse(step.shouldOpen(HelpStep.State.PENDING))
        step.noteStart(HelpStep.State.PENDING)
        assertTrue(step.shouldOpen(HelpStep.State.PENDING))
        assertFalse("moved in from the old app, its help step shown", step.shouldOpen(HelpStep.State.DONE))
        step.markShown()
        step.noteStart(HelpStep.State.PENDING)
        assertFalse("a later start", step.shouldOpen(HelpStep.State.PENDING))
        val updated = MemoryStore()
        TutorialStep(updated).noteStart(HelpStep.State.DONE)
        assertEquals(TutorialStep.State.DONE, updated.tutorial)
    }

    @Test
    fun `a fresh install shows it once, and Back leads to the home list`() {
        val activity = launch().get()
        assertTrue("the tutorial did not open by itself", onTutorial(activity))
        back(activity)
        assertTrue(onHome(activity))
        focus(activity)
        assertFalse("shown twice", onTutorial(activity))
        assertFalse("shown again at the next start", onTutorial(launch().get()))
    }

    @Test
    fun `it does not cover a page opened by a link`() {
        val activity = launch(SettingsPage.THEMES).get()
        assertFalse(onTutorial(activity))
    }

    @Test
    fun `restored by Android it still leads home`() {
        val first = launch()
        val saved = Bundle()
        first.saveInstanceState(saved).pause().stop().destroy()
        open -= first
        val activity = launch(saved = saved).get()
        assertTrue(onTutorial(activity))
        back(activity)
        assertTrue(onHome(activity))
    }

    @Test
    fun `with the keyboard turned on from it, the help step follows at once`() {
        val activity = launch().get()
        FirstRunHelp.keyboardReadyForTests = true
        back(activity)
        assertTrue(shows(activity, R.string.help_us_intro))
    }

    @Test
    fun `About opens it again, and Back returns to About`() {
        FirstRunPrefs(app).tutorial = TutorialStep.State.DONE
        val activity = launch(SettingsPage.ABOUT).get()
        val row = descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == app.getString(R.string.tutorial_again) }
        generateSequence<android.view.View>(row) { it.parent as? android.view.View }.first { it.isClickable }.performClick()
        idle()
        assertTrue(onTutorial(activity))
        back(activity)
        assertTrue(shows(activity, R.string.tutorial_again))
    }
}
