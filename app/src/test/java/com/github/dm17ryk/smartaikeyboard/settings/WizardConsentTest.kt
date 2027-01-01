package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.debug.LogLevel
import com.github.dm17ryk.smartaikeyboard.debug.PendingLogs
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.screenshots.RelayShown
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * The wizard's three answers (#1180) from every state the three switches can be in, with logs waiting on the phone:
 * afterwards exactly what was on before and what the answer took may be sent, recorded and kept, nothing else.
 */
@RunWith(RobolectricTestRunner::class)
class WizardConsentTest {

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val pending: File get() = File(File(app.filesDir, DebugLog.DIR), "pending")

    /** OLDER: the switch on without today's consent. The crash consent has no version: there, on without consent. */
    private enum class State { NEVER, AGREED, OLDER, OFF }

    private data class Start(val crashes: State, val stats: State, val words: State) {
        /** What the page shows as on, and so does not ask about. */
        val on: Set<HelpKind> = setOfNotNull(
            HelpKind.CRASHES.takeIf { crashes == State.AGREED },
            HelpKind.STATS.takeIf { stats == State.AGREED },
            HelpKind.WORDS.takeIf { stats == State.AGREED && words == State.AGREED },
        )

        private fun switchedOn(state: State) = state == State.AGREED || state == State.OLDER

        /** The logs that can be waiting: those of switches that are on, as turning one off deletes its own. */
        val waiting: Set<LogLevel> = if (!switchedOn(stats)) emptySet() else
            setOfNotNull(LogLevel.ANON, LogLevel.WORDS.takeIf { switchedOn(words) })
    }

    private val starts = State.entries.flatMap { c -> State.entries.flatMap { s -> State.entries.map { w -> Start(c, s, w) } } }

    @Before
    fun relay() {
        CrashRelay.urlForTests = RelayShown.URL
        DebugLog.init(app)
    }

    @After
    fun clear() {
        CrashRelay.urlForTests = null
    }

    private fun set(start: Start) {
        app.getSharedPreferences(RelayPrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = RelayPrefs(app)
        prefs.consent = start.crashes == State.AGREED || start.crashes == State.OFF
        prefs.autoSend = start.crashes == State.AGREED || start.crashes == State.OLDER
        if (prefs.autoSend) prefs.autoSendSince = 1L
        prefs.logsAutoSend = start.stats == State.AGREED || start.stats == State.OLDER
        prefs.logsStatsConsent = if (start.stats == State.AGREED) LogChoice.STATS_CONSENT_VERSION else 0
        if (start.stats == State.OFF) InstallId.of(app).getOrCreate()
        prefs.logsWords = start.words == State.AGREED || start.words == State.OLDER
        prefs.logsWordsConsent = if (start.words == State.AGREED) LogChoice.WORDS_CONSENT_VERSION else 0
        DebugLog.closeAndList()
        pending.mkdirs()
        pending.listFiles().orEmpty().forEach { it.delete() }
        for (level in start.waiting) File(pending, "20260101-000000_${level.wire}.jsonl").writeText("{}\n")
    }

    /** What the phone would send now, what it records, and what waits on it. */
    private fun found(): String {
        val files = DebugLog.closeAndList().map(PendingLogs::levelOf).toSet()
        val crashes = CrashRelay.autoSendSince(app) != null
        return "crashes=$crashes sends=${RelayLogs.sentLevels(app).sorted()} records=${RelayLogs.level(app)} waiting=${files.sorted()}"
    }

    private fun expected(start: Start, on: Set<HelpKind>): String {
        val levels = listOfNotNull(
            LogLevel.ANON.takeIf { HelpKind.STATS in on },
            LogLevel.WORDS.takeIf { HelpKind.WORDS in on },
        ).sorted()
        return "crashes=${HelpKind.CRASHES in on} sends=$levels records=${levels.maxOrNull()} waiting=${levels.filter { it in start.waiting }}"
    }

    /** From every state the page asks something in, each of [answers]; the states the answer leaves wrong. */
    private fun wrong(answers: (Start) -> List<Pair<Set<HelpKind>, () -> Unit>>): List<String> =
        starts.filter { it.on.size < HelpKind.entries.size }.flatMap { start ->
            answers(start).mapNotNull { (taken, answer) ->
                set(start)
                answer()
                val want = expected(start, start.on + taken)
                val got = found()
                "$start, taken $taken: wanted $want, got $got".takeIf { want != got }
            }
        }

    private fun assertNone(wrong: List<String>) = assertEquals(wrong.take(8).joinToString("\n"), 0, wrong.size)

    @Test
    fun `the states are all of them`() {
        assertEquals(64, starts.size)
        assertEquals(1, starts.count { it.on.size == HelpKind.entries.size && it.words == State.AGREED })
    }

    @Test
    fun `agreeing to all turns all three on`() = assertNone(wrong { start ->
        val open = HelpKind.entries.toSet() - start.on
        listOf(open to { assertTrue(WizardConsents.agree(app, open)) })
    })

    @Test
    fun `Not now leaves only what was on`() = assertNone(wrong {
        listOf(emptySet<HelpKind>() to { WizardConsents.notNow(app) })
    })

    @Test
    fun `agreeing to the ticked turns on those, and what was left is off`() = assertNone(wrong { start ->
        val open = (HelpKind.entries - start.on).toList()
        (1 until (1 shl open.size))
            .map { bits -> open.filterIndexed { i, _ -> bits and (1 shl i) != 0 }.toSet() }
            // The box of the words opens only with the stats on or ticked.
            .filter { HelpKind.WORDS !in it || HelpKind.STATS in it || HelpKind.STATS in start.on }
            .map { ticked -> ticked to { assertTrue(WizardConsents.agree(app, ticked)) } }
    })
}
