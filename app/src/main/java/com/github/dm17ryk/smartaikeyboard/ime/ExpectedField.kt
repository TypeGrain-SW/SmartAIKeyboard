package com.github.dm17ryk.smartaikeyboard.ime

/**
 * The field as the keyboard's own edits since it was last read whole leave it (#367): its text, the
 * selection and the composing text, worked out from what the keyboard sent the way the editor does it
 * (BaseInputConnection), not read. Not known ([state] null) after an edit whose result the keyboard
 * cannot tell: a key event the editor handles its own way (Enter, Delete of a character, a cursor key),
 * an editor action, a paste, a refused edit, an insert in place of composing text it lost track of.
 *
 * The history compares each read with it ([EditHistory.observe]): text these edits do not account for
 * was changed by the app, and a field found empty that they did not empty was cleared by the app (its
 * own Send button), so Undo never brings that text back. Each read starts it again. Main thread only.
 */
class ExpectedField {
    private var text: String? = null
    private var selStart = 0
    private var selEnd = 0
    /** The composing text, [composingStart] to [composingEnd]; -1 for none. */
    private var composingStart = -1
    private var composingEnd = -1
    /** False when which text is composing is not known: an insert that replaces it cannot be worked out. */
    private var composingKnown = true

    /** The field as the keyboard's edits leave it; null when not known. */
    val state: FieldState? get() = text?.let { FieldState(it, selStart, selEnd) }

    /** A new field: its text not read yet, nothing of it composing (the system finishes that with the old connection). */
    fun fieldStarted() {
        text = null
        noComposing()
        composingKnown = true
    }

    /**
     * The field was read whole as [read]; null when it could not be. Which text is composing stays
     * known only when the text read is what was expected: the editor did what the keyboard sent (a
     * selection the user moved leaves the composing text where it was).
     */
    fun read(read: FieldState?) {
        val expected = state
        if (expected != null && read?.text != expected.text) composingKnown = false
        text = read?.text
        if (read != null) {
            selStart = read.selStart
            selEnd = read.selEnd
            if (composingEnd > read.text.length) composingKnown = false
        }
    }

    /** commitText([inserted], [newCursorPosition]): in place of the composing text, or else of the selection. */
    fun committed(inserted: CharSequence?, newCursorPosition: Int) = replace(inserted, newCursorPosition, composing = false)

    /** setComposingText([inserted], [newCursorPosition]): in place of the composing text, or else of the selection, and composing. */
    fun composed(inserted: CharSequence?, newCursorPosition: Int) = replace(inserted, newCursorPosition, composing = true)

    private fun replace(inserted: CharSequence?, newCursorPosition: Int, composing: Boolean) {
        val old = text
        if (old == null || !composingKnown || newCursorPosition != 1) {
            // Where it went is not known; any composing text before it is gone, and new composing text is somewhere.
            text = null
            noComposing()
            composingKnown = !composing || inserted.isNullOrEmpty()
            return
        }
        val start = if (composingStart >= 0) composingStart else selStart
        val end = if (composingStart >= 0) composingEnd else selEnd
        val new = inserted?.toString().orEmpty()
        text = old.substring(0, start) + new + old.substring(end)
        selStart = start + new.length
        selEnd = selStart
        if (composing && new.isNotEmpty()) {
            composingStart = start
            composingEnd = start + new.length
        } else {
            noComposing()
        }
    }

    /** setComposingRegion([start], [end]): that text, as it is, is composing; clamped to the text as the editor does. */
    fun regionSet(start: Int, end: Int) {
        val now = text
        if (now == null) {
            composingKnown = false
            return
        }
        val a = minOf(start, end).coerceIn(0, now.length)
        val b = maxOf(start, end).coerceIn(0, now.length)
        if (a == b) {
            noComposing()
        } else {
            composingStart = a
            composingEnd = b
        }
        composingKnown = true
    }

    /** finishComposingText(): the text stays, none of it composing. */
    fun finishedComposing() {
        noComposing()
        composingKnown = true
    }

    /** deleteSurroundingText([before], [after]): text before and after the selection goes; the composing text stays whole. */
    fun deleted(before: Int, after: Int) {
        val old = text ?: return unknown()
        if (before < 0 || after < 0 || !composingKnown) return unknown()
        val (a, b) = keptRange()
        remove(old, (a - before).coerceAtLeast(0), a, b, (b + after).coerceAtMost(old.length))
    }

