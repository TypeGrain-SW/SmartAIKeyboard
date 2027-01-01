package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.RelayShown
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The line of the wizard's last page on what is sent (#1180), over every state of the three switches and of Debug
 * mode. The Play build has no Debug mode: there its switch sends nothing, and the line must not name it.
 */
@RunWith(RobolectricTestRunner::class)
class WizardReadyLineTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    /** OLDER: the switch on without today's consent. The crash consent has no version: there, on without consent. */
    private enum class State { NEVER, AGREED, OLDER, OFF }

    /** Debug mode: off, on without the consent to send its log, on with it. */
    private enum class Debug { OFF, UNASKED, AGREED }

    @Before
    fun relay() {
        CrashRelay.urlForTests = RelayShown.URL
    }

    @After
    fun clear() {
        CrashRelay.urlForTests = null
    }

    private fun set(crashes: State, stats: State, words: State, debug: Debug) {
        app.getSharedPreferences(RelayPrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = RelayPrefs(app)
        prefs.consent = crashes == State.AGREED || crashes == State.OFF
        prefs.autoSend = crashes == State.AGREED || crashes == State.OLDER
        prefs.logsAutoSend = stats == State.AGREED || stats == State.OLDER
        prefs.logsStatsConsent = if (stats == State.AGREED) LogChoice.STATS_CONSENT_VERSION else 0
        prefs.logsWords = words == State.AGREED || words == State.OLDER
        prefs.logsWordsConsent = if (words == State.AGREED) LogChoice.WORDS_CONSENT_VERSION else 0
        DebugPrefs(app).enabled = debug != Debug.OFF
        prefs.logsFullConsent = if (debug == Debug.AGREED) LogChoice.FULL_CONSENT_VERSION else 0
    }

    private fun expected(crashes: State, stats: State, words: State, debug: Debug): String {
        val names = listOfNotNull(
            R.string.wizard_ready_name_crashes.takeIf { crashes == State.AGREED },
            R.string.wizard_ready_name_stats.takeIf { stats == State.AGREED },
            R.string.wizard_ready_name_words.takeIf { stats == State.AGREED && words == State.AGREED },
        ).map(app::getString)
        val full = Distribution.DEBUG_MODE && debug == Debug.AGREED
        return listOfNotNull(
            if (names.isEmpty()) null else app.getString(R.string.wizard_ready_sent, names.joinToString(", ")),
            if (full) app.getString(R.string.wizard_ready_debug_on) else null,
        ).joinToString(" ").ifEmpty { app.getString(R.string.wizard_ready_not_sent) }
    }

    @Test
    fun `the line names what is sent, and says nothing is only where so`() {
        var count = 0
        val wrong = mutableListOf<String>()
        for (crashes in State.entries) for (stats in State.entries) for (words in State.entries) for (debug in Debug.entries) {
            set(crashes, stats, words, debug)
            count++
            val got = app.sentLine()
            val sends = RelayPrefs(app).let { it.autoSend && it.consent } || RelayLogs.sentLevels(app).isNotEmpty()
            val want = expected(crashes, stats, words, debug)
            if (got != want || sends == (got == app.getString(R.string.wizard_ready_not_sent))) {
                wrong += "$crashes $stats $words debug=$debug: wanted '$want', got '$got'"
            }
        }
        assertEquals(192, count)
        assertEquals(wrong.take(8).joinToString("\n"), 0, wrong.size)
    }
}