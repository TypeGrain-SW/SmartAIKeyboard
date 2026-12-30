package com.github.dm17ryk.smartaikeyboard.ime

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.view.KeyEvent
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputContentInfo
import androidx.annotation.RequiresApi

/**
 * Underlines, in the message, the word an offered fix would replace (#564), while the strip offers it
 * ([AutocorrectSession.recheckOffered]).
 *
 * Android has one way to mark text that is in the field already without writing it again: to make it the
 * composing region, which the editor underlines and which moves no cursor. But the next text committed or
 * composed goes in place of a composing region, wherever it is. So the mark never stands while an edit is sent:
 * - every edit of the keyboard goes through [guard], which ends the mark first, whoever sends the edit;
 * - the service ends it ([clear]) before it handles a key, a pick, a tool, a field change or its hiding, and with
 *   the offer itself;
 * - a report of the cursor anywhere else ends it ([reported]);
 * - an editor that refuses to end it gets it moved off the word ([end]); one that refuses that too gets no text
 *   and no delete until it does ([Guard.atCursor]), as they would go to the word.
 *
 * It is put only between keys, [DELAY_MS] after the offer, so quick typing never meets it and no key does more
 * for it than end it; and only where all is sure: every report of the keyboard's edits is in, no text is
 * composing, and the editor, asked again, has its cursor where it was reported, with the word and what follows
 * it right before. When in doubt there is no mark, and nothing else changes.
 */
