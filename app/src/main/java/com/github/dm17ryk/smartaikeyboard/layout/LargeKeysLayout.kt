package com.github.dm17ryk.smartaikeyboard.layout

import kotlin.math.roundToInt

/**
 * The Large keys layout (#387), for people who see poorly: no digit row, and the letters in four rows
 * instead of three, so every row holds fewer keys and each key gets wider. The digits move to the first
 * ten letter keys, as the first long-press option and the corner hint (1 on the first key, 0 on the tenth).
 *
 * Built from any layout file ([KeyboardSpec] with the digits in row 0), so every alphabet gets it without
 * a table of its own: the keys keep their reading order, left to right and row by row, and Shift and
 * Delete stay at the ends of the last letter row (only Delete where the letters have no case, #272).
 *
 * The result has no digit row unless asked for one (the Number row setting): then the layout file's
 * digit row stays above the four letter rows.
 */
object LargeKeysLayout {

    /** Letter rows of the layout: the digit row's room holds the fourth. */
    const val LETTER_ROWS = 4

    /** How the letters are spread over the four rows. */
    enum class Arrangement {
        /** The keys in reading order, the same number on every row (26 Latin letters: 7/7/6/6). */
        EVEN,

        /**
         * Each row of the layout keeps its keys where it can: the widest row is cut in two halves until
         * there are four rows (QWERTY: qwert / yuiop / asdfghjkl / zxcvbnm). Positions stay familiar,
         * and the first ten keys are still the top row's, but the rows that are not cut keep their width.
         */
        ROWS,

        /**
         * The keys in reading order, every row as wide as the others: Shift and Delete count as keys of the
         * last row, so it gets fewer letters (26 Latin letters: 7/7/7/5, every key the same width).
         */
        EVEN_WIDTH,
    }

    /** Keys beside the last row's letters: Shift and Delete, or only Delete where letters have no case. */
    fun edgeKeys(cased: Boolean): Int = if (cased) 2 else 1

    /**
     * The four rows of [spec] (a layout file: digits in row 0, then its letter rows) in [arrangement].
     * Without [digitRow] the digits of row 0 go to the first keys in reading order, ahead of their own
     * long-press options; with it (the Number row setting on) row 0 stays above the four rows.
     */
    fun reflow(spec: KeyboardSpec, arrangement: Arrangement, digitRow: Boolean = false): KeyboardSpec {
        require(spec.digitRow && spec.rows.size >= 2) { "a layout needs a digit row and letter rows" }
        val letterRows = spec.rows.drop(1).map { it.keys }.filter { it.isNotEmpty() }
        val keys = if (digitRow) letterRows.flatten() else withDigits(letterRows.flatten(), spec.rows.first())
        val sizes = rowSizes(letterRows.map { it.size }, edgeKeys(spec.cased), arrangement)
        val rows = ArrayList<RowSpec>(sizes.size + 1)
        if (digitRow) rows += spec.rows.first()
        var start = 0
        for (size in sizes) {
            rows += RowSpec(keys.subList(start, start + size).toList())
            start += size
        }
        return spec.copy(rows = rows, digitRow = digitRow, largeKeys = true)
    }

    /**
     * [spec] (a layout file) without its digit row (the Number row setting off, #387): its letter rows
     * as they are, the digits on the first keys in reading order, as the large keys layout has them.
     */
    fun withoutDigitRow(spec: KeyboardSpec): KeyboardSpec {
        require(spec.digitRow && spec.rows.size >= 2) { "a layout needs a digit row and letter rows" }
        val letterRows = spec.rows.drop(1).filter { it.keys.isNotEmpty() }
        val keys = withDigits(letterRows.flatMap { it.keys }, spec.rows.first())
        var start = 0
        val rows = letterRows.map { row -> RowSpec(keys.subList(start, start + row.keys.size).toList()).also { start += row.keys.size } }
        return spec.copy(rows = rows, digitRow = false)
    }

    /** [keys] with the labels of [digitRow] on the first of them, one each. */
    private fun withDigits(keys: List<KeySpec>, digitRow: RowSpec): List<KeySpec> {
        val digits = digitRow.keys.map { it.label }.filter { it.isNotEmpty() }
        return keys.mapIndexed { i, key -> digits.getOrNull(i)?.let { withDigit(key, it) } ?: key }
    }

    /**
     * How many keys each of the four rows gets, for a layout whose letter rows hold [rows] keys and whose
     * last row has [edgeKeys] keys beside its letters ([edgeKeys]).
     */
    fun rowSizes(rows: List<Int>, edgeKeys: Int, arrangement: Arrangement): List<Int> {
        val total = rows.sum()
        require(total >= LETTER_ROWS) { "too few keys for $LETTER_ROWS rows: $total" }
        return when (arrangement) {
            Arrangement.EVEN -> spread(total, LETTER_ROWS)
            Arrangement.EVEN_WIDTH -> spread(total + edgeKeys, LETTER_ROWS).let { slots ->
                slots.dropLast(1) + (slots.last() - edgeKeys)
            }.takeIf { it.last() >= 1 } ?: spread(total, LETTER_ROWS)
            Arrangement.ROWS -> if (rows.size > LETTER_ROWS) spread(total, LETTER_ROWS) else splitWidest(rows, edgeKeys)
        }
    }

    /**
     * Each row's key width as a share of the keyboard's width: every row spans the width in equal keys,
     * the last one with its [edgeKeys] beside the letters, as DynamicKeyboardView draws them.
     */
    fun keyShares(rows: List<Int>, edgeKeys: Int): List<Double> =
        rows.mapIndexed { r, n -> 1.0 / (n + if (r == rows.lastIndex) edgeKeys else 0) }

    /**
     * How many keys of the narrowest width fit across [spec]'s letter rows: its fullest row, Shift and
     * Delete counted on the last one. The keys are the keyboard's width divided by this.
     */
    fun keysAcross(spec: KeyboardSpec): Int {
        val sizes = spec.letterRows.map { it.keys.size }.filter { it > 0 }
        return keyShares(sizes, edgeKeys(spec.cased)).minOrNull()?.let { (1 / it).roundToInt() } ?: 1
    }

    /** [total] in [parts] near-equal parts, the larger ones first. */
    private fun spread(total: Int, parts: Int): List<Int> = List(parts) { i -> total / parts + if (i < total % parts) 1 else 0 }

    /** Cuts the row with the most keys (Shift and Delete counted) in two until there are four rows; the upper one on a tie. */
    private fun splitWidest(rows: List<Int>, edgeKeys: Int): List<Int> {
        val out = rows.toMutableList()
        while (out.size < LETTER_ROWS) {
            val slots = out.mapIndexed { r, n -> n + if (r == out.lastIndex) edgeKeys else 0 }
            val widest = out.indices.filter { out[it] >= 2 }.maxByOrNull { slots[it] }
                ?: return spread(rows.sum(), LETTER_ROWS)
            val n = out[widest]
            out[widest] = n - n / 2
            out.add(widest + 1, n / 2)
        }
        return out
    }

    /** [key] with [digit] as its first long-press option, shown in its corner. */
    private fun withDigit(key: KeySpec, digit: String): KeySpec {
        val options = listOf(digit) + key.options.filter { it != digit }
        val oneEach = options.all { it.codePointCount(0, it.length) == 1 }
        return key.copy(longPress = options.joinToString(if (oneEach) "" else " "), hint = true)
    }
}
