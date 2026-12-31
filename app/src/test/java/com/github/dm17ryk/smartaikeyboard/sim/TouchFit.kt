package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.sim.TouchUnfold.Block
import com.github.dm17ryk.smartaikeyboard.sim.TouchUnfold.KEY
import com.github.dm17ryk.smartaikeyboard.sim.TouchUnfold.Part
import com.github.dm17ryk.smartaikeyboard.sim.TouchUnfold.SPAN
import com.github.dm17ryk.smartaikeyboard.sim.TouchUnfold.START
import com.github.dm17ryk.smartaikeyboard.sim.TouchUnfold.Term
import com.github.dm17ryk.smartaikeyboard.sim.TouchUnfold.WIDTH
import kotlin.math.abs
import kotlin.math.sqrt

/** Counts where presses and wrong keys landed ([TouchCounts]) and works the shape of the touch out of it ([TouchShape]). */
internal class TouchFit(private val layouts: Map<String, SimKeyboard>, private val keyHeight: Double) {

    /** A press on a letter key, and the bell curves the typist would draw for it: mean and spread, across and along; [inside] a word, not at its end. */
    class Landed(val layout: String, val ch: Char, val dx: Double, val dy: Double, val x: Pair<Double, Double>, val y: Pair<Double, Double>, val inside: Boolean)

    private val layoutOf = layouts.flatMap { (id, kb) -> kb.letters.map { it to id } }.toMap()

    private fun slot(ch: Char) = layouts.getValue(layoutOf.getValue(ch)).slot(ch)!!
    private fun row(ch: Char) = slot(ch).row.let { r -> if (r == 0) 0 else if (r == slot(ch).rows - 1) 2 else 1 }
    private fun inner(ch: Char) = slot(ch).let { it.col in 1 until it.cols - 1 }

