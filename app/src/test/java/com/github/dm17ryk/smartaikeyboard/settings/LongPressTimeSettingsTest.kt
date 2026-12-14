package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.google.android.material.slider.Slider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/** Typing has a Long-press time slider (#39): 150 to 800 ms in steps of 50, at 300 ms at first, and it saves the time. */
@RunWith(RobolectricTestRunner::class)
class LongPressTimeSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the slider starts at 300 ms in steps of 50 and saves the time picked`() {
        FirstRunHelp.step(app).markShown()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.TYPING.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val label = activity.getString(R.string.long_press_time)
            val caption = descendants(activity.window.decorView).filterIsInstance<TextView>().single { it.text.startsWith("$label:") }
            val slider = (caption.parent as ViewGroup).getChildAt(1) as Slider
            assertEquals("$label: 300 ms", caption.text.toString())
            assertEquals(300f, slider.value)
            assertEquals(150f, slider.valueFrom)
            assertEquals(800f, slider.valueTo)
            assertEquals(50f, slider.stepSize)

            // A tap at the slider's far end, as a finger does it.
            val y = slider.height / 2f
            val x = slider.width - slider.paddingRight - 1f
            val at = SystemClock.uptimeMillis()
            slider.dispatchTouchEvent(MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, x, y, 0))
            slider.dispatchTouchEvent(MotionEvent.obtain(at, at + 10, MotionEvent.ACTION_UP, x, y, 0))
            idle()
            assertEquals("$label: 800 ms", caption.text.toString())
            assertEquals(800, StylePrefs.load(app).longPressMs)
        }
        idle()
        assertEquals("the default is still the default", KeyboardStyle.DEFAULT_LONG_PRESS_MS, KeyboardStyle().longPressMs)
    }
}
