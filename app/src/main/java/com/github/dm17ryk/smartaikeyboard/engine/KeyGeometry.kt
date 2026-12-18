package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Approximate key centres of one letter layout, in key-width units.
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
) {

    private data class Pos(val x: Double, val y: Double)

    private val positions: Map<Char, Pos>
    private val spaceLeft: Double
    private val spaceRight: Double
    private val spaceY: Double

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
                // Shift and Delete take about 1.5 key widths each on the last letter row.
                shiftKey -> EDGE_KEYS_WIDTH to (widest - 2 * EDGE_KEYS_WIDTH) / row.size
                // No Shift: the letters and Delete share the row equally.
                else -> 0.0 to widest / (row.size + 1)
            }
            row.forEachIndexed { i, ch -> map[ch] = Pos(left + (i + 0.5) * keyWidth, r * ROW_HEIGHT) }
        }
        positions = map
        spaceLeft = widest * SPACE_START
        spaceRight = widest * SPACE_END
        spaceY = rows.size * ROW_HEIGHT + SPACE_ROW_EXTRA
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

    /** Centre of the key of [ch] (x, y) in key widths; null when the key is not on the layout. */
    fun center(ch: Char): Pair<Double, Double>? = positions[ch]?.let { it.x to it.y }

    /** Distance from a letter key centre to the nearest point of the space bar. */
    fun spaceDistance(ch: Char): Double? = positions[ch]?.let(::spaceDistance)

    private fun spaceDistance(p: Pos): Double {
        val nearestX = min(max(p.x, spaceLeft), spaceRight)
        return hypot(p.x - nearestX, p.y - spaceY)
    }

    private companion object {
        const val ROW_HEIGHT = 1.35        // key height + gap, measured in key widths
        const val EDGE_KEYS_WIDTH = 1.5
        const val SPACE_START = 0.27       // space bar spans this fraction of the width
        const val SPACE_END = 0.73
        const val SPACE_ROW_EXTRA = 0.1
    }
}
