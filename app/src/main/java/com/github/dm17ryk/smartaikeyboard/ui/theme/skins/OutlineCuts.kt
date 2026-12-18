package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.min

/**
 * The cut outlines of #478 and #483 (see [KeyOutline.CUT] and [KeyOutline.NOTCHES]): a key's rectangle with
 * some of its corners cut off, and for [notches] small notches in its edges, each key's own by its seed.
 * Pure Kotlin, so it is tested on the JVM; every point stays inside the box.
 */
internal object OutlineCuts {
    /** How often a corner of a [KeyOutline.CUT] key is cut. */
    private const val CUT_CHANCE = 0.75f
    /** A cut's run along the top or bottom edge, and down the side, as shares of the shorter side. */
    private const val CUT_ACROSS_MIN = 0.15f
    private const val CUT_ACROSS_MAX = 0.42f
    private const val CUT_DOWN_MIN = 0.10f
    private const val CUT_DOWN_MAX = 0.30f

    /** The corner cuts a [KeyOutline.NOTCHES] key picks from, as shares of its shorter side. */
    private val NOTCH_CORNERS = floatArrayOf(0f, 0.18f, 0.3f)
    private const val TOP_NOTCH_CHANCE = 0.6f
    private const val SIDE_NOTCH_CHANCE = 0.5f
    /** The top notch's width and depth, as shares of the key's width and height. */
    private const val TOP_NOTCH_W = 0.16f
    private const val TOP_NOTCH_D = 0.05f
    /** How far the top notch keeps from the cut corners, as a share of the width. */
    private const val TOP_NOTCH_MARGIN = 0.08f
    /** A side notch's height and depth, as shares of the key's height and width (the depth at most [SIDE_NOTCH_D] of its height). */
    private const val SIDE_NOTCH_H = 0.12f
    private const val SIDE_NOTCH_D = 0.06f

    /** A faceted shard: the rectangle with up to four corners cut at slants of their own. */
    fun cut(l: Float, t: Float, r: Float, b: Float, seed: Int): OutlineShape.Polygon {
        val rng = SeededRandom(seed)
        val m = min(r - l, b - t)
        // Per corner, clockwise from the top left: how far the cut runs across and down (0 for none).
        val across = FloatArray(4)
        val down = FloatArray(4)
        for (i in 0 until 4) {
            if (rng.next() < CUT_CHANCE) {
                across[i] = m * (CUT_ACROSS_MIN + (CUT_ACROSS_MAX - CUT_ACROSS_MIN) * rng.next())
                down[i] = m * (CUT_DOWN_MIN + (CUT_DOWN_MAX - CUT_DOWN_MIN) * rng.next())
            }
        }
        val p = Points()
        p.corner(l, t + down[0], l + across[0], t)
        p.corner(r - across[1], t, r, t + down[1])
        p.corner(r, b - down[2], r - across[2], b)
        p.corner(l + across[3], b, l, b - down[3])
        return OutlineShape.Polygon(p.toArray(), smooth = false)
    }

    /** A circuit-like plate: some corners cut, a notch in the top edge and in either side, by the seed. */
    fun notches(l: Float, t: Float, r: Float, b: Float, seed: Int): OutlineShape.Polygon {
        val rng = SeededRandom(seed)
        val w = r - l
        val h = b - t
        val m = min(w, h)
        val c = FloatArray(4) { NOTCH_CORNERS[(rng.next() * NOTCH_CORNERS.size).toInt().coerceAtMost(NOTCH_CORNERS.lastIndex)] * m }
        if (c.all { it == 0f }) c[(rng.next() * 4).toInt().coerceAtMost(3)] = NOTCH_CORNERS.last() * m
        val p = Points()
        p.add(l + c[0], t)
        if (rng.next() < TOP_NOTCH_CHANCE) {
            val nw = w * TOP_NOTCH_W
            val nd = h * TOP_NOTCH_D
            val lo = l + c[0] + w * TOP_NOTCH_MARGIN
            val hi = r - c[1] - nw - nd - w * TOP_NOTCH_MARGIN
            val nx = lo + (hi - lo) * rng.next()
            // A key too narrow for the notch between its cut corners keeps a straight top.
            if (hi >= lo) { p.add(nx, t); p.add(nx + nd, t + nd); p.add(nx + nw, t + nd); p.add(nx + nw + nd, t) }
        }
        p.add(r - c[1], t); p.add(r, t + c[1])
        val side = min(w * SIDE_NOTCH_D, h * SIDE_NOTCH_D)
        val nh = h * SIDE_NOTCH_H
        if (rng.next() < SIDE_NOTCH_CHANCE) {
            val ny = maxOf(t + c[1], minOf(t + h * (0.4f + 0.2f * rng.next()), b - c[2] - nh - side))
            if (ny + nh + side <= b - c[2]) { p.add(r, ny); p.add(r - side, ny + side); p.add(r - side, ny + nh); p.add(r, ny + nh + side) }
        }
        p.add(r, b - c[2]); p.add(r - c[2], b); p.add(l + c[3], b); p.add(l, b - c[3])
        if (rng.next() < SIDE_NOTCH_CHANCE) {
            val ny = minOf(t + maxOf(h * (0.3f + 0.2f * rng.next()), c[0] + h * 0.05f), b - c[3] - nh - side)
            if (ny >= t + c[0]) { p.add(l, ny + nh + side); p.add(l + side, ny + nh); p.add(l + side, ny + side); p.add(l, ny) }
        }
        p.add(l, t + c[0])
        return OutlineShape.Polygon(p.toArray(), smooth = false)
    }

    /** Points in order, a point equal to the last one left out (an uncut corner gives one point, not two). */
    private class Points {
        private val xy = ArrayList<Float>()

        fun add(x: Float, y: Float) {
            val n = xy.size
            if (n >= 2 && xy[n - 2] == x && xy[n - 1] == y) return
            xy += x; xy += y
        }

        fun corner(x0: Float, y0: Float, x1: Float, y1: Float) { add(x0, y0); add(x1, y1) }

        fun toArray(): FloatArray {
            // The last point may be the first again (a corner left whole at the start).
            if (xy.size >= 4 && xy[0] == xy[xy.size - 2] && xy[1] == xy[xy.size - 1]) { xy.removeAt(xy.size - 1); xy.removeAt(xy.size - 1) }
            return xy.toFloatArray()
        }
    }
}
