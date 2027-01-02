package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

/**
 * Fits a [TypistModel] to Debug-mode logs (#250): where fingers land on keys and how that moves with
 * the previous key, how long keys are held and how fast they follow, how often presses are lost
 * and what slips are made ([SlipFit]). [layouts] are the phone layouts the logs were typed on, by id.
 *
 * Only statistics come out. Log text is read in memory, compared, and dropped. One instance makes one fit.
 *
 * Logs without letters ("Anonymous typing stats", #336) fit too: a letter key is logged as `letter`
 * with its `row`, so its touch point counts for the global and row offsets, the hold times, and the
 * key intervals ([LETTERS], [TO_SPACE], [FROM_SPACE]); not for the offsets of a key or of a place in
 * its row (groups), nor the moves between keys (which need the letter's place on the layout).
 */
internal class TypistFitter(private val layouts: Map<String, SimKeyboard>) {

    private val layoutOf: Map<Char, String> = layouts.flatMap { (id, kb) -> kb.letters.map { it to id } }.toMap()

    /** One logged letter press with its touch point; in a log without letters, [ch] is [ANON_KEY] and [move] null. */
    class Press(
        val layout: String, val ch: Char, val slot: SimKeyboard.Slot,
        val dx: Double, val dy: Double, val hold: Int?, val move: Pair<Double, Double>?,
    ) {
        /** Letters right before and after it: neither the first nor the last of a word. */
        var inside = false
    }

    private enum class Kind { LETTER, SPACE, DELETE }

    private class Prev(val pos: Pair<Double, Double>, val layout: String, val t: Long, val kind: Kind, val press: Press? = null, val afterLetter: Boolean = false)

    private val presses = ArrayList<Press>()
    private val intervals = HashMap<String, MutableList<Long>>()
    private var keyEvents = 0
    private var gaps = 0
    private var slowKeys = 0
    private var minT = Long.MAX_VALUE
    private var maxT = Long.MIN_VALUE

    /**
     * Fits [logs] ([readLogs]). Key times follow on across the files of one log; between logs they do
     * not, and in any case only times up to [SlipFit.MAX_INTERVAL_MS] and moves within
     * [MOVE_WINDOW_MS] count, so a pause is never a key interval.
     */
    fun fit(logs: List<List<Map<String, Any?>>>): TypistModel {
        val standard = logs.flatMap(::standardRuns)
        standard.forEach(::walk)
        require(presses.size >= MIN_LEVEL) { "only ${presses.size} presses with touch points: too few to fit" }
        val slips = SlipFit(layouts).fit(standard)
        val keyHeight = round(2 * presses.maxOf { abs(it.dy) } * 100) / 100
        val offsets = Offsets(keyHeight)
        val global = offsets.of(presses)
        val rows = levels { TypistModel.rowName(it.slot) }.mapValues { offsets.of(it.value) }
        // A press without its letter has no known place in its row: it is in no group.
        val groups = presses.filter { it.layout != ANON }.groupBy { TypistModel.groupName(it.slot) }
            .filterValues { it.size >= MIN_LEVEL }.mapValues { offsets.of(it.value) }
        val keys = levels { "${it.layout}:${it.ch}" }.filterKeys { it != "$ANON:$ANON_KEY" }.mapValues { offsets.of(it.value) }
        // A press without its letter is centred on its row (or everyone's) offset only: its key and its
        // place in the row are not known, whatever slot stands for it (anonSlot).
        fun level(p: Press) = if (p.layout == ANON) {
            rows[TypistModel.rowName(p.slot)] ?: global
        } else {
            keys["${p.layout}:${p.ch}"] ?: groups[TypistModel.groupName(p.slot)] ?: rows[TypistModel.rowName(p.slot)] ?: global
        }
        val residuals = presses.map { p -> level(p).let { p.dx - it.mx to p.dy - it.my } }
        // A press without its letter has no move: it is no "start" of one either.
        val moves = presses.indices.filter { presses[it].layout != ANON }.groupBy { Moves.name(presses[it].move) }
            .filterValues { it.size >= MIN_MOVE }
            .mapValues { (_, idx) -> offsets.ofPairs(idx.map { residuals[it] }) }
        val omission = Rate.of(slips.slips[SlipKind.OMISSION] ?: 0, slips.letters, PRIOR_LOST)
        val missed = Rate.of(slips.missedSpace, slips.spaces, PRIOR_SPACE)
        return TypistModel(
            source = source(slips),
            keyHeight = keyHeight,
            global = global, rows = rows, groups = groups, keys = keys,
            moves = moves,
            residual = offsets.ofPairs(residuals),
            overshoot = overshoot(moves),
            hold = holds(),
            interval = intervals.filterValues { it.size >= MIN_TIMING }.mapValues { timing(it.value) } +
                ("all" to timing(intervals.filterKeys { it in DISTANCES }.values.flatten())),
            lost = SlipFit.lostBins(slips, omission.rate),
            lostGapRatio = slips.gapRatios.sorted().let { if (it.isEmpty()) null else it[it.size / 2] },
            slips = SlipKind.entries.associateWith { Rate.of(slips.slips[it] ?: 0, slips.letters, PRIORS.getValue(it)) },
            substitutionDirections = slips.directions,
            letterForSpace = Rate.of(slips.letterForSpace, slips.spaces, PRIOR_SPACE),
            spaceForLetter = Rate.of(slips.spaceForLetter, slips.spaces, PRIOR_SPACE),
            missedSpace = missed,
            gapPresses = Rate.of(gaps, presses.size, 0.0),
            spacePlaces = spacePlaces(slips.places, missed),
        ).let { withTouch(it, slips.wrongKeys, slips.places.barForLowest) }
    }

