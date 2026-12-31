package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.ln

// Compiled into buildSrc as well (the dictionary compiler, #644 stage 3): it trains the model and writes its tables
// into the compiled file. Kotlin and Java libraries only.

/**
 * Letter n-gram model ("does this look like a word of the language?").
 *
 * Trained on dictionary word types, so it scores how word-like a string is: real but unseen
 * words ("лабиринтов", "כשחוצים") follow the language's spelling patterns, typos usually do not.
 * Order-[ORDER] Witten-Bell interpolation down to a uniform distribution over the alphabet.
 *
 * Each history length has its own maps, leaving all 64 bits of a Long for four full Kotlin Chars.
 * They are counted from the words onto the heap ([train]), or read from the language's compiled
 * file, mapped ([compiled], #644 stage 3): the same maps slot for slot, so the same probabilities.
 */
class CharModel private constructor(
    /** By history length, 0 until [ORDER]. */
    private val counts: List<Counts>,
    /** Different letters of the words. */
    internal val alphabetSize: Int,
) {
    /** The counts of one history length. */
    internal class Counts(
        val ngrams: LongIntTable,
        /** By history: the n-grams counted after it, and how many different ones. */
        val historyCount: LongIntTable,
        val historyTypes: LongIntTable,
    )

    /** The maps in the order of [LexiconFile.LETTER_TABLES]: of each history length its n-grams, history counts and history types. */
    internal fun tables(): List<LongIntTable> = counts.flatMap { listOf(it.ngrams, it.historyCount, it.historyTypes) }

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
            // The shortest histories need only the empty key or one entry per letter.
            val ngrams = List(ORDER) { LongIntMap(initialCapacity = 64) }
            val alphabet = HashSet<Char>()
            for (w in words) {
                alphabet.addAll(w.toList())
                val padded = START.toString().repeat(ORDER - 1) + w + END
                for (i in ORDER - 1 until padded.length) {
                    for (h in ngrams.indices) ngrams[h].increment(pack(padded, i - h, i + 1))
                }
            }
            val counts = ngrams.map { grams ->
                val historyCount = LongIntMap(initialCapacity = 64)
                val historyTypes = LongIntMap(initialCapacity = 64)
                grams.forEach { key, count ->
                    val history = key ushr Char.SIZE_BITS
                    historyCount.add(history, count)
                    historyTypes.add(history, 1)
                }
                Counts(grams, historyCount, historyTypes)
            }
            return CharModel(counts, alphabet.size)
        }

        /** Trained on the words of [lexicon] a corpus counted and on those left out of it (Languages.charModel): what its compiled file holds. */
        fun of(lexicon: Lexicon): CharModel = train((lexicon.countedWordSequence() + lexicon.leftOut.asSequence()).asIterable())

        /** [of] [lexicon] as compiled into its file (#644 stage 3), read through its map; null when [lexicon] is of no compiled file. */
        fun compiled(lexicon: Lexicon): CharModel? = (lexicon.store as? MappedLexiconStore)?.letterModel()

        /** The model of the maps [tables] gave. */
        internal fun ofTables(tables: List<LongIntTable>, alphabetSize: Int): CharModel =
            CharModel(tables.chunked(3).map { (ngrams, count, types) -> Counts(ngrams, count, types) }, alphabetSize)

        /** Pack at most [ORDER] characters. The map index carries the length, even for leading zeros. */
        private fun pack(s: String, from: Int, to: Int): Long {
            var key = 0L
            for (k in from until to) key = (key shl Char.SIZE_BITS) or s[k].code.toLong()
            return key
        }
    }
}
