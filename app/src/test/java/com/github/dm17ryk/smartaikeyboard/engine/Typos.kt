package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.exp
import kotlin.random.Random

/** Synthetic, geometry-based typing errors for the offline evaluations. */
internal object Typos {

    enum class Op { NEIGHBOUR, OMIT, INSERT, TRANSPOSE, DOUBLE, EXTRA_SPACE, MISSING_SPACE }

    /** Share of each error kind, in percent. */
    val OP_WEIGHTS = listOf(
        Op.NEIGHBOUR to 45, Op.OMIT to 15, Op.INSERT to 12, Op.TRANSPOSE to 10,
        Op.DOUBLE to 6, Op.EXTRA_SPACE to 6, Op.MISSING_SPACE to 6,
    )

    /** In-word errors only (no space errors), with the same relative weights. */
    val IN_WORD_WEIGHTS = OP_WEIGHTS.filter { it.first != Op.EXTRA_SPACE && it.first != Op.MISSING_SPACE }

    fun pickOp(rnd: Random, weights: List<Pair<Op, Int>> = OP_WEIGHTS): Op {
        var x = rnd.nextInt(weights.sumOf { it.second })
        for ((op, weight) in weights) { if (x < weight) return op; x -= weight }
        return Op.NEIGHBOUR
    }

    /**
     * One typing error of the given kind, or null when it cannot be applied to [word]: an empty word too
     * (a short word that earlier slips took every letter of), before [rnd] is drawn from, so the other
     * words' slips stay as they were.
     */
    fun typo(word: String, op: Op, g: KeyGeometry, letters: List<Char>, rnd: Random): String? {
        if (word.isEmpty()) return null
        val i = rnd.nextInt(word.length)
        val sb = StringBuilder(word)
        when (op) {
            Op.NEIGHBOUR -> sb.setCharAt(i, neighbour(word[i], g, letters, rnd) ?: return null)
            Op.OMIT -> sb.deleteCharAt(i)
            Op.INSERT -> sb.insert(i + 1, neighbour(word[i], g, letters, rnd) ?: return null)
            Op.TRANSPOSE -> {
                if (i == word.lastIndex || word[i] == word[i + 1]) return null
                sb.setCharAt(i, word[i + 1]); sb.setCharAt(i + 1, word[i])
            }
            Op.DOUBLE -> sb.insert(i, word[i])
            else -> return null
        }
        return sb.toString()
    }

    /**
     * [word] with [count] in-word errors ([IN_WORD_WEIGHTS]) and the touch of each typed letter, as
     * on a phone (#543): a letter typed in place of its neighbour was touched on the border between
     * the two keys, the others at their centres (null). Null when an error cannot be applied.
     */
    fun slipsWithTouches(word: String, count: Int, g: KeyGeometry, letters: List<Char>, rnd: Random): Pair<String, List<Touch?>>? {
        var typed = word
        var touches = MutableList<Touch?>(word.length) { null }
        repeat(count) {
            val before = typed
            typed = typo(before, pickOp(rnd, IN_WORD_WEIGHTS), g, letters, rnd) ?: return null
            val at = before.indices.firstOrNull { it >= typed.length || before[it] != typed[it] } ?: before.length
            when (typed.length - before.length) {
                1 -> touches.add(at, null)
                -1 -> touches.removeAt(at)
                else -> if (before.indices.count { before[it] != typed[it] } == 1) {
                    val (tx, ty) = g.center(typed[at]) ?: return null
                    val (mx, my) = g.center(before[at]) ?: return null
                    touches[at] = Touch(((mx - tx) / 2).toFloat(), ((my - ty) / 2).toFloat())
                } else {
                    touches = touches.toMutableList().also { it[at] = touches[at + 1]; it[at + 1] = touches[at] }
                }
            }
        }
        return typed to touches
    }

    /**
     * One spelling (sound-alike) error of [word] in the language [lang]: the writer knows the word and
     * its sound but writes a letter the wrong way, so the keys' geometry plays no part (#550). Null
     * when no rule of the language applies to [word]. Which rules there are: [spellingVariants].
     */
    fun spelling(word: String, lang: String, rnd: Random): String? {
        val variants = spellingVariants(word, lang)
        return if (variants.isEmpty()) null else variants[rnd.nextInt(variants.size)]
    }

