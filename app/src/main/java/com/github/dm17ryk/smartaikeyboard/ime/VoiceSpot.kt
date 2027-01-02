package com.github.dm17ryk.smartaikeyboard.ime

import android.os.Handler
import android.os.SystemClock
import android.view.inputmethod.InputConnection

/** What a field holds around the cursor, as voice typing looks at it (#947). */
internal data class VoiceSpot(val before: String, val selected: String, val after: String) {
    /**
     * The text without a word cut in two; null when that is not known: with nothing left of a side that has text, a long text
     * without a space stands there, which is not an empty field.
     */
    val words: String?
        get() {
            val from = if (before.length < CursorText.BEFORE_WINDOW) before else before.dropWhile { !it.isWhitespace() }
            val to = if (after.length < CursorText.AFTER_WINDOW) after else after.dropLastWhile { !it.isWhitespace() }
            if (from.isBlank() && before.isNotBlank() || to.isBlank() && after.isNotBlank()) return null
            return from + selected + to
        }

    val text: String get() = before + selected + after

    /** It was read to both ends of the field, [isWide] as it was read. */
    fun isWhole(isWide: Boolean = false) = before.length < beforeMax(isWide) && after.length < afterMax(isWide)

    /** As it is read when not wide. */
    fun near() = VoiceSpot(before.takeLast(CursorText.BEFORE_WINDOW), selected, after.take(CursorText.AFTER_WINDOW))

    companion object {
        private fun beforeMax(isWide: Boolean) = if (isWide) EditHistory.MAX_CHARS else CursorText.BEFORE_WINDOW
        private fun afterMax(isWide: Boolean) = if (isWide) EditHistory.MAX_CHARS else CursorText.AFTER_WINDOW

        /**
         * Null when the editor did not tell all of it; [refusing]: its reads are refused now ([ReadLimit]), so null is no answer.
         * [isWide]: nearly any text to its ends.
         */
        fun read(ic: InputConnection, isWide: Boolean = false, refusing: () -> Boolean): VoiceSpot? {
            val before = ic.getTextBeforeCursor(beforeMax(isWide), 0) ?: return null
            val selected = ic.getSelectedText(0) ?: if (refusing()) return null else ""
            val after = ic.getTextAfterCursor(afterMax(isWide), 0) ?: if (refusing()) return null else ""
            return VoiceSpot(before.toString(), selected.toString(), after.toString())
        }
    }
}

/**
 * The place voice typing writes to, to tell another field that looks the same (#53). Each restart of the field owes a [look]; when
 * the text cannot be read just then, it is made at the next report or before the next words go in. [read]: the text around the
 * cursor, or nearly all of it; null when it is not told, for now only while [refusing].
 */
internal class VoicePlace(private val refusing: () -> Boolean, private val read: (isWide: Boolean) -> VoiceSpot?) {
    enum class Look(val mayWrite: Boolean) {
        SAME(true),
        ANOTHER(false),

        /** Nothing tells them apart: an editor that gives no text, or a text too long to read, the cursor moved far in it. */
        CANNOT_TELL(true),

        /** Not read now; it may be soon. */
        NOT_READ(false),
    }

    /** [text] is in the field, all there is when [isWhole]. [spot]: just so around the cursor; null when that may have moved, or was not read. */
    private class Known(val spot: VoiceSpot?, val text: String, val isWhole: Boolean) {
        fun moved() = Known(null, text, isWhole)

        fun isIn(now: VoiceSpot): Look = when {
            spot != null -> if (spot == now) Look.SAME else Look.ANOTHER
            isWhole -> if (text == now.text) Look.SAME else Look.ANOTHER
            text in now.text -> Look.SAME
            now.isWhole(isWide = true) -> Look.ANOTHER
            else -> Look.CANNOT_TELL
        }
    }

    /** What the field held when voice typing began, after it last wrote, or when the cursor was last reported; null when that was never read. */
    private var known: Known? = null

    /** The editor told its text since voice typing began. */
    private var hasRead = false
    private var isOwed = false

    /** What is around the cursor, when that is known. */
    val at: VoiceSpot? get() = known?.spot

    /** Voice typing listens, maybe again. */
    fun began() {
        if (!isOwed) reread()
    }

    /** It put [text] in at the cursor: known also when it cannot be read back. */
    fun wrote(text: String) {
        val was = known?.spot
        known = if (was != null) Known(null, was.before + text + was.after, was.isWhole()) else Known(null, text, isWhole = false)
        reread()
    }

    fun ended() {
        known = null
        hasRead = false
        isOwed = false
    }

    /** The field restarted. */
    fun restarted(): Look {
        isOwed = true
        return look()
    }

    /** The cursor was reported. */
    fun reported(): Look {
        if (isOwed) return look()
        reread()
        return Look.SAME
    }

    /** Whether it is still the field written to. */
    fun look(): Look {
        if (!isOwed) return Look.SAME
        val was = known
        val now = read(was != null && was.spot == null)
        if (now == null) {
            known = was?.moved()
            return if (hasRead || refusing()) Look.NOT_READ else Look.CANNOT_TELL
        }
        know(now.near())
        return was?.isIn(now) ?: Look.CANNOT_TELL
    }

    private fun reread() {
        val now = read(false)
        if (now != null) know(now) else known = known?.moved()
    }

    private fun know(spot: VoiceSpot) {
        known = Known(spot, spot.text, spot.isWhole())
        hasRead = true
        isOwed = false
    }
}

/**
 * Dictated sentences on their way into the field. While its text cannot be read, as in the keyboard's own pause after slow reads
 * ([ReadLimit]), nobody knows whether it is still the same field: they wait for that, a few seconds at most. [write] tells whether
 * one went in, null for "not yet"; [lost]: those that waited go nowhere; [done]: all are in.
 */
internal class VoiceWords(private val handler: Handler, private val write: (String) -> Boolean?, private val lost: () -> Unit, private val done: () -> Unit) {
    private val waiting = ArrayDeque<String>()

    /** How long the first of them waits still. */
    private var until = 0L
    private val next = Runnable { writeWaiting() }

    val isEmpty: Boolean get() = waiting.isEmpty()

    /** False when [text] may not go in. */
    fun put(text: String): Boolean {
        if (isEmpty) {
            write(text)?.let { return it }
            until = SystemClock.uptimeMillis() + MAX_WAIT_MS
            handler.postDelayed(next, STEP_MS)
        }
        waiting += text
        return true
    }

    /** The text may have been read meanwhile. */
    fun soon() {
        if (isEmpty) return
        handler.removeCallbacks(next)
        handler.post(next)
    }

    /** What waits goes in now, or nowhere: after this the user may type. */
    fun nowOrNever() {
        if (isEmpty) return
        handler.removeCallbacks(next)
        until = 0L
        writeWaiting()
    }

    /** True when some waited. */
    fun drop(): Boolean {
        handler.removeCallbacks(next)
        return !isEmpty.also { waiting.clear() }
    }

    private fun writeWaiting() {
        while (!isEmpty) {
            val isIn = write(waiting.first())
            if (isIn == null && SystemClock.uptimeMillis() < until) {
                handler.postDelayed(next, STEP_MS)
                return
            }
            if (isIn != true) {
                drop()
                return lost()
            }
            waiting.removeFirst()
        }
        done()
    }

    companion object {
        const val STEP_MS = 500L

        /** Longer than the longest pause ([ReadLimit.MAX_PAUSE_MS]). */
        const val MAX_WAIT_MS = 5000L
    }
}
