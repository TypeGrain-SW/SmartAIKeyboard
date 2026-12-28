package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.min

/**
 * The outlines added for the hexagon and fantasy skins (#482, #484): [KeyOutline.HEX_KEY] and
 * [KeyOutline.HONEYCOMB], the hand-drawn [KeyOutline.ROUGH] and the stone [KeyOutline.CHIPPED]. Pure
 * Kotlin, like [OutlineGeometry], and like it every outline stays inside the box it is given.
 */
internal object CraftOutlines {
    /** A hexagon key's points, as a share of its width, at most this share of its height. */
    const val HEX_POINT = 0.29f
    private const val HEX_POINT_MAX_OF_HEIGHT = 1f / 2.2f
    /** Above this width-to-height ratio a hexagon key lies on its side, pointed at its ends. */
    private const val HEX_LONG_ASPECT = 1.05f
    /** A long hexagon's points, as a share of its height. */
    private const val HEX_LONG_POINT = 0.3f

    /** A hand-drawn frame's corner and how far its edges wander, as shares of the shorter side. */
    private const val ROUGH_CORNER = 0.08f
    private const val ROUGH_JITTER = 0.018f
    /** Where the points along each edge of a hand-drawn frame sit, as shares of the edge. */
    private val ROUGH_STEPS = floatArrayOf(0.25f, 0.5f, 0.75f)

    /** A stone's chips, as shares of the shorter side, and how uneven each chip's two cuts are. */
    private const val CHIP_MIN = 0.05f
    private const val CHIP_SPREAD = 0.10f
    private const val CHIP_SKEW = 0.35f

    /** The search for the box a legend may use: start, step (shares of the shorter side). */
    private const val INNER_START = 0.02f
    private const val INNER_STEP = 0.01f
    private const val INNER_MAX = 0.45f
    private const val BOX_SAMPLES = 6

    /** Whether a hexagon key [w] x [h] lies on its side, pointed at its ends ([OutlineGeometry.wide]). */
    fun long(w: Float, h: Float): Boolean = w > h * HEX_LONG_ASPECT

    /** [outline] in the box [l], [t], [r], [b]; a hexagon key long ([long]) where [wide]. */
    fun shape(
        outline: KeyOutline, l: Float, t: Float, r: Float, b: Float, seed: Int, wide: Boolean = long(r - l, b - t),
    ): OutlineShape.Polygon = when (outline) {
        KeyOutline.HEX_KEY, KeyOutline.HONEYCOMB -> hex(l, t, r, b, wide)
        KeyOutline.ROUGH -> rough(l, t, r, b, seed)
        KeyOutline.CHIPPED -> chipped(l, t, r, b, seed)
        KeyOutline.PLATE -> {
            val s = min(r - l, b - t) * 0.085f
            OutlineShape.Polygon(floatArrayOf(
                l + s, t, r - s, t, r, t + s, r, b - s,
                r - s, b, l + s, b, l, b - s, l, t + s,
            ), smooth = false)
        }
        KeyOutline.FITTED -> fitted(l, t, r, b, seed)
        else -> error("$outline is not a craft outline")
    }

    fun innerBox(outline: KeyOutline, l: Float, t: Float, r: Float, b: Float, out: FloatArray, seed: Int, wide: Boolean = long(r - l, b - t)) {
        fun set(x0: Float, y0: Float, x1: Float, y1: Float) { out[0] = x0; out[1] = y0; out[2] = x1; out[3] = y1 }
        val w = r - l
        val h = b - t
        when (outline) {
            KeyOutline.HEX_KEY, KeyOutline.HONEYCOMB ->
                if (wide) longPoint(w, h).let { set(l + it, t, r - it, b) }
                else hexPoint(w, h).let { set(l, t + it, r, b - it) }
            else -> {
                // The least inset, in steps, whose box lies inside this key's own outline.
                val poly = shape(outline, l, t, r, b, seed)
                val mids = if (poly.smooth) midpoints(poly.points) else null
                val s = min(w, h)
                var d = s * INNER_START
                while (d < s * INNER_MAX && !boxInside(poly.points, mids, l + d, t + d, r - d, b - d)) d += s * INNER_STEP
                set(l + d, t + d, r - d, b - d)
            }
        }
    }

    /** One to three slant cuts. Leave the other corners flush with their neighbours. */
    private fun fitted(l: Float, t: Float, r: Float, b: Float, seed: Int): OutlineShape.Polygon {
        val rng = SeededRandom(seed)
        val s = min(r - l, b - t)
        val count = 1 + (rng.next() * 2).toInt() + (rng.next() * 2).toInt()
        val order = intArrayOf(0, 1, 2, 3)
        val x = FloatArray(4)
        val y = FloatArray(4)
        for (i in 0 until count) {
            val j = i + (rng.next() * (4 - i)).toInt()
            val corner = order[j]
            order[j] = order[i]
            x[corner] = s * (0.05f + rng.next() * 0.13f)
            y[corner] = s * (0.09f + rng.next() * 0.19f)
        }
        return OutlineShape.Polygon(floatArrayOf(
            l + x[0], t, r - x[1], t, r, t + y[1], r, b - y[2],
            r - x[2], b, l + x[3], b, l, b - y[3], l, t + y[0],
        ), smooth = false)
    }

