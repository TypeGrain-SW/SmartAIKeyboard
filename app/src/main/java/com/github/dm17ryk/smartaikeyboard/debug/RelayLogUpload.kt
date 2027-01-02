package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import com.github.dm17ryk.smartaikeyboard.feedback.RelayAnswer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPOutputStream

// Debug logs through the crash relay (#336): the only way logs leave the phone by themselves, for
// Debug mode and for "Anonymous typing stats" alike. No GitHub token: the relay's /v1/logs takes one
// gzipped file per request and keeps it 30 days under its level and the install id. Pure logic over
// java.io, so it is tested on the JVM; RelayLogs is the Android side.

/**
 * What a debug log holds, and the relay's prefix for it ([wire]). Ordered: a higher level holds
 * everything a lower one does, so lines written at a level may go at a higher one, never a lower one.
 */
enum class LogLevel(val wire: String) {
    /** "Anonymous typing stats": no words at all, the events through [DumpScrubber] ([DumpScrubber.Mode.ANON]). */
    ANON("anon"),

    /**
     * "Also send corrected words": [ANON] plus the words of corrections, undos, learned words taken back
     * or fixed, and picked suggestions ([DumpScrubber.WORD_FIELDS]), common dictionary words only.
     */
    WORDS("words"),

    /** Debug mode's whole log, the words and text typed included; never password or private fields, nor incognito. */
    FULL("full"),
}

/** What became of one log file sent to the relay. */
sealed interface LogUploadResult {
    /** Stored by the relay: the file can go from the phone. */
    data object Sent : LogUploadResult

    /** A limit ([code]: install_limit, ip_limit, daily_cap, rate_limited); try after [retryAfterSeconds]. */
    data class RateLimited(val code: String?, val retryAfterSeconds: Long?) : LogUploadResult

    /** The relay will never take this file as it is ([status] 400, 409, 413, 415): it is dropped. */
    data class Rejected(val status: Int, val reason: String) : LogUploadResult

    /** No answer, or the relay could not store it now: a later run tries again. */
    data class Failed(val reason: String) : LogUploadResult

    /** Its level was turned off before it went: not sent, and not deleted here (the switch deletes its files). */
    data object TurnedOff : LogUploadResult
}

/** Sends one log file to where the engine-debugging script checks it (not read by the developer). Tests give their own. */
fun interface LogSender {
    /** Blocks: never on the main thread. */
    fun send(file: File): LogUploadResult
}

/** One HTTPS POST of a body with its content type. Tests give a fake one, so no test touches the network. */
fun interface BodyPost {
    @Throws(IOException::class)
    fun post(url: String, body: ByteArray, contentType: String): RelayAnswer
}

object RelayLogUpload {
    const val LOGS_PATH = "/v1/logs"
    private const val CRASH_PATH = "/v1/crash"
    /** The relay's cap on one gzipped body (server/crash-relay/src/logs.js LOG_LIMITS.maxBodyBytes). */
    const val MAX_BODY_BYTES = 1024 * 1024
    const val CONTENT_TYPE = "application/gzip"
    private const val MAX_VERSION_CHARS = 100
    private const val UNKNOWN = "unknown"

    /**
     * The logs address for the crash relay at [crashUrl] (the build's -PcrashRelayUrl, which ends in
     * /v1/crash): the same Worker, path /v1/logs. Empty when there is no relay.
     */
    fun logsUrl(crashUrl: String): String {
        val base = crashUrl.trim()
        if (base.isEmpty()) return ""
        return base.removeSuffix(CRASH_PATH).trimEnd('/') + LOGS_PATH
    }