    /** [bells] with where the presses landed and the shape of the touch. A press without its letter tells neither its key nor its height. */
    private fun withTouch(bells: TypistModel, wrong: WrongKeys, barHits: Int): TypistModel {
        val (counts, shape) = TouchFit(layouts, bells.keyHeight).fit(
            presses.filter { it.layout != ANON }.map { p ->
                val off = bells.offsetFor(p.layout, p.ch, p.slot)
                val by = bells.effectOf(p.move)
                TouchFit.Landed(p.layout, p.ch, p.dx, p.dy, off.mx + by.shiftX to off.sx * by.scaleX, off.my + by.shiftY to off.sy * by.scaleY, p.inside)
            },
            wrong, barHits,
        )
        return bells.copy(touchCounts = counts, touchShape = shape)
    }

    /**
     * The slips with the space bar by place. A log without letters says that a space was missed, not after
     * which row, so the rows' rates are raised to the level of all [missed] ones.
     */
    private fun spacePlaces(p: SlipFit.Places, missed: Rate): SpacePlaces {
        val chances = p.spaces.mapValues { (row, n) -> n + (p.missedAfter[row] ?: 0) }
        val known = p.missedAfter.values.sum().toDouble() / maxOf(1, chances.values.sum())
        val raise = if (missed.fromData && known > 0) missed.rate / known else 1.0
        val extra = p.extraAfter.values.sum().toDouble() / maxOf(1, p.letters.values.sum())
        return SpacePlaces(
            letterForSpace = p.letterForSpace.toMap(),
            spaceForLetter = p.spaceForLetter.toMap(),
            missedAfter = chances.mapValues { (row, of) ->
                Rate.of(p.missedAfter[row] ?: 0, of, missed.rate).let { if (it.fromData) it.copy(rate = minOf(1.0, it.rate * raise)) else it }
            },
            extraAfter = p.letters.mapValues { (row, of) -> Rate.of(p.extraAfter[row] ?: 0, of, extra) },
        )
    }

    private fun levels(name: (Press) -> String) = presses.groupBy(name).filterValues { it.size >= MIN_LEVEL }

    /**
     * The simulator only knows the standard layout and row spacing. Resume at the next unmarked key (all keys in old
     * logs), starting a new run so neither movements nor slip sequences bridge the skipped keys.
     */
    private fun standardRuns(events: List<Map<String, Any?>>): List<List<Map<String, Any?>>> = buildList {
        var start = 0
        for ((i, ev) in events.withIndex()) {
            if (ev.str("e") != "key") continue
            if (ev["large"] == true || ev["stretched"] == true) {
                if (start in 0 until i) add(events.subList(start, i))
                start = -1
            } else if (start < 0) start = i
        }
        if (start in events.indices) add(events.subList(start, events.size))
    }

    private fun walk(events: List<Map<String, Any?>>) {
        var prev: Prev? = null
        for (ev in events) {
            val t = ev.num("t")?.toLong() ?: continue
            minT = min(minT, t); maxT = maxOf(maxT, t)
            when (ev.str("e")) {
                "key" -> { keyEvents++; prev = key(ev, t, prev) }
                "gap" -> gaps++
                "slow_key" -> slowKeys++
            }
        }
    }