    /**
     * Every word [word] turns into under one spelling rule of [lang], without repeats and never the
     * word itself. A small, well-known set per language:
     * - en: a doubled letter written single ("beginning" -> "begining") or a single one doubled
     *   ("writing" -> "writting"), "ie" and "ei" swapped ("receive" -> "recieve"), "-able" and
     *   "-ible" swapped, a silent letter dropped (kn -> n, wr -> r, final mb -> m).
     * - ru: "о" and "а" swapped, "е" and "и" swapped (what an unstressed vowel sounds like), "тся" and
     *   "ться" swapped, a double consonant written single and a single one doubled.
     * - he: letters that sound the same: ט/ת, כ/ח, ס/ש, א/ע swapped, and a "ו" added or dropped.
     */
    fun spellingVariants(word: String, lang: String): List<String> {
        val out = LinkedHashSet<String>()
        when (lang) {
            "en" -> {
                out += undouble(word); out += doubleSingle(word, EN_VOWELS, EN_DOUBLING)
                out += swapEach(word, "ie", "ei"); out += swapEach(word, "ei", "ie")
                out += swapEach(word, "able", "ible"); out += swapEach(word, "ible", "able")
                out += swapEach(word, "kn", "n"); out += swapEach(word, "wr", "r")
                if (word.endsWith("mb")) out += word.dropLast(1)
            }
            "ru" -> {
                out += swapEach(word, "о", "а"); out += swapEach(word, "а", "о")
                out += swapEach(word, "е", "и"); out += swapEach(word, "и", "е")
                out += swapEach(word, "тся", "ться"); out += swapEach(word, "ться", "тся")
                out += undouble(word); out += doubleSingle(word, RU_VOWELS, RU_DOUBLING)
            }
            "he" -> {
                for ((a, b) in HE_SOUND_ALIKES) { out += swapEach(word, a, b); out += swapEach(word, b, a) }
                // A "ו" dropped from inside the word (never the first letter) or put in after a letter.
                for (i in 1 until word.length) if (word[i] == 'ו') out += word.removeRange(i, i + 1)
                for (i in 1..word.length) if (i == word.length || word[i] != 'ו') out += word.substring(0, i) + "ו" + word.substring(i)
            }
        }
        out.remove(word)
        return out.filter { it.length >= 2 }
    }

    /** [word] with [from] at each place it occurs replaced by [to], one variant per place. */
    private fun swapEach(word: String, from: String, to: String): List<String> =
        word.indices.filter { word.startsWith(from, it) }.map { word.substring(0, it) + to + word.substring(it + from.length) }

    /** [word] with each doubled letter written single, one variant per double letter. */
    private fun undouble(word: String): List<String> =
        (1 until word.length).filter { word[it] == word[it - 1] && word[it].isLetter() }.map { word.removeRange(it, it + 1) }

    /** [word] with each single [doubling] consonant between two [vowels] doubled, one variant per place. */
    private fun doubleSingle(word: String, vowels: String, doubling: String): List<String> =
        (1 until word.lastIndex).filter {
            word[it] in doubling && word[it - 1] in vowels && word[it + 1] in vowels
        }.map { word.substring(0, it) + word[it] + word.substring(it) }

    private const val EN_VOWELS = "aeiou"
    private const val EN_DOUBLING = "bdglmnprst"
    private const val RU_VOWELS = "аеёиоуыэюя"
    private const val RU_DOUBLING = "нслмтрк"

    /** Hebrew letter pairs that sound the same (ט/ת, כ/ח, ס/ש, א/ע): either can stand for the other. */
    private val HE_SOUND_ALIKES = listOf("ט" to "ת", "כ" to "ח", "ס" to "ש", "א" to "ע")

    /** A key near [ch], more likely the closer it is. */
    private fun neighbour(ch: Char, g: KeyGeometry, letters: List<Char>, rnd: Random): Char? {
        val near = letters.mapNotNull { other ->
            val d = g.distance(ch, other) ?: return@mapNotNull null
            if (other == ch || d > 1.7) null else other to exp(-d * d / 0.8)
        }
        if (near.isEmpty()) return null
        var x = rnd.nextDouble() * near.sumOf { it.second }
        for ((c, w) in near) { if (x < w) return c; x -= w }
        return near.last().first
    }
}
