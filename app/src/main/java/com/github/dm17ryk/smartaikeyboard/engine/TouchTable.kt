package com.github.dm17ryk.smartaikeyboard.engine

import java.util.Locale
import kotlin.math.sqrt

/**
 * Where a [TouchTable] was counted (#1179): the page's own language ([lang]), its letter [layout] and the rows drawn
 * ([rows], lower case), whether that page has capitals, so Shift ([cased], as its layout says: never told from the letters), on a tablet or a phone, upright or [sideways]. [keys] is how the letter keys were drawn: the
 * simulator's fit takes [Keys.STANDARD] only, as it does with logs (`large`, `stretched`). [standardAcross]: on large keys, the
 * keys in the widest row of the standard layout, which the wider ones are measured against; a table read from a file has none.
 */
data class TouchPlace(val lang: String, val layout: String, val rows: List<String>, val cased: Boolean, val tablet: Boolean, val sideways: Boolean, val keys: Keys = Keys.STANDARD, val standardAcross: Int? = null) {
    enum class Keys(val id: String) { STANDARD("standard"), LARGE("large"), STRETCHED("stretched") }

    /** What the table is kept under; made once, as it is looked up at each key press. */
    val id: String = listOf(layout, if (tablet) "tablet" else "phone", if (sideways) "sideways" else "upright", keys.id, if (cased) "cased" else "caseless", rows.joinToString(" ")).joinToString("\t")

    /**
     * Which keys are neighbours: by key centres as drawn, as [com.github.dm17ryk.smartaikeyboard.debug.WordFree.slip] and the
     * simulator tell it. A tablet and large keys have Shift and Delete as wide as a letter. Stretched rows are taken as far
     * apart as usual: a key above or below is still the next one (#514).
     */
    val geometry: KeyGeometry by lazy {
        val letters = rows.map { row -> row.map(Char::toString) }
        if (keys == Keys.LARGE && standardAcross != null) KeyGeometry.large(letters, cased, standardAcross)
        else KeyGeometry(letters, cased, edgeKeysAsLetters = tablet || keys == Keys.LARGE)
    }

    fun holds(ch: Char): Boolean = rows.any { ch in it }
}

/**
 * How one person hits the keys in one [TouchPlace] (#1179): counts only. No word, no order of keys, no time of day,
 * no app. It corrects nothing: what the corrector uses of the touches stays in [PersonalModel.touchOffset], learned
 * from finished words only and without a spread. This one is for the page "My typing", and so that the typing
 * simulator can be fitted from it. So it follows the definitions of the simulator's fit:
 * - a press is a tap on a letter key, counted on the key that was hit, with its [Touch] from that key's centre in key
 *   widths (both ways);
 * - slips are those of [com.github.dm17ryk.smartaikeyboard.debug.WordFree.slip];
 * - a time between two letters counts up to [MAX_INTERVAL_MS].
 *
 * Not safe for threads: [com.github.dm17ryk.smartaikeyboard.store.TypingCounts] guards it.
 */
class TouchTable(val place: TouchPlace, var since: Long) {

    /** One letter key. The sums give the mean and the spread of the touch. */
    class Key {
        var presses = 0.0
        var sumX = 0.0
        var sumY = 0.0
        var sumXX = 0.0
        var sumYY = 0.0
        var sumXY = 0.0
        /** The letter was meant, and nothing was typed for it. */
        var lost = 0.0
        /** The key gave its letter twice where one was meant. */
        var doubled = 0.0
        /** This key was hit, and the neighbour was meant: how often. */
        val meant = HashMap<Char, Double>()

        val meanX: Double get() = sumX / presses
        val meanY: Double get() = sumY / presses
        val spreadX: Double get() = sqrt((sumXX / presses - meanX * meanX).coerceAtLeast(0.0))
        val spreadY: Double get() = sqrt((sumYY / presses - meanY * meanY).coerceAtLeast(0.0))

        internal fun numbers() = doubleArrayOf(presses, sumX, sumY, sumXX, sumYY, sumXY, lost, doubled)

        internal fun add(n: DoubleArray) {
            presses += n[0]; sumX += n[1]; sumY += n[2]; sumXX += n[3]; sumYY += n[4]; sumXY += n[5]; lost += n[6]; doubled += n[7]
        }

        internal fun halve() {
            presses /= 2; sumX /= 2; sumY /= 2; sumXX /= 2; sumYY /= 2; sumXY /= 2; lost /= 2; doubled /= 2
            meant.entries.forEach { it.setValue(it.value / 2) }
            meant.values.removeAll { it < LEAST }
        }
    }

    /** When it was last typed in, as a running number of [com.github.dm17ryk.smartaikeyboard.store.TypingCounts]; 0: not since the last save. Never stored. */
    var used = 0L

    val keys = HashMap<Char, Key>()

    /** Times from one letter to the next, in the classes of [SPEED_EDGES_MS]. */
    val speed = DoubleArray(SPEED_EDGES_MS.size)

