package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader
import kotlin.math.exp
import kotlin.math.ln

// Compiled into buildSrc as well (the dictionary compiler, #644 stage 2): it loads the pairs from
// their text with [load] and writes them into the compiled file. Kotlin and Java libraries only.

/**
 * Word bigram model P(word | previous word), Witten-Bell interpolated with the lexicon's
 * unigram probabilities:
 *
 *   P(w | v) = (c(v, w) + T(v) * P(w)) / (c(v) + T(v))
 *
 * where c(v) is the number of pair occurrences that start with v and T(v) the number of
 * different words seen after v. A previous word with no pairs falls back to P(w).
 * [START] stands for the beginning of a sentence.
 *
 * The pairs are read from their text onto the heap ([load]) or from the language's compiled file,
 * mapped ([compiled], #644 stage 2); both give the same counts, totals and frequent pairs.
 */
class BigramModel private constructor(
    private val lexicon: Lexicon,
    internal val pairs: PairTable,
    /** The endings seen after each word, for the pairs the data lacks ([formLogProb], #416). */
    internal val endings: Endings,
    /** That of the language, for the word before ([contextId]). */
    private val casing: Casing,
) {
    private val startId get() = lexicon.size

    /** Whether these are the pairs of [dictionary] (its ids). */
    internal fun isOver(dictionary: Lexicon): Boolean = dictionary === lexicon

    /** Context id for [previous] ([START] at a sentence start); null when the word is unknown. */
    fun contextId(previous: String): Int? =
        if (previous == START) startId else lexicon.rank(casing.lower(previous))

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
        val total = pairs.total(contextId)
        if (total == 0) return lexicon.logProb(id)
        val types = pairs.types(contextId)
        val count = pairs.count(contextId, id)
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
        val total = pairs.total(contextId)
        if (total == 0) return unseen
        val types = pairs.types(contextId)
        val count = pairs.count(contextId, id)
        return ln((count + types * exp(unseen)) / (total + types))
    }

    /** [Endings.logRatio] of [word] (lower case, perhaps no dictionary word) after [contextId]. */
    fun endingLogRatio(contextId: Int, word: String): Double = endings.logRatio(contextId, word)

    /**
     * The least count a pair has in the data (#1081): 1 in the app's own lists, but 5 to 57 in the language packs, which are
     * cut to their most frequent pairs. All pairs are gone through once, when first asked for, as [frequentPairs] does.
     */
    private val leastKept: Int by lazy { pairs.leastCount() }

    /** Whether the data was cut to its more frequent pairs ([leastKept]): a pair it lacks may have been seen. */
    val isCut: Boolean get() = leastKept > 1

    /**
     * The most [logProb] may be for a pair the data lacks (#1081): it may have been seen up to once less than the least count
     * kept ([leastKept]), though never more often than the word is anywhere. The same as [logProb] for a pair the data has,
     * and for every pair where nothing was cut.
     */
    fun logProbAtMost(contextId: Int, id: Int): Double {
        val seen = logProb(contextId, id)
        if (!isCut || hasPair(contextId, id)) return seen
        val cut = ln((leastKept - 1.0) / (pairs.total(contextId) + pairs.types(contextId)))
        return maxOf(seen, minOf(cut, lexicon.logProb(id)))
    }
    /** Whether the pair data has the word [id] right after the context [contextId] at least once. */
    fun hasPair(contextId: Int, id: Int): Boolean = pairs.count(contextId, id) > 0

    /** How many pairs of two words the data counts in all ([START] left out); summed once, when first asked for. */
    private val allPairs: Long by lazy { pairs.allPairs() }

    /** log of the share the words [first] and [second] side by side have of all pairs (#1200); null when the data lacks them. */
    fun pairShare(first: Int, second: Int): Double? =
        pairs.count(first, second).takeIf { it > 0 }?.let { ln(it.toDouble() / allPairs) }

    /**
     * The pairs of two words ([START] left out) that make up at least [minShare] of the count of
     * all such pairs, each as (first word id, second word id, count) (#414), in the order of the
     * pair table built from the text: the glued pairs built from them depend on it where two tie.
     */
    fun frequentPairs(minShare: Double): List<Triple<Int, Int, Int>> = pairs.frequentPairs(minShare)

    /**
     * [logProb] with the pair count lowered by [share] of the context's pairs. The word pair data
     * split hyphenated words ("кто-то" was counted as "кто то"), so the share of [contextId] that
     * was a hyphenated word is no evidence for the two separate words.
     */
    fun logProbWithout(contextId: Int, id: Int, share: Double): Double {
        val total = pairs.total(contextId)
        if (total == 0) return lexicon.logProb(id)
        val types = pairs.types(contextId)
        val count = maxOf(0.0, pairs.count(contextId, id) - share * total)
        return ln((count + types * exp(lexicon.logProb(id))) / (total + types))
    }

    /**
     * log of the share of probability left for words never seen after this context, T(v) / (c(v) + T(v)).
     * The fewer different words follow a context, the less likely an unknown word is after it.
     */
    fun unseenLogWeight(contextId: Int): Double {
        val total = pairs.total(contextId)
        if (total == 0) return 0.0
        val types = pairs.types(contextId)
        return ln(types.toDouble() / (total + types))
    }

    /**
     * The pair counts of the contexts: a dictionary word id, or [Lexicon.size] for the sentence start.
     * The counts are a [LongIntTable] keyed by (context, word): the [LongIntMap] read from the text,
     * or its copy in the compiled file, slot for slot, so both list the pairs in the same order.
     */
    internal abstract class PairTable {
        /** The counts by (context id << 32 | word id). */
        abstract val map: LongIntTable

        /** The contexts: the dictionary's words and the sentence start after them. */
        abstract val contexts: Int

        /** All the pairs counted after [contextId]: c(v). */
        abstract fun total(contextId: Int): Int

        /** How many different words came after [contextId]: T(v). */
        abstract fun types(contextId: Int): Int

        /** How many times the word [id] came right after [contextId]; 0 when never. */
        fun count(contextId: Int, id: Int): Int = map[key(contextId, id)]

        /** The count of all pairs, those after the sentence start left out. */
        fun allPairs(): Long {
            var total = 0L
            for (contextId in 0 until contexts - 1) total += total(contextId)
            return total
        }

        /** The least count a pair has; 0 without pairs. */
        fun leastCount(): Int {
            var least = Int.MAX_VALUE
            map.forEach { _, count -> if (count in 1 until least) least = count }
            return if (least == Int.MAX_VALUE) 0 else least
        }

        /**
         * [BigramModel.frequentPairs]: in the order of [map]'s slots. A pair whose word ids are not the
         * dictionary's (a damaged key of a compiled file; never one read from the text) is skipped, so
         * its words can be looked up.
         */
        fun frequentPairs(minShare: Double): List<Triple<Int, Int, Int>> {
            val startId = contexts - 1
            val minCount = minShare * allPairs()
            val out = ArrayList<Triple<Int, Int, Int>>()
            map.forEach { key, count ->
                val first = (key ushr 32).toInt()
                val second = key.toInt()
                if (first in 0 until startId && second in 0 until startId && count >= minCount) out += Triple(first, second, count)
            }
            return out
        }
    }

    /** The pairs read from their text ([load]): the table the compiled file is written from. */
    internal class HeapPairs(override val map: LongIntMap, val totals: IntArray, val typeCounts: IntArray) : PairTable() {
        override val contexts: Int get() = totals.size
        override fun total(contextId: Int): Int = totals[contextId]
        override fun types(contextId: Int): Int = typeCounts[contextId]
    }

    companion object {
        const val START = "<s>"

        /**
         * In the text of the pairs, in place of the second word: how often words that are not named were seen after the
         * first, and how many different ones (tools/dict_pairs, #1119).
         */
        private const val OTHERS = "*"
        private const val KINDS = "#"

        /**
         * The pairs and endings compiled into [lexicon]'s file (#644 stage 2), read through its map;
         * null when [lexicon] is not mapped or its file holds no pairs (the caller reads the text).
         */
        fun compiled(lexicon: Lexicon, casing: Casing = Casing.PLAIN): BigramModel? {
            val compiled = (lexicon.store as? MappedLexiconStore)?.compiledPairs() ?: return null
            return BigramModel(lexicon, compiled.pairs, compiled.endings, casing)
        }

        /**
         * Reads `previous word<TAB>count` lines; pairs with a word missing from [lexicon] are skipped. [OTHERS] and [KINDS]
         * add to what was counted after the first word, and to no word.
         */
        fun load(reader: BufferedReader, lexicon: Lexicon, casing: Casing = Casing.PLAIN): BigramModel {
            val contexts = lexicon.size + 1 // the extra slot is START
            val total = IntArray(contexts)
            val types = IntArray(contexts)
            val others = IntArray(contexts)
            val pairs = LongIntMap(1 shl 16)
            reader.forEachLine { line ->
                val space = line.indexOf(' ')
                val tab = line.indexOf('\t')
                if (space <= 0 || tab <= space) return@forEachLine
                val first = line.substring(0, space)
                // idOf, not rank: no boxed id for each of the millions of lookups (#644).
                val a = if (first == START) contexts - 1 else lexicon.idOf(first)
                if (a < 0) return@forEachLine
                val second = line.substring(space + 1, tab)
                val b = lexicon.idOf(second)
                if (b < 0 && second != OTHERS && second != KINDS) return@forEachLine
                val count = line.substring(tab + 1).trim().toIntOrNull() ?: return@forEachLine
                if (b < 0) {
                    if (second == KINDS) {
                        types[a] += count
                    } else {
                        total[a] += count
                        others[a] += count
                    }
                    return@forEachLine
                }
                pairs.add(key(a, b), count)
                total[a] += count
                types[a]++
            }
            return BigramModel(lexicon, HeapPairs(pairs, total, types), Endings.build(lexicon, pairs, total, others), casing)
        }

        internal fun key(a: Int, b: Int): Long = (a.toLong() shl 32) or b.toLong()
    }
}
