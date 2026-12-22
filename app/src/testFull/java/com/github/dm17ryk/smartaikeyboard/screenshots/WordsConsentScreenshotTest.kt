package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.debug.PendingLogs
import com.github.dm17ryk.smartaikeyboard.debug.LogLevel
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.io.File

/**
 * "Also send corrected words"' consent (#437): the first time it is turned on, and asked again on Help &
 * feedback, where the switch is, for an install that turned it on before its consent named every case.
 * The dialogs in images (the phone, light and Hebrew), and what each answer does.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WordsConsentScreenshotTest(private val look: Look) {

    @get:Rule
    val relay = RelayShown()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    /** Opens Help & feedback with the stats on and the words switch [words], its consent [consent]; runs [check] on the page. */
    private fun help(words: Boolean, consent: Int, check: (SettingsActivity) -> Unit) {
        applyScreen(Device.PHONE, look)
        FirstRunHelp.step(app).markShown()
        // The age question (#451) answered, so the words' own question is the one asked.
        AgeGate.answer(app, oldEnough = true)
        RelayPrefs(app).apply {
            logsAutoSend = true
            logsWords = words
            logsWordsConsent = consent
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

    /** The whole screen, the page under the dialog [dialog] too: the dialog is a window of its own. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureDialog(dialog: AlertDialog, name: String) {
        idle()
        assertTrue(dialog.isShowing)
        captureScreenRoboImage("settings/$name/phone_${look.id}.png", screenshotOptions)
    }

    @Test
    fun `an upgraded install is asked again when Help opens, and Keep it on sends the words again`() = help(words = true, consent = 0) { activity ->
        assertEquals(LogLevel.ANON, RelayLogs.level(app))
        val dialog = latestDialog()
        assertNotNull("the consent is asked again", dialog)
        dialog!!
        captureDialog(dialog, "words_consent_again")
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(LogChoice.WORDS_CONSENT_VERSION, RelayPrefs(app).logsWordsConsent)
        assertTrue(RelayPrefs(app).logsWords)
        assertEquals(LogLevel.WORDS, RelayLogs.level(app))
        assertFalse(RelayLogs.needsWordsConsent(app))
        assertTrue(wordsSwitch(activity).isChecked)
    }

    @Test
    fun `Turn it off turns the words off and deletes the words logs waiting on the phone, through DebugLog`() =
        help(words = true, consent = 0) { activity ->
            // This app's log folder, with a words log from before the upgrade and a stats log.
            DebugLog.init(app)
            val pending = File(File(app.filesDir, DebugLog.DIR), "pending").apply { mkdirs() }
            val words = File(pending, "20261201-100000-000_words.jsonl").apply { writeText("{\"t\":1}\n") }
            File(pending, "20261201-110000-000_anon.jsonl").writeText("{\"t\":2}\n")
            // Waiting, not deleted, while the question is open: the delete below comes from the answer.
            assertTrue(LogLevel.WORDS in RelayLogs.keptLevels(app))
            assertFalse(LogLevel.WORDS in RelayLogs.sentLevels(app))
            idle()
            assertTrue("the words log waits before the answer", words.exists())

            latestDialog()!!.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
            idle()
            assertFalse(RelayPrefs(app).logsWords)
            assertEquals(0, RelayPrefs(app).logsWordsConsent)
            assertEquals(LogLevel.ANON, RelayLogs.level(app))
            assertFalse(wordsSwitch(activity).isChecked)
            // DebugLog.refresh deletes on its writer thread; closeAndList waits for it.
            val left = DebugLog.closeAndList()
            assertEquals(emptyList<File>(), left.filter { PendingLogs.levelOf(it) == LogLevel.WORDS })
            assertTrue("the stats' log stays", left.any { it.name == "20261201-110000-000_anon.jsonl" })
        }

    @Test
    fun `nothing is asked when the words were agreed to under this version`() =
        help(words = true, consent = LogChoice.WORDS_CONSENT_VERSION) { activity ->
            assertNull("no question once agreed", latestDialog())
            assertTrue(wordsSwitch(activity).isChecked)
            assertEquals(LogLevel.WORDS, RelayLogs.level(app))
        }

    @Test
    fun `closing the dialog without an answer turns the words off too`() = help(words = true, consent = 0) { activity ->
        latestDialog()!!.cancel()
        idle()
        assertFalse(RelayPrefs(app).logsWords)
        assertFalse(wordsSwitch(activity).isChecked)
    }

    @Test
    fun `with the words off nothing is asked, and turning them on asks first and stores the version`() = help(words = false, consent = 0) { activity ->
        assertNull("nothing to ask with the words off", latestDialog())
        wordsSwitch(activity).performClick()
        idle()
        val dialog = latestDialog()!!
        captureDialog(dialog, "words_consent")
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(LogChoice.WORDS_CONSENT_VERSION, RelayPrefs(app).logsWordsConsent)
        assertEquals(LogLevel.WORDS, RelayLogs.level(app))
    }

    private fun wordsSwitch(activity: SettingsActivity): MaterialSwitch =
        descendants(activity.window.decorView).filterIsInstance<MaterialSwitch>().first { it.text == activity.getString(R.string.logs_words_switch) }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks(): List<Look> = listOf(Look.LIGHT, Look.RTL)
    }
}
