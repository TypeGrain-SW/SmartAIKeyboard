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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController

/** The tutorial (#114): opened from About; a fresh install starts with the wizard (#1180) instead. */
@RunWith(RobolectricTestRunner::class)
class TutorialTest {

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

    @Test
    fun `it does not open by itself any more, and does not cover a page opened by a link`() {
        assertFalse(onTutorial(launch().get()))
        assertFalse(onTutorial(launch(SettingsPage.THEMES).get()))
    }

    @Test
    fun `About opens it again, and Back returns to About`() {
        val activity = launch(SettingsPage.ABOUT).get()
        val row = descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == app.getString(R.string.tutorial_again) }
        generateSequence<android.view.View>(row) { it.parent as? android.view.View }.first { it.isClickable }.performClick()
        idle()
        assertTrue(onTutorial(activity))
        back(activity)
        assertTrue(shows(activity, R.string.tutorial_again))
    }
}
