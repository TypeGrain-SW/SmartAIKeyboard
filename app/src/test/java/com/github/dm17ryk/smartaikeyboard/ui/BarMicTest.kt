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
import com.github.dm17ryk.smartaikeyboard.ime.Tool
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

/** The microphone in Undo's place (#1281): when it is there, and that a mistaken tap neither listens nor undoes. */
@RunWith(RobolectricTestRunner::class)
class BarMicTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private var undone = 0
    private var listened = 0
    private val bar = ToolbarView(activity).apply {
        onUndo = { undone++ }
        onVoice = { listened++ }
        editingActions = { listOf(HoldPopup.Row("Paste", icon = R.drawable.ic_copy) { }) }
        applyTheme(Themes.GRAPHITE, longPressMs = 200)
    }
    private val button get() = bar.undoButton
    private val mic = activity.getString(R.string.tool_voice)
    private val undo = activity.getString(R.string.toolbar_undo_desc)
    private val noUndo = activity.getString(R.string.toolbar_undo_none_desc)

    init {
        activity.setContentView(FrameLayout(activity).apply { addView(bar, FrameLayout.LayoutParams(-1, 90, Gravity.CENTER)) })
        pass(1000)
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun touch(action: Int) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, button.width / 2f, button.height / 2f, 0)
        button.dispatchTouchEvent(event)
        event.recycle()
        idle()
    }

    private fun tap() {
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_UP)
    }

    private fun name() = button.contentDescription.toString()

    @Test
    fun `it stands there only while neither undo nor redo is possible`() {
        assertEquals(mic, name())
        assertTrue(button.isEnabled)
        bar.setUndoRedo(canUndo = true, canRedo = false)
        assertEquals(undo, name())
        bar.setUndoRedo(canUndo = false, canRedo = true)
        assertEquals(noUndo, name())
        bar.setUndoRedo(canUndo = false, canRedo = false)
        assertEquals(mic, name())
        pass(1000)
        tap()
        assertEquals(1, listened)
        assertEquals(0, undone)
    }

    @Test
    fun `without voice typing it is the greyed Undo of before`() {
        bar.onVoice = null
        assertEquals(noUndo, name())
        pass(1000)
        tap()
        assertEquals(0, listened + undone)
    }

    @Test
    fun `it is as large as Undo, at the same place`() {
        fun place() = listOf(button.left, button.top, button.right, button.bottom)
        idle()
        val asMic = place()
        bar.setUndoRedo(canUndo = true, canRedo = false)
        idle()
        assertEquals(asMic, place())
    }

    @Test
    fun `taps too many on Undo never listen`() {
        bar.setUndoRedo(canUndo = true, canRedo = false)
        pass(1000)
        bar.onUndo = { undone++; bar.setUndoRedo(canUndo = false, canRedo = false) }
        // Longer than the wait as a whole: every tap of the row starts the wait anew.
        repeat(8) {
            tap()
            pass(400)
        }
        assertEquals(1, undone)
        assertEquals(0, listened)
        assertEquals(noUndo, name())
        pass(ToolbarView.MIC_AFTER_UNDO_MS)
        assertEquals(mic, name())
    }

    @Test
    fun `a screen reader's clicks too many on Undo never listen`() {
        bar.setUndoRedo(canUndo = true, canRedo = false)
        pass(1000)
        bar.onUndo = { undone++; bar.setUndoRedo(canUndo = false, canRedo = false) }
        repeat(5) {
            button.performClick()
            pass(1000)
        }
        assertEquals(1, undone)
        assertEquals(0, listened)
        pass(ToolbarView.MIC_AFTER_UNDO_MS)
        assertEquals(mic, name())
    }

    @Test
    fun `while voice typing is open it stays the microphone, whatever was written`() {
        bar.onVoice = { listened++; bar.setActive(if (listened % 2 == 1) Tool.VOICE else null, toolsPanelOpen = false) }
        tap()
        bar.setUndoRedo(canUndo = true, canRedo = false)
        pass(3000)
        assertEquals(mic, name())
        tap() // closes the panel
        assertEquals(2, listened)
        assertEquals(undo, name())
        tap() // a double tap's second half
        assertEquals("what was said stays", 0, undone)
        // Opened in the middle of a text, where Undo stands: Undo stays.
        bar.setActive(Tool.VOICE, toolsPanelOpen = false)
        assertEquals(undo, name())
    }

    @Test
    fun `a tap right after the change does nothing`() {
        bar.setUndoRedo(canUndo = true, canRedo = false)
        tap()
        button.performClick() // a screen reader's
        assertEquals(0, undone + listened)
        pass(ToolbarView.CHANGE_GUARD_MS)
        bar.setUndoRedo(canUndo = false, canRedo = false)
        tap()
        assertEquals(0, undone + listened)
        pass(ToolbarView.CHANGE_GUARD_MS)
        tap()
        assertEquals(1, listened)
    }

    @Test
    fun `it never changes under a finger`() {
        touch(MotionEvent.ACTION_DOWN)
        bar.setUndoRedo(canUndo = true, canRedo = false)
        assertEquals(mic, name())
        touch(MotionEvent.ACTION_UP)
        assertEquals(1, listened)
        assertEquals(0, undone)
        assertEquals(undo, name())
        pass(1000)
        touch(MotionEvent.ACTION_DOWN)
        bar.setUndoRedo(canUndo = false, canRedo = false)
        pass(50)
        assertFalse(name() == mic)
        touch(MotionEvent.ACTION_UP)
        assertEquals(1, listened)
    }

    @Test
    fun `holding it opens Undo's menu and never listens`() {
        touch(MotionEvent.ACTION_DOWN)
        pass(250)
        assertTrue(bar.menuShowing)
        touch(MotionEvent.ACTION_UP)
        pass(1000)
        assertEquals(0, listened)
        bar.dismissMenu()
        bar.editingActions = { emptyList() }
        touch(MotionEvent.ACTION_DOWN)
        pass(250)
        touch(MotionEvent.ACTION_UP)
        pass(1000)
        assertEquals("a hold with nothing to offer", 0, listened)
    }

    @Test
    fun `a screen reader hears its name, once for each change, and is not spoken over`() {
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_NONE, button.accessibilityLiveRegion)
        // The name as it is after each refresh of the bar: never Undo's in between.
        val node = AccessibilityNodeInfo.obtain()
        button.onInitializeAccessibilityNodeInfo(node)
        assertEquals(mic, node.contentDescription)
        assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK && it.label == activity.getString(R.string.undo_menu_more) })
        val before = button.contentDescription
        bar.setActive(null, toolsPanelOpen = true)
        bar.setActive(null, toolsPanelOpen = false)
        assertTrue("named anew without a change", before == button.contentDescription)
        button.performClick()
        assertEquals(1, listened)
    }
}
