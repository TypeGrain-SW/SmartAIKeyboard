package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView.Item
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h740dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SuggestionPopupTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val picks = mutableListOf<Item>()
    private val strip = SuggestionStripView(activity).apply { onPick = { picks += it } }
    private val popup get() = shadowOf(activity.application).latestPopupWindow!!
    private val rows get() = descendants(popup.contentView).filterIsInstance<TextView>().toList()
    private val words = listOf(Item("predict"), Item("prediction", highlighted = true), Item("predictable"))
    private val downTime = SystemClock.uptimeMillis()

    init {
        activity.setContentView(FrameLayout(activity).apply {
            addView(strip, FrameLayout.LayoutParams(480, 96, Gravity.CENTER))
        })
        strip.show(words)
        idle()
    }

    private fun touch(action: Int, x: Float = 80f, y: Float = 40f) {
        val loc = IntArray(2).also { strip.getLocationOnScreen(it) }
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x + loc[0], y + loc[1], 0)
        event.offsetLocation(-loc[0].toFloat(), -loc[1].toFloat())
        strip.dispatchTouchEvent(event)
        event.recycle()
        idle()
    }

    private fun hold(x: Float = 80f) {
        touch(MotionEvent.ACTION_DOWN, x)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        assertTrue(strip.listShowing)
    }

    @Test
    fun fullLabelsInOrderAndAccessibleFromSpokenSlot() {
        for (labels in listOf(
            listOf("«предсказываеш»", "предсказываешь", "предсказывают", "предсказывает"),
            listOf("«internationaly»", "internationally", "internationalization"),
            listOf("«ההסתברוית»", "ההסתברויות", "ההסתברותית"),
        )) {
            strip.show(labels.mapIndexed { i, label -> Item(label.trim('«', '»'), label, highlighted = i == 1) })
            idle()
            val slot = strip.getChildAt(0)
            assertTrue(slot.createAccessibilityNodeInfo().actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK && !it.label.isNullOrEmpty() })
            assertTrue(slot.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
            idle()
            assertEquals(labels, rows.map { it.text.toString() })
            assertEquals(labels, rows.map { it.contentDescription.toString() })
            assertTrue(rows[1].typeface.isBold)
            rows.forEach { row ->
                assertEquals(1, row.lineCount)
                assertEquals(0, row.layout.getEllipsisCount(0))
                assertEquals(row.text.length, row.layout.getLineEnd(0))
                assertTrue(row.layout.getLineWidth(0) <= row.layout.width)
                val side = if (labels[1].startsWith("ה")) Gravity.RIGHT else Gravity.LEFT
                assertEquals(side, Gravity.getAbsoluteGravity(row.gravity, row.layoutDirection) and Gravity.HORIZONTAL_GRAVITY_MASK)
            }
            strip.dismissList()
        }
    }

    @Test
    fun onlyOversizedWordShrinksAndSixRowsFit() {
        strip.applyTheme(Themes.PAPER, textScale = 1.25f)
        strip.show(words + listOf(Item("w".repeat(120)), Item("five"), Item("six"), Item("seven")))
        hold()
        assertEquals(6, rows.size)
        assertTrue(popup.width <= strip.rootView.width)
        assertTrue(rows[3].textSize < rows[0].textSize)
        assertEquals(45f, rows[0].textSize, 0.1f)
        assertEquals(120, rows[3].layout.getLineEnd(0))
        assertTrue(rows[3].layout.getLineWidth(0) <= rows[3].layout.width)
        touch(MotionEvent.ACTION_CANCEL)
        assertFalse(strip.listShowing)
        assertTrue(picks.isEmpty())
    }

    @Test
    fun slideAndReleasePicksExactlyOnce() {
        hold()
        val loc = IntArray(2).also { rows[2].getLocationOnScreen(it) }
        val anchor = IntArray(2).also { strip.getLocationOnScreen(it) }
        val x = loc[0] - anchor[0] + rows[2].width / 2f
        val y = loc[1] - anchor[1] + rows[2].height / 2f
        touch(MotionEvent.ACTION_MOVE, x, y)
        assertTrue(rows[2].isSelected)
        touch(MotionEvent.ACTION_MOVE, -500f, y)
        assertFalse(rows.any { it.isSelected })
        touch(MotionEvent.ACTION_UP, x, y)
        assertSame(words[2], picks.single())
        assertFalse(strip.listShowing)
    }

    @Test
    fun liftOverStripKeepsListForTapAndOutsideDismissesWithoutPick() {
        hold()
        touch(MotionEvent.ACTION_UP)
        assertTrue(strip.listShowing)
        assertTrue(picks.isEmpty())
        val outside = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_OUTSIDE, -5f, -5f, 0)
        popup.contentView.rootView.dispatchTouchEvent(outside)
        outside.recycle()
        idle()
        assertFalse(strip.listShowing)
        assertTrue(picks.isEmpty())
        hold()
        touch(MotionEvent.ACTION_UP)
        rows[1].performClick()
        assertSame(words[1], picks.single())
        assertFalse(strip.listShowing)
    }

    @Test
    fun redrawKeepsTheHoldOnlyForTheSameCandidates() {
        val slots = listOf(Item(""), words[1], Item(""))
        strip.show(slots)
        touch(MotionEvent.ACTION_DOWN)
        strip.show(slots)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        assertTrue(strip.listShowing)
        strip.show(words)
        touch(MotionEvent.ACTION_UP)
        assertFalse(strip.listShowing)
        assertTrue(picks.isEmpty())
    }

    @Test
    fun shortTapStillPicksAndBlankSlotCanOpenButStatusAndEmojiCannot() {
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_UP)
        assertSame(words.first(), picks.single())
        strip.show(listOf(Item(""), words[1], Item("")))
        hold()
        touch(MotionEvent.ACTION_UP)
        assertEquals(listOf(words[1].label), rows.map { it.text })
        strip.showStatus("Loading")
        assertFalse(strip.listShowing)
        assertFalse(strip.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        strip.show(words)
        strip.showEmoji("🌹")
        var emoji = ""
        strip.onEmoji = { emoji = it }
        idle()
        touch(MotionEvent.ACTION_DOWN, 460f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        assertFalse(strip.listShowing)
        touch(MotionEvent.ACTION_UP, 460f)
        assertEquals("🌹", emoji)
        assertEquals(1, picks.size)
    }
}
