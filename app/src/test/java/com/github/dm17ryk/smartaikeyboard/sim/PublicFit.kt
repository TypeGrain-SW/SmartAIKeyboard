package com.github.dm17ryk.smartaikeyboard.sim

/**
 * What of a fit goes into the repository (#1132): nothing that says when its owner typed, and no count of fewer than
 * [MIN_COUNT] presses in a table. A thin cell is joined with the one beside it.
 */
internal object PublicFit {
    const val MIN_COUNT = 5

    fun of(m: TypistModel): TypistModel = m.copy(
        source = m.source - "from" - "to",
        lost = lost(m.lost),
        substitutionDirections = m.substitutionDirections.filterValues { it >= MIN_COUNT },
        spacePlaces = m.spacePlaces?.let { p ->
            p.copy(
                letterForSpace = places(p.letterForSpace), spaceForLetter = places(p.spaceForLetter),
                missedAfter = rows(p.missedAfter), extraAfter = rows(p.extraAfter),
            )
        },
    )

    /** Each thin place goes to the next one with a count in its row, on the side of the space bar's middle first; the furthest first. */
    private fun places(counts: Map<String, Int>): Map<String, Int> {
        val left = counts.entries.associateTo(LinkedHashMap()) { SpacePlaces.parse(it.key) to it.value }
        while (true) {
            val thin = left.entries.filter { it.value < MIN_COUNT }.maxByOrNull { kotlin.math.abs(it.key.first) } ?: break
            val (at, row) = thin.key
            val n = left.remove(thin.key)!!
            // With no other place in the row there is nothing to join it with: it is left out.
            val to = left.keys.filter { it.second == row }.minWithOrNull(compareBy({ kotlin.math.abs(it.first - at) }, { kotlin.math.abs(it.first) })) ?: continue
            left.merge(to, n, Int::plus)
        }
        return left.entries.associate { (place, n) ->
            val (at, row) = place
            "${if (at < 0) "left${-at}" else if (at > 0) "right$at" else "middle"}:$row" to n
        }
    }

    /** When a row has too few, all rows get the count of the three together. */
    private fun rows(rates: Map<String, Rate>): Map<String, Rate> {
        if (rates.values.none { it.count in 1 until MIN_COUNT }) return rates
        val count = rates.values.sumOf { it.count }
        val of = rates.values.sumOf { it.of }
        val all = if (count < MIN_COUNT) return rates.mapValues { Rate(0, it.value.of, it.value.rate, false) } else Rate.of(count, of, 0.0)
        return rates.mapValues { all }
    }

    /** Times with too few presses are joined with the next longer ones; their chance is the mean by presses. */
    private fun lost(bins: List<LostBin>): List<LostBin> {
        val out = ArrayList<LostBin>()
        var open: LostBin? = null
        fun thin(b: LostBin) = b.lost in 1 until MIN_COUNT || b.presses in 1 until MIN_COUNT
        fun join(a: LostBin, b: LostBin): LostBin {
            val n = a.presses + a.lost
            val m = b.presses + b.lost
            return LostBin(a.fromMs, b.toMs, a.presses + b.presses, a.lost + b.lost, if (n + m == 0) b.p else (a.p * n + b.p * m) / (n + m))
        }
        for (b in bins) {
            val now = open?.let { join(it, b) } ?: b
            open = if (thin(now)) now else { out += now; null }
        }
        open?.let { if (out.isEmpty()) out += LostBin(it.fromMs, it.toMs, 0, 0, it.p) else out[out.lastIndex] = join(out.last(), it) }
        return out
    }

    /** Where [json], a fit as written, still says too much; empty when it may go into the repository. */
    fun problems(json: Any?, path: String = ""): List<String> = when (json) {
        is Map<*, *> -> json.entries.flatMap { (k, v) -> if (path == "/source" && (k == "from" || k == "to")) listOf("$path/$k: a date") else problems(v, "$path/$k") }
        is List<*> -> json.flatMap { problems(it, path) }
        is Number -> if (json.toDouble() > 0 && json.toDouble() < MIN_COUNT && COUNTS.containsMatchIn(path)) listOf("$path: $json") else emptyList()
        else -> emptyList()
    }

    private val COUNTS = Regex("/(count|counts|n|presses|lost)$|/(letterForSpace|spaceForLetter)/[a-z0-9]+:[a-z]+$|^/(substitutionDirections|landed/wrongKeys)/")
}