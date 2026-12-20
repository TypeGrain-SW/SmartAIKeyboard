package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.ime.FinalEditLearner

/**
 * Word-free stand-ins for the letters of a debug event (#336), worked out on the phone from the whole
 * event when it is logged, so "Anonymous typing stats" can drop every letter and still feed the
 * typing simulator's fit (#250): which row a letter key is in ([Layout.row]), and what kind of slip a
 * correction fixed and where in the word ([slip]). Only names from fixed sets and numbers.
 *
 * Only the row, not the place in it: a key at a row's end would name its letter (q, p, a, l, z, m on
 * QWERTY), and a finer place, such as thirds of a row, would make a word a T9-like code. Three rows
 * of seven or more letters each leave a word far from spelled out.
 *
 * Pure Kotlin, so it is tested on the JVM.
 */
object WordFree {
    /**
     * The letter layout typed on: its rows, as the corrector gets them, and its key centres as drawn
     * ([geometry]: the large keys layout's when it is on, #387, so a slip is told by the keys the user saw).
     */
    class Layout(rows: List<List<String>>, val geometry: KeyGeometry) {
        /** The standard layout of [rows]. */
        constructor(rows: List<List<String>>, shiftKey: Boolean) : this(rows, KeyGeometry(rows, shiftKey))

        private val letters: List<List<Char>> = rows.map { row -> row.mapNotNull { it.singleOrNull()?.lowercaseChar() } }.filter { it.isNotEmpty() }

        /** The row (top, middle, bottom) of [key]'s letter; null for any other key. */
        fun row(key: String): String? {
            val c = key.singleOrNull()?.lowercaseChar() ?: return null
            val r = letters.indexOfFirst { c in it }.takeIf { it >= 0 } ?: return null
            return when (r) {
                0 -> "top"
                letters.lastIndex -> "bottom"
                else -> "middle"
            }
        }
    }

    /**
     * What a typed word and the word it became show, as SlipFit (the simulator's fit) counts it: one
     * edit, or a space typed, lost or put in a letter's place. [pos] is where in the typed word, for an
     * edit of letters.
     */
    data class Slip(val kind: String, val pos: Int? = null)

    const val NEIGHBOUR = "NEIGHBOUR"
    const val OTHER_SUBSTITUTION = "OTHER_SUBSTITUTION"
    const val OMISSION = "OMISSION"
    const val DOUBLING = "DOUBLING"
    const val INSERTION = "INSERTION"
    const val TRANSPOSITION = "TRANSPOSITION"
    const val LETTER_FOR_SPACE = "LETTER_FOR_SPACE"
    const val SPACE_FOR_LETTER = "SPACE_FOR_LETTER"
    const val MISSED_SPACE = "MISSED_SPACE"
    /** More than one edit. */
    const val OTHER = "OTHER"

    /** Keys whose centres are this close (key widths) are neighbours, as in the simulator's keyboard. */
    const val NEIGHBOUR_DISTANCE = 1.6

    /** A longer word gets no edit count: the distance takes time in the square of the length. */
    const val MAX_EDIT_LENGTH = 48

    /**
     * How many edits (FinalEditLearner.editDistance) [a] is from [b]: 0 at once for the same word,
     * null when either is longer than [MAX_EDIT_LENGTH].
     */
    fun edits(a: String, b: String): Int? = when {
        a == b -> 0
        maxOf(a.length, b.length) > MAX_EDIT_LENGTH -> null
        else -> FinalEditLearner.editDistance(a, b)
    }

    /** The slip that turns [intendedRaw] into [typedRaw]; null when they are the same word. */
    fun slip(typedRaw: String, intendedRaw: String, geometry: KeyGeometry?): Slip? {
        val typed = typedRaw.lowercase()
        val intended = intendedRaw.lowercase()
        if (typed == intended) return null
        if (' ' in typed && ' ' !in intended) {
            val parts = typed.split(' ')
            val letters = parts.sumOf { it.length }
            return Slip(if (parts.size == 2 && intended.length in letters..letters + 1) SPACE_FOR_LETTER else OTHER)
        }
        if (' ' in intended && ' ' !in typed) {
            return Slip(
                when {
                    intended.length == typed.length && intended.indices.count { intended[it] != typed[it] } == 1 -> LETTER_FOR_SPACE
                    intended.length == typed.length + 1 && intended.replaceFirst(" ", "") == typed -> MISSED_SPACE
                    else -> OTHER
                },
            )
        }
        return edit(typed, intended, geometry) ?: Slip(OTHER)
    }

