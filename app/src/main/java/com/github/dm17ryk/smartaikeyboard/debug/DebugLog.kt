package com.github.dm17ryk.smartaikeyboard.debug

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.about.FeatureUse
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher
import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Debug-mode settings, kept apart from the keyboard style. */
class DebugPrefs(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /**
     * Debug mode: log keys, corrections and engine decisions on the phone, words included, to share or
     * to send through the crash relay (#336). Settings turns it on only after the consent dialog (#231),
     * which says the log is sent. Always off in the Play build (#180), whatever the file holds (an
     * install moved over from a test build): the crash dump's debug events, the install id on crash
     * reports and the full log level all follow this one flag.
     */
    var enabled: Boolean
        get() = Distribution.DEBUG_MODE && prefs.getBoolean(KEY_ENABLED, false)
        set(v) = prefs.edit().putBoolean(KEY_ENABLED, v).apply()

    private val tokenStore = TokenStore(PrefsSlots(prefs), KeystoreCipher())

    /** GitHub token that reads the debug repository's new builds (dev builds only); kept encrypted. */
    val token: String get() = tokenStore.read()

    /** Whether a token is saved; does not decrypt it, so it is cheap on the main thread. */
    val hasToken: Boolean get() = tokenStore.isSaved()

    /** Saves the token encrypted, or deletes it when blank; false if it could not be encrypted or stored. Off the main thread only. */
    fun saveToken(value: String): Boolean = tokenStore.write(value)


    var lastUpdateCheckAt: Long
        get() = prefs.getLong(KEY_LAST_CHECK, 0L)
        set(v) = prefs.edit().putLong(KEY_LAST_CHECK, v).apply()

    /** Human-readable result of the last update check or install, shown by Check for update. */
    var status: String
        get() = prefs.getString(KEY_STATUS, "").orEmpty()
        set(v) = prefs.edit().putString(KEY_STATUS, v).apply()

    /** Human-readable result of the last log send ([LogSendStatus]), shown under Send logs now (#368). */
    var logStatus: String
        get() = prefs.getString(KEY_LOG_STATUS, "").orEmpty()
        set(v) = prefs.edit().putString(KEY_LOG_STATUS, v).remove(KEY_LOG_REFUSAL).apply()

    /** Why the send of [logStatus] did not begin: its line leads to where that is allowed (#1304). Null when it did. */
    val logRefusal: LogSendRefusal?
        get() = prefs.getString(KEY_LOG_REFUSAL, null).let { name -> LogSendRefusal.entries.firstOrNull { it.name == name } }

    /** Keeps [status] as [logStatus], with what refused the send, if anything did. */
    fun keepLogStatus(status: String, refusal: LogSendRefusal?) =
        prefs.edit().putString(KEY_LOG_STATUS, status).putString(KEY_LOG_REFUSAL, refusal?.name).apply()

    companion object {
        /** Shared-preferences file name; holds the token, so it is excluded from backup (backup_rules.xml, data_extraction_rules.xml). */
        const val FILE = "debug"
        const val KEY_ENABLED = "enabled"

        private const val KEY_LAST_CHECK = "last_check"
        private const val KEY_STATUS = "status"
        private const val KEY_LOG_STATUS = "log_status"
        private const val KEY_LOG_REFUSAL = "log_refusal"
    }
}

private class PrefsSlots(private val prefs: SharedPreferences) : SecretSlots {
    override fun get(key: String): String? = prefs.getString(key, null)

    /** commit(), not apply(): old token keys are deleted right after, so the new value must be on disk first. Never on the main thread. */
    override fun put(values: Map<String, String?>): Boolean {
        val editor = prefs.edit()
        values.forEach { (key, value) -> if (value == null) editor.remove(key) else editor.putString(key, value) }
        return editor.commit()
    }
}

/**
 * The debug log: one JSON object per line in files/debug/pending, written off the main thread, at
 * the [level] chosen (#336): Debug mode's full log, or without it "Anonymous typing stats" (each line
 * through [DumpScrubber], no words) and "Also send corrected words" ([DumpScrubber.Mode.WORDS], common
 * words of corrections only, checked against the loaded dictionary through [commonWords]). Nothing is
 * written at no level, and nothing while [paused] (password and private fields, incognito). The files
 * waiting there stay under [PendingLogs.MAX_BYTES], oldest dropped first, each named with its level.
 * [RelayLogs] sends the finished files through the crash relay, each at its own level, and deletes
 * them once taken; a failed try keeps them. [LogShare] zips them for the share sheet. A switch turned
 * off deletes its level's files only ([refresh], [LogChoice.kept], #231).
 */
