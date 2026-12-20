package com.github.dm17ryk.smartaikeyboard.screenshots

import android.inputmethodservice.InputMethodService
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/**
 * The re-check's offer on the strip and the word it would replace underlined in the message (#564),
 * in an EditText above the keyboard: what an app's editor shows, drawn by Android's own TextView here.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TargetMarkScreenshotTest {
    @get:Rule
    val relay = RelayShown()

    @Test fun englishLight() = draw("en", Look.LIGHT, "en_light", EN)
    @Test fun englishDark() = draw("en", Look.DARK, "en_dark", EN)
    @Test fun russianLight() = draw("ru", Look.LIGHT, "ru_light", RU)
    @Test fun russianDark() = draw("ru", Look.DARK, "ru_dark", RU)
    @Test fun hebrewLight() = draw("he", Look.RTL, "he_light", HE)
    @Test fun hebrewDark() = draw("he", Look.RTL, "he_dark", HE, dark = true)

    /** A sentence, its word the offer would replace, the word offered, and the next words on the strip. */
    private class Offer(val text: String, val old: String, val new: String, val next: List<String>)

    private fun draw(language: String, look: Look, name: String, offer: Offer, dark: Boolean = look.dark) {
        applyScreen(Device.PHONE, look)
        if (language == "ru") RuntimeEnvironment.setQualifiers("+ru")
        if (dark && !look.dark) RuntimeEnvironment.setQualifiers("+night")
        KeyboardHarness(if (dark) Look.DARK else look).use { keyboard ->
            keyboard.start(language)
            val service = keyboard.service
            val field = EditText(keyboard.window).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setText(offer.text)
                setSelection(offer.text.length)
            }
            keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
            val info = EditorInfo().apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                imeOptions = EditorInfo.IME_ACTION_SEND
                packageName = KeyboardHarness.NOTES_APP
                initialSelStart = offer.text.length
                initialSelEnd = offer.text.length
            }
            serviceField(service, "mStartedInputConnection", field.onCreateInputConnection(EditorInfo()))
            serviceField(service, "mInputEditorInfo", info)
            service.onStartInput(info, false)
            service.onStartInputView(info, false)
            settle() // the keyboard reads the field once it starts
            keyboard.toolbar.setTyping(true)
            val at = offer.text.indexOf(offer.old)
            val range = at until at + offer.old.length
            call(service, "renderPredictions", offer.next, recheckEdit(offer.new, offer.text, range), 0L)
            settle()
            val text = field.text
            assertEquals("the word the offer would replace is marked", offer.old,
                text.substring(BaseInputConnection.getComposingSpanStart(text).coerceAtLeast(0), BaseInputConnection.getComposingSpanEnd(text).coerceAtLeast(0)))
            capture(keyboard.window, "keyboard/target_mark/$name")
        }
    }

    private fun settle() {
        idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_000))
        idle()
    }

    private fun recheckEdit(word: String, oldTail: String, range: IntRange): Any {
        val type = Class.forName("${LlmKeyboardService::class.java.name}\$RecheckEdit")
        val constructor = type.declaredConstructors.single().apply { isAccessible = true }
        return constructor.newInstance(word, oldTail, oldTail.replaceRange(range, word), range)
    }

    private fun serviceField(service: LlmKeyboardService, name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun call(service: LlmKeyboardService, name: String, vararg args: Any) {
        val method = LlmKeyboardService::class.java.declaredMethods
            .firstOrNull { it.name == name && it.parameterCount == args.size }
            ?: error("LlmKeyboardService has no method $name with ${args.size} arguments: update the test")
        method.isAccessible = true
        method.invoke(service, *args)
    }

    private companion object {
        val EN = Offer("I will see yon tomorrow. ", "yon", "you", listOf("I", "See"))
        val RU = Offer("Я видел ето вчера. ", "ето", "это", listOf("Я", "Мы"))
        val HE = Offer("אני רוצה ללכת הבייתה עכשיו. ", "הבייתה", "הביתה", listOf("אני", "אנחנו"))
    }
}