    /** How tall a standing hexagon key's points are. */
    fun hexPoint(w: Float, h: Float): Float = min(w * HEX_POINT, h * HEX_POINT_MAX_OF_HEIGHT)

    private fun longPoint(w: Float, h: Float): Float = min(h * HEX_LONG_POINT, w / 4f)

    private fun hex(l: Float, t: Float, r: Float, b: Float, long: Boolean): OutlineShape.Polygon {
        val w = r - l
        val h = b - t
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        val pts = if (long) {
            val d = longPoint(w, h)
            floatArrayOf(l, cy, l + d, t, r - d, t, r, cy, r - d, b, l + d, b)
        } else {
            val c = hexPoint(w, h)
            floatArrayOf(cx, t, r, t + c, r, b - c, cx, b, l, b - c, l, t + c)
        }
        return OutlineShape.Polygon(pts, smooth = false)
    }

    /**
     * A rounded rectangle drawn by hand: its corners and a few points along each edge, each moved across
     * the edge by up to the jitter, round a rectangle set in by the jitter, so it stays in the box. Drawn
     * smooth, through the points' midpoints, so the corners round and the edges wander gently.
     */
    private fun rough(l: Float, t: Float, r: Float, b: Float, seed: Int): OutlineShape.Polygon {
        val rng = SeededRandom(seed)
        val s = min(r - l, b - t)
        val j = s * ROUGH_JITTER
        val rc = s * ROUGH_CORNER
        val corners = floatArrayOf(l + j, t + j, r - j, t + j, r - j, b - j, l + j, b - j)
        val pts = ArrayList<Float>()
        fun wobble() = (rng.next() * 2f - 1f) * j
        for (i in 0 until 4) {
            val ax = corners[2 * i]; val ay = corners[2 * i + 1]
            val bx = corners[(2 * i + 2) % 8]; val by = corners[(2 * i + 3) % 8]
            val len = kotlin.math.hypot(bx - ax, by - ay)
            val ux = (bx - ax) / len; val uy = (by - ay) / len
            // The corner, then the points along the edge to the next corner.
            pts += (ax + wobble()).coerceIn(l, r); pts += (ay + wobble()).coerceIn(t, b)
            val along = floatArrayOf(rc / len) + ROUGH_STEPS + floatArrayOf(1f - rc / len)
            for (f in along) {
                val n = wobble()
                pts += (ax + ux * len * f - uy * n).coerceIn(l, r)
                pts += (ay + uy * len * f + ux * n).coerceIn(t, b)
            }
        }
        return OutlineShape.Polygon(pts.toFloatArray(), smooth = true)
    }

    /** A block whose four corners are chipped off, each by its own amount and slant. */
    private fun chipped(l: Float, t: Float, r: Float, b: Float, seed: Int): OutlineShape.Polygon {
        val rng = SeededRandom(seed)
        val s = min(r - l, b - t)
        fun cut(): Pair<Float, Float> {
            val c = s * (CHIP_MIN + CHIP_SPREAD * rng.next())
            val skew = 1f + (rng.next() * 2f - 1f) * CHIP_SKEW
            return c * skew to c / skew
        }
        val (a1, a2) = cut(); val (b1, b2) = cut(); val (c1, c2) = cut(); val (d1, d2) = cut()
        return OutlineShape.Polygon(
            floatArrayOf(
                l + a1, t, r - b1, t, r, t + b2, r, b - c2, r - c1, b, l + d1, b, l, b - d2, l, t + a2,
            ),
            smooth = false,
        )
    }

    private fun boxInside(points: FloatArray, mids: FloatArray?, x0: Float, y0: Float, x1: Float, y1: Float): Boolean {
        if (x1 <= x0 || y1 <= y0) return false
        for (i in 0..BOX_SAMPLES) {
            val f = i / BOX_SAMPLES.toFloat()
            val x = x0 + (x1 - x0) * f
            val y = y0 + (y1 - y0) * f
            for ((px, py) in listOf(x to y0, x to y1, x0 to y, x1 to y)) {
                if (!OutlineGeometry.inPolygon(points, px, py)) return false
                if (mids != null && !OutlineGeometry.inPolygon(mids, px, py)) return false
            }
        }
        return true
    }

    private fun midpoints(p: FloatArray): FloatArray {
        val n = p.size / 2
        return FloatArray(p.size) { k ->
            val i = k / 2
            val j = (i + 1) % n
            (p[2 * i + k % 2] + p[2 * j + k % 2]) / 2f
        }
    }
}
