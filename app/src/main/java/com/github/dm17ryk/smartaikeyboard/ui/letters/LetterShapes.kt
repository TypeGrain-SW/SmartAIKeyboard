package com.github.dm17ryk.smartaikeyboard.ui.letters

import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** An open or [closed] line through [pts] (x, y pairs), drawn [GlyphShape.lineWidth] wide. */
class GlyphLine(val pts: FloatArray, val closed: Boolean)

/**
 * A letter drawn in a style (#487), in glyph pixels around the middle of its baseline: [fills] are
 * polygons (x, y pairs), each turned clockwise on screen so overlapping ones add up; [discs] and [rings]
 * are x, y, radius triplets, a ring [ringWidth] wide inside its radius; [lines] are drawn [lineWidth]
 * wide with flat ends and round corners.
 */
class GlyphShape(
    val fills: List<FloatArray>,
    val discs: FloatArray,
    val rings: FloatArray,
    val ringWidth: Float,
    val lines: List<GlyphLine>,
    val lineWidth: Float,
)

/**
 * The letter styles' drawing (#487): each turns a letter's centre line into shapes. Widths and
 * lengths are multiples of the font's stroke width, so every script is drawn alike.
 */
object LetterShapes {
    /** [skeleton] of [letter] in [style]; null for [LetterStyle.NORMAL], which is the font. */
    fun of(skeleton: Skeleton, style: LetterStyle, letter: String): GlyphShape? = when (style) {
        LetterStyle.NORMAL -> null
        LetterStyle.DIAL -> dial(skeleton)
        LetterStyle.BLADE -> blade(skeleton)
        LetterStyle.BLOCK -> block(skeleton)
        LetterStyle.CIRCUIT -> circuit(skeleton)
        LetterStyle.ORGANIC -> organic(skeleton, letter)
        LetterStyle.RINGS -> RingGlyphs.shape(letter)
    }

    private class Builder {
        val fills = ArrayList<FloatArray>()
        val discs = ArrayList<Float>()
        val rings = ArrayList<Float>()
        val lines = ArrayList<GlyphLine>()

        fun fill(p: Pts) {
            if (p.size >= 3) fills += clockwise(p.toFloats())
        }

        fun disc(x: Double, y: Double, r: Double, into: MutableList<Float> = discs) {
            into += x.toFloat(); into += y.toFloat(); into += r.toFloat()
        }

        fun build(ringWidth: Double = 0.0, lineWidth: Double = 0.0) =
            GlyphShape(fills, discs.toFloatArray(), rings.toFloatArray(), ringWidth.toFloat(), lines, lineWidth.toFloat())
    }