    /** Words finished, and those of them the keyboard put right and the person left so. */
    var words = 0.0
    var putRight = 0.0

    var spaces = 0.0
    /** A letter was typed where the space bar was meant, the other way round, and a space that was lost. */
    var letterForSpace = 0.0
    var spaceForLetter = 0.0
    var missedSpace = 0.0

    val presses: Double get() = keys.values.sumOf { it.presses }

    private fun key(ch: Char) = keys.getOrPut(ch) { Key() }

    fun press(ch: Char, dx: Float, dy: Float) {
        val x = dx.toDouble()
        val y = dy.toDouble()
        key(ch).run { presses += 1; sumX += x; sumY += y; sumXX += x * x; sumYY += y * y; sumXY += x * y }
    }

    fun interval(ms: Long) {
        if (ms !in 1..MAX_INTERVAL_MS) return
        speed[SPEED_EDGES_MS.indexOfFirst { ms <= it }] += 1.0
    }

    /** [hit] was pressed where its neighbour [meant] was wanted. */
    fun missed(hit: Char, meant: Char) { key(hit).meant.merge(meant, 1.0, Double::plus) }

    fun lost(ch: Char) { key(ch).lost += 1 }

    fun doubled(ch: Char) { key(ch).doubled += 1 }

    /** Adds what [other], a table of the same place, counted. */
    fun add(other: TouchTable) {
        since = minOf(since, other.since)
        used = maxOf(used, other.used)
        for ((ch, k) in other.keys) key(ch).run { add(k.numbers()); k.meant.forEach { (c, n) -> meant.merge(c, n, Double::plus) } }
        for (i in speed.indices) speed[i] += other.speed[i]
        words += other.words; putRight += other.putRight; spaces += other.spaces
        letterForSpace += other.letterForSpace; spaceForLetter += other.spaceForLetter; missedSpace += other.missedSpace
    }

    /**
     * Halves every count once the table is past [MAX_PRESSES], so it follows the person. The whole table at once:
     * a key alone would no longer fit with what its neighbours counted for it.
     */
    fun fade() {
        while (presses > MAX_PRESSES) {
            keys.values.forEach(Key::halve)
            for (i in speed.indices) speed[i] /= 2.0
            words /= 2; putRight /= 2; spaces /= 2; letterForSpace /= 2; spaceForLetter /= 2; missedSpace /= 2
        }
    }

    // ---------------------------------------------------------------- what the page says

    /** How often [key] was meant ([of]) and a neighbour hit in its place ([missed]); [by]: the neighbours hit, the most often first. */
    class Miss(val key: Char, val of: Double, val missed: Double, val by: List<Pair<Char, Double>>) {
        val share: Double get() = missed / of
    }

    /** Every key meant at least [MIN_PRESSES] times; of a key with fewer nothing is said. */
    fun misses(): List<Miss> = place.rows.flatMap { it.toList() }.mapNotNull { ch ->
        val by = keys.mapNotNull { (hit, k) -> k.meant[ch]?.let { hit to it } }.sortedWith(compareBy({ -it.second }, { it.first }))
        val missed = by.sumOf { it.second }
        val own = keys[ch]
        val of = (own?.presses ?: 0.0) - (own?.meant?.values?.sum() ?: 0.0) + missed
        if (of < MIN_PRESSES) null else Miss(ch, of, missed, by)
    }

    /** The share of the presses that hit the key that was meant, as far as the corrections show; null with too few. */
    fun hitShare(): Double? = presses.takeIf { it >= MIN_TOTAL }?.let { all -> (1 - keys.values.sumOf { it.meant.values.sum() } / all).coerceIn(0.0, 1.0) }

    /** The class of the middle time between two letters, as letters a minute (from, to); to is null for the fastest. Null with too few. */
    fun lettersPerMinute(): Pair<Int, Int?>? {
        val all = speed.sum()
        if (all < MIN_TOTAL) return null
        var seen = 0.0
        val i = speed.indices.first { seen += speed[it]; seen >= all / 2 }
        return 60_000 / SPEED_EDGES_MS[i] to if (i == 0) null else 60_000 / SPEED_EDGES_MS[i - 1]
    }

    /** Which way from the key [from] the key [to] lies, as the eye sees the keyboard. */
    fun direction(from: Char, to: Char): Direction? {
        val a = place.rows.indexOfFirst { from in it }
        val b = place.rows.indexOfFirst { to in it }
        return when {
            a < 0 || b < 0 || from == to -> null
            b > a -> Direction.DOWN
            b < a -> Direction.UP
            else -> if (place.rows[a].indexOf(to) > place.rows[a].indexOf(from)) Direction.RIGHT else Direction.LEFT
        }
    }

    enum class Direction { LEFT, RIGHT, UP, DOWN }


    // ---------------------------------------------------------------- as text

