package com.github.dm17ryk.smartaikeyboard.ime

import android.os.SystemClock

/**
 * How long the keyboard waits for the editor (#782). Each read is a call into the app that waits for
 * its answer, up to 2 s per read on Android 12 to 16 (the system's own limit; then it gives null), and
 * a key can make about a dozen. An app that is busy then holds the keyboard's main thread for 20 s or
 * more, past the 5 s after which Android reports the keyboard as not responding.
 *
 * - One key, a pick from the strip, a selection report ([during], a "scope") may wait [limitMs] in all.
 *   Once its reads took that long, every later read of it gives null without asking the editor ("a
 *   cut"): the worst scope waits [limitMs] and one read more. Null, as an editor that gives nothing:
 *   never empty text, which would read as the start of the field.
 * - A tap the user waits for (#808: Undo, Redo, the Undo menu, a tool on the field's text;
 *   [duringTap]) may wait [TAP_LIMIT_MS] in all, and its cut starts no pause.
 * - After a cut of a key's scope the editor is not asked at all for a while ([pausedUntil]): 1 s, ended
 *   sooner by the next selection report ([reportArrived]); after a cut again 2 s, then 4 s, which only
 *   time ends; [RECOVER_MS] with no cut sets it back to 1 s. Keys in that time type plain ([plain]); a
 *   tap in that time reads nothing either.
 * - A read outside a scope (a read due after the keys, a tool) is a scope of its own, and refused too
 *   while a pause lasts.
 *
 * What a cut leaves unread is not known: the readers that would write by it go the safe way instead
 * ([refusing]). Main thread only.
 */