    /**
     * The day (yyyy-MM-dd) [file] is stored under: the date its name starts with ([PendingLogs]: the
     * phone's day the file began), or for a name without one the day it was last written. Never the
     * day it is sent: a file the relay stored but whose answer was lost is sent again, perhaps after
     * midnight, and must land on the same key, or the relay would keep it twice.
     */
    fun dayOf(file: File): String {
        STAMP_DAY.find(file.name)?.destructured?.let { (y, m, d) ->
            if (m.toInt() in 1..12 && d.toInt() in 1..31) return "$y-$m-$d"
        }
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(file.lastModified()))
    }

    /**
     * The app version that wrote [file]: its first line's `log_start` names it (DebugLog), at every
     * level. [installed] (the version now) only for a file without one: a file written before an
     * update and sent after it is still the old version's.
     */
    fun versionOf(file: File, installed: String): String {
        val first = file.bufferedReader(Charsets.UTF_8).use { it.readLine() } ?: return installed
        if (!LOG_START.containsMatchIn(first)) return installed
        return APP.find(first)?.groupValues?.get(1)?.replace(ESCAPE) { it.groupValues[1] } ?: installed
    }

    /** The address one file goes to: its level, the install, the app version, its [day] and the file name with .gz. */
    fun uploadUrl(logsUrl: String, level: LogLevel, installId: String, appVersion: String, day: String, fileName: String): String {
        val params = listOf("level" to level.wire, "installId" to installId, "appVersion" to appVersion(appVersion), "day" to day, "file" to "$fileName.gz")
        return "$logsUrl?" + params.joinToString("&") { (k, v) -> "$k=${encode(v)}" }
    }

    /** [version] as the relay takes it: one line of printable ASCII, at most 100 characters, never empty. */
    fun appVersion(version: String): String = version
        .map { c -> if (c == '\n' || c == '\r' || c == '\t') ' ' else if (c in ' '..'~') c else '?' }
        .joinToString("").trim().take(MAX_VERSION_CHARS).trim().ifEmpty { UNKNOWN }

    /**
     * The lines of a file as they leave at [level]. Lines are scrubbed when they are written
     * (DebugLog); here the level's allowlist is applied once more, so a line never leaves with more
     * than its level allows. At [LogLevel.WORDS] the dictionary check was made when the line was
     * written (with the dictionary then loaded): a word still there keeps passing it. A file is sent
     * only at the level it was written at ([PendingLogs.levelOf]), and only while that level is on
     * ([LogChoice.kept]), so no line of a higher level is sent here.
     */
    fun linesAt(level: LogLevel, lines: List<String>): List<String> = when (level) {
        LogLevel.FULL -> lines
        LogLevel.ANON -> lines.mapNotNull { DumpScrubber.event(it) }
        LogLevel.WORDS -> lines.mapNotNull { DumpScrubber.event(it, DumpScrubber.Mode.WORDS, CHECKED_WHEN_WRITTEN) }
    }

    /** Words already checked against the dictionary when their line was written. */
    private val CHECKED_WHEN_WRITTEN = DumpScrubber.CommonWords { _, _ -> true }

    fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size / 4 + 64)
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    /**
     * The relay's answer as a result: 2xx sent, 429 later, 400/409/413/415 never (409: another file is
     * stored under this name), the rest later.
     */
    fun resultOf(answer: RelayAnswer): LogUploadResult = when (answer.status) {
        in 200..299 -> LogUploadResult.Sent
        429 -> LogUploadResult.RateLimited(CODE.find(answer.body)?.groupValues?.get(1), answer.retryAfter?.trim()?.toLongOrNull()?.takeIf { it >= 0 })
        400, 409, 413, 415 -> LogUploadResult.Rejected(answer.status, errorOf(answer.body) ?: "HTTP ${answer.status}")
        else -> LogUploadResult.Failed(errorOf(answer.body)?.let { "HTTP ${answer.status}: $it" } ?: "HTTP ${answer.status}")
    }

    private fun errorOf(body: String): String? =
        ERROR.find(body)?.groupValues?.get(1)?.replace(ESCAPE) { it.groupValues[1] }?.take(MAX_REASON_CHARS)

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private const val MAX_REASON_CHARS = 200
    /** The date a log file's name starts with: `yyyyMMdd-HHmmss-SSS` (DebugLog's stamp). */
    private val STAMP_DAY = Regex("^(\\d{4})(\\d{2})(\\d{2})-\\d{6}-")
    private val LOG_START = Regex("\"e\"\\s*:\\s*\"log_start\"")
    private val APP = Regex("\"app\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.){1,200})\"")
    private val CODE = Regex("\"code\"\\s*:\\s*\"([a-z_]{1,40})\"")
    private val ERROR = Regex("\"error\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val ESCAPE = Regex("\\\\(.)")
}

