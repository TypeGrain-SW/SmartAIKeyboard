package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * What a tablet draws unlike a phone (#1124). [secondShift]: another Shift, after Delete. [cells]: a row of
 * fewer keys than this stays in the middle, its keys a [cells]th of the row wide; 0 = every row fills the width.
 * [keyWidth]: how wide a key is where the rows are [KeyGeometry]'s usual row height apart.
 */
data class TabletKeys(val secondShift: Boolean, val cells: Int, val keyWidth: Double)

/**
 * Approximate key centres of one letter layout, in key-width units (the standard layout's: [keyWidth]).
 *
 * Mirrors how DynamicKeyboardView lays keys out: every letter row stretches across the full
 * width with equal-weight keys, except the last letter row, which sits between Shift and Delete.
 * A page whose letters have no case ([shiftKey] false: Hebrew, Arabic, #272) has no Shift: its last
 * row starts at the left edge, and Delete is one more key of the same width at the right (#297).
 * The space bar is below the last letter row, roughly in the middle half.
 *
 * Pure Kotlin (no Android types) so the engine can be tested and evaluated on the JVM.
 */
class KeyGeometry(
    letterRows: List<List<String>>,
    /** Whether the page shows Shift: its [com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec.cased]. */
    shiftKey: Boolean,
    /** Distance between two letter rows' centres, in this geometry's units. */
    private val rowHeight: Double = ROW_HEIGHT,
    /** Shift and Delete as wide as the last row's letters, as DynamicKeyboardView draws them; false: 1.5 key widths each. */
    edgeKeysAsLetters: Boolean = false,
    /**
     * How wide a key of the widest row is in this geometry's units: 1 for the standard layout; wider for
     * the large keys layout ([large]), measured in the standard layout's key widths, as a finger's scatter is.
     */
    val keyWidth: Double = 1.0,
    /** The keys a tablet draws (#1124); null on a phone. */
    tablet: TabletKeys? = null,
) {

    private data class Pos(val x: Double, val y: Double)

    /** What [neighbourDistance] counts keys side by side in: a tablet's wide keys (#1124) are still next to each other. */
    private val besideUnit: Double = if (tablet != null) keyWidth else 1.0

    private val positions: Map<Char, Pos>
    private val spaceLeft: Double
    private val spaceRight: Double
    private val spaceY: Double

    init {
        val rows = letterRows.map { row -> row.mapNotNull { it.singleOrNull()?.lowercaseChar() } }
            .filter { it.isNotEmpty() }
        // Without a layout there are no neighbours. A merge can still remove an extra space.
        val widest = rows.maxOfOrNull { maxOf(it.size, tablet?.cells ?: 0) }?.toDouble() ?: 0.0
        val map = HashMap<Char, Pos>()
        rows.forEachIndexed { r, row ->
            val isLast = r == rows.lastIndex && rows.size > 1
            val (left, keyWidth) = when {
                tablet != null -> {
                    val before = if (isLast && shiftKey) 1 else 0
                    val after = if (!isLast) 0 else if (tablet.secondShift) 2 else 1
                    val keys = before + row.size + after
                    val cell = widest / maxOf(keys, tablet.cells)
                    (widest - keys * cell) / 2 + before * cell to cell
                }
                !isLast -> 0.0 to widest / row.size
                shiftKey && edgeKeysAsLetters -> (widest / (row.size + 2)).let { it to it }
                // Shift and Delete take about 1.5 key widths each on the last letter row.
                shiftKey -> EDGE_KEYS_WIDTH to (widest - 2 * EDGE_KEYS_WIDTH) / row.size
                // No Shift: the letters and Delete share the row equally.
                else -> 0.0 to widest / (row.size + 1)
            }
            row.forEachIndexed { i, ch -> map[ch] = Pos((left + (i + 0.5) * keyWidth) * this.keyWidth, r * rowHeight) }
        }
        positions = map
        spaceLeft = widest * SPACE_START * keyWidth
        spaceRight = widest * SPACE_END * keyWidth
        spaceY = rows.size * rowHeight + SPACE_ROW_EXTRA
    }

    fun contains(ch: Char): Boolean = positions.containsKey(ch)

    /** Unique lower-case letters in character order, so ties on the shipped layouts break as before. */
    internal fun lettersNearSpace(maxDistance: Double): List<Char> =
        positions.mapNotNull { (ch, pos) -> ch.takeIf { it.isLetter() && spaceDistance(pos) <= maxDistance } }.sorted()

    /** Distance between two key centres in key widths; null when either key is not on the layout. */
    fun distance(a: Char, b: Char): Double? {
        val pa = positions[a] ?: return null
        val pb = positions[b] ?: return null
        return hypot(pa.x - pb.x, pa.y - pb.y)
    }

    /**
     * [distance] with the rows as far apart as usual, however far apart this page draws them (#514):
     * which keys are neighbours. Stretched rows only spread the same rows apart on screen; a key
     * above or below is still the next one.
     */
    fun neighbourDistance(a: Char, b: Char): Double? {
        val pa = positions[a] ?: return null
        val pb = positions[b] ?: return null
        return hypot((pa.x - pb.x) / besideUnit, (pa.y - pb.y) / rowHeight * ROW_HEIGHT)
    }

    /** Centre of the key of [ch] (x, y) in key widths; null when the key is not on the layout. */
    fun center(ch: Char): Pair<Double, Double>? = positions[ch]?.let { it.x to it.y }

    /** Distance from a letter key centre to the nearest point of the space bar. */
    fun spaceDistance(ch: Char): Double? = positions[ch]?.let(::spaceDistance)

    private fun spaceDistance(p: Pos): Double {
        val nearestX = min(max(p.x, spaceLeft), spaceRight)
        return hypot(p.x - nearestX, p.y - spaceY)
    }

    companion object {
        private const val ROW_HEIGHT = 1.35        // key height + gap, measured in key widths
        private const val EDGE_KEYS_WIDTH = 1.5
        private const val SPACE_START = 0.27       // space bar spans this fraction of the width
        private const val SPACE_END = 0.73
        private const val SPACE_ROW_EXTRA = 0.1

        /**
         * The keys of the large keys layout (#387), [letterRows] without a digit row, as DynamicKeyboardView
         * draws them: Shift and Delete as wide as a letter. Its keys are wider than the standard layout's,
         * which has [standardKeysAcross] keys in its widest row, in the same keyboard as tall. It is measured
         * in the standard layout's key widths, as a finger's scatter is: its keys are farther apart side by
         * side, and its rows as far apart as the standard layout's, so a slip to a key above or below costs as
         * much as there, and one to a key beside it more.
         */
        fun large(letterRows: List<List<String>>, shiftKey: Boolean, standardKeysAcross: Int, rowStretch: Double = 1.0): KeyGeometry {
            val sizes = letterRows.map { row -> row.count { it.length == 1 } }.filter { it > 0 }
            require(sizes.isNotEmpty() && standardKeysAcross > 0) { "layout has no single-letter keys" }
            return KeyGeometry(
                letterRows, shiftKey, ROW_HEIGHT * rowStretch, edgeKeysAsLetters = true,
                keyWidth = standardKeysAcross.toDouble() / sizes.max(),
            )
        }

        /**
         * The standard layout's keys, its rows [rowStretch] times as far apart as usual: a page without its
         * digit row (the Number row setting off, #387) shares that row's room among its letter rows.
         */
        fun standard(letterRows: List<List<String>>, shiftKey: Boolean, rowStretch: Double = 1.0): KeyGeometry =
            KeyGeometry(letterRows, shiftKey, ROW_HEIGHT * rowStretch)

        /** The standard layout's keys as a [tablet] draws them (#1124); [rowStretch] as for [standard]. */
        fun tablet(letterRows: List<List<String>>, shiftKey: Boolean, tablet: TabletKeys, rowStretch: Double = 1.0): KeyGeometry =
            KeyGeometry(letterRows, shiftKey, ROW_HEIGHT * rowStretch, keyWidth = tablet.keyWidth, tablet = tablet)

        /** How wide a key [widthPx] wide is where rows are [rowStepPx] apart ([TabletKeys.keyWidth]). */
        fun keyWidthOf(widthPx: Double, rowStepPx: Double): Double = widthPx / rowStepPx * ROW_HEIGHT
    }
}
