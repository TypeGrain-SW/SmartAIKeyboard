package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackKind
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** The home list's rows under Help & feedback (#116): Feature guides open the wiki, Feedback opens the form. */
@RunWith(RobolectricTestRunner::class)
class HomeHelpRowsTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val open = mutableListOf<ActivityController<SettingsActivity>>()

    @After
    fun clear() {
        open.forEach { runCatching { it.pause().stop().destroy() } }
        CrashRelay.urlForTests = null
        FeedbackDraft.startWith(FeedbackKind.BUG)
    }

    private fun launch(relay: Boolean, saved: Bundle? = null): ActivityController<SettingsActivity> {
        CrashRelay.urlForTests = if (relay) "https://crash-relay.invalid/v1/crash" else ""
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
        if (saved == null) controller.setup() else controller.setup(saved)
        idle()
        open += controller
        return controller
    }

    private fun shown(activity: SettingsActivity): List<String> =
        descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()

    /** Taps the row titled [title]: the title, or the nearest view around it that takes the tap. */
    private fun tap(activity: SettingsActivity, title: Int) {
        val text = app.getString(title)
        val label = descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.isShown && it.text.toString() == text }
        generateSequence<View>(label) { it.parent as? View }.first { it.isClickable }.performClick()
        idle()
    }

    private fun back(activity: SettingsActivity) {
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
    }

    private fun onHome(activity: SettingsActivity) = app.getString(R.string.home_guides) in shown(activity)
    private fun onForm(activity: SettingsActivity) = app.getString(R.string.feedback_form_title) in shown(activity)

    @Test
    fun `Feature guides open the wiki`() {
        val activity = launch(relay = true).get()
        tap(activity, R.string.home_guides)
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(GithubLinks.wikiPage("Home"), started.dataString)
    }

    @Test
    @Config(qualifiers = "ru")
    fun `in Russian they open the Russian front page`() {
        val activity = launch(relay = true).get()
        tap(activity, R.string.home_guides)
        assertEquals(GithubLinks.wikiPage("Home-ru"), shadowOf(activity).nextStartedActivity.dataString)
    }

    @Test
    @Config(qualifiers = "iw")
    fun `in Hebrew they open the Hebrew front page`() {
        val activity = launch(relay = true).get()
        tap(activity, R.string.home_guides)
        assertEquals(GithubLinks.wikiPage("Home-he"), shadowOf(activity).nextStartedActivity.dataString)
    }

    @Test
    fun `Feedback opens the form, and Back returns to the home list`() {
        val activity = launch(relay = true).get()
        assertTrue(app.getString(R.string.page_feedback_desc) in shown(activity))
        tap(activity, R.string.help_feedback_section)
        assertTrue("the form did not open", onForm(activity))
        back(activity)
        assertTrue("Back did not return to the home list", onHome(activity))
    }

    @Test
    fun `Back from the form still returns home after Android restored the screen`() {
        val first = launch(relay = true)
        tap(first.get(), R.string.help_feedback_section)
        val saved = Bundle()
        first.saveInstanceState(saved).pause().stop().destroy()
        open -= first
        val activity = launch(relay = true, saved = saved).get()
        assertTrue(onForm(activity))
        back(activity)
        assertTrue(onHome(activity))
    }

    @Test
    fun `the form opened from Help and feedback later goes back there, not home`() {
        val activity = launch(relay = true).get()
        tap(activity, R.string.help_feedback_section)
        back(activity)
        tap(activity, R.string.page_help)
        tap(activity, R.string.feedback_idea)
        assertTrue(onForm(activity))
        back(activity)
        assertFalse(onHome(activity))
        assertTrue(app.getString(R.string.feedback_idea) in shown(activity))
    }

    @Test
    fun `without the relay the row says GitHub, and opens Help and feedback`() {
        val activity = launch(relay = false).get()
        assertTrue(app.getString(R.string.home_feedback_github_desc) in shown(activity))
        assertFalse(app.getString(R.string.page_feedback_desc) in shown(activity))
        tap(activity, R.string.help_feedback_section)
        assertFalse(onForm(activity))
        assertTrue(app.getString(R.string.feedback_bug) in shown(activity))
    }
}