    /** Notes a key event and returns where the finger now is. */
    private fun key(ev: Map<String, Any?>, t: Long, prev: Prev?): Prev? {
        if (ev.str("mode") != "ALPHA") return null
        val k = ev.str("k") ?: return null
        if (k in SlipEvents.KEY_CLASSES) return anonKey(ev, k, t, prev)
        val c = k.singleOrNull()?.lowercaseChar()
        val layout = c?.let { layoutOf[it] }
        val recent = prev?.takeIf { t - it.t in 0..MOVE_WINDOW_MS }
        if (c != null && layout != null) {
            val kb = layouts.getValue(layout)
            val pos = kb.center(c)!!
            val from = recent?.takeIf { it.layout == layout }
            val move = from?.let { pos.first - it.pos.first to pos.second - it.pos.second }
            when (from?.kind) {
                Kind.LETTER -> interval(Moves.distance(hypot(move!!.first, move.second)), t - from.t)
                Kind.SPACE -> interval(FROM_SPACE, t - from.t)
                else -> Unit
            }
            val dx = ev.num("dx")
            val dy = ev.num("dy")
            val press = if (dx == null || dy == null) null else Press(layout, c, kb.slot(c)!!, dx, dy, ev.num("hold")?.toInt(), move).also { presses += it }
            if (prev?.kind == Kind.LETTER && prev.afterLetter) prev.press?.inside = true
            return Prev(pos, layout, t, Kind.LETTER, press, afterLetter = prev?.kind == Kind.LETTER)
        }
        val layoutNow = prev?.layout ?: return null
        // After a press without its letter (#336) the layout is not known: a key of the keyboard's own
        // (MODE_NUM, LANG, CURSOR_LEFT...) only ends the move, as in a full log.
        val kb = layouts[layoutNow] ?: return when (k) {
            "SPACE" -> anonKey(ev, "space", t, prev)
            "DELETE" -> anonKey(ev, "delete", t, prev)
            else -> null
        }
        return when (k) {
            "SPACE" -> {
                if (recent?.kind == Kind.LETTER) interval(TO_SPACE, t - recent.t)
                Prev(kb.space, layoutNow, t, Kind.SPACE)
            }
            "DELETE" -> Prev(kb.delete, layoutNow, t, Kind.DELETE)
            else -> null
        }
    }

    /**
     * A key of a log without letters: a `letter` with its row, or `space` / `delete`. The finger's
     * place is unknown, so only the times between keys are noted, not how far it moved.
     */
    private fun anonKey(ev: Map<String, Any?>, k: String, t: Long, prev: Prev?): Prev? {
        val recent = prev?.takeIf { t - it.t in 0..MOVE_WINDOW_MS }
        return when (k) {
            "letter" -> {
                when (recent?.kind) {
                    Kind.LETTER -> interval(LETTERS, t - recent.t)
                    Kind.SPACE -> interval(FROM_SPACE, t - recent.t)
                    else -> Unit
                }
                val slot = anonSlot(ev.str("row"))
                val dx = ev.num("dx")
                val dy = ev.num("dy")
                if (slot != null && dx != null && dy != null) presses += Press(ANON, ANON_KEY, slot, dx, dy, ev.num("hold")?.toInt(), null)
                Prev(0.0 to 0.0, ANON, t, Kind.LETTER)
            }
            "space" -> {
                if (recent?.kind == Kind.LETTER) interval(TO_SPACE, t - recent.t)
                Prev(0.0 to 0.0, ANON, t, Kind.SPACE)
            }
            "delete" -> Prev(0.0 to 0.0, ANON, t, Kind.DELETE)
            else -> null
        }
    }

    private fun interval(name: String, ms: Long) {
        if (ms in 1..SlipFit.MAX_INTERVAL_MS) intervals.getOrPut(name) { ArrayList() } += ms
    }

    private fun holds(): Map<String, Timing> {
        val byMove = presses.filter { it.hold != null && it.layout != ANON }.groupBy { p ->
            Moves.name(p.move).let { if (it == Moves.START || it == Moves.SAME) it else Moves.distance(hypot(p.move!!.first, p.move.second)) }
        }
        return byMove.filterValues { it.size >= MIN_TIMING }.mapValues { (_, ps) -> timing(ps.map { it.hold!!.toLong() }) } +
            ("all" to timing(presses.mapNotNull { it.hold?.toLong() }))
    }

