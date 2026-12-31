package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.layout.SplitLayout
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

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
    /** The split keyboard's halves (#1123); null when the rows go across the whole width. */
    val split: SplitPlaces? = null,
) {

    private data class Pos(val x: Double, val y: Double)

    /** Where each letter's key is; two places for a middle letter that stands on both halves, the left one first. */
    private val positions: Map<Char, List<Pos>>
    /** The space bar from its left to its right end; a bar on each half of the split keyboard. */
    private val spaces: List<ClosedFloatingPointRange<Double>>
    private val spaceY: Double

    init {
        val rows = letterRows.map { row -> row.mapNotNull { it.singleOrNull()?.lowercaseChar() } }
            .filter { it.isNotEmpty() }
        // Without a layout there are no neighbours. A merge can still remove an extra space.
        val widest = rows.maxOfOrNull { it.size }?.toDouble() ?: 0.0
        val map = HashMap<Char, List<Pos>>()
        if (split != null) placeHalves(rows, split, shiftKey, map)
        else rows.forEachIndexed { r, row ->
            val isLast = r == rows.lastIndex && rows.size > 1
            val (left, keyWidth) = when {
                !isLast -> 0.0 to widest / row.size
                shiftKey && edgeKeysAsLetters -> (widest / (row.size + 2)).let { it to it }
                // Shift and Delete take about 1.5 key widths each on the last letter row.
                shiftKey -> EDGE_KEYS_WIDTH to (widest - 2 * EDGE_KEYS_WIDTH) / row.size
                // No Shift: the letters and Delete share the row equally.
                else -> 0.0 to widest / (row.size + 1)
            }
            row.forEachIndexed { i, ch -> map[ch] = listOf(Pos((left + (i + 0.5) * keyWidth) * this.keyWidth, r * rowHeight)) }
        }
        positions = map
        spaces = if (split != null) {
            val half = halfWidth(rows, split, shiftKey)
            val right = half + split.gapPerHalf * half
            listOf(half * SPLIT_SPACE_START..half, right..right + half * SPLIT_SPACE_END)
        } else listOf(widest * SPACE_START * keyWidth..widest * SPACE_END * keyWidth)
        spaceY = rows.size * rowHeight + SPACE_ROW_EXTRA
    }

    /** The keys of [row] on each half, with the keys beside the last row's letters counted in. */
    private fun cells(rows: List<List<Char>>, r: Int, split: SplitPlaces, shiftKey: Boolean): Triple<SplitLayout.Halves<Char>, Int, Int> {
        val last = r == rows.lastIndex && rows.size > 1
        return Triple(SplitLayout.halves(rows[r], split.doubleMiddle), if (last && shiftKey) 1 else 0, if (last) 1 else 0)
    }

    /** A half's width: its fullest row in key widths, so a key there is 1 wide, as on the standard layout. */
    private fun halfWidth(rows: List<List<Char>>, split: SplitPlaces, shiftKey: Boolean): Double =
        rows.indices.maxOfOrNull { r ->
            val (halves, shift, delete) = cells(rows, r, split, shiftKey)
            maxOf(halves.left.size + shift, halves.right.size + delete)
        }?.toDouble() ?: 0.0

    private fun placeHalves(rows: List<List<Char>>, split: SplitPlaces, shiftKey: Boolean, map: HashMap<Char, List<Pos>>) {
        val half = halfWidth(rows, split, shiftKey)
        val right = half + split.gapPerHalf * half
        rows.indices.forEach { r ->
            val (halves, shift, delete) = cells(rows, r, split, shiftKey)
            fun place(keys: List<Char>, start: Double, before: Int, after: Int) {
                val width = half / (keys.size + before + after)
                keys.forEachIndexed { i, ch -> map[ch] = map[ch].orEmpty() + Pos(start + (before + i + 0.5) * width, r * rowHeight) }
            }
            place(halves.left, 0.0, shift, 0)
            place(halves.right, right, 0, delete)
        }
    }

    fun contains(ch: Char): Boolean = positions.containsKey(ch)

    /** Unique lower-case letters in character order, so ties on the shipped layouts break as before. */
    internal fun lettersNearSpace(maxDistance: Double): List<Char> =
        positions.keys.filter { it.isLetter() && spaceDistance(it)!! <= maxDistance }.sorted()

    /** Distance between two key centres in key widths, the nearest copies of each; null when either key is not on the layout. */
    fun distance(a: Char, b: Char): Double? = nearest(a, b) { pa, pb -> hypot(pa.x - pb.x, pa.y - pb.y) }

    private inline fun nearest(a: Char, b: Char, distance: (Pos, Pos) -> Double): Double? {
        val from = positions[a] ?: return null
        val to = positions[b] ?: return null
        var least = Double.MAX_VALUE
        for (pa in from) for (pb in to) least = min(least, distance(pa, pb))
        return least
    }

    /**
     * [distance] with the rows as far apart as usual, however far apart this page draws them (#514):
     * which keys are neighbours. Stretched rows only spread the same rows apart on screen; a key
     * above or below is still the next one.
     */
    fun neighbourDistance(a: Char, b: Char): Double? =
        nearest(a, b) { pa, pb -> hypot(pa.x - pb.x, (pa.y - pb.y) / rowHeight * ROW_HEIGHT) }

    /**
     * Centre of the key of [ch] (x, y) in key widths; null when the key is not on the layout. A letter on both
     * halves of the split keyboard has two: the one on [half], the left one when that is not known.
     */
    fun center(ch: Char, half: KeyHalf? = null): Pair<Double, Double>? =
        positions[ch]?.let { if (half == KeyHalf.RIGHT) it.last() else it.first() }?.let { it.x to it.y }

    /** Centre of the key of [ch] nearest to the point [x], [y]: of a letter on both halves, the copy meant there. */
    fun centerNear(ch: Char, x: Double, y: Double): Pair<Double, Double>? =
        positions[ch]?.minByOrNull { hypot(it.x - x, it.y - y) }?.let { it.x to it.y }

    /** Distance from a letter key centre to the nearest point of the space bar. */
    fun spaceDistance(ch: Char): Double? = positions[ch]?.minOf(::spaceDistance)

    private fun spaceDistance(p: Pos): Double =
        spaces.minOf { bar -> hypot(p.x - min(max(p.x, bar.start), bar.endInclusive), p.y - spaceY) }

    /** The split keyboard as drawn (#1123): the gap in widths of one half, and whether the middle letters are on both. */
    data class SplitPlaces(val gapPerHalf: Double, val doubleMiddle: Boolean)

    companion object {
        private const val ROW_HEIGHT = 1.35        // key height + gap, measured in key widths
        private const val EDGE_KEYS_WIDTH = 1.5
        private const val SPACE_START = 0.27       // space bar spans this fraction of the width
        private const val SPACE_END = 0.73
        private const val SPACE_ROW_EXTRA = 0.1
        /** The split keyboard's space bars, in shares of a half: past the page, emoji and comma keys, and up to the period. */
        private const val SPLIT_SPACE_START = 0.45
        private const val SPLIT_SPACE_END = 0.68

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

        /** The split keyboard's keys (#1123), in its own key widths: Shift and Delete as wide as the letters beside them. */
        fun split(letterRows: List<List<String>>, shiftKey: Boolean, split: SplitPlaces, rowStretch: Double = 1.0): KeyGeometry =
            KeyGeometry(letterRows, shiftKey, ROW_HEIGHT * rowStretch, edgeKeysAsLetters = true, split = split)
    }
}
