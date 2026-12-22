package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The small marks a skin puts on its keys (#494, [KeyDecor.Marks]), as paths on a face [w] x [h] px from 0, 0.
 * A mark's size is its size across: a star's points, a dot's or a heart's width.
 */
internal object DecorMarks {
    /** The most of the face's shorter side a mark may take, so it never covers the legend. */
    private const val MAX_SHARE = 0.42f

    /**
     * Adds [d]'s marks for the key at [spot] whose [rng] is its own to [fill] and [stroke]; returns the stroke
     * width for [stroke]. A key the [KeyDecor.Marks.chance] skips gets none; with [KeyDecor.Marks.at], only
     * the keys there get one. Marks round a label in the middle stay clear of it: [label] is half its width in
     * px (the space bar's language name, #598), 0 when the key does not say.
     */
    fun add(
        d: KeyDecor.Marks, w: Float, h: Float, density: Float, rng: SeededRandom, spot: KeySpot?, fill: Path, stroke: Path,
        label: Float = 0f,
    ): Float {
        val swash = d.kinds.isNotEmpty() && d.kinds.all { it in LONG }
        // A seal in the middle may fill most of the face; a swash is a thin curve, as long as a share of it.
        val most = when {
            d.place == MarkPlace.CENTER -> min(w, h) * CENTER_SHARE
            swash -> w * SWASH_SHARE
            else -> min(w, h) * MAX_SHARE
        }
        val s = min(d.sizeDp * density, most)
        val chevron = d.kinds.isNotEmpty() && d.kinds.all { it == MarkKind.CHEVRON }
        val thin = d.kinds.isNotEmpty() && d.kinds.all { it in THIN }
        val width = if (thin) max(density * THIN_MIN_DP, s * THIN_STROKE) else max(density * 0.5f, s * if (chevron) CHEVRON_STROKE else 0.1f)
        val kind = if (d.at.isNotEmpty()) {
            d.at[spot] ?: return width
        } else {
            if (d.kinds.isEmpty() || rng.next() >= d.chance) return width
            pick(d.kinds, rng)
        }
        val m = s * EDGE
        when (d.place) {
            MarkPlace.BOTTOM_END -> mark(kind, w - m, h - m, s, false, rng, fill, stroke)
            MarkPlace.TOP_END -> mark(kind, w - m, m, s, false, rng, fill, stroke)
            MarkPlace.BOTTOM_START -> mark(kind, m, h - m, s, true, rng, fill, stroke)
            MarkPlace.CORNER -> {
                val c = (rng.next() * 4).toInt()
                mark(kind, if (c and 1 == 0) m else w - m, if (c < 2) m else h - m, s, c and 1 == 0, rng, fill, stroke, up = c < 2)
            }
            MarkPlace.CENTER -> mark(kind, w / 2f, h / 2f, s, false, rng, fill, stroke)
            MarkPlace.FOUR_CORNERS -> {
                val e = s * FOUR_IN
                for (c in 0 until 4) {
                    val left = c and 1 == 0
                    val up = c < 2
                    mark(kind, if (left) e else w - e, if (up) e else h - e, s, left, rng, fill, stroke, up = up)
                }
            }
            MarkPlace.CORNERS -> corners(d, kind, w, h, s, rng, fill, stroke)
            MarkPlace.ENDS -> {
                val x = max(m, w * ENDS_IN)
                mark(kind, x, h / 2f, s, true, rng, fill, stroke)
                mark(kind, w - x, h / 2f, s, false, rng, fill, stroke)
            }
            MarkPlace.FLANKS -> {
                // Either side of a label in the middle, clear of its ends (#598): a mark the label reaches keeps
                // its outer end and is shortened (Ivory on emerald's gold rules round "Русский").
                val usual = w * FLANK_AT
                val clear = if (label > 0f) label + FLANK_GAP_DP * density else 0f
                val outer = usual + s / 2f
                val size = if (usual - s / 2f < clear) outer - clear else s
                if (size > 0f) {
                    val at = outer - size / 2f
                    mark(kind, w / 2f - at, h / 2f, size, true, rng, fill, stroke)
                    mark(kind, w / 2f + at, h / 2f, size, false, rng, fill, stroke)
                }
            }
            MarkPlace.FLANK_PAIRS -> {
                // Round a label in the middle: a larger mark either side of it and a smaller one further out.
                val cy = h / 2f + s * PAIR_DROP
                val near = flank(s * PAIR_NEAR, label, s, s)
                for (side in listOf(-1f, 1f)) {
                    mark(kind, w / 2f + side * near, cy, s, side < 0f, rng, fill, stroke)
                    mark(kind, w / 2f + side * (near + s * (PAIR_FAR - PAIR_NEAR)), cy, s * PAIR_SMALL, side < 0f, rng, fill, stroke)
                }
            }
            MarkPlace.FLANK_PAIRS_OUT -> {
                // Close round a label: a smaller mark either side of it and a larger one further out.
                val near = flank(s * OUT_NEAR, label, s * PAIR_SMALL, s)
                for (side in listOf(-1f, 1f)) {
                    mark(kind, w / 2f + side * near, h / 2f, s * PAIR_SMALL, side < 0f, rng, fill, stroke)
                    mark(kind, w / 2f + side * (near + s * (OUT_FAR - OUT_NEAR)), h / 2f, s, side < 0f, rng, fill, stroke)
                }
            }
        }
        return width
    }

    /**
     * How far from the middle the inner mark of a pair round a label is: [usual], or further out when the label
     * ([label] px either side of the middle) reaches it, the mark [inner] across then [LABEL_GAP] marks of [s] clear.
     */
    private fun flank(usual: Float, label: Float, inner: Float, s: Float): Float =
        if (label <= 0f) usual else max(usual, label + inner / 2f + s * LABEL_GAP)

    private fun pick(kinds: List<MarkKind>, rng: SeededRandom): MarkKind =
        kinds[(rng.next() * kinds.size).toInt().coerceAtMost(kinds.size - 1)]

    /** Two to six marks, each near a corner of its own, a third of [s] to [s] across: drops splashed on a key. */
    private fun corners(d: KeyDecor.Marks, first: MarkKind, w: Float, h: Float, s: Float, rng: SeededRandom, fill: Path, stroke: Path) {
        val n = CORNER_MIN + (rng.next() * (CORNER_MAX - CORNER_MIN + 1)).toInt().coerceAtMost(CORNER_MAX - CORNER_MIN)
        repeat(n) { i ->
            val c = (rng.next() * 4).toInt()
            val jx = (rng.next() * 2f - 1f) * s * CORNER_JITTER
            val jy = (rng.next() * 2f - 1f) * s * CORNER_JITTER
            val x = if (c and 1 == 0) s * CORNER_IN + jx else w - s * CORNER_IN + jx
            val y = if (c < 2) s * CORNER_IN + jy else h - s * CORNER_IN + jy
            val size = s * (CORNER_SMALL + (1f - CORNER_SMALL) * rng.next())
            mark(if (i == 0 || d.kinds.isEmpty()) first else pick(d.kinds, rng), x, y, size, c and 1 == 0, rng, fill, stroke)
        }
    }

    /** Mark [kind] [s] across round [cx], [cy]; [toLeft] and [up] say which corner or side it faces. */
    private fun mark(kind: MarkKind, cx: Float, cy: Float, s: Float, toLeft: Boolean, rng: SeededRandom, fill: Path, stroke: Path, up: Boolean = false) {
        when (kind) {
            MarkKind.SWASH, MarkKind.RUNE, MarkKind.TICK, MarkKind.SEAL, MarkKind.RING, MarkKind.CRACK, MarkKind.SCROLL, MarkKind.RULE ->
                CraftMarks.mark(kind, cx, cy, s, toLeft, up, rng, fill, stroke)
            MarkKind.STAR -> star(cx, cy, s / 2f, s * STAR_INNER, 5, fill)
            MarkKind.PLANET -> {
                fill.addCircle(cx, cy, s * 0.3f, Path.Direction.CW)
                stroke.addOval(cx - s * 0.6f, cy - s * 0.2f, cx + s * 0.6f, cy + s * 0.2f, Path.Direction.CW)
            }
            MarkKind.MOON -> {
                val moon = Path().apply { addCircle(cx, cy, s * 0.4f, Path.Direction.CW) }
                val bite = Path().apply { addCircle(cx + s * 0.2f, cy - s * 0.1f, s * 0.34f, Path.Direction.CW) }
                moon.op(bite, Path.Op.DIFFERENCE)
                fill.addPath(moon)
            }
            MarkKind.DOT -> fill.addCircle(cx, cy, s / 2f, Path.Direction.CW)
            MarkKind.SPLATTER -> {
                fill.addCircle(cx, cy, s * 0.22f, Path.Direction.CW)
                repeat(SPLATTER_DROPS) {
                    val a = rng.next() * TAU
                    val d = s * (0.3f + 0.2f * rng.next())
                    fill.addCircle(cx + cos(a) * d, cy + sin(a) * d, s * (0.05f + 0.06f * rng.next()), Path.Direction.CW)
                }
            }
            MarkKind.CHEVRONS -> {
                val dir = if (toLeft) -1f else 1f
                for (k in 0..1) {
                    val x = cx + dir * (k * s * 0.35f - s * 0.18f)
                    stroke.moveTo(x - dir * s * 0.15f, cy - s * 0.3f)
                    stroke.lineTo(x + dir * s * 0.15f, cy)
                    stroke.lineTo(x - dir * s * 0.15f, cy + s * 0.3f)
                }
            }
            MarkKind.CHEVRON -> {
                // One arrowhead pointing out of the key, as tall as the mark.
                val dir = if (toLeft) -1f else 1f
                stroke.moveTo(cx - dir * s * 0.25f, cy - s * 0.5f)
                stroke.lineTo(cx + dir * s * 0.25f, cy)
                stroke.lineTo(cx - dir * s * 0.25f, cy + s * 0.5f)
            }
            MarkKind.HEART -> heart(cx, cy, s, fill)
            MarkKind.SPARKLE -> star(cx, cy, s / 2f, s / 2f * SPARKLE_WAIST, 4, fill)
            MarkKind.THIN_RING -> stroke.addCircle(cx, cy, s / 2f, Path.Direction.CW)
            MarkKind.PLUS -> {
                val t = s * PLUS_BAR / 2f
                fill.addRect(cx - s / 2f, cy - t, cx + s / 2f, cy + t, Path.Direction.CW)
                fill.addRect(cx - t, cy - s / 2f, cx + t, cy + s / 2f, Path.Direction.CW)
            }
        }
    }

    /** A star of [points] points, [outer] and [inner] its radii, one point up. */
    private fun star(cx: Float, cy: Float, outer: Float, inner: Float, points: Int, into: Path) {
        for (i in 0 until 2 * points) {
            val r = if (i % 2 == 0) outer else inner
            val a = -PI.toFloat() / 2f + i * PI.toFloat() / points
            val x = cx + cos(a) * r
            val y = cy + sin(a) * r
            if (i == 0) into.moveTo(x, y) else into.lineTo(x, y)
        }
        into.close()
    }

    /** A heart [s] across, centred on [cx], [cy] (the classic curve, in [HEART_STEPS] points). */
    private fun heart(cx: Float, cy: Float, s: Float, into: Path) {
        val k = s / HEART_WIDTH
        for (i in 0 until HEART_STEPS) {
            val t = TAU * i / HEART_STEPS
            val st = sin(t)
            val x = cx + 16f * st * st * st * k
            val y = cy - (13f * cos(t) - 5f * cos(2 * t) - 2f * cos(3 * t) - cos(4 * t)) * k
            if (i == 0) into.moveTo(x, y) else into.lineTo(x, y)
        }
        into.close()
    }

    /** How far a corner mark's centre is from the face's edges, in marks. */
    private const val EDGE = 1f
    /** How far in from a wide key's ends its pair of marks is, as a share of its width. */
    private const val ENDS_IN = 0.08f
    private const val STAR_INNER = 0.225f
    private const val SPARKLE_WAIST = 0.16f
    private const val PLUS_BAR = 0.18f
    private const val CHEVRON_STROKE = 0.21f
    private const val PAIR_NEAR = 4.2f
    private const val PAIR_FAR = 5.8f
    private const val PAIR_SMALL = 0.67f
    private const val PAIR_DROP = 0.08f
    /** Where [MarkPlace.FLANK_PAIRS_OUT]'s inner and outer marks are from the middle, in marks. */
    private const val OUT_NEAR = 2.33f
    private const val OUT_FAR = 3.56f
    /** The room between a label and the marks round it, in marks: clear of its letters and their glow. */
    private const val LABEL_GAP = 0.6f
    /** Where [MarkPlace.FLANKS]'s marks are, from the middle, as a share of the face's width. */
    private const val FLANK_AT = 0.2f
    /** The room between a label and a flanking mark it reaches, in dp: a hair of the face between them. */
    private const val FLANK_GAP_DP = 2f
    private const val CORNER_MIN = 2
    private const val CORNER_MAX = 6
    /** How far splashed marks are from the edges, and how far each may stray, in marks. */
    private const val CORNER_IN = 1.25f
    private const val CORNER_JITTER = 0.75f
    private const val CORNER_SMALL = 0.3f
    private const val HEART_WIDTH = 32f
    private const val HEART_STEPS = 40
    private const val SPLATTER_DROPS = 4
    /** The most of the face's shorter side a mark in the middle may take, and of its width a swash. */
    private const val CENTER_SHARE = 0.8f
    private const val SWASH_SHARE = 0.25f
    /** How far a mark in each corner is from the edges, in marks. */
    private const val FOUR_IN = 1.2f
    /** Marks drawn as a hairline: their stroke, as a share of the mark, and at least this many dp. */
    private val THIN = setOf(MarkKind.SWASH, MarkKind.CRACK, MarkKind.SCROLL, MarkKind.RULE)
    /** Marks as long as a share of the face's width, not of its height: a swash, a scroll, a rule. */
    private val LONG = setOf(MarkKind.SWASH, MarkKind.SCROLL, MarkKind.RULE)
    private const val THIN_STROKE = 0.03f
    private const val THIN_MIN_DP = 0.6f
    private const val TAU = (2 * PI).toFloat()
}
