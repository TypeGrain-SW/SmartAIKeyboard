package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.Touch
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
    /** The keys as a tablet draws them (#1124); null: this class's own places, as on a phone. */
    private val drawn: DrawnKeys? = null,
    /** How many of this keyboard's rows a finger's scatter over one row of the phone upright covers (rows of another height). */
    val scatterRows: Double = 1.0,
) {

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

    val width: Double = physicalWidth ?: rows.maxOf { it.size }.toDouble()

    private val spaceStart = width * (drawn?.spaceStart ?: SPACE_START)
    private val spaceEnd = width * (drawn?.spaceEnd ?: SPACE_END)

    private val centers: Map<Char, Pair<Double, Double>> = buildMap {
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
    val space: Pair<Double, Double> = (if (drawn == null) width / 2 else (spaceStart + spaceEnd) / 2) to rows.size * ROW_HEIGHT + SPACE_ROW_EXTRA

    /** Where the letters of the last row start and end: between Shift (if any) and Delete. */
    val lastRowStart: Double = left(rows.lastIndex)
    val lastRowEnd: Double = lastRowStart + rows.last().size * keyWidth(rows.lastIndex)

    /** Centres of Shift (null on a page without one) and Delete, either side of the last letter row. */
    val shift: Pair<Double, Double>? = if (shiftKey) lastRowStart / 2 to rows.lastIndex * ROW_HEIGHT else null
    val delete: Pair<Double, Double> = (lastRowEnd + width) / 2 to rows.lastIndex * ROW_HEIGHT

    fun center(ch: Char): Pair<Double, Double>? = centers[casing.lower(ch)]

    fun slot(ch: Char): Slot? = slots[casing.lower(ch)]

    /** Width of the key of [ch] (keys of the last row are narrower), in key widths of a full row. */
    fun keyWidth(ch: Char): Double? = slot(ch)?.let { keyWidth(it.row) }

    /** The width a typist's scatter on the key of [ch] is measured in. */
    fun scatterWidth(ch: Char): Double? = keyWidth(ch)?.let { scatterUnit ?: it }

    /** A phone's key width here: the measure of what a finger does beside the space bar. */
    val reach: Double get() = scatterUnit ?: 1.0

    /**
     * The letters whose centres are within [NEIGHBOUR_DISTANCE] of the centre of [ch]; on [drawn] keys as if the
     * widest row's were one unit wide, so a key has the same neighbours on a wide keyboard (#1132).
     */
    fun neighbours(ch: Char): List<Char> {
        val (x, y) = center(ch) ?: return emptyList()
        val unit = if (drawn == null) 1.0 else width / rows.maxOf { it.size }
        return centers.filter { (c, p) -> c != casing.lower(ch) && hypot((p.first - x) / unit, p.second - y) <= NEIGHBOUR_DISTANCE }
            .keys.toList()
    }

    fun hit(x: Double, y: Double): Hit {
        val r = floor(y / ROW_HEIGHT + 0.5).toInt()
        return when {
            r < 0 -> Hit.Off
            // The space row is the bottom edge of the keyboard: a press that overshoots down still lands on it.
            r >= rows.size -> if (x in spaceStart..spaceEnd) Hit.Space else Hit.Off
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
    private fun left(r: Int): Double = when {
        drawn != null -> drawn.rows[r].first * width
        !isLast(r) || !shiftKey -> 0.0
        edgeKeysAsLetters -> keyWidth(r)
        else -> EDGE_KEYS_WIDTH
    }
    private fun keyWidth(r: Int): Double = when {
        drawn != null -> drawn.rows[r].second * width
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
        /** Keys side by side or diagonally next to each other in the next row. */
        const val NEIGHBOUR_DISTANCE = 1.6
    }
}

/** Letter rows and a space bar as drawn, in shares of the keyboard's width: each row's left edge and key width. */
internal class DrawnKeys(val rows: List<Pair<Double, Double>>, val spaceStart: Double, val spaceEnd: Double) {
    companion object {
        /** Every row fills the width with equal keys, Shift (if any) and Delete beside the last one's letters. */
        fun phoneRows(letters: List<Int>, shiftKey: Boolean, spaceStart: Double, spaceEnd: Double) = DrawnKeys(
            letters.mapIndexed { r, count ->
                val before = if (r == letters.lastIndex && shiftKey) 1 else 0
                val key = 1.0 / (before + count + if (r == letters.lastIndex) 1 else 0)
                before * key to key
            },
            spaceStart, spaceEnd,
        )
    }
}