    /** deleteSurroundingTextInCodePoints([before], [after]): as [deleted], counted in code points. */
    fun deletedCodePoints(before: Int, after: Int) {
        val old = text ?: return unknown()
        if (before < 0 || after < 0 || !composingKnown) return unknown()
        val (a, b) = keptRange()
        val from = codePointsBack(old, a, before) ?: return unknown()
        val to = codePointsOn(old, b, after) ?: return unknown()
        remove(old, from, a, b, to)
    }

    /** The text a delete around the cursor keeps: the selection with the composing text, as the editor takes it. */
    private fun keptRange(): Pair<Int, Int> =
        if (composingStart < 0) selStart to selEnd else minOf(selStart, composingStart) to maxOf(selEnd, composingEnd)

    /** [from] to [a] and [b] to [to] of [old] go; what is between, the selection and composing text with it, moves back. */
    private fun remove(old: String, from: Int, a: Int, b: Int, to: Int) {
        val shift = a - from
        text = old.substring(0, from) + old.substring(a, b) + old.substring(to)
        selStart -= shift
        selEnd -= shift
        if (composingStart >= 0) {
            composingStart -= shift
            composingEnd -= shift
        }
    }

    /**
     * Delete sent as a key event, which the editor handles its own way. Known only for a selection with
     * nothing composing (the selection goes) and for the start of the field with nothing selected
     * (nothing goes): otherwise how much goes (an accent, a letter, an emoji, a whole mention in a chat
     * app) is the editor's to tell.
     */
    fun deleteKey() {
        val old = text ?: return unknown()
        if (!composingKnown || composingStart >= 0) return unknown()
        when {
            selStart != selEnd -> {
                text = old.substring(0, selStart) + old.substring(selEnd)
                selEnd = selStart
            }
            selStart == 0 -> Unit
            else -> unknown()
        }
    }

    /** setSelection([start], [end]); one outside the text the editor ignores. */
    fun selectionSet(start: Int, end: Int) {
        val now = text ?: return
        if (start < 0 || end < 0 || start > now.length || end > now.length) return unknown()
        selStart = minOf(start, end)
        selEnd = maxOf(start, end)
    }

    /**
     * performContextMenuAction([id]): Select all, Copy and Cut are known; Paste too when the text on the
     * clipboard is known ([pasted]): it goes in place of the selection, the cursor after it, as the
     * editor pastes it. Anything else is not known.
     */
    fun contextMenuAction(id: Int, pasted: String? = null) {
        val now = text ?: return if (id == android.R.id.selectAll || id == android.R.id.copy) Unit else unknown()
        when (id) {
            android.R.id.selectAll -> {
                selStart = 0
                selEnd = now.length
            }
            android.R.id.copy -> Unit
            android.R.id.cut -> deleteKey()
            android.R.id.paste, android.R.id.pasteAsPlainText -> {
                if (pasted == null || !composingKnown || composingStart >= 0) return unknown()
                text = now.substring(0, selStart) + pasted + now.substring(selEnd)
                selStart += pasted.length
                selEnd = selStart
            }
            else -> unknown()
        }
    }

    /** An edit whose result is not known here. Composing text the editor had stays unknown; none stays none. */
    fun unknown() {
        text = null
        if (composingStart >= 0) composingKnown = false
    }

    private fun noComposing() {
        composingStart = -1
        composingEnd = -1
    }

    private companion object {
        /** Where the [count] code points before [at] start in [s]; null at a lone surrogate, which the editor will not delete. */
        fun codePointsBack(s: String, at: Int, count: Int): Int? {
            var i = at
            repeat(count) {
                if (i == 0) return 0
                i--
                if (Character.isLowSurrogate(s[i])) {
                    if (i == 0 || !Character.isHighSurrogate(s[i - 1])) return null
                    i--
                } else if (Character.isHighSurrogate(s[i])) {
                    return null
                }
            }
            return i
        }

        /** Where the [count] code points after [at] end in [s]; null at a lone surrogate. */
        fun codePointsOn(s: String, at: Int, count: Int): Int? {
            var i = at
            repeat(count) {
                if (i == s.length) return i
                if (Character.isHighSurrogate(s[i])) {
                    if (i + 1 == s.length || !Character.isLowSurrogate(s[i + 1])) return null
                    i += 2
                } else if (Character.isLowSurrogate(s[i])) {
                    return null
                } else {
                    i++
                }
            }
            return i
        }
    }
}
