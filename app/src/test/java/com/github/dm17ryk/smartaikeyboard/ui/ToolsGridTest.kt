package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.ime.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The tools panel's columns and rows (#267), in dp at the normal font size. The grid's width is the
 * screen's less 24dp (the keyboard's and the grid's side padding); its height is the panel above its
 * bottom bar less the grid's own padding: 214dp with the keyboard's usual height, on every screen.
 */
class ToolsGridTest {

    private val tools = Tool.entries.size

    @Test
    fun `a tile's padding keeps its icon and label inside the drawn shape and its outline`() {
        assertTrue(ToolsGrid.TILE_PADDING_DP > ToolsGrid.TILE_MARGIN_DP + ToolsGrid.TILE_OUTLINE_DP)
        // The smallest row still leaves the 28dp icon room in the drawn shape.
        assertTrue(ToolsGrid.MIN_TILE_HEIGHT_DP - 2 * ToolsGrid.TILE_PADDING_DP >= 28)
    }

    private fun grid(screenWidthDp: Int, heightDp: Int = USUAL_HEIGHT_DP) = ToolsGrid.of(tools, screenWidthDp - 24, heightDp)

    /** Every tool has a cell, and the rows hold no more than one short row. */
    private fun assertAllReachable(g: ToolsGrid) {
        assertTrue("$g holds $tools tools", g.columns * g.rows >= tools)
        assertTrue("$g has an empty row", g.columns * (g.rows - 1) < tools)
        assertTrue("$g tiles under 48dp", g.tileHeight >= 48)
    }

    @Test
    fun `fifteen tools, as the panel shows them`() {
        // With Fix errors and Punctuation (#289), Lens (#401) and the keyboard's modes (#1123).
        assertEquals(15, tools)
    }

    /**
     * 15 tools in 4 columns need 4 rows; at their smallest (56dp) they are 224dp, 10dp more than the
     * usual 214dp, so on a phone held upright, and in split screen, the last row is reached by scrolling.
     */
    @Test
    fun `a phone held upright, 4 columns, 4 rows of the smallest height that scroll a little`() {
        val g = grid(411)
        assertEquals(ToolsGrid(columns = 4, rows = 4, tileHeight = ToolsGrid.MIN_TILE_HEIGHT_DP), g)
        assertTrue(g.scrolls(USUAL_HEIGHT_DP))
        assertAllReachable(g)
    }

    @Test
    fun `a phone turned, 8 columns, 2 rows of full height`() {
        val g = grid(891)
        assertEquals(ToolsGrid(columns = 8, rows = 2, tileHeight = 84), g)
        assertFalse(g.scrolls(USUAL_HEIGHT_DP))
        assertAllReachable(g)
    }

    @Test
    fun `split screen 411x400 with the usual keyboard, 4 columns, 4 rows that scroll a little`() {
        val g = grid(411)
        assertEquals(ToolsGrid(columns = 4, rows = 4, tileHeight = ToolsGrid.MIN_TILE_HEIGHT_DP), g)
        assertTrue(g.scrolls(USUAL_HEIGHT_DP))
        assertAllReachable(g)
    }

    @Test
    fun `a lower keyboard, the rows shrink, then the grid scrolls`() {
        val lower = grid(891, heightDp = 130)
        assertEquals(ToolsGrid(columns = 8, rows = 2, tileHeight = 65), lower)
        assertFalse(lower.scrolls(130))
        val short = grid(891, heightDp = 100)
        assertEquals(ToolsGrid(columns = 8, rows = 2, tileHeight = ToolsGrid.MIN_TILE_HEIGHT_DP), short)
        assertTrue(short.scrolls(100))
        assertAllReachable(short)
    }

    @Test
    fun `a small tablet, 5 columns upright and 8 turned`() {
        // 7 fit across, but 7 + 7 + 1 would leave one tile alone: 5 + 5 + 5, in the usual height.
        val upright = grid(600)
        assertEquals(ToolsGrid(columns = 5, rows = 3, tileHeight = 71), upright)
        assertFalse(upright.scrolls(USUAL_HEIGHT_DP))
        assertAllReachable(upright)
        // 11 fit across, but 11 + 4 would leave four tiles alone: 8 + 7.
        val turned = grid(960)
        assertEquals(ToolsGrid(columns = 8, rows = 2, tileHeight = 84), turned)
        assertAllReachable(turned)
    }

    @Test
    fun `a large tablet, 8 columns upright, one row of 15 across the keyboard turned`() {
        val upright = grid(800)
        assertEquals(ToolsGrid(columns = 8, rows = 2, tileHeight = 84), upright)
        assertAllReachable(upright)
        val turned = grid(1280)
        assertEquals(ToolsGrid(columns = 15, rows = 1, tileHeight = 84), turned)
        assertTrue("tiles span the keyboard", (1280 - 24) / turned.columns >= 83)
        assertAllReachable(turned)
    }

    @Test
    fun `no window leaves a tool out or under the bottom bar`() {
        for (width in 200..1600 step 7) for (height in 0..400 step 13) {
            val g = grid(width, height)
            assertAllReachable(g)
            // Fits whenever the smallest rows fit; else it scrolls, never cut off without scrolling.
            assertEquals("$width x $height: $g", g.rows * ToolsGrid.MIN_TILE_HEIGHT_DP > height, g.scrolls(height))
            assertTrue("$width: tiles narrower than the minimum", g.columns == 1 || (width - 24) / g.columns >= ToolsGrid.MIN_TILE_WIDTH_SP)
        }
    }

    @Test
    fun `rows are evened out`() {
        // 10 fit across, but 10 + 1 would leave one tile alone: 6 + 5.
        assertEquals(6, ToolsGrid.columns(11, width = 800))
        assertEquals(4, ToolsGrid.columns(11, width = 400))
        assertEquals(11, ToolsGrid.columns(11, width = 2000))
    }

    @Test
    fun `a window narrower than a tile gets one column`() {
        assertEquals(1, ToolsGrid.columns(11, width = 50))
        assertEquals(ToolsGrid(columns = 1, rows = 11, tileHeight = ToolsGrid.MIN_TILE_HEIGHT_DP), ToolsGrid.of(11, 50, 100))
    }

    @Test
    fun `a label that needs more height than the usual largest row gets it, and the grid scrolls`() {
        val g = ToolsGrid.of(tools, 387, USUAL_HEIGHT_DP, minTileHeight = 90)
        assertEquals(90, g.tileHeight)
        assertTrue(g.scrolls(USUAL_HEIGHT_DP))
    }

    @Test
    fun `no tools, no rows`() {
        assertEquals(ToolsGrid(columns = 1, rows = 0, tileHeight = ToolsGrid.MAX_TILE_HEIGHT_DP), ToolsGrid.of(0, 400, 200))
    }

    private companion object {
        /** The panel above its bottom bar (222dp) less the grid's 4dp top and bottom padding. */
        const val USUAL_HEIGHT_DP = 214
    }
}
