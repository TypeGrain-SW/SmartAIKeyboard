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

    companion object {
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