    /**
     * The shift along the direction of travel per key width travelled: a least-squares line through
     * the fitted shifts of the moves ([moves]), each at its direction and typical length.
     */
    private fun overshoot(moves: Map<String, Offset>): Double {
        var num = 0.0
        var den = 0.0
        for ((name, o) in moves) {
            val parts = name.split('/')
            if (parts.size != 2) continue
            val angle = SECTOR_ANGLES.getValue(parts[0])
            val travel = min(TYPICAL_TRAVEL.getValue(parts[1]), TypistModel.MAX_TRAVEL)
            val along = o.mx * kotlin.math.cos(angle) + o.my * kotlin.math.sin(angle)
            num += o.n * along * travel
            den += o.n * travel * travel
        }
        return if (den == 0.0) 0.0 else num / den
    }

    private fun source(slips: SlipFit.Result): Map<String, Any?> {
        fun day(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneOffset.UTC).toLocalDate().toString()
        return linkedMapOf(
            "from" to if (minT == Long.MAX_VALUE) null else day(minT),
            "to" to if (maxT == Long.MIN_VALUE) null else day(maxT),
            "keyEvents" to keyEvents,
            "letterPresses" to slips.letters,
            "touchPoints" to presses.size,
            "touchPointsByLayout" to presses.groupingBy { it.layout }.eachCount().toSortedMap(),
            "spaces" to slips.spaces,
            "words" to slips.words,
            "slowKeys" to slowKeys,
            "multiEditChanges" to slips.otherChanges,
        )
    }

    /** Offsets fitted with [KeyNormal]: keys 1 width apart across, rows [keyHeight] widths apart down. */
    private class Offsets(val keyHeight: Double) {
        fun of(ps: List<Press>): Offset = ofPairs(ps.map { it.dx to it.dy })

        fun ofPairs(xy: List<Pair<Double, Double>>): Offset {
            val fx = KeyNormal.fit(xy.map { it.first }.toDoubleArray(), 1.0)
            val fy = KeyNormal.fit(xy.map { it.second }.toDoubleArray(), keyHeight)
            return Offset(xy.size, fx.mean, fy.mean, fx.sd, fy.sd, correlation(xy))
        }
    }

