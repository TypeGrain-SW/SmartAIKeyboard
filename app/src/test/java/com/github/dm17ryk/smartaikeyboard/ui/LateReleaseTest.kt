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
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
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
 * A short tap stays a tap when its release reaches the keyboard late, the phone being busy (#1120): how long the
 * key was held is told by the times of the touches, not by when they were handled.
 */
@RunWith(RobolectricTestRunner::class)
class LateReleaseTest {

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
    fun `a letter's tap handled late types the letter, not its long-press sign`() {
        press(letter("a"), heldMs = 50, handledAfterMs = 400)
        press(letter("a"), heldMs = 299, handledAfterMs = 900)
        assertEquals(listOf("a", "a"), typed)
    }

    @Test
    fun `a letter held long enough types its long-press sign, however late it is handled`() {
        press(letter("a"), heldMs = 300, handledAfterMs = 300)
        press(letter("a"), heldMs = 400, handledAfterMs = 900)
        assertEquals(listOf("@", "@"), typed)
    }

    @Test
    fun `the time set as the key went down counts`() {
        val key = letter("a")
        val at = down(key)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        keyboard.style = keyboard.style.copy(longPressMs = 600)
        up(key, at, at + 350)
        assertEquals(listOf("@"), typed)
    }

    @Test
    fun `Shift's tap handled late is one capital, not Caps Lock`() {
        press(shift(), heldMs = 50, handledAfterMs = 400)
        tap("a"); tap("a")
        assertEquals(listOf("A", "a"), typed)
    }

    @Test
    fun `a late tap on Shift turns off a Shift or Caps Lock that was on`() {
        press(shift(), heldMs = 50, handledAfterMs = 50)
        press(shift(), heldMs = 50, handledAfterMs = 400)
        tap("a")
        press(shift(), heldMs = 300, handledAfterMs = 300)
        tap("a"); tap("a")
        press(shift(), heldMs = 50, handledAfterMs = 400)
        tap("a")
        assertEquals(listOf("a", "A", "A", "a"), typed)
    }

    private fun tap(label: String) = press(letter(label), heldMs = 40, handledAfterMs = 40)

    /** A touch the finger ended after [heldMs], whose release the keyboard handles only after [handledAfterMs]. */
    private fun press(key: View, heldMs: Long, handledAfterMs: Long) {
        val at = down(key)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(handledAfterMs))
        up(key, at, at + heldMs)
    }

    private fun down(key: View): Long {
        val at = SystemClock.uptimeMillis()
        send(key, MotionEvent.ACTION_DOWN, at, at)
        return at
    }

    private fun up(key: View, downAt: Long, at: Long) {
        send(key, MotionEvent.ACTION_UP, downAt, at)
        idle()
    }

    private fun send(key: View, action: Int, downAt: Long, at: Long) {
        val ev = MotionEvent.obtain(downAt, at, action, key.width / 2f, key.height / 2f, 0)
        key.dispatchTouchEvent(ev)
        ev.recycle()
    }

    /** The touch surface of the key whose label shows [label]: the first child of the label's cell. */
    private fun letter(label: String): View {
        val tv = descendants(keys).filterIsInstance<TextView>().first { it.text.toString().equals(label, ignoreCase = true) }
        return (tv.parent as FrameLayout).getChildAt(0)
    }

    private fun shift(): View {
        val field = DynamicKeyboardView::class.java.getDeclaredField("specialIconButtons").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val buttons = field.get(keyboard) as Map<SpecialKey, View>
        return buttons.getValue(SpecialKey.SHIFT)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