/**
 * Sends files at [level] ([RelayLogUpload.linesAt]) to the relay's logs address [url] for install
 * [installId], each with the version that wrote it ([RelayLogUpload.versionOf]; [appVersion], the one
 * installed, for a file that does not say) and under its own day ([RelayLogUpload.dayOf]). A file whose
 * gzip is past the relay's cap is not sent: the relay would refuse it anyway. [ready] is asked once the
 * body is made, right before it is posted: null lets it go; a result (the level turned off since,
 * [LogUploadResult.TurnedOff]; a metered network for an automatic run) is returned instead, unsent.
 */
class RelayLogSender(
    private val url: String,
    private val level: LogLevel,
    private val installId: String,
    private val appVersion: String,
    private val ready: () -> LogUploadResult? = { null },
    private val transport: BodyPost,
) : LogSender {

    override fun send(file: File): LogUploadResult = try {
        val raw = if (level == LogLevel.FULL) {
            file.readBytes()
        } else {
            RelayLogUpload.linesAt(level, file.readLines(Charsets.UTF_8)).joinToString("") { "$it\n" }.toByteArray(Charsets.UTF_8)
        }
        val body = RelayLogUpload.gzip(raw)
        if (body.size > RelayLogUpload.MAX_BODY_BYTES) {
            LogUploadResult.Rejected(413, "larger than ${RelayLogUpload.MAX_BODY_BYTES} bytes gzipped")
        } else {
            val version = RelayLogUpload.versionOf(file, appVersion)
            val target = RelayLogUpload.uploadUrl(url, level, installId, version, RelayLogUpload.dayOf(file), file.name)
            ready() ?: RelayLogUpload.resultOf(transport.post(target, body, RelayLogUpload.CONTENT_TYPE))
        }
    } catch (e: IOException) {
        LogUploadResult.Failed(e.message ?: e.javaClass.simpleName)
    } catch (e: RuntimeException) {
        // A broken URL or a TLS problem the platform reports unchecked: still only a failed try.
        LogUploadResult.Failed(e.message ?: e.javaClass.simpleName)
    }
}

/** One run's outcome: files taken, files dropped as never takeable, and what stopped it (null: it went through). */
data class LogRun(val sent: Int, val dropped: Int, val stoppedBy: LogUploadResult?, val turnedOff: Boolean = false)

/**
 * Sends finished log files one at a time, oldest first, each at the level it was written at
 * ([PendingLogs.levelOf]) through [senderFor] that level.
 */
class RelayLogQueue(private val senderFor: (LogLevel) -> LogSender) {

    /** One sender for every level (tests). */
    constructor(sender: LogSender) : this({ _: LogLevel -> sender })

    /**
     * Sends [files] in order. A file the relay took or will never take (400, 409, 413, 415) is deleted;
     * a limit or a failure (no network, a 404 from a relay without the logs path yet, a 5xx) stops
     * the run and every file stays for the next one. [wanted] is asked for a file's level before it
     * goes, and the sender asks again right before posting ([RelayLogSender], [LogUploadResult.TurnedOff]):
     * a level turned off meanwhile is not sent (its switch deletes its files). A file held back
     * ([PendingLogs.isHeld]: recorded before the relay consent) is never sent; it stays on the phone.
     */
    fun send(files: List<File>, wanted: (LogLevel) -> Boolean): LogRun {
        var sent = 0
        var dropped = 0
        var turnedOff = false
        for (file in files) {
            if (PendingLogs.isHeld(file)) continue
            val level = PendingLogs.levelOf(file)
            if (!wanted(level)) { turnedOff = true; continue }
            if (!file.exists()) continue
            when (val result = senderFor(level).send(file)) {
                LogUploadResult.Sent -> { file.delete(); sent++ }
                is LogUploadResult.Rejected -> { file.delete(); dropped++ }
                LogUploadResult.TurnedOff -> turnedOff = true
                is LogUploadResult.RateLimited, is LogUploadResult.Failed -> return LogRun(sent, dropped, result, turnedOff)
            }
        }
        return LogRun(sent, dropped, null, turnedOff)
    }
}

