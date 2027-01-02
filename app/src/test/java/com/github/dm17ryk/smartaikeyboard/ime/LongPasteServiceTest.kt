package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.SurroundingText
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * A very long paste (#1130): the app is busy putting the text in, so any read right after it holds the
 * keyboard until it has. None is made until the app reports the paste, or a moment later; Undo, the
 * correction and the suggestions right after stay as they were.
 */
@RunWith(RobolectricTestRunner::class)
class LongPasteServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var field: EditText
    private lateinit var service: LlmKeyboardService

    /** Each read of the editor, with how many characters it asked for (0: the editor chooses). */
    private val reads = mutableListOf<Pair<String, Int>>()

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val editor = Editor(field.onCreateInputConnection(EditorInfo())!!)
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", editor)
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the English dictionary") { (member("correctors") as CorrectorRepository).get("en") != null }
        idle()
        report()
        pause()
    }

    @After
    fun tearDown() = keyboard.close()

    /** [length] characters that end a sentence. */
    private fun long(length: Int) = "Some words to paste. ".repeat(length / 21 + 1).takeLast(length - 1).trimStart() + " "

    @Test
    fun `a paste of 20,000 characters reads nothing until the app reports it`() {
        val text = long(20_000)
        reads.clear()
        paste(text)
        assertEquals("reads before the app answered", emptyList<Pair<String, Int>>(), reads)
        assertEquals(text, field.text.toString())
        report()
        assertTrue("the field is read once the app has answered", reads.isNotEmpty())
    }

    @Test
    fun `the chip's paste of a long copy reads nothing either`() {
        reads.clear()
        call("pasteToolbarText", long(20_000), true)
        idle()
        assertEquals(emptyList<Pair<String, Int>>(), reads)
    }

    @Test
    fun `the toolbar's Undo takes back a long paste that is the first edit, before the app reports it`() {
        pause()
        paste(long(5_000))
        val undo = descendants(keyboard.toolbar).single { it.contentDescription == service.getString(R.string.toolbar_undo_desc) }
        // A finger's time: a tap sooner was meant for the microphone that stood there (#1281).
        ShadowSystemClock.advanceBy(Duration.ofMillis(300))
        undo.performClick()
        idle()
        report()
        assertEquals("", field.text.toString())
    }

    @Test
    fun `an app that reports nothing is read a moment later`() {
        reads.clear()
        paste(long(20_000))
        pause()
        assertTrue(reads.isNotEmpty())
    }

    @Test
    fun `a short paste is read as before`() {
        reads.clear()
        paste("kettle ")
        assertTrue(reads.isNotEmpty())
    }

    @Test
    fun `Undo takes a long paste back`() = undoPaste(reported = true)

    @Test
    fun `Undo at once, before the app reports the paste, takes it back`() = undoPaste(reported = false)

    private fun undoPaste(reported: Boolean) {
        type("Hello ")
        val before = field.text.toString()
        paste(long(5_000))
        if (reported) {
            report()
            pause()
        }
        call("undoTap")
        idle()
        report()
        assertEquals(before, field.text.toString())
    }

    @Test
    fun `a word typed at once after a long paste gets its capital and its correction`() {
        val text = long(20_000)
        paste(text)
        type("teh ")
        assertEquals(text + "The ", field.text.toString())
    }

    @Test
    fun `a word typed after the report of a long paste gets its correction`() {
        val text = long(20_000)
        paste(text)
        report()
        pause()
        type("teh ")
        assertEquals(text + "The ", field.text.toString())
    }

    @Test
    fun `the suggestions of the word before a long paste go with it, and new words get theirs`() {
        type("Hel")
        idleUntil("suggestions for the word") { member("suggestionsWord") == "Hel" }
        paste(long(20_000))
        assertNotEquals("Hel", member("suggestionsWord"))
        report()
        type("wor")
        idleUntil("suggestions for the new word") { member("suggestionsWord") == "wor" || member("suggestionsWord") == "Wor" }
    }

    // ------------------------------------------------------------------ helpers

    private fun paste(text: String) {
        call("pasteFromHistory", ClipItem(text, 0L))
        idle()
    }

    private fun type(typed: String) {
        for (c in typed) {
            val event = if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else {
                DynamicKeyboardView.KeyEvent(text = if (shifted()) c.uppercase() else c.toString())
            }
            call("timedKey", event)
            idle()
            report()
        }
    }

    /** Whether Shift is on, so the next letter is a capital, as the keys would send it. */
    private fun shifted(): Boolean =
        DynamicKeyboardView::class.java.getDeclaredMethod("isShiftActive").apply { isAccessible = true }.invoke(member("dyn")) as Boolean

    private fun report() {
        val start = Selection.getSelectionStart(field.text)
        val end = Selection.getSelectionEnd(field.text)
        service.onUpdateSelection(start, end, start, end,
            android.view.inputmethod.BaseInputConnection.getComposingSpanStart(field.text),
            android.view.inputmethod.BaseInputConnection.getComposingSpanEnd(field.text))
        idle()
    }

    private fun pause() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
    }

    private fun member(name: String): Any? {
        val found = LlmKeyboardService::class.java.declaredFields.firstOrNull { it.name == name }
        if (found != null) return found.apply { isAccessible = true }.get(service)
        // A lazy property keeps its delegate only.
        val lazy = LlmKeyboardService::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }.get(service)
        return (lazy as Lazy<*>).value
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun call(name: String, vararg args: Any) {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        method.invoke(service, *args)
    }

    private inner class Editor(target: InputConnection) : InputConnectionWrapper(target, true) {
        // What is read before the text goes in finds the app idle: only the reads after it wait for the paste.
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            reads.clear()
            return super.commitText(text, newCursorPosition)
        }

        private fun <T> read(name: String, size: Int, answer: () -> T): T {
            reads.add(name to size)
            return answer()
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = read("before", n) { super.getTextBeforeCursor(n, flags) }
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = read("after", n) { super.getTextAfterCursor(n, flags) }
        override fun getSelectedText(flags: Int): CharSequence? = read("selected", 0) { super.getSelectedText(flags) }
        override fun getCursorCapsMode(reqModes: Int): Int = read("caps", 0) { super.getCursorCapsMode(reqModes) }
        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? =
            read("extracted", request?.hintMaxChars ?: 0) { super.getExtractedText(request, flags) }
        override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText? =
            read("surrounding", beforeLength + afterLength) { super.getSurroundingText(beforeLength, afterLength, flags) }
    }
}
