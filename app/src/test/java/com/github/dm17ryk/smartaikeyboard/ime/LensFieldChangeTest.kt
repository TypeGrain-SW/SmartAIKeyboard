package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.GapFrame
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowTextToSpeech
import java.util.Locale

/**
 * Lens mode (#401) when the field changes under a finger: the lens closes, so lifting types nothing into the
 * new field, whether the app starts another field or finishes this one. The keyboard types into a real
 * field through a connection that records every edit.
 */
@RunWith(RobolectricTestRunner::class)
class LensFieldChangeTest {

    @Test
    fun `with no field change, the lift types into the field`() = withFingerDown(change = null) { editor ->
        assertTrue("the lift typed: the connection sees the keyboard's edits", editor.edits.isNotEmpty())
    }

    @Test
    fun `another field starting closes the lens under the finger, and the lift types nothing`() =
        withFingerDown({ keyboard ->
            keyboard.service.onStartInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }, false)
        }) { editor -> assertEquals(emptyList<String>(), editor.edits) }

    @Test
    fun `the field finishing closes the lens under the finger, and the lift types nothing`() =
        withFingerDown({ keyboard -> keyboard.service.onFinishInput() }) { editor -> assertEquals(emptyList<String>(), editor.edits) }

    @Test
    fun `restarted in a text password field, the lens says nothing - neither what waited nor a new focus`() =
        speechAcrossRestart(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)

    @Test
    fun `restarted in a number password field, the lens says nothing - neither what waited nor a new focus`() =
        speechAcrossRestart(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)

    /**
     * Lens speech on, the keyboard in a regular field: a key in focus waits for the speech engine to start,
     * the field restarts as a [password] field, the engine starts, and a new key gets focus there. Nothing
     * is said; back in a regular field, a key in focus is said (the speech is wired to the field).
     */
    private fun speechAcrossRestart(password: Int) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        TypingPrefs(context).lensMode = true
        StylePrefs.save(context, KeyboardStyle(lensSpeech = true))
        ShadowTextToSpeech.addVoice(Voice("en-local", Locale.US, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, false, emptySet()))
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            attachField(keyboard)
            val tts = ShadowTextToSpeech.getLastTextToSpeechInstance()
            val first = firstKey(keyboard)
            touch(first, MotionEvent.ACTION_DOWN) // its name waits for the engine
            restart(keyboard, EditorInfo().apply { inputType = password })
            shadowOf(tts).onInitListener.onInit(TextToSpeech.SUCCESS)
            touch(first, MotionEvent.ACTION_UP)
            val key = firstKey(keyboard)
            touch(key, MotionEvent.ACTION_DOWN)
            touch(key, MotionEvent.ACTION_UP)
            assertEquals("nothing said in the password field", emptyList<String>(), shadowOf(tts).spokenTextList)

            restart(keyboard, EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT })
            val again = firstKey(keyboard)
            touch(again, MotionEvent.ACTION_DOWN)
            touch(again, MotionEvent.ACTION_UP)
            assertTrue("said in a regular field", shadowOf(tts).spokenTextList.isNotEmpty())
        }
    }

    private fun firstKey(keyboard: KeyboardHarness): View =
        descendants(keyboard.keysContainer).filterIsInstance<GapFrame>().first { it.width > 0 }

    /** The app restarts the same field as [info], as InputMethodService.doStartInput does. */
    private fun restart(keyboard: KeyboardHarness, info: EditorInfo) {
        serviceField(keyboard.service, "mInputEditorInfo", info)
        keyboard.service.onStartInput(info, true)
        keyboard.service.onStartInputView(info, true)
        idle()
    }

    /**
     * Lens mode on, the keyboard in a field it types into, a finger down on a key, then [change] (none: the
     * finger only lifts): the lens is closed after it. [check] sees the edits the lift made.
     */
    private fun withFingerDown(change: ((KeyboardHarness) -> Unit)?, check: (Recording) -> Unit) {
        TypingPrefs(ApplicationProvider.getApplicationContext()).lensMode = true
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            val editor = attachField(keyboard)
            val frame = descendants(keyboard.keysContainer).filterIsInstance<GapFrame>().first { it.width > 0 }
            touch(frame, MotionEvent.ACTION_DOWN)
            assertTrue("lens open under the finger", keyboard.keyboardView.lensOpen)
            if (change != null) {
                change(keyboard)
                idle()
                assertFalse("closed by the field change", keyboard.keyboardView.lensOpen)
            }
            editor.edits.clear()
            touch(frame, MotionEvent.ACTION_UP)
            assertFalse(keyboard.keyboardView.lensOpen)
            check(editor)
        }
    }

    /** A real text field the keyboard types into, as InputMethodService.doStartInput connects it. */
    private fun attachField(keyboard: KeyboardHarness): Recording {
        val field = EditText(keyboard.window)
        keyboard.window.addContentView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        val editor = Recording(field.onCreateInputConnection(EditorInfo()))
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT
            packageName = "org.example.notes"
        }
        serviceField(keyboard.service, "mStartedInputConnection", editor)
        serviceField(keyboard.service, "mInputEditorInfo", info)
        keyboard.service.onStartInput(info, false)
        keyboard.service.onStartInputView(info, false)
        idle()
        return editor
    }

    /** Every edit the keyboard makes in the field. */
    private class Recording(target: InputConnection) : InputConnectionWrapper(target, false) {
        val edits = mutableListOf<String>()

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            edits += "commit $text"
            return super.commitText(text, newCursorPosition)
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            edits += "compose $text"
            return super.setComposingText(text, newCursorPosition)
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            edits += "delete $beforeLength $afterLength"
            return super.deleteSurroundingText(beforeLength, afterLength)
        }

        override fun sendKeyEvent(event: KeyEvent?): Boolean {
            edits += "key ${event?.keyCode}"
            return super.sendKeyEvent(event)
        }
    }

    private fun serviceField(service: LlmKeyboardService, name: String, value: Any) {
        InputMethodService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(service, value)
    }

    private fun touch(view: View, action: Int) {
        val now = SystemClock.uptimeMillis()
        val at = IntArray(2).also(view::getLocationOnScreen)
        val ev = MotionEvent.obtain(now, now, action, at[0] + view.width / 2f, at[1] + view.height / 2f, 0)
        ev.offsetLocation(-at[0].toFloat(), -at[1].toFloat())
        view.dispatchTouchEvent(ev)
        ev.recycle()
        idle()
    }
}
