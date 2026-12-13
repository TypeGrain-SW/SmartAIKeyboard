package com.github.dm17ryk.smartaikeyboard.ime

import android.view.KeyEvent
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import java.text.BreakIterator
import kotlin.math.abs

/**
 * The editor connection with every edit reported to [onEdit] before it is sent: after one, the
 * selection last reported by onUpdateSelection is out of date until the next report. Once sent, each
 * edit goes to [own], for the undo history (#367): what it can have done to the field's length. An
 * editor action can change the text too, but that is the app's doing, not the keyboard's.
 * While a key is timed, every read and edit also goes to [timing] (#292): a read waits for the app's answer.
 *
 * The text around the cursor is read through [cursorText] (#345): while a key is handled, its readers
 * share one read, and each edit sent here keeps that text up to date or has it read again. Only the
 * reads that reach the editor are timed and counted.
 */
class EditTrackingConnection(
    target: InputConnection,
    private val timing: KeyTiming,
    private val cursorText: CursorText,
    private val own: OwnEdits,
    private val onEdit: () -> Unit,
) : InputConnectionWrapper(target, false) {
    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean = edit({
        own.inserted(cursorText.composingLength, text?.length ?: 0)
        cursorText.committed(text ?: "", newCursorPosition)
    }) { super.commitText(text, newCursorPosition) }
    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean = edit({
        own.inserted(cursorText.composingLength, text?.length ?: 0)
        cursorText.composed(text ?: "", newCursorPosition)
    }) { super.setComposingText(text, newCursorPosition) }
    override fun setComposingRegion(start: Int, end: Int): Boolean = edit(cursorText::regionSet) { super.setComposingRegion(start, end) }
    override fun finishComposingText(): Boolean = edit(cursorText::finishedComposing) { super.finishComposingText() }
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean = edit({
        own.removed(if (beforeLength < 0 || afterLength < 0) null else beforeLength + afterLength)
        cursorText.deleted(beforeLength, afterLength)
    }) { super.deleteSurroundingText(beforeLength, afterLength) }
    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean = edit({
        // A code point is one or two characters.
        own.removed(if (beforeLength < 0 || afterLength < 0) null else 2 * (beforeLength + afterLength))
        cursorText.unknownEdit()
    }) { super.deleteSurroundingTextInCodePoints(beforeLength, afterLength) }
    override fun sendKeyEvent(event: KeyEvent?): Boolean = edit({ keyEventSent(event); cursorText.unknownEdit() }) { super.sendKeyEvent(event) }
    override fun setSelection(start: Int, end: Int): Boolean = edit({ own.selectionSet(start, end); cursorText.unknownEdit() }) { super.setSelection(start, end) }
    override fun performEditorAction(editorAction: Int): Boolean = edit(cursorText::unknownEdit) { super.performEditorAction(editorAction) }
    override fun performContextMenuAction(id: Int): Boolean = edit({ own.unknown(); cursorText.unknownEdit() }) { super.performContextMenuAction(id) }
    override fun commitCompletion(text: CompletionInfo?): Boolean = edit({ own.unknown(); cursorText.unknownEdit() }) { super.commitCompletion(text) }
    override fun commitCorrection(correctionInfo: CorrectionInfo?): Boolean =
        edit({ own.unknown(); cursorText.unknownEdit() }) { super.commitCorrection(correctionInfo) }

    // Batches change nothing themselves: timed as edits, not reported.
    override fun beginBatchEdit(): Boolean = timing.editorCall(read = false) { super.beginBatchEdit() }
    override fun endBatchEdit(): Boolean = timing.editorCall(read = false) { super.endBatchEdit() }

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? =
        if (flags != 0) read { super.getTextBeforeCursor(n, flags) } else cursorText.before(n) { read { super.getTextBeforeCursor(it, 0) } }
    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? =
        if (flags != 0) read { super.getTextAfterCursor(n, flags) } else cursorText.after(n) { read { super.getTextAfterCursor(it, 0) } }
    override fun getSelectedText(flags: Int): CharSequence? = read { super.getSelectedText(flags) }
    override fun getCursorCapsMode(reqModes: Int): Int =
        cursorText.capsMode(reqModes, { read { super.getTextBeforeCursor(it, 0) } }) { read { super.getCursorCapsMode(reqModes) } }
    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? =
        read { super.getExtractedText(request, flags) }

    private inline fun <T> read(block: () -> T): T = timing.editorCall(read = true, block)

    /** A cursor key moves the selection only; any other key the editor handles may change the text in its own way. */
    private fun keyEventSent(event: KeyEvent?) {
        if (event == null || event.action != KeyEvent.ACTION_DOWN) return
        if (isCursorKey(event.keyCode)) own.selectionUnknown() else own.unknown()
    }

    /**
     * Sends one edit, then [model] brings [cursorText] and [own] up to date with it; after a refused
     * edit nothing is known of the text.
     */
    private inline fun edit(model: () -> Unit, send: () -> Boolean): Boolean = timing.editorCall(read = false) {
        onEdit()
        send().also { sent ->
            if (sent) {
                model()
            } else {
                own.unknown()
                cursorText.unknownEdit()
            }
        }
    }
}

