package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class SpaceSwipeControllerTest {
    private val keys = mutableListOf<SpecialKey>()
    private val languages = mutableListOf<Int>()
    private var ticks = 0

    private fun spaceBar(enabled: Boolean = true, lines: Boolean = true): View {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val bar = View(activity)
        activity.setContentView(bar)
        SpaceSwipeController(
            spaceView = bar,
            langBubble = LangSwipeBubble(activity),
            peekProvider = { null },
            onSwitchLang = { languages.add(it) },
            onSendSpace = { keys.add(SpecialKey.SPACE) },
            feedback = { _, kind -> if (kind == HapticFeedbackConstants.CLOCK_TICK) ticks++ },
            onMoveCursor = if (enabled) { key -> keys.add(key) } else null,
            onSpaceLabelOffset = {},
            onSpaceLabelReset = {},
            cursorStepPx = 11,
            cursorLinePx = 48,
            cursorLines = { lines },
            switchThresholdPx = 48,
            startSwipeThresholdPx = 6,
        ).attach()
        return bar
    }

    private fun View.touch(action: Int, x: Int = 0, y: Int = 0) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, x.toFloat(), y.toFloat(), 0)
        dispatchTouchEvent(event)
        event.recycle()
    }

    private fun hold() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))

    @Test
    fun `a hold starts at the last finger position and ticks once per arrow even in a batch`() {
        val bar = spaceBar()
        bar.touch(MotionEvent.ACTION_DOWN)
        bar.touch(MotionEvent.ACTION_MOVE, 4, 24)
        hold()
        bar.touch(MotionEvent.ACTION_MOVE, 4, -72)
        bar.touch(MotionEvent.ACTION_MOVE, 26, -72)
        bar.touch(MotionEvent.ACTION_UP, 26, -72)
        assertEquals(listOf(SpecialKey.CURSOR_UP, SpecialKey.CURSOR_UP, SpecialKey.CURSOR_RIGHT, SpecialKey.CURSOR_RIGHT), keys)
        assertEquals(4, ticks)
        assertTrue(languages.isEmpty())
    }

    @Test
    fun `release after a stationary hold sends one space and cancellation sends none`() {
        val bar = spaceBar()
        bar.touch(MotionEvent.ACTION_DOWN)
        hold()
        bar.touch(MotionEvent.ACTION_UP)
        bar.touch(MotionEvent.ACTION_DOWN)
        hold()
        bar.touch(MotionEvent.ACTION_CANCEL)
        assertEquals(listOf(SpecialKey.SPACE), keys)
        assertEquals(0, ticks)
    }

    @Test
    fun `in a field of one line a vertical slide neither ticks nor eats the space`() {
        val bar = spaceBar(lines = false)
        bar.touch(MotionEvent.ACTION_DOWN)
        hold()
        bar.touch(MotionEvent.ACTION_MOVE, 2, -96)
        bar.touch(MotionEvent.ACTION_UP, 2, -96)
        assertEquals(listOf(SpecialKey.SPACE), keys)
        assertEquals(0, ticks)
    }

    @Test
    fun `disabled cursor leaves both axes to the usual space and language gestures`() {
        val bar = spaceBar(enabled = false)
        bar.touch(MotionEvent.ACTION_DOWN)
        hold()
        bar.touch(MotionEvent.ACTION_MOVE, 0, 96)
        bar.touch(MotionEvent.ACTION_UP, 0, 96)
        bar.touch(MotionEvent.ACTION_DOWN)
        hold()
        bar.touch(MotionEvent.ACTION_MOVE, -60)
        bar.touch(MotionEvent.ACTION_UP, -60)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(SpecialKey.SPACE), keys)
        assertEquals(listOf(1), languages)
        assertEquals(0, ticks)
    }

    @Test
    fun `a quick horizontal swipe cancels the hold and switches language only on release`() {
        val bar = spaceBar()
        bar.touch(MotionEvent.ACTION_DOWN)
        bar.touch(MotionEvent.ACTION_MOVE, 60)
        hold()
        assertTrue(languages.isEmpty())
        bar.touch(MotionEvent.ACTION_MOVE, 72)
        bar.touch(MotionEvent.ACTION_UP, 72)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(-1), languages)
        assertTrue(keys.isEmpty())
        assertEquals(0, ticks)
    }
}
