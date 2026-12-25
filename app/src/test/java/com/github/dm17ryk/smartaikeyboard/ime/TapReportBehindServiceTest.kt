package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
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
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * A tap in the word being typed whose report is still to come when the next key is handled (#820).
 * Every report of the keyboard's own edits has arrived, so nothing tells the keyboard of the tap; the
 * editor here, like some do (web views, likely), ends its composing text on a tap. The next key's edit
 * of the word replaces the composing text, and with none it went in at the cursor: the whole word
 * typed again ("one twoxtwoxq"). The word must be there once, whatever the key, wherever the tap.
 */
@RunWith(RobolectricTestRunner::class)
class TapReportBehindServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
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
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", DeleteKeys(field.onCreateInputConnection(EditorInfo())!!))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        val correctors = field("correctors") as CorrectorRepository
        idleUntil("the English dictionary") { correctors.get("en") != null }
        idle()
    }

    @After
    fun tearDown() = keyboard.close()

    @Test
    fun `a letter after a tap at the open word's end whose report is still to come types the word once`() {
        tapBehind("one twox".length)
        key('q')
        assertEquals("one twoxq", text())
        settle()
        assertEquals("one twoxq", text())
    }

    @Test
    fun `a letter after a tap there, the keys a while later, types the word once`() {
        tapBehind("one twox".length)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        key('q')
        assertEquals("one twoxq", text())
    }

    @Test
    fun `Delete after a tap at the open word's end whose report is still to come takes one letter`() {
        tapBehind("one twox".length)
        key(null)
        assertEquals("one two", text())
        settle()
        assertEquals("one two", text())
    }

    @Test
    fun `Space after a tap at the open word's end whose report is still to come ends the word once`() {
        tapBehind("one twox".length)
        key(' ')
        settle()
        assertOnce(text())
        assertTrue(text(), text() == "one twox " || text() == "one two ")
    }

    @Test
    fun `a pick after a tap at the open word's end whose report is still to come replaces the word`() {
        tapBehind("one twox".length)
        setField("suggestionsWord", "twox")
        call("onSuggestionPicked", SuggestionStripView.Item("twos"))
        idle()
        note()
        settle()
        assertEquals("one twos ", text())
    }

    @Test
    fun `a letter after a tap in the middle of the open word whose report is still to come goes where the cursor went`() {
        tapBehind("one tw".length)
        key('q')
        settle()
        assertEquals("one twqox", text())
    }

    @Test
    fun `a letter after a tap at the start of the open word whose report is still to come goes where the cursor went`() {
        tapBehind("one ".length)
        key('q')
        settle()
        assertEquals("one qtwox", text())
    }

    @Test
    fun `a letter after a tap in the middle of the open word types it once with correction off`() {
        (field("session") as AutocorrectSession).correctionEnabled = false
        tapBehind("one tw".length)
        key('q')
        settle()
        // Nothing read, so the tap is not known: the letter goes on the word, as in an editor that keeps its composing text.
        assertEquals("one twoxq", text())
    }

    @Test
    fun `typing on after a tap at the open word's end with every report in still types once`() {
        typeLate("one twox", lag = 0)
        tap("one twox".length)
        reportAll()
        key('q')
        settle()
        assertEquals("one twoxq", text())
    }

    /**
     * "one two" typed with every report in, then "x" with its report held back; a tap at [at] ends the
     * editor's composing text. The report of "x" is handed over, the tap's is still to come.
     */
    private fun tapBehind(at: Int) {
        typeLate("one two", lag = 0)
        key('x')
        tap(at)
        report(due.removeFirst())
        assertEquals("the tap's report is still to come", 1, due.size)
    }

    /** The word typed, "two" or "twox", is in the text once. */
    private fun assertOnce(text: String) {
        assertTrue("the word twice: $text", text.split("tw").size <= 2)
    }

    /** Every report in, a pause, and the reports of what the pause did. */
    private fun settle() {
        reportAll()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
        reportAll()
    }

    private fun text() = field.text.toString()

    /** Types [typed]; each key's reports reach the keyboard once [lag] more keys have been handled. */
    private fun typeLate(typed: String, lag: Int) {
        for (c in typed) {
            key(c)
            while (due.size > lag) report(due.removeFirst())
        }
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
        note()
    }

    /** The user taps at [at]; the editor ends its composing text with it. Its report joins [due]. */
    private fun tap(at: Int) {
        BaseInputConnection.removeComposingSpans(field.text)
        Selection.setSelection(field.text, at)
        note(changed = true)
    }

    /** Every report still due, in order. */
    private fun reportAll() {
        while (due.isNotEmpty()) report(due.removeFirst())
    }

    /** The editor hands [r] to the keyboard; what the keyboard does about it is reported in turn. */
    private fun report(r: Report) {
        service.onUpdateSelection(reportedStart, reportedEnd, r.start, r.end, r.composingStart, r.composingEnd)
        reportedStart = r.start
        reportedEnd = r.end
        idle()
        note()
    }

    /** A change of the selection or the composing text since the last one noted is reported, after those due; [changed]: reported even when the same. */
    private fun note(changed: Boolean = false) {
        val text = field.text
        val now = Report(
            Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        if (now == last && !changed) return
        due.addLast(now)
        last = now
    }

    /** The field's connection, with Delete key events done as the editor does them: the harness has no window to send them through. */
    private inner class DeleteKeys(target: InputConnection) : InputConnectionWrapper(target, true) {
        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.action != KeyEvent.ACTION_DOWN || event.keyCode != KeyEvent.KEYCODE_DEL) return super.sendKeyEvent(event)
            val text = field.text
            val a = Selection.getSelectionStart(text)
            val b = Selection.getSelectionEnd(text)
            if (a != b) text.delete(minOf(a, b), maxOf(a, b)) else if (a > 0) text.delete(a - 1, a)
            return true
        }
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun setField(name: String, value: Any?) {
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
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
}
