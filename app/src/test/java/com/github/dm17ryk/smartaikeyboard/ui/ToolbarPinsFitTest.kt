package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.ime.Tools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The open tool row with five pinned tools (#463): the pins are narrower ([ToolbarView.PIN_DP]), so all
 * five fit on a phone next to X, More, Hide, Undo and Redo; on a narrower window the last ones that would
 * get narrower than [ToolbarView.MIN_PIN_DP] leave the row, and More (the tools panel) still has them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ToolbarPinsFitTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val density = context.resources.displayMetrics.density
    private val toolbar = ToolbarView(context).apply { setPinned(Tools.DEFAULT_PINNED) }

    private fun dp(v: Int) = (density * v).toInt()

    private fun children(): List<View> = (0 until toolbar.childCount).map { toolbar.getChildAt(it) }

    private fun pin(tool: Tool): View = children().single { it.contentDescription == tool.description(context) }

    private fun openRow(widthDp: Int) {
        children().single { it.contentDescription == "Show tools" }.performClick()
        val width = dp(widthDp)
        toolbar.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(44), MeasureSpec.EXACTLY))
        toolbar.layout(0, 0, width, dp(44))
    }

    @Test
    fun `on a phone all five pinned tools are on the row, Clipboard last`() {
        openRow(411)
        val pins = Tools.DEFAULT_PINNED.map { pin(it) }
        for (p in pins) {
            assertEquals("${p.contentDescription} hidden", View.VISIBLE, p.visibility)
            assertTrue("${p.contentDescription} is only ${p.width}px", p.width >= dp(ToolbarView.MIN_PIN_DP))
        }
        assertEquals(Tool.CLIPBOARD, Tools.DEFAULT_PINNED.last())
        // In order, side by side, and nothing runs off the bar.
        pins.zipWithNext().forEach { (a, b) -> assertEquals(a.right, b.left) }
        for (v in children().filter { it.visibility == View.VISIBLE }) assertTrue("${v.contentDescription} runs off", v.right <= dp(411))
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun `on a 320dp window the last pinned tool is left to More, the others keep a usable width`() {
        openRow(320)
        val shown = Tools.DEFAULT_PINNED.filter { pin(it).visibility == View.VISIBLE }
        assertEquals(Tools.DEFAULT_PINNED.dropLast(1), shown)
        for (t in shown) assertTrue("${t.name} is only ${pin(t).width}px", pin(t).width >= dp(ToolbarView.MIN_PIN_DP))
        for (v in children().filter { it.visibility == View.VISIBLE }) assertTrue("${v.contentDescription} runs off", v.right <= dp(320))
        // More is still on the row: the tools panel has every tool.
        assertEquals(View.VISIBLE, children().single { it.contentDescription == "All tools" }.visibility)
    }

    @Test
    fun `a pinned tool left out comes back when the window is wide again`() {
        openRow(300)
        assertEquals(View.GONE, pin(Tool.CLIPBOARD).visibility)
        val width = dp(411)
        toolbar.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(44), MeasureSpec.EXACTLY))
        toolbar.layout(0, 0, width, dp(44))
        assertEquals(View.VISIBLE, pin(Tool.CLIPBOARD).visibility)
    }

    @Test
    fun `pinsThatFit keeps every pin that gets at least the narrowest width`() {
        // Room for all at their width.
        assertEquals(5, pinsThatFit(listOf(52, 52, 28, 28, 28), pin = 40, count = 5, room = 400, minPin = 32))
        // Close and More narrow first, so the pins keep 40.
        assertEquals(5, pinsThatFit(listOf(52, 52, 28, 28, 28), pin = 40, count = 5, room = 379, minPin = 32))
        // 288px: five would get 29 each, four get 34.
        assertEquals(4, pinsThatFit(listOf(52, 52, 28, 28, 28), pin = 40, count = 5, room = 288, minPin = 32))
        // No room at all: none.
        assertEquals(0, pinsThatFit(listOf(52, 52, 28, 28, 28), pin = 40, count = 5, room = 100, minPin = 32))
        assertEquals(0, pinsThatFit(emptyList(), pin = 40, count = 0, room = 400, minPin = 32))
    }
}
