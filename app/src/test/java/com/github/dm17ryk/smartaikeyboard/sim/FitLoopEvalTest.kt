package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.sim.TypingSimulator.Slip.Kind
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The fit's own check (#1132). A typist whose touch has a known shape types, what it does is written down as
 * Debug mode logs it, and the log is fitted: the fit should give the shape back, and a typist from that fit should
 * hit as many wrong keys. `FIT_LOOP=<number of seeds>`; two seeds are about as many presses as the owner's logs.
 *
 * It is logged in three ways: as if every wrong word had been put right in the end, as if only the words that the keyboard
 * corrects had been, and as if a wrong word had been put right every second time. How it was in a real log nobody knows.
 *
 * It is typed on the keys as the phone draws them and logged with the phone's rounding, and fitted with the layouts that
 * `fitTypist` takes: a fit that has other keys in mind, or reads a rounded place on the wrong key, does not give the shape back.
 */
class FitLoopEvalTest {

    /** Touches where they really landed for the key aimed at, by row, whatever key they hit; keys at the ends of a row left out across. */
    private class Truth {
        val across = List(3) { DoubleArray(TouchUnfold.SPAN) }
        val along = List(3) { DoubleArray(TouchUnfold.SPAN) }
    }

    /** [by], with every touch noted in [truth]. */
    private class Watched(private val by: SimTypist, private val keyboard: SimKeyboard, private val truth: Truth) : SimTypist by by {
        override fun pressKey(ch: Char): Touches = by.pressKey(ch).also { t ->
            val (x, y) = t.primary ?: return@also
            val (cx, cy) = keyboard.center(ch)!!
            val slot = keyboard.slot(ch)!!
            if (slot.col in 1 until slot.cols - 1) truth.across[slot.row][TouchUnfold.bin((x - cx) / keyboard.keyWidth(ch)!!)]++
            truth.along[slot.row][TouchUnfold.bin((y - cy) / SimKeyboard.ROW_HEIGHT)]++
        }
    }

    private class Typing {
        val truth = Truth()
        val logs = List(LOGGED.size) { ArrayList<Map<String, Any?>>() }
        var letters = 0
        val wrong = HashMap<String, Int>()
        /** The space bar hit for a letter of the lowest row, at any place in a word and inside one. */
        var bar = 0
        var barInside = 0
        /** Wrong keys beside the right one, a letter. */
        val rate get() = wrong.values.sum().toDouble() / letters
        override fun toString() = "wrong keys %.4f a letter (%s)".format(Locale.ROOT, rate, wrong.toSortedMap().entries.joinToString { "%s %.4f".format(Locale.ROOT, it.key, it.value.toDouble() / letters) })
    }

    /** The keys of [lang] where DynamicKeyboardView draws them: Shift and Delete as wide as a letter (#1026). Not from [SimTools.phoneLayouts], which is checked with it. */
    private fun drawn(lang: SimLanguage) = SimKeyboard(TestData.letterRows(lang.code), TestData.shiftKey(lang.code), edgeKeysAsLetters = true)

    /** A number as DebugLog writes it. */
    private fun logged(x: Float) = Math.round(x.toDouble() * 100) / 100.0

