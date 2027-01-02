package com.github.dm17ryk.smartaikeyboard.sim

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * Presses counted in cells (#1132): [counts] of them between [edges], in key widths across or key heights along.
 * No cell has fewer than [MIN_COUNT]: thinner ones are joined with the next, so no single press can be read out.
 */
internal data class TouchCells(val edges: List<Double>, val counts: List<Double>) {
    val n: Double get() = counts.sum()

    fun toJson(): Map<String, Any?> = linkedMapOf("edges" to edges, "counts" to counts)

    /** The place below which the share [p] of the presses lies, even inside a cell. */
    fun quantile(p: Double): Double {
        var left = p.coerceIn(0.0, 1.0) * n
        for ((i, c) in counts.withIndex()) {
            if (left <= c || i == counts.lastIndex) return edges[i] + (edges[i + 1] - edges[i]) * (left / c).coerceIn(0.0, 1.0)
            left -= c
        }
        error("no cells")
    }

    /** The share of the presses below [x]. */
    fun below(x: Double): Double = counts.indices.sumOf { i ->
        counts[i] * ((x - edges[i]) / (edges[i + 1] - edges[i])).coerceIn(0.0, 1.0)
    } / n

    val mean: Double get() = counts.indices.sumOf { counts[it] * (edges[it] + edges[it + 1]) / 2 } / n

    /** [spread] times as wide about its mean. */
    fun wider(spread: Double): TouchCells = mean.let { m -> copy(edges = edges.map { m + (it - m) * spread }) }

    companion object {
        const val MIN_COUNT = 5.0

        /**
         * [counts] of bins [width] wide from [start], joined from the left until each cell holds [MIN_COUNT];
         * empty bins at the ends are left out. Null when all of them together are fewer.
         */
        fun of(counts: DoubleArray, start: Double, width: Double, empty: Double = 0.0): TouchCells? {
            if (counts.sum() < MIN_COUNT) return null
            var first = 0
            var last = counts.lastIndex
            var cut = counts[first]
            while (cut <= empty) cut += counts[++first]
            cut = counts[last]
            while (cut <= empty) cut += counts[--last]
            val edges = arrayListOf(start + first * width)
            val out = ArrayList<Double>()
            var open = 0.0
            for (i in first..last) {
                open += counts[i]
                if (open >= MIN_COUNT) { out += open; edges += start + (i + 1) * width; open = 0.0 }
            }
            if (out.isEmpty()) return null
            out[out.lastIndex] += open
            edges[edges.lastIndex] = start + (last + 1) * width
            return TouchCells(edges, out)
        }

        fun fromJson(m: Map<String, Any?>) =
            TouchCells(m.list("edges")!!.map { (it as Number).toDouble() }, m.list("counts")!!.map { (it as Number).toDouble() })
    }
}

/**
 * Where the finger lands for a key it aims at, on one axis: the measured [cells] in place of bell curves, misses on
 * other keys included. [drawn]: the touches the typist would draw for the same presses from its bell curves, each
 * key's own and with the move from the key before; a touch keeps its rank among them.
 */
internal data class TouchAxis(val drawn: TouchCells, val cells: TouchCells) {
    /** The touch that has the rank here which [bell] has among the bell curves' touches. */
    fun at(bell: Double): Double = cells.quantile(drawn.below(bell))

    fun wider(spread: Double) = TouchAxis(drawn.wider(spread), cells.wider(spread))

    fun toJson(): Map<String, Any?> = linkedMapOf("drawn" to drawn.toJson(), "measured" to cells.toJson())

    companion object {
        fun fromJson(m: Map<String, Any?>) = TouchAxis(TouchCells.fromJson(m.obj("drawn")!!), TouchCells.fromJson(m.obj("measured")!!))
    }
}
/** The measured touch of a row: [across] in key widths, x to the right; [along] in key heights ([TypistModel.keyHeight]), y down. */
internal data class RowTouch(val across: TouchAxis, val along: TouchAxis) {
    fun wider(spread: Double) = RowTouch(across.wider(spread), along.wider(spread))
    fun toJson(): Map<String, Any?> = linkedMapOf("across" to across.toJson(), "along" to along.toJson())
}

/** The shape of the touch by row ([TypistModel.rowName]), worked out by [TouchUnfold] from [TouchCounts]. */
internal data class TouchShape(
    val rows: Map<String, RowTouch>,
    /** The share of the wrong keys that the logs know of, with where they landed. */
    val caught: Double,
    /** Wrong letters a press that were aimed at: another letter meant (a spelling error), no miss of the finger. Per side: left and right each. */
    val otherwise: Double,
) {
    fun wider(spread: Double) = copy(rows = rows.mapValues { it.value.wider(spread) })

    fun toJson(): Map<String, Any?> = linkedMapOf("caught" to caught, "otherwise" to otherwise, "rows" to rows.mapValues { it.value.toJson() })

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromJson(m: Map<String, Any?>) = TouchShape(
            m.obj("rows")!!.mapValues { (_, v) ->
                val row = v as Map<String, Any?>
                RowTouch(TouchAxis.fromJson(row.obj("across")!!), TouchAxis.fromJson(row.obj("along")!!))
            },
            m.num("caught")!!, m.num("otherwise")!!,
        )
    }
}

