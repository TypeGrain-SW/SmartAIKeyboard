package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.sim.TouchUnfold.KEY
import com.github.dm17ryk.smartaikeyboard.sim.TouchUnfold.SPAN
import com.github.dm17ryk.smartaikeyboard.sim.TouchUnfold.START
import com.github.dm17ryk.smartaikeyboard.sim.TouchUnfold.WIDTH
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The measured shape of the touch (#1132), on made-up presses only. */
class TouchShapeTest {

    private val layouts = SimTools.phoneLayouts()

    private fun bells(mean: Double, sd: Double) = TouchCells.of(TouchUnfold.bell(10_000.0, mean, sd), START, WIDTH)!!

    @Test
    fun `no cell holds fewer than five presses, and none is lost`() {
        val rnd = Random(3)
        repeat(200) {
            val bins = DoubleArray(SPAN) { if (rnd.nextInt(3) == 0) rnd.nextInt(9).toDouble() else 0.0 }
            val cells = TouchCells.of(bins, START, WIDTH)
            if (bins.sum() < 5) assertNull(cells) else {
                assertTrue("${cells!!.counts}", cells.counts.all { it >= 5 })
                assertEquals(bins.sum(), cells.n, 1e-9)
                assertEquals(cells.counts.size + 1, cells.edges.size)
            }
        }
        assertNull(TouchCells.of(DoubleArray(SPAN) { if (it < 4) 1.0 else 0.0 }, START, WIDTH))
    }

    /** Aimed presses by bin: a steep right side and a flat left one. */
    private fun aimed(n: Double) = DoubleArray(SPAN) { i ->
        val x = START + (i + 0.5) * WIDTH
        val z = (x - 0.2) / if (x < 0.2) 0.27 else 0.17
        exp(-z * z / 2)
    }.let { v -> val sum = v.sum(); DoubleArray(SPAN) { v[it] / sum * n } }

    @Test
    fun `the tails and the share put right come back from the counts`() {
        val f = aimed(20_000.0)
        val caught = 0.6
        val otherwise = 0.002
        fun at(i: Int) = f.getOrElse(i) { 0.0 }
        fun term(shift: Int, part: TouchUnfold.Part = TouchUnfold.Part.ALL) = TouchUnfold.Term(0, shift, 1.0, part)
        val blocks = listOf(
            TouchUnfold.Block(DoubleArray(KEY) { at(KEY + it) + at(2 * KEY + it) + at(it) }, KEY, listOf(term(0), term(KEY), term(-KEY))),
            TouchUnfold.Block(DoubleArray(KEY) { caught * at(2 * KEY + it) + otherwise * at(KEY + it) }, 2 * KEY, listOf(term(0, TouchUnfold.Part.CAUGHT), term(-KEY, TouchUnfold.Part.OTHERWISE))),
            TouchUnfold.Block(DoubleArray(KEY) { caught * at(it) + otherwise * at(KEY + it) }, 0, listOf(term(0, TouchUnfold.Part.CAUGHT), term(KEY, TouchUnfold.Part.OTHERWISE))),
        )
        val found = TouchUnfold.solve(listOf(TouchUnfold.bell(20_000.0, 0.14, 0.24)), blocks)
        val left = f.take(KEY).sum()
        val right = f.drop(2 * KEY).sum()
        assertEquals(caught, found.caught, 0.06)
        assertEquals(otherwise, found.otherwise, 0.001)
        assertEquals(left, found.rows[0].take(KEY).sum(), 0.1 * left)
        assertEquals(right, found.rows[0].drop(2 * KEY).sum(), 0.1 * right)
    }

    @Test
    fun `the typist's touches take the measured shape and the file reads back the same`() {
        val m = SimTypists.model
        val cells = TouchCells(listOf(-0.7, -0.1, 0.1), listOf(20.0, 80.0))
        val shape = TouchShape(m.rows.mapValues { (_, o) -> RowTouch(TouchAxis(bells(o.mx, o.sx), cells), TouchAxis(bells(o.my / m.keyHeight, o.sy / m.keyHeight), cells)) }, 0.5, 0.001)
        val counts = TouchCounts(mapOf("top" to cells), mapOf("top" to cells), mapOf("top/left" to cells), mapOf("top/left" to cells), mapOf("withTheirTouch" to 100))
        val written = Json.write(m.copy(touchCounts = counts, touchShape = shape).toJson())
        val read = TypistModel.fromJson(Json.parse(written) as Map<String, Any?>)
        assertEquals(written, Json.write(read.toJson()))
        assertEquals(emptyList<String>(), FitPrivacy.problems(Json.parse(written)))
        val keyboard = layouts.getValue("ru")
        val typist = FittedTypist(keyboard, read, Random(1), "ru")
        val aim = keyboard.center('п')!!
        val xs = List(20_000) { typist.pressKey("паровоз"[it % 7]); typist.pressKey('п').primary }.filterNotNull().map { it.first - aim.first }
        assertTrue(xs.all { it > -0.71 && it < 0.11 })
        assertTrue("spread over both cells", abs(xs.count { it < -0.1 } / xs.size.toDouble() - 0.2) < 0.15)
        // Without a shape, and with an older file, the bell curve as ever.
        assertNull(SimTypists.modelOf20261211.touchShape)
    }

    @Test
    fun `a touch logged on the very edge of a wrong key is on that key`() {
        for ((id, keyboard) in layouts) for (row in keyboard.letters.groupBy { keyboard.slot(it)!!.row }.values) for ((a, b) in row.zipWithNext()) {
            // The phone logs two decimals: -0.5 and 0.5 are what a miss by a hair looks like.
            val wrong = List(5) { WrongKey(a, b, -0.5, 0.0) } + List(5) { WrongKey(b, a, 0.5, 0.0) }
            val presses = listOf(a, b).flatMap { ch -> listOf(-0.6, 0.6).map { TouchFit.Landed(id, ch, 0.0, it, 0.0 to 0.2, 0.0 to 0.2, inside = true) } }
            val counts = TouchFit(layouts, 1.35).fit(presses, WrongKeys(wrong, emptyList(), 0, 0), barHits = 0).first.wrongAcross
            assertEquals("$a$b $id", listOf(0.5, 0.55), counts.entries.single { it.key.endsWith("right") }.value.edges.map { Math.round(it * 100) / 100.0 })
            assertEquals("$b$a $id", listOf(-0.55, -0.5), counts.entries.single { it.key.endsWith("left") }.value.edges.map { Math.round(it * 100) / 100.0 })
        }
    }

    @Test
    fun `the fit has the keys as the phone draws them`() {
        for ((id, keyboard) in layouts) {
            val last = keyboard.letters.filter { keyboard.slot(it)!!.row == 2 }
            // Shift, if any, and Delete are as wide as a letter of their row (DynamicKeyboardView, #1026).
            assertEquals(id, keyboard.width / (last.size + if (keyboard.shiftKey) 2 else 1), keyboard.keyWidth(last[0])!!, 1e-9)
        }
    }

    @Test
    fun `two wrong keys mended with Delete are read as far as the word was typed`() {
        var t = 0L
        fun key(k: String) = mapOf("e" to "key", "k" to k, "mode" to "ALPHA", "dx" to -0.4, "dy" to 0.1, "t" to (++t * 200).toDouble())
        fun mended(typed: String, deletes: Int, rest: String): List<Map<String, Any?>> {
            val word = typed.dropLast(deletes) + rest
            return typed.map { key("$it") } + List(deletes) { key("DELETE") } + rest.map { key("$it") } + key("SPACE") +
                mapOf("e" to "word", "typed" to word, "committed" to word, "corrected" to false, "t" to (++t * 200).toDouble())
        }
        fun read(typed: String, deletes: Int, rest: String) = SlipFit(layouts).fit(listOf(mended(typed, deletes, rest))).wrongKeys
        fun pairs(w: WrongKeys) = (w.single + w.several).map { "${it.meant}${it.hit}" }.sorted()
        // The word goes on after the repair: "tonp", two back, "morrow".
        read("tonp", 2, "morrow").let { assertEquals(listOf("mn", "op"), pairs(it)); assertEquals(1, it.severalRead) }
        // It ends with the repair, both wrong keys among the letters taken back: "hrkp", three back, "elp".
        read("hrkp", 3, "elp").let { assertEquals(listOf("er", "lk"), pairs(it)); assertEquals(1, it.severalRead) }
        // Another word begun in its place.
        read("cat", 3, "home").let { assertEquals(emptyList<String>(), pairs(it)); assertEquals(1, it.severalNotRead) }
    }
    @Test
    fun `wrong keys are counted with their touch, also in words with two slips`() {
        var t = 0L
        fun keys(word: String) = word.map { mapOf("e" to "key", "k" to "$it", "mode" to "ALPHA", "dx" to -0.4, "dy" to 0.1, "t" to (++t * 200).toDouble()) } +
            mapOf("e" to "key", "k" to "SPACE", "mode" to "ALPHA", "t" to (++t * 200).toDouble())
        fun word(typed: String, kept: String) = keys(typed) + mapOf("e" to "word", "typed" to typed, "committed" to kept, "corrected" to (typed != kept), "t" to (++t * 200).toDouble())
        val r = SlipFit(layouts).fit(listOf(
            word("hrllo", "hello") + // one neighbour
                word("jeklo", "hello") + // two
                word("wprdly", "worldly") + // a neighbour and a lost letter
                word("mouse", "table"), // another word
        ))
        assertEquals(listOf("er"), r.wrongKeys.single.map { "${it.meant}${it.hit}" })
        assertEquals(listOf("hj", "lk", "op"), r.wrongKeys.several.map { "${it.meant}${it.hit}" }.sorted())
        assertTrue((r.wrongKeys.single + r.wrongKeys.several).all { it.dx == -0.4 && it.dy == 0.1 })
        assertEquals(2, r.wrongKeys.severalRead)
        assertEquals(1, r.wrongKeys.severalNotRead)
        // The older counts stay what they were: one slip of one kind, the rest as "more than one".
        assertEquals(mapOf(SlipKind.NEIGHBOUR to 1), r.slips)
        assertEquals(3, r.otherChanges)
    }
}
