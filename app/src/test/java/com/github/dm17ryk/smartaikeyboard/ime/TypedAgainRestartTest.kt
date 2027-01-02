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
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * A word typed again in place of its correction (#918) when the app restarts the field between the tries (#1230): it
 * stays as typed, also in the next fields of the same app. The keyboard types into a real EditText; the restarts and the
 * reports are made here, as Android makes them. The name is made up.
 */
@RunWith(RobolectricTestRunner::class)
class TypedAgainRestartTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private var reportedStart = 0
    private var reportedEnd = 0

    private fun start() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = newField()
        startInput(info(), restarting = false)
        idleUntil("the English dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
        idle()
        type("Davidk ")
        assertEquals("corrected the first time", "David ", field.text.toString())
    }

    @After
    fun tearDown() {
        if (::keyboard.isInitialized) keyboard.close()
    }

    @Test
    fun `a word typed again after the app restarted the field stays`() {
        start()
        restart()
        delete("David ".length)
        assertEquals("", field.text.toString())
        type("Davidk ")
        assertEquals("Davidk ", field.text.toString())
    }

    @Test
    fun `it stays when the field restarts once the correction is deleted`() {
        start()
        restart()
        delete("David ".length)
        assertEquals("", field.text.toString())
        restart()
        type("Davidk ")
        assertEquals("Davidk ", field.text.toString())
    }

    @Test
    fun `it stays when the field restarts while the correction is being deleted`() {
        start()
        restart()
        delete(4)
        assertEquals("Da", field.text.toString())
        restart()
        delete(2)
        type("Davidk ")
        assertEquals("Davidk ", field.text.toString())
    }

    @Test
    fun `it still stays in the next message and the next field of the app`() {
        start()
        restart()
        delete("David ".length)
        type("Davidk ")
        field.setText("")
        restart()
        type("Davidk ")
        assertEquals("after a send", "Davidk ", field.text.toString())
        moveTo(info(id = OTHER_ID))
        type("Davidk ")
        assertEquals("another field of the app", "Davidk ", field.text.toString())
    }

    @Test
    fun `another app starts afresh`() {
        start()
        restart()
        delete("David ".length)
        type("Davidk ")
        assertEquals("Davidk ", field.text.toString())
        moveTo(info(app = OTHER_APP))
        type("Davidk ")
        assertEquals("David ", field.text.toString())
    }

    @Test
    fun `the same slip made again after a restart is corrected again`() {
        start()
        restart()
        type("Davidk ")
        assertEquals("David David ", field.text.toString())
    }

    @Test
    fun `the correction of a message that was sent does not go into the next one`() {
        start()
        type("ok ") // so that Backspace deletes, no undo
        delete("David ok ".length)
        assertEquals("", field.text.toString())
        type("Hi")
        field.setText("")
        restart()
        type("Davidk ")
        assertEquals("David ", field.text.toString())
    }

    @Test
    fun `a restart while the word is typed again keeps it`() {
        start()
        type("ok ") // so that Backspace deletes, no undo
        delete("David ok ".length)
        assertEquals("", field.text.toString())
        type("davi")
        restart()
        type("dk ")
        assertEquals("davidk ", field.text.toString())
    }

    @Test
    fun `a visit to a field without correction does not end it`() {
        start()
        type("ok ") // so that Backspace deletes, no undo
        delete("David ok ".length)
        type("Davidk ")
        assertEquals("Davidk ", field.text.toString())
        val kinds = listOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_NULL,
        )
        for (kind in kinds) {
            moveTo(info(id = OTHER_ID, type = kind))
            moveTo(info())
            type("Davidk ")
            assertEquals("after a field of type $kind", "Davidk ", field.text.toString())
        }
    }

    @Test
    fun `the same slip made twice is corrected twice where the field restarts after every key`() {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = newField()
        startInput(info(), restarting = false)
        idleUntil("the English dictionary") { (field("correctors") as CorrectorRepository).get("en") != null }
        idle()
        // The restart comes before the last letter, which then picks up the "David" typed so far.
        repeat(2) {
            for (c in "David") {
                type(c.toString())
                restart()
            }
            type("k ")
        }
        assertEquals("David David ", field.text.toString())
    }

    @Test
    fun `a word typed again in incognito is corrected again once incognito goes off in the field`() {
        start()
        type("ok ") // so that Backspace deletes, no undo
        delete("David ok ".length)
        TypingPrefs(service).incognito = true
        idle()
        type("Davidk ok ")
        delete(field.text.length)
        type("Davidk ")
        assertEquals("typed again, it stays", "Davidk ", field.text.toString())
        TypingPrefs(service).incognito = false
        idle()
        type("Davidk ")
        assertEquals("Davidk David ", field.text.toString())
    }

    /** A finger puts the cursor at [cursor], and the editor reports it. */
    private fun tapAt(cursor: Int) {
        field.setSelection(cursor)
        report()
        pause()
    }

    @Test
    fun `a tap elsewhere after the deletion ends the retyping`() {
        start()
        type("call mom Davidk ok ")
        delete("David ok ".length)
        assertEquals("David call mom ", field.text.toString())
        tapAt("David call ".length)
        type("Davidk ")
        assertEquals("David call David mom ", field.text.toString())
    }

    @Test
    fun `one Backspace too many in the emptied field keeps the choice`() {
        for (restarts in listOf(false, true)) {
            start()
            type("ok ") // so that Backspace deletes, no undo
            delete(field.text.length)
            if (restarts) restart()
            delete(1)
            type("Davidk ")
            assertEquals("restart $restarts", "Davidk ", field.text.toString())
            if (!restarts) tearDown()
        }
    }
    @Test
    fun `a paste right after the word typed again does not correct it`() {
        start()
        type("ok ") // so that Backspace deletes, no undo
        delete(field.text.length)
        type("Davidk")
        call("pasteToolbarText", " hello", false)
        pause()
        assertEquals("Davidk hello", field.text.toString())
    }

    @Test
    fun `a language switch with the word typed again still open keeps it`() {
        start()
        type("ok ") // so that Backspace deletes, no undo
        delete(field.text.length)
        type("Davidk")
        press(DynamicKeyboardView.KeyEvent(special = SpecialKey.LANG_NEXT))
        type(" ")
        assertEquals("Davidk ", field.text.toString())
    }
    private fun moveTo(info: EditorInfo) {
        service.onFinishInputView(true)
        service.onFinishInput()
        field = newField()
        startInput(info, restarting = false)
        pause()
    }

    private fun info(app: String = "org.example.chat", id: Int = FIELD_ID, type: Int = InputType.TYPE_CLASS_TEXT) = EditorInfo().apply {
        inputType = type
        imeOptions = EditorInfo.IME_ACTION_SEND
        packageName = app
        fieldId = id
    }
    /** A new empty EditText in the window, focused, as the app's field. */
    private fun newField(): EditText = EditText(keyboard.window).also {
        keyboard.window.addContentView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        it.setText("")
        it.setSelection(0)
    }

    /**
     * The keyboard starts on [field] as [info]'s field, as InputMethodService.doStartInput starts it: a
     * new InputConnection, the EditorInfo with the field's selection, then onStartInput and onStartInputView.
     */
    private fun startInput(info: EditorInfo, restarting: Boolean) {
        info.initialSelStart = field.selectionStart
        info.initialSelEnd = field.selectionEnd
        serviceField("mStartedInputConnection", Editor(checkNotNull(field.onCreateInputConnection(EditorInfo()))))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, restarting)
        service.onStartInputView(info, restarting)
        // The editor reports a selection only when it differs from the one the start gave.
        reportedStart = info.initialSelStart
        reportedEnd = info.initialSelEnd
    }

    /** The app restarts its field's input: the same field, unless [info] is another one. */
    private fun restart(info: EditorInfo = info()) = startInput(info, restarting = true)

    /** The app's Send: it takes the message and empties the field. Its report is not made here. */
    private fun appEmpties() {
        field.setText("")
        field.setSelection(0)
    }

    private fun type(text: String) = text.forEach { c -> press(if (c == ' ') DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE) else DynamicKeyboardView.KeyEvent(text = c.toString())) }

    private fun delete(count: Int) = repeat(count) { press(DynamicKeyboardView.KeyEvent(special = SpecialKey.DELETE)) }

    private fun press(key: DynamicKeyboardView.KeyEvent) {
        call("timedKey", key)
        report()
        pause()
    }
    /** The editor's report of the selection, when it changed since the last one. */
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

    /** The keyboard's pause, its read of the field included. */
    private fun pause() {
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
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

    /** A Delete key sent to the editor deletes, as in a field with the focus of a real window. */
    private class Editor(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_DEL && event.action == KeyEvent.ACTION_DOWN) super.deleteSurroundingText(1, 0)
            return true
        }
    }

    private companion object {
        const val OTHER_APP = "org.example.notes"
        const val FIELD_ID = 0x7f0a0042
        const val OTHER_ID = 0x7f0a0043
        const val PAUSE_MS = 400L
    }
}