    /** [mendedOnly]: only the first of the logs, for which no corrector is needed. */
    private fun type(m: TypistModel, lang: SimLanguage, seeds: Iterable<Int>, log: Boolean = true, mendedOnly: Boolean = false): Typing {
        val out = Typing()
        var t = 1_796_000_000_000L
        val keyboard = drawn(lang)
        val chance = Random(SEED)
        for (seed in seeds) {
            val typist = Watched(FittedTypist(keyboard, m, Random(seed), lang.code), keyboard, out.truth)
            for (sentence in lang.sentences.take(SENTENCES)) {
                val typed = TypingSimulator.type(sentence, keyboard, typist)
                out.letters += sentence.count { keyboard.center(it) != null }
                for (s in typed.slips) if (s.kind == Kind.SUBSTITUTED && s.got.single() in keyboard.neighbours(s.intended)) {
                    val (x0, y0) = keyboard.center(s.intended)!!
                    val (x1, y1) = keyboard.center(s.got.single())!!
                    out.wrong.merge(if (y1 < y0) "above" else if (y1 > y0) "below" else if (x1 < x0) "left" else "right", 1, Int::plus)
                }
                val words = sentence.split(' ').filter { it.isNotEmpty() }
                for (s in typed.slips) if (s.kind == Kind.SPACE_FOR_LETTER && keyboard.slot(s.intended)!!.row == 2) {
                    out.bar++
                    if (words[s.word].drop(1).dropLast(1).contains(s.intended)) out.barInside++
                }
                if (!log) continue
                val events = ArrayList<Map<String, Any?>>()
                for (s in typed.strokes) {
                    t += 250
                    when (s) {
                        is Stroke.Letter -> s.touch?.let { events += mapOf("e" to "key", "k" to s.text.lowercase(), "mode" to "ALPHA", "dx" to logged(it.dx), "dy" to logged(it.dy), "hold" to 80.0, "t" to t.toDouble()) }
                        Stroke.Space -> events += mapOf("e" to "key", "k" to "SPACE", "mode" to "ALPHA", "t" to t.toDouble())
                        else -> Unit
                    }
                }
                val meant = TypingSimulator.words(sentence)
                val raw = TypingSimulator.words(TypingSimulator.replay(typed.strokes, lang.corrector, false).text)
                val corrected = if (mendedOnly) emptyList() else TypingSimulator.align(meant, TypingSimulator.words(TypingSimulator.replay(typed.strokes, lang.corrector, true).text))
                val groups = together(meant, raw).map { g ->
                    val right = g.meant.joinToString(" ") { meant[it] }
                    val byKeyboard = if (mendedOnly || g.meant.isEmpty()) null else g.meant.map { corrected[it] }.takeIf { null !in it }?.joinToString(" ")
                    g.typed to if (mendedOnly) listOf(right) else listOf(right, byKeyboard ?: g.typed, if (chance.nextBoolean()) right else g.typed)
                }
                for ((n, to) in (if (mendedOnly) out.logs.take(1) else out.logs).withIndex()) {
                    // Each word's event comes right after its own keys, as in a log: its touches are found by them.
                    var next = 0
                    fun keysTo(space: Boolean) { while (next < events.size) { to += events[next]; if (events[next++]["k"] == "SPACE" && space) break } }
                    for ((before, fixed) in groups) {
                        if (before.isEmpty()) continue
                        repeat(before.count { it == ' ' } + 1) { keysTo(space = true) }
                        // Typed with nothing meant by it: no word to compare it with.
                        val kept = fixed[n].ifEmpty { before }
                        to += mapOf("e" to "word", "typed" to bare(before), "committed" to bare(kept), "corrected" to (before != kept), "t" to t.toDouble())
                    }
                    keysTo(space = false)
                    to += mapOf("e" to "text", "t" to t.toDouble())
                }
            }
        }
        return out
    }

