package com.github.dm17ryk.smartaikeyboard.ime

import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.KeyboardHarness
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.ui.GapFrame
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Lens mode (#401) when the field changes under a finger: the lens closes, so lifting types nothing into the
 * new field, whether the app starts another field or finishes this one.
 */
@RunWith(RobolectricTestRunner::class)
class LensFieldChangeTest {

    @Test
    fun `another field starting closes the lens under the finger`() = withFingerDown { keyboard ->
        keyboard.service.onStartInput(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }, false)
    }

    @Test
    fun `the field finishing closes the lens under the finger`() = withFingerDown { keyboard ->
        keyboard.service.onFinishInput()
    }

    /** Lens mode on, a finger down on a key, then [change]: the lens is closed after it. */
    private fun withFingerDown(change: (KeyboardHarness) -> Unit) {
        TypingPrefs(ApplicationProvider.getApplicationContext()).lensMode = true
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start("en")
            val frame = descendants(keyboard.keysContainer).filterIsInstance<GapFrame>().first { it.width > 0 }
            touch(frame, MotionEvent.ACTION_DOWN)
            assertTrue("lens open under the finger", keyboard.keyboardView.lensOpen)
            change(keyboard)
            idle()
            assertFalse("closed by the field change", keyboard.keyboardView.lensOpen)
            touch(frame, MotionEvent.ACTION_UP)
            assertFalse(keyboard.keyboardView.lensOpen)
        }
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
