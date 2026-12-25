package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.SurroundingText
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.settings.TextCheckMode
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * The spelling and punctuation check (#126) in the keyboard: a key only sets its timer; after it the
 * bar shows a chip, which changes nothing by itself; a row applies its finding, Apply all applies them
 * all as one edit that Undo takes back, and Ignore hides them for that text.
 */
@RunWith(RobolectricTestRunner::class)
class TextCheckServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private var reportedStart = 0
    private var reportedEnd = 0

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
    }

    @After
    fun tearDown() {
        TypingPrefs(ApplicationProvider.getApplicationContext()).textCheck = TextCheckMode.DEFAULT
        keyboard.close()
    }

    @Test
    fun `a key only sets a timer, and after it the chip offers what was found, the text unchanged`() {
        open(TEXT)
        space()
        assertNull("nothing is checked at the key itself", chip())
        waitForChip()
        assertEquals("2 suggestions", chip())
        assertEquals("the check never changes the text", TEXT, field.text.toString())
    }

    @Test
    fun `apply all fixes every finding as one edit, and Undo takes it back`() {
        open(TEXT)
        space()
        waitForChip()
        openList()
        assertEquals(
            listOf(
                "Hello , → Hello, · no space before ,",
                "how → How · a capital at the start of a sentence",
                "Apply all",
                "Ignore",
            ),
            rows().map { it.text.toString() },
        )
        rows().first { it.text == "Apply all" }.performClick()
        settle()
        assertEquals(FIXED, field.text.toString())
        assertEquals("the cursor stays at the end", FIXED.length, Selection.getSelectionEnd(field.text))
        val undo = undoButton()
        assertTrue(undo.isEnabled)
        undo.performClick()
        settle()
        assertEquals("Undo puts the text back in one step", TEXT, field.text.toString())
    }

    @Test
    fun `one row applies only its finding, and the check runs again`() {
        open(TEXT)
        space()
        waitForChip()
        openList()
        rows().first { it.text.startsWith("how") }.performClick()
        settle()
        assertEquals("Hello , world. How are you? ", field.text.toString())
        waitForChip()
        assertEquals("1 suggestion", chip())
    }

    @Test
    fun `ignored findings are not offered again for the same text`() {
        open(TEXT)
        space()
        waitForChip()
        openList()
        rows().first { it.text == "Ignore" }.performClick()
        idle()
        assertNull(chip())
        space()
        pause()
        assertNull("the same text: nothing to offer", chip())
        assertEquals(TEXT, field.text.toString())
    }

    @Test
    fun `off in the settings, nothing is checked`() {
        TypingPrefs(service).textCheck = TextCheckMode.OFF
        open(TEXT)
        space()
        pause()
        assertNull(chip())
    }

    @Test
    fun `a field typed without correction is never checked`() {
        open(TEXT, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        space()
        pause()
        assertNull(chip())
    }

    @Test
    fun `a new field takes the chip away`() {
        open(TEXT)
        space()
        waitForChip()
        service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }, false)
        idle()
        assertNull(chip())
    }

    @Test
    fun `the app clearing the field takes the shown findings away`() {
        open(TEXT)
        space()
        waitForChip()
        assertEquals("2 suggestions", chip())
        field.setText("") // the app's own Send button
        settle()
        assertNull(chip())
    }

    @Test
    fun `the app clearing the field while a check runs drops its findings`() {
        open(TEXT)
        space()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(TextCheckController.PAUSE_MS + 100))
        field.setText("")
        settle()
        Thread.sleep(300)
        idle()
        assertNull("what the check found of the sent text is not shown", chip())
    }

    @Test
    fun `a cursor moved to the start of a field that still has text keeps the findings`() {
        open(TEXT)
        space()
        waitForChip()
        field.setSelection(0)
        settle()
        assertEquals("2 suggestions", chip())
    }

    @Test
    fun `a key typed while the check waits moves it later`() {
        open("Hello , world ")
        call("checkAfterKey", DynamicKeyboardView.KeyEvent(text = "d"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(TextCheckController.PAUSE_MS - 300))
        call("checkAfterKey", DynamicKeyboardView.KeyEvent(text = "d"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(TextCheckController.PAUSE_MS - 300))
        Thread.sleep(200)
        idle()
        assertNull("no pause yet: nothing was checked", chip())
        waitForChip()
        assertEquals("1 suggestion", chip())
    }

    @Test
    fun `typed keys reach the check`() {
        open("")
        assertNull(field("textCheck"))
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "a"))
        assertTrue("the first key that edits makes the check", field("textCheck") != null)
        assertFalse(keyboard.toolbar.checkListShowing)
    }

    @Test
    fun `an editor that keeps composing text of its own gets no edit, and its text stays`() {
        open(TEXT, editor = { ComposingIgnoringEditor(it) })
        space()
        waitForChip()
        openList()
        // The editor makes the first word its composing text by itself, and keeps it through finishComposingText.
        field.onCreateInputConnection(EditorInfo()).setComposingRegion(0, 5)
        service.onUpdateSelection(reportedStart, reportedEnd, reportedStart, reportedEnd, 0, 5)
        idle()
        rows().first { it.text == "Apply all" }.performClick()
        settle()
        assertEquals("nothing was written", TEXT, field.text.toString())
    }

    @Test
    fun `an editor with no composing text of its own still gets the edit`() {
        open(TEXT, editor = { ComposingIgnoringEditor(it) })
        space()
        waitForChip()
        openList()
        rows().first { it.text == "Apply all" }.performClick()
        settle()
        assertEquals(FIXED, field.text.toString())
    }

    @Test
    fun `an editor that refuses setSelection gets no edit, and its text stays`() {
        open(TEXT, editor = { SelectionRefusingEditor(it) })
        space()
        waitForChip()
        openList()
        rows().first { it.text == "Apply all" }.performClick()
        settle()
        assertEquals("nothing was appended or replaced", TEXT, field.text.toString())
    }

    @Test
    fun `a short read is not taken as the start of the field`() {
        // The editor gives only the last 13 characters: "ples are red ", cut inside "apples".
        open("the apples are red ", editor = { CappedEditor(it, before = 13) })
        space()
        pause()
        assertNull("no capital is offered inside a word", chip())
    }

    @Test
    fun `a row applied with the cursor right after a word keeps the chip of the next finding`() {
        // The editor reports the edit's range and then its cursor (#842): the cursor's report is the edit's,
        // not a tap at the word, so the chip is not hidden by words for it.
        open(TEXT.trimEnd().removeSuffix("?"), editor = { EachSelectionEditor(it) })
        space()
        waitForChip()
        openList()
        rows().first { it.text.startsWith("how") }.performClick()
        settle()
        assertEquals("Hello , world. How are you", field.text.toString())
        // Words for "you" would take the chip's place on the strip once they came.
        assertNull("no word at the cursor is looked up", field("cursorWord"))
        waitForChip()
        assertEquals("1 suggestion", chip())
    }

    /**
     * An editor that reports each selection set outside a batch on its own, and each batch's end, as editors
     * do ([selectionsDue]): an edit selected first and written in a batch brings two reports (#842).
     */
    private inner class EachSelectionEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        private var batches = 0
        override fun beginBatchEdit(): Boolean = super.beginBatchEdit().also { batches++ }
        override fun endBatchEdit(): Boolean = super.endBatchEdit().also {
            batches = maxOf(0, batches - 1)
            if (batches == 0) noteSelection()
        }
        override fun setSelection(start: Int, end: Int): Boolean = super.setSelection(start, end).also { if (batches == 0) noteSelection() }
        private fun noteSelection() {
            selectionsDue.addLast(Selection.getSelectionStart(field.text) to Selection.getSelectionEnd(field.text))
        }
    }

    /** Selections an [EachSelectionEditor] reported, oldest first, still to reach the keyboard ([report]). */
    private val selectionsDue = ArrayDeque<Pair<Int, Int>>()

    /** An editor that says no to setSelection and leaves the cursor where it is. */
    private class SelectionRefusingEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun setSelection(start: Int, end: Int): Boolean = false
    }

    /** An editor that gives at most [before] characters before the cursor, whatever is asked: alone, or with the text around the cursor (#808). */
    private class CappedEditor(target: InputConnection, private val before: Int) : InputConnectionWrapper(target, false) {
        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = super.getTextBeforeCursor(minOf(n, before), flags)
        override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? =
            super.getSurroundingText(minOf(beforeLength, before), afterLength, flags)
    }

    /** An editor that ignores finishComposingText and setComposingRegion yet says yes to both (an app's editor). */
    private class ComposingIgnoringEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun finishComposingText(): Boolean = true
        override fun setComposingRegion(start: Int, end: Int): Boolean = true
    }

    // ------------------------------------------------------------------ helpers

    /** The keyboard moves to a field of [inputType] holding [text], the cursor at its end. */
    private fun open(
        text: String,
        inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
        editor: (InputConnection) -> InputConnection = { it },
    ) {
        field.setText(text)
        field.setSelection(text.length)
        reportedStart = text.length
        reportedEnd = text.length
        val info = EditorInfo().apply {
            this.inputType = inputType
            imeOptions = EditorInfo.IME_ACTION_SEND
            packageName = "org.example.chat"
            initialSelStart = text.length
            initialSelEnd = text.length
        }
        serviceField("mStartedInputConnection", editor(field.onCreateInputConnection(EditorInfo())))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        settle()
    }

    /** What Space does for the check, without typing it: the typing engine is not what is tested here. */
    private fun space() = call("checkAfterKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE))

    /** Lets the check's timer run out and its thread finish. */
    private fun pause() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(TextCheckController.PAUSE_MS + 100))
        Thread.sleep(300)
        idle()
    }

    private fun waitForChip() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(TextCheckController.PAUSE_MS + 100))
        idleUntil("the text check's chip") { chip().let { it != null && it != service.getString(R.string.text_check_running) } }
    }

    /** The editor's report of what changed, then a pause long enough for the keyboard to read the field. */
    private fun settle() {
        report()
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SETTLE_MS))
        idle()
    }

    /** The chip's text while it is on the bar; null when it is not. */
    private fun chip(): String? {
        val bar = keyboard.toolbar
        val c = bar.checkChip
        return if (c.parent === bar) c.text.toString() else null
    }

    private fun openList() {
        keyboard.toolbar.checkChip.performClick()
        idle()
        assertTrue("the list opens", keyboard.toolbar.checkListShowing)
    }

    /** The rows of the open list. */
    private fun rows(): List<TextView> {
        val box = shadowOf(keyboard.window.application).latestPopupWindow!!.contentView as LinearLayout
        return (0 until box.childCount).map { box.getChildAt(it) as TextView }
    }

    private fun undoButton(): ImageView {
        val names = setOf(service.getString(R.string.toolbar_undo_desc), service.getString(R.string.toolbar_undo_none_desc))
        val bar = keyboard.toolbar
        return (0 until bar.childCount).map { bar.getChildAt(it) }.filterIsInstance<ImageView>()
            .single { it.contentDescription in names }
    }

    private fun report() {
        while (selectionsDue.isNotEmpty()) {
            val (start, end) = selectionsDue.removeFirst()
            if (start == reportedStart && end == reportedEnd) continue
            service.onUpdateSelection(reportedStart, reportedEnd, start, end, -1, -1)
            reportedStart = start
            reportedEnd = end
            idle()
        }
        val text = field.text
        val start = Selection.getSelectionStart(text)
        val end = Selection.getSelectionEnd(text)
        if (start == reportedStart && end == reportedEnd) return
        service.onUpdateSelection(
            reportedStart, reportedEnd, start, end,
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        reportedStart = start
        reportedEnd = end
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
        const val TEXT = "Hello , world. how are you? "
        const val FIXED = "Hello, world. How are you? "
        const val SETTLE_MS = 2000L
    }
}