/** A press on [hit], a key next to the [meant] one, and where on [hit] it landed (null: the log does not say). */
internal class WrongKey(val meant: Char, val hit: Char, val dx: Double?, val dy: Double?)

/** The wrong keys [SlipFit] found: in words with one slip, and in words with two or more; [unknown]: those of logs without letters. */
internal class WrongKeys(val single: List<WrongKey>, val several: List<WrongKey>, val severalRead: Int, val severalNotRead: Int, val unknown: Int = 0)

/**
 * What the logs say of the touch, in numbers only (#1132): where on the keys the presses landed, by row, and where
 * those landed that were wrong keys, by the row of the key meant and the side the wrong key is on.
 */
internal data class TouchCounts(
    /** By row: where on the key hit, across (the keys at the ends of a row left out) and along. */
    val across: Map<String, TouchCells>,
    val along: Map<String, TouchCells>,
    /** By "row/side" of the wrong key ("top/left", "middle/below"): where they landed, seen from the middle of the key meant. */
    val wrongAcross: Map<String, TouchCells>,
    val wrongAlong: Map<String, TouchCells>,
    /** By name, see [countsOf]: how many wrong keys were counted, and how many words could not be read. */
    val wrong: Map<String, Int>,
) {
    fun toJson(): Map<String, Any?> {
        fun cells(m: Map<String, TouchCells>) = m.toSortedMap().mapValues { it.value.toJson() }
        return linkedMapOf(
            "across" to cells(across), "along" to cells(along),
            "wrongAcross" to cells(wrongAcross), "wrongAlong" to cells(wrongAlong), "wrongKeys" to wrong,
        )
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromJson(m: Map<String, Any?>): TouchCounts {
            fun cells(key: String) = m.obj(key)!!.mapValues { TouchCells.fromJson(it.value as Map<String, Any?>) }
            return TouchCounts(cells("across"), cells("along"), cells("wrongAcross"), cells("wrongAlong"), m.obj("wrongKeys")!!.mapValues { (it.value as Number).toInt() })
        }

        fun countsOf(w: WrongKeys): Map<String, Int> = linkedMapOf(
            "inWordsWithOneSlip" to w.single.size, "inWordsWithSeveral" to w.several.size,
            "withTheirTouch" to (w.single + w.several).count { it.dx != null && it.dy != null },
            "withoutLetters" to w.unknown,
            "wordsWithSeveralRead" to w.severalRead, "wordsWithSeveralNotRead" to w.severalNotRead,
        )
    }
}

