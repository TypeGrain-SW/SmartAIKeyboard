package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader
import kotlin.math.exp
import kotlin.math.ln

/**
 * Word bigram model P(word | previous word), Witten-Bell interpolated with the lexicon's
 * unigram probabilities:
 *
 *   P(w | v) = (c(v, w) + T(v) * P(w)) / (c(v) + T(v))
 *
 * where c(v) is the number of pair occurrences that start with v and T(v) the number of
 * different words seen after v. A previous word with no pairs falls back to P(w).
 * [START] stands for the beginning of a sentence.
 */
class BigramModel private constructor(
    private val lexicon: Lexicon,
    private val pairs: LongIntMap,
    private val followerTotal: IntArray,
    private val followerTypes: IntArray,
) {
    private val startId get() = lexicon.size

    /** The endings seen after each word, for the pairs the data lacks ([formLogProb], #416). */
    private val endings = Endings.build(lexicon, pairs, followerTotal)

    /** Context id for [previous] ([START] at a sentence start); null when the word is unknown. */
    fun contextId(previous: String): Int? =
        if (previous == START) startId else lexicon.rank(previous.lowercase())

    /**
     * [contextId] of [previous], already looked up in [dictionary] as [id] ([WordIndex.ABSENT]: not
     * there): that id itself when these are the pairs of [dictionary] and [previous] has no capital
     * to lower, so the word is not looked up twice (#644 stage 1b). Otherwise as [contextId].
     */
    internal fun contextId(previous: String, id: Int, dictionary: Lexicon): Int? =
        if (dictionary === lexicon && id != WordIndex.ABSENT && previous != START && !hasCapital(previous)) id
        else contextId(previous)

    /**
     * Whether [word] has a character that lowercase() changes, by code point. Character.toLowerCase,
     * not isUpperCase: some characters lower without being capital letters (the Roman numeral
     * U+216B on Android), and lowercase() lowers each code point through it (its special cases, U+0130
     * and the capital sigma, are lowered by it too).
     */
    private fun hasCapital(word: String): Boolean {
        var i = 0
        while (i < word.length) {
            val cp = word.codePointAt(i)
            if (Character.toLowerCase(cp) != cp) return true
            i += Character.charCount(cp)
        }
        return false
    }

    fun logProb(contextId: Int, id: Int): Double {
        val total = followerTotal[contextId]
        if (total == 0) return lexicon.logProb(id)
        val types = followerTypes[contextId]
        val count = pairs[key(contextId, id)]
        return ln((count + types * exp(lexicon.logProb(id))) / (total + types))
    }

    /**
     * [logProb] of a word as one of the forms a word may take after [contextId] (#416): the share
     * left for words never seen after the context goes to each word by how common it is and by how
     * common its ending is there ([Endings.logRatio]). After "без" a noun the pair data never saw
     * there scores higher in "ов" (genitive plural) than in "ом" (instrumental), whichever form is
     * the more common one; a pair the data has keeps its own count.
     */
    fun formLogProb(contextId: Int, id: Int): Double {
        val unseen = lexicon.logProb(id) + endings.logRatio(contextId, id)
        val total = followerTotal[contextId]
        if (total == 0) return unseen
        val types = followerTypes[contextId]
        val count = pairs[key(contextId, id)]
        return ln((count + types * exp(unseen)) / (total + types))
    }

    /** [Endings.logRatio] of [word] (lower case, perhaps no dictionary word) after [contextId]. */
    fun endingLogRatio(contextId: Int, word: String): Double = endings.logRatio(contextId, word)

    /** Whether the pair data has the word [id] right after the context [contextId] at least once. */
    fun hasPair(contextId: Int, id: Int): Boolean = pairs[key(contextId, id)] > 0

    /**
     * The pairs of two words ([START] left out) that make up at least [minShare] of the count of
     * all such pairs, each as (first word id, second word id, count) (#414).
     */
    fun frequentPairs(minShare: Double): List<Triple<Int, Int, Int>> {
        var total = 0L
        for (contextId in 0 until startId) total += followerTotal[contextId]
        val minCount = minShare * total
        val out = ArrayList<Triple<Int, Int, Int>>()
        pairs.forEach { key, count ->
            val first = (key ushr 32).toInt()
            if (first != startId && count >= minCount) out += Triple(first, key.toInt(), count)
        }
        return out
    }

    /**
     * [logProb] with the pair count lowered by [share] of the context's pairs. The word pair data
     * split hyphenated words ("кто-то" was counted as "кто то"), so the share of [contextId] that
     * was a hyphenated word is no evidence for the two separate words.
     */
    fun logProbWithout(contextId: Int, id: Int, share: Double): Double {
        val total = followerTotal[contextId]
        if (total == 0) return lexicon.logProb(id)
        val types = followerTypes[contextId]
        val count = maxOf(0.0, pairs[key(contextId, id)] - share * total)
        return ln((count + types * exp(lexicon.logProb(id))) / (total + types))
    }

    /**
     * log of the share of probability left for words never seen after this context, T(v) / (c(v) + T(v)).
     * The fewer different words follow a context, the less likely an unknown word is after it.
     */
    fun unseenLogWeight(contextId: Int): Double {
        val total = followerTotal[contextId]
        if (total == 0) return 0.0
        val types = followerTypes[contextId]
        return ln(types.toDouble() / (total + types))
    }

    companion object {
        const val START = "<s>"

        /** Reads `previous word<TAB>count` lines; pairs with a word missing from [lexicon] are skipped. */
        fun load(reader: BufferedReader, lexicon: Lexicon): BigramModel {
            val contexts = lexicon.size + 1 // the extra slot is START
            val total = IntArray(contexts)
            val types = IntArray(contexts)
            val pairs = LongIntMap(1 shl 16)
            reader.forEachLine { line ->
                val space = line.indexOf(' ')
                val tab = line.indexOf('\t')
                if (space <= 0 || tab <= space) return@forEachLine
                val first = line.substring(0, space)
                // idOf, not rank: no boxed id for each of the millions of lookups (#644).
                val a = if (first == START) contexts - 1 else lexicon.idOf(first)
                if (a < 0) return@forEachLine
                val b = lexicon.idOf(line.substring(space + 1, tab))
                if (b < 0) return@forEachLine
                val count = line.substring(tab + 1).trim().toIntOrNull() ?: return@forEachLine
                pairs.add(key(a, b), count)
                total[a] += count
                types[a]++
            }
            return BigramModel(lexicon, pairs, total, types)
        }

        private fun key(a: Int, b: Int): Long = (a.toLong() shl 32) or b.toLong()
    }
}
