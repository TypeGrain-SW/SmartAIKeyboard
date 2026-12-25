package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.SurroundingText
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * Undo and Redo whose last selection report comes late (#810). Undo first selects the text it replaces,
 * then writes and puts the selection where the step leaves it: the editor reports both. When the first
 * report comes in time and the second late, the first is not a selection the user made: the next letter
 * must not keep it as the selection an Undo of that letter gives back, or the letter after that Undo
 * types over a word. A selection the user really made is still given back by Undo.
 *
 * The editor here is a real EditText that reports every edit made outside a batch and the end of each
 * batch, as TextView does, and hands the reports to the keyboard as each test says.
 */
@RunWith(RobolectricTestRunner::class)
class UndoLateReportServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private lateinit var editor: Editor
    private var reportedStart = 0
    private var reportedEnd = 0

    /** What one report of the editor says: the selection and the composing text (-1: none). */
    private data class Report(val start: Int, val end: Int, val composingStart: Int, val composingEnd: Int)

    /** Reports the editor has yet to hand over, oldest first. */
    private val due = ArrayDeque<Report>()
    private var last = Report(0, 0, -1, -1)

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        editor = Editor(field.onCreateInputConnection(EditorInfo())!!)
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", editor)
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the English dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
        idle()
        reportAll()
    }

    @After
    fun tearDown() = keyboard.close()

    // ------------------------------------------------------------------ the Undo's own selection, reported in time

    @Test
    fun `a letter after an Undo in the middle of the text whose last report is late does not type over a word later`() {
        // The issue's steps: Undo, "b", Undo again; "z" then went in place of "two ".
        prefill("one on it two three four", "one on it ".length)
        type("and ")
        assertEquals("one on it and two three four", text())
        lastReportLate("undoTap", "one on it two three four")
        letterUndoLetter()
        assertEquals("one on it ztwo three four", text())
    }

    @Test
    fun `a letter after a Redo in the middle of the text whose last report is late does not type over a word later`() {
        // Redo of a word a slide on Delete took selects the word, then deletes it again.
        prefill("one two three four five", "one two three".length)
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD, count = 1))
        idle()
        pause(1000)
        assertEquals("one two  four five", text())
        undo()
        assertEquals("one two three four five", text())
        lastReportLate("redoTap", "one two  four five")
        letterUndoLetter()
        assertEquals("one two z four five", text())
    }

    @Test
    fun `a letter at the end of the text after an Undo given up on a slow editor stays at the end`() {
        // The Undo selects what it would take back, its check of that selection is too slow, and it puts
        // the cursor back where it was.
        prefill("one two", "one two".length)
        type(" three ")
        assertEquals("one two three ", text())
        editor.slowCheckNext()
        lastReportLate("undoTap", "one two three ") // given up: nothing written
        letterUndoLetter()
        assertEquals("one two three z", text())
    }

    // ------------------------------------------------------------------ a selection the user made

    @Test
    fun `a selection the user made and typed over at once comes back selected with Undo`() = userSelection(pauseFirst = false)

    @Test
    fun `a selection the user made and typed over after a pause comes back selected with Undo`() = userSelection(pauseFirst = true)

    @Test
    fun `a selection the user made and typed over while the editor is slow comes back selected with Undo`() {
        prefill("one on it two three four", "one on it two three four".length)
        tap("one on it ".length, "one on it two".length)
        reportAll()
        editor.slowAll = true // the key's reads are cut: Undo has only the report to go by
        key('z')
        reportAll()
        assertEquals("one on it z three four", text())
        editor.slowAll = false
        pause(ReadLimit.MAX_PAUSE_MS)
        undo()
        assertEquals("one on it two three four", text())
        assertEquals("the word comes back selected", "one on it ".length to "one on it two".length, selection())
    }

    /** "two" selected by the user, then "z" typed over it, [pauseFirst] after a pause; Undo gives "two" back selected. */
    private fun userSelection(pauseFirst: Boolean) {
        prefill("one on it two three four", "one on it two three four".length)
        tap("one on it ".length, "one on it two".length)
        reportAll()
        if (pauseFirst) pause(1000)
        key('z')
        reportAll()
        assertEquals("one on it z three four", text())
        pause(1000)
        undo()
        assertEquals("one on it two three four", text())
        assertEquals("the word comes back selected", "one on it ".length to "one on it two".length, selection())
    }

    // ------------------------------------------------------------------ helpers

    private fun text() = field.text.toString()

    private fun selection() = Selection.getSelectionStart(field.text) to Selection.getSelectionEnd(field.text)

    /**
     * The toolbar's [tap] (Undo or Redo), which leaves [after]; its reports come in time but the last,
     * which is held back while the keyboard reads the field a moment later (no key between) and "b" is
     * typed. It comes after that.
     */
    private fun lastReportLate(tap: String, after: String) {
        call(tap)
        idle()
        assertEquals("after $tap", after, text())
        val late = due.removeLastOrNull() ?: error("$tap reported nothing")
        reportAll()
        pause(READ_AFTER_MS)
        key('b')
        due.addFirst(late)
        reportAll()
    }

    /** After [lastReportLate]: a pause, Undo of the "b" typed, and "z". */
    private fun letterUndoLetter() {
        pause(ReadLimit.MAX_PAUSE_MS)
        undo()
        key('z')
        reportAll()
        pause(1000)
    }

    private fun undo() {
        call("undoTap")
        idle()
        reportAll()
        pause(1000)
    }

    /** The field holds [text], the cursor at [cursor], read by the keyboard. */
    private fun prefill(text: String, cursor: Int) {
        field.setText(text)
        Selection.setSelection(field.text, cursor)
        note()
        reportAll()
        pause(1000)
    }

    /** Types [typed] at a quick typist's pace, each key's reports in time. */
    private fun type(typed: String) {
        for (c in typed) {
            key(c)
            reportAll()
            pause(KEY_GAP_MS)
        }
        pause(1000)
    }

    /** One key: a character, Space, or with null Backspace. Its reports join [due]. */
    private fun key(c: Char?) {
        val event = when (c) {
            null -> DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)
            ' ' -> DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE)
            else -> DynamicKeyboardView.KeyEvent(text = c.toString())
        }
        call("timedKey", event)
        idle()
    }

    /** The user selects [start] to [end]; its report joins [due]. */
    private fun tap(start: Int, end: Int) {
        Selection.setSelection(field.text, start, end)
        note()
    }

    private fun pause(ms: Long) {
        reportAll()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        reportAll()
    }

    /** Every report still due, in order; what the keyboard does about them is reported in turn. */
    private fun reportAll() {
        while (due.isNotEmpty()) {
            val r = due.removeFirst()
            service.onUpdateSelection(reportedStart, reportedEnd, r.start, r.end, r.composingStart, r.composingEnd)
            reportedStart = r.start
            reportedEnd = r.end
            idle()
        }
    }

    /** A change of the selection or the composing text since the last one noted is due to be reported. */
    private fun note() {
        val text = field.text
        val now = Report(
            Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        if (now == last) return
        due.addLast(now)
        last = now
    }

    /**
     * The field's connection: an edit outside a batch, or the end of the outermost batch, is reported, as
     * TextView does. Delete key events are done as the editor does them: the harness has no window to send
     * them through. After [slowCheckNext], the first read after a selection is set takes a tap's whole limit
     * ([ReadLimit.TAP_LIMIT_MS]), once; with [slowAll], every read takes [SLOW_MS].
     */
    private inner class Editor(target: InputConnection) : InputConnectionWrapper(target, true) {
        var slowAll = false
        private var slowCheck = false
        private var depth = 0
        private var selectionSet = false

        /** The first read after the next selection set takes a tap's whole limit: the check Undo makes of the text it selected. */
        fun slowCheckNext() {
            slowCheck = true
            selectionSet = false
        }

        private fun <T> edit(block: () -> T): T {
            val done = block()
            if (depth == 0) note()
            return done
        }

        private fun <T> read(answer: () -> T): T {
            if (slowCheck && selectionSet) {
                slowCheck = false
                // The tap's own limit: Undo may wait longer than a key (#808).
                ShadowSystemClock.advanceBy(Duration.ofMillis(ReadLimit.TAP_LIMIT_MS))
            } else if (slowAll) {
                ShadowSystemClock.advanceBy(Duration.ofMillis(SLOW_MS))
            }
            return answer()
        }

        override fun beginBatchEdit(): Boolean {
            depth++
            return super.beginBatchEdit()
        }

        override fun endBatchEdit(): Boolean {
            val done = super.endBatchEdit()
            if (--depth == 0) note()
            return done
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int) = edit { super.commitText(text, newCursorPosition) }
        override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = edit { super.setComposingText(text, newCursorPosition) }
        override fun setComposingRegion(start: Int, end: Int) = edit { super.setComposingRegion(start, end) }
        override fun finishComposingText() = edit { super.finishComposingText() }
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) = edit { super.deleteSurroundingText(beforeLength, afterLength) }
        override fun setSelection(start: Int, end: Int) = edit {
            selectionSet = true
            super.setSelection(start, end)
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = read { super.getTextBeforeCursor(n, flags) }
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = read { super.getTextAfterCursor(n, flags) }
        override fun getSelectedText(flags: Int): CharSequence? = read { super.getSelectedText(flags) }
        override fun getCursorCapsMode(reqModes: Int): Int = read { super.getCursorCapsMode(reqModes) }
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? = read { super.getExtractedText(request, flags) }
        override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? =
            read { super.getSurroundingText(beforeLength, afterLength, flags) }

        override fun sendKeyEvent(event: KeyEvent): Boolean = edit {
            if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DEL) {
                val text = field.text
                val a = Selection.getSelectionStart(text)
                val b = Selection.getSelectionEnd(text)
                if (a != b) text.delete(minOf(a, b), maxOf(a, b)) else if (a > 0) text.delete(a - 1, a)
                true
            } else if (event.keyCode == KeyEvent.KEYCODE_DEL) {
                true
            } else {
                super.sendKeyEvent(event)
            }
        }
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun field(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any) {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        method.invoke(service, *args)
    }

    private companion object {
        /** How long a slow read takes: past the keyboard's limit ([ReadLimit.LIMIT_MS]). */
        const val SLOW_MS = 450L
        /** The pause between two keys of a quick typist. */
        const val KEY_GAP_MS = 80L
        /** A pause in which the keyboard reads the field after a report (150 ms after it), shorter than the late report's 300 ms. */
        const val READ_AFTER_MS = 200L
    }
}
