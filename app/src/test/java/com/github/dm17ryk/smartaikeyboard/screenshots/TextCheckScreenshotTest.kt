package com.github.dm17ryk.smartaikeyboard.screenshots

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Duration
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/**
 * The spelling and punctuation check (#126): its chip on the bar ("2 suggestions") and the list it
 * opens (before → after, with why; Apply all; Ignore), found by the real check in a field's text.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextCheckScreenshotTest {
    @get:Rule
    val relay = RelayShown()

    @Test fun english() = check("en", Look.LIGHT, "en_light", "Hello , world. how are you? ")
    @Test fun russian() = check("ru", Look.DARK, "ru_dark", "Я думаю что он прав , да. ")
    @Test fun hebrew() = check("he", Look.RTL, "he_rtl", "שלומ לכמ , חברים. ")

    /** The "Checking…" sign, shown while a check takes long. */
    @Test
    fun running() {
        applyScreen(Device.PHONE, Look.LIGHT)
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            val service = keyboard.service
            keyboard.toolbar.showCheck(service.getString(R.string.text_check_running), service.getString(R.string.text_check_running_desc))
            idle()
            keyboard.toolbar.captureRoboImage("keyboard/text_check/running_en_light.png", screenshotOptions)
        }
    }

    private fun check(language: String, look: Look, name: String, text: String) {
        applyScreen(Device.PHONE, look)
        if (language == "ru") RuntimeEnvironment.setQualifiers("+ru")
        KeyboardHarness(look).use { keyboard ->
            keyboard.start(language)
            open(keyboard, text)
            call(keyboard.service, "checkAfterKey", DynamicKeyboardView.KeyEvent(special = SpecialKey.SPACE))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PAUSE_MS))
            val chip = keyboard.toolbar.checkChip
            val running = keyboard.service.getString(R.string.text_check_running)
            idleUntil("the text check's chip") { chip.parent === keyboard.toolbar && chip.text.toString() != running }
            keyboard.toolbar.captureRoboImage("keyboard/text_check/chip_$name.png", screenshotOptions)
            chip.performClick()
            idle()
            assertTrue("the list opens", keyboard.toolbar.checkListShowing)
            keyboard.capturePopup(chip, "keyboard/text_check/list_$name")
        }
    }

    /** The keyboard in a field holding [text], the cursor at its end, as the system starts it. */
    private fun open(keyboard: KeyboardHarness, text: String) {
        val field = EditText(keyboard.window).apply {
            setText(text)
            setSelection(text.length)
        }
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            packageName = KeyboardHarness.NOTES_APP
            initialSelStart = text.length
            initialSelEnd = text.length
        }
        val service = keyboard.service
        serviceField(service, "mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
        serviceField(service, "mInputEditorInfo", info)
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        idle()
    }

    private fun serviceField(service: LlmKeyboardService, name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun call(service: LlmKeyboardService, name: String, vararg args: Any) {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments: update the screenshot test")
        method.isAccessible = true
        method.invoke(service, *args)
    }

    private companion object {
        /** Past the check's pause after a key. */
        const val PAUSE_MS = 1100L
    }
}
