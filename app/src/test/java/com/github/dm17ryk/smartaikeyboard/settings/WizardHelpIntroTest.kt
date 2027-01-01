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
 * The first text of the wizard's help page (#1180), over every state of the three switches and of Debug mode, on the
 * page and under Choose. The Play build has no Debug mode: there the text must not name it.
 */
@RunWith(RobolectricTestRunner::class)
class WizardHelpIntroTest {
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

    private fun expected(stats: State, crashes: State, words: State, debug: Debug, choosing: Boolean): String {
        val on = listOf(crashes == State.AGREED, stats == State.AGREED, stats == State.AGREED && words == State.AGREED).count { it }
        val full = Distribution.DEBUG_MODE && debug == Debug.AGREED
        val first = app.getString(
            when {
                on == 3 -> R.string.wizard_help_all_on
                on > 0 -> R.string.wizard_help_intro_some_on
                full -> R.string.wizard_help_intro_debug_on
                choosing -> R.string.wizard_help_choose_intro
                else -> R.string.wizard_help_intro
            },
        )
        return if (full && on > 0) first + " " + app.getString(R.string.wizard_help_intro_also_debug) else first
    }

    @Test
    fun `the text names what is sent already, and says nothing is only where so`() {
        var count = 0
        val wrong = mutableListOf<String>()
        for (crashes in State.entries) for (stats in State.entries) for (words in State.entries) {
            for (debug in Debug.entries) for (choosing in listOf(false, true)) {
                set(crashes, stats, words, debug)
                count++
                val got = app.helpIntro(choosing)
                val sends = RelayPrefs(app).let { it.autoSend && it.consent } || RelayLogs.sentLevels(app).isNotEmpty()
                val claimsNone = got == app.getString(R.string.wizard_help_intro) || got == app.getString(R.string.wizard_help_choose_intro)
                val want = expected(stats, crashes, words, debug, choosing)
                if (got != want || sends == claimsNone) {
                    wrong += "$crashes $stats $words debug=$debug choosing=$choosing: wanted '$want', got '$got'"
                }
            }
        }
        assertEquals(384, count)
        assertEquals(wrong.take(8).joinToString("\n"), 0, wrong.size)
    }
}
