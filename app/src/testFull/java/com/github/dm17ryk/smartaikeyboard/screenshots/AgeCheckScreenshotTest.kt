package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeRule
import com.github.dm17ryk.smartaikeyboard.feedback.AgeState
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunPrefs
import com.github.dm17ryk.smartaikeyboard.settings.HelpStep
import com.github.dm17ryk.smartaikeyboard.settings.LogsOffer
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.ageNote
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The age check (#451) in images, on the phone, light, dark and Hebrew: the question as Help & feedback
 * asks it of an install that had the typing stats on before it, and the note above the switches while
 * nothing was answered.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AgeCheckScreenshotTest(private val look: Look) {

    @get:Rule
    val relay = RelayShown()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    /** Opens Help & feedback with the age never answered and runs [check] on the page. */
    private fun help(check: (SettingsActivity) -> Unit) {
        applyScreen(Device.PHONE, look)
        FirstRunPrefs(app).apply {
            state = HelpStep.State.DONE
            logsOffer = LogsOffer.State.DONE
        }
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.HELP.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            check(activity)
        }
        idle()
    }

    private fun latestDialog(): AlertDialog? = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String) {
        idle()
        captureScreenRoboImage("settings/$name/phone_${look.id}.png", screenshotOptions)
    }

    @Test
    fun `an install with the stats on is asked its age when Help opens`() {
        RelayLogs.setStats(app, true)
        help {
            val dialog = latestDialog()
            assertNotNull("the age is asked", dialog)
            val message = dialog!!.findViewById<TextView>(android.R.id.message)!!.text.toString()
            assertEquals(app.getString(R.string.age_question, AgeRule.MIN_AGE), message)
            capture("age_question")
        }
    }

    @Test
    fun `with nothing on and no answer, the note shows above the switches`() = help { activity ->
        assertNull("nothing on, nothing asked", latestDialog())
        val text = app.getString(ageNote(AgeState.UNANSWERED), AgeRule.MIN_AGE)
        val note = descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == text }
        assertTrue(note.isShown)
        val scroll = descendants(activity.window.decorView).filterIsInstance<ScrollView>().first()
        // The note sits inside the crash card: its place on the page is the sum of its parents' tops.
        var top = 0
        var view: View = note
        while (view !== scroll) {
            top += view.top
            view = view.parent as View
        }
        scroll.scrollTo(0, (top - scroll.height / 4).coerceAtLeast(0))
        capture("age_note")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks(): List<Look> = listOf(Look.LIGHT, Look.DARK, Look.RTL)
    }
}
