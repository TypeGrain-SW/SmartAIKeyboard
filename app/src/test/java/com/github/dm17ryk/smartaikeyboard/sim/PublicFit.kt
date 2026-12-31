package com.github.dm17ryk.smartaikeyboard.sim

import kotlin.math.abs

/**
 * What of a fit goes into the repository (#1132): nothing that says when its owner typed, and no count of fewer than
 * [MIN_COUNT], neither written nor as the difference between a total and the rest of its table. A thin cell is joined
 * with the one beside it; the few left over are counted with the largest cell; a thin total is left out ([Rate.few]).
 * Few logs are the normal case: every fit can be cleaned.
 */
internal object PublicFit {
    const val MIN_COUNT = 5

    /** The count a rate is worked out with when the true one is 1 to 4 and left out: the same for all, so it does not tell which. */
    private const val FEW = 2.5

    private fun thin(n: Int) = n in 1 until MIN_COUNT

    fun of(m: TypistModel): TypistModel {
        val slips = m.slips.mapValues { total(it.value) }
        val letterForSpace = total(m.letterForSpace)
        val spaceForLetter = total(m.spaceForLetter)
        val missed = total(m.missedSpace)
        val substitutions = listOf(SlipKind.NEIGHBOUR, SlipKind.OTHER_SUBSTITUTION).mapNotNull(slips::get)
        return presses(m).copy(
            lost = lost(m.lost, slips.getValue(SlipKind.OMISSION)),
            slips = slips,
            substitutionDirections = filled(m.substitutionDirections.filterValues { it >= MIN_COUNT }, substitutions.sumOf { it.count }),
            letterForSpace = letterForSpace, spaceForLetter = spaceForLetter, missedSpace = missed,
            gapPresses = total(m.gapPresses),
            spacePlaces = m.spacePlaces?.let { p ->
                val extra = joined(p.extraAfter) { count, of -> if (count < MIN_COUNT) few(of) else null }
                val meant = filled(places(p.spaceForLetter), spaceForLetter.count - together(extra))
                SpacePlaces(
                    letterForSpace = filled(places(p.letterForSpace), letterForSpace.count),
                    spaceForLetter = meant,
                    missedAfter = missedAfter(p.missedAfter, missed),
                    extraAfter = if (meant.isEmpty()) withRest(extra, spaceForLetter.count) else extra,
                )
            },
            touchCounts = m.touchCounts?.let { wrongKeys(it, slips.getValue(SlipKind.NEIGHBOUR)) },
        )
    }

    private fun few(of: Int) = Rate(0, of, minOf(1.0, FEW / of), false, few = true)

    /** A rate with its count, or without when that is too small. With fewer than five chances nothing is known: the guess stays. */
    private fun total(r: Rate): Rate = when {
        r.few -> r
        thin(r.of) -> Rate(0, 0, TypistFitter.PRIOR_SPACE, false, few = true)
        thin(r.count) -> few(r.of)
        else -> r
    }

    /** [parts] with the few that are missing to [total], or too many, counted with the largest; more than a few may be missing. */
    private fun filled(parts: Map<String, Int>, total: Int): Map<String, Int> {
        val rest = total - parts.values.sum()
        val largest = parts.entries.maxByOrNull { it.value }?.key
        if (largest == null || !thin(abs(rest))) return parts
        if (parts.getValue(largest) + rest < MIN_COUNT) return filled(parts - largest, total)
        return parts.mapValues { (k, n) -> if (k == largest) n + rest else n }
    }

    /** The numbers of presses behind the offsets and times: only the numbers change, by a few at most, and nothing types by them. */
    private fun presses(m: TypistModel): TypistModel {
        fun offsets(all: Map<String, Offset>, total: Int) = filled(all.mapValues { it.value.n }, total).let { n -> all.mapValues { it.value.copy(n = n.getValue(it.key)) } }
        fun parts(all: Map<String, Offset>, totals: Map<String, Int>) =
            all + totals.flatMap { (name, n) -> offsets(all.filterKeys { it.startsWith("$name:") }, n).toList() }
        fun times(all: Map<String, Timing>, apart: Set<String> = emptySet()): Map<String, Timing> {
            val total = all["all"] ?: return all
            if (thin(total.n)) return all + ("all" to TypistFitter.timing(emptyList()))
            val n = filled(all.filterKeys { it != "all" && it !in apart }.mapValues { it.value.n }, total.n)
            return all.mapValues { (k, t) -> n[k]?.let { t.copy(n = it) } ?: t }
        }
        val rows = offsets(m.rows, m.global.n)
        val layouts = (m.source[LAYOUTS] as? Map<*, *>)?.entries?.associate { it.key.toString() to (it.value as Number).toInt() }
            ?.filterValues { it >= MIN_COUNT }?.let { filled(it, m.global.n) }
        val source = m.source.filter { (k, v) -> k != "from" && k != "to" && !(v is Number && thin(v.toInt())) }
        return m.copy(
            source = if (layouts == null) source else source.mapValues { if (it.key == LAYOUTS) layouts else it.value },
            rows = rows,
            groups = parts(m.groups, rows.mapValues { it.value.n }),
            keys = if (layouts == null) m.keys else parts(m.keys, layouts),
            moves = offsets(m.moves, m.residual.n),
            hold = times(m.hold),
            interval = times(m.interval, setOf(TypistFitter.TO_SPACE, TypistFitter.FROM_SPACE)),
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
            "${if (at < 0) "left${-at}" else if (at > 0) "right$at" else "middle"}:$row" to n
        }
    }

