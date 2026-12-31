package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.sim.TypingSimulator.Slip.Kind
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Not a gate (#1132): the fit's own check. A typist whose touch has a known shape types, what it does is written down as
 * Debug mode logs it, and the log is fitted: the fit should give the shape back, and a typist from that fit should
 * hit as many wrong keys. `FIT_LOOP=<number of seeds>`; two seeds are about as many presses as the owner's logs.
 *
 * It is logged in three ways: as if every wrong word had been put right in the end, as if only the words that the keyboard
 * corrects had been, and as if a wrong word had been put right every second time. How it was in a real log nobody knows.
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
        /** Wrong keys beside the right one, a letter. */
        val rate get() = wrong.values.sum().toDouble() / letters
        override fun toString() = "wrong keys %.4f a letter (%s)".format(Locale.ROOT, rate, wrong.toSortedMap().entries.joinToString { "%s %.4f".format(Locale.ROOT, it.key, it.value.toDouble() / letters) })
    }

    private fun type(m: TypistModel, lang: SimLanguage, seeds: Iterable<Int>, log: Boolean = true): Typing {
        val out = Typing()
        var t = 1_796_000_000_000L
        val keyboard = lang.keyboard()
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
                if (!log) continue
                val events = ArrayList<Map<String, Any?>>()
                for (s in typed.strokes) {
                    t += 250
                    when (s) {
                        is Stroke.Letter -> s.touch?.let { events += mapOf("e" to "key", "k" to s.text.lowercase(), "mode" to "ALPHA", "dx" to it.dx.toDouble(), "dy" to it.dy.toDouble(), "hold" to 80.0, "t" to t.toDouble()) }
                        Stroke.Space -> events += mapOf("e" to "key", "k" to "SPACE", "mode" to "ALPHA", "t" to t.toDouble())
                        else -> Unit
                    }
                }
                val meant = TypingSimulator.words(sentence)
                val raw = TypingSimulator.align(meant, TypingSimulator.words(TypingSimulator.replay(typed.strokes, lang.corrector, false).text))
                val corrected = TypingSimulator.align(meant, TypingSimulator.words(TypingSimulator.replay(typed.strokes, lang.corrector, true).text))
                val half = meant.mapIndexed { i, w -> if (chance.nextBoolean()) w else raw[i] }
                for ((to, fixed) in out.logs.zip(listOf(meant, corrected, half))) {
                    // Each word's event comes right after its own keys, as in a log: its touches are found by them.
                    var next = 0
                    fun keysTo(space: Boolean) { while (next < events.size) { to += events[next]; if (events[next++]["k"] == "SPACE" && space) break } }
                    meant.forEachIndexed { i, w ->
                        val before = raw[i] ?: return@forEachIndexed
                        repeat(before.count { it == ' ' } + 1) { keysTo(space = true) }
                        val kept = fixed[i] ?: before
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
    fun `a known shape of the touch comes back from its own typing (opt in)`() {
        val seeds = System.getenv("FIT_LOOP")?.toIntOrNull()
        assumeTrue("set FIT_LOOP to a number of seeds", seeds != null)
        val m = SimTypists.model
        val lang = SimLanguage.load("ru")
        println("LOOP the bell curve types: " + type(m.copy(touchShape = null), lang, 1..1, log = false))
        val typed = SHAPES.map { (name, shape) -> name to type(m.copy(touchShape = shape?.let { known(m, it) }), lang, 1..seeds!!) }
        val layouts = mapOf("ru" to lang.keyboard())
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
        for ((name, m) in fits) {
            val t = type(m, lang, 1..2)
            println("TOUCH ${java.io.File(name).name}: $t")
            TouchFit.ROWS.forEachIndexed { r, row ->
                val shape = m.touchShape?.rows?.getValue(row)
                val x = t.truth.across[r]
                val y = t.truth.along[r]
                fun out(v: DoubleArray) = "%.4f %.4f".format(Locale.ROOT, v.take(TouchUnfold.KEY).sum() / v.sum(), v.drop(2 * TouchUnfold.KEY).sum() / v.sum())
                fun out(c: TouchCells?) = c?.let { "%.4f %.4f".format(Locale.ROOT, it.below(-0.5), 1 - it.below(0.5)) } ?: "-"
                val logged = DoubleArray(TouchUnfold.SPAN)
                for (e in t.logs[0]) {
                    val slot = (e["k"] as? String)?.singleOrNull()?.let(lang.keyboard()::slot) ?: continue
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

    /** About the shape of [density] on every row across (the truth is what is then typed); along, the bell curve as fitted. */
    private fun known(m: TypistModel, density: (Double) -> Double) = TouchShape(TouchFit.ROWS.associateWith { row ->
        val o = m.rows.getValue(row)
        fun cells(d: (Double) -> Double) = DoubleArray(TouchUnfold.SPAN) { d(TouchUnfold.START + (it + 0.5) * TouchUnfold.WIDTH) }
            .let { v -> TouchCells.of(DoubleArray(v.size) { i -> v[i] / v.sum() * 100_000 }, TouchUnfold.START, TouchUnfold.WIDTH, empty = 1.0)!! }
        val y = cells { bell((it - o.my / m.keyHeight) / (o.sy / m.keyHeight)) }
        RowTouch(TouchAxis(cells { bell((it - o.mx) / o.sx) }, cells(density)), TouchAxis(y, y))
    }, 1.0, 0.0)

    private companion object {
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