/** A key that only moves the cursor or the selection. */
internal fun isCursorKey(keyCode: Int): Boolean = when (keyCode) {
    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
    -> true
    else -> false
}

/**
 * What the keyboard's own edits since the field was last read can have done to its length (#367),
 * worked out from what it sends, not from a read: an insert puts its text in place of the composing
 * text or the selection, a delete takes out at most what it asks for, Delete the selection or the
 * character before the cursor. The field then still holds at least that much, unless something else
 * changed it. A field found empty that these edits could not have emptied was emptied by the app (its
 * own Send button), so Undo never brings that text back. Each read starts the count again. Main thread only.
 */
class OwnEdits {
    /** The field holds at least this many characters, as far as the keyboard's own edits go. */
    private var atLeast = 0
    /** How many characters are selected, when known: what an insert or Delete takes out. */
    private var selected: Int? = null

    /** The keyboard's edits since the last read may have taken all the text out. */
    val mayHaveEmptied: Boolean get() = atLeast == 0

    /** The field was read whole as [state]; null when it could not be. */
    fun read(state: FieldState?) {
        atLeast = state?.text?.length ?: 0
        selected = state?.let { it.selEnd - it.selStart }
    }

    /** The editor reported [start] to [end] selected. */
    fun selectionReported(start: Int, end: Int) {
        selected = if (start < 0 || end < 0) null else abs(end - start)
    }

    /** The keyboard selected [start] to [end] (setSelection). */
    fun selectionSet(start: Int, end: Int) = selectionReported(start, end)

    /** The selection moved where the keyboard cannot tell (a cursor key). */
    fun selectionUnknown() {
        selected = null
    }

    /**
     * commitText or setComposingText put [length] characters in place of the composing text, [composing]
     * characters long (0: there is none, null: not known), or of the selection when there is none.
     */
    fun inserted(composing: Int?, length: Int) {
        val replaced = if (composing == 0) selected else composing
        atLeast = if (replaced == null) length else (atLeast - replaced).coerceAtLeast(0) + length
        selected = 0
    }

    /** At most [atMost] characters were taken out; null: maybe all of them. */
    fun removed(atMost: Int?) {
        atLeast = if (atMost == null) 0 else (atLeast - atMost).coerceAtLeast(0)
    }

    /**
     * Delete: the selection goes, or else the character before the cursor (a whole emoji at most), none
     * at the start of the field. [before] reads the text before the cursor, only when it is needed.
     */
    fun deleteKey(before: () -> CharSequence?) {
        val known = selected
        val atMost = when {
            known == null -> null
            known > 0 -> known
            else -> before()?.let(::lastCharacterLength)
        }
        removed(atMost)
        selected = if (atMost == null) null else 0
    }

    /** An edit whose effect on the text is not known here (a cut, a paste, a key the editor handles). */
    fun unknown() {
        atLeast = 0
        selected = null
    }

    /** The length of the last character of [text], an emoji or accented letter whole; null when the text read may cut it. */
    private fun lastCharacterLength(text: CharSequence): Int? {
        if (text.isEmpty()) return 0
        val s = text.toString()
        val start = BreakIterator.getCharacterInstance().apply { setText(s) }.preceding(s.length)
        return if (start <= 0 && s.length >= DELETE_LOOKBACK) null else s.length - start
    }

    companion object {
        /** How much text before the cursor Delete's character is looked for in. */
        const val DELETE_LOOKBACK = 32
    }
}

/**
 * Where the cursor is, for marking the [count] characters before it as the composing region
 * (InputConnection.setComposingRegion takes absolute offsets); null when it is not known for sure.
 * - [fresh]: no edit was sent since onUpdateSelection reported [selStart] and [selEnd].
 * - [reported]: the cursor as the editor reports it right now (from getExtractedText), null when it
 *   reports nothing; a different value means an update is still on its way.
 */
internal fun regionCursor(fresh: Boolean, selStart: Int, selEnd: Int, count: Int, reported: Int?): Int? {
    if (!fresh || selStart != selEnd || count <= 0 || selStart < count) return null
    if (reported != null && reported != selStart) return null
    return selStart
}
