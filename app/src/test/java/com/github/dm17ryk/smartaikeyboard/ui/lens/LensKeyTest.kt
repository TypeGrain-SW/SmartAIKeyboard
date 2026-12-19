package com.github.dm17ryk.smartaikeyboard.ui.lens

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.time.Duration

/**
 * The lens key on the real keys (#401): it takes the emoji key's place when on; held, the lens opens; the
 * lift types the key under it as a tap on its centre, or cancels.
 */
@RunWith(RobolectricTestRunner::class)
class LensKeyTest {

    private lateinit var controller: ActivityController<Activity>
    private lateinit var activity: Activity
    private lateinit var keyboard: DynamicKeyboardView
    private lateinit var keys: LinearLayout
    private val events = mutableListOf<DynamicKeyboardView.KeyEvent>()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java)
        activity = controller.setup().get()
        keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(keys) })
        keyboard = DynamicKeyboardView(activity) { events += it }
        build(lensKey = true)
    }

    @After
    fun tearDown() {
        keyboard.pauseLights()
        controller.close()
    }

    private fun build(lensKey: Boolean) {
        keyboard.style = KeyboardStyle(entrance = false, keyPreview = false, lensKey = lensKey)
        keyboard.buildInto(keys, KeyboardLoader.load(activity, R.xml.layout_en_qwerty))
        idle()
    }

    private val lensDesc get() = activity.getString(R.string.lens_key_desc)

    private fun lensKey(): View = descendants(keys).single { it.contentDescription == lensDesc }

    /** The bottom row: its keys, each in its frame. */
    private fun bottomRow(): ViewGroup = keys.getChildAt(keys.childCount - 1) as ViewGroup

    @Test
    fun `the lens key takes the emoji key's place, and off gives it back`() {
        val withLens = bottomRow().childCount
        lensKey()
        build(lensKey = false)
        assertTrue(descendants(keys).none { it.contentDescription == lensDesc })
        assertEquals("the emoji key is back where the lens key was", withLens, bottomRow().childCount)
    }

    @Test
    fun `a tap on the lens key types nothing and opens no lens`() {
        val key = lensKey()
        press(key, MotionEvent.ACTION_DOWN, centreOf(key))
        idleFor(100)
        assertFalse(keyboard.lensOpen)
        press(key, MotionEvent.ACTION_UP, centreOf(key))
        idle()
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `held, the lens opens, and lifted, it types the key under it with an exact touch`() {
        val key = lensKey()
        press(key, MotionEvent.ACTION_DOWN, centreOf(key))
        idleFor(keyboard.style.longPressMs.toLong())
        assertTrue("the lens opens after the long-press time", keyboard.lensOpen)
        press(key, MotionEvent.ACTION_UP, centreOf(key))
        idle()
        assertFalse(keyboard.lensOpen)
        val typed = events.single()
        assertTrue("a letter: ${typed.text}", typed.text!!.single().isLetter())
        assertEquals(Touch(0f, 0f), typed.touch)
        assertNull("no hold, so the log shows no landing", typed.holdMs)
    }

    @Test
    fun `sliding steers the lens to another key`() {
        val first = holdAndLift(dxDp = 0f)
        events.clear()
        // Far right, held for a while: the lens goes to the right edge of the keys.
        val right = holdAndLift(dxDp = 80f, holdMs = 1500)
        assertNotEquals(first, right)
        assertEquals("the right edge of the middle letters", "l", right)
    }

    @Test
    fun `lifting above the keyboard cancels`() {
        val key = lensKey()
        press(key, MotionEvent.ACTION_DOWN, centreOf(key))
        idleFor(keyboard.style.longPressMs.toLong())
        val above = screenOf(keys).let { floatArrayOf(it[0] + 50f, it[1] - 40f) }
        press(key, MotionEvent.ACTION_MOVE, above)
        idleFor(32)
        press(key, MotionEvent.ACTION_UP, above)
        idle()
        assertFalse(keyboard.lensOpen)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `back on the lens key after leaving it, lifting cancels`() {
        val key = lensKey()
        val home = centreOf(key)
        press(key, MotionEvent.ACTION_DOWN, home)
        idleFor(keyboard.style.longPressMs.toLong())
        val away = floatArrayOf(home[0] + key.width * 2f, home[1])
        press(key, MotionEvent.ACTION_MOVE, away)
        idleFor(100)
        press(key, MotionEvent.ACTION_MOVE, home)
        idleFor(100)
        press(key, MotionEvent.ACTION_UP, home)
        idle()
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `every kind of key can be picked`() {
        assertEquals(SpecialKey.DELETE, pick(activity.getString(R.string.key_name_delete)).special)
        assertEquals(SpecialKey.SPACE, pick(activity.getString(R.string.key_name_space)).also {
            assertEquals(Touch(0f, 0f), it.touch)
        }.special)
        assertEquals(SpecialKey.ENTER, pick(activity.getString(R.string.key_name_enter)).special)
        assertEquals(SpecialKey.MODE_NUM, pick(keyboard.bottomModeLabel).special)
        assertEquals("1", pick("1").text)
        assertEquals(".", pick(".").text)
        assertEquals(",", pick(",").text)
        // Shift types nothing itself: the next letter is a capital.
        assertTrue(keyboard.showLensOver(activity.getString(R.string.key_name_shift)))
        liftOnLensKey()
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
        assertEquals("Q", pick("Q").text)
        assertEquals("q", pick("q").text)
    }

    /** Opens the lens over the key named [label], lifts on the lens key; returns the one event it typed. */
    private fun pick(label: String): DynamicKeyboardView.KeyEvent {
        events.clear()
        assertTrue("the lens opens over $label", keyboard.showLensOver(label))
        liftOnLensKey()
        return events.single().also { events.clear() }
    }

    private fun liftOnLensKey() {
        val key = lensKey()
        press(key, MotionEvent.ACTION_UP, centreOf(key))
        idle()
    }

    /** Holds the lens key, slides [dxDp] to the right for [holdMs], lifts there; returns the letter typed. */
    private fun holdAndLift(dxDp: Float, holdMs: Long = 0): String {
        val key = lensKey()
        val start = centreOf(key)
        press(key, MotionEvent.ACTION_DOWN, start)
        idleFor(keyboard.style.longPressMs.toLong())
        val to = floatArrayOf(start[0] + dxDp * activity.resources.displayMetrics.density, start[1])
        press(key, MotionEvent.ACTION_MOVE, to)
        idleFor(holdMs)
        press(key, MotionEvent.ACTION_UP, to)
        idle()
        return events.single().text ?: error("no letter typed: ${events.single()}")
    }

    /** A touch on [view] at [raw], a point on the screen. */
    private fun press(view: View, action: Int, raw: FloatArray) {
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(now, now, action, raw[0], raw[1], 0)
        val at = screenOf(view)
        ev.offsetLocation(-at[0].toFloat(), -at[1].toFloat())
        view.dispatchTouchEvent(ev)
        ev.recycle()
    }

    private fun screenOf(view: View): IntArray = IntArray(2).also(view::getLocationOnScreen)

    private fun centreOf(view: View): FloatArray =
        screenOf(view).let { floatArrayOf(it[0] + view.width / 2f, it[1] + view.height / 2f) }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
}
