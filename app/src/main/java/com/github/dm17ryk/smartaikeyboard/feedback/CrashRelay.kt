package com.github.dm17ryk.smartaikeyboard.feedback

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.InstallId
import java.util.concurrent.Executors

/**
 * The crash relay's choices (#248). Kept out of Android backup and device transfer: a restored or
 * new phone asks for the consent again and starts with automatic sending off.
 */
class RelayPrefs(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** The user agreed, once, to what a report sent through the crash relay holds. */
    var consent: Boolean
        get() = prefs.getBoolean(KEY_CONSENT, false)
        set(v) = prefs.edit().putBoolean(KEY_CONSENT, v).apply()

    /** Send new crashes through the relay at the next start, without asking. Off by default. */
    var autoSend: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SEND, false)
        set(v) = prefs.edit().putBoolean(KEY_AUTO_SEND, v).apply()

    /** When [autoSend] was last turned on: only crashes from then on are sent by themselves. */
    var autoSendSince: Long
        get() = prefs.getLong(KEY_AUTO_SEND_SINCE, Long.MAX_VALUE)
        set(v) = prefs.edit().putLong(KEY_AUTO_SEND_SINCE, v).apply()

    /** "Anonymous typing stats" (#336): record and send the word-free debug log without Debug mode. Off by default. */
    var logsAutoSend: Boolean
        get() = prefs.getBoolean(KEY_LOGS_AUTO_SEND, false)
        set(v) = prefs.edit().putBoolean(KEY_LOGS_AUTO_SEND, v).apply()

    /** "Also send corrected words" (#336), on top of [logsAutoSend]. Off by default. */
    var logsWords: Boolean
        get() = prefs.getBoolean(KEY_LOGS_WORDS, false)
        set(v) = prefs.edit().putBoolean(KEY_LOGS_WORDS, v).apply()

    /**
     * The version of Debug mode's relay consent the user accepted (#336, LogChoice.FULL_CONSENT_VERSION);
     * 0 when none: an install upgraded with Debug mode on starts so, and its full log is not sent.
     */
    var logsFullConsent: Int
        get() = prefs.getInt(KEY_LOGS_FULL_CONSENT, 0)
        set(v) = prefs.edit().putInt(KEY_LOGS_FULL_CONSENT, v).apply()

    /**
     * The version of "Anonymous typing stats"' consent the user accepted (#890,
     * LogChoice.STATS_CONSENT_VERSION); 0 when none: an install that turned the switch on before it
     * starts so, sends nothing of the stats and is asked again.
     */
    var logsStatsConsent: Int
        get() = prefs.getInt(KEY_LOGS_STATS_CONSENT, 0)
        set(v) = prefs.edit().putInt(KEY_LOGS_STATS_CONSENT, v).apply()

    /**
     * The version of "Also send corrected words"' consent the user accepted (#437,
     * LogChoice.WORDS_CONSENT_VERSION); 0 when none: an install that turned the switch on before it
     * starts so, records no words and is asked again.
     */
    var logsWordsConsent: Int
        get() = prefs.getInt(KEY_LOGS_WORDS_CONSENT, 0)
        set(v) = prefs.edit().putInt(KEY_LOGS_WORDS_CONSENT, v).apply()

    /** When the next automatic log upload may run (Debug mode's or the switch's), ms since the epoch. */
    var logsNextUploadAt: Long
        get() = prefs.getLong(KEY_LOGS_NEXT_UPLOAD, 0L)
        set(v) = prefs.edit().putLong(KEY_LOGS_NEXT_UPLOAD, v).apply()

    /**
     * The answer to the age question (#451) asked before the first opt-in data switch: [AGE_OLD_ENOUGH],
     * [AGE_YOUNGER] or null when never answered. Kept on this phone only: never sent, never logged, out
     * of Android backup and of a backup file like the consents it guards ([FILE]).
     */
    var ageAnswer: String?
        get() = prefs.getString(KEY_AGE_ANSWER, null)
        set(v) = prefs.edit().putString(KEY_AGE_ANSWER, v).apply()

    /** The age the question named when [ageAnswer] was given (AgeRule.minAgeFor); 0 when never answered. */
    var ageAsked: Int
        get() = prefs.getInt(KEY_AGE_ASKED, 0)
        set(v) = prefs.edit().putInt(KEY_AGE_ASKED, v).apply()

    companion object {
        /** Shared-preferences file; excluded from backup (backup_rules.xml, data_extraction_rules.xml). */
        const val FILE = "crash_relay"
        const val KEY_CONSENT = "consent"
        const val KEY_AUTO_SEND = "auto_send"
        const val KEY_AUTO_SEND_SINCE = "auto_send_since"
        const val KEY_LOGS_AUTO_SEND = "logs_auto_send"
        private const val KEY_LOGS_NEXT_UPLOAD = "logs_next_upload"
        const val KEY_LOGS_WORDS = "logs_words"
        const val KEY_LOGS_FULL_CONSENT = "logs_full_consent"
        const val KEY_LOGS_WORDS_CONSENT = "logs_words_consent"
        const val KEY_LOGS_STATS_CONSENT = "logs_stats_consent"
        const val KEY_AGE_ANSWER = "age_answer"
        const val KEY_AGE_ASKED = "age_asked"
        const val AGE_OLD_ENOUGH = "old_enough"
        const val AGE_YOUNGER = "younger"
    }
}

