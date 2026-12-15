package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.Tools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Undo and Redo at the end of the toolbar (#367): in every state of the bar, greyed out and said so
 * while there is nothing to take back, and never pushing the pinned tools off a narrow phone.
 */
@RunWith(RobolectricTestRunner::class)
class ToolbarUndoRedoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val toolbar = ToolbarView(context).apply {
        setSuggestions(TextView(context))
        setPinned(Tools.DEFAULT_PINNED)
    }
    private val undoDesc = context.getString(R.string.toolbar_undo_desc)
    private val redoDesc = context.getString(R.string.toolbar_redo_desc)

    private fun children(): List<View> = (0 until toolbar.childCount).map { toolbar.getChildAt(it) }

    private fun button(description: String): ImageView =
        children().filterIsInstance<ImageView>().single { it.contentDescription?.startsWith(description) == true }

    private fun assertUndoRedoLast(state: String) {
        val last = children().takeLast(2).map { it.contentDescription.toString() }
        assertTrue("$state: Undo and Redo are not the last two: $last", last[0].startsWith(undoDesc) && last[1].startsWith(redoDesc))
    }

    @Test
    fun `undo and redo end the bar in every state`() {
        assertUndoRedoLast("collapsed")
        toolbar.setTyping(true)
        assertUndoRedoLast("typing")
        toolbar.setTyping(false)
        val grid = children().single { it.contentDescription == "Show tools" }
        grid.performClick()
        assertUndoRedoLast("tool row")
        toolbar.collapse()
        toolbar.showNotice("Fixed · Undo", "Fixed. Tap to undo")
        assertUndoRedoLast("notice")
        toolbar.showNotice(null, null)
        toolbar.setGrouped(false)
        assertUndoRedoLast("tools not grouped")
        toolbar.setTyping(true)
        assertUndoRedoLast("tools not grouped, typing")
    }

    @Test
    fun `greyed out and said so while there is nothing to undo or redo`() {
        val undo = button(undoDesc)
        val redo = button(redoDesc)
        assertFalse(undo.isEnabled)
        assertFalse(redo.isEnabled)
        assertEquals(context.getString(R.string.toolbar_undo_none_desc), undo.contentDescription)
        assertEquals(context.getString(R.string.toolbar_redo_none_desc), redo.contentDescription)
        val node = AccessibilityNodeInfo.obtain()
        undo.onInitializeAccessibilityNodeInfo(node)
        assertFalse("TalkBack hears a disabled Undo", node.isEnabled)

        toolbar.setUndoRedo(canUndo = true, canRedo = false)
        assertTrue(undo.isEnabled)
        assertFalse(redo.isEnabled)
        assertEquals(undoDesc, undo.contentDescription)
        assertTrue(
            "a greyed-out button is drawn lighter",
            android.graphics.Color.alpha(redo.imageTintList!!.defaultColor) < android.graphics.Color.alpha(undo.imageTintList!!.defaultColor),
        )
    }

    @Test
    fun `a tap undoes or redoes only while it can`() {
        var undos = 0
        var redos = 0
        toolbar.onUndo = { undos++ }
        toolbar.onRedo = { redos++ }
        button(undoDesc).performClick()
        button(redoDesc).performClick()
        assertEquals(0, undos + redos)
        toolbar.setUndoRedo(canUndo = true, canRedo = true)
        button(undoDesc).performClick()
        button(redoDesc).performClick()
        assertEquals(1, undos)
        assertEquals(1, redos)
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp")
    fun `on a 360dp phone the tool row keeps every pinned tool next to undo and redo`() {
        for (grouped in listOf(true, false)) {
            toolbar.setGrouped(grouped)
            if (grouped) children().single { it.contentDescription == "Show tools" }.performClick()
            val width = (360 * context.resources.displayMetrics.density).toInt()
            toolbar.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY))
            toolbar.layout(0, 0, width, 100)
            val shown = children().filter { it.visibility != View.GONE }
            // The tool row has room for all five (#463); the bar of tools not grouped, which also keeps room
            // for the clipboard chip, leaves the last ones to the tools panel when they would get too narrow.
            val pins = Tools.DEFAULT_PINNED.mapNotNull { tool -> shown.singleOrNull { it.contentDescription == tool.description(context) } }
            if (grouped) assertEquals(Tools.DEFAULT_PINNED.size, pins.size)
            assertTrue("grouped=$grouped: no pinned tool shown", pins.isNotEmpty())
            for (v in shown) assertTrue("grouped=$grouped: ${v.contentDescription} runs off the bar", v.right <= width && v.left >= 0)
            val minPx = 32 * context.resources.displayMetrics.density
            for (p in pins) assertTrue("grouped=$grouped: ${p.contentDescription} is only ${p.width}px wide", p.width >= minPx)
            toolbar.collapse()
        }
    }

    @Test
    fun `right to left, undo and redo end the bar on the left`() {
        toolbar.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val width = (400 * context.resources.displayMetrics.density).toInt()
        toolbar.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(100, MeasureSpec.EXACTLY))
        toolbar.layout(0, 0, width, 100)
        val undo = button(undoDesc)
        val redo = button(redoDesc)
        assertEquals(0, redo.left - toolbar.paddingLeft)
        assertEquals(redo.right, undo.left)
        assertTrue(children().filter { it !== undo && it !== redo && it.visibility == View.VISIBLE }.all { it.left >= undo.right })
    }
}