class ReadLimit(
    private val limitMs: Long = LIMIT_MS,
    private val clock: () -> Long = { SystemClock.uptimeMillis() },
    private val tapLimitMs: Long = TAP_LIMIT_MS,
) {
    /** One cut, for the debug log's `read_cut`: counts and times only. */
    data class Cut(val kind: String, val ms: Long, val reads: Int, val refused: Int, val pauseMs: Long)

    /** Called once for each cut, when its scope ends. */
    var onCut: (Cut) -> Unit = {}

    private var depth = 0
    private var kind = ""
    /** The time this scope's reads took, and how many reached the editor or were refused. */
    private var spent = 0L
    private var reads = 0
    private var refused = 0
    /** This scope was cut, starting a pause of [cutPause] ms. */
    private var cutHere = false
    private var cutPause = 0L
    /** What this scope may wait in all, and whether its cut starts a pause: a key's, or a tap's ([duringTap]). */
    private var scopeLimit = limitMs
    private var scopePauses = true

    /** The editor is not asked before this time (uptime ms); 0 for no pause. */
    private var pausedUntil = 0L
    /** How long the next cut pauses. */
    private var nextPause = FIRST_PAUSE_MS
    /** The pause on now came from a cut after another one: only its time ends it, not a report. */
    private var pauseLong = false
    /** When the last cut that paused was (uptime ms). */
    private var lastCutAt = Long.MIN_VALUE / 2
    /** When the last cut of any scope was (uptime ms), for [slowSpells]. */
    private var lastSlowAt = Long.MIN_VALUE / 2

    /** The cuts so far (for the tests). */
    var cuts = 0
        private set

    /**
     * The slow spells so far: a cut with none for [RECOVER_MS] before it starts one. What the keyboard
     * tells the user about a slow app it tells once a spell (#808).
     */
    var slowSpells = 0
        private set

    /**
     * This scope began within a pause: it reads nothing at all, and a key types exactly what was
     * pressed, as in a field with no correction.
     */
    var plain = false
        private set

    /** Reads now give null without asking the editor: this scope was cut or is [plain], or a pause is on. */
    val refusing: Boolean
        get() = (depth > 0 && (plain || spent >= scopeLimit)) || clock() < pausedUntil

    /** Runs [block] as one scope named [kind] (the log's key kind); a scope inside another is part of it. */
    fun <T> during(kind: String, block: () -> T): T = scope(kind, limitMs, pauses = true, block)

    /**
     * Runs [block] as one tap the user waits for (#808): Undo, Redo, the Undo menu, a tool on the field's
     * text. It may wait [tapLimitMs] in all, and its cut starts no pause and lengthens none: the pause is
     * for the keys, and a key after a slow tap finds out by itself whether the app is slow. A scope
     * inside another is part of it.
     */
    fun <T> duringTap(kind: String, block: () -> T): T = scope(kind, tapLimitMs, pauses = false, block)

    private fun <T> scope(kind: String, limit: Long, pauses: Boolean, block: () -> T): T {
        if (depth == 0) begin(kind, limit, pauses)
        depth++
        try {
            return block()
        } finally {
            depth--
            if (depth == 0) end()
        }
    }

    private fun begin(kind: String, limit: Long, pauses: Boolean) {
        this.kind = kind
        scopeLimit = limit
        scopePauses = pauses
        spent = 0L
        reads = 0
        refused = 0
        cutHere = false
        cutPause = 0L
        plain = clock() < pausedUntil
    }

    private fun end() {
        if (cutHere) onCut(Cut(kind, spent, reads, refused, cutPause))
        plain = false
    }

    /**
     * One read: [block] asks the editor, unless reads are refused ([refusing]); then [none], what an
     * editor that gives nothing answers.
     */
    fun <T> read(none: T, block: () -> T): T {
        if (refusing) {
            refused++
            return none
        }
        val started = clock()
        val answer = block()
        took(clock() - started)
        return answer
    }

    private fun took(ms: Long) {
        if (depth == 0) {
            // A read of its own: cut, and logged, when it alone took the limit.
            if (ms < limitMs) return
            cut()
            onCut(Cut(OUTSIDE, ms, 1, 0, cutPause))
            return
        }
        reads++
        spent += ms
        if (spent >= scopeLimit && !cutHere) {
            if (scopePauses) cut() else tapCut()
            cutHere = true
        }
    }

    /** A tap's cut: counted, and part of a slow spell, but no pause. */
    private fun tapCut() {
        spell()
        cuts++
        cutPause = 0L
    }

    /** A cut with none for [RECOVER_MS] before it, of any scope, starts a slow spell. */
    private fun spell() {
        val now = clock()
        if (now - lastSlowAt >= RECOVER_MS) slowSpells++
        lastSlowAt = now
    }

    private fun cut() {
        // No cut for a while: the editor was well again, and this is a first cut. Not after a quick
        // read, nor a quick key: with every second read slow, a key or a report of one read is quick
        // half the time, and the pauses would never grow.
        val now = clock()
        spell()
        if (now - lastCutAt >= RECOVER_MS) nextPause = FIRST_PAUSE_MS
        lastCutAt = now
        cuts++
        cutPause = nextPause
        pauseLong = nextPause > FIRST_PAUSE_MS
        pausedUntil = clock() + nextPause
        nextPause = (nextPause * 2).coerceAtMost(MAX_PAUSE_MS)
    }

    /**
     * A selection report came: the app answers again, so a first pause ends ([pauseLong] ones go on).
     * Call before the report's own scope.
     */
    fun reportArrived() {
        if (!pauseLong) pausedUntil = 0L
    }

    /** A new field: no pause carries over to it. */
    fun fieldStarted() {
        pausedUntil = 0L
        nextPause = FIRST_PAUSE_MS
        pauseLong = false
    }

    companion object {
        /**
         * What one scope may wait for the editor in all. The owner's phone, over 47,940 keys: 15 ms a
         * key at the median, 162 ms at the 99th percentile, 180 ms at most; a slower phone still has room.
         */
        const val LIMIT_MS = 400L
        /**
         * What a tap the user waits for may wait for the editor in all ([duringTap], #808). Undo makes 5
         * to 6 of its 8 reads before its edit: with [LIMIT_MS], steady reads of 70 to 130 ms, at which
         * typing and corrections still work, left every Undo doing nothing (an Undo of a correction from
         * 100 ms), and with uneven reads at a median of 40 ms 21 of 80 taps did nothing (2 before #808).
         * With 1500 ms every tap works at steady reads up to 200 ms, none of 480 uneven taps did nothing,
         * and the worst tap waits 1.5 s and one read; 1000 ms already fails at 200 ms reads.
         */
        const val TAP_LIMIT_MS = 1500L
        const val FIRST_PAUSE_MS = 1000L
        const val MAX_PAUSE_MS = 4000L
        /** Time with no cut that makes the next cut a first one again, its pause [FIRST_PAUSE_MS]. */
        const val RECOVER_MS = 10_000L
        /** The log's kind for a read outside any scope. */
        const val OUTSIDE = "between"
    }
}
