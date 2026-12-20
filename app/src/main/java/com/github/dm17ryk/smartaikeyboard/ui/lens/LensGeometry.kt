package com.github.dm17ryk.smartaikeyboard.ui.lens

import kotlin.math.ceil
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
        /** The key in focus and its neighbours at each side. */
        const val DEFAULT_KEYS_ACROSS = 3f
        /** The focused key's row and a little of the rows above and below: low enough to fit above the finger. */
        const val DEFAULT_ROWS_TALL = 1.2f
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
     * The lens [w] x [h] px for a finger at [finger]: above it, its bottom edge [offset] px above the
     * finger, centred on it and moved in at the sides of [area]. Where it does not fit above (the top rows),
     * it goes to the side with more room, [sideGap] px clear of the finger and as high as [area] allows;
     * narrower there when the room is less than [w]. Never over the finger: on a narrow page (the number
     * pad) the room beside it may be less than a lens would like, and the lens takes only that room.
     */
    fun place(finger: LensPoint, w: Float, h: Float, offset: Float, sideGap: Float, area: LensRect): LensRect {
        val bottom = finger.y - offset
        if (bottom - h >= area.top) {
            val left = (finger.x - w / 2f).coerceIn(area.left, maxOf(area.left, area.right - w))
            return LensRect(left, bottom - h, left + w, bottom)
        }
        val top = area.top
        val roomLeft = finger.x - sideGap - area.left
        val roomRight = area.right - finger.x - sideGap
        val width = minOf(w, maxOf(roomLeft, roomRight)).coerceAtLeast(0f)
        val left = if (roomLeft >= roomRight) {
            (finger.x - sideGap - width).coerceAtLeast(area.left)
        } else {
            (finger.x + sideGap).coerceAtMost(area.right - width)
        }
        return LensRect(left, top, left + width, top + h)
    }

    /**
     * The point of the keys drawn at the centre of a lens [w] x [h] px enlarging [zoom] times: [focus],
     * moved so the middle of the [selected] key (where its label is) stays in the lens when the finger is near
     * its edge and the lens is narrow, then moved in at the edges of [area] so the lens shows keys to its own
     * edge rather than empty space past the last key. The key at [focus] stays in the lens, off its centre.
     */
    fun source(focus: LensPoint, w: Float, h: Float, zoom: Float, area: LensRect, selected: LensRect? = null): LensPoint {
        val halfW = w / (2f * zoom)
        val halfH = h / (2f * zoom)
        val x = selected?.let { keepMiddle(focus.x, it.left, it.right, halfW) } ?: focus.x
        val y = selected?.let { keepMiddle(focus.y, it.top, it.bottom, halfH) } ?: focus.y
        return LensPoint(
            if (area.width <= 2f * halfW) area.centre.x else x.coerceIn(area.left + halfW, area.right - halfW),
            if (area.height <= 2f * halfH) area.centre.y else y.coerceIn(area.top + halfH, area.bottom - halfH),
        )
    }

    /**
     * [at], the centre of a view [half] px each side of it, moved as little as needed to hold the middle of
     * [from]..[to]: all of it up to half the view, around its centre.
     */
    private fun keepMiddle(at: Float, from: Float, to: Float, half: Float): Float {
        val centre = (from + to) / 2f
        val kept = minOf((to - from) / 2f, half / 2f)
        return at.coerceIn(centre + kept - half, centre - kept + half)
    }

    /** The middle value of [values] (the lower one of the middle two); [default] when there are none. */
    fun median(values: List<Float>, default: Float): Float {
        if (values.isEmpty()) return default
        val sorted = values.sorted()
        return sorted[(sorted.size - 1) / 2]
    }
}

/** Which key is under the finger (#401). */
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

/**
 * The extra characters of a held key (#401) as the lens shows them: the usual long-press popup's grid,
 * drawn in the keyboard so the lens can enlarge it. [box] is the whole grid, [cells] one rectangle per
 * option, in the options' order.
 */
data class LensExtrasGrid(val box: LensRect, val cells: List<LensRect>) {
    /** The option whose cell holds [p], or -1 between and outside them: lifting there cancels. */
    fun at(p: LensPoint): Int = cells.indexOfFirst { it.contains(p) }

    companion object {
        /** As many options in a row as the long-press popup puts there. */
        const val MAX_COLUMNS = 5

        /**
         * The grid of [count] options for the key whose face is [key], each cell [cellW] x [cellH] px with
         * [pad] px around them, as the popup lays them out: up to [MAX_COLUMNS] a row, the first option over
         * the key's column, the first row next to the key. It goes above the key where it fits in [area],
         * else below it, else as high as [area] allows (over the key). Narrower cells when [area] is too narrow.
         */
        fun layout(count: Int, key: LensRect, cellW: Float, cellH: Float, pad: Float, area: LensRect): LensExtrasGrid {
            if (count <= 0) return LensExtrasGrid(key, emptyList())
            val columns = minOf(MAX_COLUMNS, count)
            val rows = ceil(count / columns.toFloat()).toInt()
            val w = minOf(cellW, (area.width - 2f * pad) / columns)
            val boxW = columns * w + 2f * pad
            val boxH = rows * cellH + 2f * pad
            val left = (key.centre.x - w / 2f - pad).coerceIn(area.left, maxOf(area.left, area.right - boxW))
            val firstColumn = ((key.centre.x - left - pad) / w).toInt().coerceIn(0, columns - 1)
            val above = key.top - boxH >= area.top
            val below = !above && key.bottom + boxH <= area.bottom
            val top = when {
                above -> key.top - boxH
                below -> key.bottom
                else -> area.top
            }
            val box = LensRect(left, top, left + boxW, top + boxH)
            val cells = (0 until count).map { i ->
                val row = i / columns
                val column = (i % columns + firstColumn) % columns
                // Above the key the first row is the lowest; below it (or over it), the highest.
                val rowTop = if (above) box.bottom - pad - (row + 1) * cellH else box.top + pad + row * cellH
                val x = box.left + pad + column * w
                LensRect(x, rowTop, x + w, rowTop + cellH)
            }
            return LensExtrasGrid(box, cells)
        }
    }
}
