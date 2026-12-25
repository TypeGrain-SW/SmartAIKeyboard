package com.github.dm17ryk.smartaikeyboard.sound

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * How well recordings are cut (#696), counted: the app's own recorded key sounds joined into takes, so that it is known
 * where each sound is. Every other sound of a pack was used to choose the numbers in [FinerCuts]; the rest only checks
 * them. The tables are printed, and the counts may not get worse.
 *
 * Every run counts a part of the sounds only checked; with CUT_TABLE set in the environment all are counted, which
 * takes over a minute.
 */
class FinerCutsTableTest {
    private val packs = listOf("alien", "cough", "humor", "piggy", "real_keyboard", "real_toots", "say_letters")
    private val gaps = listOf(200, 100, 60, 30, 0)
    private val whole = System.getenv("CUT_TABLE") != null
    private val halves = if (whole) 0..1 else 1..1
    private val hisses = if (whole) listOf(0.0005, 0.004) else listOf(0.0005)
    private val rate = 48_000

    private class Sound(val name: String, val x: FloatArray)

    /** A take as the app cuts it: [cuts] found at the pauses, and [audio], cleaned, that all else works on. */
    private class Take(raw: FloatArray, rate: Int, val truth: List<Cut>, val strays: Set<Int> = emptySet()) {
        private val high = RecordingCleanup.highPassed(Pcm(raw, rate))
        val cuts = RecordingCleanup.findCuts(high, rate)
        val audio = RecordingCleanup.noiseGate(high, rate)
        val energy = DoubleArray(high.size + 1).also { for (i in high.indices) it[i + 1] = it[i] + high[i].toDouble() * high[i] }
    }

    /** How sounds came out: found alone, missed, split wrongly, joined with another. */
    private data class Count(val found: Int = 0, val missed: Int = 0, val split: Int = 0, val joined: Int = 0) {
        operator fun plus(o: Count) = Count(found + o.found, missed + o.missed, split + o.split, joined + o.joined)
        override fun toString() = "%4d %4d %4d %4d".format(found, missed, split, joined)
    }

    private fun sounds(pack: String, half: Int): List<Sound> =
        // One pack is not in every build (#695); as files they are all here.
        listOf("main", "full").map { File(TestData.moduleDir, "src/$it/assets/sound_packs/$pack") }.first { it.isDirectory }
            .listFiles { f -> f.name.endsWith(".wav") }!!.sortedBy { it.name }
            .filterIndexed { i, _ -> i % 2 == half }
            .map { f -> Wav.decode(f.readBytes())!!.also { assertEquals(rate, it.rate) }.let { Sound(f.name, it.samples) } }

    private fun take(parts: List<FloatArray>, gapMs: Int, hiss: Double, random: Random, strays: Set<Int> = emptySet()): Take {
        val edge = rate / 2
        val gap = gapMs * rate / 1000
        val x = FloatArray(2 * edge + parts.sumOf { it.size + gap })
        var at = edge
        val truth = parts.map { p ->
            p.copyInto(x, at)
            Cut(at, at + p.size).also { at += p.size + gap }
        }
        for (i in x.indices) x[i] += (random.nextGaussian() * hiss).toFloat()
        return Take(x, rate, truth, strays)
    }

    private fun judge(t: Take, cuts: List<Cut>): Count {
        fun shared(a: Cut, b: Cut): Double = (min(a.end, b.end)).let { e -> max(a.start, b.start).let { s -> if (e > s) t.energy[e] - t.energy[s] else 0.0 } }
        val own = cuts.map { c -> t.truth.indices.maxByOrNull { shared(c, t.truth[it]) }!!.takeIf { shared(c, t.truth[it]) > 0 } }
        fun holds(c: Cut, i: Int) = shared(c, t.truth[i]) > shared(t.truth[i], t.truth[i]) / 2
        return t.truth.indices.map { i ->
            val mine = cuts.indices.filter { own[it] == i }
            when {
                mine.size > 1 -> Count(split = 1)
                mine.isEmpty() -> if (cuts.any { holds(it, i) }) Count(joined = 1) else Count(missed = 1)
                t.truth.indices.any { it != i && holds(cuts[mine[0]], it) } -> Count(joined = 1)
                else -> Count(found = 1)
            }
        }.fold(Count(), Count::plus)
    }

    private fun rows(half: Int): Map<Pair<String, String>, Pair<Count, Count>> {
        val out = LinkedHashMap<Pair<String, String>, Pair<Count, Count>>()
        for (pack in packs) {
            val all = sounds(pack, half).map { it.x }
            for (hiss in hisses) {
                val takes = gaps.flatMap { gap -> all.chunked(12).map { "$gap ms" to take(it, gap, hiss, Random(gap + half * 1000L)) } } +
                    all.map { "alone" to take(listOf(it), 0, hiss, Random(5)) }
                for ((what, t) in takes) {
                    val (a, b) = out.getOrDefault(pack to what, Count() to Count())
                    out[pack to what] = a + judge(t, t.cuts) to b + judge(t, FinerCuts.split(t.audio, rate, t.cuts))
                }
            }
        }
        return out
    }

    private fun sum(rows: Map<Pair<String, String>, Pair<Count, Count>>, which: (Pair<String, String>) -> Boolean): Pair<Count, Count> =
        rows.filterKeys(which).values.fold(Count() to Count()) { (a, b), (c, d) -> a + c to b + d }

    @Test
    fun `cut finer finds far more of the quick sounds, and splits few that are one`() {
        for (half in halves) {
            val rows = rows(half)
            println("#696 ${if (half == 0) "sounds used to choose the numbers" else "sounds only checked"}: found missed split joined, today -> finer")
            for (what in gaps.map { "$it ms" } + "alone") sum(rows) { it.second == what }.let { (a, b) -> println("  %-14s %s  -> %s".format(what, a, b)) }
            for (pack in packs) sum(rows) { it.first == pack }.let { (a, b) -> println("  %-14s %s  -> %s".format(pack, a, b)) }
            val (today, finer) = sum(rows) { it.second != "alone" }
            assertTrue("$today -> $finer", finer.found > today.found * 1.7)
            // Coughs are two bursts each, which nothing but the user can tell from two sounds.
            val (_, others) = sum(rows) { it.first != "cough" }
            assertTrue("split wrongly, coughs aside: $others", others.split <= 0.05 * (others.found + others.split + others.joined))
        }
    }

    /** What was marked as stray: clicks caught of those there, and real sounds left out of those there. */
    private data class Left(val caught: Int = 0, val clicks: Int = 0, val wrong: Int = 0, val real: Int = 0) {
        operator fun plus(o: Left) = Left(caught + o.caught, clicks + o.clicks, wrong + o.wrong, real + o.real)
    }

    private fun left(t: Take): Left {
        val marked = FinerCuts.stray(t.audio, rate, t.cuts)
        return t.cuts.withIndex().fold(Left()) { sum, (i, c) ->
            val of = t.truth.indices.maxByOrNull { min(c.end, t.truth[it].end) - max(c.start, t.truth[it].start) }!!
            val m = if (i in marked) 1 else 0
            sum + if (of in t.strays) Left(m, 1) else Left(0, 0, m, 1)
        }
    }

    private fun click(random: Random, ms: Int): FloatArray {
        val n = ms * rate / 1000
        return FloatArray(n) { (random.nextGaussian() * exp(-4.0 * it / n)).toFloat() }
    }

    private fun FloatArray.times(by: Double) = FloatArray(size) { (this[it] * by).toFloat() }
    private fun loud(x: FloatArray) = RecordingCleanup.loudness(x, rate).toDouble()

    @Test
    fun `stray clicks are left out, real sounds hardly ever`() {
        for (half in halves) {
            val r = Random(77L + half)
            val packed = packs.associateWith { sounds(it, half) }
            val table = LinkedHashMap<String, Left>()
            fun add(what: String, t: Take) { table[what] = table.getOrDefault(what, Left()) + left(t) }
            for ((_, all) in packed) {
                val xs = all.map { it.x }
                xs.chunked(12).forEach { add("no click there", take(it, 250, 0.0005, r)) }
                val usual = xs.map(::loud).sorted()[xs.size / 2]
                for (db in listOf(-6, -12, -18, -24)) for (ms in if (whole) listOf(5, 9, 20, 42) else listOf(9)) for (at in listOf(0, 3)) {
                    val parts = xs.shuffled(r).take(8).toMutableList()
                    val c = click(r, ms)
                    parts.add(min(at, parts.size), c.times(usual * 10.0.pow(db / 20.0) / loud(c)))
                    add("a click $db dB", take(parts, 250, 0.0005, r, strays = setOf(min(at, parts.size - 1))))
                }
                repeat(if (whole) 4 else 1) { add("uneven, each 0 to 18 dB down", take(xs.take(12).map { it.times(10.0.pow(-r.nextDouble() * 18 / 20)) }, 250, 0.0005, r)) }
            }
            val keys = packed.getValue("real_keyboard")
            val (up, press) = keys.partition { it.name.startsWith("release") }
            add("key presses, their releases apart", take(press.zip(up).flatMap { (a, b) -> listOf(a.x, b.x) }, 250, 0.0005, r))
            add("key presses, their releases apart", take((press + up.take(2)).map { it.x }, 250, 0.0005, r))
            val every = packed.values.flatten().map { it.x }
            repeat(if (whole) 30 else 6) { add("mixed from all packs", take(every.shuffled(r).take(10), 250, 0.0005, r)) }
            repeat(if (whole) 20 else 4) { add("short clicks only", take(List(8) { click(r, 5 + r.nextInt(15)).times(0.3 * 10.0.pow(-r.nextDouble() * 14 / 20)) }, 250, 0.0005, r)) }

            println("#696 ${if (half == 0) "sounds used to choose the numbers" else "sounds only checked"}: clicks left out of those there, REAL SOUNDS WRONGLY LEFT OUT of those there")
            for ((what, n) in table) println("  %-36s %3d of %3d   %3d of %4d".format(what, n.caught, n.clicks, n.wrong, n.real))
            val all = table.values.fold(Left(), Left::plus)
            println("  %-36s %3d of %3d   %3d of %4d".format("all", all.caught, all.clicks, all.wrong, all.real))
            assertEquals("no click there, none left out", 0, table.getValue("no click there").wrong)
            assertEquals("short clicks that are all there is", 0, table.getValue("short clicks only").wrong)
            assertTrue("$all", all.wrong <= 0.005 * all.real)
            assertTrue("${table["a click -18 dB"]}", table.getValue("a click -18 dB").let { it.caught >= 0.85 * it.clicks })
        }
    }

    /**
     * Soft consonants spoken shortly between long loud letters, from the app's own letters: only the hiss of the
     * letters' names, as long and as loud as said. Which are left out as clicks is only shown: by length and loudness
     * alone nothing tells them from a click, and the page lets the user take them back.
     */
    @Test
    fun `soft consonants among loud letters`() {
        val r = Random(41)
        val all = (0..1).flatMap { sounds("say_letters", it) }.sortedBy { it.name }
        fun hiss(name: String, ms: Int) = all.first { it.name == name }.x.let { it.copyOf(min(it.size, ms * rate / 1000)) }
        val soft = listOf(hiss("l_0441.wav", 200), hiss("l_0444.wav", 270), hiss("l_0445.wav", 350))
        val usual = all.map { it.x.size }.sorted()[all.size / 2]
        val long = all.filter { it.x.size >= usual }.map { it.x }
        val level = long.map(::loud).sorted()[long.size / 2]
        println("#696 a soft s, f or h (Cyrillic) between eight long letters, LEFT OUT of those found (of ${if (whole) 15 else 3} there); by its loudness against theirs")
        for (db in if (whole) listOf(-6, -12, -15, -18, -24) else listOf(-6, -15)) {
            val cells = listOf(60, 90, 130, 0).map { ms ->
                var found = 0
                var out = 0
                for (s in soft) repeat(if (whole) 5 else 1) {
                    val middle = (s.size - ms * rate / 1000) / 2
                    val part = if (ms == 0) s else s.copyOfRange(middle, middle + ms * rate / 1000).also { p ->
                        val fade = rate / 100
                        for (i in 0 until fade) { p[i] *= i.toFloat() / fade; p[p.size - 1 - i] *= i.toFloat() / fade }
                    }
                    val parts = long.shuffled(r).take(8).toMutableList().also { it.add(4, part.times(level * 10.0.pow(db / 20.0) / loud(part))) }
                    val n = left(take(parts, 250, 0.0005, r, strays = setOf(4)))
                    found += n.clicks
                    out += n.caught
                    assertEquals("the letters around it stay", 0, n.wrong)
                }
                "%s: %2d of %2d".format(if (ms == 0) "whole" else "$ms ms", out, found)
            }
            println("  %d dB   %s".format(db, cells.joinToString("   ")))
        }
    }

    @Test
    fun `a minute is looked through in little memory`() {
        val x = FloatArray(60 * rate) { (0.3 * kotlin.math.sin(it / 20.0) * if (it % rate < rate / 5) 0.05 else 1.0).toFloat() }
        val cuts = listOf(Cut(0, x.size))
        repeat(3) { FinerCuts.dips(x, rate, cuts) }
        val before = allocated()
        val start = System.nanoTime()
        val dips = FinerCuts.dips(x, rate, cuts)
        val ms = (System.nanoTime() - start) / 1e6
        val mb = (allocated() - before) / 1e6
        println("#696 a minute at $rate Hz: ${dips.size} dips, %.0f ms, %.1f MB".format(ms, mb))
        assertTrue("${dips.size}", dips.size >= 59)
        assertTrue("$mb MB", mb < 12)
    }

    /** On the page this is on the main thread: by its first press, before anything is warm, and by later ones. */
    @Test
    fun `how long a minute of quick sounds takes to split`() {
        val r = Random(9)
        // Groups of three sounds, 30 ms apart in each: sixteen sounds are found, and there are dips in all of them.
        val x = FloatArray(60 * rate) { (r.nextGaussian() * 0.0005).toFloat() }
        for (g in 0 until 16) for (k in 0 until 3) for (i in 0 until rate / 2) {
            x[(g * 3.7 * rate).toInt() + rate / 4 + k * (rate / 2 + rate * 30 / 1000) + i] += (0.4 * kotlin.math.sin(i / 15.0)).toFloat()
        }
        val groups = SoundDraft.ofFiltered(Pcm(x, rate))
        assertEquals(16, groups.pieces.size)
        val oneSound = SoundDraft.ofFiltered(Pcm(FloatArray(60 * rate) { (0.4 * kotlin.math.sin(it / 15.0) * if (it % (rate / 5) < rate * 17 / 100) 1.0 else 0.08).toFloat() }, rate))
        assertTrue(oneSound.noPause)
        for ((what, d) in listOf("with pauses" to groups, "without any" to oneSound)) {
            val times = List(12) {
                val start = System.nanoTime()
                assertEquals(RecordingCleanup.MAX_PIECES, d.finer().draft.pieces.size)
                (System.nanoTime() - start) / 1e6
            }
            println("#696 Split all up, a minute at $rate Hz $what: first %.1f ms, then %.1f ms in the middle, %.1f at most".format(times[0], times.drop(1).sorted()[5], times.drop(1).max()))
        }
    }

    /** The bytes this thread has allocated; by name, as Android's own classes, which tests compile against, lack it. */
    private fun allocated(): Long {
        val bean = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        return Class.forName("com.sun.management.ThreadMXBean").getMethod("getThreadAllocatedBytes", Long::class.java).invoke(bean, Thread.currentThread().id) as Long
    }

    @Test
    fun `made-up sounds - syllables without pauses, a click first, thirty, four long ones`() {
        fun syllables(n: Int, dip: Double): FloatArray {
            val len = rate * 180 / 1000
            return FloatArray(n * len) { i ->
                val env = dip + (1 - dip) * (0.5 - 0.5 * kotlin.math.cos(2 * Math.PI * (i % len) / len))
                (0.4 * env * kotlin.math.sin(2 * Math.PI * (300 + 40 * (i / len)) * i / rate)).toFloat()
            }
        }
        fun cut(parts: List<FloatArray>, gap: Int = 250) = take(parts, gap, 0.0005, Random(1))
        val deep = cut(listOf(syllables(8, 0.05)))
        println("#696 8 syllables with deep dips, no pause: ${deep.cuts.size} -> ${FinerCuts.split(deep.audio, rate, deep.cuts).size}")
        assertEquals(1, deep.cuts.size)
        assertEquals(8, FinerCuts.split(deep.audio, rate, deep.cuts).size)
        val shallow = cut(listOf(syllables(8, 0.5)))
        assertEquals("a voice's flutter is no dip", 1, FinerCuts.split(shallow.audio, rate, shallow.cuts).size)

        val first = cut(listOf(click(Random(2), 9).times(0.02)) + List(6) { syllables(1, 0.1) })
        assertEquals(7, first.cuts.size)
        assertEquals("the click before the first sound", setOf(0), FinerCuts.stray(first.audio, rate, first.cuts))

        val thirty = cut(List(30) { syllables(1, 0.1) })
        assertEquals("the most a pack takes", RecordingCleanup.MAX_PIECES, thirty.cuts.size)
        assertEquals(emptySet<Int>(), FinerCuts.stray(thirty.audio, rate, thirty.cuts))

        val long = cut(List(4) { k -> FloatArray(rate * 3 / 2) { (0.3 * kotlin.math.sin(2 * Math.PI * (200 + 50 * k) * it / rate)).toFloat() } })
        assertEquals(4, long.cuts.size)
        assertEquals("steady sounds stay whole", long.cuts, FinerCuts.split(long.audio, rate, long.cuts))
    }
}
