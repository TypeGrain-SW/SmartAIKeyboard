package com.github.dm17ryk.smartaikeyboard.sim

import java.util.Locale

/** The short report `fitTypist` prints: counts, means and spreads, and changes since the last fit. */
internal object FitReport {

    fun text(m: TypistModel, previous: TypistModel?): String = buildString {
        val s = m.source
        appendLine("Typist fit (#250)" + (s["from"]?.let { ": logs $it .. ${s["to"]}" } ?: ""))
        appendLine("  key events ${s["keyEvents"]}, letter presses ${s["letterPresses"]}, touch points ${s["touchPoints"]} ${s["touchPointsByLayout"]}")
        appendLine("  words ${s["words"]}, spaces ${s["spaces"]}, slow keys ${s["slowKeys"]}, key height ${f(m.keyHeight)} widths")
        appendLine("Touch offsets (key widths; mean x,y / spread x,y / r / n):")
        appendLine("  global      ${offset(m.global)}  lands on its key ${pct(onKey(m.global, m.keyHeight))}")
        m.rows.forEach { (k, o) -> appendLine("  row %-7s %s".format(k, offset(o))) }
        m.groups.forEach { (k, o) -> appendLine("  %-13s %s".format(k, offset(o))) }
        appendLine("  keys with their own offsets: ${m.keys.size}; moves with their own shift: ${m.moves.size}")
        appendLine("  overshoot along travel: ${f(m.overshoot)} per key width; residual spread ${f(m.residual.sx)}, ${f(m.residual.sy)}")
        appendLine("Timing (ms, median [p10..p90] n):")
        m.hold.forEach { (k, t) -> appendLine("  hold %-10s %s".format(k, timing(t))) }
        m.interval.forEach { (k, t) -> appendLine("  gap  %-10s %s".format(k, timing(t))) }
        appendLine("Lost presses (chance by time since the previous press), gap ratio ${m.lostGapRatio?.let(::f) ?: "-"}:")
        m.lost.forEach { b -> appendLine("  %4d..%-5s ms  presses %5d  lost %3d  p %s".format(b.fromMs, b.toMs?.toString() ?: "", b.presses, b.lost, f(b.p))) }
        appendLine("Slips per 1000 letter presses:")
        m.slips.forEach { (k, r) -> appendLine("  %-22s %s".format(k.json, rate(r))) }
        appendLine("  substitution directions ${m.substitutionDirections.toSortedMap()}")
        appendLine("Space (per 1000 space presses): letter for space ${rate(m.letterForSpace)}, space in a word ${rate(m.spaceForLetter)}, missed ${rate(m.missedSpace)}")
        m.spacePlaces?.let { p ->
            appendLine("  letter for space, by place ${p.letterForSpace.toSortedMap()}; space for letter ${p.spaceForLetter.toSortedMap()}")
            p.missedAfter.toSortedMap().forEach { (row, r) -> appendLine("  missed after the %-7s row %s".format(row, rate(r))) }
            p.extraAfter.toSortedMap().forEach { (row, r) -> appendLine("  too many after the %-7s row %s, per 1000 letters".format(row, rate(r))) }
        }
        m.touchCounts?.wrong?.let { w ->
            appendLine("Wrong keys beside the right one: ${w["inWordsWithOneSlip"]} in words with one slip, ${w["inWordsWithSeveral"]} in words with more; with their touch ${w["withTheirTouch"]}; ${w["withoutLetters"]} more in logs without letters")
            appendLine("  words with more than one slip: ${w["wordsWithSeveralRead"]} read letter by letter, ${w["wordsWithSeveralNotRead"]} not (their wrong keys are missing here)")
        }
        m.touchShape?.let { t ->
            appendLine("Shape of the touch: ${pct(t.caught)} of the wrong keys were put right; another letter meant ${f(t.otherwise * 1000)} per 1000")
            t.rows.forEach { (k, r) ->
                val (x, y) = r.across.cells to r.along.cells
                appendLine("  row %-7s beyond the key: left %s, right %s, above %s, below %s; middle half across %s..%s, along %s..%s".format(
                    k, pct(x.below(-0.5)), pct(1 - x.below(0.5)), pct(y.below(-0.5)), pct(1 - y.below(0.5)),
                    f(x.quantile(0.25)), f(x.quantile(0.75)), f(y.quantile(0.25)), f(y.quantile(0.75))))
            }
        }
        appendLine("Gap presses (per 1000 letter presses): ${rate(m.gapPresses)}")
        if (previous != null) changes(m, previous)
    }

