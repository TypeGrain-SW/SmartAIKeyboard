package com.github.dm17ryk.smartaikeyboard.debug

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.HttpsRelayTransport
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Debug logs through the crash relay (#336), on the phone: the only way logs leave by themselves.
 * Debug mode (its consent covers it: the full log, once its relay consent of this version was given,
 * [LogChoice.FULL_CONSENT_VERSION]) and "Anonymous typing stats" (no words; with "Also
 * send corrected words", the common words of corrections) both send this way, at their [LogLevel]:
 * when the keyboard hides, at most once a day, on an unmetered network, under this install's random
 * id. A build without a relay sends nothing; Share logs still works.
 */
object RelayLogs {
    private const val TAG = "RelayLogs"

    /** The relay's logs address from the build ([CrashRelay.url]); empty without a relay. */
    val url: String get() = RelayLogUpload.logsUrl(CrashRelay.url)

    /** Whether this build can send logs at all. */
    val available: Boolean get() = url.isNotEmpty()

    /** One run at a time, in the order asked. */
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "relay-logs").apply { isDaemon = true } }

    /** Whether "Anonymous typing stats" is on (in a build with a relay). */
    fun statsOn(context: Context): Boolean = available && RelayPrefs(context).logsAutoSend

    /**
     * Whether "Also send corrected words" is on, with the stats: its switch shows on, also while its
     * consent is asked again ([needsWordsConsent]).
     */
    fun wordsOn(context: Context): Boolean = statsOn(context) && RelayPrefs(context).logsWords

    /**
     * What is recorded on the phone now ([LogChoice.level]); null: nothing. The corrected words only
     * once their consent of this version was accepted ([LogChoice.wordsRecorded]): until then, lengths only.
     */
    fun level(context: Context): LogLevel? {
        val relay = RelayPrefs(context)
        val words = LogChoice.wordsRecorded(relay.logsWords, relay.logsWordsConsent)
        return LogChoice.level(DebugPrefs(context).enabled, relay.logsAutoSend, words, available)
    }

    /** The levels whose waiting files may stay and be sent now ([LogChoice.kept]). */
    fun keptLevels(context: Context): Set<LogLevel> {
        val relay = RelayPrefs(context)
        return LogChoice.kept(DebugPrefs(context).enabled, relay.logsAutoSend, relay.logsWords, available)
    }

    /**
     * The levels whose waiting files may be sent now ([LogChoice.sent]): Debug mode's full log only
     * after its relay consent of this version, the corrected words only after theirs.
     */
    fun sentLevels(context: Context): Set<LogLevel> {
        val relay = RelayPrefs(context)
        return LogChoice.sent(
            DebugPrefs(context).enabled, relay.logsAutoSend, relay.logsWords, available,
            fullConsent = relay.logsFullConsent, wordsConsent = relay.logsWordsConsent,
            statsConsent = relay.logsStatsConsent,
        )
    }

    /**
     * Whether "Anonymous typing stats" is on but its consent of this version was never accepted (an
     * install that turned it on before #890): Help & feedback, where the switch is, asks once. Until
     * then no stats' or words' logs are sent, they wait on the phone.
     */
    fun needsStatsConsent(context: Context): Boolean {
        val relay = RelayPrefs(context)
        return LogChoice.statsConsentPending(relay.logsAutoSend, available, relay.logsStatsConsent)
    }

    /**
     * Whether "Also send corrected words" is on but its consent of this version was never accepted (an
     * install that turned it on before #437): Help & feedback, where the switch is, asks once. Until
     * then no words are recorded or sent, and its words logs wait on the phone.
     */
    fun needsWordsConsent(context: Context): Boolean {
        val relay = RelayPrefs(context)
        return LogChoice.wordsConsentPending(relay.logsAutoSend, relay.logsWords, available, relay.logsWordsConsent)
    }

    /**
     * Whether the corrected words are recorded and sent now: their switch is on ([wordsOn]) and its
     * consent nor the stats' is waiting to be asked again ([needsWordsConsent], [needsStatsConsent]).
     * What Turn off Debug mode says goes on.
     */
    fun wordsSent(context: Context): Boolean =
        wordsOn(context) && !needsWordsConsent(context) && !needsStatsConsent(context)

    /**
     * Whether Debug mode is on in a build with a relay but its relay consent of this version was never
     * accepted (an install upgraded from before #336): the Debug page asks, and until then its full log
     * stays on the phone.
     */
    fun needsFullConsent(context: Context): Boolean =
        available && DebugPrefs(context).enabled && !LogChoice.fullConsented(RelayPrefs(context).logsFullConsent)

    /** Whether logs leave by themselves now: some level may be sent ([sentLevels]). */
    fun uploads(context: Context): Boolean = available && sentLevels(context).isNotEmpty()

    private fun store(context: Context) = object : LogUploadStore {
        private val prefs = RelayPrefs(context)
        override var autoSend: Boolean
            get() = prefs.logsAutoSend
            set(v) { prefs.logsAutoSend = v }
        override var words: Boolean
            get() = prefs.logsWords
            set(v) { prefs.logsWords = v }
        override var statsConsent: Int
            get() = prefs.logsStatsConsent
            set(v) { prefs.logsStatsConsent = v }
        override var wordsConsent: Int
            get() = prefs.logsWordsConsent
            set(v) { prefs.logsWordsConsent = v }
        override var nextUploadAt: Long
            get() = prefs.logsNextUploadAt
            set(v) { prefs.logsNextUploadAt = v }
    }

    /**
     * Turns "Anonymous typing stats" on or off. On returns the install id the logs go under; off
     * turns the corrected words off too, deletes their logs not sent yet and returns null. Debug
     * mode's full log is not touched: it stays and goes while Debug mode is on.
     */
    fun setStats(context: Context, on: Boolean): String? {
        val switch = switch(context)
        return if (on) switch.turnOn(System.currentTimeMillis()).also { DebugLog.refresh(context.applicationContext) } else { switch.turnOff(); null }
    }

    /**
     * Turns "Also send corrected words" on, once its consent was agreed to (the first time, or asked
     * again, #437), storing that consent's version; or off, also when that consent is declined: its
     * logs not sent yet are deleted (they may hold words).
     */
    fun setWords(context: Context, on: Boolean) {
        val switch = switch(context)
        if (on) switch.turnWordsOn() else switch.turnWordsOff()
    }

    private fun switch(context: Context): RelayLogSwitch {
        val app = context.applicationContext
        return RelayLogSwitch(store(app), InstallId.of(app)) { DebugLog.refresh(app) }
    }

    /**
     * The user accepted Debug mode's relay consent of this version (the switch's dialog, or the Debug
     * page asking an upgraded install): from now on its full log is sent. What it recorded before is
     * held back and never sent ([DebugLog.acceptFullConsent]).
     */
    fun acceptFullConsent(context: Context) = DebugLog.acceptFullConsent(context.applicationContext)

    /** Called when the keyboard hides: sends the finished logs when a day has passed and the network is unmetered. */
    fun onKeyboardHidden(context: Context) {
        if (!available) return
        val app = context.applicationContext
        // Google Play saying the user is too young turns the logs off, whatever was declared (#451).
        AgeGate.enforce(app)
        if (!uploads(app)) return
        val prefs = RelayPrefs(app)
        val now = System.currentTimeMillis()
        if (!LogSchedule.due(prefs.logsNextUploadAt, now) || !unmetered(app)) return
        // Marked before the run, so a second hide meanwhile does not queue another.
        prefs.logsNextUploadAt = now + LogSchedule.HOUR_MS
        work.execute { run(app, automatic = true) }
    }

    /**
     * Send logs on the Debug page: at once, on any network; [done] gets the answer on the sending thread.
     * [agreed]: Debug mode's consent was given right before ([acceptFullConsent]), so there may be nothing to send yet.
     */
    fun uploadNow(context: Context, agreed: Boolean = false, done: (LogSendAnswer) -> Unit) {
        val app = context.applicationContext
        work.execute { done(run(app, automatic = false, agreed)) }
    }

    /**
     * Sends every finished log file, oldest first, each at the level it was written at, all under
     * this install's id; a file is deleted once the relay took it, and kept when the try failed (no
     * network, or a relay that does not take logs yet). Asked again right before each request: a level
     * turned off meanwhile is not sent, and an [automatic] run stops, keeping the rest, once the network
     * is metered (Wi-Fi gone mid-run). Returns a short status ([LogSendStatus]), also kept for the Debug page.
     */
    private fun run(context: Context, automatic: Boolean, agreed: Boolean = false): LogSendAnswer {
        if (agreed) DebugLog.awaitWriter() // the consent is saved there, once the earlier logs are held back
        val refusal = when {
            !available -> LogSendRefusal.NO_RELAY
            keptLevels(context).isEmpty() -> LogSendRefusal.OFF
            needsFullConsent(context) && (agreed || sentLevels(context).isEmpty()) -> LogSendRefusal.NO_CONSENT
            sentLevels(context).isEmpty() -> LogSendRefusal.NO_STATS_CONSENT
            else -> return LogSendAnswer(send(context, automatic, agreed))
        }
        return LogSendAnswer(report(DebugPrefs(context), context.getString(refusal.text), refusal), refusal)
    }

    /** [run], once nothing refuses it. */
    private fun send(context: Context, automatic: Boolean, agreed: Boolean): String {
        val prefs = DebugPrefs(context)
        val res = context.resources
        return try {
            DebugLog.ensureInit(context)
            val files = DebugLog.closeAndList().filterNot(PendingLogs::isHeld) // those never go (#336)
            if (files.isEmpty()) {
                RelayPrefs(context).logsNextUploadAt = System.currentTimeMillis() + LogSchedule.DAY_MS
                return report(prefs, res.getString(if (agreed) R.string.logs_send_agreed else R.string.logs_send_nothing))
            }
            val install = InstallId.of(context).getOrCreate()
            val transport = HttpsRelayTransport()
            val version = CrashCatcher.version(context)
            // Each file goes under its own day (RelayLogUpload.dayOf), so a retry after midnight lands on the same key.
            val queue = RelayLogQueue { level ->
                RelayLogSender(url, level, install, version, ready = { readyToSend(context, level, automatic) }, transport = transport::postBody)
            }
            // Asked again before each file: a level turned off meanwhile is not sent, nor Debug mode's
            // full log before its relay consent; files held back at that consent are never sent.
            val result = queue.send(files) { it in sentLevels(context) }
            RelayPrefs(context).logsNextUploadAt = LogSchedule.nextAfter(result, System.currentTimeMillis())
            DebugLog.event("log_upload", "files" to files.size, "sent" to result.sent, "dropped" to result.dropped, "stop" to stopName(result))
            report(prefs, LogSendStatus.of(res, result, files.size))
        } catch (e: RuntimeException) {
            Log.w(TAG, "logs not sent", e)
            report(prefs, res.getString(R.string.logs_send_error, e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * Asked right before each request ([RelayLogSender]): null to send; [LogUploadResult.TurnedOff]
     * when [level] may no longer be sent (its switch turned off, its consent gone); a failure that
     * stops an [automatic] run, keeping the files, when the network is metered now.
     */
    private fun readyToSend(context: Context, level: LogLevel, automatic: Boolean): LogUploadResult? = when {
        level !in sentLevels(context) -> LogUploadResult.TurnedOff
        automatic && !unmetered(context) -> LogUploadResult.Failed("the network is metered now: the rest go later")
        else -> null
    }

    /** What stopped a run, for the log: null when it went through. */
    private fun stopName(run: LogRun): String? = when (val stop = run.stoppedBy) {
        null -> if (run.turnedOff) "off" else null
        is LogUploadResult.RateLimited -> stop.code ?: "limit"
        is LogUploadResult.Failed -> "failed"
        else -> null
    }

    /** True on Wi-Fi or another network Android counts as unmetered. */
    private fun unmetered(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Keeps [status], with the time, for the line under Send logs now (#368); returns it without. */
    private fun report(prefs: DebugPrefs, status: String, refusal: LogSendRefusal? = null): String {
        val stamp = SimpleDateFormat("HH:mm", Locale.US).format(Date())
        prefs.keepLogStatus("$stamp $status", refusal)
        Log.i(TAG, status)
        return status
    }
}
