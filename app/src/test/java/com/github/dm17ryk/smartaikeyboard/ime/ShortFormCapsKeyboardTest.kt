package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.text.Selection
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * Shift after a short form on the keyboard itself (#801): the service gives the editor's caps mode the language's list
 * (LlmKeyboardService.cursorText), so Shift stays off after "approx. " and goes on after "etc. ", and two quick spaces,
 * which end the sentence by the user's own gesture, turn it on after any form.
 */
@RunWith(RobolectricTestRunner::class)
class ShortFormCapsKeyboardTest {
    private lateinit var keyboard: KeyboardHarness
    private lateinit var service: LlmKeyboardService
    private lateinit var field: EditText
    private var reportedStart = 0
    private var reportedEnd = 0

    @After
    fun tearDown() {
        if (::keyboard.isInitialized) keyboard.close()
    }

    @Test
    fun `Shift stays off after a short form a lower-case word follows`() {
        start("It costs approx. ")
        assertFalse(shiftOn())
    }

    @Test
    fun `Shift goes on after the other short forms`() {
        start("We went on, and so on, etc. ")
        assertTrue(shiftOn())
    }

    @Test
    fun `Shift goes on after the end of a sentence`() {
        start("It costs a lot. ")
        assertTrue(shiftOn())
    }

    @Test
    fun `two quick spaces after a short form end the sentence, so Shift goes on`() {
        start("It costs approx")
        space()
        space()
        assertEquals("It costs approx. ", field.text.toString())
        assertTrue(shiftOn())
    }

    // ------------------------------------------------------------------ the keyboard and the field

    private fun start(text: String) {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("en")
        service = keyboard.service
        field = EditText(keyboard.window).also {
            keyboard.window.addContentView(
                it,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT),
            )
            it.setText(text)
            it.setSelection(text.length)
        }
        reportedStart = text.length
        reportedEnd = text.length
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            packageName = "org.example.chat"
            initialSelStart = text.length
            initialSelEnd = text.length
        }
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the English dictionary") { (serviceOwn("correctors") as CorrectorRepository).get("en") != null }
        idle()
        call("updateAutoCaps")
    }

    private fun space() {
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE))
        report()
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
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SETTLE_MS))
    }

    private fun shiftOn(): Boolean {
        val method = DynamicKeyboardView::class.java.getDeclaredMethod("isShiftActive").apply { isAccessible = true }
        return method.invoke(serviceOwn("dyn")) as Boolean
    }

    private fun serviceField(name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun serviceOwn(name: String): Any? =
        LlmKeyboardService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)

    private fun call(name: String, vararg args: Any?): Any? {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments")
        method.isAccessible = true
        return method.invoke(service, *args)
    }

    private companion object {
        const val SETTLE_MS = 50L
    }
}