    @Suppress("UNCHECKED_CAST")
    private fun StringBuilder.changes(fitted: TypistModel, p: TypistModel) {
        // Compared as written: the file keeps 4 decimals.
        val m = TypistModel.fromJson(Json.parse(Json.write(fitted.toJson())) as Map<String, Any?>)
        appendLine("Changes since the last fit (${(p.source["touchPoints"] as? Number)?.toInt()} touch points):")
        fun line(name: String, old: Double?, new: Double?) {
            if (old != null && new != null && f(old) != f(new)) appendLine("  %-26s %s -> %s".format(name, f(old), f(new)))
        }
        line("mean x", p.global.mx, m.global.mx)
        line("mean y", p.global.my, m.global.my)
        line("spread x", p.global.sx, m.global.sx)
        line("spread y", p.global.sy, m.global.sy)
        line("overshoot", p.overshoot, m.overshoot)
        line("hold median", p.hold["all"]?.p50, m.hold["all"]?.p50)
        line("gap median", p.interval["all"]?.p50, m.interval["all"]?.p50)
        SlipKind.entries.forEach { k -> line(k.json + " /1000", p.slips[k]?.rate?.times(1000), m.slips[k]?.rate?.times(1000)) }
        line("letter for space /1000", p.letterForSpace.rate * 1000, m.letterForSpace.rate * 1000)
        line("space in a word /1000", p.spaceForLetter.rate * 1000, m.spaceForLetter.rate * 1000)
        line("missed space /1000", p.missedSpace.rate * 1000, m.missedSpace.rate * 1000)
    }

    /** Share of presses aimed with [o] that land on the key (inside its edges). */
    fun onKey(o: Offset, keyHeight: Double): Double =
        KeyNormal.inside(o.mx, o.sx, -0.5, 0.5) * KeyNormal.inside(o.my, o.sy, -keyHeight / 2, keyHeight / 2)

    private fun offset(o: Offset) = "%s,%s / %s,%s / %s / %d".format(f(o.mx), f(o.my), f(o.sx), f(o.sy), f(o.r), o.n)
    private fun timing(t: Timing) = "%.0f [%.0f..%.0f] %d".format(t.p50, t.p10, t.p90, t.n)
    private fun rate(r: Rate) = "%s (%s/%d%s)".format(f(r.rate * 1000), if (r.few) "few" else r.count, r.of, if (r.fromData) "" else ", prior")
    private fun pct(x: Double) = "%.1f%%".format(100 * x)
    private fun f(x: Double) = String.format(Locale.ROOT, "%.3f", x)
}

/**
 * Guards the public repo against log text in the fit (#250): the fitted JSON may hold only numbers,
 * the names the fitter itself uses, dates, and per-key names "layout:key" where key is one key of
 * that shipped layout (a letter, or a key such as the Hebrew ׳), never longer text.
 */
internal object FitPrivacy {
    private val NAME = Regex("^[A-Za-z][A-Za-z0-9]*([/:][A-Za-z]+)?$")
    private val DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    /** "layout:key" for every key of the shipped layouts, read from their XML files. */
    private val layoutKeys: Set<String> by lazy {
        SimTools.phoneLayouts().flatMap { (id, kb) -> kb.letters.map { "$id:$it" } }.toSet()
    }

    /** What in [json] (a parsed fit) is not allowed; empty when it is statistics only. */
    fun problems(json: Any?, path: String = ""): List<String> = when (json) {
        is Map<*, *> -> json.entries.flatMap { (k, v) ->
            val key = k.toString()
            val bad = if (NAME.matches(key) || key in layoutKeys) emptyList() else listOf("$path: key of ${key.length} chars")
            bad + problems(v, "$path/${if (bad.isEmpty()) key else "?"}")
        }
        is List<*> -> json.flatMap { problems(it, "$path[]") }
        is String -> if (path == "/note" || json == "data" || json == "prior" || DATE.matches(json)) emptyList() else listOf("$path: text value")
        else -> emptyList()
    }
}