    /** [barHits]: how often the space bar was hit for a letter of the lowest row inside a word, as far as it was put right. */
    fun fit(presses: List<Landed>, wrong: WrongKeys, barHits: Int): Pair<TouchCounts, TouchShape?> {
        val height = heights(presses)
        fun along(ch: Char, dy: Double) = dy / height.getValue(layoutOf.getValue(ch) to row(ch))

        val across = List(3) { DoubleArray(SPAN) }
        val along = List(3) { DoubleArray(SPAN) }
        val aimed = HashMap<Char, Int>()
        val inside = HashMap<Char, Int>()
        for (p in presses) {
            aimed.merge(p.ch, 1, Int::plus)
            if (p.inside) inside.merge(p.ch, 1, Int::plus)
            if (inner(p.ch)) across[row(p.ch)][TouchUnfold.binOnKey(p.dx)]++
            along[row(p.ch)][TouchUnfold.binOnKey(along(p.ch, p.dy))]++
        }
        // Of the key meant: rows by side, seen from its middle.
        val wrongAcross = HashMap<String, DoubleArray>()
        val wrongAlong = HashMap<String, DoubleArray>()
        val beside = List(3) { DoubleArray(SPAN) }
        val overUnder = List(3) { DoubleArray(SPAN) }
        for (w in wrong.single + wrong.several) {
            if (w.dx == null || w.dy == null) continue
            val kb = layouts.getValue(layoutOf.getValue(w.meant))
            val from = row(w.meant)
            val rows = slot(w.hit).row - slot(w.meant).row
            val keys = slot(w.hit).col - slot(w.meant).col
            val x = if (rows == 0) TouchUnfold.binOnKey(w.dx, keys) else {
                TouchUnfold.bin((kb.center(w.hit)!!.first + w.dx.coerceIn(-0.5, 0.5) * kb.keyWidth(w.hit)!! - kb.center(w.meant)!!.first) / kb.keyWidth(w.meant)!!)
            }
            val y = TouchUnfold.binOnKey(along(w.hit, w.dy), rows)
            val side = if (rows < 0) "above" else if (rows > 0) "below" else if (keys < 0) "left" else "right"
            val name = "${ROWS[from]}/$side"
            wrongAcross.getOrPut(name) { DoubleArray(SPAN) }[x]++
            wrongAlong.getOrPut(name) { DoubleArray(SPAN) }[y]++
            if (rows == 0) { if (inner(w.hit)) beside[from][x]++ } else overUnder[from][y]++
        }
        fun cells(m: Map<String, DoubleArray>) = m.mapNotNull { (k, v) -> TouchCells.of(v, START, WIDTH)?.let { k to it } }.toMap()
        fun byRow(rows: List<DoubleArray>) = cells(rows.indices.associate { ROWS[it] to rows[it] })
        val counts = TouchCounts(byRow(across), byRow(along), cells(wrongAcross), cells(wrongAlong), TouchCounts.countsOf(wrong))
        if (across.any { it.sum() < MIN_PRESSES } || along.any { it.sum() < MIN_PRESSES }) return counts to null

        val besides = neighbourShares(aimed)
        val x = TouchUnfold.solve(
            List(3) { r -> bells(presses.filter { row(it.ch) == r && inner(it.ch) }.map { it.x }).let { (m, s) -> TouchUnfold.bell(across[r].sum(), m, s) } },
            (0..2).flatMap { r ->
                val (left, right) = besides[r]
                listOf(
                    Block(across[r].copyOfRange(KEY, 2 * KEY), KEY, listOf(Term(r, 0, 1.0), Term(r, KEY, left), Term(r, -KEY, right))),
                    // Hit right of the key meant: the misses of the keys left of it.
                    Block(beside[r].copyOfRange(2 * KEY, SPAN), 2 * KEY, listOf(Term(r, 0, left, Part.CAUGHT), Term(r, -KEY, 1.0, Part.OTHERWISE))),
                    Block(beside[r].copyOfRange(0, KEY), 0, listOf(Term(r, 0, right, Part.CAUGHT), Term(r, KEY, 1.0, Part.OTHERWISE))),
                )
            },
        )
        // How much of a row's misses up and down is put right cannot be told from the few there are: as much as beside it.
        val tall = presses.groupBy { layoutOf.getValue(it.ch) to row(it.ch) }
        val y = TouchUnfold.solve(
            List(3) { r ->
                val scaled = tall.filterKeys { it.second == r }.flatMap { (k, ps) -> ps.map { it.y.first / height.getValue(k) to it.y.second / height.getValue(k) } }
                bells(scaled).let { (m, s) -> TouchUnfold.bell(along[r].sum(), m, s) }
            },
            (0..2).flatMap { r ->
                val to = { other: Int -> keyOver(aimed, r, other) }
                val from = listOf(r - 1 to KEY, r + 1 to -KEY).filter { it.first in 0..2 }.map { (o, shift) -> Term(o, shift, keyOver(aimed, o, r)) }
                buildList {
                    add(Block(along[r].copyOfRange(KEY, 2 * KEY), KEY, listOf(Term(r, 0, 1.0)) + from))
                    if (r < 2) add(Block(overUnder[r].copyOfRange(2 * KEY, SPAN), 2 * KEY, listOf(Term(r, 0, to(r + 1), Part.CAUGHT), Term(r, -KEY, 1.0, Part.OTHERWISE))))
                    if (r > 0) add(Block(overUnder[r].copyOfRange(0, KEY), 0, listOf(Term(r, 0, to(r - 1), Part.CAUGHT), Term(r, KEY, 1.0, Part.OTHERWISE))))
                    // Below the lowest row is the space bar. It logs no place, only how often it was hit instead: all places of the tail together.
                    if (r == 2) add(Block(doubleArrayOf(barHits.toDouble()), 2 * KEY, overBar(aimed, inside).let { over -> List(KEY) { Term(r, it, over, Part.CAUGHT) } }))
                }
            },
            caught = x.caught,
        )
        val rows = (0..2).associate { r ->
            val here = presses.filter { row(it.ch) == r }
            // Along as the typist reckons it: in the one key height of the fit.
            ROWS[r] to RowTouch(
                TouchAxis(shape(drawn(here.filter { inner(it.ch) }.map { it.x })), shape(x.rows[r])),
                TouchAxis(shape(drawn(here.map { it.y.first / keyHeight to it.y.second / keyHeight })), shape(y.rows[r])),
            )
        }
        return counts to TouchShape(rows, x.caught, x.otherwise)
    }

