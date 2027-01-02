package com.github.dm17ryk.smartaikeyboard.sim

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What of a fit goes into the repository (#1132): nothing that says when its owner typed, and counts in fives
 * ([MIN_COUNT]; under five is written as none). Rates are worked out again from the counts as written, a count of
 * 1 to 4 that a rate needs is said to be that ([Rate.few]), and thin places and times are joined with their
 * neighbours. Every fit can be cleaned.
 *
 * The "fewer than five" rule keeps the published file tidy and free of one-off events. It is not an anonymity
 * guarantee: a count of 1 to 4 can sometimes be worked out from the other numbers (#1193). The file holds no text,
 * no words and no order of letters, so that tells nothing about what was written.
 */
internal object PublicFit {
    const val MIN_COUNT = 5

    /**
     * So many spaces (or letters) a row needs for a rate of its own; with fewer it takes the rate of all. Below 100 a
     * single slip is more than 1 %, more than a typist's whole rate (0.7 % in the committed fit): it says nothing of the row.
     */
    const val MIN_ROW = 100

    /** The count a rate is worked out with when the true one is 1 to 4 and left out: the same for all of these. */
    private const val FEW = 2.5

    /** What the cells of a touch shape add up to: only their shares matter. */
    private const val SHAPE = 100_000.0

    private fun thin(n: Int) = n in 1 until MIN_COUNT

    private fun fives(n: Int) = if (n < MIN_COUNT) 0 else (n + MIN_COUNT / 2) / MIN_COUNT * MIN_COUNT

    /**
     * The cells of [tables] in fives that add up to [whole], itself in fives: each border between two cells is rounded,
     * not each cell, so the parts are never more than their whole.
     */
    private fun fives(tables: Map<String, TouchCells>, whole: Int): Map<String, TouchCells> {
        val sum = tables.values.sumOf { it.n }
        if (sum == 0.0) return tables
        var counted = 0.0
        var written = 0
        return tables.mapValues { (_, c) ->
            c.copy(counts = c.counts.map { n ->
                counted += n
                val upTo = (counted * whole / sum / MIN_COUNT).roundToInt() * MIN_COUNT
                (upTo - written).toDouble().also { written = upTo }
            })
        }
    }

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
        // It can be above its base: more spaces are mended than space presses were logged.
        val count = fives(r.count)
        return when {
            // No base to work a rate out of: the guess stays.
            of == 0 -> r.copy(count = fives(r.count))
            r.fromData -> Rate(count, of, minOf(1.0, count.toDouble() / of), true)
            // Seen not once: at most one in so many, and that many as written, not as counted.
            r.rate >= 1.0 / r.of -> Rate(count, of, 1.0 / of, false)
            else -> Rate(count, of, minOf(r.rate, 1.0 / of), false)
        }
    }

    /** Spaces too many by row; a row with fewer than [MIN_ROW] letters gets the rate of the others together, or of all rows together when none has so many. */
    private fun extraAfter(rows: Map<String, Rate>): Map<String, Rate> {
        val written = rows.mapValues { total(it.value) }
        val own = written.values.filter { it.of >= MIN_ROW }
        val of = written.values.sumOf { it.of }
        val count = written.values.filter { it.of > 0 }.sumOf { if (it.few) FEW else it.count.toDouble() }
        val all = when {
            own.isNotEmpty() -> own.sumOf { it.rate * it.of } / own.sumOf { it.of }
            count > 0 -> minOf(1.0, count / of)
            // No letters, or not one space too many: the guess, at most one in so many.
            else -> minOf(TypistFitter.PRIOR_SPACE, 1.0 / maxOf(1, of))
        }
        // The count stays beside the rate of all: the rate is worked out from the counts of all rows.
        return written.mapValues { (_, r) -> if (r.of >= MIN_ROW) r else r.copy(rate = all, fromData = false) }
    }

    /**
     * Spaces missed by row. A row with fewer than [MIN_ROW] spaces takes the rate of all [missed] ones. The others
     * share that level, those of the logs without letters too, by their written numbers, 1 to 4 counting as [FEW]; a
     * row with none keeps its cap of one in so many. When that gives a row a chance of 1, no row has a rate of its own.
     */
    private fun missedAfter(rows: Map<String, Rate>, missed: Rate): Map<String, Rate> {
        val of = rows.mapValues { fives(it.value.of) }
        val (none, counted) = rows.filterKeys { of.getValue(it) >= MIN_ROW }.entries.partition { (_, r) -> r.count == 0 && !r.few }
        val own = none.associateTo(HashMap()) { (k, _) -> k to minOf(missed.rate, 1.0 / of.getValue(k)) }
        val left = missed.rate * (none + counted).sumOf { of.getValue(it.key) } - own.entries.sumOf { it.value * of.getValue(it.key) }
        val weight = counted.associate { (k, r) -> k to if (r.few || thin(r.count)) FEW else fives(r.count).toDouble() }
        for ((k, w) in weight) own[k] = left * w / weight.values.sum() / of.getValue(k)
        if (own.values.any { it >= 1 }) own.clear()
        return rows.mapValues { (k, r) ->
            val rate = own[k] ?: missed.rate
            if (r.few || thin(r.count) || of.getValue(k) < MIN_ROW) few(of.getValue(k), rate) else Rate(fives(r.count), of.getValue(k), rate, r.fromData)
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
        fun rows(all: Map<String, TouchCells>) = all.mapValues { (k, cells) -> fives(mapOf(k to cells), fives(cells.n.roundToInt())).getValue(k) }
        val wrong = c.wrong.mapValues { fives(it.value) }
        // Those with their touch are the ones in the table, and no more than all of them as written.
        val touched = fives(c.wrongAcross.values.sumOf { it.n }.roundToInt())
        val whole = if (wrong.isEmpty()) touched else minOf(touched, (wrong["inWordsWithOneSlip"] ?: 0) + (wrong["inWordsWithSeveral"] ?: 0))
        return c.copy(
            across = rows(c.across), along = rows(c.along),
            wrongAcross = fives(c.wrongAcross, whole), wrongAlong = fives(c.wrongAlong, whole),
            wrong = if (wrong.isEmpty()) wrong else wrong + ("withTheirTouch" to whole),
        )
    }
    private fun shares(shape: TouchShape): TouchShape {
        // A sum off by no more than the four decimals written is left, so cleaning again changes nothing.
        fun share(c: TouchCells) = c.n.let { n -> if (n == 0.0 || abs(n - SHAPE) <= c.counts.size * 5e-5 + 1e-6) c else c.copy(counts = c.counts.map { it * SHAPE / n }) }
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