    private fun edit(typed: String, intended: String, geometry: KeyGeometry?): Slip? {
        val i = typed.indices.firstOrNull { it >= intended.length || typed[it] != intended[it] } ?: typed.length
        return when (typed.length - intended.length) {
            0 -> {
                val diffs = typed.indices.filter { typed[it] != intended[it] }
                when {
                    diffs.size == 1 -> {
                        val d = geometry?.distance(intended[i], typed[i])
                        Slip(if (d != null && d <= NEIGHBOUR_DISTANCE) NEIGHBOUR else OTHER_SUBSTITUTION, i)
                    }
                    diffs.size == 2 && diffs[1] == i + 1 && typed[i] == intended[i + 1] && typed[i + 1] == intended[i] -> Slip(TRANSPOSITION, i)
                    else -> null
                }
            }
            -1 -> if (typed == intended.removeRange(i, i + 1)) Slip(OMISSION, i) else null
            1 -> if (typed.removeRange(i, i + 1) == intended) {
                Slip(if (typed[i] == typed.getOrNull(i - 1) || typed[i] == typed.getOrNull(i + 1)) DOUBLING else INSERTION, i)
            } else {
                null
            }
            else -> null
        }
    }

    /**
     * The word-free fields to add to event [event] with [fields] (the whole event, words and all),
     * typed on [layout]: a letter key's row; a word's, pick's or undo's edit count ([edits]); a
     * correction's, pick's, merge's or finished-text edit's slip; the typed length of a finished-text
     * event, and of the word a contraction's correction is of ([claimedLength]); a merge's part lengths. The words themselves stay in [fields]: the scrubber drops them below Debug mode. Called
     * only for an event that is recorded, so none of this work is done while nothing is logged.
     */
    fun extra(event: String, fields: Map<String, Any?>, layout: Layout?): List<Pair<String, Any?>> {
        fun text(key: String) = fields[key] as? String
        fun slipFields(typed: String?, became: String?): List<Pair<String, Any?>> {
            if (typed == null || became == null) return emptyList()
            val slip = slip(typed, became, layout?.geometry) ?: return emptyList()
            return listOfNotNull("slip" to slip.kind, slip.pos?.let { "slipAt" to it })
        }
        fun editFields(from: String?, to: String?): List<Pair<String, Any?>> =
            listOfNotNull(if (from != null && to != null) edits(from, to)?.let { "edits" to it } else null)
        return when (event) {
            "key" -> text("k")?.let { layout?.row(it) }?.let { listOf("row" to it) }.orEmpty()
            "word" -> editFields(text("typed"), text("committed")) +
                if (fields["corrected"] == true) slipFields(text("typed"), text("committed")) else emptyList()
            "contraction" -> listOfNotNull(text("typed")?.let { "len" to claimedLength(it, text("committed")) }) +
                slipFields(text("typed"), text("committed"))
            // A suggestion picked for the word being typed, or for the word the cursor was put in (#385).
            "pick", "cursor_pick" -> editFields(text("typed"), text("picked")) + slipFields(text("typed"), text("picked"))
            // The word before the last one read again with the word after it (#495): changed or offered.
            "recheck" -> editFields(text("typed"), text("committed")) +
                if (fields["made"] == true) slipFields(text("typed"), text("committed")) else emptyList()
            "merge" -> (fields["parts"] as? List<*>).let { parts ->
                // The parts' lengths: which corrections of the parts the merged word replaces.
                listOfNotNull(parts?.takeIf { p -> p.all { it is String } }?.let { p -> "lens" to p.map { (it as String).length } }) +
                    slipFields(parts?.joinToString(" "), text("merged"))
            }
            "learn_fix" -> listOfNotNull(text("typed")?.let { "len" to it.length }) + slipFields(text("typed"), text("final"))
            "learn_revert" -> listOfNotNull(text("typed")?.let { "len" to it.length })
            // The restored word against the correction it took back, without the space after it.
            "undo" -> editFields(text("restored"), text("committed")?.trimEnd())
            else -> emptyList()
        }
    }

    /**
     * The length of the word a contraction's correction is of: the word before the apostrophe when the
     * ending after it stays ("o'm" to "i'm": 1), as the finished-text check names it; otherwise the whole
     * typed text.
     */
    private fun claimedLength(typed: String, committed: String?): Int {
        val cut = typed.indexOfFirst { !it.isLetter() }
        return if (cut > 0 && committed != null && committed.endsWith(typed.substring(cut))) cut else typed.length
    }
}
