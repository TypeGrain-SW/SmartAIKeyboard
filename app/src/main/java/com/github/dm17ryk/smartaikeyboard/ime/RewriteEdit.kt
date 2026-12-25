package com.github.dm17ryk.smartaikeyboard.ime

import android.os.Build
import android.text.InputType
import android.view.inputmethod.InputConnection
import com.github.dm17ryk.smartaikeyboard.llm.ChatFormat
import kotlin.math.abs

/**
 * What the Translate & style panel and the one-tap fixes (#289) rewrite, and how the answer goes back
 * into the field (#133). Text logic, apart from [read] and [write]: every position is absolute in the
 * field, as the editor reports the selection.
 */
object RewriteEdit {
    /** The longest text the panel rewrites at once; the model's context holds the text and its answer. */
    const val MAX_CHARS = 1500

    /** How much text on each side of the cursor the panel reads: one more than it accepts, to tell "too long". */
    const val WINDOW = MAX_CHARS + 1

    /**
     * The field around the cursor: [before] the selection, the [selected] text and what comes [after],
     * with the selection at [selStart]..[selEnd]. [before] and [after] are cut at [WINDOW] characters.
     */
    data class Field(val before: String, val selected: String, val after: String, val selStart: Int, val selEnd: Int) {
        val text get() = before + selected + after
        /** Where [text] starts in the field. */
        val offset get() = selStart - before.length
    }

    /** The text to rewrite and where it sits in the field. */
    data class Scope(val start: Int, val end: Int, val text: String)

    /** Replaces the field's text at [start]..[end] with [replacement]. */
    data class Edit(val start: Int, val end: Int, val replacement: String)

    sealed interface Pick {
        data class Ok(val scope: Scope) : Pick
        /** Nothing to rewrite: an empty field, or only spaces selected. */
        data object Empty : Pick
        /** More than [MAX_CHARS]: the user should select a part. */
        data object TooLong : Pick
    }

    /** The selection if there is one, otherwise the whole field; without the spaces around it. */
    fun pick(field: Field): Pick {
        val hasSelection = field.selected.isNotEmpty()
        val start = if (hasSelection) field.selStart else field.offset
        val raw = if (hasSelection) field.selected else field.text
        if (!hasSelection && (field.before.length >= WINDOW || field.after.length >= WINDOW)) return Pick.TooLong
        val lead = raw.length - raw.trimStart().length
        val text = raw.trim()
        return when {
            text.isEmpty() -> Pick.Empty
            text.length > MAX_CHARS -> Pick.TooLong
            else -> Pick.Ok(Scope(start + lead, start + lead + text.length, text))
        }
    }

    /**
     * The answer without the blank around it. A one-line answer is trimmed. An answer of several lines
     * (ASCII art #217, a poem #282) keeps its line breaks and the spaces before its rows, so they stay
     * lined up: only the blank lines before it and the whitespace after it go (see [ChatFormat.tidy]).
     */
    fun tidy(answer: String): String = ChatFormat.tidy(answer)

    /** How the lines of a poem are joined in a field of one line (#282): "line one / line two". */
    const val LINE_JOIN = " / "

