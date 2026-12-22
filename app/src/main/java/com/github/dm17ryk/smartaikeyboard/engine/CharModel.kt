package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.ln

/**
 * Letter n-gram model ("does this look like a word of the language?").
 *
 * Trained on dictionary word types, so it scores how word-like a string is: real but unseen
 * words ("лабиринтов", "כשחוצים") follow the language's spelling patterns, typos usually do not.
 * Order-[ORDER] Witten-Bell interpolation down to a uniform distribution over the alphabet.
 *
 * Each history length has its own maps, leaving all 64 bits of a Long for four full Kotlin Chars.
 * The keys live only in memory, built from the dictionary when the language loads.
 */
class CharModel private constructor(
    private val counts: Array<Counts>,
    private val alphabetSize: Int,
) {
    private class Counts {
        // The shortest histories need only the empty key or one entry per letter.
        val ngrams = LongIntMap(initialCapacity = 64)
        val historyCount = LongIntMap(initialCapacity = 64)
        val historyTypes = LongIntMap(initialCapacity = 64)
    }

    /** Natural-log probability of [word] (lower-case) including the end-of-word symbol. */
    fun logProb(word: String): Double {
        var lp = 0.0
        val padded = START.toString().repeat(ORDER - 1) + word + END
        for (i in ORDER - 1 until padded.length) lp += ln(prob(padded, i, ORDER - 1))
        return lp
    }

    /** P(padded[i] | previous [historyLen] chars), interpolated with shorter histories. */
    private fun prob(padded: String, i: Int, historyLen: Int): Double {
        if (historyLen < 0) return 1.0 / (alphabetSize + 1)
        val lower = prob(padded, i, historyLen - 1)
        val order = counts[historyLen]
        val key = pack(padded, i - historyLen, i + 1)
        val history = key ushr Char.SIZE_BITS
        val hCount = order.historyCount[history]
        if (hCount == 0) return lower
        val types = order.historyTypes[history]
        val count = order.ngrams[key]
        return (count + types * lower) / (hCount + types).toDouble()
    }

    companion object {
        const val ORDER = 4
        private const val START = '\u0002'
        private const val END = '\u0003'

        fun train(words: Iterable<String>): CharModel {
            val counts = Array(ORDER) { Counts() }
            val alphabet = HashSet<Char>()
            for (w in words) {
                alphabet.addAll(w.toList())
                val padded = START.toString().repeat(ORDER - 1) + w + END
                for (i in ORDER - 1 until padded.length) {
                    for (h in counts.indices) counts[h].ngrams.increment(pack(padded, i - h, i + 1))
                }
            }
            for (order in counts) {
                order.ngrams.forEach { key, count ->
                    val history = key ushr Char.SIZE_BITS
                    order.historyCount.add(history, count)
                    order.historyTypes.add(history, 1)
                }
            }
            return CharModel(counts, alphabet.size)
        }

        /** Pack at most [ORDER] characters. The map index carries the length, even for leading zeros. */
        private fun pack(s: String, from: Int, to: Int): Long {
            var key = 0L
            for (k in from until to) key = (key shl Char.SIZE_BITS) or s[k].code.toLong()
            return key
        }
    }
}