    companion object {
        /** Presses a key, place or row needs for its own offsets; fewer fall back to the next level. */
        const val MIN_LEVEL = 40
        const val MIN_MOVE = 30
        const val MIN_TIMING = 20
        /** A press within this time of the previous key moved from it. */
        const val MOVE_WINDOW_MS = 1500L
        const val TO_SPACE = "toSpace"
        const val FROM_SPACE = "fromSpace"
        /** Letter to letter in a log without letters: how far apart the keys were is unknown. */
        const val LETTERS = "letters"
        /** The layout and key of a press in a log without letters (#336). */
        const val ANON = "anon"
        const val ANON_KEY = '?'
        private val DISTANCES = setOf(Moves.SAME, "near", "mid", "far", LETTERS)

        /** The place a logged row stands for: that row out of three; its column is not known (the press is in no group). */
        fun anonSlot(row: String?): SimKeyboard.Slot? {
            val r = listOf("top", "middle", "bottom").indexOf(row).takeIf { it >= 0 } ?: return null
            return SimKeyboard.Slot(r, 1, 3, 3)
        }
        private val SECTOR_ANGLES = listOf("E", "SE", "S", "SW", "W", "NW", "N", "NE")
            .mapIndexed { i, s -> s to i * Math.PI / 4 }.toMap()
        /** A typical length (key widths) of each move class of [Moves.distance]. */
        private val TYPICAL_TRAVEL = mapOf("near" to 1.0, "mid" to 2.5, "far" to 4.5)

        // Priors where the logs hold too few events: the guessed "normal" typist's numbers.
        const val PRIOR_LOST = 0.004
        const val PRIOR_SPACE = 0.002
        private val PRIORS = mapOf(
            SlipKind.NEIGHBOUR to 0.0, SlipKind.OTHER_SUBSTITUTION to 0.0, SlipKind.OMISSION to PRIOR_LOST,
            SlipKind.DOUBLING to 0.003, SlipKind.INSERTION to 0.001, SlipKind.TRANSPOSITION to 0.001,
        )

        /**
         * The logs in the `*.jsonl` files under [dir], as their parsed events; lines that do not parse
         * are skipped. A log is one file, or a file and the ones that go on with it: the app cuts a
         * file that grows past [DebugLog.MAX_FILE_BYTES] and starts the next with the next event, in
         * the same session, so a correction in one file may be undone or edited in the next.
         *
         * Every file starts with `log_start` (phone and app version) and nothing else marks a new
         * session, so the next file in path order (`<install>/<day>/<name>`, names by time) goes on
         * with a file only when that file is past the size limit, the next starts no earlier than it
         * ended and both name the same phone and app version. Any other file is a new log. The other
         * cut, by an upload when the keyboard hides, comes after the keyboard dropped its undo and
         * finished the text it learns from (AutocorrectSession.reset, FinalEditLearner.finish): nothing
         * after it can take back or change a word before it.
         *
         * A file goes on with one in the same folder above its day's folder only: logs from the relay
         * are kept as `<level>/<installId>/<day>/<file>` (#336), and the scrubbed `log_start` names only
         * the maker and the Android version, so two phones alike would otherwise be joined.
         */
        fun readLogs(dir: File): List<List<Map<String, Any?>>> {
            require(dir.isDirectory) { "$dir is not a directory" }
            val logs = ArrayList<MutableList<Map<String, Any?>>>()
            var full = false
            var owner: File? = null
            for (f in dir.walkTopDown().filter { it.isFile && it.name.endsWith(".jsonl") }.sortedBy { it.path }) {
                val events = f.readLines(Charsets.UTF_8).mapNotNull(::parseLine)
                val sameOwner = f.parentFile?.parentFile == owner
                if (full && sameOwner && goesOn(logs.last(), events)) logs.last() += events else logs += events.toMutableList()
                full = f.length() > DebugLog.MAX_FILE_BYTES
                owner = f.parentFile?.parentFile
            }
            return logs
        }

        /** Whether the file of [next] goes on with [log] after a cut at the size limit: see [readLogs]. */
        private fun goesOn(log: List<Map<String, Any?>>, next: List<Map<String, Any?>>): Boolean {
            val start = next.firstOrNull()?.takeIf { it.str("e") == LOG_START } ?: return false
            val before = log.lastOrNull { it.str("e") == LOG_START } ?: return false
            val ended = log.lastOrNull()?.num("t")?.toLong() ?: return false
            val began = start.num("t")?.toLong() ?: return false
            return began >= ended && start - "t" == before - "t"
        }

        private const val LOG_START = "log_start"

        /**
         * The logs of [logs] ([readLogs]) that may be used for the model: those begun under a consent that names it
         * ("forModel", DebugLog). A log sent under an older text is not used (#1179).
         */
        fun agreed(logs: List<List<Map<String, Any?>>>): List<List<Map<String, Any?>>> =
            logs.filter { it.firstOrNull()?.let { start -> start["e"] == LOG_START && start["forModel"] == true } == true }

        @Suppress("UNCHECKED_CAST")
        fun parseLine(line: String): Map<String, Any?>? =
            if (line.isBlank()) null else runCatching { Json.parse(line) as? Map<String, Any?> }.getOrNull()

        fun correlation(xy: List<Pair<Double, Double>>): Double {
            val n = xy.size
            if (n < 2) return 0.0
            val mx = xy.sumOf { it.first } / n
            val my = xy.sumOf { it.second } / n
            val cov = xy.sumOf { (it.first - mx) * (it.second - my) }
            val vx = xy.sumOf { (it.first - mx) * (it.first - mx) }
            val vy = xy.sumOf { (it.second - my) * (it.second - my) }
            return if (vx == 0.0 || vy == 0.0) 0.0 else cov / sqrt(vx * vy)
        }

        fun timing(ms: List<Long>): Timing {
            val sorted = ms.filter { it > 0 }.sorted()
            if (sorted.isEmpty()) return Timing(0, 0.0, 0.0, 0.0, 0.0, 0.0)
            val logs = sorted.map { ln(it.toDouble()) }
            val mu = logs.average()
            val sigma = sqrt(logs.sumOf { (it - mu) * (it - mu) } / logs.size)
            fun q(p: Double) = sorted[min(sorted.lastIndex, (p * sorted.size).toInt())].toDouble()
            return Timing(sorted.size, mu, sigma, q(0.1), q(0.5), q(0.9))
        }
    }
}