/**
 * Finds where fingers land from where presses are logged. A key logs its own touches and its neighbours' misses alike,
 * so its counts are the sum of the wanted shape over the key and the shape's tails moved in from the keys beside it.
 * The wrong keys found show the tails themselves, but only the share that was put right; and some are no
 * misses at all but another letter meant, which land around the middle of the wrong key.
 *
 * Shape and both shares are found together, as the likeliest for the counts (Poisson) among smooth ones: the
 * density goes on over the key's edge without a jump, and that ties the tails' size to the share put right. Smooth is a
 * small third difference of the logarithm, which is zero for a bell curve of any width: with no counts to say
 * otherwise a tail goes on as a bell curve's. (A penalised composite link model, Eilers 2007.)
 */
internal object TouchUnfold {
    /** Bins to a key; a shape reaches one key beyond the key aimed at, on either side. */
    const val KEY = 20
    const val SPAN = 3 * KEY
    const val START = -1.5
    const val WIDTH = 1.0 / KEY

    private const val SMOOTH = 200.0
    private const val ROUNDS = 200
    private const val DONE = 1e-7
    /** Loose first guesses, for logs that hardly say: half of the wrong keys put right, one letter in 1,000 meant otherwise. */
    private val GUESS = doubleArrayOf(ln(0.5), ln(0.001))
    private val HOLD = doubleArrayOf(1.0, 0.25)

    enum class Part { ALL, CAUGHT, OTHERWISE }

    /** [coef] times shape [row], read [shift] bins further, in full or only the share [part]. */
    class Term(val row: Int, val shift: Int, val coef: Double, val part: Part = Part.ALL)

    /** Counts of bins from bin [first] of the span, and what they are the sum of. */
    class Block(val counts: DoubleArray, val first: Int, val terms: List<Term>)

    /** [rows]: the presses aimed at each row, by the bin they landed in. */
    class Result(val rows: List<DoubleArray>, val caught: Double, val otherwise: Double)

    fun bin(x: Double): Int = ((x - START) * KEY).toInt().coerceIn(0, SPAN - 1)

    /**
     * The bin of a touch logged [x] from the middle of the key it hit, when that key is [keys] further than the one meant. The
     * key says it, not the sum of the two: a miss by a hair is logged as 0.5 and must not fall back onto the key meant. The
     * logs have two decimals, many of them right between two bins: those go to the upper one, whatever the last bit of [x].
     */
    fun binOnKey(x: Double, keys: Int = 0): Int {
        val on = ((x.coerceIn(-0.5, 0.5) + 0.5) * KEY + 1e-6).toInt().coerceAtMost(KEY - 1)
        return ((keys + 1) * KEY + on).coerceIn(0, SPAN - 1)
    }

    /** A bell curve's presses by bin, to start from. */
    fun bell(n: Double, mean: Double, sd: Double) = DoubleArray(SPAN) {
        max(1e-9, n * KeyNormal.inside(mean, sd, START + it * WIDTH, START + (it + 1) * WIDTH))
    }

    /** The shapes behind [blocks], from the first guess [start]; [caught] is given when another axis has it already. */
    fun solve(start: List<DoubleArray>, blocks: List<Block>, caught: Double? = null): Result {
        val shapes = start.size * SPAN
        val size = shapes + 2
        val at = DoubleArray(size) { if (it < shapes) ln(start[it / SPAN][it % SPAN]) else GUESS[it - shapes] }
        if (caught != null) at[shapes] = ln(caught)
        var score = score(at, start.size, blocks)
        var damping = 1e-3
        for (round in 0 until ROUNDS) {
            val (slope, curve) = slopes(at, start.size, blocks)
            if (caught != null) for (i in 0 until size) { curve[shapes][i] = 0.0; curve[i][shapes] = 0.0 }
            if (caught != null) { slope[shapes] = 0.0; curve[shapes][shapes] = 1.0 }
            var better = false
            var gain = 0.0
            while (!better && damping < 1e9) {
                val step = solve(curve, slope, damping)
                val next = DoubleArray(size) { at[it] + step[it].coerceIn(-1.0, 1.0) }
                if (next[shapes] > 0) next[shapes] = 0.0 // no more than all are caught
                val s = score(next, start.size, blocks)
                if (s >= score) { gain = s - score; score = s; next.copyInto(at); better = true; damping = max(1e-9, damping / 10) } else damping *= 10
            }
            if (!better || gain < DONE) break
        }
        return Result(List(start.size) { r -> DoubleArray(SPAN) { exp(at[r * SPAN + it]) } }, exp(at[shapes]), exp(at[shapes + 1]))
    }

