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

    /** One typing error of the given kind, or null when it cannot be applied to [word]. */
    fun typo(word: String, op: Op, g: KeyGeometry, letters: List<Char>, rnd: Random): String? {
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