    private fun write(out: StringBuilder) {
        fun line(tag: String, vararg n: Double) = out.append(tag).append('\t').append(n.joinToString("\t", transform = ::short)).append('\n')
        out.append("T\t").append(place.id).append('\t').append(since).append('\n')
        line("W", words, putRight, spaces, letterForSpace, spaceForLetter, missedSpace)
        line("V", *speed)
        for ((ch, k) in keys.toSortedMap()) {
            line("K\t$ch", *k.numbers())
            if (k.meant.isNotEmpty()) out.append("M\t").append(ch).append(k.meant.toSortedMap().entries.joinToString("") { "\t${it.key}${short(it.value)}" }).append('\n')
        }
    }

    companion object {
        /** As `SlipFit.MAX_INTERVAL_MS`: a longer time is a pause. */
        const val MAX_INTERVAL_MS = 1500L
        /** Broad classes: 600, 400, 300, 200, 150, 100, 60 and 40 letters a minute. */
        val SPEED_EDGES_MS = intArrayOf(100, 150, 200, 300, 400, 600, 1000, MAX_INTERVAL_MS.toInt())
        /** Presses past which the table is halved. */
        const val MAX_PRESSES = 20_000.0
        /** Under this many presses of a key the page says nothing of it (the simulator's fit asks for as many). */
        const val MIN_PRESSES = 40.0
        /** Presses the page needs to say a share or a speed for them all. */
        const val MIN_TOTAL = 200.0
        /** The most a language's tables take on the disk; the place used longest ago goes first. */
        const val MAX_BYTES = 20_000
        private const val LEAST = 0.25
        private const val HEADER = "typegrain-touch\t1"

        private fun short(v: Double): String =
            String.format(Locale.ROOT, "%.2f", v).trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it }

        /**
         * The tables of a language's file with the [fresh] ones added, the one used last first: as the file has them, but those
         * typed in since go to the front. One that only got a word of an earlier message keeps its turn.
         */
        fun merged(file: List<TouchTable>, fresh: List<TouchTable>): List<TouchTable> {
            val all = file.associateByTo(LinkedHashMap()) { it.place.id }
            for (t in fresh) all[t.place.id]?.add(t) ?: all.put(t.place.id, t)
            return all.values.sortedByDescending { it.used }
        }

        /** The [tables] of one language, the one used last first, as text at most [MAX_BYTES] long: what does not fit goes from the end. */
        fun encode(tables: Collection<TouchTable>): String {
            var kept = tables.toList()
            while (true) {
                val text = StringBuilder(HEADER).append('\n').also { out -> kept.forEach { it.write(out) } }.toString()
                if (kept.size <= 1 || text.toByteArray().size <= MAX_BYTES) return text
                kept = kept.dropLast(1)
            }
        }

        /** The tables of [lang] in [text]; a line that does not read is left out. */
        fun decode(lang: String, text: String): List<TouchTable> {
            val lines = text.lines()
            if (lines.firstOrNull() != HEADER) return emptyList()
            val tables = ArrayList<TouchTable>()
            var table: TouchTable? = null
            for (line in lines.drop(1)) {
                val f = line.split('\t')
                if (f[0] == "T") {
                    table = tableOf(lang, f)?.also { tables += it }
                    continue
                }
                val t = table ?: continue
                when (f[0]) {
                    "W" -> numbers(f.drop(1), 6)?.let { t.words = it[0]; t.putRight = it[1]; t.spaces = it[2]; t.letterForSpace = it[3]; t.spaceForLetter = it[4]; t.missedSpace = it[5] }
                    "V" -> numbers(f.drop(1), t.speed.size)?.copyInto(t.speed)
                    "K" -> f.getOrNull(1)?.singleOrNull()?.takeIf(t.place::holds)?.let { ch -> numbers(f.drop(2), 8)?.let { t.key(ch).add(it) } }
                    "M" -> f.getOrNull(1)?.singleOrNull()?.takeIf(t.place::holds)?.let { ch ->
                        for (m in f.drop(2)) m.drop(1).toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 && t.place.holds(m[0]) }?.let { t.key(ch).meant[m[0]] = it }
                    }
                }
            }
            return tables
        }

        private fun numbers(f: List<String>, n: Int): DoubleArray? =
            f.mapNotNull { it.toDoubleOrNull()?.takeIf(Double::isFinite) }.takeIf { it.size == n && f.size == n }?.toDoubleArray()

        private fun tableOf(lang: String, f: List<String>): TouchTable? {
            if (f.size != 8 || f[5] != "cased" && f[5] != "caseless") return null
            val keys = TouchPlace.Keys.entries.firstOrNull { it.id == f[4] } ?: return null
            val since = f[7].toLongOrNull() ?: return null
            return TouchTable(TouchPlace(lang, f[1], f[6].split(' '), f[5] == "cased", f[2] == "tablet", f[3] == "sideways", keys), since)
        }
    }
}