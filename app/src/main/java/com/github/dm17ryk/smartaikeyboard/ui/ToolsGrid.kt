package com.github.dm17ryk.smartaikeyboard.ui

/**
 * How the tools panel lays out its tiles (#267): [columns] across, [rows] down, each row [tileHeight]
 * tall. Pure, so it can be tested; sizes are in whatever unit the caller uses (dp in the tests, px in
 * [ToolsGridView]).
 *
 * - **Columns** follow the width: as many tiles as fit at [MIN_TILE_WIDTH_SP] each, at most one per
 *   tool, then spread evenly over the rows they need (15 tools in 2 rows are 8 + 7, not 11 + 4). A
 *   phone held upright gets 4 columns, a phone turned 8, a small tablet 5, a large tablet turned one row of
 *   all 15.
 * - **Rows** share the height the panel has above its bottom bar: each gets an equal part, at most
 *   [MAX_TILE_HEIGHT_DP] and at least the smallest height a tile can have. When the rows still do not
 *   fit (a short window), the tiles keep that smallest height and the grid scrolls.
 */
data class ToolsGrid(val columns: Int, val rows: Int, val tileHeight: Int) {

    /** The rows' total height. */
    val height: Int get() = rows * tileHeight

    /** The rows are taller than [available]: the grid has to scroll to show the last of them. */
    fun scrolls(available: Int): Boolean = height > available

    companion object {
        /**
         * A tile is at least this wide, so its label ("Next language") keeps room on two lines at most,
         * words whole. In sp, as the labels are: a larger font gives fewer, wider tiles (80dp at 100%).
         */
        const val MIN_TILE_WIDTH_SP = 80

        /** A tile is at least this tall: its icon and a line of label, and well over a 48dp touch target. */
        const val MIN_TILE_HEIGHT_DP = 56

        /** A tile is at most this tall: in a tall panel the rows stop growing and leave room under them. */
        const val MAX_TILE_HEIGHT_DP = 84

        /** The space round the shape a tile draws, which keeps neighbouring tiles apart. */
        const val TILE_MARGIN_DP = 4

        /** The outline a pinned tile draws inside its shape. */
        const val TILE_OUTLINE_DP = 2

        /**
         * The room a tile keeps between the edges of its cell and its icon and label: the margin, the
         * outline and a little space inside it. A tile is its padding, so the height its content needs
         * (and so the smallest row) counts it, and the icon and label stay inside the drawn shape.
         */
        const val TILE_PADDING_DP = TILE_MARGIN_DP + TILE_OUTLINE_DP + 2

        /**
         * The grid for [count] tiles in a space [width] wide and [height] tall (the panel above its bottom
         * bar). A tile is at least [minTileWidth] wide where the width allows it, and between
         * [minTileHeight] and [maxTileHeight] tall; when [minTileHeight] is more than [maxTileHeight]
         * (a large font), [minTileHeight] wins.
         */
        fun of(
            count: Int,
            width: Int,
            height: Int,
            minTileWidth: Int = MIN_TILE_WIDTH_SP,
            minTileHeight: Int = MIN_TILE_HEIGHT_DP,
            maxTileHeight: Int = MAX_TILE_HEIGHT_DP,
        ): ToolsGrid {
            val columns = columns(count, width, minTileWidth)
            val rows = if (count <= 0) 0 else (count + columns - 1) / columns
            val share = if (rows == 0) maxTileHeight else height / rows
            val tileHeight = share.coerceAtMost(maxTileHeight).coerceAtLeast(minTileHeight)
            return ToolsGrid(columns, rows, tileHeight)
        }

        /**
         * How many tiles go across: as many as fit [width] at [minTileWidth] each (at least one, at most
         * [count]), then evened out so no row is much shorter than the others.
         */
        fun columns(count: Int, width: Int, minTileWidth: Int = MIN_TILE_WIDTH_SP): Int {
            if (count <= 0) return 1
            val fit = (width / minTileWidth.coerceAtLeast(1)).coerceIn(1, count)
            val rows = (count + fit - 1) / fit
            return (count + rows - 1) / rows
        }
    }
}
