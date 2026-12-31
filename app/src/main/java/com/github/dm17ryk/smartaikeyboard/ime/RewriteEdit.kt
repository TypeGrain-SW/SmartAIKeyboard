package com.github.dm17ryk.smartaikeyboard.ime

import android.os.Build
import android.text.InputType
import android.view.inputmethod.ExtractedTextRequest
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
     * [placed]: false when the texts are what the editor shows but nothing proves where they are in the field
     * ([placeOf], #843): the positions then say nothing, no text is held to be at one ([holds]) and nothing is
     * written by them ([write]).
     */
    data class Field(
        val before: String, val selected: String, val after: String, val selStart: Int, val selEnd: Int, val placed: Boolean = true,
    ) {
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
     * [field] as a tool may [pick] from it: null, as a field not read, when its place is not known ([Field.placed]),
     * but where the text is too long all the same, which needs no place (#843).
     */
    fun pickable(field: Field?): Field? = field?.takeIf { it.placed || pick(it) == Pick.TooLong }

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
        if (!field.placed) return false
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
     * sits: from the one read with an offset it is the editor's own, newer than a late report ([around], #834);
     * with [reportFresh] (no edit sent since the report) an answer that disagrees is checked first. From the
     * three reads it is worked out from the text before the cursor ([placeOf], #842, #843); not proven, the
     * Field is not [Field.placed].
     */
    fun read(ic: InputConnection?, selStart: Int, selEnd: Int, window: Int = WINDOW, reportFresh: Boolean = false): Field? {
        if (ic == null) return null
        val start = minOf(selStart, selEnd)
        around(ic, window, start, abs(selEnd - selStart), reportFresh && start >= 0)?.let { return it }
        val before = ic.getTextBeforeCursor(window, 0)?.toString() ?: return null
        // No place can be told: nothing to read on for (no report, and more text before the cursor than read).
        if (start < 0 && before.length >= window) return null
        val selected = orUncut(ic, ic.getSelectedText(0)) ?: return null
        val after = orUncut(ic, ic.getTextAfterCursor(window, 0)) ?: return null
        val from = placeOf(ic, before, selected, after, start, window)
            ?: return Field(before, selected, after, before.length, before.length + selected.length, placed = false)
        return Field(before, selected, after, from, from + selected.length)
    }

    /**
     * Where the selection starts, from an editor that does not say it with its text: [before], [selected] and
     * [after] are the texts just read, [start] the place last reported. That report may be old (a tap or a
     * deletion whose report is still on its way, #843), so the place must be proven, or it is null and nothing is
     * written by it:
     * - less text before the cursor than asked for reaches the field's start, so its length is the place (#842),
     *   where the report or the keyboard's own edits say the same, or the report cannot be right;
     * - else two of three must agree: what the text read tells (that length; in a longer text its only place in
     *   the field as the keyboard knows it, [EditTrackingConnection.onlyPlaceOf]), the report, and the editor's
     *   answer when asked for its selection ([askedPlace], one read, made only where the first two do not agree).
     */
    private fun placeOf(ic: InputConnection, before: String, selected: String, after: String, start: Int, window: Int): Int? {
        val tracked = ic as? EditTrackingConnection
        val short = before.length < window
        if (short && (start <= before.length || tracked?.placeOf(before, selected.length) == before.length)) return before.length
        val told = if (short) before.length else tracked?.onlyPlaceOf(before + selected + after)?.plus(before.length)
        if (told == start) return start
        return askedPlace(ic, before, selected)?.takeIf { it == told || it == start }
    }

    /**
     * Where the editor says its selection starts, in one read; null when it does not say, or its answer is not of
     * the texts just read: [selected] of another length, or other text there than [selected] with [before] before it.
     */
    private fun askedPlace(ic: InputConnection, before: String, selected: String): Int? {
        val request = ExtractedTextRequest().apply { hintMaxChars = LlmKeyboardService.REPORT_CHARS }
        val answer = ic.getExtractedText(request, 0) ?: return null
        val from = minOf(answer.selectionStart, answer.selectionEnd)
        val to = maxOf(answer.selectionStart, answer.selectionEnd)
        if (from < 0 || to - from != selected.length) return null
        val text = answer.text
        if (text != null && to <= text.length) {
            if (text.substring(from, to) != selected || !before.endsWith(text.substring(maxOf(0, from - before.length), from))) return null
        }
        return (answer.startOffset + from).takeIf { it >= before.length }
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
     * shows. With more text before the selection than read, its place is worked out ([placeOf], #843).
     *
     * With [reportFresh] (the selection reported with no edit sent since, #842) an answer that puts the
     * selection elsewhere is either newer than the report (a tap elsewhere whose report is still on its
     * way) or the editor's mistake (a selection always at the start). The editor's own text before the
     * cursor and selected text tell which ([showsSelection], two reads, only then): the answer is taken when
     * they agree with it, else the three reads go by the report.
     */
    private fun around(ic: InputConnection, window: Int, start: Int, length: Int, reportFresh: Boolean): Field? {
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
            val elsewhere = read.offset + from != start || to - from != length
            if (reportFresh && elsewhere && showsSelection(ic, text, from, to, read.offset) != true) return null
            return Field(before, selected, after, read.offset + from, read.offset + to)
        }
        if (start < 0 || to - from != length) return null
        if (from < window && from != start) return null
        val at = placeOf(ic, before, selected, after, start, window) ?: return null
        return Field(before, selected, after, at, at + length)
    }

    /**
     * [text] as just read from [ic]. Null from the editor is empty, as editors answer with nothing
     * selected or nothing after the cursor; null from the read limit ([EditTrackingConnection.readsCut])
     * is unread, and stays null (#782).
     */
    fun orUncut(ic: InputConnection, text: CharSequence?): String? =
        text?.toString() ?: "".takeUnless { (ic as? EditTrackingConnection)?.readsCut == true }

    /**
     * Puts [edit] into the field, only where the editor shows the text it is for (#842): [edit]'s range is
     * selected, then read back in one read ([shows]): a range must show [field]'s text there selected, one
     * place [field]'s text just before it (a range too, with a second read, where its text is in [field]
     * more than once, or where the editor gives no selected text). Only then the replacement goes in, as one
     * batch, so the editor's own undo takes it back in one step; [cursor], when given, is where the cursor
     * goes after it. The positions of [field] are what a read said: an editor whose offset is not where
     * its text is in the field, or a selection report still on its way, would have the edit land on other
     * text without this check.
     *
     * The selection and the read come before the batch: an editor such as Compose's applies what is sent
     * in a batch only when the batch ends, and the read would find the old selection.
     *
     * Where the read is cut (a slow app, #782) or gives nothing, the place is taken as right only when
     * [reported], the selection the editor last reported with no edit sent since, is [field]'s selection. Not
     * where that selection has text and [edit] is for another place (Add after a selected text): an editor that
     * kept the selection would lose that text to the answer (#843).
     * Not written: the selection goes back to where it was ([restore]) and false comes back.
     */
    fun write(ic: InputConnection, field: Field, edit: Edit, reported: IntRange? = null, cursor: IntRange? = null): Boolean {
        if (!field.placed) return false
        ic.setSelection(edit.start, edit.end)
        val shown = shows(ic, field, edit.start, edit.end)
        if (shown == false || (shown == null && (!isAt(reported, field) || leavesSelection(field, edit)))) {
            restore(ic, field, reported)
            return false
        }
        ic.beginBatchEdit()
        ic.commitText(edit.replacement, 1)
        cursor?.let { ic.setSelection(it.first, it.last) }
        ic.endBatchEdit()
        return true
    }

    /** Whether [field] has text selected and [edit] is for another place than that text. */
    private fun leavesSelection(field: Field, edit: Edit) =
        field.selected.isNotEmpty() && (edit.start != field.selStart || edit.end != field.selEnd)

    private fun isAt(reported: IntRange?, field: Field) =
        reported != null && reported.first == field.selStart && reported.last == field.selEnd

    /**
     * Puts the selection back where it was before [write] moved it: at [field]'s selection, where the
     * editor's answer put it. When [reported] (fresh) says otherwise, one read tells which was right: the
     * text before the cursor there is [field]'s, or the editor's answer had its offset wrong and the
     * report is where the selection was.
     */
    private fun restore(ic: InputConnection, field: Field, reported: IntRange?) {
        ic.setSelection(field.selStart, field.selEnd)
        if (reported == null || isAt(reported, field)) return
        if (showsBefore(ic, field.text, field.before.length, field.offset) == false) ic.setSelection(reported.first, reported.last)
    }

    /**
     * Whether the editor now shows [field]'s text at [start]..[end], as a rule in one read: a range of text selected,
     * its text ([showsSelected]); one place, the text before it ([showsBefore]). Null when the read was cut
     * by the read limit, or the editor gives no text before the cursor. Not getSurroundingText: an editor
     * whose answer to that is wrong would be read back the same wrong way.
     *
     * A range's own text does not tell where it is when [field]'s text has it more than once: the text
     * before it is read too, then only. An editor that gives no selected text at all (null, not a cut read)
     * is read for the text before the range instead.
     */
    private fun shows(ic: InputConnection, field: Field, start: Int, end: Int): Boolean? {
        val text = field.text
        val from = start - field.offset
        val to = end - field.offset
        if (from < 0 || to > text.length || from > to) return false
        if (from == to) return showsBefore(ic, text, from, field.offset)
        val raw = ic.getSelectedText(0)
        if (raw == null) {
            if (orUncut(ic, null) == null) return null
            // No text before the range to compare, away from the field's start: nothing tells the place. An
            // editor that ignored the selection (outside its text) leaves the cursor where it was, with any text before it.
            if (from == 0 && field.offset != 0) return false
            // The text after the range too: an editor that ignored a selection past its end leaves the cursor
            // where the text before may match all the same (a tap at the start, its report late).
            return when (showsBefore(ic, text, from, field.offset)) {
                null -> null
                false -> false
                true -> showsAfter(ic, text, to)
            }
        }
        val range = text.substring(from, to)
        if (raw.toString() != range) return false
        return if (text.indexOf(range) != text.lastIndexOf(range)) showsBefore(ic, text, from, field.offset) else true
    }

    /** Whether the editor's selection is [text]'s [from]..[to] where [text] starts at [offset]: its selected text, then the text before it (two reads). */
    private fun showsSelection(ic: InputConnection, text: String, from: Int, to: Int, offset: Int): Boolean? {
        val selected = showsSelected(ic, text, from, to) ?: return null
        return if (!selected) false else showsBefore(ic, text, from, offset)
    }

    /** Whether the editor's selected text is [text]'s [from]..[to]; null when the read limit cut the read. */
    private fun showsSelected(ic: InputConnection, text: String, from: Int, to: Int): Boolean? {
        // Null from the editor: nothing selected.
        val selected = orUncut(ic, ic.getSelectedText(0)) ?: return null
        return selected == text.substring(from, to)
    }

    /**
     * Whether the editor's text just before the cursor is [text]'s before [from], where [text] starts at
     * [offset] in the field: its last [VERIFY_CHARS] characters, or all of it at the start of the field.
     * Null when it gives none or the read limit cut the read.
     */
    private fun showsBefore(ic: InputConnection, text: String, from: Int, offset: Int): Boolean? {
        val before = ic.getTextBeforeCursor(VERIFY_CHARS, 0)?.toString() ?: return null
        val wanted = text.substring(maxOf(0, from - VERIFY_CHARS), from)
        return if (offset == 0 && from < VERIFY_CHARS) before == wanted else before.endsWith(wanted)
    }

    /**
     * Whether the editor's text just after the cursor (the selection's end) is [text]'s after [to]: its first
     * [VERIFY_CHARS] characters, or exactly all of it where [text] ends sooner: a read of the field cuts its
     * text far later, so it ends there with the field (#842). Null when it gives none or the read limit cut
     * the read.
     */
    private fun showsAfter(ic: InputConnection, text: String, to: Int): Boolean? {
        val after = ic.getTextAfterCursor(VERIFY_CHARS, 0)?.toString() ?: return null
        val wanted = text.substring(to, minOf(text.length, to + VERIFY_CHARS))
        return if (wanted.length < VERIFY_CHARS) after == wanted else after.startsWith(wanted)
    }

    /** How many characters before a place are read back to see the cursor is there ([showsBefore]). */
    private const val VERIFY_CHARS = 16
}
