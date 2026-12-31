package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.KeyHalf
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.layout.SplitLayout
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Key rectangles of one letter layout, in key widths, laid out like
 * [com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry] and DynamicKeyboardView: every letter row
 * spans the full width, the last letter row sits between Shift and Delete, and the space bar takes
 * the middle of the row below. Row y is the row's centre; rows are [ROW_HEIGHT] apart. Without
 * [shiftKey] (letters without case: Hebrew, Arabic) the last row starts at the left edge and Delete
 * is one more key of the same width at its right end (#297).
 */
internal class SimKeyboard(
    letterRows: List<List<String>>,
    val shiftKey: Boolean,
    /**
     * #387 PHASE 1 EVAL: the keyboard's width in key widths of today's layout (null: its widest row), so a
     * reflowed layout keeps today's physical size and its keys get wider; rows stay [ROW_HEIGHT] apart.
     */
    physicalWidth: Double? = null,
    /** Shift and Delete as wide as the last row's letters, as DynamicKeyboardView draws them; false: 1.5 key widths each. */
    private val edgeKeysAsLetters: Boolean = false,
    /** The width a typist's scatter is measured in for every key (null: the key's own width). */
    private val scatterUnit: Double? = null,
    /** That of the page's language: "İ" is typed on the Turkish key i (#1100). */
    val casing: Casing = Casing.PLAIN,
    /** The split keyboard (#1123), its keys laid out as KeyGeometry.split has them; null for whole rows. */
    split: KeyGeometry.SplitPlaces? = null,
) {

    /** A key of the split keyboard: [ch] null for Shift and Delete. */
    private class Rect(val ch: Char?, val row: Int, val left: Double, val width: Double, val half: KeyHalf) {
        val center get() = left + width / 2 to row * ROW_HEIGHT
    }

    /** A space bar and the letters above it: where a press aimed at it lands. */
    class Bar(val center: Pair<Double, Double>, val lettersFrom: Double, val lettersTo: Double)


    sealed interface Hit {
        /**
         * A letter key, with where on it the finger landed: the offset from its centre in widths of
         * that key, as DynamicKeyboardView reports it.
         */
        data class Key(val ch: Char, val touch: Touch) : Hit
        data object Space : Hit
        /** Shift, Delete, the digit row or a key beside the space bar: no letter, no space. */
        data object Off : Hit
    }

    private val rows: List<List<Char>> = letterRows
        .map { row -> row.mapNotNull { it.singleOrNull()?.lowercaseChar() } }
        .filter { it.isNotEmpty() }

    private val half: Double = if (split == null) 0.0 else rows.indices.maxOf { r ->
        val h = SplitLayout.halves(rows[r], split.doubleMiddle)
        maxOf(h.left.size + (if (isLast(r) && shiftKey) 1 else 0), h.right.size + if (isLast(r)) 1 else 0)
    }.toDouble()
    private val rightStart: Double = half * (1 + (split?.gapPerHalf ?: 0.0))

    private val rects: List<Rect> = if (split == null) emptyList() else rows.indices.flatMap { r ->
        val h = SplitLayout.halves(rows[r], split.doubleMiddle)
        val left = (if (isLast(r) && shiftKey) listOf<Char?>(null) else emptyList()) + h.left
        val right = h.right + if (isLast(r)) listOf<Char?>(null) else emptyList()
        left.mapIndexed { i, c -> Rect(c, r, i * half / left.size, half / left.size, KeyHalf.LEFT) } +
            right.mapIndexed { i, c -> Rect(c, r, rightStart + i * half / right.size, half / right.size, KeyHalf.RIGHT) }
    }
    private val copies: Map<Char, List<Rect>> = rects.filter { it.ch != null }.groupBy { it.ch!! }

    val width: Double = if (split != null) rightStart + half else physicalWidth ?: rows.maxOf { it.size }.toDouble()

    private val centers: Map<Char, Pair<Double, Double>> = if (split != null) copies.mapValues { it.value.first().center } else buildMap {
        rows.forEachIndexed { r, row ->
            val left = left(r)
            val keyWidth = keyWidth(r)
            row.forEachIndexed { i, ch -> put(ch, (left + (i + 0.5) * keyWidth) to r * ROW_HEIGHT) }
        }
    }

    /** Where a letter key sits: its row and column, out of how many rows and how many keys in its row. */
    data class Slot(val row: Int, val col: Int, val cols: Int, val rows: Int)

    private val slots: Map<Char, Slot> = buildMap {
        rows.forEachIndexed { r, row -> row.forEachIndexed { i, ch -> put(ch, Slot(r, i, row.size, rows.size)) } }
    }

    /** The letters of the layout, row by row (lower case). */
    val letters: List<Char> get() = rows.flatten()

    /** Centre of the space bar. */
    val space: Pair<Double, Double> = width / 2 to rows.size * ROW_HEIGHT + SPACE_ROW_EXTRA

    /** Where the letters of the last row start and end: between Shift (if any) and Delete. */
    val lastRowStart: Double = left(rows.lastIndex)
    val lastRowEnd: Double = lastRowStart + rows.last().size * keyWidth(rows.lastIndex)

    /** Centres of Shift (null on a page without one) and Delete, either side of the last letter row. */
    val shift: Pair<Double, Double>? = if (shiftKey) lastRowStart / 2 to rows.lastIndex * ROW_HEIGHT else null
    val delete: Pair<Double, Double> = (lastRowEnd + width) / 2 to rows.lastIndex * ROW_HEIGHT

    fun center(ch: Char): Pair<Double, Double>? = centers[casing.lower(ch)]

    /** [center]; of a letter on both halves, the copy for the other thumb than the last press at [from] used. */
    fun center(ch: Char, from: Pair<Double, Double>?): Pair<Double, Double>? {
        val two = copies[casing.lower(ch)]?.takeIf { it.size > 1 } ?: return center(ch)
        return (if (from != null && from.first < width / 2) two.last() else two.first()).center
    }

    /** The space bar pressed after a press at [from]: split, the other thumb's. */
    fun bar(from: Pair<Double, Double>?): Bar {
        if (rects.isEmpty()) return Bar(space, lastRowStart, lastRowEnd)
        val side = if (from != null && from.first < width / 2) KeyHalf.RIGHT else KeyHalf.LEFT
        val letters = rects.filter { it.row == rows.lastIndex && it.half == side && it.ch != null }
        val (start, end) = bars[side.ordinal]
        return Bar((start + end) / 2 to space.second, letters.first().left, letters.last().let { it.left + it.width })
    }

    /** The space bars, in the same shares of a half as KeyGeometry has them. */
    private val bars: List<Pair<Double, Double>> get() = listOf(half * SPLIT_SPACE_START to half, rightStart to rightStart + half * SPLIT_SPACE_END)

    fun slot(ch: Char): Slot? = slots[casing.lower(ch)]

    /** Width of the key of [ch] (keys of the last row are narrower), in key widths of a full row. */
    fun keyWidth(ch: Char): Double? = copies[casing.lower(ch)]?.first()?.width ?: slot(ch)?.let { keyWidth(it.row) }

    /** The width a typist's scatter on the key of [ch] is measured in. */
    fun scatterWidth(ch: Char): Double? = keyWidth(ch)?.let { scatterUnit ?: it }

    /** The letters whose centres are within [NEIGHBOUR_DISTANCE] of the centre of [ch]. */
    fun neighbours(ch: Char): List<Char> {
        val (x, y) = center(ch) ?: return emptyList()
        if (copies.isNotEmpty()) return copies.filter { (c, at) ->
            c != casing.lower(ch) && at.any { a -> copies.getValue(casing.lower(ch)).any { b ->
                hypot(a.center.first - b.center.first, a.center.second - b.center.second) <= NEIGHBOUR_DISTANCE
            } }
        }.keys.toList()
        return centers.filter { (c, p) -> c != casing.lower(ch) && hypot(p.first - x, p.second - y) <= NEIGHBOUR_DISTANCE }
            .keys.toList()
    }

    /** As SplitGap does it: a press just past a half's inner edge lands on that edge. */
    private fun intoHalf(x: Double): Double {
        if (rects.isEmpty()) return x
        val reach = SplitLayout.reach(rightStart - half, 1.0)
        return when {
            x >= half && x < half + reach -> half - INSIDE
            x < rightStart && x >= rightStart - reach -> rightStart
            else -> x
        }
    }

    fun hit(at: Double, y: Double): Hit {
        val x = intoHalf(at)
        val r = floor(y / ROW_HEIGHT + 0.5).toInt()
        return when {
            r < 0 -> Hit.Off
            rects.isNotEmpty() -> {
                if (r >= rows.size) return if (bars.any { x >= it.first && x <= it.second }) Hit.Space else Hit.Off
                val key = rects.firstOrNull { it.row == r && x >= it.left && x < it.left + it.width } ?: return Hit.Off
                val (cx, cy) = key.center
                Hit.Key(key.ch ?: return Hit.Off, Touch(((x - cx) / key.width).toFloat(), ((y - cy) / key.width).toFloat(), half = key.half))
            }
            // The space row is the bottom edge of the keyboard: a press that overshoots down still lands on it.
            r >= rows.size -> if (x >= width * SPACE_START && x <= width * SPACE_END) Hit.Space else Hit.Off
            else -> {
                val keyWidth = keyWidth(r)
                val i = floor((x - left(r)) / keyWidth).toInt()
                val ch = rows[r].getOrNull(i) ?: return Hit.Off
                val (cx, cy) = centers.getValue(ch)
                Hit.Key(ch, Touch(((x - cx) / keyWidth).toFloat(), ((y - cy) / keyWidth).toFloat()))
            }
        }
    }

    private fun isLast(r: Int) = r == rows.lastIndex && rows.size > 1
    private fun left(r: Int) = when {
        !isLast(r) || !shiftKey -> 0.0
        edgeKeysAsLetters -> keyWidth(r)
        else -> EDGE_KEYS_WIDTH
    }
    private fun keyWidth(r: Int) = when {
        !isLast(r) -> width / rows[r].size
        // Shift and Delete as wide as a letter, as KeyGeometry.large lays them out.
        shiftKey && edgeKeysAsLetters -> width / (rows[r].size + 2)
        shiftKey -> (width - 2 * EDGE_KEYS_WIDTH) / rows[r].size
        else -> width / (rows[r].size + 1) // Delete is one more key of the same width
    }

    companion object {
        // The same numbers as KeyGeometry.
        const val ROW_HEIGHT = 1.35
        const val EDGE_KEYS_WIDTH = 1.5
        const val SPACE_START = 0.27
        const val SPACE_END = 0.73
        const val SPACE_ROW_EXTRA = 0.1
        const val SPLIT_SPACE_START = 0.45
        const val SPLIT_SPACE_END = 0.68
        /** Keys side by side or diagonally next to each other in the next row. */
        const val NEIGHBOUR_DISTANCE = 1.6
        private const val INSIDE = 1e-6
    }
}
