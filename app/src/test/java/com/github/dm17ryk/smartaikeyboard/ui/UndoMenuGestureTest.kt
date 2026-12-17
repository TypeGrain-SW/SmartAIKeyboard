package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class UndoMenuGestureTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private var taps = 0
    private var picks = 0
    private val toolbar = ToolbarView(activity).apply {
        onUndo = { taps++ }
        editingActions = { listOf(HoldPopup.Row("Copy", icon = R.drawable.ic_copy) { picks++ }) }
        applyTheme(Themes.GRAPHITE, longPressMs = 200)
    }
    private val undo get() = toolbar.getChildAt(toolbar.childCount - 1)
    private val popup get() = shadowOf(activity.application).latestPopupWindow!!
    private val downTime = SystemClock.uptimeMillis()

    init {
        activity.setContentView(FrameLayout(activity).apply {
            addView(toolbar, FrameLayout.LayoutParams(-1, 90, Gravity.CENTER))
        })
        idle()
    }

    private fun touch(action: Int, at: View = undo) {
        val loc = IntArray(2).also { at.getLocationOnScreen(it) }
        val anchor = IntArray(2).also { undo.getLocationOnScreen(it) }
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
            loc[0] + at.width / 2f, loc[1] + at.height / 2f, 0)
        event.offsetLocation(-anchor[0].toFloat(), -anchor[1].toFloat())
        undo.dispatchTouchEvent(event)
        event.recycle()
        idle()
    }

    @Test
    fun tapHoldAndSlide() {
        toolbar.setUndoRedo(canUndo = true, canRedo = true)
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_UP)
        assertEquals(1, taps)
        touch(MotionEvent.ACTION_DOWN)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(210))
        assertTrue(toolbar.menuShowing)
        touch(MotionEvent.ACTION_MOVE, popup.contentView)
        touch(MotionEvent.ACTION_UP, popup.contentView)
        assertEquals(1, picks)
        assertEquals(1, taps)
        assertFalse(toolbar.menuShowing)
    }

    @Test
    fun holdWithoutItemsNeverUndoes() {
        toolbar.setUndoRedo(canUndo = true, canRedo = false)
        touch(MotionEvent.ACTION_DOWN)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(210))
        touch(MotionEvent.ACTION_UP)
        assertTrue(toolbar.menuShowing)
        toolbar.dismissMenu()
        toolbar.editingActions = { emptyList() }
        touch(MotionEvent.ACTION_DOWN)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(210))
        touch(MotionEvent.ACTION_UP)
        assertFalse(toolbar.menuShowing)
        assertEquals(0, taps + picks)
    }

    @Test
    fun talkBackAndOutsideTap() {
        val node = undo.createAccessibilityNodeInfo()
        assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
        val more = node.actionList.single { it.label == "More editing actions" }
        assertTrue(undo.performAccessibilityAction(more.id, null))
        idle()
        val outside = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_OUTSIDE, -5f, -5f, 0)
        popup.contentView.rootView.dispatchTouchEvent(outside)
        outside.recycle()
        idle()
        assertFalse(toolbar.menuShowing)
        assertEquals(0, taps + picks)
    }
}
