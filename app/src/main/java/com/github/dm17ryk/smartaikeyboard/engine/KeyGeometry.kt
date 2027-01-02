package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where a tablet draws the space bar (#1124), from [spaceStart] to [spaceEnd] in shares of the keyboard's width.
 * Its letters stand where a phone draws them. Distances stay in key widths as on a phone, though a tablet's keys
 * are wider for their height: measured in dp, a slip to the key beside looked unlikely, and typing on such keys
 * was corrected worse (TabletKeysEvalTest).
 */
data class TabletKeys(val spaceStart: Double, val spaceEnd: Double)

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
    /** Where a tablet draws its space bar (#1124); null on a phone. */
    tablet: TabletKeys? = null,
) {

    private data class Pos(val x: Double, val y: Double)


    private val positions: Map<Char, Pos>
    private val spaceLeft: Double
    private val spaceRight: Double
    private val spaceY: Double
    private val rowCount: Int

    init {
        val rows = letterRows.map { row -> row.mapNotNull { it.singleOrNull()?.lowercaseChar() } }
            .filter { it.isNotEmpty() }
        // Without a layout there are no neighbours. A merge can still remove an extra space.
        val widest = rows.maxOfOrNull { it.size }?.toDouble() ?: 0.0
        val map = HashMap<Char, Pos>()
        rows.forEachIndexed { r, row ->
            val isLast = r == rows.lastIndex && rows.size > 1
            val (left, keyWidth) = when {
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
        rowCount = rows.size
        spaceLeft = widest * (tablet?.spaceStart ?: SPACE_START) * keyWidth
        spaceRight = widest * (tablet?.spaceEnd ?: SPACE_END) * keyWidth
        spaceY = rows.size * rowHeight + SPACE_ROW_EXTRA
    }

    fun contains(ch: Char): Boolean = positions.containsKey(ch)

    /**
     * Unique lower-case letters in character order, so ties on the shipped layouts break as before.
     * Measured as [neighbourSpaceDistance] has them: the row gap takes no letter away from the space bar (#1248).
     */
    internal fun lettersNearSpace(maxDistance: Double): List<Char> =
        positions.mapNotNull { (ch, pos) -> ch.takeIf { it.isLetter() && neighbourSpaceDistance(pos) <= maxDistance } }.sorted()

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
        return hypot(pa.x - pb.x, (pa.y - pb.y) / rowHeight * ROW_HEIGHT)
    }

    /** [spaceDistance] with the rows as far apart as usual, as [neighbourDistance] has them (#788). */
    fun neighbourSpaceDistance(ch: Char): Double? = positions[ch]?.let(::neighbourSpaceDistance)

    /**
     * The key's row and the space bar's are counted again at the usual height, not scaled, so that every gap
     * gives the very number the usual gap does (#1248).
     */
    private fun neighbourSpaceDistance(p: Pos): Double =
        spaceDistance(p.x, (p.y / rowHeight).roundToInt() * ROW_HEIGHT, rowCount * ROW_HEIGHT + SPACE_ROW_EXTRA)

    /** Centre of the key of [ch] (x, y) in key widths; null when the key is not on the layout. */
    fun center(ch: Char): Pair<Double, Double>? = positions[ch]?.let { it.x to it.y }

    /** Distance from a letter key centre to the nearest point of the space bar. */
    fun spaceDistance(ch: Char): Double? = positions[ch]?.let(::spaceDistance)

    private fun spaceDistance(p: Pos): Double = spaceDistance(p.x, p.y, spaceY)

    private fun spaceDistance(x: Double, y: Double, barY: Double): Double {
        val nearestX = min(max(x, spaceLeft), spaceRight)
        return hypot(x - nearestX, y - barY)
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

        /** The standard layout's keys as a [tablet] draws them (#1124), Shift and Delete as wide as a letter; [rowStretch] as for [standard]. */
        fun tablet(letterRows: List<List<String>>, shiftKey: Boolean, tablet: TabletKeys, rowStretch: Double = 1.0): KeyGeometry =
            KeyGeometry(letterRows, shiftKey, ROW_HEIGHT * rowStretch, edgeKeysAsLetters = true, tablet = tablet)

    }
}