/** When logs go: at most once a day; after a failure, an hour later; after a limit, when it says (#336). */
object LogSchedule {
    const val HOUR_MS = 3_600_000L
    const val DAY_MS = 24 * HOUR_MS

    fun due(nextAt: Long, now: Long): Boolean = now >= nextAt

    fun nextAfter(run: LogRun, now: Long): Long = now + when (val stop = run.stoppedBy) {
        null, LogUploadResult.Sent, is LogUploadResult.Rejected, LogUploadResult.TurnedOff -> DAY_MS
        is LogUploadResult.Failed -> HOUR_MS
        is LogUploadResult.RateLimited -> ((stop.retryAfterSeconds ?: 0L) * 1000L).coerceIn(HOUR_MS, DAY_MS)
    }
}

/** Who records debug logs, at which level, and who sends them (#336). */
object LogChoice {
    /**
     * The level logs are recorded at, or null when none are: Debug mode its full log, always (Share
     * logs works without a relay); "Anonymous typing stats" ([stats]) only with a relay, with the
     * corrected words when [words] is on too.
     */
    fun level(debugMode: Boolean, stats: Boolean, words: Boolean, relay: Boolean): LogLevel? = when {
        debugMode -> LogLevel.FULL
        stats && relay -> if (words) LogLevel.WORDS else LogLevel.ANON
        else -> null
    }

    /** Logs leave by themselves only through the relay, at the level recorded. */
    fun uploads(debugMode: Boolean, stats: Boolean, words: Boolean, relay: Boolean): Boolean =
        relay && level(debugMode, stats, words, relay) != null

    /**
     * The levels whose files waiting on the phone may stay and be sent, each at its own level: Debug
     * mode's full log while Debug mode is on; "Anonymous typing stats" while it is on (with a relay);
     * "Also send corrected words" while it is on too. Each switch turned off deletes only its own
     * files, and a line is never sent at another level than it was written at.
     */
    fun kept(debugMode: Boolean, stats: Boolean, words: Boolean, relay: Boolean): Set<LogLevel> = buildSet {
        if (debugMode) add(LogLevel.FULL)
        if (stats && relay) {
            add(LogLevel.ANON)
            if (words) add(LogLevel.WORDS)
        }
    }

    /**
     * The version of Debug mode's consent that covers sending its full log through the relay (#336).
     * An install that accepted none (one upgraded from before #336, when Debug mode's consent did not
     * say so) or an older one is asked again; a new consent text that changes what is sent or what it is used for raises it.
     * Version 2 says that a model of typing is built from the logs (#1179).
     */
    const val FULL_CONSENT_VERSION = 2

    /** Whether the consent version [accepted] (0: none) covers sending Debug mode's full log. */
    fun fullConsented(accepted: Int): Boolean = accepted >= FULL_CONSENT_VERSION

    /**
     * The version of "Anonymous typing stats"' consent (#890). Version 1 names every kind of data the
     * statistics level sends (DumpScrubber.FIELDS), version 2 also that a model of
     * typing is built from its logs (#1179); an install that turned the switch on before it (0:
     * no version stored) or under an older one is asked again ([statsConsentPending]). A new consent
     * text that changes what is sent or what it is used for raises it.
     */
    const val STATS_CONSENT_VERSION = 2

    /** Whether the stats consent version [accepted] (0: none) covers sending the statistics. */
    fun statsConsented(accepted: Int): Boolean = accepted >= STATS_CONSENT_VERSION

    /**
     * Whether "Anonymous typing stats" is on (in a build with a relay) but its consent of this version
     * was never accepted. Its page asks once; until the user agrees, neither the stats' logs nor the
     * corrected words' are sent: they wait on the phone.
     */
    fun statsConsentPending(stats: Boolean, relay: Boolean, statsConsent: Int): Boolean =
        relay && stats && !statsConsented(statsConsent)

    /**
     * The version of "Also send corrected words"' consent (#437). Version 1 names every case words are
     * sent in, version 2 also the model of typing (#1179); an install that turned the switch on before it
     * (0: no version stored) or under an older one is asked again ([wordsConsentPending]). A new consent text that
     * changes what is sent or what it is used for raises it.
     */
    const val WORDS_CONSENT_VERSION = 2

