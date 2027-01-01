package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What [PublicFit] leaves out of a fit, above all of one from few logs (#1132, #1179): made-up logs and numbers only. */
class PublicFitTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val base = SimTypists.model

    private fun rate(n: Int, of: Int = 1000) = Rate.of(n, of, 0.002)
    private fun json(m: TypistModel) = Json.write(m.toJson())
    private fun problems(m: TypistModel) = PublicFit.problems(Json.parse(json(m)))

    /** [m] cleaned, as a reader of the file has it; cleaning it again changes nothing. */
    private fun clean(m: TypistModel): TypistModel {
        val text = json(PublicFit.of(m))
        assertEquals(emptyList<String>(), Json.parse(text).let { PublicFit.problems(it) + FitPrivacy.problems(it) })
        @Suppress("UNCHECKED_CAST")
        val read = TypistModel.fromJson(Json.parse(text) as Map<String, Any?>)
        assertEquals("cleaned again", text, json(PublicFit.of(read)))
        return read
    }

    private fun places(
        letterForSpace: Map<String, Int> = emptyMap(), spaceForLetter: Map<String, Int> = emptyMap(),
        missed: Map<String, Rate> = emptyMap(), extra: Map<String, Rate> = emptyMap(),
    ) = SpacePlaces(letterForSpace, spaceForLetter, missed, extra)

    private fun assertNotThin(what: String, n: Int) = assertTrue("$what tells of $n", n !in 1 until PublicFit.MIN_COUNT)

    /** Logs of one short evening: 60 words, one wrong key, one swap, one lost press, two missed spaces. */
    private fun smallLogs(): List<String> {
        val lines = ArrayList<String>()
        var t = 1_796_000_000_000L
        fun event(json: String) { t += 5; lines += json.replace("}", ""","t":$t}""") }
        fun key(k: String) {
            t += 200
            lines += if (k.length == 1) """{"e":"key","k":"$k","mode":"ALPHA","dx":0.1,"dy":0.1,"hold":80,"t":$t}""" else """{"e":"key","k":"$k","mode":"ALPHA","t":$t}"""
        }
        fun word(typed: String, kept: String = typed) {
            typed.forEach { key(it.toString()) }
            key("SPACE")
            event("""{"e":"word","typed":"$typed","committed":"$kept","corrected":${typed != kept},"lang":"en"}""")
        }
        repeat(60) { word(listOf("some", "words", "here")[it % 3]) }
        word("wprds", "words"); word("teh", "the"); word("hllo", "hello"); word("ofthe", "of the"); word("inthe", "in the")
        return lines
    }

    private fun fitOf(lines: List<String>) = TypistFitter(SimTools.phoneLayouts()).fit(listOf(lines.mapNotNull(TypistFitter::parseLine)))

    @Test
    fun `a small set of logs gives a fit and a report`() {
        val m = fitOf(smallLogs())
        assertEquals(1, m.slips.getValue(SlipKind.TRANSPOSITION).count)
        assertEquals(2, m.missedSpace.count)
        assertTrue(problems(m).isNotEmpty())
        val out = File(tmp.root, "new/fit.json")
        val report = File(tmp.root, "report.txt")
        SimTools.writeFit(m, null, out, report)
        val read = TypistModel.read(out)
        assertTrue(read.slips.getValue(SlipKind.TRANSPOSITION).few)
        assertTrue(read.missedSpace.few)
        assertTrue("the report has the true counts", "(2/" in report.readText())
        clean(m)
        // It types, and makes about as many slips as the fit before cleaning.
        val lang = SimLanguage.load("en")
        fun slips(fit: TypistModel) = (1..4).sumOf { seed ->
            val typist = FittedTypist(lang.keyboard(), fit, Random(seed), "en")
            lang.sentences.take(300).sumOf { TypingSimulator.type(it, lang.keyboard(), typist).slips.size }
        }
        assertEquals(1.0, slips(read).toDouble() / slips(m), 0.35)
    }

    @Test
    fun `the report is written even when the fit may not be`() {
        val out = File(tmp.root, "fit.json")
        val report = File(tmp.root, "report.txt")
        assertThrows(AssertionError::class.java) { SimTools.writeFit(base.copy(source = mapOf("words" to "a text")), null, out, report) }
        assertTrue(report.length() > 0)
        assertFalse(out.exists())
    }

    @Test
    fun `a total under five is left out, and its rate says the same for one as for four`() {
        val texts = (1..4).map { n ->
            val m = base.copy(
                slips = SlipKind.entries.associateWith { rate(n, 60_000) }, letterForSpace = rate(n), spaceForLetter = rate(n), missedSpace = rate(n),
                gapPresses = rate(n), spacePlaces = places(mapOf("middle:bottom" to n), mapOf("middle:bottom" to n), mapOf("top" to rate(n), "middle" to rate(0)), mapOf("top" to rate(n), "middle" to rate(0))),
                lost = listOf(LostBin(0, 80, 10, n, n / 100.0), LostBin(80, null, 900, 0, 0.0)), substitutionDirections = mapOf("E" to n),
                source = mapOf("touchPoints" to 59579, "slowKeys" to n), touchCounts = null,
            )
            val c = clean(m)
            assertTrue(c.missedSpace.few)
            assertEquals(0.0025, c.missedSpace.rate, 1e-9)
            assertFalse("slowKeys" in c.source)
            json(c)
        }
        assertEquals("nothing in the file tells one from four", 1, texts.toSet().size)
        // None and five are no secret.
        assertEquals(rate(0), clean(base.copy(gapPresses = rate(0))).gapPresses)
        assertEquals(rate(5), clean(base.copy(gapPresses = rate(5))).gapPresses)
    }

    /** Every whole number of a table in the written file, by its path; the shape's cells are no counts (see below). */
    private fun counts(json: Any?, path: String = ""): List<Pair<String, Double>> = when (json) {
        is Map<*, *> -> json.entries.flatMap { (k, v) -> counts(v, "$path/$k") }
        is List<*> -> json.flatMap { counts(it, path) }
        is Number -> if (!path.startsWith("/touchShape") && COUNT.containsMatchIn(path)) listOf(path to json.toDouble()) else emptyList()
        else -> emptyList()
    }

    private val COUNT = Regex("/(count|counts|of|n|presses|lost)$|/(letterForSpace|spaceForLetter)/[a-z0-9]+:[a-z]+$|^/(source|substitutionDirections|landed/wrongKeys)/")

    private fun written(m: TypistModel) = Json.parse(json(PublicFit.of(m)))

    /** Every count in the file is in fives. */
    private fun assertCountsInFives(m: TypistModel) {
        val all = counts(written(m))
        assertTrue(all.size > 20)
        assertEquals(emptyList<Pair<String, Double>>(), all.filter { it.second % PublicFit.MIN_COUNT != 0.0 })
    }

    /** A rate is worked out from the numbers written beside it. */
    private fun assertRatesOfWhatIsWritten(m: TypistModel) {
        val c = PublicFit.of(m)
        val plain = c.slips.values + c.letterForSpace + c.spaceForLetter + c.missedSpace + c.gapPresses + c.spacePlaces!!.extraAfter.values
        for (r in plain) {
            if (r.of == 0) continue
            val expected = if (r.few) 2.5 / r.of else if (r.count == 0) minOf(r.rate, 1.0 / r.of) else r.count.toDouble() / r.of
            assertEquals("$r", expected, r.rate, expected * 1e-9)
        }
    }

    private fun cells(vararg counts: Double) = TouchCells(List(counts.size + 1) { -0.5 + it * 0.05 }, counts.toList())

    /** A fit with the pairs of #1193 in it: three presses on the keys at the ends of a row, three letters in no row, and so on. */
    private fun telling(hidden: Int): TypistModel {
        val rows = listOf("top", "middle", "bottom")
        val bell = cells(*DoubleArray(20) { 500.0 + it })
        return base.copy(
            source = mapOf("touchPoints" to 30_000 + hidden, "letterPresses" to 30_000 + hidden, "spaces" to 6000 + hidden, "touchPointsByLayout" to mapOf("ru" to 30_000 + hidden)),
            slips = base.slips + (SlipKind.TRANSPOSITION to rate(hidden, 30_000)),
            letterForSpace = rate(10 + hidden, 6000), missedSpace = rate(30 + hidden, 6000),
            spacePlaces = places(
                missed = rows.associateWith { rate(10 + hidden, 2000) },
                extra = rows.associateWith { rate(hidden, 10_000) },
            ),
            touchCounts = TouchCounts(
                rows.associateWith { cells(100.0, 200.0) }, rows.associateWith { cells(100.0, 200.0 + hidden) },
                emptyMap(), emptyMap(), mapOf("withTheirTouch" to 100 + hidden),
            ),
            touchShape = TouchShape(rows.associateWith { RowTouch(TouchAxis(bell, bell), TouchAxis(cells(*DoubleArray(20) { 500.0 + it + if (it == 0) hidden.toDouble() else 0.0 }), bell)) }, 0.7, 0.0002),
        )
    }

    @Test
    fun `small counts planted in the tables are not written, nor left as a plain difference`() {
        for (hidden in 1..4) {
            val m = telling(hidden)
            assertCountsInFives(m)
            assertRatesOfWhatIsWritten(m)
            val c = PublicFit.of(m)
            val across = c.touchCounts!!.across.getValue("top").n
            val along = c.touchCounts.along.getValue("top").n
            assertNotThin("presses on the keys at the ends of a row", (along - across).toInt())
            assertNotThin("letters in no row", (c.source["letterPresses"] as Number).toInt() - c.spacePlaces!!.extraAfter.values.sumOf { it.of })
            // The shape's cells add up to the same, however many presses were behind them.
            for (row in c.touchShape!!.rows.values) for (axis in listOf(row.across, row.along)) {
                assertEquals(100_000.0, axis.drawn.n, 1.0)
                assertEquals(100_000.0, axis.cells.n, 1.0)
            }
        }
    }

    @Test
    fun `the touch shape lands where it did before it was cleaned`() {
        val before = telling(3).touchShape!!.rows.getValue("top").along
        val after = PublicFit.of(telling(3)).touchShape!!.rows.getValue("top").along
        for (x in listOf(-0.45, -0.2, 0.0, 0.2, 0.45)) assertEquals(before.at(x), after.at(x), 1e-9)
    }

    @Test
    fun `the rows' rates stay at the level of all spaces missed`() {
        // 20 of 3,000 by row, 80 of 4,000 with the logs without letters: the rows' rates are three times as high.
        val counts = mapOf("top" to 10, "middle" to 6, "bottom" to 4)
        val m = base.copy(missedSpace = rate(80, 4000), spacePlaces = places(missed = counts.mapValues { (_, n) -> rate(n).let { it.copy(rate = it.rate * 3) } }))
        val c = clean(m)
        val rows = c.spacePlaces!!.missedAfter
        assertTrue("four is too few to say", rows.getValue("bottom").few)
        assertEquals(c.missedSpace.rate, rows.values.sumOf { it.rate * it.of } / rows.values.sumOf { it.of }, 1e-4)
        assertTrue(rows.getValue("top").rate > rows.getValue("middle").rate)
    }

    @Test
    fun `a slip too rare to say among very many letters does not become none (#1193)`() {
        val c = clean(base.copy(slips = base.slips + (SlipKind.TRANSPOSITION to rate(2, 200_000))))
        val r = c.slips.getValue(SlipKind.TRANSPOSITION)
        assertTrue(r.few)
        assertEquals(2.5 / 200_000, r.rate, 1e-8)
        assertEquals(5.0 / 1_000_000, clean(base.copy(gapPresses = rate(5, 1_000_000))).gapPresses.rate, 1e-8)
    }

    @Test
    fun `the rate of a slip never seen does not say how many letters were counted`() {
        val c = clean(base.copy(slips = base.slips + (SlipKind.TRANSPOSITION to Rate.of(0, 1003, 0.002))))
        assertEquals(1.0 / 1005, c.slips.getValue(SlipKind.TRANSPOSITION).rate, 5e-7)
    }

    @Test
    fun `a row with no missed space keeps its cap, it is not never`() {
        val missed = rate(20, 2300)
        val rows = mapOf("top" to rate(10), "middle" to rate(10), "bottom" to Rate.of(0, 300, missed.rate))
        val c = clean(base.copy(missedSpace = missed, spacePlaces = places(missed = rows))).spacePlaces!!.missedAfter
        assertEquals(1.0 / 300, c.getValue("bottom").rate, 1e-5)
        // The bottom row's one in 300 is taken out of the 20 first: the other two rows share 19.
        assertEquals(0.0095, c.getValue("top").rate, 1e-6)
        // No row with one: the rate of all, and still no more than one in so many.
        val none = clean(base.copy(missedSpace = missed, spacePlaces = places(missed = mapOf("bottom" to Rate.of(0, 300, missed.rate))))).spacePlaces!!
        assertEquals(1.0 / 300, none.missedAfter.getValue("bottom").rate, 1e-5)
    }

    @Test
    fun `a count without a base is written in fives, and the fit can be written`() {
        val r = clean(base.copy(letterForSpace = Rate.of(6, 0, TypistFitter.PRIOR_SPACE))).letterForSpace
        assertEquals(5, r.count)
        assertEquals(0, r.of)
        assertEquals(TypistFitter.PRIOR_SPACE, r.rate, 1e-4)
    }

    @Test
    fun `the rows together are as often as all, also beside a row with no missed space`() {
        for (missed in listOf(rate(2, 200), rate(4, 400))) {
            val rows = mapOf("top" to Rate.of(2, 100, missed.rate), "bottom" to Rate.of(0, 100, missed.rate))
            val m = base.copy(missedSpace = missed, spacePlaces = places(missed = rows))
            val c = PublicFit.of(m)
            val written = c.spacePlaces!!.missedAfter.values
            assertEquals(c.missedSpace.rate, written.sumOf { it.rate * it.of } / written.sumOf { it.of }, 1e-9)
            clean(m)
        }
    }

    @Test
    fun `a row with too few spaces takes the rate of all`() {
        // The review's numbers: 5 missed beside 2 spaces, 3 beside 1,000.
        val missed = Rate.of(8, 1002, 0.002)
        val c = clean(base.copy(missedSpace = missed, spacePlaces = places(missed = mapOf("top" to Rate.of(5, 7, missed.rate), "middle" to Rate.of(3, 1003, missed.rate)))))
        assertEquals(0.01, c.missedSpace.rate, 1e-9)
        for (r in c.spacePlaces!!.missedAfter.values) assertEquals(0.01, r.rate, 1e-9)
        // Letters likewise: 5 spaces too many after 5 letters, 10 after 1,000.
        val extra = clean(base.copy(spacePlaces = places(extra = mapOf("top" to rate(5, 5), "middle" to rate(10))))).spacePlaces!!.extraAfter
        for (r in extra.values) assertEquals(0.01, r.rate, 1e-9)
    }

    @Test
    fun `when every row has too few letters they take the rate of all rows together`() {
        val extra = clean(base.copy(spacePlaces = places(extra = listOf("top", "middle", "bottom").associateWith { rate(5, 50) }))).spacePlaces!!.extraAfter
        for (r in extra.values) assertEquals(0.1, r.rate, 1e-9)
    }

    @Test
    fun `the wrong keys with their touch are no more than the wrong keys`() {
        // The review's numbers: 24, in three cells across and one along.
        val wrong = linkedMapOf("inWordsWithOneSlip" to 24, "inWordsWithSeveral" to 0, "withTheirTouch" to 24)
        val c = clean(base.copy(touchCounts = TouchCounts(emptyMap(), emptyMap(), mapOf("top/right" to cells(8.0, 8.0, 8.0)), mapOf("top/right" to cells(24.0)), wrong))).touchCounts!!
        assertEquals(25, c.wrong["withTheirTouch"])
        assertEquals(25.0, c.wrongAcross.getValue("top/right").n, 0.0)
        assertEquals(25.0, c.wrongAlong.getValue("top/right").n, 0.0)
    }

    @Test
    fun `whatever the small counts, no part is above its whole and no rate above the cap`() {
        val rnd = Random(1196)
        val rows = listOf("top", "middle", "bottom")
        fun base(count: Int) = count + if (rnd.nextBoolean()) rnd.nextInt(20) else rnd.nextInt(3000)
        /** [n] in cells of five or more, as [TouchCells.of] makes them. */
        fun split(n: Int): TouchCells {
            val out = ArrayList<Double>()
            var left = n
            while (left >= 10 && rnd.nextInt(4) > 0) { val k = rnd.nextInt(5, left - 4); out += k.toDouble(); left -= k }
            return cells(*(out + left.toDouble()).toDoubleArray())
        }
        repeat(3000) { round ->
            val missed = rows.associateWith { rnd.nextInt(12).let { it to base(it) } }
            val apart = rnd.nextInt(12).let { it to base(it) }
            val all = Rate.of(missed.values.sumOf { it.first } + apart.first, missed.values.sumOf { it.second } + apart.second, 0.002)
            val extra = rows.associateWith { rnd.nextInt(12).let { Rate.of(it, base(it), 0.002) } }
            val sides = listOf("top/left", "top/right", "middle/below").associateWith { rnd.nextInt(30) }.filterValues { it >= 5 }
            val touch = sides.values.sum()
            val one = rnd.nextInt(touch + 1)
            val along = rows.associateWith { rnd.nextInt(5, 60) }
            val m = this.base.copy(
                missedSpace = all,
                spacePlaces = places(missed = missed.mapValues { (_, r) -> Rate.of(r.first, r.second, all.rate) }, extra = extra),
                touchCounts = TouchCounts(
                    along.mapValues { split(rnd.nextInt(5, it.value + 1)) }, along.mapValues { split(it.value) }, sides.mapValues { split(it.value) }, sides.mapValues { split(it.value) },
                    linkedMapOf("inWordsWithOneSlip" to one, "inWordsWithSeveral" to touch - one + rnd.nextInt(3), "withTheirTouch" to touch),
                ),
            )
            val c = PublicFit.of(m)
            val p = c.spacePlaces!!
            val what = "round $round: $missed, $apart, $extra, ${m.touchCounts}"
            for (r in p.missedAfter.values + p.extraAfter.values) {
                assertTrue(what, r.count <= r.of)
                assertTrue(what, r.rate > 0 && (r.rate < 1 || r.rate == c.missedSpace.rate || (r.rate == 1.0 && p.extraAfter.values.all { it.of < PublicFit.MIN_ROW })))
            }
            assertTrue(what, c.missedSpace.rate <= 1)
            val mean = p.missedAfter.values.sumOf { it.rate * it.of } / maxOf(1, p.missedAfter.values.sumOf { it.of })
            assertTrue(what, mean <= c.missedSpace.rate + 1e-9)
            val t = c.touchCounts!!
            for (row in rows) assertTrue(what, t.across.getValue(row).n <= t.along.getValue(row).n)
            val with = t.wrong.getValue("withTheirTouch")
            assertTrue(what, with <= t.wrong.getValue("inWordsWithOneSlip") + t.wrong.getValue("inWordsWithSeveral"))
            assertEquals(what, with.toDouble(), t.wrongAcross.values.sumOf { it.n }, 0.0)
            assertEquals(what, with.toDouble(), t.wrongAlong.values.sumOf { it.n }, 0.0)
            if (round % 20 == 0) assertEquals(what, emptyList<String>(), problems(c))
        }
    }
    @Test
    fun `more missed spaces than space presses keep their count, at a chance of 1`() {
        val r = clean(base.copy(letterForSpace = Rate.of(10, 5, TypistFitter.PRIOR_SPACE))).letterForSpace
        assertEquals(10, r.count)
        assertEquals(5, r.of)
        assertEquals("a chance is no more than 1", 1.0, r.rate, 1e-9)
    }

    @Test
    fun `a touch shape cleaned again stays as written`() {
        val axis = TouchAxis(cells(5.0, 5.0, 5.0, 14_990.0), cells(5.0, 5.0, 5.0, 14_990.0))
        clean(base.copy(touchShape = TouchShape(mapOf("top" to RowTouch(axis, axis)), 0.7, 0.0002)))
    }

    @Test
    fun `the kept fit of 2026-12-31 has its counts in fives too, but for the places the typist draws from`() {
        val json = Json.parse(File(TestData.resourceDir, "sim/typist_fitted_2026-12-31.json").readText(Charsets.UTF_8))
        // The letters typed in place of a space are drawn by these counts: in fives, the gates would type other letters.
        assertEquals(emptyList<String>(), PublicFit.problems(json).filterNot { it.startsWith("/space/places/letterForSpace/") })
    }

    @Test
    fun `a fit with anonymous presses and a few known letters in a row is written (#1193)`() {
        val lines = ArrayList<String>()
        var t = 1_796_000_000_000L
        fun key(json: String) { t += 200; lines += """{"e":"key","mode":"ALPHA",$json,"t":$t}""" }
        repeat(60) { key(""""k":"letter","row":"top","dx":0.1,"dy":0.1,"hold":80""") }
        listOf("q", "w", "e").forEach { key(""""k":"$it","dx":0.1,"dy":0.1,"hold":80""") }
        key(""""k":"SPACE"""")
        val m = fitOf(lines)
        val out = File(tmp.root, "anon.json")
        SimTools.writeFit(m, null, out, File(tmp.root, "anon.txt"))
        assertEquals(emptyList<String>(), PublicFit.problems(Json.parse(out.readText(Charsets.UTF_8))))
        clean(m)
    }

    @Test
    fun `the report counts another letter meant on both sides (#1193)`() {
        val m = base.copy(touchShape = TouchShape(emptyMap(), 0.5, 0.001))
        assertTrue("another letter meant 2.000 per 1000" in FitReport.text(m, null))
    }

    @Test
    fun `wrong keys are counted in fives`() {
        val m = base.copy(
            slips = base.slips + (SlipKind.NEIGHBOUR to rate(3)),
            touchCounts = TouchCounts(mapOf("top" to cells(100.0)), mapOf("top" to cells(100.0)), mapOf("top/right" to cells(7.0)), mapOf("top/right" to cells(7.0)),
                linkedMapOf("inWordsWithOneSlip" to 3, "inWordsWithSeveral" to 4, "withTheirTouch" to 7, "withoutLetters" to 0, "wordsWithSeveralRead" to 2, "wordsWithSeveralNotRead" to 1)),
        )
        assertCountsInFives(m)
        assertTrue(clean(m).slips.getValue(SlipKind.NEIGHBOUR).few)
    }

    @Test
    fun `the committed fit is as clean as it gets, and stays as it is`() {
        val text = File(TestData.resourceDir, TypistModel.RESOURCE).readText(Charsets.UTF_8).replace("\r\n", "\n")
        assertEquals(text, json(PublicFit.of(base)))
        assertNull(base.slips.values.firstOrNull { it.few })
    }
}
