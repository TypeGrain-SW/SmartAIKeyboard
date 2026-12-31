package com.github.dm17ryk.smartaikeyboard.screenshots

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardMode
import com.github.dm17ryk.smartaikeyboard.ui.GapFrame
import com.github.dm17ryk.smartaikeyboard.ui.SpaceBarView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

data class SplitCase(val device: Device, val language: String) {
    override fun toString() = "${device.id}_$language"
}

/**
 * The split keyboard (#1123) as laid out: the halves reach the edges of the keys' area and line up from row to row,
 * a space bar on each, the middle letters twice, and Standard where the window is too narrow. No images.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SplitPlacementTest(private val case: SplitCase) {

    @Test
    fun `the halves are at the edges, line up, and have a space bar each`() {
        val look = if (case.language == "he") Look.RTL else Look.LIGHT
        applyScreen(case.device, look)
        KeyboardHarness(look).use { keyboard ->
            keyboard.start(case.language, mode = KeyboardMode.SPLIT)
            val rows = (0 until keyboard.keysContainer.childCount).map { keyboard.keysContainer.getChildAt(it) }
                .filterIsInstance<ViewGroup>().map { row -> (0 until row.childCount).map(row::getChildAt) }
            val bars = descendants(keyboard.keysContainer).filterIsInstance<SpaceBarView>().toList()
            val density = keyboard.input.resources.displayMetrics.density
            if (case.device == Device.PHONE) {
                assertEquals("too narrow: the standard keys", 1, bars.size)
                assertTrue(rows.all { row -> row.all { it is GapFrame } })
                return
            }
            assertEquals(2, bars.size)
            val gaps = rows.map { row -> row.single { it !is GapFrame } }
            assertEquals("the left halves end at one line", 1, gaps.map { it.left }.distinct().size)
            assertEquals("the right halves start at one line", 1, gaps.map { it.right }.distinct().size)
            assertTrue("a gap of ${gaps[0].width}px", gaps[0].width > 40 * density)
            for (row in rows) {
                assertEquals("at the left edge", 0, row.first().left - (row.first().parent as View).paddingLeft)
                val width = (row.last().parent as View).width
                assertEquals("at the right edge", width - (row.last().parent as View).paddingRight, row.last().right)
            }
            val reach = minOf(rows[1].first { it is GapFrame && it.width > 0 }.width, gaps[0].width / 2)
            for ((row, gap) in (0 until keyboard.keysContainer.childCount).mapNotNull { keyboard.keysContainer.getChildAt(it) as? ViewGroup }.zip(gaps)) {
                val cells = (0 until row.childCount).map(row::getChildAt).filterIsInstance<GapFrame>()
                val before = cells.single { it.right == gap.left }
                val after = cells.single { it.left == gap.right }
                // Just past a half's inner edge the press is that half's key; the middle of the gap types nothing.
                assertEquals(listOf(before), pressed(row, gap.left + 2f))
                assertEquals(listOf(after), pressed(row, gap.right - 2f))
                if (gap.width > 3 * reach) assertEquals(emptyList<View>(), pressed(row, (gap.left + gap.right) / 2f))
            }
            assertEquals(emptyList<String>(), LayoutChecks.keys(keyboard.keysContainer, density) + LayoutChecks.fitsWindow(keyboard.input))
        }
    }

    /** The cells of [row] whose key is down under a finger at [x]; the finger is then taken away. */
    private fun pressed(row: ViewGroup, x: Float): List<View> {
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, row.height / 2f, 0)
        row.dispatchTouchEvent(down)
        val cells = (0 until row.childCount).map(row::getChildAt).filter { cell -> cell is GapFrame && descendants(cell).any { it.isPressed } }
        down.action = MotionEvent.ACTION_CANCEL
        row.dispatchTouchEvent(down)
        down.recycle()
        return cells
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<SplitCase> =
            listOf(Device.PHONE, Device.PHONE_LAND, Device.TABLET7, Device.TABLET7_LAND, Device.TABLET10, Device.TABLET10_LAND)
                .flatMap { d -> listOf("en", "ru", "he").map { SplitCase(d, it) } }
    }
}