    private inline fun terms(at: DoubleArray, rows: Int, block: Block, i: Int, use: (index: Int, part: Part, value: Double) -> Unit) {
        for (t in block.terms) {
            val bin = block.first + i + t.shift
            if (bin !in 0 until SPAN) continue
            val index = t.row * SPAN + bin
            val share = when (t.part) { Part.ALL -> 0.0; Part.CAUGHT -> at[rows * SPAN]; Part.OTHERWISE -> at[rows * SPAN + 1] }
            use(index, t.part, t.coef * exp(at[index] + share))
        }
    }

    private fun score(at: DoubleArray, rows: Int, blocks: List<Block>): Double {
        var sum = 0.0
        for (b in blocks) for (i in b.counts.indices) {
            var mu = 1e-12
            terms(at, rows, b, i) { _, _, v -> mu += v }
            sum += b.counts[i] * ln(mu) - mu
        }
        for (r in 0 until rows) for (j in 0 until SPAN - 3) bend(at, r * SPAN + j).let { sum -= SMOOTH / 2 * it * it }
        for (k in 0..1) (at[rows * SPAN + k] - GUESS[k]).let { sum -= HOLD[k] / 2 * it * it }
        return sum
    }

    private fun bend(at: DoubleArray, j: Int) = at[j + 3] - 3 * at[j + 2] + 3 * at[j + 1] - at[j]
    private val BEND = doubleArrayOf(-1.0, 3.0, -3.0, 1.0)

    private fun slopes(at: DoubleArray, rows: Int, blocks: List<Block>): Pair<DoubleArray, Array<DoubleArray>> {
        val size = at.size
        val slope = DoubleArray(size)
        val curve = Array(size) { DoubleArray(size) }
        for (b in blocks) for (i in b.counts.indices) {
            var mu = 1e-12
            val by = LinkedHashMap<Int, Double>()
            terms(at, rows, b, i) { index, part, v ->
                mu += v
                by.merge(index, v, Double::plus)
                if (part != Part.ALL) by.merge(rows * SPAN + part.ordinal - 1, v, Double::plus)
            }
            for ((k, v) in by) {
                slope[k] += v * (b.counts[i] / mu - 1)
                for ((l, w) in by) curve[k][l] += v * w / mu
            }
        }
        for (r in 0 until rows) for (j in 0 until SPAN - 3) {
            val o = r * SPAN + j
            val bend = bend(at, o)
            for (a in 0..3) {
                slope[o + a] -= SMOOTH * BEND[a] * bend
                for (c in 0..3) curve[o + a][o + c] += SMOOTH * BEND[a] * BEND[c]
            }
        }
        for (k in 0..1) { slope[rows * SPAN + k] -= HOLD[k] * (at[rows * SPAN + k] - GUESS[k]); curve[rows * SPAN + k][rows * SPAN + k] += HOLD[k] }
        return slope to curve
    }

    /** [curve] x = [slope], the diagonal raised by [damping] (Cholesky). */
    private fun solve(curve: Array<DoubleArray>, slope: DoubleArray, damping: Double): DoubleArray {
        val n = slope.size
        val low = Array(n) { DoubleArray(n) }
        for (i in 0 until n) for (j in 0..i) {
            var v = curve[i][j] + if (i == j) damping * (1 + abs(curve[i][i])) else 0.0
            for (k in 0 until j) v -= low[i][k] * low[j][k]
            low[i][j] = if (i == j) kotlin.math.sqrt(max(v, 1e-12)) else v / low[j][j]
        }
        val x = slope.copyOf()
        for (i in 0 until n) { for (k in 0 until i) x[i] -= low[i][k] * x[k]; x[i] /= low[i][i] }
        for (i in n - 1 downTo 0) { for (k in i + 1 until n) x[i] -= low[k][i] * x[k]; x[i] /= low[i][i] }
        return x
    }
}
