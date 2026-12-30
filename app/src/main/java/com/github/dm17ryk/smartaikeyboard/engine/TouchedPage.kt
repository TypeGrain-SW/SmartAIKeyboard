package com.github.dm17ryk.smartaikeyboard.engine

import java.util.Locale

/**
 * One language's letter page as the phone draws it, to read touches made on another page (#982): a finger that
 * goes by the phone's own places hits other letters than one that goes by a computer keyboard's
 * ([LetterPlaces]), since the pages have more or fewer keys in a row.
 *
 * Places are in shares of the keyboard's width and in rows, so both pages lie on each other as on the screen.
 *
 * [standardKeysAcross]: of the large keys layout, the keys of the standard page's widest row, null for the
 * standard page; [rowStretch]: how much farther apart than usual the rows are drawn (as [KeyGeometry] takes them);
 * [tablet]: the keys a tablet draws (#1124).
 */
class TouchedPage(
    rows: List<List<String>>, shiftKey: Boolean, standardKeysAcross: Int? = null, rowStretch: Double = 1.0, tablet: TabletKeys? = null,
) {

    private class Key(val char: Char, val x: Double, val row: Int, val width: Double)

    private val keys: List<Key>
    private val byChar: Map<Char, Key>
    /** Between two rows, in shares of the width: a row's usual height is measured in the standard page's keys. */
    private val rowHeight: Double

    init {
        val letters = rows.map { row -> row.mapNotNull { it.singleOrNull()?.lowercaseChar() } }.filter { it.isNotEmpty() }
        keys = letters.flatMapIndexed { r, row ->
            val last = r == letters.lastIndex && letters.size > 1
            // DynamicKeyboardView draws Shift and Delete, beside the last row, as wide as its letters.
            val left = if (last && shiftKey) 1 else 0
            val keysInRow = row.size + left + if (last) (if (tablet?.secondShift == true) 2 else 1) else 0
            val across = maxOf(keysInRow, tablet?.cells ?: 0).toDouble()
            val start = (across - keysInRow) / 2 + left
            row.mapIndexed { i, c -> Key(c, (start + i + 0.5) / across, r, 1 / across) }
        }
        byChar = keys.associateBy { it.char }
        val widest = maxOf(letters.maxOfOrNull { it.size } ?: 1, tablet?.cells ?: 0)
        rowHeight = ROW_HEIGHT * rowStretch / (standardKeysAcross?.toDouble() ?: (widest * (tablet?.keyWidth ?: 1.0)))
    }

    /** A letter a touch may have meant, and what it costs against the nearest one. */
    private class Near(val char: Char, val cost: Double)

    /** A word of the other page: its [id] is its rank, [surprise] how rare it is, [cost] how far the touches are from its keys. */
    class Found(val word: String, val id: Int, val cost: Double, val surprise: Double, val learned: Boolean = false)

    /** The letters of this page near a [touch] on the key of [typed] of the page [shown]; null when that has no such key. */
    private fun near(typed: Char, touch: Touch, shown: TouchedPage, most: Double): List<Near>? {
        val key = shown.byChar[typed] ?: return null
        val x = key.x + touch.dx * key.width
        val y = key.row + touch.dy * key.width / shown.rowHeight
        val far = keys.map { k ->
            val dx = (x - k.x) / k.width
            val dy = (y - k.row) * rowHeight / k.width
            k to (dx * dx + dy * dy) / (2 * SCATTER * SCATTER)
        }
        val least = far.minOf { it.second }
        return far.filter { it.second - least <= most }.map { (k, cost) -> Near(k.char, cost - least) }
    }

    companion object {
        /** A row's height in key widths. */
        private const val ROW_HEIGHT = 1.35
        /** How far from the middle of a key fingers land, in key widths. */
        private const val SCATTER = 0.3

        private fun plain(c: Char): Char = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD)[0]

        /** The rank a learned word is taken for: the user writes it, however rare it is in the language. */
        private const val LEARNED_RANK = 1_000

        /**
         * The words of [lexicon], and those of [learned], that the [touches] of [typed] (lower case), made on the page
         * [shown], spell on the page [other], their letters together at most [slack] off. None when a letter has no
         * touch, was picked with the lens, or is not on [shown].
         */
        fun read(
            typed: String, touches: List<Touch?>, shown: TouchedPage, other: TouchedPage, lexicon: Lexicon, slack: Double,
            learned: List<String> = emptyList(),
        ): List<Found> {
            if (typed.isEmpty() || touches.size != typed.length) return emptyList()
            val near = typed.mapIndexed { i, c ->
                val touch = touches[i]?.takeIf { !it.picked } ?: return emptyList()
                other.near(c, touch, shown, slack) ?: return emptyList()
            }
            fun cost(i: Int, c: Char): Double = near[i].firstOrNull { it.char == c }?.cost ?: Double.POSITIVE_INFINITY
            val out = ArrayList<Found>()
            fun walk(node: Int, i: Int, cost: Double) {
                if (i == near.size) {
                    val id = lexicon.wordAt(node)
                    if (id >= 0) out += Found(lexicon.word(id), id, cost, -lexicon.logProb(id))
                    return
                }
                var child = lexicon.firstChild(node)
                while (child >= 0) {
                    val next = cost + cost(i, lexicon.nodeChar(child))
                    if (next <= slack) walk(child, i + 1, next)
                    child = lexicon.nextSibling(child)
                }
            }
            lexicon.nodeFor("")?.let { walk(it, 0, 0.0) }
            for (word in learned) {
                // A letter without a key of its own is on the key of its plain letter: "ё" on "е".
                val folded = word.lowercase(Locale.ROOT).map { c -> if (c in other.byChar) c else plain(c) }
                if (folded.size != near.size || lexicon.size == 0) continue
                val cost = folded.indices.sumOf { cost(it, folded[it]) }
                val id = minOf(LEARNED_RANK, lexicon.size - 1)
                if (cost <= slack) out += Found(word.lowercase(Locale.ROOT), id, cost, -lexicon.logProb(id), learned = true)
            }
            return out
        }
    }
}
