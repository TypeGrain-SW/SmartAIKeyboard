package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.AgeRule
import com.github.dm17ryk.smartaikeyboard.feedback.AgeState
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog

/**
 * The age check (#451) in a full build without a crash relay (no -PcrashRelayUrl, as test builds are):
 * Debug mode still asks the age, so Help & feedback keeps the place to answer it and to change the
 * answer. Before, "I am younger" given on the Debug page could not be changed anywhere.
 */
@RunWith(RobolectricTestRunner::class)
class AgeCheckNoRelayTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val open = mutableListOf<ActivityController<SettingsActivity>>()

    @Before
    fun noRelay() {
        CrashRelay.urlForTests = null
        assertFalse("this test needs a build without a relay", CrashRelay.available || RelayLogs.available)
        FirstRunPrefs(app).apply {
            state = HelpStep.State.DONE
            logsOffer = LogsOffer.State.DONE
        }
    }

    @After
    fun clear() {
        open.forEach { runCatching { it.pause().stop().destroy() } }
        idle()
        DebugLog.setEnabled(app, false)
    }

    private fun help(): SettingsActivity {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.HELP.name)
        val controller = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup()
        idle()
        open += controller
        return controller.get()
    }

    private fun texts(activity: SettingsActivity): List<String> =
        descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()

    private fun note(state: AgeState) = app.getString(ageNote(state), AgeRule.MIN_AGE)

    private fun latestDialog(): AlertDialog? = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    @Test
    fun `younger can be changed on Help and feedback, and then Debug mode can be turned on`() {
        AgeGate.answer(app, oldEnough = false) // as the Debug page's question leaves it
        val activity = help()
        assertTrue(texts(activity).contains(note(AgeState.YOUNGER)))

        val change = activity.getString(R.string.age_change)
        descendants(activity.window.decorView).filterIsInstance<Button>().first { it.isShown && it.text.toString() == change }.performClick()
        idle()
        val dialog = latestDialog()
        assertNotNull("Change my answer asks again", dialog)
        dialog!!.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()

        assertEquals(AgeState.OLD_ENOUGH, AgeGate.state(app))
        assertTrue(AgeGate.allowsOptIn(app))
        assertTrue(texts(activity).contains(note(AgeState.OLD_ENOUGH)))
    }

    @Test
    fun `never answered, the note and Answer show`() {
        val activity = help()
        assertTrue(texts(activity).contains(note(AgeState.UNANSWERED)))
        val answer = activity.getString(R.string.age_answer)
        assertTrue(descendants(activity.window.decorView).filterIsInstance<Button>().any { it.isShown && it.text.toString() == answer })
    }

    @Test
    fun `Debug mode on from before the age check is asked once, and younger turns it off`() {
        DebugLog.setEnabled(app, true)
        assertTrue(DebugPrefs(app).enabled)
        help()
        val dialog = latestDialog()
        assertNotNull("the age is asked when Help opens", dialog)
        dialog!!.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        idle()
        assertEquals(AgeState.YOUNGER, AgeGate.state(app))
        assertFalse(DebugPrefs(app).enabled)
    }
}
