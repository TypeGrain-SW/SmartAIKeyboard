package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.Tools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Hide, Undo and Redo at the toolbar's end are compact (#388): narrower than the other buttons and close
 * together, the width they save going to the suggestions or the chip; on a narrow screen the wide
 * buttons give up room first.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ToolbarCompactEndTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val density = context.resources.displayMetrics.density
    private val suggestions = TextView(context)
    private val toolbar = ToolbarView(context).apply {
        setSuggestions(suggestions)
        setPinned(Tools.DEFAULT_PINNED)
    }
    private val hideDesc = "Hide keyboard"
    private val undoDesc = context.getString(R.string.toolbar_undo_none_desc)
    private val redoDesc = context.getString(R.string.toolbar_redo_none_desc)

    private fun dp(v: Int) = (density * v).toInt()

    private fun children(): List<View> = (0 until toolbar.childCount).map { toolbar.getChildAt(it) }

    private fun child(description: String): View = children().single { it.contentDescription == description }

    private fun lay(widthDp: Int, heightPx: Int = 100) {
        val width = dp(widthDp)
        toolbar.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(heightPx, MeasureSpec.EXACTLY))
        toolbar.layout(0, 0, width, heightPx)
    }

    @Test
    fun `hide undo and redo are compact and side by side, the other buttons keep their width`() {
        lay(411)
        val hide = child(hideDesc)
        val undo = child(undoDesc)
        val redo = child(redoDesc)
        for (b in listOf(hide, undo, redo)) assertEquals("${b.contentDescription}", dp(COMPACT_DP), b.width)
        assertEquals(hide.right, undo.left)
        assertEquals(undo.right, redo.left)
        assertEquals(dp(BUTTON_DP), child("Show tools").width)
    }

    @Test
    fun `the suggestions get the width the compact end saves`() {
        toolbar.setTyping(true)
        lay(411)
        // Typing, tools grouped: grabber, suggestions, grid, Undo, Redo.
        val shown = children().filter { it.visibility != View.GONE }
        val fixed = shown.filter { it !== suggestions }.sumOf { it.width }
        assertEquals(dp(411) - toolbar.paddingLeft - toolbar.paddingRight - fixed, suggestions.width)
        assertEquals(dp(COMPACT_DP), child(undoDesc).width)
        assertEquals(dp(COMPACT_DP), child(redoDesc).width)
    }

    @Test
    fun `the clipboard chip gets the width the compact end saves`() {
        toolbar.showClip("copied", "Paste 6 characters")
        lay(411)
        val clip = child("Paste 6 characters")
        val grabber = children().first()
        // Collapsed: grabber, chip, grid, Hide, Undo, Redo (the emoji chip is gone).
        val expected = dp(411) - toolbar.paddingLeft - toolbar.paddingRight - grabber.width - dp(BUTTON_DP) - 3 * dp(COMPACT_DP)
        assertEquals(expected, clip.width)
    }

    @Test
    fun `each compact button is hit over the bar's whole height, with no touch delegate reaching a neighbour`() {
        lay(411, heightPx = dp(48))
        for (b in listOf(child(hideDesc), child(undoDesc), child(redoDesc))) {
            assertEquals("${b.contentDescription}", dp(48), b.height)
            assertNull("${b.contentDescription}", b.touchDelegate)
        }
        assertNull(toolbar.touchDelegate)
    }

    @Test
    fun `tool row, right to left, the compact end is mirrored on the left`() {
        child("Show tools").performClick()
        toolbar.layoutDirection = View.LAYOUT_DIRECTION_RTL
        lay(411)
        val hide = child(hideDesc)
        val undo = child(undoDesc)
        val redo = child(redoDesc)
        assertEquals(toolbar.paddingLeft, redo.left)
        assertEquals(redo.right, undo.left)
        assertEquals(undo.right, hide.left)
        for (b in listOf(hide, undo, redo)) assertEquals(dp(COMPACT_DP), b.width)
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun `on a 320dp phone with every pin the wide buttons narrow first and nothing runs off`() {
        toolbar.setGrouped(false)
        lay(320)
        val shown = children().filter { it.visibility != View.GONE }
        for (v in shown) assertTrue("${v.contentDescription} runs off the bar", v.left >= 0 && v.right <= dp(320))
        val compact = listOf(child(hideDesc), child(undoDesc), child(redoDesc))
        val pins = Tools.DEFAULT_PINNED.map { child(it.description(context)) }
        // A compact button is never wider than a pinned tool's button.
        for (c in compact) for (p in pins) assertTrue("${c.contentDescription} ${c.width} > ${p.contentDescription} ${p.width}", c.width <= p.width)
    }

    @Test
    fun `fitWidths keeps the widths that fit`() {
        assertEquals(listOf(52, 52, 40, 40), fitWidths(listOf(52, 52, 40, 40), 184))
        assertEquals(listOf(52, 40), fitWidths(listOf(52, 40), 1000))
    }

    @Test
    fun `fitWidths narrows the widest first, then all alike`() {
        // 2*52 + 2*40 = 184; 170 room: the 52s go to 45 each, the 40s stay.
        assertEquals(listOf(45, 45, 40, 40), fitWidths(listOf(52, 52, 40, 40), 170))
        // Less than the compact width for everyone: all share alike.
        assertEquals(listOf(35, 35, 35, 35), fitWidths(listOf(52, 52, 40, 40), 140))
        // Order is kept.
        assertEquals(listOf(40, 45, 40, 45), fitWidths(listOf(40, 52, 40, 52), 170))
    }

    @Test
    fun `fitWidths never goes past the room nor below one pixel`() {
        for (room in listOf(-10, 0, 3, 77, 150, 183, 184, 400)) {
            val out = fitWidths(listOf(52, 52, 52, 40, 40, 40), room)
            assertTrue("room=$room: $out", out.all { it >= 1 })
            if (room >= 6) assertTrue("room=$room: $out", out.sum() <= room)
        }
    }

    private companion object {
        const val BUTTON_DP = 52
        const val COMPACT_DP = 40
    }
}