    /** Presses by bin as cells; beyond the last whole press either side nothing is drawn. */
    private fun shape(bins: DoubleArray) = requireNotNull(TouchCells.of(bins, START, WIDTH, empty = 1.0)) { "no touches" }

    /** One touch from each of many bell curves, by bin. */
    private fun drawn(each: List<Pair<Double, Double>>): DoubleArray {
        val out = DoubleArray(SPAN)
        for ((mean, sd) in each) {
            var before = KeyNormal.cdf((START - mean) / sd)
            for (i in 0 until SPAN) { val next = KeyNormal.cdf((START + (i + 1) * WIDTH - mean) / sd); out[i] += next - before; before = next }
        }
        return out
    }

    /** Mean and spread of many bell curves taken together. */
    private fun bells(each: List<Pair<Double, Double>>): Pair<Double, Double> {
        val mean = each.sumOf { it.first } / each.size
        return mean to sqrt(each.sumOf { (m, s) -> s * s + (m - mean) * (m - mean) } / each.size)
    }

    /**
     * How high a key is, in its own widths, by layout and row. The furthest touch from the middle of a key says it:
     * taken from the layout and row with the most presses (a middle row, which has keys on both sides), for the others by how wide their keys are.
     */
    private fun heights(presses: List<Landed>): Map<Pair<String, Int>, Double> {
        val by = presses.groupBy { it.layout to row(it.ch) }
        val (measured, ps) = by.entries.filter { it.key.second == 1 }.ifEmpty { by.entries.toList() }.maxByOrNull { it.value.size } ?: return emptyMap()
        fun width(layout: String, row: Int) = layouts.getValue(layout).let { kb -> kb.keyWidth(kb.letters.first { row(it) == row })!! / kb.width }
        val height = 2 * ps.maxOf { abs(it.dy) }.coerceAtLeast(0.01) * width(measured.first, measured.second)
        return layouts.keys.flatMap { id -> (0..2).filter { r -> layouts.getValue(id).letters.any { row(it) == r } }.map { (id to it) to height / width(id, it) } }.toMap()
    }

    /** By row: how many presses the keys to the left of the inner keys got, and those to the right, for each on an inner key. */
    private fun neighbourShares(aimed: Map<Char, Int>): List<Pair<Double, Double>> = (0..2).map { r ->
        var on = 0.0; var left = 0.0; var right = 0.0
        for (kb in layouts.values) kb.letters.filter { row(it) == r }.let { keys ->
            for (i in 1 until keys.lastIndex) { on += aimed[keys[i]] ?: 0; left += aimed[keys[i - 1]] ?: 0; right += aimed[keys[i + 1]] ?: 0 }
        }
        if (on == 0.0) 1.0 to 1.0 else left / on to right / on
    }

    /** The share of the presses on row [from] whose key has a letter key of row [to] straight above or below it. */
    private fun keyOver(aimed: Map<Char, Int>, from: Int, to: Int): Double {
        var all = 0.0; var over = 0.0
        for (kb in layouts.values) for (k in kb.letters) if (row(k) == from) {
            val n = aimed[k] ?: 0
            all += n
            val x = kb.center(k)!!.first
            if (kb.letters.any { row(it) == to && abs(kb.center(it)!!.first - x) <= kb.keyWidth(it)!! / 2 }) over += n
        }
        return if (all == 0.0) 1.0 else over / all
    }

    /**
     * The share of the presses on the lowest row that have the space bar below them and are [inside] a word: a space in place
     * of its first or last letter looks like a letter left out.
     */
    private fun overBar(aimed: Map<Char, Int>, inside: Map<Char, Int>): Double {
        var all = 0.0; var over = 0.0
        for (kb in layouts.values) for (k in kb.letters) if (row(k) == 2) {
            val n = aimed[k] ?: 0
            val half = kb.keyWidth(k)!! / 2
            val x = kb.center(k)!!.first
            all += n
            over += (inside[k] ?: 0) * ((minOf(x + half, kb.spaceEnd) - maxOf(x - half, kb.spaceStart)) / (2 * half)).coerceIn(0.0, 1.0)
        }
        return if (all == 0.0) 0.5 else over / all
    }

    companion object {
        val ROWS = listOf("top", "middle", "bottom")
        /** Presses every row needs before a shape is worked out. */
        const val MIN_PRESSES = 1000
    }
}
