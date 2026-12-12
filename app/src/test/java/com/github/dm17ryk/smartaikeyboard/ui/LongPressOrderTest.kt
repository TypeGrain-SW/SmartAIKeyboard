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
import com.github.dm17ryk.smartaikeyboard.ime.LongPressPicks
import com.github.dm17ryk.smartaikeyboard.ime.PickedFirstOrder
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
 * A long press shows the option picked most first, over the key (#120), so releasing without moving
 * types it; with the option off, or nothing picked twice, the key's own first option is there.
 */
@RunWith(RobolectricTestRunner::class)
class LongPressOrderTest {

    private lateinit var controller: ActivityController<Activity>
    private lateinit var keyboard: DynamicKeyboardView
    private lateinit var keys: LinearLayout
    private lateinit var picks: LongPressPicks
    private val typed = mutableListOf<String>()
    private var on = true
    private var mayLearn = true

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java)
        val activity = controller.setup().get()
        picks = LongPressPicks.of(activity).apply { clear() }
        keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(keys) })
        keyboard = DynamicKeyboardView(activity) { ev -> ev.text?.let(typed::add) }.apply {
            style = KeyboardStyle(entrance = false, keyPreview = false)
            longPressOrder = PickedFirstOrder(picks, enabled = { on }, counting = { mayLearn })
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
    fun `with nothing picked, a long press keeps the key's own first option over the key`() {
        assertEquals("@", longPress("a"))
    }

    @Test
    fun `an option picked twice comes first, over the key`() {
        repeat(2) { picks.picked(PAGE, "a", "ä") }
        assertEquals("ä", longPress("a"))
    }

    @Test
    fun `turned off, the key's own order comes back, the counts kept`() {
        repeat(3) { picks.picked(PAGE, "a", "ä") }
        on = false
        assertEquals("@", longPress("a"))
        assertEquals(mapOf("ä" to 3), picks.counts(PAGE, "a"))
        on = true
        assertEquals("ä", longPress("a"))
    }

    @Test
    fun `the option typed is counted under the page and the key, so a few picks change the order`() {
        repeat(2) { picks.picked(PAGE, "a", "ä") }
        assertEquals("ä", longPress("a"))
        assertEquals(mapOf("ä" to 3), picks.counts(PAGE, "a"))
        // Picked more often than ä, the key's own first option takes its place back.
        repeat(4) { picks.picked(PAGE, "a", "@") }
        assertEquals("@", longPress("a"))
        assertEquals(mapOf("ä" to 3, "@" to 5), picks.counts(PAGE, "a"))
    }

    @Test
    fun `nothing is counted where the field may not learn, nor while the option is off`() {
        mayLearn = false
        longPress("a")
        on = false
        mayLearn = true
        longPress("a")
        assertEquals(emptyMap<String, Int>(), picks.counts(PAGE, "a"))
    }

    @Test
    fun `with Shift the option shows as a capital and counts as the small letter`() {
        repeat(2) { picks.picked(PAGE, "a", "ä") }
        keyboard.setAutoShift(true)
        assertEquals("Ä", longPress("a"))
        assertEquals(mapOf("ä" to 3), picks.counts(PAGE, "a"))
    }

    @Test
    fun `a cleared table gives the key's own order back`() {
        repeat(2) { picks.picked(PAGE, "a", "ä") }
        picks.clear()
        assertEquals("@", longPress("a"))
    }

    /** Holds the key labelled [label] past the long-press delay and lets go without moving; returns what it typed. */
    private fun longPress(label: String): String {
        val key = keyOf(label)
        val at = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(at, at, MotionEvent.ACTION_DOWN, key.width / 2f, key.height / 2f, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(LONG_PRESS_MS))
        val up = SystemClock.uptimeMillis()
        key.dispatchTouchEvent(MotionEvent.obtain(at, up, MotionEvent.ACTION_UP, key.width / 2f, key.height / 2f, 0))
        idle()
        return typed.removeLastOrNull() ?: error("the long press on $label typed nothing")
    }

    /** The touch surface of the key whose label shows [label]: the first child of the label's cell. */
    private fun keyOf(label: String): View {
        val tv = descendants(keys).filterIsInstance<TextView>().first { it.text.toString().equals(label, ignoreCase = true) }
        return (tv.parent as FrameLayout).getChildAt(0)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private companion object {
        /** The layout's name, which picks are counted under. */
        const val PAGE = "English"
        /** Past the keyboard's long-press delay (300 ms). */
        const val LONG_PRESS_MS = 400L
    }
}