internal class OfferMark(
    private val expected: ExpectedField,
    private val cursorText: CursorText,
    private val timing: KeyTiming,
    private val handler: Handler,
    private val host: Host,
) {
    interface Host {
        /** The editor's own connection, not the one through [guard]. */
        val editor: InputConnection?

        /** The offered word as the text has it and the text from it to the cursor; null with no such offer on the strip. */
        val offered: Pair<String, String>?

        /** The cursor as the editor reported it with nothing sent since; -1 when not sure, or where no word may be marked. */
        val sureCursor: Int

        /** Runs [read], its reads of the editor limited in time. */
        fun limited(read: () -> Unit)

        /** One read of the editor: null, and the editor not asked, when the reads before it took too long. */
        fun <T> read(ask: () -> T?): T?

        /** The mark was set or ended: the report to come is the keyboard's, not the user's. */
        fun marked()
    }

    /** The word marked, also while the editor refuses to end it, and the cursor then; null with no mark. */
    private var mark: Pair<Int, Int>? = null
    private var cursor = -1

    /** The offer on the strip still waits for its mark. Set once for an offer: a mark that ended does not come back by itself. */
    private var wanted = false
    private var delayed = false

    /** The last mark, ended: composing text still reported there means the editor does not end it when told to. */
    private var ended: Pair<Int, Int>? = null
    private var distrusted = false

    private val putLater = Runnable {
        delayed = false
        host.limited { put() }
    }

    /** An offer is on the strip, or still is after a key: its word is marked soon. */
    fun offered() {
        if (mark != null || distrusted || host.offered == null) return
        wanted = true
        delayed = true
        handler.removeCallbacks(putLater)
        handler.postDelayed(putLater, DELAY_MS)
    }

    /** The offer is gone, or something is about to happen in the field: no mark now, and none to come. */
    fun clear() {
        wanted = false
        delayed = false
        handler.removeCallbacks(putLater)
        if (mark == null) return
        val editor = host.editor
        if (editor != null) end(editor) else mark = null
    }

    /** Another field, or the same one again ([restarting]): what is known of the last editor says nothing of this one. */
    fun fieldStarted(restarting: Boolean) {
        if (!restarting) mark = null // went with its field
        clear()
        ended = null
        distrusted = false
    }

    /**
     * The editor reported its selection, [start] to [end], and its [composing] text, and the service handled it.
     * The mark ends with a cursor elsewhere or other composing text; an offer that waited for the report is marked.
     */
    fun reported(start: Int, end: Int, composing: Pair<Int, Int>?) {
        val now = mark
        if (now != null) {
            if (start == cursor && end == cursor && (composing == null || composing == now)) return
            if (end >= 0) cursor = end
            return clear()
        }
        if (composing != null && composing == ended && expected.openStates == 0) {
            distrusted = true
            return clear()
        }
        if (wanted && !delayed) handler.post(putLater)
    }

    private fun put() {
        if (!wanted || mark != null) return
        val (word, after) = host.offered ?: return clear()
        val at = host.sureCursor
        // Not sure yet: the next report asks again.
        if (at < 0 || expected.openStates > 0 || expected.cursor != at || !expected.composingKnownNow || expected.composing != null) return
        val editor = host.editor ?: return
        wanted = false
        val start = at - word.length - after.length
        if (word.isEmpty() || start < 0 || !holds(editor, at, word + after)) return
        val range = start to start + word.length
        if (!timing.editorCall(read = false) { editor.setComposingRegion(range.first, range.second) }) return
        mark = range
        cursor = at
        expected.regionSet(range.first, range.second)
        cursorText.regionSet()
        host.marked()
    }

    /** Whether the editor's cursor is at [at] right now, with [text] right before it, no letter glued to its start. */
    private fun holds(editor: InputConnection, at: Int, text: String): Boolean {
        val field = host.read { editor.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 1 }, 0) } ?: return false
        if (field.selectionStart < 0 || field.selectionStart != field.selectionEnd || field.startOffset + field.selectionStart != at) return false
        val before = host.read { editor.getTextBeforeCursor(text.length + 1, 0) }?.toString() ?: return false
        if (!before.endsWith(text)) return false
        val glued = before.getOrNull(before.length - text.length - 1) ?: return at == text.length
        return !glued.isLetterOrDigit()
    }

    /**
     * Ends the mark in [editor]: the text and the cursor stay as they are. An editor that refuses is asked to
     * make the region an empty one at the cursor, and gets no other mark. False when it refuses that too: the
     * mark is still on its word, and the next edit tries again.
     */
    private fun end(editor: InputConnection): Boolean {
        ended = mark ?: return true
        if (timing.editorCall(read = false) { editor.finishComposingText() }) {
            mark = null
            expected.finishedComposing()
            cursorText.finishedComposing()
        } else {
            distrusted = true
            if (timing.editorCall(read = false) { editor.setComposingRegion(cursor, cursor) }) mark = null
            expected.unknown()
            cursorText.unknownEdit()
        }
        host.marked()
        return mark == null
    }

    /** [editor], with the mark ended before anything that may change its text or move its cursor. */
    fun guard(editor: InputConnection): InputConnection = Guard(editor)

    private inner class Guard(private val editor: InputConnection) : InputConnectionWrapper(editor, false) {
        private inline fun <T> unmarked(edit: () -> T): T {
            if (mark != null) end(editor)
            return edit()
        }

        /** An edit that goes to the composing text where there is some: not sent, as refused, while the mark cannot be ended. */
        private inline fun atCursor(edit: () -> Boolean): Boolean = (mark == null || end(editor)) && edit()

        override fun commitText(text: CharSequence?, newCursorPosition: Int) = atCursor { super.commitText(text, newCursorPosition) }
        override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = atCursor { super.setComposingText(text, newCursorPosition) }
        override fun setComposingRegion(start: Int, end: Int) = unmarked { super.setComposingRegion(start, end) }
        override fun finishComposingText() = unmarked { super.finishComposingText() }
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) = atCursor { super.deleteSurroundingText(beforeLength, afterLength) }
        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) =
            atCursor { super.deleteSurroundingTextInCodePoints(beforeLength, afterLength) }
        override fun sendKeyEvent(event: KeyEvent?) = unmarked { super.sendKeyEvent(event) }
        override fun setSelection(start: Int, end: Int) = unmarked { super.setSelection(start, end) }
        override fun performEditorAction(editorAction: Int) = unmarked { super.performEditorAction(editorAction) }
        override fun performContextMenuAction(id: Int) = unmarked { super.performContextMenuAction(id) }
        override fun performPrivateCommand(action: String?, data: Bundle?) = unmarked { super.performPrivateCommand(action, data) }
        override fun commitCompletion(text: CompletionInfo?) = atCursor { super.commitCompletion(text) }
        override fun commitCorrection(correctionInfo: CorrectionInfo?) = unmarked { super.commitCorrection(correctionInfo) }
        @RequiresApi(Build.VERSION_CODES.N_MR1)
        override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?) =
            atCursor { super.commitContent(inputContentInfo, flags, opts) }
    }

    companion object {
        /** How long after the offer its word is marked: longer than quick typing leaves between two keys. */
        const val DELAY_MS = 200L
    }
}
