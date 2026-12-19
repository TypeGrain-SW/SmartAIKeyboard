package com.github.dm17ryk.smartaikeyboard.ui.lens

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.ime.PadKind
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.ui.ToolbarView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * The Lens tool pinned to the toolbar (#401): a quick tap is the tool (it switches the lens key); held, the
 * button is the lens key, with the same lens over the keys, the same steering, the lift that types and the
 * same cancels. The lens key itself may be off: the button works without it.
 */
@RunWith(RobolectricTestRunner::class)
class LensToolButtonTest {

    private lateinit var controller: ActivityController<Activity>
    private lateinit var activity: Activity
    private lateinit var keyboard: DynamicKeyboardView
    private lateinit var toolbar: ToolbarView
    private lateinit var keys: LinearLayout
    private val events = mutableListOf<DynamicKeyboardView.KeyEvent>()
    private val tapped = mutableListOf<Tool>()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java)
        activity = controller.setup().get()
        keyboard = DynamicKeyboardView(activity) { events += it }
        toolbar = ToolbarView(activity).apply {
            onTool = { tapped += it }
            onLensTouch = { button, ev -> keyboard.lensButtonTouch(button, ev) }
            setGrouped(false) // the pinned tools always on the bar
            setPinned(listOf(Tool.STYLE, Tool.LENS))
        }
        keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val barHeight = (48 * activity.resources.displayMetrics.density).toInt()
        activity.setContentView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, barHeight))
            addView(keys)
        })
        keyboard.style = KeyboardStyle(entrance = false, keyPreview = false, lensKey = false)
        keyboard.buildInto(keys, KeyboardLoader.load(activity, R.xml.layout_en_qwerty))
        idle()
    }

    @After
    fun tearDown() {
        keyboard.pauseLights()
        controller.close()
    }

    private fun button(): View {
        val desc = Tool.LENS.switchDescription(activity, on = false)
        return descendants(toolbar).single { it.contentDescription == desc }
    }

    @Test
    fun `the pinned Lens button is read as a switch, on or off`() {
        button()
        toolbar.setSwitchedOn(setOf(Tool.LENS))
        val on = Tool.LENS.switchDescription(activity, on = true)
        assertTrue(descendants(toolbar).any { it.contentDescription == on })
    }

    @Test
    fun `a quick tap is the tool, with no lens and nothing typed`() {
        val b = button()
        press(b, MotionEvent.ACTION_DOWN, centreOf(b))
        idleFor(100)
        assertFalse(keyboard.lensOpen)
        press(b, MotionEvent.ACTION_UP, centreOf(b))
        idle()
        assertEquals(listOf(Tool.LENS), tapped)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `a tap the finger slid off is no tap`() {
        val b = button()
        press(b, MotionEvent.ACTION_DOWN, centreOf(b))
        val off = centreOf(b).let { floatArrayOf(it[0], it[1] + b.height * 3f) }
        press(b, MotionEvent.ACTION_MOVE, off)
        press(b, MotionEvent.ACTION_UP, off)
        idle()
        assertEquals(emptyList<Tool>(), tapped)
        assertFalse(keyboard.lensOpen)
    }

    @Test
    fun `held, the lens opens over the keys, and lifted, it types the key under it`() {
        val b = button()
        press(b, MotionEvent.ACTION_DOWN, centreOf(b))
        idleFor(keyboard.style.longPressMs.toLong())
        assertTrue("the lens opens after the long-press time", keyboard.lensOpen)
        press(b, MotionEvent.ACTION_UP, centreOf(b))
        idle()
        assertFalse(keyboard.lensOpen)
        val typed = events.single()
        assertTrue("a letter: ${typed.text}", typed.text!!.single().isLetter())
        assertEquals("an exact touch, as the lens key's", Touch(0f, 0f), typed.touch)
        assertEquals("a hold is not the tool's tap", emptyList<Tool>(), tapped)
    }

    @Test
    fun `sliding steers the lens as the lens key does`() {
        val b = button()
        val start = centreOf(b)
        press(b, MotionEvent.ACTION_DOWN, start)
        idleFor(keyboard.style.longPressMs.toLong())
        // Down onto the keys and far right, held for a while: the lens goes to the right edge of the keys.
        val to = floatArrayOf(start[0] + 80f * activity.resources.displayMetrics.density, start[1])
        press(b, MotionEvent.ACTION_MOVE, to)
        idleFor(1500)
        press(b, MotionEvent.ACTION_UP, to)
        idle()
        assertEquals("the right edge of the middle letters", "l", events.single().text)
    }

    @Test
    fun `back on the button after leaving it, lifting cancels`() {
        val b = button()
        val home = centreOf(b)
        press(b, MotionEvent.ACTION_DOWN, home)
        idleFor(keyboard.style.longPressMs.toLong())
        press(b, MotionEvent.ACTION_MOVE, floatArrayOf(home[0], home[1] + b.height * 2f))
        idleFor(100)
        press(b, MotionEvent.ACTION_MOVE, home)
        idleFor(100)
        press(b, MotionEvent.ACTION_UP, home)
        idle()
        assertFalse(keyboard.lensOpen)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
        assertEquals(emptyList<Tool>(), tapped)
    }

    @Test
    fun `lifting above the keyboard cancels`() {
        val b = button()
        press(b, MotionEvent.ACTION_DOWN, centreOf(b))
        idleFor(keyboard.style.longPressMs.toLong())
        val above = screenOf(toolbar).let { floatArrayOf(it[0] + 50f, it[1] - 40f) }
        press(b, MotionEvent.ACTION_MOVE, above)
        idleFor(32)
        press(b, MotionEvent.ACTION_UP, above)
        idle()
        assertFalse(keyboard.lensOpen)
        assertEquals(emptyList<DynamicKeyboardView.KeyEvent>(), events)
    }

    @Test
    fun `on a digit pad, Enter, Space and ABC are picked as their taps, not a digit near them`() {
        keyboard.buildPadInto(keys, KeyboardLoader.load(activity, PadKind.NUMBER.layout), letterRows = 4)
        idle()
        assertEquals(SpecialKey.ENTER, pickFromButton(activity.getString(R.string.key_name_enter)).special)
        assertEquals(SpecialKey.SPACE, pickFromButton(activity.getString(R.string.key_name_space)).special)
        assertEquals(SpecialKey.MODE_ALPHA, pickFromButton("ABC").special)
        assertEquals(SpecialKey.DELETE, pickFromButton(activity.getString(R.string.key_name_delete)).special)
        assertEquals("5", pickFromButton("5").text)
    }

    @Test
    fun `with the lens key off, the emoji key is picked as its tap`() {
        assertEquals(SpecialKey.EMOJI, pickFromButton(activity.getString(R.string.key_name_emoji)).special)
    }

    /** Opens the lens over the pad key named [label] as held from the bar button, lifts there; returns what it typed. */
    private fun pickFromButton(label: String): DynamicKeyboardView.KeyEvent {
        events.clear()
        val b = button()
        assertTrue("the lens opens over $label", keyboard.showLensOver(label, heldFrom = b))
        press(b, MotionEvent.ACTION_UP, centreOf(b))
        idle()
        assertFalse(keyboard.lensOpen)
        return events.single().also { events.clear() }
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
