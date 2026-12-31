package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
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
            val typist = FittedTypist(lang.keyboard(), fit, kotlin.random.Random(seed), "en")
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

    @Test
    fun `joined rows keep the rate raised for logs without letters`() {
        val counts = mapOf("top" to 10, "middle" to 6, "bottom" to 4)
        // 20 of 3,000 by row, 80 of 4,000 with the logs without letters: the rows' rates are three times as high.
        val m = base.copy(missedSpace = rate(80, 4000), spacePlaces = places(missed = counts.mapValues { (_, n) -> rate(n).let { it.copy(rate = it.rate * 3) } }))
        val rows = clean(m).spacePlaces!!.missedAfter
        assertEquals(listOf(20), rows.values.map { it.count }.distinct())
        rows.values.forEach { assertEquals(0.02, it.rate, 1e-9) }
        // By presses: a row with more of them weighs more.
        val uneven = mapOf("top" to Rate(4, 100, 0.12, true), "middle" to Rate(30, 2900, 0.03, true))
        val joined = clean(base.copy(missedSpace = rate(80, 4000), spacePlaces = places(missed = uneven))).spacePlaces!!.missedAfter.getValue("top")
        assertEquals((100 * 0.12 + 2900 * 0.03) / 3000, joined.rate, 1e-4)
    }

    @Test
    fun `rows with fewer than five together do not say how many`() {
        fun of(n: Int) = clean(base.copy(spaceForLetter = rate(0), spacePlaces = places(extra = mapOf("top" to rate(n), "middle" to rate(0), "bottom" to rate(0))))).spacePlaces!!.extraAfter
        assertTrue(of(4).values.all { it.few })
        assertEquals(1, (1..4).map(::of).distinct().size)
        // Missed spaces known by row are few, those of all logs are not: the rows get the rate of all.
        val missed = clean(base.copy(missedSpace = rate(60, 4000), spacePlaces = places(missed = mapOf("top" to Rate(3, 1003, 0.02, true), "middle" to rate(0))))).spacePlaces!!.missedAfter
        assertTrue(missed.values.all { it.few && it.of == 4000 && it.rate == 0.015 })
    }

    @Test
    fun `what was left out of a table is not the total minus the rest`() {
        val m = base.copy(
            letterForSpace = rate(32), spaceForLetter = rate(40), missedSpace = rate(53),
            slips = base.slips + mapOf(SlipKind.NEIGHBOUR to rate(100), SlipKind.OTHER_SUBSTITUTION to rate(20), SlipKind.OMISSION to rate(33)),
            substitutionDirections = mapOf("E" to 90, "W" to 27, "N" to 3),
            spacePlaces = places(
                mapOf("left1:bottom" to 10, "middle:bottom" to 20, "middle:top" to 2), mapOf("middle:bottom" to 17),
                mapOf("top" to rate(20), "middle" to rate(30)), mapOf("top" to rate(20)),
            ),
            lost = listOf(LostBin(0, 80, 50, 10, 0.1), LostBin(80, null, 900, 20, 0.02)),
        )
        val c = clean(m)
        val p = c.spacePlaces!!
        assertNotThin("letters for spaces", c.letterForSpace.count - p.letterForSpace.values.sum())
        assertNotThin("spaces for letters", c.spaceForLetter.count - p.spaceForLetter.values.sum() - p.extraAfter.values.sumOf { it.count })
        val rows = p.missedAfter.values
        assertNotThin("missed spaces", c.missedSpace.count - if (rows.distinct().size == 1) rows.first().count else rows.sumOf { it.count })
        assertNotThin("directions", 120 - c.substitutionDirections.values.sum())
        assertNotThin("lost presses", 33 - c.lost.sumOf { it.lost })
        // Both kinds have directions, one of them is too rare to tell: the directions do not tell it either.
        val rare = clean(m.copy(slips = m.slips + (SlipKind.OTHER_SUBSTITUTION to rate(3)), substitutionDirections = mapOf("E" to 76, "W" to 27)))
        assertNotThin("directions", rare.substitutionDirections.values.sum() - 100)
        // Eight in all, six of them a space too many, two for a letter.
        val two = clean(m.copy(spaceForLetter = rate(8), spacePlaces = places(spaceForLetter = mapOf("middle:bottom" to 2), extra = mapOf("top" to rate(6)))))
        assertNotThin("spaces for letters", two.spaceForLetter.count - two.spacePlaces!!.extraAfter.values.sumOf { it.count })
        assertNotEquals(0.006, two.spacePlaces.extraAfter.getValue("top").rate, 1e-9)
    }

    @Test
    fun `presses left out of a level are not the total minus the rest`() {
        fun n(n: Int) = base.global.copy(n = n)
        fun t(n: Int) = base.hold.getValue("all").copy(n = n)
        val c = clean(base.copy(
            source = mapOf("touchPoints" to 500, "touchPointsByLayout" to mapOf("en" to 447, "he" to 3, "ru" to 50)),
            global = n(500), residual = n(500), rows = mapOf("top" to n(200), "middle" to n(296)), groups = mapOf("top:middle" to n(198), "middle:middle" to n(296)),
            keys = mapOf("en:a" to n(446), "ru:а" to n(50)), moves = mapOf("same" to n(498)), hold = mapOf("near" to t(497), "all" to t(500)),
            interval = mapOf("near" to t(300), "toSpace" to t(80), "all" to t(304)),
        ))
        assertNotThin("rows", 500 - c.rows.values.sumOf { it.n })
        for (row in c.rows) assertNotThin("groups", row.value.n - c.groups.filterKeys { it.startsWith(row.key + ":") }.values.sumOf { it.n })
        @Suppress("UNCHECKED_CAST")
        val layouts = (c.source["touchPointsByLayout"] as Map<String, Number>).mapValues { it.value.toInt() }
        assertEquals(setOf("en", "ru"), layouts.keys)
        assertNotThin("layouts", 500 - layouts.values.sum())
        for ((id, all) in layouts) assertNotThin("keys", all - c.keys.filterKeys { it.startsWith("$id:") }.values.sumOf { it.n })
        assertNotThin("moves", 500 - c.moves.values.sumOf { it.n })
        assertNotThin("holds", 500 - c.hold.getValue("near").n)
        assertNotThin("intervals", 304 - c.interval.getValue("near").n)
        assertEquals("a level keeps its numbers", base.global.mx, c.rows.getValue("top").mx, 1e-9)
        assertEquals(0, clean(base.copy(interval = mapOf("all" to t(3)))).interval.getValue("all").n)
    }

    @Test
    fun `wrong keys are left out as a whole when one of their counts is under five or can be worked out`() {
        val cells = TouchCells(listOf(0.5, 0.6), listOf(100.0))
        fun counts(one: Int, several: Int, touch: Int, read: Int = 50) = base.copy(
            slips = base.slips + (SlipKind.NEIGHBOUR to rate(one)),
            touchCounts = TouchCounts(mapOf("top" to cells), mapOf("top" to cells), mapOf("top/right" to cells), mapOf("top/right" to cells),
                linkedMapOf("inWordsWithOneSlip" to one, "inWordsWithSeveral" to several, "withTheirTouch" to touch, "withoutLetters" to 0, "wordsWithSeveralRead" to read, "wordsWithSeveralNotRead" to 0)),
        )
        fun kept(m: TypistModel) = clean(m).touchCounts!!.let { assertEquals(setOf("top"), it.across.keys); it.wrong.isNotEmpty() && it.wrongAcross.isNotEmpty() && it.wrongAlong.isNotEmpty() }
        assertTrue(kept(counts(60, 60, 100)))
        assertFalse("three in words with one slip", kept(counts(3, 100, 100)))
        assertFalse("two words read", kept(counts(60, 60, 100, read = 2)))
        assertFalse("three without their touch", kept(counts(53, 50, 100)))
        assertTrue(kept(counts(60, 60, 103)))
        assertEquals("three on a side without cells are not counted", 100, clean(counts(60, 60, 103)).touchCounts!!.wrong["withTheirTouch"])
    }

    @Test
    fun `the committed fit is as clean as it gets, and stays as it is`() {
        val text = File(TestData.resourceDir, TypistModel.RESOURCE).readText(Charsets.UTF_8).replace("\r\n", "\n")
        assertEquals(text, json(PublicFit.of(base)))
        assertNull(base.slips.values.firstOrNull { it.few })
    }
}