    @Test
    fun `a typist that often misses up and down as well comes back from a log as the phone writes it`() {
        // The fit the limits below were set with: one draw of typing, so any other rounding of its rates is another draw.
        val m = SimTypists.modelOf20261231
        val lang = SimLanguage.load("ru")
        val far = known(m, SHAPES.last().second!!) { y -> 0.9 * bell((y - 0.08) / 0.16) / 0.16 + 0.1 * bell((y - 0.08) / 0.4) / 0.4 }
        val start = System.nanoTime()
        fun took(what: String) = println("LOOP far: %s after %.0f s".format(Locale.ROOT, what, (System.nanoTime() - start) / 1e9))
        val t = type(m.copy(touchShape = far), lang, 1..1, mendedOnly = true)
        took("typed")
        val fit = TypistFitter(SimTools.phoneLayouts()).fit(listOf(t.logs[0]))
        took("fitted")
        val counts = fit.touchCounts!!
        println("LOOP far: typed $t; counted ${counts.wrong}; put right ${fit.touchShape!!.caught}, otherwise ${fit.touchShape.otherwise}")
        val off = ArrayList<String>()
        /** A null [by]: only printed. */
        fun near(what: String, truth: Double, found: Double, by: Double?) {
            println("LOOP far: %-26s %.4f > %.4f".format(Locale.ROOT, what, truth, found))
            if (by != null && abs(truth - found) > by) off += "%s: %.4f, found %.4f".format(Locale.ROOT, what, truth, found)
        }
        TouchFit.ROWS.forEachIndexed { r, row ->
            val shape = fit.touchShape.rows.getValue(row)
            for ((axis, truth, found) in listOf(Triple("across", t.truth.across[r], shape.across.cells), Triple("along", t.truth.along[r], shape.along.cells))) {
                // Above the top row there is no key: no log shows what went there. Below the lowest is the space bar, which
                // logs only how often: the tail there comes out up to half too large, for the letters above the bar miss it more
                // often than the row's others, and a word split in two is mended more often than one with a wrong key.
                near("$row $axis, before the key", truth.take(TouchUnfold.KEY).sum() / truth.sum(), found.below(-0.5), if (axis == "along" && r == 0) null else 0.004)
                near("$row $axis, after the key", truth.drop(2 * TouchUnfold.KEY).sum() / truth.sum(), 1 - found.below(0.5), if (axis == "along" && r == 2) 0.015 else if (r == 2) 0.007 else 0.004)
            }
            // A key logs touches up to its edges, no further.
            for ((axis, cells) in listOf("across" to counts.across, "along" to counts.along)) {
                near("$row $axis, first place", -0.5, cells.getValue(row).edges.first(), 1e-9)
                near("$row $axis, last place", 0.5, cells.getValue(row).edges.last(), 1e-9)
            }
        }
        println("LOOP far: the bar hit for the lowest row ${t.bar} times, about ${t.barInside} inside a word; counted ${SlipFit(SimTools.phoneLayouts()).fit(listOf(t.logs[0])).places.barForLowest}")
        // A wrong key is beyond the edge of the key meant.
        for ((name, cells) in counts.wrongAcross) if (name.endsWith("left") && cells.edges.last() > -0.5 + 1e-9 || name.endsWith("right") && cells.edges.first() < 0.5 - 1e-9) off += "$name ${cells.edges}"
        for ((name, cells) in counts.wrongAlong) if (name.endsWith("above") && cells.edges.last() > -0.5 + 1e-9 || name.endsWith("below") && cells.edges.first() < 0.5 - 1e-9) off += "$name ${cells.edges}"
        near("wrong keys put right", counts.wrong.getValue("withTheirTouch") / (t.rate * t.letters), fit.touchShape.caught, 0.05)
        assertEquals(emptyList<String>(), off)
        assertTrue("it does miss up and down: $t", t.wrong.getValue("below") > 200 && t.wrong.getValue("above") > 200)
    }

    @Test
    fun `a known shape of the touch comes back from its own typing (opt in)`() {
        val seeds = System.getenv("FIT_LOOP")?.toIntOrNull()
        assumeTrue("set FIT_LOOP to a number of seeds", seeds != null)
        val m = SimTypists.model
        val lang = SimLanguage.load("ru")
        println("LOOP the bell curve types: " + type(m.copy(touchShape = null), lang, 1..1, log = false))
        val typed = SHAPES.map { (name, shape) -> name to type(m.copy(touchShape = shape?.let { known(m, it) }), lang, 1..seeds!!) }
        val layouts = SimTools.phoneLayouts()
        // The fits of the touch are slow and share nothing: three at a time.
        val pool = Executors.newFixedThreadPool(3)
        val fits = try {
            typed.flatMap { (name, t) -> t.logs.mapIndexed { i, log -> pool.submit(Callable { Triple("$name, ${LOGGED[i]}", t, TypistFitter(layouts).fit(listOf(log))) }) } }.map { it.get() }
        } finally { pool.shutdownNow() }
        for ((name, t, fit) in fits) {
            println("LOOP $name: typed ${t}; counted ${fit.touchCounts!!.wrong}")
            val shape = fit.touchShape!!
            val known = fit.touchCounts.wrong.getValue("withTheirTouch") / (t.rate * t.letters)
            println("LOOP   put right %.3f>%.3f, meant otherwise 0>%.5f; the typist fitted to it types: %s".format(Locale.ROOT, known, shape.caught, shape.otherwise, type(fit, lang, 101..101, log = false)))
            TouchFit.ROWS.forEachIndexed { r, row ->
                val found = shape.rows.getValue(row)
                println("LOOP   %-6s across %s | along %s".format(Locale.ROOT, row, compare(t.truth.across[r], found.across.cells), compare(t.truth.along[r], found.along.cells)))
            }
        }
    }

