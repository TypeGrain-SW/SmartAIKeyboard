package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.os.Build
import android.text.Spanned
import android.view.KeyEvent
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.SurroundingText
import androidx.annotation.RequiresApi

/**
 * The editor connection with every edit reported to [onEdit] before it is sent: after one, the
 * selection last reported by onUpdateSelection is out of date until the next report. Once sent, each
 * edit goes to [expected], for the undo history (#367): the field as the keyboard's edits leave it.
 * While a key is timed, every read and edit also goes to [timing] (#292): a read waits for the app's answer.
 *
 * The text around the cursor is read through [cursorText] (#345): while a key is handled, its readers
 * share one read, and each edit sent here keeps that text up to date or has it read again. Only the
 * reads that reach the editor are timed and counted.
 *
 * Every read waits for the editor no longer than [limit] lets it (#782): past that it gives null, as an
 * editor that gives nothing does, or 0 for the caps mode.
 */
class EditTrackingConnection(
    target: InputConnection,
    private val timing: KeyTiming,
    private val cursorText: CursorText,
    private val expected: ExpectedField,
    private val onEdit: () -> Unit,
    /** The text a Paste puts in (the clipboard's, as the editor takes it); null when not known. */
    private val pasteText: () -> String? = { null },
    private val limit: ReadLimit = ReadLimit(),
    /** In place of [onEdit] before finishComposingText, which moves no cursor (#842). */
    private val onFinishComposing: () -> Unit = onEdit,
) : InputConnectionWrapper(target, false) {
    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean = edit({
        expected.committed(text, newCursorPosition)
        cursorText.committed(text ?: "", newCursorPosition)
    }) { super.commitText(text, newCursorPosition) }
    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean = edit({
        expected.composed(text, newCursorPosition)
        cursorText.composed(text ?: "", newCursorPosition)
    }) { super.setComposingText(text, newCursorPosition) }
    override fun setComposingRegion(start: Int, end: Int): Boolean =
        edit({ expected.regionSet(start, end); cursorText.regionSet() }) { super.setComposingRegion(start, end) }
    override fun finishComposingText(): Boolean =
        edit({ expected.finishedComposing(); cursorText.finishedComposing() }, onFinishComposing) { super.finishComposingText() }
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean = edit({
        expected.deleted(beforeLength, afterLength)
        cursorText.deleted(beforeLength, afterLength)
    }) { super.deleteSurroundingText(beforeLength, afterLength) }
    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean = edit({
        expected.deletedCodePoints(beforeLength, afterLength)
        cursorText.unknownEdit()
    }) { super.deleteSurroundingTextInCodePoints(beforeLength, afterLength) }
    override fun sendKeyEvent(event: KeyEvent?): Boolean = edit({ keyEventSent(event); cursorText.unknownEdit() }) { super.sendKeyEvent(event) }
    override fun setSelection(start: Int, end: Int): Boolean = edit({ expected.selectionSet(start, end); cursorText.unknownEdit() }) { super.setSelection(start, end) }
    // The app may change the text on its action (a chat app sends and clears it).
    override fun performEditorAction(editorAction: Int): Boolean = edit({ expected.handedOver(); cursorText.unknownEdit() }) { super.performEditorAction(editorAction) }
    override fun performContextMenuAction(id: Int): Boolean =
        edit({ expected.contextMenuAction(id, if (isPaste(id)) pasteText() else null); cursorText.unknownEdit() }) { super.performContextMenuAction(id) }
    override fun commitCompletion(text: CompletionInfo?): Boolean = edit({ expected.unknown(); cursorText.unknownEdit() }) { super.commitCompletion(text) }
    override fun commitCorrection(correctionInfo: CorrectionInfo?): Boolean =
        edit({ expected.unknown(); cursorText.unknownEdit() }) { super.commitCorrection(correctionInfo) }

    // Batches change nothing themselves: timed as edits, not reported. The editor reports a batch once, at its end (#763).
    override fun beginBatchEdit(): Boolean = timing.editorCall(read = false) { expected.batchStarted(); super.beginBatchEdit() }
    override fun endBatchEdit(): Boolean = timing.editorCall(read = false) { super.endBatchEdit().also { expected.batchEnded() } }

    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? =
        if (flags != 0) read(null) { super.getTextBeforeCursor(n, flags) } else cursorText.before(n, { read(null) { super.getTextBeforeCursor(it, 0) } }, ::around)
    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? =
        if (flags != 0) read(null) { super.getTextAfterCursor(n, flags) } else cursorText.after(n, { read(null) { super.getTextAfterCursor(it, 0) } }, ::around)
    override fun getSelectedText(flags: Int): CharSequence? = read(null) { super.getSelectedText(flags) }
    @RequiresApi(Build.VERSION_CODES.S)
    override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? =
        read(null) { super.getSurroundingText(beforeLength, afterLength, flags) }
    override fun getCursorCapsMode(reqModes: Int): Int =
        cursorText.capsMode(reqModes, { read(null) { super.getTextBeforeCursor(it, 0) } }, { read(0) { super.getCursorCapsMode(reqModes) } }, ::around)

    /**
     * With text selected, before this key's first edit: the selected text and the text around it, in one
     * read, for this key's readers ([CursorText.readAround]); nothing is read where that cannot be had.
     */
    fun readAround() = cursorText.readAround(::around)

    /**
     * Whether text is selected now, as the editor says in this key's first read of the text around the
     * cursor ([CursorText.selectionNow], #838): no read is added, as the key reads that text anyway, now
     * up to [afterWindow] characters after the cursor. Null where it is not known so.
     */
    fun selectionNow(afterWindow: Int = CursorText.AFTER_WINDOW): Boolean? = cursorText.selectionNow(afterWindow) { around(afterWindow) }

    /**
     * Where the keyboard's own edits leave the selection ([expected]), when [before], just read before it, is the
     * text they leave there and [selected] characters are selected (#843); null when it is not, or not known.
     * Reads nothing.
     */
    fun placeOf(before: String, selected: Int): Int? = expected.state?.takeIf {
        it.selEnd - it.selStart == selected && it.selStart >= before.length &&
            it.text.regionMatches(it.selStart - before.length, before, 0, before.length)
    }?.selStart

    /**
     * Where [part] is in the field as the keyboard's own edits leave it ([expected]), when it is there once only
     * (#843); null when it is there more often or not at all, or the field is not known. Reads nothing.
     */
    fun onlyPlaceOf(part: String): Int? {
        val text = expected.state?.text ?: return null
        val at = text.indexOf(part)
        return at.takeIf { it >= 0 && text.indexOf(part, it + 1) < 0 }
    }

    /** Whether the editor gives the text around the cursor in one read ([around]); asks it, once for a field ([CursorText.learnSurrounding]). */
    fun learnSurrounding() = cursorText.learnSurrounding { around() != null }

    /**
     * The selected text with the text on both sides of it, up to [afterWindow] characters after it, in one
     * read (Android 12 and up); null before that or when the editor gives none.
     */
    private fun around(afterWindow: Int = CursorText.AFTER_WINDOW): CursorText.Around? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val read = read(null) { super.getSurroundingText(CursorText.BEFORE_WINDOW, afterWindow, 0) } ?: return null
        return CursorText.Around(read.text.toString(), read.selectionStart, read.selectionEnd)
    }
    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? =
        read(null) { super.getExtractedText(request, flags) }

    /**
     * Reads are refused now ([ReadLimit.refusing]): a null just read was the limit's, not the editor's
     * answer, and says nothing about the text (#782).
     */
    val readsCut: Boolean get() = limit.refusing

    /** One read of the editor, timed and limited ([limit]); [none] when it is refused. */
    private inline fun <T> read(none: T, crossinline block: () -> T): T = limit.read(none) { timing.editorCall(read = true) { block() } }

    private fun isPaste(id: Int): Boolean = id == android.R.id.paste || id == android.R.id.pasteAsPlainText

    /** A key the editor handles its own way; see [keyEventSent]. */
    private fun keyEventSent(event: KeyEvent?) {
        if (event == null || event.action != KeyEvent.ACTION_DOWN) return
        keyEventSent(expected, event.keyCode, event.metaState)
    }

    /**
     * Sends one edit, [notify] told first, then [model] brings [cursorText] and [expected] up to date with
     * it; after a refused edit nothing is known of the text.
     */
    private inline fun edit(model: () -> Unit, send: () -> Boolean): Boolean = edit(model, onEdit, send)

    private inline fun edit(model: () -> Unit, notify: () -> Unit, send: () -> Boolean): Boolean = timing.editorCall(read = false) {
        notify()
        send().also { sent ->
            if (sent) {
                model()
            } else {
                expected.unknown()
                cursorText.unknownEdit()
            }
        }
    }
}

