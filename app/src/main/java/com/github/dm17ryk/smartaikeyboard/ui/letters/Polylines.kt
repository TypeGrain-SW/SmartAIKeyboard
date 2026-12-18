package com.github.dm17ryk.smartaikeyboard.ui.letters

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A polyline in glyph pixels: [x] and [y] of each point. */
internal class Pts(val x: DoubleArray, val y: DoubleArray) {
    val size: Int get() = x.size

    fun reversed(): Pts = Pts(x.reversedArray(), y.reversedArray())

    /** Interleaved x, y as the drawing takes them. */
    fun toFloats(): FloatArray = FloatArray(2 * size) { i -> (if (i % 2 == 0) x[i / 2] else y[i / 2]).toFloat() }

    companion object {
        fun of(xy: FloatArray): Pts = Pts(DoubleArray(xy.size / 2) { xy[2 * it].toDouble() }, DoubleArray(xy.size / 2) { xy[2 * it + 1].toDouble() })

        fun of(points: List<DoubleArray>): Pts = Pts(DoubleArray(points.size) { points[it][0] }, DoubleArray(points.size) { points[it][1] })
    }
}

/**
 * The polyline tools the letter styles are drawn with (#487), ported from the prototype the styles were
 * designed in (Python with numpy); each keeps that one's behaviour, so the letters look as they did there.
 */