    /** All rows have one rate, that of them together: after [joined], or because there is one row only. */
    private fun same(rates: Map<String, Rate>) = rates.values.distinct().size == 1

    /** The count behind [rates]: rows that were joined all have the count of all. */
    private fun together(rates: Map<String, Rate>) = if (same(rates)) rates.values.first().count else rates.values.sumOf { it.count }

    /**
     * When a row has too few, or [always], all rows get the count of them together and the mean rate by presses (the
     * rates may be raised for logs without letters, so they are not count / of). [instead]: the rate for all when it is not this one.
     */
    private fun joined(rates: Map<String, Rate>, always: Boolean = false, instead: (count: Int, of: Int) -> Rate?): Map<String, Rate> {
        if (rates.isEmpty() || rates.values.any { it.few } || (!always && rates.values.none { thin(it.count) || thin(it.of) })) return rates
        val count = rates.values.sumOf { it.count }
        val of = rates.values.sumOf { it.of }
        val all = instead(count, of) ?: Rate(count, of, rates.values.sumOf { it.rate * it.of } / of, true)
        return rates.mapValues { all }
    }

    /**
     * Spaces missed by row. Their chances count the missed ones too, and their rates are raised to that of all [missed]
     * ones; so when they are too few, or a few of all are in no row, every row gets the rate of all.
     */
    private fun missedAfter(rates: Map<String, Rate>, missed: Rate): Map<String, Rate> {
        val rest = thin(abs(missed.count - together(rates)))
        val hidden = if (missed.few) missed else Rate(0, missed.of, missed.rate, false, few = true)
        if (missed.few || (rest && rates.values.none { it.few })) return rates.mapValues { if (missed.few) hidden else missed }
        return joined(rates) { count, _ -> hidden.takeIf { count < MIN_COUNT } }
    }

    /** Spaces too many by row, when there is no other place to count the few of [total] with that are in neither table. */
    private fun withRest(rates: Map<String, Rate>, total: Int): Map<String, Rate> {
        if (rates.isEmpty() || rates.values.any { it.few } || !thin(abs(total - together(rates)))) return rates
        val of = if (same(rates)) rates.values.first().of else rates.values.sumOf { it.of }
        return rates.mapValues { Rate.of(total, of, 0.0) }
    }

    /**
     * Times with too few presses are joined with the next longer ones; their chance is the mean by presses. The chances'
     * level is that of all lost presses ([omission]), which is all that is said when these are too few.
     */
    private fun lost(bins: List<LostBin>, omission: Rate): List<LostBin> {
        val whole = listOf(LostBin(0, null, 0, 0, omission.rate))
        if (bins.isEmpty()) return bins
        if (omission.few) return whole
        val out = ArrayList<LostBin>()
        var open: LostBin? = null
        fun join(a: LostBin, b: LostBin): LostBin {
            val n = a.presses + a.lost
            val m = b.presses + b.lost
            return LostBin(a.fromMs, b.toMs, a.presses + b.presses, a.lost + b.lost, if (n + m == 0) b.p else (a.p * n + b.p * m) / (n + m))
        }
        for (b in bins) {
            val now = open?.let { join(it, b) } ?: b
            open = if (thin(now.lost) || thin(now.presses)) now else { out += now; null }
        }
        open?.let { if (out.isEmpty()) return whole else out[out.lastIndex] = join(out.last(), it) }
        val n = filled(out.indices.associate { "$it" to out[it].lost }.filterValues { it > 0 }, omission.count)
        return out.mapIndexed { i, b -> b.copy(lost = n["$i"] ?: 0) }
    }

    /**
     * The wrong keys are counted in several ways that add up to each other and to the slips ([neighbour]). When one of
     * these counts is thin, or the difference of two, they are all left out: the typist needs only the shape worked out of them.
     * Those with their touch are the ones in the table: a side with too few has no cells there, and is not counted.
     */
    private fun wrongKeys(c: TouchCounts, neighbour: Rate): TouchCounts {
        fun n(name: String) = c.wrong[name] ?: 0
        val touch = c.wrongAcross.values.sumOf { it.n }.toInt()
        val known = n("inWordsWithOneSlip") + n("inWordsWithSeveral")
        val apart = listOf(known - touch, neighbour.count - n("inWordsWithOneSlip") - n("withoutLetters"), touch - c.wrongAlong.values.sumOf { it.n }.toInt())
        if ((c.wrong.values + apart).none { thin(abs(it)) }) return if (c.wrong.isEmpty()) c else c.copy(wrong = c.wrong + ("withTheirTouch" to touch))
        return c.copy(wrongAcross = emptyMap(), wrongAlong = emptyMap(), wrong = emptyMap())
    }

    /** Where [json], a fit as written, still says too much; empty when it may go into the repository. */
    fun problems(json: Any?, path: String = ""): List<String> = when (json) {
        is Map<*, *> -> json.entries.flatMap { (k, v) -> if (path == "/source" && (k == "from" || k == "to")) listOf("$path/$k: a date") else problems(v, "$path/$k") }
        is List<*> -> json.flatMap { problems(it, path) }
        is Number -> if (json.toDouble() > 0 && json.toDouble() < MIN_COUNT && COUNTS.containsMatchIn(path)) listOf("$path: $json") else emptyList()
        else -> emptyList()
    }

    private const val LAYOUTS = "touchPointsByLayout"
    private val COUNTS = Regex("/(count|counts|of|n|presses|lost)$|/(letterForSpace|spaceForLetter)/[a-z0-9]+:[a-z]+$|^/(source|substitutionDirections|landed/wrongKeys)/")
}
