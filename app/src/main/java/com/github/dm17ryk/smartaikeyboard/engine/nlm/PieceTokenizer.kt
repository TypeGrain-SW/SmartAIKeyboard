package com.github.dm17ryk.smartaikeyboard.engine.nlm

/**
 * SentencePiece unigram tokenization (#489): the most likely split of a text into the model's
 * pieces (Viterbi over the piece scores), as `SentencePieceProcessor.encode` does it.
 *
 * Input is already normalized ([NeuralText.normalize]): lower-case words joined by single spaces.
 * A space becomes "▁" and the text starts with one (SentencePiece's dummy prefix). A letter
 * no piece covers becomes [UNK]; a run of them is one [UNK], as in SentencePiece.
 */
class PieceTokenizer(
    val pieces: Array<String>,
    private val scores: FloatArray,
    private val types: ByteArray,
) {
    private val ids = HashMap<String, Int>(pieces.size * 2)
    private val maxPieceLength: Int
    private val unknownScore: Float

    /** Pieces that start a word ("▁...") and [EOS]: what may follow the end of a word. */
    val wordStarts: IntArray

    /** Pieces that go on a word: neither a word start nor a control piece. */
    val continues: BooleanArray

    init {
        var longest = 1
        var min = Float.MAX_VALUE
        for (i in pieces.indices) {
            val t = types[i].toInt()
            if (t == NORMAL || t == USER_DEFINED) {
                ids[pieces[i]] = i
                longest = maxOf(longest, pieces[i].length)
                min = minOf(min, scores[i])
            }
        }
        maxPieceLength = longest
        unknownScore = (if (min == Float.MAX_VALUE) 0f else min) - UNKNOWN_PENALTY
        val starts = ArrayList<Int>()
        continues = BooleanArray(pieces.size)
        for (i in pieces.indices) {
            val t = types[i].toInt()
            if (t != NORMAL && t != USER_DEFINED) continue
            if (pieces[i].startsWith(SPACE)) starts += i else continues[i] = true
        }
        starts += EOS
        wordStarts = starts.toIntArray()
    }

    fun id(piece: String): Int? = ids[piece]

    /** The pieces of [text] (normalized), as ids. */
    fun encode(text: String): IntArray {
        if (text.isEmpty()) return IntArray(0)
        val s = SPACE + text.replace(' ', SPACE)
        val n = s.length
        val best = FloatArray(n + 1) { Float.NEGATIVE_INFINITY }
        val from = IntArray(n + 1) { -1 }
        val piece = IntArray(n + 1) { -1 }
        best[0] = 0f
        for (i in 0 until n) {
            if (best[i] == Float.NEGATIVE_INFINITY) continue
            val step = Character.charCount(s.codePointAt(i))
            var single = false
            val limit = minOf(n, i + maxPieceLength)
            for (j in i + 1..limit) {
                if (j < n && Character.isLowSurrogate(s[j]) && Character.isHighSurrogate(s[j - 1])) continue
                val id = ids[s.substring(i, j)] ?: continue
                if (j - i == step) single = true
                val score = best[i] + scores[id]
                if (score > best[j]) {
                    best[j] = score
                    from[j] = i
                    piece[j] = id
                }
            }
            if (!single) {
                val j = i + step
                val score = best[i] + unknownScore
                if (score > best[j]) {
                    best[j] = score
                    from[j] = i
                    piece[j] = UNK
                }
            }
        }
        val out = ArrayList<Int>()
        var j = n
        while (j > 0) {
            out += piece[j]
            j = from[j]
        }
        out.reverse()
        // A run of unknown letters is one unknown piece.
        val merged = ArrayList<Int>(out.size)
        for (id in out) if (!(id == UNK && merged.lastOrNull() == UNK)) merged += id
        return merged.toIntArray()
    }

    /** The text of [ids]: pieces joined, "▁" as spaces, without the leading one. */
    fun decode(ids: IntArray): String {
        val sb = StringBuilder()
        for (id in ids) {
            val t = types[id].toInt()
            if (t == NORMAL || t == USER_DEFINED) sb.append(pieces[id])
        }
        return sb.toString().replace(SPACE, ' ').trimStart()
    }

    companion object {
        const val PAD = 0
        const val UNK = 1
        const val BOS = 2
        const val EOS = 3
        const val SPACE = '▁'
        private const val NORMAL = 1
        private const val USER_DEFINED = 4

        /** SentencePiece's kUnkPenalty: an unknown letter scores this much below the rarest piece. */
        private const val UNKNOWN_PENALTY = 10f
    }
}
