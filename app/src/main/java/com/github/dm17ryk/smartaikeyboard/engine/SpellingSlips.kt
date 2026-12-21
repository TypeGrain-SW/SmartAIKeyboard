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
 */
class SpellingSlips(costs: Map<Pair<Char, Char>, Double>) {

    /** For each typed letter, the letters it may stand for and the cost of each. */
    private val byTyped: Map<Char, List<Pair<Char, Double>>> = costs.entries
        .groupBy({ it.key.first }, { it.key.second to it.value })

    private val costs: Map<Pair<Char, Char>, Double> = costs.toMap()

    val isEmpty: Boolean get() = costs.isEmpty()

    val size: Int get() = costs.size

    /** The cost of [typed] written where [meant] was meant, or null when that is no spelling slip here. */
    fun cost(meant: Char, typed: Char): Double? = costs[typed to meant]

    /** The letters [typed] may have been written for, each with its cost; empty for none. */
    fun meantFor(typed: Char): List<Pair<Char, Double>> = byTyped[typed].orEmpty()

    companion object {
        val EMPTY = SpellingSlips(emptyMap())

        /** No slip is free: a letter for another is always some error. */
        const val MIN_COST = 0.0

        /** A slip dearer than a far key ([Corrector.Config.farSubCost]) would explain nothing. */
        const val MAX_COST = 2.5

        fun load(reader: BufferedReader): SpellingSlips = SpellingSlips(
            reader.lineSequence()
                .map { it.substringBefore('#').trim() }
                .mapNotNull(::parse)
                .toMap(),
        )

        private fun parse(line: String): Pair<Pair<Char, Char>, Double>? {
            val parts = line.split('\t').map(String::trim)
            if (parts.size != 3) return null
            val typed = parts[0].singleOrNull()?.lowercaseChar() ?: return null
            val meant = parts[1].singleOrNull()?.lowercaseChar() ?: return null
            val cost = parts[2].toDoubleOrNull() ?: return null
            if (typed == meant || !typed.isLetter() || !meant.isLetter() || cost <= MIN_COST || cost > MAX_COST) return null
            return (typed to meant) to cost
        }
    }
}
