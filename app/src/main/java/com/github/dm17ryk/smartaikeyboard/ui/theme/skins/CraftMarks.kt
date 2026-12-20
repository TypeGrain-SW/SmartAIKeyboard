package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The marks added for the fantasy skins (#484): a pen's swash, a rune, a corner tick, a wax seal, a ring
 * and a crack, as paths (see [DecorMarks]). A mark's size is its size across.
 */
internal object CraftMarks {
    fun mark(kind: MarkKind, cx: Float, cy: Float, s: Float, toLeft: Boolean, up: Boolean, rng: SeededRandom, fill: Path, stroke: Path) {
        // The way toward the corner or side the mark faces.
        val sx = if (toLeft) -1f else 1f
        val sy = if (up) -1f else 1f
        when (kind) {
            MarkKind.SWASH -> {
                // One shallow curve: over the line on the left of a pair, under it on the right.
                stroke.moveTo(cx - s / 2f, cy)
                stroke.quadTo(cx, cy + (if (toLeft) -1f else 1f) * s * SWASH_BOW, cx + s / 2f, cy)
            }
            MarkKind.RUNE -> {
                stroke.moveTo(cx, cy - s / 2f); stroke.lineTo(cx, cy + s / 2f)
                stroke.moveTo(cx - s * RUNE_ARM, cy - s * RUNE_SLANT); stroke.lineTo(cx + s * RUNE_ARM, cy + s * RUNE_SLANT)
            }
            MarkKind.TICK -> {
                stroke.moveTo(cx - sx * s / 2f, cy - sy * s / 2f)
                stroke.lineTo(cx + sx * s / 2f, cy + sy * s / 2f)
            }
            MarkKind.SEAL -> {
                // A disc whose edge is pressed out unevenly, as wax is.
                for (i in 0 until SEAL_POINTS) {
                    val a = i * TAU / SEAL_POINTS
                    val r = s / 2f * (1f - SEAL_WOBBLE * rng.next())
                    val x = cx + cos(a) * r
                    val y = cy + sin(a) * r
                    if (i == 0) fill.moveTo(x, y) else fill.lineTo(x, y)
                }
                fill.close()
            }
            MarkKind.RING -> {
                // The inner circle runs the other way: a hole, under the default winding fill.
                fill.addCircle(cx, cy, s / 2f, Path.Direction.CW)
                fill.addCircle(cx, cy, s / 2f * RING_INNER, Path.Direction.CCW)
            }
            MarkKind.CRACK -> {
                // A short zigzag from the corner inward, with a twig off its middle.
                var x = cx + sx * s / 2f
                var y = cy + sy * s / 2f
                stroke.moveTo(x, y)
                for (k in 1..CRACK_STEPS) {
                    val f = k / CRACK_STEPS.toFloat()
                    val jitter = (rng.next() * 2f - 1f) * s * CRACK_JITTER
                    x = cx + sx * s * (0.5f - f) + sy * jitter
                    y = cy + sy * s * (0.5f - f) - sx * jitter
                    stroke.lineTo(x, y)
                    if (k == CRACK_STEPS / 2) {
                        stroke.lineTo(x + sx * s * CRACK_TWIG, y - sy * s * CRACK_TWIG)
                        stroke.moveTo(x, y)
                    }
                }
            }
            MarkKind.SCROLL -> scroll(cx, cy, s, mirrored = !toLeft, fill, stroke)
            MarkKind.RULE -> {
                // A hairline with a small diamond at the end away from the middle.
                stroke.moveTo(cx - s / 2f, cy)
                stroke.lineTo(cx + s / 2f, cy)
                val x = cx + sx * s / 2f
                val d = s * RULE_DIAMOND
                fill.moveTo(x - d, cy); fill.lineTo(x, cy - d); fill.lineTo(x + d, cy); fill.lineTo(x, cy + d); fill.close()
            }
            else -> Unit
        }
    }

    /**
     * A baroque S-scroll [s] across round [cx], [cy] (#612): a curl at each end, the left one opening downward
     * and the right one upward, joined by a smooth stem with a pair of small leaves; [mirrored] for the right one
     * of a pair.
     */
    private fun scroll(cx: Float, cy: Float, s: Float, mirrored: Boolean, fill: Path, stroke: Path) {
        val f = if (mirrored) -1f else 1f
        val l = s * SCROLL_STEM
        val r = s * SCROLL_CURL
        fun x(dx: Float) = cx + f * dx
        // The left curl: from the bottom of its circle round and in to its eye; the right one the other way up.
        curl(x(-l / 2f), cy - r * SCROLL_RISE, r, PI.toFloat() / 2f, f, stroke)
        curl(x(l / 2f), cy + r * SCROLL_RISE, r, -PI.toFloat() / 2f, f, stroke)
        stroke.moveTo(x(-l / 2f), cy - r * SCROLL_RISE + r)
        stroke.cubicTo(x(-l / 2f + l * SCROLL_PULL), cy - r * SCROLL_RISE + r, x(l / 2f - l * SCROLL_PULL), cy + r * SCROLL_RISE - r,
            x(l / 2f), cy + r * SCROLL_RISE - r)
        // Two small leaves on the stem's middle.
        val lw = s * LEAF_W
        val lh = s * LEAF_H
        for (k in 0..1) {
            val ly = cy + (if (k == 0) -1f else 1f) * s * LEAF_OFF
            fill.addOval(cx - lw, ly - lh, cx + lw, ly + lh, Path.Direction.CW)
        }
    }

    /** A curl round [x], [y] from radius [r] at angle [start], turning (clockwise when [f] is 1) and closing in. */
    private fun curl(x: Float, y: Float, r: Float, start: Float, f: Float, into: Path) {
        for (i in 0..CURL_STEPS) {
            val t = i / CURL_STEPS.toFloat()
            val a = start + t * CURL_TURNS * TAU
            val rr = r * (1f - CURL_CLOSE * t)
            val px = x + f * cos(a) * rr
            val py = y + sin(a) * rr
            if (i == 0) into.moveTo(px, py) else into.lineTo(px, py)
        }
    }

    private const val TAU = (2 * PI).toFloat()
    private const val SWASH_BOW = 0.12f
    private const val RUNE_ARM = 0.28f
    private const val RUNE_SLANT = 0.14f
    private const val SEAL_POINTS = 24
    private const val SEAL_WOBBLE = 0.08f
    private const val RING_INNER = 0.82f
    private const val CRACK_STEPS = 4
    private const val CRACK_JITTER = 0.14f
    private const val CRACK_TWIG = 0.3f
    /** A scroll's stem and its curls' radius as shares of the mark, how far the curls sit off the line and pull the stem. */
    private const val SCROLL_STEM = 0.72f
    private const val SCROLL_CURL = 0.13f
    private const val SCROLL_RISE = 0.2f
    private const val SCROLL_PULL = 0.45f
    private const val CURL_TURNS = 1.15f
    private const val CURL_CLOSE = 0.78f
    private const val CURL_STEPS = 40
    private const val LEAF_W = 0.05f
    private const val LEAF_H = 0.032f
    private const val LEAF_OFF = 0.065f
    private const val RULE_DIAMOND = 0.035f
}