    /** [xy] turned clockwise on screen (positive area with y down), so overlapping polygons add up. */
    internal fun clockwise(xy: FloatArray): FloatArray {
        var area = 0.0
        val n = xy.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            area += xy[2 * i].toDouble() * xy[2 * j + 1] - xy[2 * j].toDouble() * xy[2 * i + 1]
        }
        if (area >= 0) return xy
        return FloatArray(xy.size) { k -> xy[2 * (n - 1 - k / 2) + k % 2] }
    }

    private fun points(xy: FloatArray, each: (Double, Double) -> Unit) {
        for (i in 0 until xy.size / 2) each(xy[2 * i].toDouble(), xy[2 * i + 1].toDouble())
    }

    // ------------------------------------------------------------------ DIAL ---

    /** Short straight ticks along 12 directions, at most [DIAL_MAX_TICKS] (Ж, Ш, W would be a crowd). */
    private fun dial(sk: Skeleton): GlyphShape {
        val sw = sk.sw.toDouble()
        val b = Builder()
        val snapped = sk.strokes.map { it to Polylines.snap(Polylines.prepare(it, 2.0), DIAL_DIRS, sw) }
        var period = DIAL_PERIOD
        var dashes: List<Pts>
        while (true) {
            dashes = snapped.flatMap { (st, p) -> dashSegments(p, st, sw, period) }
            if (dashes.size <= DIAL_MAX_TICKS || period > DIAL_MAX_STRETCH * DIAL_PERIOD) break
            period *= DIAL_STRETCH
        }
        dashes.forEach { b.lines += GlyphLine(it.toFloats(), closed = false) }
        points(sk.dots) { x, y -> b.fill(Polylines.regularPoly(x, y, 0.62 * sw, 3, -PI / 2)) }
        return b.build(lineWidth = DIAL_WIDTH * sw)
    }

    private fun dashSegments(p: Pts, st: SkeletonStroke, sw: Double, period: Double): List<Pts> {
        val c = Polylines.cumlen(p)
        val total = c.last()
        val jg = DIAL_JOINT_GAP * sw
        val gap = DIAL_GAP * sw
        var s0 = if (st.start == StrokeEnd.JOINT) jg else 0.0
        var s1 = total - if (st.end == StrokeEnd.JOINT) jg else 0.0
        if (s1 - s0 < 0.6 * sw) { s0 = 0.0; s1 = total }
        val span = s1 - s0
        fun gaps(k: Int) = if (st.closed) k else k - 1
        var n = max(1, Math.rint(span / (period * sw)).toInt())
        while (n > 1 && (span - gaps(n) * gap) / n < DIAL_MIN_FRAC * total) n--
        if (n == 1 && st.closed) n = 2
        val dash = (span - gaps(n) * gap) / n
        return (0 until n).map { i ->
            val a = s0 + i * (dash + gap)
            Polylines.subPath(p, c, a, a + dash)
        }
    }

    // ----------------------------------------------------------------- BLADE ---

    /** Each stroke a blade from its root (a joint, else its top end) tapering to a hooked tip. */
    private fun blade(sk: Skeleton): GlyphShape {
        val sw = sk.sw.toDouble()
        val b = Builder()
        // Thin enough to keep the smallest counter (a, e, в) open.
        var width = BLADE_WIDTH * sw
        if (sk.counter > 0) width = min(width, 2 * BLADE_LOOP * (sk.counter + sw / 2))
        for (st in sk.strokes) {
            val p = Polylines.resample(orientForBlade(Polylines.prepare(st, 0.8), st), 1.0)
            b.fill(bladePolygon(p, sw, width, short = Polylines.length(p) < BLADE_SHORT * sw))
        }
        points(sk.dots) { x, y ->
            b.fill(Pts(doubleArrayOf(x, x + 0.45 * sw, x, x - 0.45 * sw), doubleArrayOf(y - 0.9 * sw, y, y + 0.9 * sw, y)))
        }
        return b.build()
    }

    /** The thick end at a joint; otherwise the stroke starts at its top-most (then left-most) end. */
    private fun orientForBlade(p: Pts, st: SkeletonStroke): Pts {
        if (st.closed || st.start != st.end) return if (st.start != StrokeEnd.FREE || st.closed) p else p.reversed()
        val fx = p.x[0]; val fy = p.y[0]
        val lx = p.x[p.size - 1]; val ly = p.y[p.size - 1]
        val lastFirst = ly < fy - 2 || (kotlin.math.abs(ly - fy) <= 2 && lx < fx)
        return if (lastFirst) p.reversed() else p
    }

    /**
     * The blade around [p]: [width] at the root, tapering, hooked sideways near the tip. A [short] stroke
     * (the bar of ז, the foot of ג) is narrower, hooks less and keeps some width most of its length, so it
     * stays a bar instead of a thorn.
     */
    private fun bladePolygon(p: Pts, sw: Double, width0: Double, short: Boolean): Pts {
        val n = p.size
        val len = Polylines.length(p)
        var width = width0
        var hookK = 1.0
        if (short) {
            width = min(width, max(0.8 * sw, 0.5 * len))
            hookK = len / (BLADE_SHORT * sw)
        }
        val nrm = Polylines.normals(p)
        val lx = DoubleArray(n); val ly = DoubleArray(n)
        val rx = DoubleArray(n); val ry = DoubleArray(n)
        for (i in 0 until n) {
            val t = if (n > 1) i.toDouble() / (n - 1) else 0.0
            var w = width * max(1 - t, 0.0).pow(BLADE_TAPER) + 0.05 * sw
            if (short) w = max(w, BLADE_MIN * sw * ((1 - t) / 0.25).coerceIn(0.0, 1.0))
            val hook = hookK * BLADE_HOOK * sw * ((t - 0.7) / 0.3).coerceIn(0.0, 1.0).pow(2)
            val cx = p.x[i] + nrm.x[i] * hook
            val cy = p.y[i] + nrm.y[i] * hook
            lx[i] = cx + nrm.x[i] * w / 2; ly[i] = cy + nrm.y[i] * w / 2
            rx[n - 1 - i] = cx - nrm.x[i] * w / 2; ry[n - 1 - i] = cy - nrm.y[i] * w / 2
        }
        return Pts(lx + rx, ly + ry)
    }

    // ----------------------------------------------------------------- BLOCK ---

    /** Heavy bars along 8 directions, their free ends cut at 45 degrees, octagons at the corners. */
    private fun block(sk: Skeleton): GlyphShape {
        val sw = sk.sw.toDouble()
        val b = Builder()
        // Half the bar's width, thin enough to keep the smallest counter (a, e, 8, B) open.
        var h = BLOCK_WIDTH * sw / 2
        if (sk.counter > 0) h = min(h, BLOCK_LOOP * (sk.counter + sw / 2))
        val octa = h / cos(PI / 8)
        for (st in sk.strokes) {
            val p = Polylines.snap(Polylines.prepare(st, 3.5), 8, sw, BLOCK_STRAIGHT_LEN * sw, Math.toRadians(BLOCK_STRAIGHT_DEG))
            val last = p.size - 2
            for (i in 0 until p.size - 1) {
                val cut0 = i == 0 && st.start == StrokeEnd.FREE
                val cut1 = i == last && st.end == StrokeEnd.FREE
                b.fill(blockQuad(p.x[i], p.y[i], p.x[i + 1], p.y[i + 1], h, cut0, cut1))
            }
            val joins = ArrayList<Int>()
            for (i in 1 until p.size - 1) joins += i
            if (st.start != StrokeEnd.FREE) joins += 0
            if (st.end != StrokeEnd.FREE) joins += p.size - 1
            joins.forEach { b.fill(Polylines.regularPoly(p.x[it], p.y[it], octa, 8, PI / 8)) }
        }
        points(sk.dots) { x, y -> b.fill(Polylines.regularPoly(x, y, 1.25 * h, 4, 0.0)) }
        return b.build()
    }

    /** The bar around p0 -> p1, [h] each side; a free end is cut at 45 degrees (both cuts parallel). */
    private fun blockQuad(x0: Double, y0: Double, x1: Double, y1: Double, h: Double, cut0: Boolean, cut1: Boolean): Pts {
        val len = max(hypot(x1 - x0, y1 - y0), 1e-9)
        val tx = (x1 - x0) / len
        val ty = (y1 - y0) / len
        val nx = -ty
        val ny = tx
        val c0 = if (cut0) h else 0.0
        val c1 = if (cut1) h else 0.0
        return Pts(
            doubleArrayOf(x0 + nx * h + tx * c0, x1 + nx * h + tx * c1, x1 - nx * h - tx * c1, x0 - nx * h - tx * c0),
            doubleArrayOf(y0 + ny * h + ty * c0, y1 + ny * h + ty * c1, y1 - ny * h - ty * c1, y0 - ny * h - ty * c0),
        )
    }

    // --------------------------------------------------------------- CIRCUIT ---

    /** Thin traces along 8 directions, rings at their free ends and on dots, solid pads at the joints. */
    private fun circuit(sk: Skeleton): GlyphShape {
        val sw = sk.sw.toDouble()
        val b = Builder()
        val lw = max(CIRCUIT_WIDTH * sw, CIRCUIT_MIN_WIDTH)
        val ring = CIRCUIT_RING * sw
        for (st in sk.strokes) {
            val p = Polylines.snap(Polylines.prepare(st, 2.5), 8, sw)
            b.lines += GlyphLine(trimmed(p, st, ring).toFloats(), closed = st.closed)
            if (st.start == StrokeEnd.FREE) b.disc(p.x[0], p.y[0], ring, b.rings)
            if (st.end == StrokeEnd.FREE) b.disc(p.x[p.size - 1], p.y[p.size - 1], ring, b.rings)
        }
        points(sk.joints) { x, y -> b.disc(x, y, 0.45 * sw) }
        points(sk.dots) { x, y -> b.disc(x, y, ring, b.rings) }
        return b.build(ringWidth = lw * 0.9, lineWidth = lw)
    }

    /** [p] without [r] at each free end, so the trace stops at the ring there. */
    private fun trimmed(p: Pts, st: SkeletonStroke, r: Double): Pts {
        val c = Polylines.cumlen(p)
        val s0 = if (st.start == StrokeEnd.FREE) r else 0.0
        val s1 = c.last() - if (st.end == StrokeEnd.FREE) r else 0.0
        return if (s1 - s0 > 1.0) Polylines.subPath(p, c, s0, s1) else p
    }

    // --------------------------------------------------------------- ORGANIC ---

    /**
     * Soft strokes: discs along a gently waving centre line, swelling and thinning, the free ends tapered
     * and the last one curled. The waves' phase comes from the letter, so each letter waves its own way
     * and always the same way.
     */
    private fun organic(sk: Skeleton, letter: String): GlyphShape {
        val sw = sk.sw.toDouble()
        val b = Builder()
        val seed = CRC32().apply { update(letter.toByteArray(Charsets.UTF_8)) }.value
        val base = 0.5 * ORGANIC_WIDTH * sw
        sk.strokes.forEachIndexed { i, st -> organicStroke(st, sw, seed + 7919L * i, b) }
        points(sk.joints) { x, y -> b.disc(x, y, base * 1.35) }
        points(sk.dots) { x, y -> b.disc(x, y, base * 1.25) }
        return b.build()
    }

    private fun organicStroke(st: SkeletonStroke, sw: Double, seed: Long, b: Builder) {
        val p = Polylines.resample(Polylines.prepare(st, 0.8), 0.75)
        val s = Polylines.cumlen(p)
        val total = max(s.last(), 1e-6)
        val ph1 = (seed % 628) / 100.0
        val ph2 = (seed / 628 % 628) / 100.0
        val nrm = Polylines.normals(p)
        val base = 0.5 * ORGANIC_WIDTH * sw
        val ramp = 1.5 * sw
        var keptX = Double.NaN
        var keptY = 0.0
        var keptR = 0.0
        for (i in 0 until p.size) {
            val t = s[i] / total
            var env = 1.0
            if (st.start == StrokeEnd.JOINT) env *= (s[i] / ramp).coerceIn(0.0, 1.0)
            if (st.end == StrokeEnd.JOINT) env *= ((total - s[i]) / ramp).coerceIn(0.0, 1.0)
            val wob = ORGANIC_WOBBLE * sw * sin(2 * PI * s[i] / (ORGANIC_WAVE * sw) + ph1) * env
            val curl = if (st.end == StrokeEnd.FREE) 0.5 * sw * ((t - 0.8) / 0.2).coerceIn(0.0, 1.0).pow(2) else 0.0
            val cx = p.x[i] + nrm.x[i] * (wob + curl)
            val cy = p.y[i] + nrm.y[i] * (wob + curl)
            var taper = 1.0
            if (st.start == StrokeEnd.FREE) taper *= 0.45 + 0.55 * (t / 0.2).coerceIn(0.0, 1.0)
            if (st.end == StrokeEnd.FREE) taper *= 0.45 + 0.55 * ((1 - t) / 0.2).coerceIn(0.0, 1.0)
            val r = base * (0.8 + 0.3 * sin(2 * PI * s[i] / (0.7 * ORGANIC_WAVE * sw) + ph2)) * taper
            // The prototype drew a disc every 0.75 px; far fewer give the same outline to a fraction of a pixel.
            val last = i == p.size - 1
            if (keptX.isNaN() || last || hypot(cx - keptX, cy - keptY) >= ORGANIC_SPACING * min(r, keptR)) {
                b.disc(cx, cy, r)
                keptX = cx; keptY = cy; keptR = r
            }
        }
    }

    // ---------------------------------------------------------------- tuning ---
    // Widths and lengths in stroke widths. The prototype's values; the #487 tuning is marked.

    private const val DIAL_DIRS = 12
    private const val DIAL_WIDTH = 0.85
    private const val DIAL_PERIOD = 2.8
    private const val DIAL_GAP = 0.75
    private const val DIAL_JOINT_GAP = 0.45
    /** Every dash at least this share of its stroke. */
    private const val DIAL_MIN_FRAC = 0.25
    /** #487: a letter with more ticks than this gets fewer, longer ones (the period grows, up to 3 times). */
    const val DIAL_MAX_TICKS = 9
    private const val DIAL_STRETCH = 1.2
    private const val DIAL_MAX_STRETCH = 3.0

    private const val BLADE_WIDTH = 1.6
    private const val BLADE_HOOK = 0.9
    /** Above 1 the blade thins faster, to a needle-like tip. */
    private const val BLADE_TAPER = 1.1
    /** #487: the blade's root at most this share of the smallest counter plus half a stroke, each side. */
    private const val BLADE_LOOP = 0.45
    /** #487: strokes shorter than this keep [BLADE_MIN] width (ז against ו, the foot of ג). */
    private const val BLADE_SHORT = 4.0
    private const val BLADE_MIN = 0.5

    private const val BLOCK_WIDTH = 1.45
    /** #487: the bar's half width at most this share of the smallest counter plus half a stroke. */
    private const val BLOCK_LOOP = 0.38
    /** #487: a segment this long, more than [BLOCK_STRAIGHT_DEG] off the 8 directions, keeps its slant (V, W). */
    private const val BLOCK_STRAIGHT_LEN = 3.5
    private const val BLOCK_STRAIGHT_DEG = 8.0

    private const val CIRCUIT_WIDTH = 0.32
    /** The trace's least width, in glyph pixels. */
    private const val CIRCUIT_MIN_WIDTH = 2.5
    private const val CIRCUIT_RING = 0.5

    private const val ORGANIC_WIDTH = 1.0
    private const val ORGANIC_WOBBLE = 0.28
    /** The wobble's wavelength. */
    private const val ORGANIC_WAVE = 6.0
    /** Discs at least this share of the smaller radius apart. */
    private const val ORGANIC_SPACING = 0.5
}