    /** Whether the words consent version [accepted] (0: none) covers sending the corrected words. */
    fun wordsConsented(accepted: Int): Boolean = accepted >= WORDS_CONSENT_VERSION

    /**
     * Whether the corrected words are recorded now: their switch ([words]) is on and its consent of this
     * version accepted ([wordsConsent]). Until then the stats record as if the switch were off: word
     * lengths only ([LogLevel.ANON]).
     */
    fun wordsRecorded(words: Boolean, wordsConsent: Int): Boolean = words && wordsConsented(wordsConsent)

    /**
     * Whether "Also send corrected words" is on (with the stats, in a build with a relay) but its consent
     * of this version was never accepted: an install that turned it on before #437. Its page asks once;
     * until the user agrees no words are recorded or sent, and its words logs wait on the phone.
     */
    fun wordsConsentPending(stats: Boolean, words: Boolean, relay: Boolean, wordsConsent: Int): Boolean =
        relay && stats && words && !wordsConsented(wordsConsent)

    /**
     * The levels whose waiting files may be sent now: those [kept], but Debug mode's full log only
     * once [fullConsent], the relay consent accepted, is of this version ([fullConsented]), the stats
     * and the corrected words only once [statsConsent] is ([statsConsented]), and the corrected words
     * only once [wordsConsent] is too ([wordsConsented]). Until then their files stay on the phone:
     * they go once the user agrees again, or are deleted when the switch turns off.
     */
    fun sent(debugMode: Boolean, stats: Boolean, words: Boolean, relay: Boolean, fullConsent: Int, wordsConsent: Int, statsConsent: Int): Set<LogLevel> =
        kept(debugMode, stats, words, relay)
            .let { if (fullConsented(fullConsent)) it else it - LogLevel.FULL }
            .let { if (wordsConsented(wordsConsent)) it else it - LogLevel.WORDS }
            .let { if (statsConsented(statsConsent)) it else it - LogLevel.ANON - LogLevel.WORDS }
}

/** Where "Anonymous typing stats" keeps its choices and its next upload time. */
interface LogUploadStore {
    /** "Anonymous typing stats". */
    var autoSend: Boolean
    /** The version of the stats' consent accepted ([LogChoice.STATS_CONSENT_VERSION]); 0 when none. */
    var statsConsent: Int
    /** "Also send corrected words", on top of [autoSend]. */
    var words: Boolean
    /** The version of the words' consent accepted ([LogChoice.WORDS_CONSENT_VERSION]); 0 when none. */
    var wordsConsent: Int
    var nextUploadAt: Long
}

/**
 * "Anonymous typing stats" (#336): on makes the install id the logs go under (the switch's
 * explanation names it) and waits a day, so the first upload holds a day of typing; off turns "Also
 * send corrected words" off with it. After a change it calls [refresh], which reads the level again
 * and deletes the files of the levels no longer on ([LogChoice.kept]): the stats turned off delete
 * their own and the corrected words', never Debug mode's full log.
 */
class RelayLogSwitch(private val store: LogUploadStore, private val installId: InstallId, private val refresh: () -> Unit) {

    /**
     * Turns it on at [now], once its consent was agreed to (the first time, or asked again, #890),
     * storing that consent's version; returns the install id the logs go under.
     */
    fun turnOn(now: Long): String {
        val id = installId.getOrCreate()
        store.nextUploadAt = now + LogSchedule.DAY_MS
        store.statsConsent = LogChoice.STATS_CONSENT_VERSION
        store.autoSend = true
        return id
    }

    fun turnOff() {
        store.autoSend = false
        store.statsConsent = 0
        turnWordsOff()
    }

    /**
     * The user agreed to "Also send corrected words"' consent: a first opt-in, or the same switch asked
     * again (#437). Its version is stored with it, so its words are recorded and its logs waiting
     * since are sent.
     */
    fun turnWordsOn() {
        store.wordsConsent = LogChoice.WORDS_CONSENT_VERSION
        store.words = true
        refresh()
    }

    /**
     * "Also send corrected words" turned off, or its consent declined when asked again (#437): its
     * logs not sent yet are deleted, and turned on again it asks again.
     */
    fun turnWordsOff() {
        store.words = false
        store.wordsConsent = 0
        refresh()
    }
}