    /**
     * Whether a fitted typist lands as its owner did: `TOUCH_CHECK=<fit>[;<fit>]` types with each and prints how much goes
     * beyond the edges of the key aimed at, beside the shape in the file, and what its keys then log, beside the last file's counts.
     */
    @Test
    fun `where a fitted typist lands (opt in)`() {
        val files = System.getenv("TOUCH_CHECK")?.split(";")
        assumeTrue("set TOUCH_CHECK to fits", files != null)
        val lang = SimLanguage.load("ru")
        val fits = files!!.map { it to TypistModel.read(java.io.File(it)) }
        val counts = fits.last().second.touchCounts!!
        val keyboard = drawn(lang)
        for ((name, m) in fits) {
            val t = type(m, lang, 1..2, mendedOnly = true)
            println("TOUCH ${java.io.File(name).name}: $t, the bar hit for the lowest row %.4f a letter".format(Locale.ROOT, t.bar.toDouble() / t.letters))
            TouchFit.ROWS.forEachIndexed { r, row ->
                val shape = m.touchShape?.rows?.getValue(row)
                val x = t.truth.across[r]
                val y = t.truth.along[r]
                fun out(v: DoubleArray) = "%.4f %.4f".format(Locale.ROOT, v.take(TouchUnfold.KEY).sum() / v.sum(), v.drop(2 * TouchUnfold.KEY).sum() / v.sum())
                fun out(c: TouchCells?) = c?.let { "%.4f %.4f".format(Locale.ROOT, it.below(-0.5), 1 - it.below(0.5)) } ?: "-"
                val logged = DoubleArray(TouchUnfold.SPAN)
                for (e in t.logs[0]) {
                    val slot = (e["k"] as? String)?.singleOrNull()?.let(keyboard::slot) ?: continue
                    if (slot.row == r && slot.col in 1 until slot.cols - 1) logged[TouchUnfold.bin((e["dx"] as Double).coerceIn(-0.5, 0.4999))]++
                }
                var below = 0.0
                var worst = 0.0
                for (i in logged.indices) { below += logged[i]; worst = maxOf(worst, abs(below / logged.sum() - counts.across.getValue(row).below(TouchUnfold.START + (i + 1) * TouchUnfold.WIDTH))) }
                println("TOUCH   %-6s left right: typed %s, file %s | above below: typed %s, file %s | keys log it at most %.4f off the owner's".format(Locale.ROOT, row, out(x), out(shape?.across?.cells), out(y), out(shape?.along?.cells), worst))
            }
        }
    }

    /** The true shares beyond the two edges against those found, and the most by which the two shapes differ below any place. */
    private fun compare(truth: DoubleArray, found: TouchCells): String {
        val n = truth.sum()
        var below = 0.0
        var worst = 0.0
        var left = 0.0; var right = 0.0
        for (i in truth.indices) {
            below += truth[i]
            val x = TouchUnfold.START + (i + 1) * TouchUnfold.WIDTH
            worst = maxOf(worst, abs(below / n - found.below(x)))
            if (i == TouchUnfold.KEY - 1) left = below / n
            if (i == 2 * TouchUnfold.KEY - 1) right = 1 - below / n
        }
        return "%.4f>%.4f %.4f>%.4f most %.4f".format(Locale.ROOT, left, found.below(-0.5), right, 1 - found.below(0.5), worst)
    }

