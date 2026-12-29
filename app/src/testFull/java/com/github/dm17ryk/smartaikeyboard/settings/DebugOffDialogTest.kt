package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.RelayShown
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog

/**
 * What "Turn off Debug mode?" says about the typing logs going on (#336, #437): the corrected words
 * only when they are sent, not while their consent waits to be asked again.
 */
@RunWith(RobolectricTestRunner::class)
class DebugOffDialogTest {

    @get:Rule
    val relay = RelayShown()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    /** The message of "Turn off Debug mode?" with the stats on and the words on, their consent version [consent]. */
    private fun debugOffMessage(consent: Int, statsConsent: Int = LogChoice.STATS_CONSENT_VERSION): String {
        FirstRunHelp.step(app).markShown()
        RelayPrefs(app).apply {
            logsAutoSend = true
            logsWords = true
            logsStatsConsent = statsConsent
            logsWordsConsent = consent
        }
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.HELP.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            // Help & feedback asks for the words again first (#437): left open, it does not answer.
            activity.confirmDebugOff {}
            idle()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            return dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()
        }
    }

    private fun text(vararg ids: Int) = ids.joinToString(" ") { app.getString(it) }

    @Test
    fun `while the words consent waits, only the stats are said to go on`() {
        val message = debugOffMessage(consent = 0)
        assertEquals(text(R.string.debug_off_stats_go_on, R.string.debug_off_after), message)
        assertFalse(message.contains(app.getString(R.string.debug_off_stats_words_go_on)))
    }

    @Test
    fun `while the stats consent waits, nothing is said to be sent (#896)`() {
        val message = debugOffMessage(consent = LogChoice.WORDS_CONSENT_VERSION, statsConsent = 0)
        assertEquals(text(R.string.debug_off_stats_wait, R.string.debug_off_after), message)
    }

    @Test
    fun `once agreed, the corrected words are said to go on too`() {
        val message = debugOffMessage(consent = LogChoice.WORDS_CONSENT_VERSION)
        assertEquals(text(R.string.debug_off_stats_words_go_on, R.string.debug_off_after), message)
    }
}
