package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader

/**
 * Letters a writer of one language puts in place of others by how a word sounds, not by where the
 * finger lands (#497): the spelling channel of the corrector, next to the keyboard's own (the
 * distance between keys, the touches). Russian writes an unstressed "и" as "е" ("дезайнер" for
 * "дизайнер"), English an unstressed "a" as "e" ("seperate"). The keys of such letters are often
 * far apart, so by key distance the word costs as much as a far slip of the finger, and a clean
 * tap right on the key is evidence against a slip of the finger, not against a slip of spelling.
 *
 * Each slip has a direction: "е" typed for "и" is one slip, "и" typed for "е" another, and each
 * has its own cost (the corrector's typing cost, as [Corrector.Config.missCost] is one). A letter
 * pair a language does not list is no spelling slip there. A language without a file has none
 * ([EMPTY]): its words are corrected by the keyboard's distances alone, as before.
 *
 * Read from assets/spelling/<lang>.txt ([LanguageEntry.SPELLING]), one "typed<TAB>meant<TAB>cost"
 * line per slip, letters in lower case. "#" starts a comment. Lines that do not parse are skipped,
 * and so is a cost outside ([MIN_COST], [MAX_COST]].
 *
 * A fourth field [KEYS] makes a slip one the keys' own search takes too, for a typed word the
 * dictionary lacks ([forKeys], #705): Russian "ь" for "ъ", a letter behind a long press that many
 * writers never type. A typed [LEFT_OUT] ("-") stands for the letter left out ([leftOutCost]).
 *
 * A line of one word is a [realWords] word (#848). A version before it skips such a line as one
 * that does not parse.
 */
class SpellingSlips(
    costs: Map<Pair<Char, Char>, Double>,
    /** The cost of each letter left out ([LEFT_OUT]), by the letter meant. */
    leftOut: Map<Char, Double> = emptyMap(),
    /** The slips ([costs] keys, and [LEFT_OUT] to a letter) the keys' search takes too ([KEYS]). */
    private val keys: Set<Pair<Char, Char>> = emptySet(),
    /**
     * Real words the dictionary lacks that lie one slip of this table from a dictionary word
     * ("перифразировать", "интраверт"), in lower case (#848). Only the rarer words' slip rule reads
     * them, and leaves them as typed: they are not known, offered or learned for it.
     */
    val realWords: Set<String> = emptySet(),
) {

    /** For each typed letter, the letters it may stand for and the cost of each. */
    private val byTyped: Map<Char, List<Pair<Char, Double>>> = costs.entries
        .groupBy({ it.key.first }, { it.key.second to it.value })

    private val costs: Map<Pair<Char, Char>, Double> = costs.toMap()

    private val leftOut: Map<Char, Double> = leftOut.toMap()

    val isEmpty: Boolean get() = costs.isEmpty() && leftOut.isEmpty()

    /** The letters written for others; the letters left out ([leftOutCost]) are not counted. */
    val size: Int get() = costs.size

    /** The cost of [typed] written where [meant] was meant, or null when that is no spelling slip here. */
    fun cost(meant: Char, typed: Char): Double? = costs[typed to meant]

    /** The cost of [meant] left out, or null when leaving it out is no spelling slip here. */
    fun leftOutCost(meant: Char): Double? = leftOut[meant]

    /** The letters with a [leftOutCost]. */
    val leftOutLetters: Set<Char> get() = leftOut.keys

    /** The letters [typed] may have been written for, each with its cost; empty for none. */
    fun meantFor(typed: Char): List<Pair<Char, Double>> = byTyped[typed].orEmpty()

    /** Only the slips marked [KEYS]: those the keys' search takes for a word the dictionary lacks. */
    val forKeys: SpellingSlips by lazy {
        SpellingSlips(costs.filterKeys { it in keys }, leftOut.filterKeys { (LEFT_OUT to it) in keys }, keys)
    }

    companion object {
        val EMPTY = SpellingSlips(emptyMap())

        /** No slip is free: a letter for another is always some error. */
        const val MIN_COST = 0.0

        /** A slip dearer than a far key ([Corrector.Config.farSubCost]) would explain nothing. */
        const val MAX_COST = 2.5

        /** Typed in place of a letter: the letter was left out. */
        const val LEFT_OUT = '-'

        /** The fourth field of a slip the keys' search takes too. */
        const val KEYS = "keys"

        private class Slip(val typed: Char, val meant: Char, val cost: Double, val keys: Boolean)

        fun load(reader: BufferedReader): SpellingSlips {
            val lines = reader.lineSequence().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }.toList()
            val slips = lines.mapNotNull(::parse)
            val (out, written) = slips.partition { it.typed == LEFT_OUT }
            return SpellingSlips(
                written.associate { (it.typed to it.meant) to it.cost },
                out.associate { it.meant to it.cost },
                slips.filter { it.keys }.mapTo(HashSet()) { it.typed to it.meant },
                lines.filter { l -> l.length > 1 && l.all(Char::isLetter) }.mapTo(HashSet()) { it.lowercase() },
            )
        }

        private fun parse(line: String): Slip? {
            val parts = line.split('\t').map(String::trim)
            if (parts.size != 3 && !(parts.size == 4 && parts[3] == KEYS)) return null
            val typed = parts[0].singleOrNull()?.lowercaseChar() ?: return null
            val meant = parts[1].singleOrNull()?.lowercaseChar() ?: return null
            val cost = parts[2].toDoubleOrNull() ?: return null
            if (typed == meant || !(typed.isLetter() || typed == LEFT_OUT) || !meant.isLetter() || cost <= MIN_COST || cost > MAX_COST) return null
            return Slip(typed, meant, cost, keys = parts.size == 4)
        }
    }
}
