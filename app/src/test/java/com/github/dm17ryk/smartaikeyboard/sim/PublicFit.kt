package com.github.dm17ryk.smartaikeyboard.sim

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What of a fit goes into the repository (#1132): nothing that says when its owner typed, and every count in fives
 * ([MIN_COUNT]; under five is written as none), so that no sum, difference or rate of the written numbers gives a count of 1 to 4 (#1193). Rates
 * are worked out again from the counts as written. A count of 1 to 4 that a rate needs is said to be that
 * ([Rate.few]); thin places and times are joined with their neighbours first. Every fit can be cleaned.
 */
internal object PublicFit {
    const val MIN_COUNT = 5

    /** The count a rate is worked out with when the true one is 1 to 4 and left out: the same for all, so it does not tell which. */
    private const val FEW = 2.5

    /** What the cells of a touch shape add up to: only their shares matter, and their sum must not say how many presses. */
    private const val SHAPE = 100_000.0

    private fun thin(n: Int) = n in 1 until MIN_COUNT

    private fun fives(n: Int) = if (n < MIN_COUNT) 0 else (n + MIN_COUNT / 2) / MIN_COUNT * MIN_COUNT

    private fun fives(c: TouchCells) = c.copy(counts = c.counts.map { fives(it.roundToInt()).toDouble() })

    fun of(m: TypistModel): TypistModel {
        val omission = total(m.slips.getValue(SlipKind.OMISSION))
        val missed = total(m.missedSpace)
        return presses(m).copy(
            lost = lost(m.lost, omission),
            slips = m.slips.mapValues { total(it.value) },
            substitutionDirections = m.substitutionDirections.mapValues { fives(it.value) }.filterValues { it > 0 },
            letterForSpace = total(m.letterForSpace), spaceForLetter = total(m.spaceForLetter), missedSpace = missed,
            gapPresses = total(m.gapPresses),
            spacePlaces = m.spacePlaces?.let { p ->
                SpacePlaces(
                    letterForSpace = places(p.letterForSpace),
                    spaceForLetter = places(p.spaceForLetter),
                    missedAfter = missedAfter(p.missedAfter, missed),
                    extraAfter = extraAfter(p.extraAfter),
                )
            },
            touchCounts = m.touchCounts?.let(::touches),
            touchShape = m.touchShape?.let(::shares),
        )
    }

    private fun few(of: Int, rate: Double) = Rate(0, of, rate, false, few = true)

    /** A rate from its numbers in fives; without the count when that is 1 to 4, and with fewer than five chances only the guess. */
    private fun total(r: Rate): Rate {
        if (thin(r.of)) return few(0, TypistFitter.PRIOR_SPACE)
        val of = fives(r.of)
        if (r.few || thin(r.count)) return few(of, if (of == 0) r.rate else minOf(1.0, FEW / of))
        val count = minOf(of, fives(r.count))
        return when {
            of == 0 -> r
            r.fromData -> Rate(count, of, count.toDouble() / of, true)
            // Seen not once: at most one in so many, and that many as written, not as counted.
            r.rate >= 1.0 / r.of -> Rate(count, of, 1.0 / of, false)
            else -> Rate(count, of, minOf(r.rate, 1.0 / of), false)
        }
    }

    /** Spaces too many by row; a row with fewer than five letters gets the rate of the others together. */
    private fun extraAfter(rows: Map<String, Rate>): Map<String, Rate> {
        val written = rows.mapValues { total(it.value) }
        val known = written.values.filter { it.of > 0 }
        if (known.isEmpty()) return written
        val level = known.sumOf { it.rate * it.of } / known.sumOf { it.of }
        return written.mapValues { if (it.value.of > 0) it.value else few(0, level) }
    }

    /**
     * Spaces missed by row. The rows' rates are raised to the level of all [missed] ones, those of the logs without
     * letters too: here each row's share of that level is worked out from the written numbers. A row with 1 to 4
     * counts as [FEW]; when all missed are too few, or no row says anything, every row gets the rate of all.
     */
    private fun missedAfter(rows: Map<String, Rate>, missed: Rate): Map<String, Rate> {
        val of = rows.mapValues { if (thin(it.value.of)) 0 else fives(it.value.of) }
        val count = rows.mapValues { (k, r) ->
            if (of.getValue(k) == 0) 0.0 else if (r.few || thin(r.count)) FEW else minOf(of.getValue(k), fives(r.count)).toDouble()
        }
        val level = count.values.sum() / maxOf(1, of.values.sum())
        return rows.mapValues { (k, r) ->
            val n = of.getValue(k)
            val few = r.few || thin(r.count) || n == 0 || (missed.few && count.getValue(k) > 0)
            val rate = when {
                n == 0 -> missed.rate
                // Seen not once: not never, but no more than one in so many, as in [total].
                count.getValue(k) == 0.0 -> minOf(missed.rate, 1.0 / n)
                missed.few -> missed.rate
                else -> minOf(1.0, missed.rate * (count.getValue(k) / n) / level)
            }
            if (few) few(n, rate) else Rate(count.getValue(k).toInt(), n, rate, r.fromData)
        }
    }

    /** The numbers of presses behind the offsets, times and sources, in fives: nothing types by them. */
    private fun presses(m: TypistModel): TypistModel {
        fun offset(o: Offset) = o.copy(n = fives(o.n))
        fun offsets(all: Map<String, Offset>) = all.mapValues { offset(it.value) }
        fun times(all: Map<String, Timing>) = all.mapValues { (_, t) -> if (thin(t.n)) TypistFitter.timing(emptyList()) else t.copy(n = fives(t.n)) }
        fun number(v: Any?): Any? = when (v) {
            is Number -> fives(v.toInt())
            is Map<*, *> -> v.entries.associate { it.key.toString() to number(it.value) }.filterValues { it != 0 }
            else -> v
        }
        return m.copy(
            source = m.source.filter { (k, v) -> k != "from" && k != "to" && !(v is Number && thin(v.toInt())) }.mapValues { number(it.value) },
            global = offset(m.global), residual = offset(m.residual),
            rows = offsets(m.rows), groups = offsets(m.groups), keys = offsets(m.keys), moves = offsets(m.moves),
            hold = times(m.hold), interval = times(m.interval),
        )
    }

    /** Each thin place goes to the next one with a count in its row, on the side of the space bar's middle first; the furthest first. */
    private fun places(counts: Map<String, Int>): Map<String, Int> {
        val left = counts.entries.associateTo(LinkedHashMap()) { SpacePlaces.parse(it.key) to it.value }
        while (true) {
            val thin = left.entries.filter { it.value < MIN_COUNT }.maxByOrNull { abs(it.key.first) } ?: break
            val (at, row) = thin.key
            val n = left.remove(thin.key)!!
            // With no other place in the row there is nothing to join it with: it is left out.
            val to = left.keys.filter { it.second == row }.minWithOrNull(compareBy({ abs(it.first - at) }, { abs(it.first) })) ?: continue
            left.merge(to, n, Int::plus)
        }
        return left.entries.associate { (place, n) ->
            val (at, row) = place
            "${if (at < 0) "left${-at}" else if (at > 0) "right$at" else "middle"}:$row" to fives(n)
        }
    }

    /**
     * Times with too few presses are joined with the next longer ones. The chances are worked out again from the
     * written numbers, at the level of all lost presses ([omission]); that is all that is said when these are too few.
     */
    private fun lost(bins: List<LostBin>, omission: Rate): List<LostBin> {
        val whole = listOf(LostBin(0, null, 0, 0, omission.rate))
        if (bins.isEmpty()) return bins
        if (omission.few) return whole
        val out = ArrayList<LostBin>()
        var open: LostBin? = null
        fun join(a: LostBin, b: LostBin) = LostBin(a.fromMs, b.toMs, a.presses + b.presses, a.lost + b.lost, b.p)
        for (b in bins) {
            val now = open?.let { join(it, b) } ?: b
            open = if (thin(now.lost) || thin(now.presses)) now else { out += now; null }
        }
        open?.let { if (out.isEmpty()) return whole else out[out.lastIndex] = join(out.last(), it) }
        val written = out.map { it.copy(presses = fives(it.presses), lost = fives(it.lost)) }
        val p = SlipFit.lostChances(written.map { it.presses }, written.map { it.lost }, omission.rate)
        return written.mapIndexed { i, b -> b.copy(p = p[i]) }
    }

    /** Where the presses and wrong keys landed, and how the wrong keys were counted: all in fives. */
    private fun touches(c: TouchCounts): TouchCounts {
        val across = c.wrongAcross.mapValues { fives(it.value) }
        val wrong = c.wrong.mapValues { fives(it.value) }
        return c.copy(
            across = c.across.mapValues { fives(it.value) }, along = c.along.mapValues { fives(it.value) },
            wrongAcross = across, wrongAlong = c.wrongAlong.mapValues { fives(it.value) },
            // Those with their touch are the ones in the table.
            wrong = if (wrong.isEmpty()) wrong else wrong + ("withTheirTouch" to across.values.sumOf { it.n }.toInt()),
        )
    }

    private fun shares(shape: TouchShape): TouchShape {
        fun share(c: TouchCells) = c.n.let { n -> if (n == 0.0) c else c.copy(counts = c.counts.map { it * SHAPE / n }) }
        fun axis(a: TouchAxis) = TouchAxis(share(a.drawn), share(a.cells))
        return shape.copy(rows = shape.rows.mapValues { RowTouch(axis(it.value.across), axis(it.value.along)) })
    }

    /** Where [json], a fit as written, still says too much; empty when it may go into the repository. */
    fun problems(json: Any?, path: String = ""): List<String> = when (json) {
        is Map<*, *> -> json.entries.flatMap { (k, v) -> if (path == "/source" && (k == "from" || k == "to")) listOf("$path/$k: a date") else problems(v, "$path/$k") }
        is List<*> -> json.flatMap { problems(it, path) }
        is Number -> if (json.toDouble() % MIN_COUNT != 0.0 && !path.startsWith("/touchShape") && COUNTS.containsMatchIn(path)) listOf("$path: $json") else emptyList()
        else -> emptyList()
    }

    private val COUNTS = Regex("/(count|counts|of|n|presses|lost)$|/(letterForSpace|spaceForLetter)/[a-z0-9]+:[a-z]+$|^/(source|substitutionDirections|landed/wrongKeys)/")
}
