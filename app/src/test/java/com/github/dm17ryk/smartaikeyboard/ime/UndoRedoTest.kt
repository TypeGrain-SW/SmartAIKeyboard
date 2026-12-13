package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import org.json.JSONObject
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * The toolbar's Undo and Redo (#367) on the real keyboard: it types into a real EditText through its
 * own InputConnection, gets the selection reports the editor would send, and taps the toolbar's
 * buttons. Words are made up; Cyrillic and Hebrew too.
 */
@RunWith(RobolectricTestRunner::class)
class UndoRedoTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private var reportedStart = 0
    private var reportedEnd = 0

    /** Starts the keyboard in [language] in a field of [inputType]; with corrections off unless [corrects]. */
    private fun start(
        language: String = "en",
        corrects: Boolean = false,
        inputType: Int = InputType.TYPE_CLASS_TEXT or (if (corrects) 0 else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS),
    ) {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start(language)
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        openField(inputType)
        if (corrects) idleUntil("the $language dictionary") { (field("correctors") as CorrectorRepository).get(language) != null }
        idle()
    }

    /**
     * The keyboard moves to a new field of [inputType] (the same EditText, holding [text]); [editor]
     * stands for how the app's editor answers the keyboard, by default as the EditText does.
     */
    private fun openField(inputType: Int, text: String = "", editor: (InputConnection) -> InputConnection = { it }) {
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
        val ic = editor(field.onCreateInputConnection(EditorInfo()))
        serviceField("mStartedInputConnection", ic)
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        settle()
    }

    @After
    fun tearDown() {
        // A test skipped before it started the keyboard (the Debug-mode ones in the Play build, #180) has none.
        if (::keyboard.isInitialized) keyboard.close()
    }

    @Test
    fun `undo takes back typed words one at a time and redo puts them back`() {
        start()
        assertFalse("nothing to undo in a new field", undoButton().isEnabled)
        type("zorbly quintap flumox ")
        assertTrue(undoButton().isEnabled)
        assertFalse(redoButton().isEnabled)
        tapUndo()
        assertEquals("zorbly quintap ", text())
        tapUndo()
        assertEquals("zorbly ", text())
        assertTrue(redoButton().isEnabled)
        tapRedo()
        assertEquals("zorbly quintap ", text())
        tapRedo()
        assertEquals("zorbly quintap flumox ", text())
        assertFalse(redoButton().isEnabled)
        tapUndo(); tapUndo(); tapUndo()
        assertEquals("", text())
        assertFalse(undoButton().isEnabled)
        assertEquals("the cursor goes back where it was", 0, field.selectionStart)
    }

    @Test
    fun `cyrillic words are undone and redone`() {
        start(language = "ru")
        type("бракозябр шлумпа ")
        tapUndo()
        assertEquals("бракозябр ", text())
        tapRedo()
        assertEquals("бракозябр шлумпа ", text())
    }

    @Test
    fun `hebrew words are undone and redone`() {
        start(language = "he")
        type("שלומפר גדרוש ")
        tapUndo()
        assertEquals("שלומפר ", text())
        tapUndo()
        assertEquals("", text())
        tapRedo()
        assertEquals("שלומפר ", text())
    }

    @Test
    fun `deleted text comes back`() {
        start()
        type("plimbo trundle quodge ")
        // Delete slid left over a word, twice: one run of deletes, one step. (A plain Delete of text
        // already in the field is a key event, which the test's editor does not take.)
        repeat(2) { press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD)) }
        assertEquals("plimbo ", text())
        tapUndo()
        assertEquals("plimbo trundle quodge ", text())
        tapRedo()
        assertEquals("plimbo ", text())
    }

    @Test
    fun `an emoji put in from a panel is a step of its own`() {
        start()
        type("snorf")
        call("commitEmoji", "🦄") // 🦄, as the emoji panel puts it in
        settle()
        assertEquals("snorf🦄", text())
        tapUndo()
        assertEquals("snorf", text())
        tapUndo()
        assertEquals("", text())
        tapRedo(); tapRedo()
        assertEquals("snorf🦄", text())
    }

    @Test
    fun `undo right after an autocorrection takes back only the correction, as Delete does`() {
        start(corrects = true)
        type("a fsr ")
        assertEquals("a far ", text())
        tapUndo()
        assertEquals("a fsr", text())
        tapRedo()
        assertEquals("a far ", text())
        tapUndo()
        assertEquals("a fsr", text())
        tapUndo()
        assertEquals("a ", text())
    }

    @Test
    fun `a new field starts with nothing to undo`() {
        start()
        type("kwip blorp ")
        assertTrue(undoButton().isEnabled)
        openField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, text = "draft from the app")
        assertFalse(undoButton().isEnabled)
        assertFalse(redoButton().isEnabled)
        tapUndo()
        assertEquals("draft from the app", text())
    }

    @Test
    fun `a message the app sends with its own Send button never comes back`() {
        start()
        type("glorp snibbet ")
        // The chat app's own Send button: it clears the field itself, the input does not restart.
        field.setText("")
        settle()
        assertEquals("", text())
        assertFalse("the sent message is not an undo step", undoButton().isEnabled)
        tapUndo()
        assertEquals("", text())
        type("vremble ")
        tapUndo()
        assertEquals("the next draft keeps no old history", "", text())
        assertFalse(undoButton().isEnabled)
    }

    @Test
    fun `a search that keeps its text keeps the history`() {
        start()
        // A search field: the app handles the action and leaves the text and the connection as they are.
        field.setOnEditorActionListener { _, _, _ -> true }
        type("plonkus ")
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.ENTER))
        assertEquals("plonkus ", text())
        type("qrentil ")
        assertTrue(undoButton().isEnabled)
        tapUndo()
        assertEquals("the first word after the search is a step of its own", "plonkus ", text())
        tapUndo()
        assertEquals("", text())
    }

    @Test
    fun `an editor that gives back less text than asked for gets no history, and Undo leaves its text alone`() {
        start()
        // Some editors answer with only the last few characters before the cursor.
        openField(NO_SUGGESTIONS, text = "quorvex ", editor = { CappedEditor(it, before = 4) })
        type("zint ")
        assertEquals("quorvex zint ", text())
        assertFalse("a part of the field is not the field", undoButton().isEnabled)
        tap(undoButton())
        assertEquals("quorvex zint ", text())
    }

    @Test
    fun `an editor that gives back less text after the cursor gets no history either`() {
        start()
        openField(NO_SUGGESTIONS, text = "quorvexblim", editor = { CappedEditor(it, after = 4) })
        // Only the cursor moves; a part of the field read at each place must not look like an insert.
        field.setSelection(0)
        settle()
        field.setSelection(2)
        settle()
        assertFalse(undoButton().isEnabled)
        tap(undoButton())
        assertEquals("quorvexblim", text())
    }

    @Test
    fun `undo in an editor that does not move the selection changes nothing`() {
        start()
        openField(NO_SUGGESTIONS, editor = { SelectionRefusingEditor(it) })
        type("plimbo trundle quodge ")
        repeat(2) { press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD)) }
        assertEquals("plimbo ", text())
        // The user puts the cursor at the start; Undo must not put the words back there.
        field.setSelection(0)
        settle()
        tapUndo()
        assertEquals("plimbo ", text())
    }

    @Test
    fun `a draft started right after the app sent the last one never brings it back`() {
        start()
        type("glorp snibbet ")
        // The app's Send clears the field, and the next letter comes before the usual pause.
        field.setText("")
        report()
        idle()
        type("v")
        tapUndo()
        assertEquals("", text())
        tapUndo()
        assertEquals("the sent message does not come back", "", text())
    }

    @Test
    fun `vertical space arrows finish the word as typed before moving and add no undo step`() {
        val multiline = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        start(corrects = true, inputType = multiline)
        val session = field("session") as AutocorrectSession
        val arrows = listOf(
            SpecialKey.CURSOR_UP to KeyEvent.KEYCODE_DPAD_UP,
            SpecialKey.CURSOR_DOWN to KeyEvent.KEYCODE_DPAD_DOWN,
        )
        for ((key, code) in arrows) {
            val up = key == SpecialKey.CURSOR_UP
            val original = if (up) "abc\n" else "\nabc"
            val destination = if (up) 3 else 7
            val events = mutableListOf<Pair<Int, Int>>()
            openField(multiline, original) { target ->
                // The harness's EditText doesn't handle key events. Model a move to the same column.
                object : InputConnectionWrapper(target, false) {
                    override fun sendKeyEvent(event: KeyEvent): Boolean {
                        events.add(event.action to event.keyCode)
                        assertEquals(-1, BaseInputConnection.getComposingSpanStart(field.text))
                        assertEquals("", session.currentWord)
                        if (event.action == KeyEvent.ACTION_DOWN) setSelection(destination, destination)
                        return true
                    }
                }
            }
            assertTrue((field("dyn") as DynamicKeyboardView).cursorLines)
            if (!up) {
                field.setSelection(0)
                settle()
            }
            type("fsr")
            assertEquals("fsr", session.currentWord)
            assertTrue(BaseInputConnection.getComposingSpanStart(field.text) >= 0)
            val typed = text()
            press(DynamicKeyboardView.KeyEvent(special = key))
            assertEquals(listOf(KeyEvent.ACTION_DOWN to code, KeyEvent.ACTION_UP to code), events)
            assertEquals(typed, text())
            assertEquals(destination, field.selectionStart)
            assertFalse(session.canTakeBack)
            tapUndo()
            assertEquals(original, text())
            tapRedo()
            assertEquals(typed, text())
        }
    }

    @Test
    fun `vertical space arrows cannot move focus or end composition in a single line`() {
        start(corrects = true)
        val events = mutableListOf<Int>()
        openField(InputType.TYPE_CLASS_TEXT) { target ->
            object : InputConnectionWrapper(target, false) {
                override fun sendKeyEvent(event: KeyEvent): Boolean {
                    events.add(event.keyCode)
                    return true
                }
            }
        }
        // The space bar's slide moves by character only here; an arrow that still comes is dropped.
        assertFalse((field("dyn") as DynamicKeyboardView).cursorLines)
        type("fsr")
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.CURSOR_UP))
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.CURSOR_DOWN))
        assertTrue(events.isEmpty())
        assertEquals("fsr", (field("session") as AutocorrectSession).currentWord)
        assertEquals(0, BaseInputConnection.getComposingSpanStart(field.text))
        assertEquals(3, field.selectionStart)
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.CURSOR_LEFT))
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT), events)
        assertEquals(-1, BaseInputConnection.getComposingSpanStart(field.text))
    }

    @Test
    fun `a cursor key does not make the app clearing the field look like a delete`() {
        start()
        type("glorp ")
        call("moveCursor", call("getConnection") as InputConnection, KeyEvent.KEYCODE_DPAD_RIGHT) // at the end: moves nothing
        field.setText("")
        settle()
        assertFalse("the sent message is not an undo step", undoButton().isEnabled)
    }

    @Test
    fun `a paste right after a key whose report has not come yet is a step of its own`() {
        start()
        type("snorf ")
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "q")) // the editor has not reported it yet
        call("commitEmoji", "🦄")
        settle()
        assertEquals("snorf q🦄", text())
        tapUndo()
        assertEquals("snorf q", text())
    }

    @Test
    fun `deleting the only character with a key event is an undo step, not the app clearing the field`() {
        start()
        // A number field filled by the app: Delete goes as a key event, which the app's editor handles.
        openField(InputType.TYPE_CLASS_NUMBER, text = "7", editor = { KeyEventEditor(it) })
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        assertEquals("", text())
        assertTrue(undoButton().isEnabled)
        tapUndo()
        assertEquals("7", text())
    }

    @Test
    fun `an edit outside the keys that leaves the cursor where it was is a step`() {
        start()
        openField(NO_SUGGESTIONS, text = "teh blarg ")
        assertFalse(undoButton().isEnabled)
        // A one-tap fix rewrites a word to one as long: the cursor and the composing bounds stay, so
        // the editor reports no selection change.
        val ic = call("getConnection") as InputConnection
        ic.beginBatchEdit()
        ic.setSelection(0, 3)
        ic.commitText("the", 1)
        ic.setSelection(10, 10)
        ic.endBatchEdit()
        settle()
        assertEquals("the blarg ", text())
        assertTrue("the fix is a step", undoButton().isEnabled)
        tapUndo()
        assertEquals("teh blarg ", text())
    }

    @Test
    fun `a password field keeps no history`() {
        start(inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        type("hunter ")
        assertEquals("hunter ", text())
        assertFalse(undoButton().isEnabled)
        tapUndo()
        assertEquals("hunter ", text())
    }

    @Test
    fun `the debug log gets counts, never the text`() {
        // Read through Debug mode's log, which the Play build does not have (#180).
        org.junit.Assume.assumeTrue(com.github.dm17ryk.smartaikeyboard.Distribution.DEBUG_MODE)
        start(corrects = true)
        DebugLog.setEnabled(service, true)
        val taps = try {
            type("zibblewort ")
            tapUndo()
            tapRedo()
            DebugLog.recentEvents().map(::JSONObject).filter { it.getString("e") in setOf("undo_tap", "redo_tap") }
        } finally {
            DebugLog.setEnabled(service, false)
        }
        assertEquals("one event per tap", listOf("undo_tap", "redo_tap"), taps.map { it.getString("e") })
        for (tap in taps) {
            assertEquals("only counts and what was undone: $tap", setOf("t", "e", "what", "undo", "redo"), tap.keys().asSequence().toSet())
            assertFalse("typed text in $tap", "zibblewort" in tap.toString())
            // The anonymous log (DumpScrubber) keeps the same fields.
            val anon = JSONObject(DumpScrubber.event(tap.toString())!!)
            for (key in listOf("e", "what", "undo", "redo")) assertEquals("$key in $anon", tap.get(key), anon.get(key))
        }
    }

    @Test
    fun `undoing a correction from the toolbar logs what Backspace logs, and no word leaves the phone`() {
        // Read through Debug mode's log, which the Play build does not have (#180).
        org.junit.Assume.assumeTrue(com.github.dm17ryk.smartaikeyboard.Distribution.DEBUG_MODE)
        start(corrects = true)
        DebugLog.setEnabled(service, true)
        val (byToolbar, byBackspace) = try {
            type("a fsr ")
            val toolbar = eventsDuring { tapUndo(); tapRedo() }
            type("a fsr ")
            val backspace = eventsDuring { press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) }
            toolbar to backspace
        } finally {
            DebugLog.setEnabled(service, false)
        }
        assertEquals("a far a fsr", text())
        // The correction taken back is the same "undo" event either way, so the same rules keep its words.
        val undo = byToolbar.single { it.getString("e") == "undo" }
        val undoByBackspace = byBackspace.single { it.getString("e") == "undo" }
        assertEquals(undoByBackspace.keys().asSequence().toSet(), undo.keys().asSequence().toSet())
        // Every event of the taps, not only undo_tap and redo_tap: no word in the anonymous log, nor in
        // the words log when the dictionary calls neither word common.
        val word = Regex("\\b(fsr|far)\\b")
        for (event in byToolbar) {
            for (mode in DumpScrubber.Mode.values()) {
                val kept = DumpScrubber.event(event.toString(), mode) ?: continue
                assertFalse("a word in ${event.getString("e")} at $mode: $kept", word.containsMatchIn(kept))
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    /** The debug events logged while [action] runs. */
    private fun eventsDuring(action: () -> Unit): List<JSONObject> {
        val before = DebugLog.recentEvents().toSet()
        action()
        return DebugLog.recentEvents().filter { it !in before }.map(::JSONObject)
    }

    private fun text() = field.text.toString()

    private fun type(text: String) = text.forEach { c ->
        press(if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString()))
    }

    /** One key, the editor's selection report after it, and a pause long enough for the keyboard to read the field. */
    private fun press(event: DynamicKeyboardView.KeyEvent) {
        call("timedKey", event)
        settle()
    }

    /** The editor's report of what changed, then a pause. */
    private fun settle() {
        report()
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
    }

    private fun report() {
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

    private fun undoButton(): ImageView = toolbarButton(R.string.toolbar_undo_desc, R.string.toolbar_undo_none_desc)
    private fun redoButton(): ImageView = toolbarButton(R.string.toolbar_redo_desc, R.string.toolbar_redo_none_desc)

    private fun toolbarButton(desc: Int, noneDesc: Int): ImageView {
        val names = setOf(service.getString(desc), service.getString(noneDesc))
        val bar = keyboard.toolbar
        return (0 until bar.childCount).map { bar.getChildAt(it) }.filterIsInstance<ImageView>()
            .single { it.contentDescription in names }
    }

    private fun tapUndo() = tap(undoButton())
    private fun tapRedo() = tap(redoButton())

    /** A finger tap: a greyed-out button takes none. */
    private fun tap(button: View) {
        if (button.isEnabled) button.performClick()
        settle()
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun field(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any): Any? {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        return method.invoke(service, *args)
    }

    /** An editor that answers with at most [before] / [after] characters around the cursor, however many are asked for. */
    private class CappedEditor(
        target: InputConnection,
        private val before: Int = Int.MAX_VALUE,
        private val after: Int = Int.MAX_VALUE,
    ) : InputConnectionWrapper(target, false) {
        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = super.getTextBeforeCursor(minOf(n, before), flags)
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = super.getTextAfterCursor(minOf(n, after), flags)
    }

    /** An editor that takes no setSelection from the keyboard. */
    private class SelectionRefusingEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun setSelection(start: Int, end: Int): Boolean = false
    }

    /** An editor that handles Delete key events as an app's editor does (the test's EditText takes none). */
    private class KeyEventEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_DEL && event.action == KeyEvent.ACTION_DOWN) super.deleteSurroundingText(1, 0)
            return true
        }
    }

    private companion object {
        val NO_SUGGESTIONS = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        /** Longer than the keyboard waits after a change before it reads the field. */
        const val PAUSE_MS = 400L
    }
}