object DebugLog {
    private const val TAG = "DebugLog"
    /** Folder under filesDir for the logs; excluded from backup (backup_rules.xml, data_extraction_rules.xml). */
    const val DIR = "debug"
    /**
     * A file is closed and queued for upload once it grows past this size; the next event starts a
     * new file in the same session. Only such a cut leaves a file this big (the typist fit, #250, reads
     * the file after it as the same session).
     */
    internal const val MAX_FILE_BYTES = 256 * 1024L
    /** Events kept in memory for a crash report: the last moments before it. */
    const val RECENT_EVENTS = 200

    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "debug-log") }
    @Volatile private var logs: PendingLogs? = null
    /** What is recorded ([LogChoice.level]); null: nothing. */
    @Volatile var level: LogLevel? = null
        private set
    /** Whether anything is recorded. */
    val enabled: Boolean get() = level != null
    /** Debug mode: only then are the last events kept for a crash report ([recentEvents]). */
    @Volatile private var debugMode: Boolean = false
    /**
     * Which words count as common at [LogLevel.WORDS]: the keyboard sets the loaded dictionary's
     * ([com.github.dm17ryk.smartaikeyboard.engine.Corrector.isCommon]). Until then, none: every word
     * becomes its length.
     */
    @Volatile var commonWords: DumpScrubber.CommonWords = DumpScrubber.CommonWords.NONE
    /** True in fields whose text must never be recorded. */
    @Volatile var paused: Boolean = false
        set(value) {
            // An address typed while the log was paused or resumed must not go on in the next field ([LogMask.reset]).
            if (field != value) resetMask()
            field = value
        }

    /** A new field starts: what was going on in the last one ends in the log's masking, on the writer thread. */
    fun fieldStarted() {
        resetMask()
    }

    /** The writer's mask on its thread, in order after the events logged so far. */
    private fun resetMask() {
        writer.execute { mask.reset() }
    }

    /**
     * Whether the text of an event is part of an address ([AddressToken.around]), read from the keyboard's own copy of the
     * field, never from the editor: set by the keyboard. It is asked for every event that holds typed text, on the thread that
     * logs it, and only in Debug mode. While the keyboard's copy of the field is not known the answer is yes if the field held
     * an address before and no if it never did; the key state of [LogMask] is the second line.
     */
    @Volatile var addressProbe: (() -> Boolean)? = null
    /**
     * The user's Never suggest words (#45), set by the keyboard: never written to a log. Every text in
     * an event has them as stars ([BlockedWords.mask]), at every level, also in the events kept for a
     * crash report.
     */
    @Volatile var hidden: BlockedWords = BlockedWords.EMPTY
    /** The fields of the first event in each file: phone model and app version (the upload folder names neither). */
    @Volatile private var startFields: List<Pair<String, Any?>> = emptyList()
    private var current: File? = null // touched only on the writer thread

    /**
     * The levels agreed to under the consent texts of now: a file begun at one of them says so ("forModel"), and only
     * such a file is used for the model of typing (#1179).
     */
    @Volatile private var agreed: Set<LogLevel> = emptySet()
    private var currentAgreed = false // of [current]; touched only on the writer thread

    fun init(context: Context) {
        logs = PendingLogs(File(File(context.filesDir, DIR), "pending").apply { mkdirs() })
        startFields = listOf(
            "maker" to Build.MANUFACTURER,
            "model" to Build.MODEL,
            "android" to Build.VERSION.SDK_INT,
            "app" to CrashCatcher.version(context),
        )
        debugMode = DebugPrefs(context).enabled
        level = RelayLogs.level(context)
        agreed = RelayLogs.sentLevels(context)
        FeatureUse.init(context)
    }

    /** Finds the log directory when nothing in this process has called [init] yet (e.g. Settings alone). */
    fun ensureInit(context: Context) {
        if (logs == null) init(context)
    }

    /**
     * Turns debug mode on or off. Turning it off also deletes its full logs waiting on the phone and
     * any zip made to share them (#231, [refresh]); the stats' logs stay while their switch is on, and
     * the kept crash reports stay, they belong to the crash card.
     */
    fun setEnabled(context: Context, on: Boolean) {
        DebugPrefs(context).enabled = on
        ensureInit(context)
        debugMode = on && Distribution.DEBUG_MODE
        if (!on) {
            recent.clear()
            LogShare.clear(context)
            // Turned on again, Debug mode asks again: its consent is given with the switch (#336).
            RelayPrefs(context).logsFullConsent = 0
        }
        refresh(context)
    }

    /**
     * Debug mode's relay consent of this version was accepted (#336). On the writer thread, after the
     * events logged so far: the file being written is closed, every Debug mode file waiting is held
     * back ([PendingLogs.holdBack]: kept, never sent), and only then is the consent saved, so no
     * upload can see the consent before what was recorded without it is held back. When one of them
     * cannot be held back (the folder unreadable, a rename failed), the consent is not saved: nothing at
     * Debug mode's level is sent, and the consent is asked again the next time. Call it before Debug
     * mode is turned on, so its first events after the consent go to a new file. With the consent there
     * already nothing is held back: what was recorded since then may be sent (#1304).
     */
    fun acceptFullConsent(context: Context) {
        ensureInit(context)
        val app = context.applicationContext
        writer.execute {
            if (LogChoice.fullConsented(RelayPrefs(app).logsFullConsent)) return@execute
            current = null
            if (logs?.holdBack() == true) {
                RelayPrefs(app).logsFullConsent = LogChoice.FULL_CONSENT_VERSION
                agreed = RelayLogs.sentLevels(app)
            } else {
                Log.w(TAG, "relay consent not saved: a log from before it could not be held back")
            }
        }
    }

    /**
     * Reads the level again after a switch changed (Debug mode, "Anonymous typing stats", "Also send
     * corrected words"), and deletes the waiting files of every level no longer on ([LogChoice.kept]):
     * the stats turned off delete their own files and the corrected words', Debug mode turned off its
     * full log; the others stay. While any level is on, the install id its files go under exists.
     */
    fun refresh(context: Context) {
        ensureInit(context)
        val now = RelayLogs.level(context)
        level = now
        if (now != null) InstallId.of(context).getOrCreate()
        // On the writer thread, after a consent saved there ([acceptFullConsent]) and the events logged so far.
        val app = context.applicationContext
        writer.execute { agreed = RelayLogs.sentLevels(app) }
        val drop = LogLevel.entries.toSet() - RelayLogs.keptLevels(context)
        if (drop.isEmpty()) return
        // Queued after the events logged so far, so none of them is written after the delete.
        writer.execute {
            if (current?.let { PendingLogs.levelOf(it) } in drop) current = null
            if ((logs?.deleteLevels(drop) ?: 0) > 0) LogShare.clear(app)
        }
    }

    /**
     * Records one event: [type] plus its fields (strings, numbers, booleans, lists, maps). The name
     * alone also counts as a use of that feature for the test guide (#223), even with debug mode off.
     */
    fun event(type: String, vararg fields: Pair<String, Any?>) {
        if (paused) return
        FeatureUse.record(type)
        write(type, fields.asList())
    }

    /**
     * Records a feature used outside any text field, such as a Settings page opened: the name only,
     * no fields. [paused] belongs to the keyboard's last field (it stays set after a password or
     * private field closes), so it does not stop the test guide (#223) from counting this use; the log
     * line itself is still left out while paused, like every other event.
     */
    fun textFreeEvent(type: String) {
        FeatureUse.record(type)
        if (!paused) write(type, emptyList())
    }

    private fun write(type: String, fields: List<Pair<String, Any?>>) {
        val at = level ?: return
        val line = line(type, fields)
        // The last events go into a crash report ([recentEvents]), which masks them when it reads them.
        if (debugMode) recent.add(line)
        writer.execute { append(line, at) }
    }

    /** Takes e-mail addresses, phone numbers and card-like digits out of Debug mode's lines (#662); touched only on the writer thread. */
    private val mask = LogMask()

    /**
     * [line] as it is kept at [at]: in Debug mode whole, but for the addresses and numbers [LogMask] takes
     * out (also in the file that [RelayLogs] and [LogShare] send, since they only send what is written);
     * through [DumpScrubber] below it; null: not kept. On the writer thread. Internal for its test.
     */
    internal fun scrubbed(line: String, at: LogLevel): String? = when (at) {
        LogLevel.FULL -> mask.maskLine(line)
        LogLevel.ANON -> DumpScrubber.event(line)
        LogLevel.WORDS -> DumpScrubber.event(line, DumpScrubber.Mode.WORDS, commonWords)
    }

    /** The last events logged in this process, oldest first, as their JSON lines; for a crash report (#241). */
    private val recent = RecentLines(RECENT_EVENTS)

    /**
     * The last events logged, oldest first, masked ([LogMask]) as they are read, not as they are logged, so the typing thread
     * does not pay for it; empty while Debug mode is off. Kept in memory only. Every event of typed text carries its own flag
     * ([LogMask.AD_FIELD]), so a list that begins in the middle of an address is masked as well. When masking fails, the
     * result is one line that says so ([MASK_FAILED_EVENT]), never the unmasked events and never an exception.
     */
    fun recentEvents(): List<String> {
        if (!debugMode) return emptyList()
        val lines = recent.snapshot()
        return try {
            val mask = recentMasker()
            lines.map { mask(it) }
        } catch (e: Exception) {
            Log.w(TAG, "cannot mask the recent events", e)
            listOf(JSONObject().put("t", System.currentTimeMillis()).put("e", MASK_FAILED_EVENT).toString())
        }
    }

    /** Makes the masking function [recentEvents] runs its lines through, one per read; replaced by a test only. */
    internal var recentMasker: () -> (String) -> String = { LogMask().let { m -> { line: String -> m.maskLine(line) } } }

    /** The only line of [recentEvents] when its events could not be masked: an empty list then is told from a quiet keyboard. */
    const val MASK_FAILED_EVENT = "recent_masking_failed"

    /**
     * One event as its JSON line, the [hidden] words in it as stars (#45), in every event and every text
     * of it: the words, their starts of two letters or more ("da", "dam", what was typed on the way to
     * one) and the words that begin with one ("damned", a completion offered for it), also as a part of a
     * compound ([BlockedWords.mask]). A real word such as "dam" is hidden too: the price of never
     * missing a path. When a word field of the event ([WORD_FIELDS]: the typed word, the word picked,
     * the candidates...) has one, every word field of it is stars: "dame" picked for "dam", or the
     * candidates "damp", "dawn", "darn" next to "****", would tell the word. With no list, the line is
     * as before. Internal for its test.
     */
    internal fun line(type: String, fields: List<Pair<String, Any?>>): String = JSONObject().apply {
        val words = hidden
        val starred = !words.isEmpty && fields.any { (k, v) -> k in WORD_FIELDS && tells(v, words) }
        put("t", System.currentTimeMillis())
        put("e", type)
        if (flagsAddress(type, fields)) put(LogMask.AD_FIELD, true)
        fields.forEach { (k, v) -> put(k, if (starred && k in WORD_FIELDS) stars(v, words, candidates = k == CANDIDATES) else toJson(v, words)) }
    }.toString()

    /**
     * Whether the event [type] is flagged when the text it holds is part of an address: the Debug mode's full level only, not
     * the start of a file, and only an event that holds text typed or read in the field ([holdsText]): one of counts, flags and the
     * app's own names carries no flag, and costs no look at the field.
     */
    private fun flagsAddress(type: String, fields: List<Pair<String, Any?>>): Boolean {
        val probe = addressProbe ?: return false
        if (!debugMode || level != LogLevel.FULL || type == "log_start" || !holdsText(fields)) return false
        return try {
            probe()
        } catch (e: RuntimeException) {
            false
        }
    }

    /** Whether a field of [fields] other than the app's own names ([LogMask.APP_FIELDS]) holds a text, in a list or a map too. */
    internal fun holdsText(fields: List<Pair<String, Any?>>): Boolean = fields.any { (k, v) -> k !in LogMask.APP_FIELDS && hasText(v) }

    private fun hasText(v: Any?): Boolean = when (v) {
        null -> false
        is CharSequence -> v.isNotEmpty()
        is Map<*, *> -> v.entries.any { hasText(it.key) || hasText(it.value) }
        is Iterable<*> -> v.any { hasText(it) }
        is Array<*> -> v.any { hasText(it) }
        else -> false
    }

    /** The fields of an event that hold the word before the typed one or a word next to it: the last part of an address may be there. */
    internal val CONTEXT_FIELDS = setOf("context", "next")

    /**
     * The fields of the typing events that hold the word being typed, or a word offered, put in or
     * picked for it (AutocorrectSession, FinalEditLearner, the suggestion strip): never "context" or
     * "text", the words around it, which [BlockedWords.mask] looks at on their own.
     */
    internal val WORD_FIELDS = setOf(
        "typed", "word", "picked", "committed", "candidates", "shown", "auto", "phrase", "unmixed", "restored",
        "learnsIfKept", "learned", "corrected", "final", "merged", "parts", "joined", "split",
    )
    private const val CANDIDATES = "candidates"

    /** Whether a text in [v] has a [hidden] word, a start of one or a completion ([BlockedWords.mask]). */
    private fun tells(v: Any?, hidden: BlockedWords): Boolean = when (v) {
        is Iterable<*> -> v.any { tells(it, hidden) }
        is CharSequence -> v.toString().let { hidden.mask(it, prefixes = true) != it }
        else -> false
    }

    /**
     * [v] as JSON with every text a star per character, its spaces kept; numbers and flags stay. Of
     * the [candidates], `[[word, kind, score, cost], ...]`, only each word.
     */
    private fun stars(v: Any?, hidden: BlockedWords, candidates: Boolean = false): Any = when (v) {
        is Iterable<*> -> JSONArray().apply { v.forEach { put(if (candidates) candidateStars(it, hidden) else stars(it, hidden)) } }
        is CharSequence -> String(CharArray(v.length) { i -> if (v[i].isWhitespace()) v[i] else MASK })
        else -> toJson(v, hidden)
    }

    /** One candidate, `[word, kind, score, cost]`, with its word as stars ([stars]). */
    private fun candidateStars(c: Any?, hidden: BlockedWords): Any =
        if (c is Iterable<*>) JSONArray().apply { c.forEachIndexed { i, x -> put(if (i == 0) stars(x, hidden) else toJson(x, hidden)) } }
        else stars(c, hidden)

    private const val MASK = '*'

    /** A new file starts with a "log_start" event naming the phone and the app version (at [at]'s level). */
    private fun append(raw: String, at: LogLevel) {
        val pending = logs ?: return
        val kept = scrubbed(raw, at) ?: return
        try {
            // A file holds one level, agreed to or not: either changed since starts a new file.
            val forModel = at in agreed
            if (current?.let { PendingLogs.levelOf(it) } != at || currentAgreed != forModel) current = null
            val file = current ?: pending.startFile(STAMP.get()!!.format(Date()), at, MAX_FILE_BYTES).also {
                current = it
                currentAgreed = forModel
                scrubbed(line("log_start", startFields + ("forModel" to forModel)), at)?.let { start -> it.appendText(start + "\n", Charsets.UTF_8) }
            }
            file.appendText(kept + "\n", Charsets.UTF_8)
            if (file.length() > MAX_FILE_BYTES) current = null
        } catch (e: java.io.IOException) {
            Log.w(TAG, "cannot write the debug log", e)
        }
    }

    /**
     * Closes the file being written and returns every finished file, oldest first. Blocks until the
     * events logged so far are on disk; call it off the main thread.
     */
    fun closeAndList(): List<File> = writer.submit<List<File>> {
        current = null
        logs?.finishAll().orEmpty()
    }.get()

    /** Waits until what was handed to the writer so far is done, as a consent just given ([acceptFullConsent]); off the main thread. */
    fun awaitWriter() {
        writer.submit {}.get()
    }

    /** [v] as JSON, every text in it with the [hidden] words, their starts and completions as stars ([line]). */
    private fun toJson(v: Any?, hidden: BlockedWords): Any = when (v) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().apply { v.forEach { (k, x) -> put(hidden.mask(k.toString(), prefixes = true), toJson(x, hidden)) } }
        is Iterable<*> -> JSONArray().apply { v.forEach { put(toJson(it, hidden)) } }
        is Double -> if (v.isFinite()) Math.round(v * 100) / 100.0 else v.toString()
        is Number, is Boolean -> v
        else -> hidden.mask(v.toString(), prefixes = true)
    }

    private val STAMP: ThreadLocal<SimpleDateFormat> =
        ThreadLocal.withInitial { SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US) }
}
