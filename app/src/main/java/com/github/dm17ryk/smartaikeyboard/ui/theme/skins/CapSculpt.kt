package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.min

/**
 * Sculpted keycaps (#494): each row's cap has its own shape, as on a real sculpted keyboard, where the face
 * sits higher or lower on the cap from row to row. All values are shares of the key's height, so a cap keeps
 * its shape at every key size: [side] is the cap's side left and right of the face, [tops] the room above
 * the face and [lips] the cap's front below it, one per row from the top row of the page, the last one for
 * the bottom row (the space bar's). A page with more rows repeats the next to last one.
 */
data class CapSculpt(val side: Float, val tops: List<Float>, val lips: List<Float>) {
    init {
        require(tops.size == lips.size && tops.size >= 2) { "one top and one lip per row, at least two rows" }
    }

    /** The cap of row [row] (from the top) of a page of [rows] rows; a key in no row (-1) takes the home row's. */
    fun at(row: Int, rows: Int): SculptRow {
        val last = tops.lastIndex
        val i = when {
            row < 0 || rows <= 0 -> min(HOME_ROW, last - 1)
            row >= rows - 1 -> last
            else -> min(row, last - 1)
        }
        return SculptRow(side, tops[i], lips[i])
    }

    companion object {
        /** The home row on a page with a digit row: the row a key outside the keyboard (a panel's) looks like. */
        private const val HOME_ROW = 2

        /**
         * The sculpt of the mockups' sculpted caps (#480, #122): the face highest on the middle row, the
         * lips deepest on the top and bottom rows.
         */
        val ROWS = CapSculpt(
            side = 0.055f,
            tops = listOf(0.023f, 0.031f, 0.039f, 0.031f, 0.023f),
            lips = listOf(0.133f, 0.109f, 0.094f, 0.109f, 0.148f),
        )
    }
}

/** One row's cap of a [CapSculpt]: its side, the room above its face and its lip, as shares of the key's height. */
data class SculptRow(val side: Float, val top: Float, val lip: Float)