internal object Polylines {
    /** Douglas-Peucker with [tol] in pixels, as scikit-image's approximate_polygon (distance to the segment). */
    fun simplify(p: Pts, tol: Double): Pts {
        val n = p.size
        if (n <= 2 || tol <= 0.0) return p
        val keep = BooleanArray(n).also { it[0] = true; it[n - 1] = true }
        val stack = ArrayDeque<IntArray>().apply { addLast(intArrayOf(0, n - 1)) }
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            if (b - a < 2) continue
            var worst = -1
            var worstD = tol
            for (i in a + 1 until b) {
                val d = segmentDistance(p.x[i], p.y[i], p.x[a], p.y[a], p.x[b], p.y[b])
                if (d > worstD) { worstD = d; worst = i }
            }
            if (worst < 0) continue
            keep[worst] = true
            stack.addLast(intArrayOf(worst, b))
            stack.addLast(intArrayOf(a, worst))
        }
        val idx = (0 until n).filter { keep[it] }
        return Pts(DoubleArray(idx.size) { p.x[idx[it]] }, DoubleArray(idx.size) { p.y[idx[it]] })
    }

    private fun segmentDistance(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val inside = (px - ax) * dx + (py - ay) * dy > 0 && -((px - bx) * dx + (py - by) * dy) > 0
        return if (inside) abs((px - ax) * dy - (py - ay) * dx) / hypot(dx, dy)
        else min(hypot(px - ax, py - ay), hypot(px - bx, py - by))
    }

    /** The stroke simplified with [tol]; at least its two ends. */
    fun prepare(st: SkeletonStroke, tol: Double): Pts {
        val p = Pts.of(st.pts)
        val out = simplify(p, tol)
        return if (out.size >= 2) out else Pts(doubleArrayOf(p.x[0], p.x[p.size - 1]), doubleArrayOf(p.y[0], p.y[p.size - 1]))
    }

    fun cumlen(p: Pts): DoubleArray {
        val c = DoubleArray(p.size)
        for (i in 1 until p.size) c[i] = c[i - 1] + hypot(p.x[i] - p.x[i - 1], p.y[i] - p.y[i - 1])
        return c
    }

    fun length(p: Pts): Double = if (p.size > 1) cumlen(p).last() else 0.0

    /** numpy's interp: [s] along [c] into [v], clamped to the ends. */
    private fun interp(s: Double, c: DoubleArray, v: DoubleArray): Double {
        if (s <= c[0]) return v[0]
        if (s >= c.last()) return v.last()
        var i = 1
        while (c[i] < s) i++
        // numpy takes the last of equal positions; c[i] >= s > c[i - 1] here, so the segment is non-empty.
        val f = (s - c[i - 1]) / (c[i] - c[i - 1])
        return v[i - 1] + f * (v[i] - v[i - 1])
    }

    fun pointAt(p: Pts, c: DoubleArray, s: Double): DoubleArray = doubleArrayOf(interp(s, c, p.x), interp(s, c, p.y))

    /** The part of [p] between arc lengths [s0] and [s1]. */
    fun subPath(p: Pts, c: DoubleArray, s0: Double, s1: Double): Pts {
        val out = ArrayList<DoubleArray>()
        out += pointAt(p, c, s0)
        for (i in 0 until p.size) if (c[i] > s0 && c[i] < s1) out += doubleArrayOf(p.x[i], p.y[i])
        out += pointAt(p, c, s1)
        return Pts.of(out)
    }

    /** Points [step] apart along [p] (evenly spread, both ends kept). */
    fun resample(p: Pts, step: Double): Pts {
        val c = cumlen(p)
        val total = c.last()
        val n = max(2, (total / step).toInt() + 1)
        val x = DoubleArray(n)
        val y = DoubleArray(n)
        for (i in 0 until n) {
            val s = total * i / (n - 1)
            x[i] = interp(s, c, p.x)
            y[i] = interp(s, c, p.y)
        }
        return Pts(x, y)
    }

    /** Unit normals (the tangent turned a quarter), tangents as numpy's gradient takes them. */
    fun normals(p: Pts): Pts {
        val n = p.size
        val nx = DoubleArray(n)
        val ny = DoubleArray(n)
        for (i in 0 until n) {
            val (a, b, k) = when {
                n < 2 -> Triple(0, 0, 1.0)
                i == 0 -> Triple(0, 1, 1.0)
                i == n - 1 -> Triple(n - 2, n - 1, 1.0)
                else -> Triple(i - 1, i + 1, 0.5)
            }
            var tx = (p.x[b] - p.x[a]) * k
            var ty = (p.y[b] - p.y[a]) * k
            val len = max(hypot(tx, ty), 1e-9)
            tx /= len
            ty /= len
            nx[i] = -ty
            ny[i] = tx
        }
        return Pts(nx, ny)
    }

    /**
     * p0 -> p1 as legs along the two nearest allowed directions ([step] radians apart), ending exactly at
     * p1. The minor leg is split in halves at both ends (minor/2, major, minor/2) so mirrored strokes stay
     * mirrored (V, W, M); a minor leg up to [minLeg] would only make a notch, so then it stays straight.
     */
    fun snapSegment(x0: Double, y0: Double, x1: Double, y1: Double, step: Double, minLeg: Double, out: MutableList<DoubleArray>) {
        val dx = x1 - x0
        val dy = y1 - y0
        if (hypot(dx, dy) < 1e-6) return
        val k = floor(atan2(dy, dx) / step)
        val u1x = cos(k * step)
        val u1y = sin(k * step)
        val u2x = cos((k + 1) * step)
        val u2y = sin((k + 1) * step)
        val det = u1x * u2y - u2x * u1y
        val s = (dx * u2y - u2x * dy) / det
        val t = (u1x * dy - dx * u1y) / det
        val bigFirst = s >= t
        val big = if (bigFirst) s else t
        val small = if (bigFirst) t else s
        val bx = if (bigFirst) u1x else u2x
        val by = if (bigFirst) u1y else u2y
        val sx = if (bigFirst) u2x else u1x
        val sy = if (bigFirst) u2y else u1y
        if (small <= minLeg) { out += doubleArrayOf(x1, y1); return }
        val fx = x0 + sx * small / 2
        val fy = y0 + sy * small / 2
        out += doubleArrayOf(fx, fy)
        out += doubleArrayOf(fx + bx * big, fy + by * big)
        out += doubleArrayOf(x1, y1)
    }

    /** [pts] without points that go on straight or lie within half a pixel of the last one kept. */
    fun dropCollinear(pts: List<DoubleArray>): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        out += pts[0]
        for (i in 1 until pts.size - 1) {
            val ax = pts[i][0] - out.last()[0]
            val ay = pts[i][1] - out.last()[1]
            val bx = pts[i + 1][0] - pts[i][0]
            val by = pts[i + 1][1] - pts[i][1]
            if (hypot(ax, ay) < 0.5) continue
            val straight = abs(ax * by - ay * bx) < 1e-3 * hypot(ax, ay) * max(hypot(bx, by), 1e-9) && ax * bx + ay * by > 0
            if (straight) continue
            out += pts[i]
        }
        out += pts.last()
        return out
    }

    /**
     * [p] along [dirs] directions only. With [keepLong] (Block), a segment at least that long whose
     * direction is more than [keepAngle] radians off every allowed one keeps its own direction: snapped,
     * the slanted strokes of V and W would turn into the steps of a U.
     */
    fun snap(p: Pts, dirs: Int, sw: Double, keepLong: Double = Double.MAX_VALUE, keepAngle: Double = 0.0): Pts {
        val step = 2 * Math.PI / dirs
        val minLeg = max(0.75, SNAP_MIN_LEG * sw)
        val out = ArrayList<DoubleArray>()
        out += doubleArrayOf(p.x[0], p.y[0])
        for (i in 0 until p.size - 1) {
            val dx = p.x[i + 1] - p.x[i]
            val dy = p.y[i + 1] - p.y[i]
            if (hypot(dx, dy) >= keepLong) {
                val a = atan2(dy, dx)
                val off = abs((a / step - Math.rint(a / step)) * step)
                if (off > keepAngle) { out += doubleArrayOf(p.x[i + 1], p.y[i + 1]); continue }
            }
            snapSegment(p.x[i], p.y[i], p.x[i + 1], p.y[i + 1], step, minLeg, out)
        }
        return if (out.size > 1) Pts.of(dropCollinear(out)) else p
    }

    /** A regular [n]-gon of radius [r] around (cx, cy), its first corner at angle [rot]. */
    fun regularPoly(cx: Double, cy: Double, r: Double, n: Int, rot: Double): Pts =
        Pts(DoubleArray(n) { cx + r * cos(rot + 2 * Math.PI * it / n) }, DoubleArray(n) { cy + r * sin(rot + 2 * Math.PI * it / n) })

    /** Snapped jogs shorter than this (x stroke width) are dropped. */
    private const val SNAP_MIN_LEG = 0.3
}
