package com.github.dm17ryk.smartaikeyboard.ime

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.Selection
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * "Юля" is a slip of "для" more often than a name, so the corrector fixes it (#725); a capital the
 * user's own Shift typed inside a sentence keeps it (#743). Not a capital auto caps put in, after a
 * period or for every word of a field, and not Caps Lock. The keys are tapped on the Russian keyboard,
 * so the Shift's source travels from the key to the corrector as it does on a phone.
 */
@RunWith(RobolectricTestRunner::class)
class CapitalOnlyNameKeyboardTest {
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
    fun `a capital of the user's own Shift inside a sentence keeps the name`() {
        start(text = "и ")
        assertFalse(shiftOn())
        tapShift()
        assertTrue(shiftOn())
        type("юля")
        space()
        assertEquals("и Юля ", field.text.toString())
    }

    @Test
    fun `a capital auto caps put in after a period is the sentence's, so the slip is fixed`() {
        start(text = "Да. ")
        assertTrue("auto caps capitalise the sentence", shiftOn())
        type("юля")
        space()
        assertEquals("Да. Для ", field.text.toString())
    }

    @Test
    fun `in a field that capitalises every word, the field's capital is no reason to keep it`() {
        start(InputType.TYPE_TEXT_FLAG_CAP_WORDS, "и ")
        assertTrue("the field capitalises every word", shiftOn())
        type("юля")
        space()
        assertEquals("и Для ", field.text.toString())
    }

    @Test
    fun `typed with Caps Lock, the word is an acronym, as before`() {
        start(text = "и ")
        longPressShift()
        type("юля")
        space()
        assertEquals("и ЮЛЯ ", field.text.toString())
    }

    @Test
    fun `in an empty field, the name typed with Shift after a short word is not merged into it`() {
        start()
        assertTrue("auto caps capitalise the field's first word", shiftOn())
        type("и")
        space()
        tapShift()
        type("юля")
        space()
        assertEquals("И Юля ", field.text.toString())
    }

    // ------------------------------------------------------------------ the keyboard and the field

    /** The Russian keyboard on a field holding [text], its caps asked for by [caps] (an InputType flag). */
    private fun start(caps: Int = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, text: String = "") {
        applyScreen(Device.PHONE, Look.LIGHT)
        keyboard = KeyboardHarness(Look.LIGHT)
        keyboard.start("ru")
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
            inputType = InputType.TYPE_CLASS_TEXT or caps
            packageName = "org.example.chat"
            initialSelStart = text.length
            initialSelEnd = text.length
        }
        serviceField("mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField("mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idleUntil("the Russian dictionary") { (serviceOwn("correctors") as CorrectorRepository).get("ru") != null }
        idle()
    }

    private fun type(letters: String) = letters.forEach { tap(it.toString()) }

    /** Taps the letter key labelled [label] (in any case) on the keys, as a finger does. */
    private fun tap(label: String) {
        val tv = descendants(keyboard.keysContainer).filterIsInstance<TextView>()
            .first { it.text.toString().equals(label, ignoreCase = true) }
        press((tv.parent as FrameLayout).getChildAt(0))
    }

    private fun shiftKey(): View {
        val field = DynamicKeyboardView::class.java.getDeclaredField("specialIconButtons").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val buttons = field.get(keys()) as Map<SpecialKey, View>
        return buttons.getValue(SpecialKey.SHIFT)
    }

    private fun tapShift() = press(shiftKey())

    /** Holds Shift until it locks: Caps Lock. */
    private fun longPressShift() {
        val key = shiftKey()
        val at = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, key.width / 2f, key.height / 2f, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(HOLD_MS))
        key.dispatchTouchEvent(MotionEvent.obtain(at, at + HOLD_MS, MotionEvent.ACTION_UP, key.width / 2f, key.height / 2f, 0))
        pause()
    }

    private fun press(key: View) {
        val at = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, key.width / 2f, key.height / 2f, 0))
        key.dispatchTouchEvent(MotionEvent.obtain(at, at + TAP_MS, MotionEvent.ACTION_UP, key.width / 2f, key.height / 2f, 0))
        report()
        pause()
    }

    private fun space() {
        call("timedKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE))
        report()
        pause()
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

    private fun pause() {
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
        idle()
    }

    private fun keys() = serviceOwn("dyn") as DynamicKeyboardView

    private fun shiftOn(): Boolean {
        val method = DynamicKeyboardView::class.java.getDeclaredMethod("isShiftActive").apply { isAccessible = true }
        return method.invoke(keys()) as Boolean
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
        const val PAUSE_MS = 400L
        const val TAP_MS = 60L
        /** Longer than any long-press delay of the keys. */
        const val HOLD_MS = 2000L
    }
}