/**
 * The text a Paste of [clip] puts in: its items as text, one per line, as an EditText pastes them
 * (#367). An editor that pastes it otherwise (styled, filtered) is found out by the read after it, and
 * the history starts afresh there. Null, not known, when an item is not plain text (a file or a link
 * the editor would open itself: never read here, it may be big), is rich text (HTML, or text with
 * styles or links: its plain text alone would put back a link's label without the link), or the text
 * is longer than the history keeps (#381).
 */
internal fun pastedText(clip: ClipData?): String? {
    if (clip == null || clip.itemCount == 0) return null
    val items = (0 until clip.itemCount).map { i ->
        val item = clip.getItemAt(i)
        val text = item.text ?: return null
        if (item.htmlText != null || text is Spanned && text.getSpans(0, text.length, Any::class.java).isNotEmpty()) return null
        text
    }
    if (items.sumOf { it.length } + items.size > EditHistory.MAX_CHARS) return null
    return items.joinToString("\n")
}

/**
 * A key event sent to the editor: plain Delete is worked out where it can be ([ExpectedField.deleteKey]);
 * a key that only moves the cursor or takes text away leaves the text no longer than it was
 * ([ExpectedField.moveOrDeleteKey]); any other key may change anything.
 */
internal fun keyEventSent(expected: ExpectedField, keyCode: Int, metaState: Int = 0) {
    when {
        keyCode == KeyEvent.KEYCODE_DEL && metaState == 0 -> expected.deleteKey()
        keyCode in MOVE_OR_DELETE_KEYS -> expected.moveOrDeleteKey(deletes = keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_FORWARD_DEL)
        keyCode == KeyEvent.KEYCODE_ENTER && metaState == 0 -> expected.handedOver()
        else -> expected.unknown()
    }
}

/** Keys that move the cursor or the selection, take text away, or only hold a modifier: none puts text in. */
private val MOVE_OR_DELETE_KEYS = setOf(
    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
    KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL,
    KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
)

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
