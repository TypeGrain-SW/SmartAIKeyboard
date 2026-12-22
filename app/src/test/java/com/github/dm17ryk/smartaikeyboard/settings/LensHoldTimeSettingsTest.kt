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

/** Keys & look has the lens's Hold time slider (#682): 0.5 to 3.0 s in steps of 0.1, at 1.0 s at first, and it saves the time. */
@RunWith(RobolectricTestRunner::class)
class LensHoldTimeSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the slider starts at 1 second in steps of a tenth and saves the time picked`() {
        FirstRunHelp.step(app).markShown()
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.KEYS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val label = activity.getString(R.string.lens_hold_slider)
            val caption = descendants(activity.window.decorView).filterIsInstance<TextView>().single { it.text.startsWith("$label:") }
            val slider = (caption.parent as ViewGroup).getChildAt(1) as Slider
            assertEquals("$label: 1.0 s", caption.text.toString())
            assertEquals(1000f, slider.value)
            assertEquals(500f, slider.valueFrom)
            assertEquals(3000f, slider.valueTo)
            assertEquals(100f, slider.stepSize)

            // A tap at each end of the slider, as a finger does it.
            tap(slider, slider.width - slider.paddingRight - 1f)
            assertEquals("$label: 3.0 s", caption.text.toString())
            assertEquals(3000, StylePrefs.load(app).lensHoldMs)
            tap(slider, slider.paddingLeft + 1f)
            assertEquals("$label: 0.5 s", caption.text.toString())
            assertEquals(500, StylePrefs.load(app).lensHoldMs)
            assertEquals("the ordinary long press stays", KeyboardStyle.DEFAULT_LONG_PRESS_MS, StylePrefs.load(app).longPressMs)
        }
        idle()
    }

    private fun tap(slider: Slider, x: Float) {
        val y = slider.height / 2f
        val at = SystemClock.uptimeMillis()
        slider.dispatchTouchEvent(MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, x, y, 0))
        slider.dispatchTouchEvent(MotionEvent.obtain(at, at + 10, MotionEvent.ACTION_UP, x, y, 0))
        idle()
    }
}
