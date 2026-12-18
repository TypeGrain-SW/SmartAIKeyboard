package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.max

/**
 * Keys that interlock in a honeycomb (#482, [KeyOutline.HONEYCOMB]). Pure Kotlin, tested on the JVM.
 *
 * Two rows of keys that are alike (as many keys, all as wide) interlock: they are staggered by half a key
 * against each other, a quarter each way, and the points of their hexagons reach into the gap between
 * them, each into the notch between two keys of the other row. A run of such rows staggers left, right,
 * left; a row with keys of other widths (the bottom row, or Shift and Delete wider than a letter) stays as
 * it is. A key at the end of a row that would stagger out of the keyboard gets narrower instead. Every
 * hexagon of the page is drawn a little narrower than its cell ([TRIM]), the rows that stay as they are too.
 *
 * Only the drawing moves: every key keeps its own cell to touch, and its keycap draws past it (see
 * [Interlock] and [reach]).
 */
object Honeycomb {
    /** How far a row staggers, as a share of the distance from one key to the next. */
    const val STAGGER = 0.25f

    /**
     * How much narrower than its cell every hexagon of the page is drawn, on each side, as a share of the
     * key's height: the cells are wider than a honeycomb's tall cells, so the hexagons stand a little apart.
     */
    const val TRIM = 0.03f

    /**
     * One key's place in a honeycomb. [stagger] is how far its row moves, as a share of the key pitch (its
     * width and the gap [gapX] beside it); the first key of a row ([first]) does not move its left edge out
     * of the keyboard, nor the last ([last]) its right edge. [up] and [down]: whether its point reaches into
     * the gap [gapY] above and below it, where the row next to it interlocks with it.
     */
    data class Interlock(
        val stagger: Float,
        val gapX: Int,
        val gapY: Int,
        val first: Boolean,
        val last: Boolean,
        val up: Boolean,
        val down: Boolean,
    )

    /** A row of keys as the honeycomb sees it: how many, and whether they are all alike. */
    data class Row(val keys: Int, val alike: Boolean)

    /**
     * Each row's keys' interlock, in order. A row that does not interlock gets a [stagger] of 0 and reaches
     * neither up nor down: its hexagons only stand as far apart as the others ([TRIM]). The last row (the
     * bottom row of the keyboard) never interlocks.
     */
    fun plan(rows: List<Row>, gapX: Int, gapY: Int): List<List<Interlock>> {
        val n = rows.size
        fun can(j: Int) = j in 0 until n - 1 && rows[j].alike && rows[j].keys > 0
        val link = BooleanArray(n) { j -> can(j) && can(j + 1) && rows[j].keys == rows[j + 1].keys }
        val result = ArrayList<List<Interlock>>(n)
        var inChain = 0
        for (j in 0 until n) {
            val up = j > 0 && link[j - 1]
            val down = link[j]
            val stagger = when {
                !up && !down -> { inChain = 0; 0f }
                // Left, right, left down a run of rows: neighbours are half a key apart.
                else -> (if (inChain % 2 == 0) -STAGGER else STAGGER).also { inChain++ }
            }
            val keys = rows[j].keys
            result += List(keys) { i -> Interlock(stagger, gapX, gapY, first = i == 0, last = i == keys - 1, up = up, down = down) }
        }
        return result
    }

    /**
     * Where a keycap [w] x [h] px with [interlock] draws, against its own cell, written to [out]: how far its
     * left and right edges move (right is positive), and how far it reaches above and below its cell.
     */
    fun reach(interlock: Interlock, w: Float, h: Float, out: FloatArray) {
        val shift = interlock.stagger * (w + interlock.gapX)
        val trim = TRIM * h
        out[0] = (if (interlock.first && shift < 0f) 0f else shift) + trim
        out[2] = (if (interlock.last && shift > 0f) 0f else shift) - trim
        // The points close the gap between the rows down to the gap beside a key, so the space round every
        // key is about as wide (the slanted edges of the two rows lie side by side).
        val point = CraftOutlines.hexPoint(w - 2f * trim, h)
        val o = max(0f, (interlock.gapY + point - interlock.gapX - 2f * trim) / 2f)
        out[1] = if (interlock.up) o else 0f
        out[3] = if (interlock.down) o else 0f
    }
}
