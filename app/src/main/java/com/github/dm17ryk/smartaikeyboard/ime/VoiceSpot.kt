package com.github.dm17ryk.smartaikeyboard.ime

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

    private val isWhole get() = before.length < CursorText.BEFORE_WINDOW && after.length < CursorText.AFTER_WINDOW

    /** [other] may be the same text with the cursor elsewhere: of a long one, whose ends are not read, a part of both is the same. */
    fun isTextOf(other: VoiceSpot): Boolean {
        val one = before + selected + after
        val two = other.before + other.selected + other.after
        if (one == two || isWhole && other.isWhole) return one == two
        val shorter = minOf(one.length, two.length)
        if (shorter >= MIN_SHARED && (one in two || two in one)) return true
        return (MIN_SHARED..shorter).any { one.endsWith(two.take(it)) || two.endsWith(one.take(it)) }
    }

    companion object {
        /** So many letters in a row are the same by no chance. */
        private const val MIN_SHARED = 32

        /** Null when the editor did not tell all of it; [refusing]: its reads are refused now ([ReadLimit]), so null is no answer. */
        fun read(ic: InputConnection, refusing: () -> Boolean): VoiceSpot? {
            val before = ic.getTextBeforeCursor(CursorText.BEFORE_WINDOW, 0) ?: return null
            val selected = ic.getSelectedText(0) ?: if (refusing()) return null else ""
            val after = ic.getTextAfterCursor(CursorText.AFTER_WINDOW, 0) ?: if (refusing()) return null else ""
            return VoiceSpot(before.toString(), selected.toString(), after.toString())
        }

        /** Two texts that are known, and not the same: one that was not read says nothing. */
        fun differ(was: VoiceSpot?, now: VoiceSpot?): Boolean = was != null && now != null && was != now
    }
}

/**
 * The place voice typing writes to, [read] again when the field restarts, to tell another field that looks the same (#53). When the
 * text cannot be read just then, that look is [owed]: it is made at the next report or before the next words go in.
 */
internal class VoicePlace(private val read: () -> VoiceSpot?) {
    /** What the field held when voice typing began, after it last wrote, or when the cursor was last reported. */
    var at: VoiceSpot? = null
        private set

    var owed = false
        private set

    /** The cursor may be elsewhere than in [at]: a report or a restart came whose text was not read. */
    private var hasMoved = false

    /** Voice typing listens, maybe again. */
    fun began() {
        if (!owed) wrote()
    }

    /** What is there now is its own. */
    fun wrote() = know(read())

    fun ended() = know(null)

    /** The field restarted; true when it is another one. */
    fun restarted(): Boolean {
        owed = at != null
        return isAnother()
    }

    /** The cursor was reported; true when a look that was [owed] finds another field. */
    fun reported(): Boolean {
        if (owed) return isAnother()
        val now = read()
        if (now != null || at == null) know(now) else hasMoved = true
        return false
    }

    /** Whether words may go in now: not while it is not known that this is their field. */
    fun mayWrite(): Boolean = !owed || !isAnother() && !owed

    private fun isAnother(): Boolean {
        val was = at ?: return false
        val now = read()
        if (now == null) {
            hasMoved = true
            return false
        }
        val isAnother = if (hasMoved) !was.isTextOf(now) else VoiceSpot.differ(was, now)
        know(now)
        return isAnother
    }

    private fun know(spot: VoiceSpot?) {
        at = spot
        owed = false
        hasMoved = false
    }
}