    /**
     * Whether a field of EditorInfo.[inputType] takes line breaks: a text field with
     * TYPE_TEXT_FLAG_MULTI_LINE, or with TYPE_TEXT_FLAG_IME_MULTI_LINE while the keyboard edits it
     * [fullscreen] (the app takes several lines from a fullscreen keyboard). A search, URL or name
     * field has one line.
     */
    fun isMultiLine(inputType: Int, fullscreen: Boolean = false): Boolean {
        if ((inputType and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false
        if ((inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0) return true
        return fullscreen && (inputType and InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE) != 0
    }

    /**
     * The answer as the field takes it: as it is in a field of several lines; in a field of one line its
     * lines trimmed and joined with [LINE_JOIN], blank lines left out (a poem in a search box, #282).
     */
    fun forField(answer: String, multiLine: Boolean): String {
        if (multiLine || '\n' !in answer) return answer
        return answer.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(LINE_JOIN)
    }

    /** Insert: the answer replaces the text it was made from. */
    fun insert(scope: Scope, answer: String) = Edit(scope.start, scope.end, tidy(answer))

    /** Add: the answer goes after the text, on a new line when either of them has more than one line. */
    fun add(scope: Scope, answer: String): Edit {
        val result = tidy(answer)
        val separator = if ('\n' in scope.text || '\n' in result) "\n" else " "
        return Edit(scope.end, scope.end, separator + result)
    }

    /** The edit that takes [edit] back, given the [original] text it replaced. */
    fun undo(edit: Edit, original: String) = Edit(edit.start, edit.start + edit.replacement.length, original)

    /** The text [edit] replaced: the scope's text for Insert, nothing for Add. */
    fun replaced(scope: Scope, edit: Edit): String = if (edit.start == edit.end) "" else scope.text

    /** Whether [edit] would leave the field as it is (an Insert of the text that is already there). */
    fun changesNothing(scope: Scope, edit: Edit) =
        edit.start == scope.start && edit.end == scope.end && edit.replacement == scope.text

    /** Undo is safe only while the field still holds exactly what [edit] put there. */
    fun canUndo(field: Field, edit: Edit) = holds(field, edit.start, edit.replacement)

    /** Insert and Add are safe only while the field still holds the text the answer was made from. */
    fun stillHolds(field: Field, scope: Scope) = holds(field, scope.start, scope.text)

    /** Whether the part of the field read in [field] has exactly [text] at absolute position [start]. */
    fun holds(field: Field, start: Int, text: String): Boolean {
        val from = start - field.offset
        val to = from + text.length
        val read = field.text
        return from >= 0 && to <= read.length && read.substring(from, to) == text
    }

    /** How much to read on each side of the cursor to see [length] characters ending or starting there. */
    fun windowFor(length: Int) = maxOf(WINDOW, length + 1)

    /**
     * The field around the selection [selStart]..[selEnd] (absolute, as the editor last reported it),
     * [window] characters on each side; null when the editor does not give the text before it, or when
     * the read limit cut a read (a slow editor, #782). One read where the editor gives the text around
     * the selection at once (Android 12 and up, #808), else three. The Field's selection is where its text
     * sits: from the one read with an offset it is the editor's own, newer than a late report ([around], #834).
     */
    fun read(ic: InputConnection?, selStart: Int, selEnd: Int, window: Int = WINDOW): Field? {
        if (ic == null) return null
        val start = minOf(selStart, selEnd)
        // No selection known (-1): only an answer with its offset tells where the text sits.
        around(ic, window, start, abs(selEnd - selStart))?.let { return it }
        if (start < 0) return null
        val before = ic.getTextBeforeCursor(window, 0)?.toString() ?: return null
        val selected = orUncut(ic, ic.getSelectedText(0)) ?: return null
        val after = orUncut(ic, ic.getTextAfterCursor(window, 0)) ?: return null
        return Field(before, selected, after, start, start + selected.length)
    }

    /**
     * [read] in one read of the text around the selection (getSurroundingText). Null, for the three reads
     * instead, before Android 12, when the editor gives none, when its selection lies outside its text, and
     * when it gives less text before the selection than asked for where that is not the start of the field
     * (an editor that cuts its answer short). Styles are dropped; text beyond [window] on either side is
     * left out, as the three reads leave it.
     *
     * An answer with its offset in the field says where the editor has the selection now, so it is taken
     * over the selection [start] and [length] the editor last reported (#834): a tool tapped while reports
     * of typing, a tap elsewhere or a deletion are still on their way rewrites the text where it is, not
     * where the old report puts it. An answer without its offset (-1, as the editor may give) must agree
     * with the reported selection, as before: of its length, and at its place where the start of the field
     * shows.
     */
    private fun around(ic: InputConnection, window: Int, start: Int, length: Int): Field? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val read = ic.getSurroundingText(window, window, 0) ?: return null
        val text = read.text?.toString() ?: return null
        val from = minOf(read.selectionStart, read.selectionEnd)
        val to = maxOf(read.selectionStart, read.selectionEnd)
        if (from < 0 || to > text.length) return null
        val before = text.substring(maxOf(0, from - window), from)
        val after = text.substring(to, minOf(text.length, to + window))
        val selected = text.substring(from, to)
        if (read.offset >= 0) {
            // Cut short: less text before the selection than asked for, yet not from the start of the field.
            if (from < window && read.offset != 0) return null
            return Field(before, selected, after, read.offset + from, read.offset + to)
        }
        if (start < 0 || to - from != length) return null
        if (from < window && from != start) return null
        return Field(before, selected, after, start, start + length)
    }

    /**
     * [text] as just read from [ic]. Null from the editor is empty, as editors answer with nothing
     * selected or nothing after the cursor; null from the read limit ([EditTrackingConnection.readsCut])
     * is unread, and stays null (#782).
     */
    fun orUncut(ic: InputConnection, text: CharSequence?): String? =
        text?.toString() ?: "".takeUnless { (ic as? EditTrackingConnection)?.readsCut == true }

    /** Puts [edit] into the field as one batch, so the editor's own undo takes it back in one step. */
    fun write(ic: InputConnection, edit: Edit) {
        ic.beginBatchEdit()
        ic.setSelection(edit.start, edit.end)
        ic.commitText(edit.replacement, 1)
        ic.endBatchEdit()
    }
}
