package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The outline of a keycap (#494). [ROUNDED] is the rounded rectangle every key shape has always drawn,
 * by the keycap's own code, so it looks exactly as before; the others are drawn as a path inside the
 * same key cell (see [OutlineGeometry]). The touch area never changes: every key keeps its cell. Stored
 * by name: never rename an entry.
 */
enum class KeyOutline {
    ROUNDED,
    /** A circle as wide as the cell's shorter side; a wide key (the space bar) gets a pill. */
    CIRCLE,
    /** Fully rounded ends (a stadium). */
    PILL,
    /** An ellipse filling the cell. */
    OVAL,
    /** A tall soap bubble: elliptic corners, round at top and bottom. */
    BUBBLE,
    /** A hexagon with a point at the top and the bottom. */
    HEX_POINTY,
    /** A hexagon with flat top and bottom edges. */
    HEX_FLAT,
    /** A rectangle with its corners cut off. */
    NOTCHED,
    /** A soft irregular blob, its own for every key and fixed for that key. */
    BLOB,
    /** An irregular shard with straight edges, its own for every key and fixed for that key. */
    SHARD,
    /** A circle as wide as the cell's shorter side; a key wider than tall (Enter, the space bar) gets an oval (#478). */
    ORB,
    /** A faceted crystal: the rectangle with some corners cut at slants of their own, fixed for every key (#483). */
    CUT,
    /** A circuit-like plate: some corners cut and small notches in its edges, fixed for every key (#483). */
    NOTCHES,
    /** An ellipse filling the cell, as a soap bubble; a wide key (the space bar) gets a pill. */
    OVAL_PILL,
    /**
     * A hexagon key (#482): pointed at the top and bottom, the points a share of its width, so the sides
     * stay long; a wide key (the space bar) is a long hexagon pointed at its ends.
     */
    HEX_KEY,
    /**
     * [HEX_KEY] in a honeycomb: the keyboard staggers the rows by half a key and lets the points reach into
     * the gaps between the rows, so the keys interlock (see [Honeycomb]). Only the drawing interlocks: every
     * key keeps its own cell to touch.
     */
    HONEYCOMB,
    /** A frame drawn by hand: a rounded rectangle whose edges wander a little, its own for every key. */
    ROUGH,
    /** A stone block: its corners chipped off, each by its own amount, its own for every key. */
    CHIPPED,
    /** Fitted blocks with irregular corner cuts (#516). */
    FITTED,
    /** Metal plates with a short, equal cut at each corner. */
    PLATE,
    /**
     * A glass tree ornament (#535): [CIRCLE] on every key but the letters, digits and punctuation ([forRole]),
     * which stay circles as wide as the cell's shorter side however wide the cell: a phone turned sideways
     * makes its letters wider than a circle key may be.
     */
    BAUBLE;

    /** The outline a key of [role] is drawn with: a [BAUBLE] on a key that is not a character is a [CIRCLE]. */
    fun forRole(role: KeyRole): KeyOutline =
        if (this == BAUBLE && role != KeyRole.LETTER && role != KeyRole.DIGIT && role != KeyRole.PUNCT) CIRCLE else this

    /** Whether each key gets its own outline from its seed (the key's id). */
    val seeded: Boolean get() = this == BLOB || this == SHARD || this == CUT || this == NOTCHES || this == ROUGH || this == CHIPPED || this == FITTED

    /**
     * The number a seeded outline mixes into its key's seed. Fixed for every entry, so a new outline in
     * the list never moves another's shapes: the families were made apart, each counting from [SHARD].
     */
    internal val salt: Int get() = when (this) {
        BLOB -> 8
        SHARD -> 9
        CUT -> 11
        NOTCHES, ROUGH -> 12
        CHIPPED -> 13
        else -> ordinal
    }

    companion object {
        /** Unknown or missing (saved by a newer version): the rounded rectangle. */
        fun byName(name: String?): KeyOutline = entries.firstOrNull { it.name == name } ?: ROUNDED
    }
}

/** An outline laid out in a box: a rounded rectangle (circles and ovals too) or a polygon. Pure data. */
sealed interface OutlineShape {
    /** A rectangle with elliptic corners [rx] x [ry]; an oval when they are half its sides. */
    data class RoundBox(val left: Float, val top: Float, val right: Float, val bottom: Float, val rx: Float, val ry: Float) : OutlineShape

    /**
     * A closed polygon of [points] (x0, y0, x1, y1, ...). [smooth] draws it as a curve through the
     * midpoints of its edges, with the points as control points: the curve stays inside the polygon.
     */
    class Polygon(val points: FloatArray, val smooth: Boolean) : OutlineShape {
        override fun equals(other: Any?) = other is Polygon && other.smooth == smooth && other.points.contentEquals(points)
        override fun hashCode() = points.contentHashCode() * 31 + smooth.hashCode()
    }
}

/**
 * Where an outline lies in a key cell (#494). Pure Kotlin, no Android types, so it is tested on the JVM:
 * every outline stays inside the box it is given, and a seeded one is the same for the same seed.
 */
object OutlineGeometry {
    /** How deep a notched key's corners are cut, as a share of its shorter side. */
    private const val NOTCH_SHARE = 0.22f
    /** How far a flat hexagon's slanted sides reach in, as a share of its height (tan 30 / 2). */
    private const val HEX_SIDE_SHARE = 0.29f
    /** A bubble's corner as a share of its height. */
    private const val BUBBLE_CORNER = 0.42f
    /** Above this width-to-height ratio, a circle or oval-pill key becomes a pill: wide keys keep their width. */
    internal const val CIRCLE_MAX_ASPECT = 1.4f
    /** Above this width-to-height ratio, an orb key becomes an oval. */
    private const val ORB_MAX_ASPECT = 1.1f
    /** The most a legend may use of a seeded outline's box, then less in steps until it fits the key's own outline. */
    private const val SEEDED_INNER = 0.7f
    private const val SEEDED_MIN = 0.05f
    private const val SEEDED_STEP = 0.02f
    /** Points tested along each edge of a legend's box. */
    private const val BOX_SAMPLES = 6

    /** Points, the least distance from the box edge (a share of the way to the edge), and jitter of a seeded outline. */
    private class Irregular(val points: Int, val minReach: Float, val jitter: Float, val smooth: Boolean)

    private val BLOB = Irregular(points = 12, minReach = 0.86f, jitter = 0.25f, smooth = true)
    private val SHARD = Irregular(points = 7, minReach = 0.72f, jitter = 0.35f, smooth = false)

    /**
     * Whether [outline] takes its wide form in a box [w] x [h] (#876): a pill for a [KeyOutline.CIRCLE] or a
     * [KeyOutline.OVAL_PILL], an oval for a [KeyOutline.ORB], a long hexagon for a [KeyOutline.HEX_KEY] or a
     * [KeyOutline.HONEYCOMB]. A key chooses it once, from its own box, for all its parts ([shape]'s `wide`): its
     * body, its walls and its face each chose by their own box, and a mechanical Enter's body a little over the
     * hexagon's ratio and its face a little under it took two kinds of hexagon, the body's corners out past the face's.
     * False for the outlines with one form.
     */
    fun wide(outline: KeyOutline, w: Float, h: Float): Boolean = when (outline) {
        KeyOutline.CIRCLE, KeyOutline.OVAL_PILL -> w > h * CIRCLE_MAX_ASPECT
        KeyOutline.ORB -> w > h * ORB_MAX_ASPECT
        KeyOutline.HEX_KEY, KeyOutline.HONEYCOMB -> CraftOutlines.long(w, h)
        else -> false
    }

    /**
     * [outline] in the box [l], [t], [r], [b]. [cornerRatio] is the rounded rectangle's corner as a share
     * of the shorter side; [seed] makes a [KeyOutline.seeded] outline this key's own. [wide] is its form
     * ([OutlineGeometry.wide]): by default the one this box takes.
     */
    fun shape(
        outline: KeyOutline, l: Float, t: Float, r: Float, b: Float, cornerRatio: Float, seed: Int,
        wide: Boolean = wide(outline, r - l, b - t),
    ): OutlineShape {
        val w = r - l
        val h = b - t
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        return when (outline) {
            KeyOutline.ROUNDED -> min(w, h).times(cornerRatio).let { OutlineShape.RoundBox(l, t, r, b, it, it) }
            KeyOutline.CIRCLE -> if (wide) pill(l, t, r, b) else circle(cx, cy, min(w, h) / 2f)
            KeyOutline.BAUBLE -> circle(cx, cy, min(w, h) / 2f)
            KeyOutline.PILL -> pill(l, t, r, b)
            KeyOutline.OVAL -> OutlineShape.RoundBox(l, t, r, b, w / 2f, h / 2f)
            KeyOutline.OVAL_PILL -> if (wide) pill(l, t, r, b) else OutlineShape.RoundBox(l, t, r, b, w / 2f, h / 2f)
            KeyOutline.BUBBLE -> OutlineShape.RoundBox(l, t, r, b, w / 2f, min(h * BUBBLE_CORNER, w / 2f).coerceAtMost(h / 2f))
            KeyOutline.HEX_POINTY -> OutlineShape.Polygon(
                floatArrayOf(cx, t, r, t + h / 4f, r, b - h / 4f, cx, b, l, b - h / 4f, l, t + h / 4f), smooth = false,
            )
            KeyOutline.HEX_FLAT -> {
                val q = min(w * 0.25f, h * HEX_SIDE_SHARE)
                OutlineShape.Polygon(floatArrayOf(l + q, t, r - q, t, r, cy, r - q, b, l + q, b, l, cy), smooth = false)
            }
            KeyOutline.NOTCHED -> {
                val c = min(w, h) * NOTCH_SHARE
                OutlineShape.Polygon(
                    floatArrayOf(l + c, t, r - c, t, r, t + c, r, b - c, r - c, b, l + c, b, l, b - c, l, t + c), smooth = false,
                )
            }
            KeyOutline.BLOB -> irregular(BLOB, l, t, r, b, seed * 31 + outline.salt)
            KeyOutline.SHARD -> irregular(SHARD, l, t, r, b, seed * 31 + outline.salt)
            KeyOutline.ORB -> if (wide) OutlineShape.RoundBox(l, t, r, b, w / 2f, h / 2f) else {
                val d = min(w, h) / 2f
                OutlineShape.RoundBox(cx - d, cy - d, cx + d, cy + d, d, d)
            }
            KeyOutline.CUT -> OutlineCuts.cut(l, t, r, b, seed * 31 + outline.salt)
            KeyOutline.NOTCHES -> OutlineCuts.notches(l, t, r, b, seed * 31 + outline.salt)
            KeyOutline.HEX_KEY, KeyOutline.HONEYCOMB, KeyOutline.ROUGH, KeyOutline.CHIPPED, KeyOutline.FITTED, KeyOutline.PLATE ->
                CraftOutlines.shape(outline, l, t, r, b, seed * 31 + outline.salt, wide)
        }
    }

    /**
     * A box inside [outline] laid out in [l], [t], [r], [b], written to [out] (left, top, right, bottom):
     * where a legend and a corner symbol stay on the key. For [KeyOutline.ROUNDED] it is the whole box
     * (the keycap keeps its own rule for the corners). [wide] is the outline's form, as for [shape].
     */
    fun innerBox(
        outline: KeyOutline, l: Float, t: Float, r: Float, b: Float, out: FloatArray, seed: Int = 0,
        wide: Boolean = wide(outline, r - l, b - t),
    ) {
        val w = r - l
        val h = b - t
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        fun set(x0: Float, y0: Float, x1: Float, y1: Float) { out[0] = x0; out[1] = y0; out[2] = x1; out[3] = y1 }
        when (outline) {
            KeyOutline.ROUNDED -> set(l, t, r, b)
            KeyOutline.CIRCLE, KeyOutline.PILL, KeyOutline.OVAL, KeyOutline.BUBBLE, KeyOutline.OVAL_PILL, KeyOutline.ORB, KeyOutline.BAUBLE -> {
                // The square inside a circle, the rectangle inside an ellipse (corners at 45 degrees).
                val box = shape(outline, l, t, r, b, 0f, 0, wide) as OutlineShape.RoundBox
                val kx = box.rx * (1f - SQRT_HALF)
                val ky = box.ry * (1f - SQRT_HALF)
                set(box.left + kx, box.top + ky, box.right - kx, box.bottom - ky)
            }
            KeyOutline.HEX_POINTY -> set(l, t + h / 4f, r, b - h / 4f)
            KeyOutline.HEX_FLAT -> min(w * 0.25f, h * HEX_SIDE_SHARE).let { set(l + it, t, r - it, b) }
            KeyOutline.NOTCHED -> (min(w, h) * NOTCH_SHARE / 2f).let { set(l + it, t + it, r - it, b - it) }
            KeyOutline.BLOB, KeyOutline.SHARD, KeyOutline.CUT, KeyOutline.NOTCHES -> {
                // The largest centred box, in steps, whose edges lie inside this key's own outline.
                val poly = shape(outline, l, t, r, b, 0f, seed) as OutlineShape.Polygon
                val mids = if (poly.smooth) midpoints(poly.points) else null
                var k = SEEDED_INNER
                while (k > SEEDED_MIN && !boxInside(poly.points, mids, cx, cy, w / 2f * k, h / 2f * k)) k -= SEEDED_STEP
                set(cx - w / 2f * k, cy - h / 2f * k, cx + w / 2f * k, cy + h / 2f * k)
            }
            KeyOutline.HEX_KEY, KeyOutline.HONEYCOMB, KeyOutline.ROUGH, KeyOutline.CHIPPED, KeyOutline.FITTED, KeyOutline.PLATE ->
                CraftOutlines.innerBox(outline, l, t, r, b, out, seed * 31 + outline.salt, wide)
        }
    }

    /**
     * Whether the box [hw] x [hh] round [cx], [cy] is inside [points], and inside [mids] too when given: a
     * smooth outline's curve cuts inside its polygon at the outward corners, never past the chord between the
     * edges' midpoints, so a box inside both is inside the curve.
     */
    private fun boxInside(points: FloatArray, mids: FloatArray?, cx: Float, cy: Float, hw: Float, hh: Float): Boolean {
        for (i in 0..BOX_SAMPLES) {
            val f = i / BOX_SAMPLES.toFloat() * 2f - 1f
            val edges = floatArrayOf(cx + f * hw, cy - hh, cx + f * hw, cy + hh, cx - hw, cy + f * hh, cx + hw, cy + f * hh)
            for (j in 0 until 4) {
                val x = edges[2 * j]; val y = edges[2 * j + 1]
                if (!inPolygon(points, x, y) || (mids != null && !inPolygon(mids, x, y))) return false
            }
        }
        return true
    }

    /** The polygon through the midpoints of [p]'s edges. */
    private fun midpoints(p: FloatArray): FloatArray {
        val n = p.size / 2
        return FloatArray(p.size) { k ->
            val i = k / 2
            val j = (i + 1) % n
            (p[2 * i + k % 2] + p[2 * j + k % 2]) / 2f
        }
    }

    /** Whether ([x], [y]) is inside the polygon [p] (even-odd). */
    fun inPolygon(p: FloatArray, x: Float, y: Float): Boolean {
        val n = p.size / 2
        var inside = false
        var j = n - 1
        for (i in 0 until n) {
            val xi = p[2 * i]; val yi = p[2 * i + 1]; val xj = p[2 * j]; val yj = p[2 * j + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }

    /** A circle of radius [d] round [cx], [cy]. */
    private fun circle(cx: Float, cy: Float, d: Float) = OutlineShape.RoundBox(cx - d, cy - d, cx + d, cy + d, d, d)

    private fun pill(l: Float, t: Float, r: Float, b: Float): OutlineShape.RoundBox {
        val rad = min(r - l, b - t) / 2f
        return OutlineShape.RoundBox(l, t, r, b, rad, rad)
    }

    /**
     * Points around the box's centre, each on a ray to the box's edge at between [Irregular.minReach] and
     * all of the way there: inside the box, as is a curve through them. The rays are spread evenly and
     * moved by up to [Irregular.jitter] of a step, by [seed].
     */
    private fun irregular(kind: Irregular, l: Float, t: Float, r: Float, b: Float, seed: Int): OutlineShape.Polygon {
        val rng = SeededRandom(seed)
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        val hw = (r - l) / 2f
        val hh = (b - t) / 2f
        val n = kind.points
        val pts = FloatArray(n * 2)
        for (i in 0 until n) {
            val a = (i + (rng.next() * 2f - 1f) * kind.jitter) / n * TAU
            val dx = cos(a)
            val dy = sin(a)
            // The distance along the ray to the box's edge.
            val toEdge = min(if (abs(dx) < EPS) Float.MAX_VALUE else hw / abs(dx), if (abs(dy) < EPS) Float.MAX_VALUE else hh / abs(dy))
            val reach = toEdge * (kind.minReach + (1f - kind.minReach) * rng.next())
            pts[2 * i] = (cx + dx * reach).coerceIn(l, r)
            pts[2 * i + 1] = (cy + dy * reach).coerceIn(t, b)
        }
        return OutlineShape.Polygon(pts, kind.smooth)
    }

    private const val TAU = (2 * PI).toFloat()
    private const val EPS = 1e-6f
    private const val SQRT_HALF = 0.70710677f
}

/**
 * A small, stable pseudo-random source (SplitMix64): the same [seed] gives the same numbers on every
 * phone and every version, so a key keeps its outline and its marks.
 */
class SeededRandom(seed: Int) {
    private var state = seed.toLong() * -0x61c8864680b583ebL + 0x632BE59BD9B4E019L

    /** The next number in 0 (included) to 1 (excluded). */
    fun next(): Float {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        z = z xor (z ushr 31)
        return (z ushr 40).toFloat() / (1L shl 24).toFloat()
    }
}
