package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.screenshots.idleUntil
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * The keyboard's side of the late check (#285): the dictionary finishing to load while the editor has
 * yet to report the cursor after the last key. The check waits for that report, then runs once.
 */
@RunWith(RobolectricTestRunner::class)
class LateCheckServiceTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private lateinit var info: EditorInfo
    private lateinit var correctors: CorrectorRepository
    private lateinit var english: Corrector
    /** The `word` events of the autocorrect session. */
    private val words = ArrayList<Map<String, Any?>>()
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
        info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        // What InputMethodService.doStartInput sets before onStartInput: the harness has no system to do it.
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        correctors = field("correctors") as CorrectorRepository
        idleUntil("the English dictionary") { correctors.get("en") != null }
        idle()
        english = correctors.get("en")!!
        (field("session") as AutocorrectSession).trace = { event, fields -> if (event == "word") words.add(fields.toMap()) }
        // From here on the dictionary is "still loading" until [loaded].
        loadedLang(null)
    }

    @After
    fun tearDown() = keyboard.close()

    @Test
    fun `with no cursor update pending the words are checked at once`() {
        type("a fsr ")
        assertEquals("a fsr ", field.text.toString())
        loaded()
        assertEquals("a far ", field.text.toString())
        assertEquals(listOf("kept", "fixed"), lateEvents().map { it["late"] })
    }

    @Test
    fun `a word finished right before the dictionary loads is checked after the cursor update`() {
        type("a fsr")
        pressQuietly(' ') // the editor has yet to report the cursor after Space
        loaded()
        assertEquals("not under a cursor update still on its way", "a fsr ", field.text.toString())
        assertTrue(lateEvents().isEmpty())
        report()
        assertEquals("a far ", field.text.toString())
        assertEquals(listOf("kept", "fixed"), lateEvents().map { it["late"] })
    }

    @Test
    fun `the late check after the cursor update runs once`() {
        type("a fsr")
        pressQuietly(' ')
        loaded()
        report()
        report() // the update the correction itself brings
        report()
        assertEquals("a far ", field.text.toString())
        assertEquals(2, lateEvents().size)
        // And it is undone like any correction, once the user can have seen it (#1056).
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1500))
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        assertEquals("a fsr", field.text.toString())
    }

    @Test
    fun `Delete a third of a second after a late correction only deletes (#1056)`() {
        // A plain Delete goes out as a key event, which does not reach this field: its text stays (LateCheckSessionTest sees it go).
        for ((after, left) in listOf(300L to "a far ", 1500L to "a fsr")) {
            field.setText("")
            report()
            loadedLang(null)
            type("a fsr ")
            loaded()
            assertEquals("a far ", field.text.toString())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(after))
            press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
            assertEquals("$after ms", left, field.text.toString())
        }
    }

    @Test
    fun `after a same-length late correction a cursor move ends its undo`() {
        type("far a fsr ")
        loaded()
        assertEquals("far a far ", field.text.toString())
        // The correction kept the length, so the cursor did not move and the editor reports nothing.
        // The user's own move after it is not the report of that edit (#350 review).
        moveCursorAndDelete()
    }

    @Test
    fun `after a same-length late correction on the cursor update a cursor move ends its undo`() {
        type("far a fsr")
        pressQuietly(' ')
        loaded()
        report()
        assertEquals("far a far ", field.text.toString())
        moveCursorAndDelete()
    }

    @Test
    fun `a field switch before the cursor update drops the late check`() {
        type("a fsr")
        pressQuietly(' ')
        loaded()
        service.onFinishInput()
        service.onStartInput(info, false)
        report()
        report()
        assertEquals("a fsr ", field.text.toString())
        assertTrue(lateEvents().isEmpty())
    }

    @Test
    fun `no late fix goes in under a panel that has read the text (#1003)`() {
        for ((name, panel) in panels) for (pending in listOf(false, true)) {
            words.clear()
            field.setText("")
            report()
            loadedLang(null)
            type(if (pending) "a fsr" else "a fsr ")
            if (pending) pressQuietly(' ')
            call(panel.first)
            loaded()
            if (pending) report()
            assertEquals("$name open, $pending", "a fsr ", field.text.toString())
            call(panel.second)
            idle()
            report()
            assertEquals("$name closed, $pending", "a far ", field.text.toString())
            assertEquals(listOf("kept", "fixed"), lateEvents().map { it["late"] })
        }
    }

    @Test
    fun `words left before the dictionary loads are learned once it is there (#1003)`() {
        val before = uses("hello")
        type("hello far ")
        Selection.setSelection(field.text, 0)
        report()
        loaded()
        assertEquals("not before the message ends", before, uses("hello"), 0.0)
        service.onFinishInput()
        assertEquals(before + 1, uses("hello"), 0.0)
    }

    @Test
    fun `a field closed before the dictionary loads is learned from once it is there (#1003)`() {
        val before = uses("hello")
        type("hello far ")
        service.onFinishInput()
        loaded()
        assertEquals(before + 1, uses("hello"), 0.0)
        loaded()
        assertEquals("once", before + 1, uses("hello"), 0.0)
    }

    @Test
    fun `words left are forgotten in a private field, and when the dictionary cannot be loaded (#1003)`() {
        val before = uses("hello")
        type("hello far ")
        service.onFinishInput()
        service.onStartInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }, false)
        loaded()
        assertEquals("a password field came", before, uses("hello"), 0.0)

        service.onFinishInput()
        field.setText("")
        service.onStartInput(info, false)
        report()
        loadedLang(null)
        type("hello far ")
        service.onFinishInput()
        call("correctorLoaded", "en", null, 5L)
        loaded()
        assertEquals("no dictionary", before, uses("hello"), 0.0)
    }

    @Test
    fun `words left are learned when their dictionary is loaded in the background after a language switch (#1003)`() {
        val before = uses("hello")
        // The repository has the dictionary before it says so on the main thread: wait for the message, not for the dictionary.
        val told = ArrayList<String>()
        val onLoadedAhead = correctors.onLoadedAhead
        correctors.onLoadedAhead = { lang, corrector -> onLoadedAhead(lang, corrector).also { told += lang } }
        type("hello far ")
        call("switchLang", 1)
        service.onFinishInput()
        assertEquals(before, uses("hello"), 0.0)
        // English is not on the keys any more: it is loaded ahead, once typing pauses (#976).
        idleUntil("English loaded in the background") {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(CorrectorRepository.PAUSE_MS))
            "en" in told
        }
        assertTrue("the keys stay in the other language", correctors.get("en") == null)
        assertEquals(before + 1, uses("hello"), 0.0)
    }

    // ------------------------------------------------------------------ helpers

    private fun uses(word: String): Double = english.personal!!.wordCount(word)

    /** The panels that read the field when they open: how each is opened and closed. */
    private val panels = mapOf(
        "style" to ("openStyle" to "closeStyle"),
        "translate" to ("openTranslate" to "closeTranslate"),
        "draw me" to ("drawMe" to "closeArt"),
    )

    private fun lateEvents() = words.filter { it["late"] != null }

    /** The dictionary finishes loading: the repository has it, then tells the keyboard on the main thread. */
    private fun loaded() {
        loadedLang("en")
        call("correctorLoaded", "en", english, 5L)
        idle()
    }

    private fun loadedLang(lang: String?) {
        CorrectorRepository::class.java.getDeclaredField("loadedLang").apply { isAccessible = true }.set(correctors, lang)
    }

    private fun type(text: String) = text.forEach { press(keyFor(it)) }

    private fun keyFor(c: Char) =
        if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString())

    /** One key, as the keys view sends it, then the editor's selection report. */
    private fun press(event: DynamicKeyboardView.KeyEvent) {
        call("timedKey", event)
        report()
        idle()
    }

    /** A key with no selection report after it yet. */
    private fun pressQuietly(c: Char) {
        call("timedKey", keyFor(c))
        idle()
    }

    /**
     * The user puts the cursor right after the first "far " of "far a far " and presses Backspace: the
     * move ends the undo of the late correction, so Backspace never turns that other "far" into "fsr".
     */
    private fun moveCursorAndDelete() {
        Selection.setSelection(field.text, "far ".length)
        report()
        assertFalse("the cursor move ends the late correction's undo", (field("session") as AutocorrectSession).hasPendingEdit)
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE))
        assertFalse("Backspace does not undo the late correction at the new position", field.text.contains("fsr"))
    }

    /** What the editor tells the keyboard after a change: the selection and the composing region. */
    private fun report() {
        val text = field.text
        val start = Selection.getSelectionStart(text)
        val end = Selection.getSelectionEnd(text)
        service.onUpdateSelection(
            reportedStart, reportedEnd, start, end,
            BaseInputConnection.getComposingSpanStart(text), BaseInputConnection.getComposingSpanEnd(text),
        )
        reportedStart = start
        reportedEnd = end
        idle()
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun field(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any?) {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        method.invoke(service, *args)
    }
}