/**
 * Crash reports without a GitHub account (#248): the crash card's Report, and the automatic send
 * at a start, go to the developer's crash relay (server/crash-relay). Its address comes from the
 * build (-PcrashRelayUrl); without one, [available] is false and nothing here runs: the card offers
 * GitHub's form only, as before.
 *
 * Sending happens only in the keyboard and settings process, off the main thread, one report at a
 * time, and never from a process that is crashing: the crash handler only writes the crash down.
 */
object CrashRelay {
    private const val TAG = "CrashRelay"

    /**
     * The relay's address from the build; empty when this build has none. Every part of the app that
     * shows or uses the relay asks here (or [available]), never BuildConfig itself.
     */
    val url: String get() = urlForTests ?: BuildConfig.CRASH_RELAY_URL

    /**
     * An address in place of the build's, for tests only: the screenshot tests set one before each
     * image, so the screens show the relay's parts as a released build does, and clear it after.
     * Null (always, in the app) uses the build's.
     */
    @VisibleForTesting
    @Volatile
    var urlForTests: String? = null

    /** Whether this build can send through the relay at all. */
    val available: Boolean get() = url.isNotEmpty()

    /** One report at a time, in the order asked. */
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "crash-relay").apply { isDaemon = true } }

    fun queue(context: Context) = RelayQueue(CrashCatcher.store(context), RelayCrashSender(url))

    /**
     * Since when automatic reporting is on, or null when it is not: a build without a relay, the
     * switch off, no consent, or the age check keeping it off (#451: Google Play saying the user is too
     * young stops it at once, before Settings turns the switch off). Crash recording and keeping count it
     * like the offer switch.
     */
    fun autoSendSince(context: Context): Long? {
        if (!available || AgeGate.blocked(context)) return null
        val prefs = RelayPrefs(context)
        return if (prefs.autoSend && prefs.consent) prefs.autoSendSince else null
    }

    /**
     * The install id on a crash report (#231), only while Debug mode is on: Debug mode's consent is
     * the one that names it for crash reports. "Anonymous typing stats" makes the id too (#336), for
     * its logs only: its consent says nothing of crash reports, so they go without it then
     * ([idOnReport]). It is never made here.
     */
    fun installId(context: Context): String? =
        idOnReport(DebugPrefs(context).enabled) { InstallId.of(context).current() }

    /** The id a crash report carries: [current]'s only in [debugMode], whatever else is on. */
    internal fun idOnReport(debugMode: Boolean, current: () -> String?): String? = if (debugMode) current() else null

    /**
     * Sends [crash] now (the card's Report, after the consent) and calls [done] with the result on
     * the sending thread.
     */
    fun send(context: Context, crash: SavedCrash, done: (SendResult) -> Unit) {
        val app = context.applicationContext
        work.execute {
            val result = try {
                queue(app).send(crash, installId(app))
            } catch (e: RuntimeException) {
                Log.w(TAG, "crash report not sent", e)
                SendResult.Failed(e.message ?: e.javaClass.simpleName)
            }
            done(result)
        }
    }

    /**
     * At a start of the app or the keyboard: with "Send crash reports automatically" on, sends the
     * crashes kept since it was turned on, once each. Engine crashes are read from the system's
     * records first. A rate limit or a failure leaves the rest for the next start.
     */
    fun sendAtStart(context: Context) {
        if (!available) return
        val app = context.applicationContext
        work.execute {
            try {
                if (!CrashCatcher.isMainProcess(app)) return@execute
                if (autoSendSince(app) == null) return@execute
                CrashCatcher.collectExits(app)
                // Both asked again before each request: the switch or Debug mode may change meanwhile.
                val sent = queue(app).sendNew({ autoSendSince(app) }, { installId(app) })
                if (sent > 0) Log.i(TAG, "sent $sent crash reports")
                // With offers off, a crash kept only to be sent here is not shown anywhere: it goes once sent.
                CrashCatcher.forgetUnoffered(app)
            } catch (e: RuntimeException) {
                Log.w(TAG, "crash reports not sent at start", e)
            }
        }
    }
}
