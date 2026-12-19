package com.github.dm17ryk.smartaikeyboard.ui.lens

import kotlin.math.hypot

/** A point in the keys' container (#401), in px. */
data class LensPoint(val x: Float, val y: Float)

/** A rectangle in the keys' container (#401), in px: [left] and [top] belong to it, [right] and [bottom] do not. */
data class LensRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centre: LensPoint get() = LensPoint((left + right) / 2f, (top + bottom) / 2f)

    fun contains(p: LensPoint): Boolean = p.x >= left && p.x < right && p.y >= top && p.y < bottom

    /** How far [p] is from this rectangle: 0 inside it. */
    fun distanceTo(p: LensPoint): Float {
        val dx = maxOf(left - p.x, 0f, p.x - right)
        val dy = maxOf(top - p.y, 0f, p.y - bottom)
        return hypot(dx, dy)
    }

    /** [p], or the nearest point of this rectangle (its edges included). */
    fun clamp(p: LensPoint): LensPoint = LensPoint(p.x.coerceIn(left, right), p.y.coerceIn(top, bottom))

    /** The smallest rectangle holding this one and [other]. */
    fun union(other: LensRect): LensRect =
        LensRect(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))
}

/**
 * How large the lens is and how much it enlarges (#401): it shows about [keysAcross] keys across and
 * [rowsTall] rows of keys, [zoom] times their size.
 */
data class LensSize(
    val zoom: Float = DEFAULT_ZOOM,
    val keysAcross: Float = DEFAULT_KEYS_ACROSS,
    val rowsTall: Float = DEFAULT_ROWS_TALL,
) {
    companion object {
        /** Twice the keys' size. */
        const val DEFAULT_ZOOM = 2f
        /** The key under the lens and its neighbours at each side. */
        const val DEFAULT_KEYS_ACROSS = 3f
        /** The key's row and a part of the rows above and below it. */
        const val DEFAULT_ROWS_TALL = 1.6f
    }
}

/** Where the lens is drawn over the keys (#401). Pure, so it can be tested on the JVM. */
object LensGeometry {
    /** The lens takes at most this share of the keys' width and of their height. */
    const val MAX_SHARE = 0.9f

    /**
     * The lens's width and height, in px, for keys [keyPitch] px apart in a row and rows [rowPitch] px
     * apart, at most [MAX_SHARE] of [area] each way.
     */
    fun size(size: LensSize, keyPitch: Float, rowPitch: Float, area: LensRect): Pair<Float, Float> {
        val w = (size.keysAcross * keyPitch * size.zoom).coerceIn(0f, area.width * MAX_SHARE)
        val h = (size.rowsTall * rowPitch * size.zoom).coerceIn(0f, area.height * MAX_SHARE)
        return w to h
    }

    /**
     * The lens [w] x [h] px: centred on [focus] where it fits, moved in where it would stick out of [area]
     * (at the edge rows and columns), so all of it is seen.
     */
    fun frame(focus: LensPoint, w: Float, h: Float, area: LensRect): LensRect {
        val left = (focus.x - w / 2f).coerceIn(area.left, maxOf(area.left, area.right - w))
        val top = (focus.y - h / 2f).coerceIn(area.top, maxOf(area.top, area.bottom - h))
        return LensRect(left, top, left + w, top + h)
    }

    /**
     * The point of the keys drawn at the centre of a lens [w] x [h] px enlarging [zoom] times: [focus],
     * moved in at the edges of [area] so the lens shows keys to its own edge rather than empty space
     * past the last key. The key at [focus] stays in the lens, off its centre.
     */
    fun source(focus: LensPoint, w: Float, h: Float, zoom: Float, area: LensRect): LensPoint {
        val halfW = w / (2f * zoom)
        val halfH = h / (2f * zoom)
        return LensPoint(
            if (area.width <= 2f * halfW) area.centre.x else focus.x.coerceIn(area.left + halfW, area.right - halfW),
            if (area.height <= 2f * halfH) area.centre.y else focus.y.coerceIn(area.top + halfH, area.bottom - halfH),
        )
    }

    /** The middle value of [values] (the lower one of the middle two); [default] when there are none. */
    fun median(values: List<Float>, default: Float): Float {
        if (values.isEmpty()) return default
        val sorted = values.sorted()
        return sorted[(sorted.size - 1) / 2]
    }
}

/** Which key is under the lens (#401). */
object LensPick {
    /**
     * The index of the cell of [cells] (a key with half the gaps around it) holding [point]; in a gap or
     * past the edge keys, the nearest one; -1 when there are none.
     */
    fun at(cells: List<LensRect>, point: LensPoint): Int {
        var best = -1
        var bestDistance = Float.MAX_VALUE
        cells.forEachIndexed { i, cell ->
            if (cell.contains(point)) return i
            val d = cell.distanceTo(point)
            if (d < bestDistance) {
                best = i
                bestDistance = d
            }
        }
        return best
    }
}
