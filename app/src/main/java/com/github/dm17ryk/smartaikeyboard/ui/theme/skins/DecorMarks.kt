package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The small marks a skin puts on its keys (#494, [KeyDecor.Marks]), as paths on a face [w] x [h] px from 0, 0. */
internal object DecorMarks {
    /** The most of the face's shorter side a mark may take, so it never covers the legend. */
    private const val MAX_SHARE = 0.42f

    /**
     * Adds [d]'s marks for a key whose [rng] is its own to [fill] and [stroke]; returns the stroke width for
     * [stroke]. A key the [KeyDecor.Marks.chance] skips gets none.
     */
    fun add(d: KeyDecor.Marks, w: Float, h: Float, density: Float, rng: SeededRandom, fill: Path, stroke: Path): Float {
        val s = min(d.sizeDp * density, min(w, h) * MAX_SHARE)
        val width = max(density, s * 0.1f)
        if (d.kinds.isEmpty() || rng.next() >= d.chance) return width
        val kind = d.kinds[(rng.next() * d.kinds.size).toInt().coerceAtMost(d.kinds.size - 1)]
        val m = s * 0.75f
        when (d.place) {
            MarkPlace.BOTTOM_END -> mark(kind, w - m, h - m, s, false, rng, fill, stroke)
            MarkPlace.CORNER -> {
                val c = (rng.next() * 4).toInt()
                mark(kind, if (c and 1 == 0) m else w - m, if (c < 2) m else h - m, s, c and 1 == 0, rng, fill, stroke)
            }
            MarkPlace.ENDS -> {
                val x = max(m, w * 0.06f)
                mark(kind, x, h / 2f, s, true, rng, fill, stroke)
                mark(kind, w - x, h / 2f, s, false, rng, fill, stroke)
            }
            MarkPlace.FLANKS -> {
                mark(kind, w * 0.3f, h / 2f, s, true, rng, fill, stroke)
                mark(kind, w * 0.7f, h / 2f, s, false, rng, fill, stroke)
            }
        }
        return width
    }

    private fun mark(kind: MarkKind, cx: Float, cy: Float, s: Float, toLeft: Boolean, rng: SeededRandom, fill: Path, stroke: Path) {
        when (kind) {
            MarkKind.STAR -> star(cx, cy, s / 2f, s / 5f, fill)
            MarkKind.PLANET -> {
                fill.addCircle(cx, cy, s * 0.28f, Path.Direction.CW)
                stroke.addOval(cx - s * 0.5f, cy - s * 0.13f, cx + s * 0.5f, cy + s * 0.13f, Path.Direction.CW)
            }
            MarkKind.MOON -> {
                val moon = Path().apply { addCircle(cx, cy, s * 0.4f, Path.Direction.CW) }
                val bite = Path().apply { addCircle(cx + s * 0.2f, cy - s * 0.1f, s * 0.34f, Path.Direction.CW) }
                moon.op(bite, Path.Op.DIFFERENCE)
                fill.addPath(moon)
            }
            MarkKind.DOT -> fill.addCircle(cx, cy, s * 0.2f, Path.Direction.CW)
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
        }
    }

    private fun star(cx: Float, cy: Float, outer: Float, inner: Float, into: Path) {
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outer else inner
            val a = -PI.toFloat() / 2f + i * PI.toFloat() / 5f
            val x = cx + cos(a) * r
            val y = cy + sin(a) * r
            if (i == 0) into.moveTo(x, y) else into.lineTo(x, y)
        }
        into.close()
    }

    private const val SPLATTER_DROPS = 4
    private const val TAU = (2 * PI).toFloat()
}
