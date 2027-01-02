package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.text.Selection
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.URLSpan
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import org.json.JSONObject
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        separate: Boolean = true,
        inputType: Int = InputType.TYPE_CLASS_TEXT or (if (corrects) 0 else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS),
    ) {
        applyScreen(Device.PHONE, Look.LIGHT)
        TypingPrefs(ApplicationProvider.getApplicationContext()).separateRedo = separate
        // Undo alone, greyed out while it can do nothing; the microphone in its place has BarMicTest.
        TypingPrefs(ApplicationProvider.getApplicationContext()).micAboveKeys = false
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
    private fun openField(
        inputType: Int,
        text: String = "",
        action: Int = EditorInfo.IME_ACTION_SEND,
        editor: (InputConnection) -> InputConnection = { it },
    ) {
        field.setText(text)
        field.setSelection(text.length)
        reportedStart = text.length
        reportedEnd = text.length
        val info = EditorInfo().apply {
            this.inputType = inputType
            imeOptions = action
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
    fun `sentences selected by a slide up from Delete come back in one Undo (#406)`() {
        start()
        type("Plimbo trundle. Quodge vremble! Snorf blorp")
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.SELECT_SENTENCES, count = 1))
        assertEquals("one row up: the sentence the cursor is in", "Snorf blorp", selected())
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.SELECT_SENTENCES, count = 2))
        assertEquals("Quodge vremble! Snorf blorp", selected())
        // Back down below a row, the finger left of Delete: words again.
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.SELECT_WORDS, count = 1))
        assertEquals("blorp", selected())
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.SELECT_SENTENCES, count = 2))
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_SENTENCE, count = 2))
        assertEquals("Plimbo trundle. ", text())
        tapUndo()
        assertEquals("Plimbo trundle. Quodge vremble! Snorf blorp", text())
        tapRedo()
        assertEquals("Plimbo trundle. ", text())
    }

    @Test
    fun `a slide up that comes back onto Delete deletes nothing (#406)`() {
        start()
        type("Plimbo trundle. Quodge vremble")
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.SELECT_SENTENCES, count = 1))
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.SELECT_WORDS, count = 0))
        assertEquals("Plimbo trundle. Quodge vremble", text())
        assertEquals("the cursor is back where the slide started", text().length, field.selectionStart)
        assertEquals(field.selectionStart, field.selectionEnd)
    }

    @Test
    fun `a held Delete that sped up to words and sentences comes back in one Undo (#407)`() {
        start()
        // A finished word at the end: a word being typed and deleted again is a step of its own that
        // cancels out (#367), as with plain Delete.
        type("Plimbo trundle. Quodge vremble! Snorf blorp gax ")
        // The repeats of one hold, as the key sends them once it took words, then sentences.
        repeat(2) { press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD)) }
        assertEquals("Plimbo trundle. Quodge vremble! Snorf ", text())
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_SENTENCE))
        assertEquals("Plimbo trundle. Quodge vremble! ", text())
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_SENTENCE))
        assertEquals("Plimbo trundle. ", text())
        tapUndo()
        assertEquals("one Undo gives back everything the hold deleted", "Plimbo trundle. Quodge vremble! Snorf blorp gax ", text())
        tapRedo()
        assertEquals("Plimbo trundle. ", text())
    }

    @Test
    fun `a hold that goes from letters to words right away still comes back in one Undo (#407)`() {
        start()
        // An editor that takes Delete key events, as an app's does: the letters of a hold go that way.
        openField(NO_SUGGESTIONS, editor = { KeyEventEditor(it) })
        // After marks, not a word: the letters go as Delete key events, not as the word being typed.
        type("Plimbo trundle. Quodge vremble! Snorf blorp gax!!! ")
        // Letters every 60 ms, then the first word right after the last letter: no pause for a read between.
        val repeats = List(4) { DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE) } +
            DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD) +
            DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_SENTENCE)
        for (repeat in repeats) {
            call("timedKey", repeat)
            report()
            idle()
        }
        pause()
        assertEquals("Plimbo trundle. Quodge vremble! ", text())
        tapUndo()
        assertEquals("Plimbo trundle. Quodge vremble! Snorf blorp gax!!! ", text())
    }

    @Test
    fun `a held Shift Delete that sped up comes back in one Undo too (#407)`() {
        start()
        type("Plimbo trundle. Quodge vremble! Snorf")
        field.setSelection(0)
        settle()
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD_FORWARD))
        assertEquals(" trundle. Quodge vremble! Snorf", text())
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD_FORWARD))
        assertEquals(". Quodge vremble! Snorf", text())
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_SENTENCE_FORWARD))
        assertEquals("Quodge vremble! Snorf", text())
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_SENTENCE_FORWARD))
        assertEquals("Snorf", text())
        tapUndo()
        assertEquals("Plimbo trundle. Quodge vremble! Snorf", text())
    }

    @Test
    fun `a word deleted forward up to the read's end never cuts a character (#407)`() {
        start()
        val cases = listOf(
            "a".repeat(64) + "\u0301 next" to " next",
            "!" + "\uD83D\uDE00".repeat(32) to "",
            // Longer than the read: the character the read ends in stays, whole.
            "a".repeat(80) + "\u0301 next" to "a\u0301 next",
            "!" + "\uD83D\uDE00".repeat(40) + " next" to "\uD83D\uDE00 next",
        )
        for ((text, left) in cases) {
            openField(NO_SUGGESTIONS, text = text)
            field.setSelection(0)
            settle()
            press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD_FORWARD))
            assertWhole(text())
            assertEquals(left, text())
        }
    }

    @Test
    fun `a word or sentence deleted back to the read's start never cuts a character (#406, #407)`() {
        start()
        val cases = listOf(
            "x" + "e\u0301".repeat(40) + " " to "xe\u0301",
            "x" + "\uD83D\uDE00".repeat(40) + "!" to "x\uD83D\uDE00",
        )
        for ((text, left) in cases) {
            openField(NO_SUGGESTIONS, text = text)
            press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD))
            assertWhole(text())
            assertEquals(left, text())
        }
        // A sentence forward past the longest read.
        val long = "a".repeat(4096) + "\u0301 next."
        openField(NO_SUGGESTIONS, text = long)
        field.setSelection(0)
        settle()
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_SENTENCE_FORWARD))
        assertWhole(text())
        assertEquals("a\u0301 next.", text())
    }

    @Test
    fun `a slide from Delete back to the read's start never cuts a character (#406)`() {
        start()
        // Read back from the end, the slide's text starts on the second half of an emoji.
        val text = "x" + "\uD83D\uDE00".repeat(2050) + "!"
        openField(NO_SUGGESTIONS, text = text)
        field.setSelection(0)
        settle()
        field.setSelection(text.length)
        settle()
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.SELECT_WORDS, count = 1))
        assertWhole(selected())
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD, count = 1))
        assertWhole(text())
        assertEquals("x" + "\uD83D\uDE00".repeat(3), text())
    }

    /** Fails when [text] holds half a surrogate pair, or a combining mark with no letter before it. */
    private fun assertWhole(text: String) = text.forEachIndexed { i, c ->
        if (c.isHighSurrogate()) assertTrue("a lone high surrogate at $i", i + 1 < text.length && text[i + 1].isLowSurrogate())
        if (c.isLowSurrogate()) assertTrue("a lone low surrogate at $i", i > 0 && text[i - 1].isHighSurrogate())
        if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) assertTrue("a lone mark at $i", i > 0 && !text[i - 1].isWhitespace())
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
    fun `a key that overtakes the read after the app cleared the field does not bring the sent text back`() {
        start()
        type("glorp snibbet ")
        field.setText("")
        report() // the app's clear reported; the keyboard's read of it has not run yet
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "v")) // the next draft's first key comes first
        settle()
        assertEquals("v", text())
        tapUndo()
        assertFalse("the sent message does not come back", "glorp" in text())
    }

    @Test
    fun `a Backspace that deletes nothing does not make the app clearing the field look like a delete`() {
        start()
        type("glorp ")
        field.setSelection(0)
        settle()
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) // at the start: deletes nothing
        assertEquals("glorp ", text())
        field.setText("") // the app sends; the cursor stays at the start, so no report
        report()
        tapUndo()
        assertEquals("the sent message does not come back", "", text())
    }

    @Test
    fun `a key edit the editor does not report is still a step`() {
        start()
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "z")) // no selection report follows
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
        assertTrue(undoButton().isEnabled)
        tapUndo()
        assertEquals("", text())
    }

    @Test
    fun `undo of typing over a selection selects the text again`() {
        start()
        openField(NO_SUGGESTIONS, text = "alpha beta")
        field.setSelection(0, 5)
        report() // reported, not yet read for the history
        press(DynamicKeyboardView.KeyEvent(text = "x"))
        assertEquals("x beta", text())
        tapUndo()
        assertEquals("alpha beta", text())
        assertEquals(0, field.selectionStart)
        assertEquals(5, field.selectionEnd)
    }

    @Test
    fun `undo of a correction in an editor that ignores deletes changes the word, nothing else`() {
        start(corrects = true)
        openField(InputType.TYPE_CLASS_TEXT, editor = { DeleteIgnoringEditor(it) })
        type("a fsr ")
        assertEquals("a far ", text())
        tapUndo()
        assertEquals("a fsr", text())
        tapRedo()
        assertEquals("a far ", text())
    }

    @Test
    fun `a letter after a plain quote in an editor that ignores deletes never doubles the word (#873)`() {
        start("he", corrects = true)
        type("שלומ\"")
        assertEquals("שלום\"", text())
        type("א")
        assertEquals("put back as typed", "שלומ\"א", text())
        openField(InputType.TYPE_CLASS_TEXT, editor = { DeleteIgnoringEditor(it) })
        type("שלומ\"א")
        assertEquals("the same where deletes are ignored", "שלומ\"א", text())
    }

    @Test
    fun `undo back to an empty field is not logged or learned as a sent message`() {
        start(corrects = true)
        DebugLog.setEnabled(service, true)
        val events = try {
            type("glimp ")
            // Two taps each way: the first may take back a correction of the word.
            eventsDuring { repeat(2) { tapUndo() }; tapRedo(); repeat(2) { tapUndo() } }
        } finally {
            DebugLog.setEnabled(service, false)
        }
        assertEquals("", text())
        assertFalse("an undo is not a send: $events", events.any { it.getString("e") == "text" && it.optString("why") == "sent" })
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
    fun `a field emptied by a Delete key event is taken as the app's clear`() {
        start()
        // A number field filled by the app: Delete goes as a key event, which the app's editor handles.
        // What a key event did is the editor's business, not known to the keyboard: the field found
        // empty is the app's (its Send could have cleared it), and the history starts afresh.
        openField(InputType.TYPE_CLASS_NUMBER, text = "7", editor = { KeyEventEditor(it) })
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        assertEquals("", text())
        assertFalse(undoButton().isEnabled)
    }

    @Test
    fun `select all, then Delete, is an undo step`() {
        start()
        openField(NO_SUGGESTIONS, text = "glorp snibbet", editor = { KeyEventEditor(it) })
        field.selectAll()
        settle()
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        assertEquals("", text())
        assertTrue("the keyboard deleted the selected text", undoButton().isEnabled)
        tapUndo()
        assertEquals("glorp snibbet", text())
    }

    @Test
    fun `select all and cut from the editing panel is an undo step`() {
        start()
        openField(NO_SUGGESTIONS, text = "glorp snibbet")
        call("editAction", EditAction.SELECT_ALL)
        settle()
        call("editAction", EditAction.CUT)
        settle()
        assertEquals("", text())
        assertTrue("the keyboard cut the text", undoButton().isEnabled)
        tapUndo()
        assertEquals("glorp snibbet", text())
    }

    @Test
    fun `deleting a word letter by letter down to an empty field is an undo step`() {
        start(corrects = true)
        // Delete picks the word up as composing text and takes its letters off one by one.
        openField(InputType.TYPE_CLASS_TEXT, text = "zorb")
        repeat(4) { press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) }
        assertEquals("", text())
        assertTrue(undoButton().isEnabled)
        tapUndo()
        assertEquals("zorb", text())
    }

    @Test
    fun `deleting every word with the word Delete is an undo step`() {
        start()
        type("plimbo trundle ")
        repeat(2) { press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD)) }
        assertEquals("", text())
        assertTrue(undoButton().isEnabled)
        tapUndo()
        assertEquals("plimbo trundle ", text())
    }

    @Test
    fun `a letter typed before the report of the app's Send does not bring the sent draft back`() {
        start(corrects = true)
        sendThenTypeBeforeTheReport()
    }

    @Test
    fun `a letter typed before the report of the app's Send does not bring the sent draft back, corrections off`() {
        start()
        sendThenTypeBeforeTheReport()
    }

    private fun sendThenTypeBeforeTheReport() {
        type("glorp snibbet ")
        field.setText("") // the app's Send; its report comes only after the next key
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "x"))
        settle()
        assertEquals("x", text())
        repeat(3) {
            tapUndo()
            assertFalse("the sent draft does not come back", "glorp" in text())
        }
    }

    @Test
    fun `a chat field that sends on Enter itself does not bring the message back`() {
        start()
        // No editor action: Enter goes to the app as a key event, and this app sends on it.
        openField(NO_SUGGESTIONS, action = EditorInfo.IME_ACTION_NONE, editor = { EnterSendingEditor(it) { field.setText("") } })
        type("glorp snibbet")
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.ENTER))
        assertEquals("", text())
        assertFalse("the sent message is not an undo step", undoButton().isEnabled)
        tapUndo()
        assertEquals("", text())
    }

    @Test
    fun `a Delete key event that takes only the accent, then the app's Send, does not bring the message back`() {
        start()
        // "é" written as e and a combining accent: the editor's own Delete takes only the accent.
        openField(NO_SUGGESTIONS, text = "é", editor = { KeyEventEditor(it) })
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        assertEquals("e", text())
        field.setText("") // the app sends what is left before the keyboard reads the field
        settle()
        assertFalse("the sent message is not an undo step", undoButton().isEnabled)
        tapUndo()
        assertEquals("", text())
    }

    @Test
    fun `a letter the field has no room for, deleted again, then the app's Send, does not bring the message back`() {
        start()
        field.filters = arrayOf(InputFilter.LengthFilter(1))
        openField(NO_SUGGESTIONS, text = "q")
        press(DynamicKeyboardView.KeyEvent(text = "x")) // no room: the field keeps its text
        assertEquals("q", text())
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) // takes back the x, which never went in
        field.setText("") // the app sends before the keyboard reads the field
        settle()
        assertFalse("the sent message is not an undo step", undoButton().isEnabled)
        tapUndo()
        assertEquals("", text())
    }

    @Test
    fun `undo of typing over a selection moved before its report selects what was typed over`() {
        start()
        openField(NO_SUGGESTIONS, text = "alpha beta")
        field.setSelection(0, 5)
        report() // "alpha" selected, not yet read for the history
        field.setSelection(6, 10) // then "beta": its report is still on its way when the key comes
        press(DynamicKeyboardView.KeyEvent(text = "x"))
        assertEquals("alpha x", text())
        tapUndo()
        assertEquals("alpha beta", text())
        assertEquals(6, field.selectionStart)
        assertEquals(10, field.selectionEnd)
    }

    @Test
    fun `a letter typed at the start of the word just typed is a step of its own`() {
        start()
        type("qwip")
        field.setSelection(0)
        settle()
        press(DynamicKeyboardView.KeyEvent(text = "x"))
        assertEquals("xqwip", text())
        tapUndo()
        assertEquals("qwip", text())
    }

    @Test
    fun `text the app puts in itself is never taken back, text it takes away starts afresh`() {
        start()
        type("glorp ")
        // The app's own emoji picker puts one in at the cursor: it cannot be told from a draft the app
        // put back after sending, so Undo never takes it away, and goes back no further (#381).
        field.text.insert(field.selectionEnd, "🦄")
        settle()
        type("snibbet ")
        tapUndo()
        assertEquals("glorp 🦄", text())
        assertFalse(undoButton().isEnabled)
        tapUndo()
        assertEquals("glorp 🦄", text())
        type("blim ")
        // The app takes text away (its own formatting, a limit): what it took never comes back.
        field.text.delete(0, 2)
        settle()
        assertFalse(undoButton().isEnabled)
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

    @Test
    fun `a Backspace that deletes nothing, then the app's Send before the read, does not bring the message back`() {
        start()
        type("glorp ")
        field.setSelection(0)
        settle()
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) // at the start: deletes nothing
        field.setText("") // the app sends before the keyboard reads the field; the cursor stays: no report
        settle()
        assertFalse("the sent message is not an undo step", undoButton().isEnabled)
        tapUndo()
        assertEquals("", text())
    }

    @Test
    fun `a Backspace right before the app's Send does not bring the message back`() {
        start()
        type("glorp snibbet ")
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) // its read is still to come
        field.setText("")
        settle()
        assertFalse("the sent message is not an undo step", undoButton().isEnabled)
        tapUndo()
        assertEquals("", text())
    }

    @Test
    fun `undo with all the text selected, before the keyboard read it, is not a sent message`() {
        start(corrects = true)
        DebugLog.setEnabled(service, true)
        val events = try {
            type("glimp blorf ")
            field.selectAll()
            report() // the keyboard's read of the selection has not run yet
            eventsDuring { tap(undoButton()) }
        } finally {
            DebugLog.setEnabled(service, false)
        }
        assertFalse("a selection is not a send: $events", events.any { it.getString("e") == "text" && it.optString("why") == "sent" })
    }

    @Test
    fun `undo that leaves all the text selected keeps what the learner waits on`() {
        start(corrects = true)
        type("glimp ")
        field.selectAll()
        settle()
        press(DynamicKeyboardView.KeyEvent(text = "x"))
        val learner = field("learner") as FinalEditLearner
        assertTrue("the typed word waits to be learned", learner.pending > 0)
        tapUndo()
        assertEquals("glimp ", text())
        assertEquals(0, field.selectionStart)
        assertEquals(6, field.selectionEnd)
        assertTrue("a field with selected text is not empty", learner.pending > 0)
    }

    @Test
    fun `undo in an editor that keeps its composing text replaces only the step's text`() {
        start()
        openField(NO_SUGGESTIONS, text = "plimbo", editor = { ComposingKeepingEditor(it) })
        call("commitEmoji", "🦄")
        settle()
        assertEquals("plimbo🦄", text())
        // The editor still marks all of it as composing text, and finishComposingText does not end that.
        field.onCreateInputConnection(EditorInfo()).setComposingRegion(0, text().length)
        tapUndo()
        assertEquals("plimbo", text())
    }

    @Test
    fun `a key at the start of the field that comes before its read keeps the history`() {
        start()
        type("glorp snibbet ")
        field.setSelection(0)
        report() // the cursor went to the start; the keyboard's read of it has not run yet
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "v"))
        settle()
        assertEquals("vglorp snibbet ", text())
        tapUndo()
        assertEquals("glorp snibbet ", text())
        tapUndo()
        assertEquals("glorp ", text())
    }

    @Test
    fun `a word ended by a space is a step even when the next key comes before its report`() {
        start()
        type("zorbly")
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE)) // its report and read still to come
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "q"))
        settle()
        assertEquals("zorbly q", text())
        tapUndo()
        assertEquals("zorbly ", text())
    }

    @Test
    fun `a key right after a paste whose read has not run yet is a step of its own`() {
        start()
        type("snorf ")
        call("commitEmoji", "🦄") // its read is posted and has not run yet
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "q"))
        settle()
        assertEquals("snorf 🦄q", text())
        tapUndo()
        assertEquals("snorf 🦄", text())
    }

    @Test
    fun `typing over a selection inside the word just typed is a step of its own`() {
        start()
        type("qwip")
        field.setSelection(1, 3)
        settle()
        press(DynamicKeyboardView.KeyEvent(text = "x"))
        assertEquals("qxp", text())
        tapUndo()
        assertEquals("qwip", text())
        assertEquals(1, field.selectionStart)
        assertEquals(3, field.selectionEnd)
    }

    @Test
    fun `a letter typed over all the text selected, after the app sent it, does not bring it back`() {
        start()
        selectAllSendThenType()
    }

    @Test
    fun `a letter typed over all the text selected, after the app sent it, does not bring it back, corrections on`() {
        start(corrects = true)
        selectAllSendThenType()
    }

    /** All the text selected and read so; the app's Send empties the field; a key comes before its report. */
    private fun selectAllSendThenType() {
        type("glorp snibbet")
        field.selectAll()
        settle() // the keyboard has read the selection
        field.setText("") // the app's Send; its report comes only after the next key
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "x"))
        settle()
        assertEquals("x", text())
        repeat(3) {
            tapUndo()
            assertFalse("the sent draft does not come back: ${text()}", "glorp" in text())
        }
    }

    @Test
    fun `Delete over all the text selected, after the app sent it, does not bring it back`() {
        start()
        openField(NO_SUGGESTIONS, text = "glorp snibbet", editor = { KeyEventEditor(it) })
        field.selectAll()
        settle() // the keyboard has read the selection
        field.setText("") // the app's Send; its report comes only after Delete
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        settle()
        assertEquals("", text())
        tapUndo()
        assertEquals("the sent draft does not come back", "", text())
    }

    @Test
    fun `a letter typed right after a Delete key event and the app's Send does not bring the message back`() {
        start()
        openField(NO_SUGGESTIONS, editor = { KeyEventEditor(it) })
        type("glorp snibbet ")
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) // the editor's to tell what it took
        field.setText("") // the app sends what is left; its report comes only after the next key
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "x"))
        settle()
        assertEquals("x", text())
        repeat(3) {
            tapUndo()
            assertFalse("the sent message does not come back: ${text()}", "glorp" in text())
        }
    }

    @Test
    fun `undo of a correction after a tap elsewhere leaves the same word there alone`() {
        start(corrects = true)
        type("far a fsr ")
        assertEquals("far a far ", text())
        field.setSelection(4) // a tap right after the first "far "; its report has not come yet
        tapUndo()
        assertTrue("the first word stays as typed: ${text()}", text().startsWith("far a "))
    }

    @Test
    fun `undo in an editor that reports composing text the keyboard did not put there writes nothing`() {
        start()
        openField(NO_SUGGESTIONS, text = "plimbo", editor = { ComposingIgnoringEditor(it) })
        call("commitEmoji", "🦄")
        settle()
        assertEquals("plimbo🦄", text())
        // The editor marks all of it as composing text and reports that. It ignores finishComposingText
        // and setComposingRegion, and says yes to both, as any editor in another app seems to.
        markComposingAndReport(0, text().length)
        tapUndo()
        assertEquals("plimbo🦄", text())
    }

    @Test
    fun `undo of a correction in an editor that reports composing text the keyboard did not put there writes nothing`() {
        start(corrects = true)
        openField(InputType.TYPE_CLASS_TEXT, editor = { ComposingIgnoringEditor(it) })
        type("a fsr ")
        assertEquals("a far ", text())
        markComposingAndReport(0, text().length)
        tapUndo()
        assertEquals("a far ", text())
    }

    @Test
    fun `a paste from the editing panel is an undo step`() {
        start()
        type("glorp ")
        clip("plonk")
        call("editAction", EditAction.PASTE)
        settle()
        assertEquals("glorp plonk", text())
        tapUndo()
        assertEquals("glorp ", text())
    }

    @Test
    fun `a paste from the editing panel right after the app's Send does not bring the message back`() {
        start()
        type("glorp snibbet ")
        clip("plonk")
        field.setText("") // the app's Send; its report comes only after the paste
        call("editAction", EditAction.PASTE)
        settle()
        assertEquals("plonk", text())
        repeat(2) {
            tapUndo()
            assertFalse("the sent message does not come back: ${text()}", "glorp" in text())
        }
    }

    @Test
    fun `undo of a letter typed before the same letter takes back the typed one`() {
        start()
        // One "a" in the field, styled (a link, bold): a tap puts the cursor before it and an "a" is typed.
        openField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, text = "a")
        field.text.setSpan(ForegroundColorSpan(Color.RED), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        field.setSelection(0)
        settle()
        press(DynamicKeyboardView.KeyEvent(text = "a"))
        assertEquals("aa", text())
        tapUndo()
        assertEquals("a", text())
        assertTrue("the styled letter stays", field.text.getSpans(0, 1, ForegroundColorSpan::class.java).isNotEmpty())
    }

    @Test
    fun `undo of a letter typed before the same letter takes back the typed one after a tap elsewhere`() {
        start()
        openField(NO_SUGGESTIONS, text = "a")
        field.text.setSpan(ForegroundColorSpan(Color.RED), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        field.setSelection(0)
        settle()
        press(DynamicKeyboardView.KeyEvent(text = "a"))
        field.setSelection(2) // a tap after both
        settle()
        tapUndo()
        assertEquals("a", text())
        assertTrue("the styled letter stays", field.text.getSpans(0, 1, ForegroundColorSpan::class.java).isNotEmpty())
    }

    @Test
    fun `undo of a letter typed before the same letter takes back the typed one after a tap before the keyboard read the field`() {
        start()
        openField(NO_SUGGESTIONS, text = "a")
        field.text.setSpan(ForegroundColorSpan(Color.RED), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        field.setSelection(0)
        settle()
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "a"))
        report() // the editor reports the key's edit before the tap
        field.setSelection(2) // a tap after both, before the keyboard's read after the key
        settle()
        tapUndo()
        assertEquals("a", text())
        assertTrue("the styled letter stays", field.text.getSpans(0, 1, ForegroundColorSpan::class.java).isNotEmpty())
    }

    @Test
    fun `a word deleted right after the app's Send and text of its own never makes undo bring the message back`() {
        start()
        openField(NO_SUGGESTIONS, text = "glorp")
        field.setText("plonk") // the app sends and puts its own text in; the keyboard has not read it yet
        field.setSelection(5)
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD))
        settle()
        assertEquals("", text())
        repeat(2) {
            tapUndo()
            assertFalse("the sent message does not come back: ${text()}", "glorp" in text())
        }
    }

    @Test
    fun `a digit typed right after a tap before the same digit is the one undo takes back`() {
        start()
        openField(NO_SUGGESTIONS, text = "x1")
        field.text.setSpan(ForegroundColorSpan(Color.RED), 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        // A tap between "x" and "1", reported, and the "1" typed before the keyboard read the field.
        field.setSelection(1)
        report()
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "1"))
        settle()
        assertEquals("x11", text())
        tapUndo()
        assertEquals("x1", text())
        assertTrue("the styled digit stays", field.text.getSpans(1, 2, ForegroundColorSpan::class.java).isNotEmpty())
    }

    @Test
    fun `a digit typed while a tap before the same digit is on its way never makes undo take the one there`() {
        start()
        openField(NO_SUGGESTIONS, text = "x1")
        field.text.setSpan(ForegroundColorSpan(Color.RED), 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        // The tap's report comes only after the key: where the "1" went cannot be told from the text.
        field.setSelection(1)
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "1"))
        service.onUpdateSelection(2, 2, 1, 1, -1, -1) // the tap
        service.onUpdateSelection(1, 1, 2, 2, -1, -1) // the "1" put in after it
        reportedStart = 2
        reportedEnd = 2
        settle()
        assertEquals("x11", text())
        tapUndo()
        val styled = field.text.getSpans(0, field.text.length, ForegroundColorSpan::class.java).single()
        assertEquals("the styled digit stays: ${text()}", "1", field.text.subSequence(field.text.getSpanStart(styled), field.text.getSpanEnd(styled)).toString())
    }

    @Test
    fun `a digit typed while a tap before the same digit is on its way, then a tap at the start, never makes undo take the one there`() {
        start()
        openField(NO_SUGGESTIONS, text = "x1")
        field.text.setSpan(ForegroundColorSpan(Color.RED), 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        field.setSelection(1)
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "1"))
        field.setSelection(0) // a tap at the start before the keyboard reads the field
        service.onUpdateSelection(2, 2, 1, 1, -1, -1) // the first tap
        service.onUpdateSelection(1, 1, 2, 2, -1, -1) // the "1" put in after it
        service.onUpdateSelection(2, 2, 0, 0, -1, -1) // the tap at the start
        reportedStart = 0
        reportedEnd = 0
        settle()
        assertEquals("x11", text())
        tapUndo()
        val styled = field.text.getSpans(0, field.text.length, ForegroundColorSpan::class.java).single()
        assertEquals("the styled digit stays: ${text()}", "1", field.text.subSequence(field.text.getSpanStart(styled), field.text.getSpanEnd(styled)).toString())
    }

    @Test
    fun `a tap where the keyboard's last edit left the cursor, after the field was read elsewhere, is where the next digit goes`() {
        start()
        openField(NO_SUGGESTIONS, text = "111")
        field.text.setSpan(ForegroundColorSpan(Color.RED), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        field.setSelection(1)
        report()
        settle()
        // A "1" typed, the cursor moved to the start, and the field read before the editor reported either.
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "1"))
        field.setSelection(0)
        pause()
        // Then a tap at 2, where the "1" left the cursor: the editor reports only that.
        field.setSelection(2)
        service.onUpdateSelection(1, 1, 2, 2, -1, -1)
        reportedStart = 2
        reportedEnd = 2
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "1"))
        settle()
        assertEquals("11111", text())
        tapUndo()
        assertEquals("1111", text())
        val styled = field.text.getSpans(0, field.text.length, ForegroundColorSpan::class.java).single()
        assertEquals("the styled first digit stays", 0, field.text.getSpanStart(styled))
    }

    @Test
    fun `a tap where the keyboard's last edit left the cursor, after the field was read elsewhere, then a digit and Undo at once`() {
        start()
        openField(NO_SUGGESTIONS, text = "111")
        field.text.setSpan(ForegroundColorSpan(Color.RED), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        field.setSelection(1)
        report()
        settle()
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "1"))
        field.setSelection(0)
        pause()
        field.setSelection(2)
        service.onUpdateSelection(1, 1, 2, 2, -1, -1)
        reportedStart = 2
        reportedEnd = 2
        // The digit, and Undo before the editor reports the digit.
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "1"))
        tapUndo()
        val styled = field.text.getSpans(0, field.text.length, ForegroundColorSpan::class.java).single()
        assertEquals("the styled first digit stays: ${text()}", 0, field.text.getSpanStart(styled))
        assertEquals("1", field.text.subSequence(0, 1).toString())
    }

    @Test
    fun `two digits, the second typed while a tap elsewhere was on its way, are never undone as one`() {
        start()
        openField(NO_SUGGESTIONS, text = "x111y")
        field.text.setSpan(ForegroundColorSpan(Color.RED), 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        field.setSelection(1)
        report()
        settle()
        // "2" after "x", then a tap before "y" and "1" typed before the editor reported anything.
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "2"))
        field.setSelection(5)
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "1"))
        service.onUpdateSelection(1, 1, 2, 2, -1, -1) // the "2"
        service.onUpdateSelection(2, 2, 5, 5, -1, -1) // the tap
        service.onUpdateSelection(5, 5, 6, 6, -1, -1) // the "1"
        reportedStart = 6
        reportedEnd = 6
        settle()
        assertEquals("x21111y", text())
        tapUndo()
        val styled = field.text.getSpans(0, field.text.length, ForegroundColorSpan::class.java).single()
        assertEquals("the styled digit stays: ${text()}", "1", field.text.subSequence(field.text.getSpanStart(styled), field.text.getSpanEnd(styled)).toString())
    }

    @Test
    fun `undo of a correction is void once the app rewrote the word, even when it puts the same text back`() {
        start(corrects = true)
        type("a fsr ")
        assertEquals("a far ", text())
        // The app rewrites the word in place, the cursor where it was.
        field.text.replace(2, 5, "bar")
        tapUndo()
        assertEquals("a bar ", text())
        // And later puts the corrected word back, the cursor where it was: not the correction any more.
        field.text.replace(2, 5, "far")
        tapUndo()
        assertEquals("a far ", text())
    }

    @Test
    fun `undo of a correction of a word typed in two alphabets puts back the word as it was typed`() {
        start(corrects = true)
        // "teh" with a Russian "е": checked as "teh", corrected to "the".
        type("a tеh ")
        assertEquals("a the ", text())
        tapUndo()
        assertEquals("the very letters typed, never the word in one alphabet the field never held", "a tеh", text())
    }

    @Test
    fun `undo of a late correction of a word typed in two alphabets puts back the word as it was typed`() {
        start(corrects = true)
        val correctors = field("correctors") as CorrectorRepository
        val loaded = CorrectorRepository::class.java.getDeclaredField("loadedLang").apply { isAccessible = true }
        // The dictionary is still loading: "tеh" with a Russian "е" goes in as Latin "teh".
        loaded.set(correctors, null)
        type("a tеh ")
        assertEquals("a teh ", text())
        loaded.set(correctors, "en")
        correctors.onLoaded("en", correctors.get("en"), 0L)
        settle()
        assertEquals("corrected once the dictionary came", "a the ", text())
        tapUndo()
        assertEquals("the very letters typed, the Russian \"е\" with them", "a tеh", text())
    }

    @Test
    fun `undo of a late correction of a word before the last puts back the words as they were typed`() {
        start(corrects = true)
        val correctors = field("correctors") as CorrectorRepository
        val loaded = CorrectorRepository::class.java.getDeclaredField("loadedLang").apply { isAccessible = true }
        // The dictionary is still loading: "tеh" with a Russian "е" goes in as Latin "teh", then "cat".
        loaded.set(correctors, null)
        type("tеh cat ")
        assertEquals("teh cat ", text())
        loaded.set(correctors, "en")
        correctors.onLoaded("en", correctors.get("en"), 0L)
        settle()
        assertEquals("corrected once the dictionary came; \"cat\" stays", "the cat ", text())
        tapUndo()
        assertEquals("the very letters typed, the Russian \"е\" with them", "tеh cat", text())
    }

    @Test
    fun `redo puts nothing back once the app wrote and emptied the field, even before the keyboard read it`() {
        start()
        type("мa")
        tapUndo()
        assertEquals("", text())
        // The app writes a draft of its own and empties the field again; each report comes, no read between.
        field.setText("bת1")
        field.setSelection(3)
        report()
        field.setText("")
        report()
        tapRedo()
        assertEquals("the history started again with the app's text, so nothing is put back", "", text())
    }

    @Test
    fun `redo puts nothing back once the app wrote and emptied the field after a cursor key`() {
        start()
        type("плом")
        tapUndo()
        assertEquals("", text())
        // A cursor key: what the editor did with it is not known, though it wrote nothing.
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.CURSOR_RIGHT))
        // Before the keyboard reads the field, the app puts its draft back, the cursor after it, then sends it.
        field.setText("dרaft")
        field.setSelection(5)
        report()
        field.setText("")
        report()
        tapRedo()
        assertEquals("the app changed the field, so nothing is put back", "", text())
    }

    @Test
    fun `a second undo after the undo of a correction takes back the typed word, never the styled one after it`() {
        start(corrects = true)
        openField(InputType.TYPE_CLASS_TEXT, text = "a fsr")
        val styled = ForegroundColorSpan(Color.RED)
        field.text.setSpan(styled, 2, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        field.setSelection(2)
        settle()
        type("fsr ")
        assertEquals("a far fsr", text())
        tapUndo()
        assertEquals("a fsrfsr", text())
        tapUndo()
        assertEquals("a fsr", text())
        assertEquals("the styled \"fsr\" stays", 2 to 5, field.text.getSpanStart(styled) to field.text.getSpanEnd(styled))
    }

    @Test
    fun `typing after the app's composing text ended while the text was not known keeps undo`() {
        start()
        openField(NO_SUGGESTIONS, text = "plimbo", editor = { ComposingIgnoringEditor(it) })
        markComposingAndReport(0, 6)
        // A cursor key; the editor ends the app's composing text as the cursor goes, reported before any read.
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.CURSOR_LEFT))
        field.onCreateInputConnection(EditorInfo()).finishComposingText()
        field.setSelection(5)
        report()
        pause()
        type("zq")
        assertEquals("plimbzqo", text())
        assertTrue("the keyboard's letters are known its own", undoButton().isEnabled)
        tapUndo()
        assertEquals("plimbo", text())
    }

    @Test
    fun `redo puts nothing back once the app wrote its draft as composing text, the cursor where it was`() {
        start()
        type("zemo")
        tapUndo()
        assertEquals("", text())
        // The app puts its draft back as composing text with the cursor at its start: only the composing
        // text is reported changed. Then it sends the draft.
        field.setText("zemo")
        field.setSelection(0)
        field.onCreateInputConnection(EditorInfo()).setComposingRegion(0, 4)
        service.onUpdateSelection(0, 0, 0, 0, 0, 4)
        field.setText("")
        service.onUpdateSelection(0, 0, 0, 0, -1, -1)
        tapRedo()
        assertEquals("the app changed the field, so nothing is put back", "", text())
    }

    @Test
    fun `cut with nothing selected never makes undo put back what the app took just before`() {
        start()
        // A field the keyboard types in has the focus; an EditText without it would cut all its text.
        field.isFocusableInTouchMode = true
        assertTrue(field.requestFocus())
        type("plim")
        // The app shortens the draft; its report comes only after Cut, which then cuts nothing.
        field.text.delete(3, 4)
        call("editAction", EditAction.CUT)
        settle()
        assertEquals("pli", text())
        tapUndo()
        assertEquals("the app's \"m\" is not the keyboard's to put back", "pli", text())
    }

    @Test
    fun `typing after the editor ended the app's composing text and moved the cursor in one batch keeps undo`() {
        start()
        openField(NO_SUGGESTIONS, text = "plimbo", editor = { ComposingIgnoringEditor(it) })
        markComposingAndReport(0, 6)
        // The editor ends the app's composing text and moves the cursor at once: one report.
        field.onCreateInputConnection(EditorInfo()).finishComposingText()
        field.setSelection(3)
        settle()
        type("zq")
        assertEquals("plizqmbo", text())
        assertTrue("the keyboard's letters are known its own", undoButton().isEnabled)
        tapUndo()
        assertEquals("plimbo", text())
    }

    @Test
    fun `a digit typed right after a tap inside a word goes where the tap went, and undo takes it back there`() {
        start()
        openField(NO_SUGGESTIONS, text = "глорп")
        field.setSelection(2)
        report()
        call("timedKey", DynamicKeyboardView.KeyEvent(text = "7"))
        settle()
        assertEquals("гл7орп", text())
        assertTrue("the history is kept", undoButton().isEnabled)
        tapUndo()
        assertEquals("глорп", text())
        assertEquals(2, Selection.getSelectionStart(field.text))
    }

    @Test
    fun `a word deleted before a selected letter the same as it comes back where it was, the selection on the styled one`() {
        start()
        openField(NO_SUGGESTIONS, text = "aa")
        field.text.setSpan(ForegroundColorSpan(Color.RED), 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        field.setSelection(1, 2)
        settle()
        // The editor takes the text before the selection: the first "a", the styled one kept selected.
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE_WORD))
        assertEquals("a", text())
        tapUndo()
        assertEquals("aa", text())
        val styled = field.text.getSpans(0, field.text.length, ForegroundColorSpan::class.java).single()
        assertEquals("the styled one is still the second", 1, field.text.getSpanStart(styled))
        assertEquals("and selected", 1 to 2, Selection.getSelectionStart(field.text) to Selection.getSelectionEnd(field.text))
    }

    @Test
    fun `a Delete key event, then the app's Send and text of its own, does not bring the message back`() {
        start()
        openField(NO_SUGGESTIONS, editor = { KeyEventEditor(it) })
        type("glorp snibbet!")
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        field.setText("plonk") // the app sends and puts its own text in before the keyboard reads the field
        field.setSelection(5)
        settle()
        repeat(3) {
            tapUndo()
            assertFalse("the sent message does not come back: ${text()}", "glorp" in text())
        }
    }

    @Test
    fun `the panel's Delete after the app put its draft in place of the message never brings the message back`() {
        start()
        openField(NO_SUGGESTIONS, text = "зуб", editor = { KeyEventEditor(it) })
        // The app sends "зуб" and puts its draft "зуX" in its place at once, the cursor where it was: no
        // report tells the keyboard.
        field.text.replace(2, 3, "X")
        call("editAction", EditAction.BACKSPACE)
        settle()
        assertEquals("зу", text())
        tapUndo()
        assertFalse("the sent \"б\" does not come back: ${text()}", "б" in text())
        assertEquals("the draft's \"X\" the keyboard took is put back", "зуX", text())
    }

    @Test
    fun `Delete key events in a row never bring back a message the app sent between them`() {
        start()
        openField(NO_SUGGESTIONS, text = "глорп", editor = { KeyEventEditor(it) })
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        assertEquals("глор", text())
        // The app sends "глор" and puts its draft "глоX" in its place before the keyboard reads the field.
        field.text.replace(3, 4, "X")
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        settle()
        assertEquals("гло", text())
        tapUndo()
        assertFalse("the sent \"р\" does not come back: ${text()}", "р" in text())
        assertEquals("the draft's \"X\" the keyboard took is put back", "глоX", text())
    }

    @Test
    fun `Delete key events in a row never bring back a message the app sent and replaced with a longer draft`() {
        start()
        openField(NO_SUGGESTIONS, text = "глорпс", editor = { KeyEventEditor(it) })
        // Each Delete reported, and none read after it.
        repeat(3) {
            call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
            report()
        }
        assertEquals("гло", text())
        // The app sends "гло" and puts its draft "глорп" in its place, the cursor after it, before any read.
        field.setText("глорп")
        field.setSelection(5)
        report()
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        settle()
        assertEquals("глор", text())
        tapUndo()
        assertFalse("the deleted \"с\" of the sent message does not come back: ${text()}", "с" in text())
        assertEquals("the draft's \"п\" the keyboard took is put back", "глорп", text())
    }

    @Test
    fun `Delete key events, the app's Send and a draft as long as the text before the last Delete never bring the message back`() {
        start()
        openField(NO_SUGGESTIONS, text = "глорпс", editor = { KeyEventEditor(it) })
        // Two Deletes, each reported, none read after it.
        repeat(2) {
            call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
            report()
        }
        assertEquals("глор", text())
        // The app sends "глор" and puts its draft "глорп" in, the cursor after it: reported, not read.
        field.setText("глорп")
        field.setSelection(5)
        report()
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        settle()
        assertEquals("глор", text())
        tapUndo()
        assertFalse("the deleted \"с\" of the sent message does not come back: ${text()}", "с" in text())
        assertEquals("the draft's \"п\" the keyboard took is put back", "глорп", text())
    }

    @Test
    fun `undo never erases a draft the app put back as composing text of its own where the keyboard's was`() {
        start(corrects = true)
        type("хи")
        assertEquals("the keyboard's composing text", 0 to 2, BaseInputConnection.getComposingSpanStart(field.text) to BaseInputConnection.getComposingSpanEnd(field.text))
        // The app sends "хи" and puts its draft "хи" back, its own composing text over "и", the cursor where
        // it was; then it ends that composing text.
        field.setText("хи")
        field.setSelection(2)
        val connection = field.onCreateInputConnection(EditorInfo())
        connection.setComposingRegion(1, 2)
        service.onUpdateSelection(2, 2, 2, 2, 1, 2)
        connection.finishComposingText()
        service.onUpdateSelection(2, 2, 2, 2, -1, -1)
        tapUndo()
        assertEquals("the app's draft is not the keyboard's to take back", "хи", text())
    }

    @Test
    fun `Delete key events letter by letter are an undo step`() {
        start()
        openField(NO_SUGGESTIONS, text = "glorp snibbet", editor = { KeyEventEditor(it) })
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        assertEquals("glorp snibb", text())
        tapUndo()
        assertEquals("glorp snibbet", text())
    }

    @Test
    fun `undo writes nothing over the app's composing text after a Select All that changed nothing`() {
        start()
        openField(NO_SUGGESTIONS, text = "plimbo", editor = { ComposingIgnoringEditor(it) })
        press(DynamicKeyboardView.KeyEvent(text = "🦄"))
        field.selectAll()
        settle()
        markComposingAndReport(0, 6)
        call("editAction", EditAction.SELECT_ALL) // all of it is selected already: no report comes
        idle()
        tapUndo()
        assertEquals("plimbo🦄", text())
    }

    @Test
    fun `the text a paste puts in is known only for plain text of a size the history keeps`() {
        assertEquals("plonk", pastedText(ClipData.newPlainText("", "plonk")))
        val two = ClipData.newPlainText("", "plonk").apply { addItem(ClipData.Item("зиб")) }
        assertEquals("plonk\nзиб", pastedText(two))
        // A file is never read here: it may be big, and the editor may take it as an attachment.
        assertNull(pastedText(ClipData.newRawUri("", Uri.parse("content://org.example.files/big.txt"))))
        assertNull(pastedText(ClipData.newPlainText("", "z".repeat(EditHistory.MAX_CHARS + 1))))
        assertNull(pastedText(null))
    }

    @Test
    fun `the text a rich paste puts in is not known`() {
        // A link: its plain text is only its label, so Redo would put the label back without the link.
        assertNull(pastedText(ClipData.newHtmlText("", "Open invoice", "<a href=\"https://example.org/i/7\">Open invoice</a>")))
        val styled = SpannableString("глорп").apply { setSpan(URLSpan("https://example.org"), 0, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        assertNull(pastedText(ClipData("", arrayOf("text/plain"), ClipData.Item(styled))))
        assertEquals("plonk", pastedText(ClipData.newPlainText("", SpannableString("plonk"))))
    }

    @Test
    fun `undo of a correction is greyed out in an editor that does not give its whole text`() {
        start(corrects = true)
        openField(InputType.TYPE_CLASS_TEXT, editor = { ExtractRefusingEditor(it) })
        type("a fsr ")
        assertEquals("a far ", text())
        assertFalse("an Undo that cannot check the field does nothing, so it is greyed out", undoButton().isEnabled)
    }

    @Test
    fun `the word offered for a mark hit instead of a letter is put in by a tap, and undo brings the typed one back`() {
        start("he", corrects = true)
        type("של״")
        val strip = SuggestionStripView::class.java.getDeclaredField("lastItems").apply { isAccessible = true }
        fun items() = (strip.get(keyboard.strip) as List<*>).map { it as SuggestionStripView.Item }
        // "שלך" is there as a completion of "של" too: a tap before the strip answers for the mark as well is ignored (#1216).
        idleUntilStripAnswers()
        assertTrue("the offer: ${items()}", items().any { it.text == "שלך" })
        assertTrue("Space takes none of them: ${items()}", items().none { it.highlighted })
        val slots = (keyboard.strip as ViewGroup).let { s -> (0 until s.childCount).map(s::getChildAt) }.filterIsInstance<TextView>().take(3)
        tap(slots.single { it.text.toString() == "שלך" })
        assertEquals("שלך ", text())
        tapUndo()
        assertEquals("no space is left behind", "של״", text())
    }

    /**
     * Waits until the strip's words are the answer for the word now before the cursor: the keyboard ignores a tap on an
     * older word's strip, and an older strip may show the wanted word already.
     */
    private fun idleUntilStripAnswers() {
        val word = text().take(field.selectionStart).substringAfterLast(' ')
        idleUntil("the strip's answer for \"$word\"") { field("suggestionsWord") == word }
    }

    /** "ך-" for "ל-" on the Hebrew page, hit in the middle of its key, then [word] on the English page (#1168). */
    private fun typeBehindPrefix(word: String, before: String = "") {
        type(before)
        for (c in "ך-") press(DynamicKeyboardView.KeyEvent(text = c.toString(), touch = Touch(0f, 0f)))
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.LANG_PREV))
        idleUntil("the English dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
        type(word)
    }

    private fun toHebrew() = press(DynamicKeyboardView.KeyEvent(special = SpecialKey.LANG_NEXT))

    @Test
    fun `a prefix put right is put right again in the next message (#1191)`() {
        start("he", corrects = true)
        typeBehindPrefix("update ", before = "זה ")
        assertEquals("זה ל-update ", text())
        // The app's own Send button empties the same field.
        field.setText("")
        settle()
        toHebrew()
        typeBehindPrefix("update ", before = "זה ")
        assertEquals("זה ל-update ", text())
    }

    @Test
    fun `a prefix typed again after the user emptied the field by hand stays (#1191)`() {
        start("he", corrects = true)
        openField(InputType.TYPE_CLASS_TEXT, editor = { KeyEventEditor(it) })
        typeBehindPrefix("update ", before = "זה ")
        assertEquals("זה ל-update ", text())
        repeat(20) { if (text().isNotEmpty()) press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) }
        assertEquals("", text())
        toHebrew()
        typeBehindPrefix("update ", before = "זה ")
        assertEquals("זה ך-update ", text())
    }

    @Test
    fun `a slip whose word was deleted does not change the prefix of another line (#1191)`() {
        start("he", corrects = true)
        openField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, "שלום ך-\nזה ")
        settle()
        typeBehindPrefix("u")
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        assertEquals("שלום ך-\nזה ך-", text())
        field.setSelection("שלום ך-".length)
        settle()
        type("update ")
        assertEquals("שלום ך-update \nזה ך-", text())
    }

    // ------------------------------------------------------------------ helpers

    /** The debug events logged while [action] runs. */
    // #517 uses the same real editor, history, dictionary and selection reports as the taps above.
    private fun menuRows(): List<TextView> {
        assertTrue(undoButton().performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        idle()
        val popup = shadowOf(keyboard.window.application).latestPopupWindow!!
        return descendants(popup.contentView).filterIsInstance<TextView>().toList().also { rows ->
            assertTrue(rows.all { it.text == it.contentDescription && it.compoundDrawablesRelative[0] != null })
        }
    }

    private fun choose(label: String) {
        menuRows().single { it.text == label }.performClick()
        settle()
    }

    @Test
    fun menuSettingReloadsOnFieldStart() {
        val prefs = TypingPrefs(ApplicationProvider.getApplicationContext())
        assertFalse(prefs.separateRedo)
        start(separate = false)
        val bar = keyboard.toolbar
        fun last() = bar.getChildAt(bar.childCount - 1)
        assertEquals(undoButton(), last())
        prefs.separateRedo = true
        openField(InputType.TYPE_CLASS_TEXT)
        assertEquals(redoButton(), last())
        prefs.separateRedo = false
        openField(InputType.TYPE_CLASS_TEXT)
        assertEquals(undoButton(), last())
    }

    @Test
    fun menuSelectionAndHistory() {
        start(separate = false)
        openField(InputType.TYPE_CLASS_TEXT, "a е́хал!")
        field.setSelection(4)
        settle()
        choose("Select word")
        assertEquals("е́хал", selected())
        choose("Case")
        assertEquals("Е́хал", selected())
        choose("Case")
        assertEquals("Е́ХАЛ", selected())
        tapUndo()
        assertEquals("a Е́хал!", text())
        val rows = menuRows()
        assertEquals("Redo", rows.first().text)
        rows.first().performClick()
        settle()
        assertEquals("a Е́ХАЛ!", text())
        choose("Select all")
        assertEquals(text(), selected())
    }

    @Test
    fun menuCaseKeepsTheCursorInsideTheWord() {
        start(separate = false)
        openField(InputType.TYPE_CLASS_TEXT, "say hello now")
        field.setSelection(6)
        settle()
        choose("Case")
        assertEquals("say Hello now", text())
        assertEquals(6, field.selectionStart)
        assertEquals(6, field.selectionEnd)
    }

    @Test
    fun menuLeavesRedoToTheSeparateButton() {
        start(separate = true)
        type("one two ")
        tapUndo()
        assertEquals("one ", text())
        assertTrue(redoButton().isEnabled)
        val rows = menuRows().map { it.text.toString() }
        assertTrue("the menu still opens with text in the field", rows.isNotEmpty())
        assertFalse(rows.contains("Redo"))
    }

    @Test
    fun menuClipboardAndCase() {
        start(separate = false)
        clip("word")
        assertEquals(listOf("Paste"), menuRows().map { it.text })
        keyboard.toolbar.dismissMenu()
        choose("Paste")
        assertEquals("word", text())
        choose("Case")
        assertEquals("Word", text())
        tapUndo()
        assertEquals("word", text())
        choose("Select all")
        clip("another")
        choose("Copy")
        val clipboard = service.getSystemService(ClipboardManager::class.java)
        assertEquals("word", clipboard.primaryClip!!.getItemAt(0).text.toString())
        choose("Select all")
        choose("Cut")
        assertEquals("", text())
        tapUndo()
        assertEquals("word", text())
        choose("Select all")
        clip("other")
        choose("Paste")
        assertEquals("other", text())
        tapUndo()
        assertEquals("word", text())
    }

    @Test
    fun menuOpensPanelsOnSelection() {
        start(separate = false)
        openField(InputType.TYPE_CLASS_TEXT, "two words")
        field.setSelection(4, 9)
        settle()
        choose("Translate")
        assertEquals(true, field("translateOpen"))
        assertTrue(descendants(keyboard.keysContainer).filterIsInstance<TextView>().any { it.text.toString() == "words" })
        assertEquals("words", selected())
        choose("Rewrite")
        assertEquals(true, field("styleOpen"))
        assertEquals(false, field("translateOpen"))
        assertTrue(descendants(keyboard.keysContainer).filterIsInstance<TextView>().any { it.text.toString() == "words" })
        assertEquals("words", selected())
    }

    @Test
    fun menuLearnsWhenRestoredWordIsKept() {
        start(corrects = true, separate = false)
        type("a fsr ")
        choose("Undo the fix  far → fsr")
        val learner = field("learner") as FinalEditLearner
        assertFalse(learner.rejectedHere("fsr", "far"))
        type(" ")
        assertEquals("a fsr ", text())
        assertTrue(learner.rejectedHere("fsr", "far"))
    }

    @Test
    fun aWordUndoneDeletedAndTypedAgainStays() {
        start(corrects = true, separate = false)
        type("a fsr ")
        assertEquals("a far ", text())
        choose("Undo the fix  far → fsr")
        repeat(3) { press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) }
        assertEquals("a ", text())
        type("fsr ")
        assertEquals("a fsr ", text())
    }

    @Test
    fun menuFixAndRedo() {
        start(corrects = true, separate = false)
        type("a fsr ")
        assertEquals("a far ", text())
        val debug = com.github.dm17ryk.smartaikeyboard.Distribution.DEBUG_MODE
        if (debug) DebugLog.setEnabled(service, true)
        try {
            val events = eventsDuring { choose("Undo the fix  far → fsr") }
            assertEquals("a fsr", text())
            if (debug) {
                val event = events.single { it.getString("e") == "undo_menu" }
                assertEquals("undo_fix", event.getString("item"))
                assertEquals(setOf("e", "t", "item"), event.keys().asSequence().toSet())
                assertFalse(events.any { "far" in it.toString() || "fsr" in it.toString() })
                assertTrue(DumpScrubber.event(event.toString())!!.contains("undo_fix"))
            }
        } finally {
            if (debug) DebugLog.setEnabled(service, false)
        }
        choose("Redo")
        assertEquals("a far ", text())
    }

    @Test
    fun menuDoesNotActOnChangedTextAndBackDismisses() {
        start(separate = false)
        openField(InputType.TYPE_CLASS_TEXT, "first")
        val rows = menuRows()
        field.setText("another")
        rows.single { it.text == "Case" }.performClick()
        settle()
        assertEquals("another", text())
        menuRows()
        val back = KeyEvent.KEYCODE_BACK
        assertTrue(service.onKeyDown(back, KeyEvent(KeyEvent.ACTION_DOWN, back)))
        assertTrue(service.onKeyUp(back, KeyEvent(KeyEvent.ACTION_UP, back)))
        assertFalse(keyboard.toolbar.menuShowing)
        assertEquals("another", text())
    }

    private fun eventsDuring(action: () -> Unit): List<JSONObject> {
        val before = DebugLog.recentEvents().toSet()
        action()
        return DebugLog.recentEvents().filter { it !in before }.map(::JSONObject)
    }

    private fun text() = field.text.toString()

    /** The text selected in the field. */
    private fun selected() = text().substring(field.selectionStart, field.selectionEnd)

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
        pause()
    }

    /** The keyboard's pause, its read of the field included, with no report from the editor. */
    private fun pause() {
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

    /** An editor that takes no deleteSurroundingText from the keyboard, but takes commitText. */
    private class DeleteIgnoringEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean = true
    }

    /** An editor that takes no setSelection from the keyboard. */
    private class SelectionRefusingEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun setSelection(start: Int, end: Int): Boolean = false
    }

    /** An editor whose composing text stays composing when the keyboard asks it to finish it. */
    private class ComposingKeepingEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun finishComposingText(): Boolean = true
    }

    /**
     * An editor that ignores finishComposingText and setComposingRegion yet says yes to both: an editor
     * in another app answers through a connection that returns true once a call is sent.
     */
    private class ComposingIgnoringEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun finishComposingText(): Boolean = true
        override fun setComposingRegion(start: Int, end: Int): Boolean = true
    }

    /** The editor makes [start] to [end] its composing text by itself and reports it. */
    private fun markComposingAndReport(start: Int, end: Int) {
        field.onCreateInputConnection(EditorInfo()).setComposingRegion(start, end)
        service.onUpdateSelection(reportedStart, reportedEnd, reportedStart, reportedEnd, start, end)
        idle()
    }

    /** [text] on the clipboard. */
    private fun clip(text: String) {
        service.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))
        idle()
    }

    /** An editor that gives the text around the cursor but not its whole text (getExtractedText). */
    private class ExtractRefusingEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? = null
    }

    /**
     * An editor that handles Delete key events as an app's editor does (the test's EditText takes none):
     * the selection goes, or else the character (UTF-16 unit) before the cursor.
     */
    private class KeyEventEditor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_DEL && event.action == KeyEvent.ACTION_DOWN) {
                if (super.getSelectedText(0).isNullOrEmpty()) super.deleteSurroundingText(1, 0) else super.commitText("", 1)
            }
            return true
        }
    }

    /** A chat app's editor that sends the message on an Enter key event: [send] clears the field. */
    private class EnterSendingEditor(target: InputConnection, private val send: () -> Unit) : InputConnectionWrapper(target, false) {
        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN) send()
            return true
        }
    }

    private companion object {
        val NO_SUGGESTIONS = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        /** Longer than the keyboard waits after a change before it reads the field. */
        const val PAUSE_MS = 400L
    }
}
