package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.time.Duration

/**
 * A letter key's other characters pop up after the long-press time set in Typing (#39), not before:
 * 300 ms by default, as before the setting, and a new time applies from the next press.
 */
@RunWith(RobolectricTestRunner::class)
class LongPressTimeTest {

    private lateinit var controller: ActivityController<Activity>
    private lateinit var keyboard: DynamicKeyboardView
    private lateinit var keys: LinearLayout
    private val typed = mutableListOf<String>()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java)
        val activity = controller.setup().get()
        keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(keys) })
        keyboard = DynamicKeyboardView(activity) { ev -> ev.text?.let(typed::add) }.apply {
            style = KeyboardStyle(entrance = false, keyPreview = false)
            buildInto(keys, KeyboardLoader.load(activity, R.xml.layout_en_qwerty))
            pauseLights()
        }
        idle()
    }

    @After
    fun tearDown() {
        keyboard.pauseLights()
        controller.close()
    }

    @Test
    fun `by default the pop-up opens at 300 ms, not before`() {
        assertEquals(300, keyboard.style.longPressMs)
        assertEquals("a tap types the letter", "a", hold("a", 299))
        assertEquals("a long press types the key's first option", "@", hold("a", 300))
    }

    @Test
    fun `the lens's hold time does not change it (#682)`() {
        for (ms in listOf(KeyboardStyle.LENS_HOLD_RANGE.first, KeyboardStyle.LENS_HOLD_RANGE.last)) {
            keyboard.style = keyboard.style.copy(lensHoldMs = ms)
            assertEquals("a", hold("a", 299))
            assertEquals("@", hold("a", 300))
        }
    }

    @Test
    fun `a longer time keeps a slow press a tap until it is reached`() {
        keyboard.style = keyboard.style.copy(longPressMs = 600)
        assertEquals("a", hold("a", 300))
        assertEquals("a", hold("a", 599))
        assertEquals("@", hold("a", 600))
    }

    @Test
    fun `a shorter time opens the pop-up sooner`() {
        keyboard.style = keyboard.style.copy(longPressMs = 150)
        assertEquals("a", hold("a", 149))
        assertEquals("@", hold("a", 150))
    }

    @Test
    fun `a changed time applies from the next press, the keys not built again`() {
        assertEquals("a", hold("a", 200))
        // As the settings page's live keyboard and the service set it: only the style changes.
        keyboard.style = keyboard.style.copy(longPressMs = 150)
        assertEquals("@", hold("a", 200))
    }

    /** Holds the key labelled [label] for [ms] and lets go without moving; returns what it typed. */
    private fun hold(label: String, ms: Long): String {
        val key = keyOf(label)
        val at = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, key.width / 2f, key.height / 2f, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        val up = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(at, up, MotionEvent.ACTION_UP, key.width / 2f, key.height / 2f, 0))
        idle()
        return typed.removeLastOrNull() ?: error("the press on $label typed nothing")
    }

    /** The touch surface of the key whose label shows [label]: the first child of the label's cell. */
    private fun keyOf(label: String): View {
        val tv = descendants(keys).filterIsInstance<TextView>().first { it.text.toString().equals(label, ignoreCase = true) }
        return (tv.parent as FrameLayout).getChildAt(0)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