    /** About the shape of [density] on every row across (the truth is what is then typed); [along] the same in key heights, or the bell curve as fitted. */
    private fun known(m: TypistModel, density: (Double) -> Double, along: ((Double) -> Double)? = null) = TouchShape(TouchFit.ROWS.associateWith { row ->
        val o = m.rows.getValue(row)
        fun cells(d: (Double) -> Double) = DoubleArray(TouchUnfold.SPAN) { d(TouchUnfold.START + (it + 0.5) * TouchUnfold.WIDTH) }
            .let { v -> TouchCells.of(DoubleArray(v.size) { i -> v[i] / v.sum() * 100_000 }, TouchUnfold.START, TouchUnfold.WIDTH, empty = 1.0)!! }
        val y = cells { bell((it - o.my / m.keyHeight) / (o.sy / m.keyHeight)) }
        RowTouch(TouchAxis(cells { bell((it - o.mx) / o.sx) }, cells(density)), TouchAxis(y, along?.let(::cells) ?: y))
    }, 1.0, 0.0)

    /** Words that stand for each other: one for one, or one typed as two (the bar hit inside it) or two as one (a space lost). */
    private class Group(val meant: IntRange, val typed: String)

    /** [raw] lined up with [meant] by the fewest changed letters, as the keyboard knows a word it mended by where it stood. */
    private fun together(meant: List<String>, raw: List<String>): List<Group> {
        val best = Array(meant.size + 1) { DoubleArray(raw.size + 1) { Double.MAX_VALUE } }
        val step = Array(meant.size + 1) { arrayOfNulls<Pair<Int, Int>>(raw.size + 1) }
        best[0][0] = 0.0
        for (i in 0..meant.size) for (j in 0..raw.size) for ((a, b) in STEPS) {
            if (best[i][j] == Double.MAX_VALUE || i + a > meant.size || j + b > raw.size) continue
            val cost = best[i][j] + changes(meant.subList(i, i + a).joinToString(" "), raw.subList(j, j + b).joinToString(" "))
            if (cost < best[i + a][j + b]) { best[i + a][j + b] = cost; step[i + a][j + b] = a to b }
        }
        val out = ArrayDeque<Group>()
        var i = meant.size
        var j = raw.size
        while (i > 0 || j > 0) {
            val (a, b) = step[i][j]!!
            i -= a; j -= b
            out.addFirst(Group(i until i + a, raw.subList(j, j + b).joinToString(" ")))
        }
        return out
    }

    private fun changes(a: String, b: String): Int {
        var above = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val here = IntArray(b.length + 1)
            here[0] = i
            for (j in 1..b.length) here[j] = minOf(above[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1, above[j] + 1, here[j - 1] + 1)
            above = here
        }
        return above[b.length]
    }

    private companion object {
        val STEPS = listOf(1 to 1, 1 to 2, 2 to 1, 0 to 1, 1 to 0)
        const val SENTENCES = 1500
        const val SEED = 1132
        val LOGGED = listOf("every wrong word mended", "only the keyboard's corrections", "every second wrong word mended")
        fun bell(z: Double) = exp(-z * z / 2)
        /** A bell curve; one with a shorter tail to the right, as the logs seem to have; one with long thin tails on both sides. */
        val SHAPES: List<Pair<String, ((Double) -> Double)?>> = listOf(
            "bell" to null,
            "short to the right" to { x -> bell((x - 0.2) / if (x < 0.2) 0.27 else 0.17) },
            "long tails" to { x -> 0.85 * bell((x - 0.12) / 0.19) / 0.19 + 0.15 * bell((x - 0.12) / 0.42) / 0.42 },
        )
        /** Without the marks round a word, as the word events have it. */
        fun bare(w: String) = w.trim { !it.isLetter() }
    }
}