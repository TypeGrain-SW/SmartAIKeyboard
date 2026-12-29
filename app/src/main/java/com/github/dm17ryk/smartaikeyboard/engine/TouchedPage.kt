package com.github.dm17ryk.smartaikeyboard.engine

import java.util.Locale

/**
 * One language's letter page as the phone draws it, to read touches made on another page (#982): a finger that
 * goes by the phone's own places hits other letters than one that goes by a computer keyboard's
 * ([LetterPlaces]), since the pages have more or fewer keys in a row.
 *
 * Places are in shares of the keyboard's width and in rows, so both pages lie on each other as on the screen.
 */
class TouchedPage(rows: List<List<String>>, shiftKey: Boolean, largeKeys: Boolean = false) {

    private class Key(val char: Char, val x: Double, val row: Int, val width: Double)

    private val keys: List<Key>
    private val byChar: Map<Char, Key>

    init {
        val letters = rows.map { row -> row.mapNotNull { it.singleOrNull()?.lowercaseChar() } }.filter { it.isNotEmpty() }
        keys = letters.flatMapIndexed { r, row ->
            val last = r == letters.lastIndex && letters.size > 1
            val edge = if (largeKeys) 1.0 else EDGE_KEYS
            val left = if (last && shiftKey) edge else 0.0
            val across = row.size + left + if (last) (if (shiftKey) edge else 1.0) else 0.0
            row.mapIndexed { i, c -> Key(c, (left + i + 0.5) / across, r, 1 / across) }
        }
        byChar = keys.associateBy { it.char }
    }

    /** A letter a touch may have meant, and what it costs against the nearest one. */
    private class Near(val char: Char, val cost: Double)

    /** A word of the other page: its [id] is its rank, [surprise] how rare it is, [cost] how far the touches are from its keys. */
    class Found(val word: String, val id: Int, val cost: Double, val surprise: Double)

    /** The letters of this page near a [touch] on the key of [typed] of the page [shown]; null when that has no such key. */
    private fun near(typed: Char, touch: Touch?, shown: TouchedPage, most: Double): List<Near>? {
        val key = shown.byChar[typed] ?: return null
        val x = key.x + (touch?.dx ?: 0f) * key.width
        val y = key.row + (touch?.dy ?: 0f) / ROW_HEIGHT
        val far = keys.map { k ->
            val dx = (x - k.x) / k.width
            val dy = (y - k.row) * ROW_HEIGHT
            k to (dx * dx + dy * dy) / (2 * SCATTER * SCATTER)
        }
        val least = far.minOf { it.second }
        return far.filter { it.second - least <= most }.map { (k, cost) -> Near(k.char, cost - least) }
    }

    companion object {
        /** Shift and Delete, in letter keys of the last row; a page without Shift draws Delete as one key. */
        private const val EDGE_KEYS = 1.5
        /** A row's height in key widths. */
        private const val ROW_HEIGHT = 1.35
        /** How far from the middle of a key fingers land, in key widths. */
        private const val SCATTER = 0.3

        const val SLACK = 2.0
        const val SHARE = 1.0
        val LIMITS = intArrayOf(0, 0, 0, 3_000, 30_000, 100_000, Int.MAX_VALUE)
        val LIMITS_IF_CORRECTED = intArrayOf(0, 0, 0, 300, 1_000, 30_000, 100_000)

        /** The words of [lexicon] that the [touches] of [typed], made on the page [shown], spell on the page [other], at most [slack] off. */
        fun read(typed: String, touches: List<Touch?>, shown: TouchedPage, other: TouchedPage, lexicon: Lexicon, slack: Double): List<Found> {
            val near = typed.lowercase(Locale.ROOT).mapIndexed { i, c -> other.near(c, touches.getOrNull(i), shown, slack) ?: return emptyList() }
            val out = ArrayList<Found>()
            fun walk(node: Int, i: Int, cost: Double) {
                if (i == near.size) {
                    val id = lexicon.wordAt(node)
                    if (id >= 0) out += Found(lexicon.word(id), id, cost, -lexicon.logProb(id))
                    return
                }
                var child = lexicon.firstChild(node)
                while (child >= 0) {
                    val c = lexicon.nodeChar(child)
                    near[i].firstOrNull { it.char == c && cost + it.cost <= slack }?.let { walk(child, i + 1, cost + it.cost) }
                    child = lexicon.nextSibling(child)
                }
            }
            lexicon.nodeFor("")?.let { walk(it, 0, 0.0) }
            return out
        }
    }
}
