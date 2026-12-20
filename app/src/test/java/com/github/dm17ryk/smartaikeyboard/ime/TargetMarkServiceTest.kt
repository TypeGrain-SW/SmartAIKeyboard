package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import java.time.Duration
import java.util.concurrent.ExecutorService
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
 * The word a strip offer would replace is underlined in the message while the offer is on the strip
 * (#564): marked as the editor's composing text. The mark goes before any key edits the field, so the
 * next letter never takes the marked word's place, and it goes with the offer: a cursor move, a pick,
 * the strip moving on, the keyboard hidden. A real EditText through its own InputConnection; the
 * editor reports every change of the selection or the composing text, as Android's does.
 */
@RunWith(RobolectricTestRunner::class)
class TargetMarkServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private lateinit var info: EditorInfo
    private var reported = listOf(0, 0, -1, -1)

    @Before
    fun setUp() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEND
            packageName = "org.example.chat"
        }
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the English dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
        settle()
    }

    @After
    fun tearDown() = keyboard.close()

    // ------------------------------------------------------------------ the sentence re-check (#495)

    @Test
    fun `the re-check offer underlines the word it would replace`() {
        offerFix("we had a dog. ", "had", "has")
        assertTrue("the offer is on the strip: ${shown()}", "↺ has" in shown())
        assertEquals("had", marked())
        assertEquals("the text stays as it is", "we had a dog. ", text())
    }

    @Test
    fun `the next letter ends the underline and never takes the marked word's place`() {
        offerFix("we had a dog. ", "had", "has")
        type("T")
        assertEquals("we had a dog. T", text())
        assertFalse("the earlier word is no longer marked", markedAt(3, 6))
        type("hen")
        assertEquals("we had a dog. Then", text())
        assertEquals("the word being typed is the composing text", "Then", marked())
    }

    @Test
    fun `Space and punctuation never take the marked word's place either`() {
        offerFix("we had a dog. ", "had", "has")
        type(",")
        assertFalse(markedAt(3, 6))
        assertTrue("had" in text())
        offerFix(text(), "had", "has")
        type(" ")
        assertFalse(markedAt(3, 6))
        assertTrue(text().startsWith("we had a dog."))
    }

    @Test
    fun `Delete ends the underline before its key event goes to the editor`() {
        offerFix("we had a dog. ", "had", "has")
        var markedAtDelete: String? = "not sent"
        val editor = field.onCreateInputConnection(EditorInfo())
        serviceField("mStartedInputConnection", object : android.view.inputmethod.InputConnectionWrapper(editor, false) {
            override fun sendKeyEvent(event: android.view.KeyEvent?): Boolean {
                if (event?.action == android.view.KeyEvent.ACTION_DOWN) markedAtDelete = marked()
                return super.sendKeyEvent(event)
            }
        })
        key(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        assertNull("the editor takes Delete with no composing text to keep out of it", markedAtDelete)
        assertTrue("the marked word stays: ${text()}", text().startsWith("we had a dog."))
        assertFalse(markedAt(3, 6))
    }

    @Test
    fun `a key that types nothing ends the underline too`() {
        offerFix("we had a dog. ", "had", "has")
        key(DynamicKeyboardView.KeyEvent(special = SpecialKey.MODE_NUM))
        assertNull(marked())
        assertEquals("we had a dog. ", text())
    }

    @Test
    fun `a cursor move ends the underline and the offer`() {
        offerFix("we had a dog. ", "had", "has")
        field.setSelection(1)
        settle()
        assertFalse(markedAt(3, 6))
        assertFalse("the offer left the strip: ${shown()}", "↺ has" in shown())
        assertEquals("we had a dog. ", text())
    }

    @Test
    fun `accepting the offer changes the word, with no underline left`() {
        offerFix("we had a dog. ", "had", "has")
        pick("↺ has")
        assertEquals("we has a dog. ", text())
        assertNull(marked())
    }

    @Test
    fun `the strip moving on ends the underline`() {
        offerFix("we had a dog. ", "had", "has")
        call("showSuggestions", "")
        settle()
        assertNull(marked())
        assertEquals("we had a dog. ", text())
    }

    @Test
    fun `hiding the keyboard ends the underline`() {
        offerFix("we had a dog. ", "had", "has")
        service.onWindowHidden()
        settle()
        assertNull(marked())
        assertEquals("we had a dog. ", text())
    }

    @Test
    fun `leaving the field ends the underline`() {
        offerFix("we had a dog. ", "had", "has")
        service.onFinishInputView(true)
        service.onFinishInput()
        idle()
        assertNull(marked())
        assertEquals("we had a dog. ", text())
    }

    @Test
    fun `a restart of the field ends the underline`() {
        offerFix("we had a dog. ", "had", "has")
        service.onStartInput(info, true)
        idle()
        assertNull(marked())
        type("T")
        assertEquals("we had a dog. T", text())
    }

    @Test
    fun `an offer for text no longer before the cursor marks nothing`() {
        appSets("we had a dog. ")
        // Worked out for other text: the app changed the field since.
        render(listOf("It"), recheckEdit("has", "we hid a dog. ", 3..5))
        assertTrue("↺ has" in shown())
        assertNull(marked())
    }

    // ------------------------------------------------------------------ the word being typed

    @Test
    fun `the word being typed keeps its own underline while a correction for it is pending`() {
        type("we hsd")
        assertTrue("a correction is offered: ${shown()}", "had" in shown())
        assertEquals("hsd", marked())
    }

    // ------------------------------------------------------------------ the word at the cursor (#385)

    @Test
    fun `candidates for the word at the cursor underline that word`() {
        appSets("the quick bronw fox ")
        tapAt(12)
        assertTrue("brown" in shown())
        assertEquals("bronw", marked())
    }

    @Test
    fun `a tap elsewhere moves the underline with the candidates`() {
        appSets("the quick bronw fox ")
        tapAt(12)
        tapAt(20)
        assertNull(marked())
    }

    @Test
    fun `picking a candidate for the word at the cursor leaves no underline`() {
        appSets("the quick bronw fox ")
        tapAt(12)
        pick("brown")
        assertEquals("the quick brown fox ", text())
        assertNull(marked())
    }

    @Test
    fun `a letter typed in the marked word at the cursor goes in at the cursor`() {
        appSets("the quick bronw fox ")
        tapAt(12)
        type("x")
        assertEquals("the quick brxonw fox ", text())
    }

    // ------------------------------------------------------------------ helpers

    private fun text() = field.text.toString()

    /** The composing text of the field, which editors underline; null for none. */
    private fun marked(): String? {
        val t = field.text
        val start = BaseInputConnection.getComposingSpanStart(t)
        val end = BaseInputConnection.getComposingSpanEnd(t)
        return if (start < 0 || end <= start) null else t.substring(start, end)
    }

    private fun markedAt(start: Int, end: Int): Boolean =
        BaseInputConnection.getComposingSpanStart(field.text) == start && BaseInputConnection.getComposingSpanEnd(field.text) == end

    /** [text] in the field, then the re-check's offer of [new] for [old] in it, as the neural worker posts it. */
    private fun offerFix(text: String, old: String, new: String) {
        if (text() != text) appSets(text)
        val at = text.indexOf(old)
        render(listOf("It", "The"), recheckEdit(new, text, at until at + old.length))
    }

    private fun recheckEdit(word: String, oldTail: String, range: IntRange): Any {
        val type = Class.forName("${LlmKeyboardService::class.java.name}\$RecheckEdit")
        val constructor = type.declaredConstructors.single().apply { isAccessible = true }
        return constructor.newInstance(word, oldTail, oldTail.replaceRange(range, word), range)
    }

    private fun render(words: List<String>, offer: Any) {
        keyboard.toolbar.setTyping(true)
        call("renderPredictions", words, offer, 0L)
        settle()
    }

    private fun type(text: String) = text.forEach { c ->
        key(if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString()))
    }

    private fun key(event: DynamicKeyboardView.KeyEvent) {
        call("timedKey", event)
        settle()
    }

    /** The app puts [text] in the field, the cursor at its end, as a draft would. */
    private fun appSets(text: String) {
        field.setText(text)
        field.setSelection(text.length)
        settle()
    }

    private fun tapAt(cursor: Int) {
        field.setSelection(cursor)
        settle()
    }

    private fun shown(): List<String> =
        (keyboard.strip as ViewGroup).let { s -> (0 until s.childCount).map(s::getChildAt) }
            .filterIsInstance<TextView>().take(3).map { it.text.toString() }

    private fun pick(label: String) {
        val slots = (keyboard.strip as ViewGroup).let { s -> (0 until s.childCount).map(s::getChildAt) }.filterIsInstance<TextView>().take(3)
        val slot = slots.firstOrNull { it.text.toString() == label } ?: error("\"$label\" is not on the strip: ${shown()}")
        slot.performClick()
        settle()
    }

    /** The editor's reports, the suggestions worked out, and a pause long enough for the keyboard to read the field. */
    private fun settle() {
        report()
        idle()
        (field("suggestionWorker") as ExecutorService).submit {}.get()
        idle()
        report()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
        report()
    }

    /** What the editor tells the keyboard after a change of the selection or of the composing text. */
    private fun report() {
        val t = field.text
        val now = listOf(
            Selection.getSelectionStart(t), Selection.getSelectionEnd(t),
            BaseInputConnection.getComposingSpanStart(t), BaseInputConnection.getComposingSpanEnd(t),
        )
        if (now == reported) return
        service.onUpdateSelection(reported[0], reported[1], now[0], now[1], now[2], now[3])
        reported = now
        idle()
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
        /** Longer than the pause after which the keyboard reads the field. */
        const val PAUSE_MS = 2_000L
    }
}
