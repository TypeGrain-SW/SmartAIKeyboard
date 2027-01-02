package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.WordFree
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The typist fit of #250 on small synthetic Debug-mode logs (never real ones). */
class TypistFitterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val layouts = SimTools.phoneLayouts()

    /** Writes Debug-mode log lines the way the app does: one JSON object per line. */
    private class LogWriter {
        val lines = ArrayList<String>()
        var t = 1_796_000_000_000L
        var letters = 0

        /** A key press; letters and [touch] keys (such as the Hebrew ׳) carry their touch point. */
        fun key(k: String, dx: Double = 0.0, dy: Double = 0.0, after: Long = 200, touch: Boolean = false) {
            t += after
            val letter = k.length == 1 && k[0].isLetter()
            if (letter) letters++
            lines += if (letter || touch) {
                String.format(Locale.ROOT, """{"e":"key","k":"%s","mode":"ALPHA","dx":%.2f,"dy":%.2f,"hold":80,"t":%d}""", k, dx, dy, t)
            } else {
                """{"e":"key","k":"$k","mode":"ALPHA","t":$t}"""
            }
        }

        fun event(json: String) { t += 5; lines += json.replace("}", ""","t":$t}""") }

        fun word(typed: String, committed: String = typed, corrected: Boolean = false) =
            event("""{"e":"word","typed":"$typed","committed":"$committed","corrected":$corrected,"lang":"en"}""")
    }

    /**
     * A synthetic typist: lands 0.2 key widths right of and 0.1 below the centre (spreads 0.15 and
     * 0.2), types random words, and makes four known slips, one of them taken back.
     */
    private fun syntheticLogs(): Pair<File, LogWriter> {
        val log = LogWriter()
        val rnd = Random(7)
        val letters = "qwertyuiopasdfghjkl"
        fun gauss() = java.util.Random(rnd.nextLong()).nextGaussian()
        repeat(150) {
            val w = String(CharArray(4) { letters[rnd.nextInt(letters.length)] })
            for (c in w) {
                val dx = 0.2 + 0.15 * gauss()
                log.key(c.toString(), dx - round(dx), (0.1 + 0.2 * gauss()).coerceIn(-0.67, 0.67), after = 150L + rnd.nextInt(150))
            }
            log.key("SPACE")
            log.word(w)
        }
        // A neighbour hit and fixed by hand: "s" for "a", deleted, then "at".
        listOf("c", "s", "DELETE", "a", "t", "SPACE").forEach { log.key(it) }
        log.word("cat")
        // Two letters swapped, fixed by tapping a suggestion: the pick commits it with its own space,
        // so no Space key comes before the next word.
        listOf("t", "e", "h").forEach { log.key(it) }
        log.event("""{"e":"pick","typed":"teh","picked":"the","lang":"en"}""")
        // A lost press the keyboard put back, with a long time where it was lost.
        log.key("h"); log.key("l", after = 400); log.key("l", after = 150); log.key("o", after = 150); log.key("SPACE")
        log.word("hllo", "hello", corrected = true)
        // Corrections the typist took back: not slips. An undo logs the committed text with what followed it.
        listOf("a", "b", "c", "SPACE").forEach { log.key(it) }
        log.word("abc", "abd", corrected = true)
        log.event("""{"e":"undo","committed":"abd ","restored":"abc","lang":"en"}""")
        listOf("x", "y", "z", ",").forEach { log.key(it) }
        log.word("xyz", "xaz", corrected = true)
        log.event("""{"e":"undo","committed":"xaz, ","restored":"xyz","lang":"en"}""")
        val dir = tmp.newFolder("logs", "2026-12-10")
        File(dir, "a.jsonl").writeText(log.lines.joinToString("\n") + "\n", Charsets.UTF_8)
        return tmp.root.resolve("logs") to log
    }

    @Test
    fun `large keys do not enter a standard fit or join the moves on either side`() {
        val log = LogWriter()
        repeat(TypistFitter.MIN_LEVEL) {
            log.event("""{"e":"key","k":"a","row":"middle","mode":"ALPHA","dx":0.1,"dy":0.2,"hold":80}""")
            log.event("""{"e":"key","k":"s","row":"middle","mode":"ALPHA","large":true,"dx":-0.3,"dy":0.4,"hold":120}""")
        }
        for (lines in listOf(log.lines, log.lines.mapNotNull { DumpScrubber.event(it) })) {
            val model = fitOf(lines)
            assertEquals(TypistFitter.MIN_LEVEL, model.source["touchPoints"])
            assertEquals(TypistFitter.MIN_LEVEL, model.source["letterPresses"])
            assertEquals(0, model.interval.getValue("all").n)
        }
    }

    @Test
    fun `stretched Q to A presses stay out of the standard fit even after scrubbing`() {
        val log = LogWriter()
        repeat(TypistFitter.MIN_LEVEL) {
            log.event("""{"e":"key","k":"s","row":"middle","mode":"ALPHA","dx":0.1,"dy":0.2,"hold":80}""")
            log.event("""{"e":"key","k":"q","row":"top","mode":"ALPHA","stretched":true,"dx":0.3,"dy":0.2,"hold":80}""")
            log.event("""{"e":"key","k":"a","row":"middle","mode":"ALPHA","stretched":true,"dx":-0.3,"dy":0.4,"hold":120}""")
        }
        for (lines in listOf(log.lines, log.lines.mapNotNull { DumpScrubber.event(it) })) {
            val model = fitOf(lines)
            assertEquals(TypistFitter.MIN_LEVEL, model.source["touchPoints"])
            assertEquals(0, model.interval.getValue("all").n)
        }
    }

    @Test
    fun `the fit finds the synthetic typist's offsets, slips and lost-press gap`() {
        val (dir, log) = syntheticLogs()
        val model = TypistFitter(layouts).fit(TypistFitter.readLogs(dir))
        assertEquals(0.2, model.global.mx, 0.04)
        assertEquals(0.1, model.global.my, 0.04)
        assertEquals(0.15, model.global.sx, 0.04)
        assertEquals(0.2, model.global.sy, 0.05)
        assertEquals(log.letters, model.source["letterPresses"])
        assertEquals(1, model.slips.getValue(SlipKind.NEIGHBOUR).count)
        assertEquals(1, model.slips.getValue(SlipKind.OMISSION).count)
        assertEquals(1, model.slips.getValue(SlipKind.TRANSPOSITION).count)
        for (k in listOf(SlipKind.OTHER_SUBSTITUTION, SlipKind.DOUBLING, SlipKind.INSERTION)) assertEquals(k.json, 0, model.slips.getValue(k).count)
        // The lost press comes right after a picked suggestion: its word is tracked on its own, with its times.
        assertEquals(400.0 / 150, model.lostGapRatio!!, 0.01)
        assertEquals(1, model.lost.sumOf { it.lost })
        assertEquals(mapOf("E" to 1), model.substitutionDirections)
        assertTrue(model.interval.getValue("all").p50 in 150.0..300.0)
    }

    @Test
    fun `the fit is statistics only and reads back the same`() {
        val (dir, _) = syntheticLogs()
        val json = Json.write(TypistFitter(layouts).fit(TypistFitter.readLogs(dir)).toJson())
        assertEquals(emptyList<String>(), FitPrivacy.problems(Json.parse(json)))
        for (word in listOf("hllo", "hello", "teh", "abd", "xaz", "cat")) assertFalse(word, json.contains("\"$word\""))
        @Suppress("UNCHECKED_CAST")
        val again = Json.write(TypistModel.fromJson(Json.parse(json) as Map<String, Any?>).toJson())
        assertEquals(json, again)
    }

    /**
     * [lines] as "Anonymous typing stats" ([DumpScrubber.Mode.ANON]) or "Also send corrected words"
     * ([DumpScrubber.Mode.WORDS], with [common] the common words) send them (#336): first what the
     * app adds when it logs an event (the typed length of a word or pick, AutocorrectSession and
     * LlmKeyboardService; the word-free stand-ins, [WordFree.extra]), then the scrubber's cut.
     */
    private fun sentAs(lines: List<String>, mode: DumpScrubber.Mode, common: Set<String> = emptySet()): List<String> {
        val layout = WordFree.Layout(TestData.letterRows("en"), TestData.shiftKey("en"))
        val words = DumpScrubber.CommonWords { _, word -> word in common }
        return lines.mapNotNull { line ->
            val ev = TypistFitter.parseLine(line) ?: return@mapNotNull null
            val name = ev.str("e") ?: return@mapNotNull null
            val logged = LinkedHashMap(ev)
            if (name == "word" || name == "pick") ev.str("typed")?.let { logged["len"] = it.length }
            WordFree.extra(name, ev, layout).forEach { (k, v) -> logged[k] = v }
            DumpScrubber.event(oneLine(logged), mode, words)
        }
    }

    /** [value] as one line of JSON, as the app logs it. */
    private fun oneLine(value: Any?): String = when (value) {
        null -> "null"
        is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        is Boolean -> value.toString()
        is Number -> value.toDouble().let { if (it == Math.rint(it) && abs(it) < 1e15) it.toLong().toString() else it.toString() }
        is List<*> -> value.joinToString(",", "[", "]") { oneLine(it) }
        is Map<*, *> -> value.entries.joinToString(",", "{", "}") { (k, v) -> oneLine(k.toString()) + ":" + oneLine(v) }
        else -> error("not JSON: $value")
    }

    private fun fitOf(lines: List<String>) = TypistFitter(layouts).fit(listOf(lines.mapNotNull(TypistFitter::parseLine)))

    @Test
    fun `space taps that say where they landed fit as before, with and without letters (#304)`() {
        val (_, log) = syntheticLogs()
        // A plain tap of the space bar logs its offsets and hold as a letter does (LlmKeyboardService.keyLogFields).
        val touched = log.lines.map { it.replace(""""k":"SPACE","mode":"ALPHA",""", """"k":"SPACE","mode":"ALPHA","dx":0.31,"dy":-0.27,"hold":70,""") }
        assertTrue(touched.count { it.contains(""""k":"SPACE","mode":"ALPHA","dx"""") } >= 150)
        fun fit(lines: List<String>) = Json.write(fitOf(lines).toJson())
        assertEquals(fit(log.lines), fit(touched))
        val anon = sentAs(touched, DumpScrubber.Mode.ANON)
        // Word-free, the tap keeps its class and its offsets.
        assertTrue(anon.any { it.contains(""""k":"space","mode":"ALPHA","dx":0.31,"dy":-0.27,"hold":70""") })
        assertEquals(fit(sentAs(log.lines, DumpScrubber.Mode.ANON)), fit(anon))
        // The slip fit reads the same events from both.
        fun slips(lines: List<String>) = SlipFit(layouts).fit(listOf(lines.mapNotNull(TypistFitter::parseLine))).let {
            listOf(it.letters, it.spaces, it.words, it.slips, it.otherChanges, it.letterForSpace, it.spaceForLetter, it.missedSpace, it.intervals)
        }
        assertEquals(slips(log.lines), slips(touched))
    }

    @Test
    fun `logs without letters still fit the touch spread, hold and gap times and slip rates`() {
        val (_, log) = syntheticLogs()
        // A correction of a common word into another: only "Also send corrected words" keeps it as words.
        listOf("t", "h", "e", "n", "SPACE").forEach { log.key(it) }
        log.word("then", "them", corrected = true)
        repeat(3) { log.event("""{"e":"gap","dx":0.5,"dy":0.1}""") }
        val full = fitOf(log.lines)
        val anonLines = sentAs(log.lines, DumpScrubber.Mode.ANON)
        val wordsLines = sentAs(log.lines, DumpScrubber.Mode.WORDS, setOf("then", "them"))
        // No letter at level 1; at level 1.5 only the common pair.
        for (word in listOf("cat", "teh", "the", "hllo", "hello", "abc", "abd", "xyz", "xaz", "then", "them")) {
            assertFalse(word, anonLines.any { it.contains("\"$word\"") })
            if (word != "then" && word != "them") assertFalse(word, wordsLines.any { it.contains("\"$word\"") })
        }
        assertTrue(wordsLines.any { it.contains("\"typed\":\"then\"") && it.contains("\"committed\":\"them\"") })
        assertTrue(anonLines.none { it.contains("\"k\":\"") && !Regex("\"k\":\"(letter|space|delete|symbol)\"").containsMatchIn(it) })

        val anon = fitOf(anonLines)
        val words = fitOf(wordsLines)
        for ((name, m) in listOf("level 1" to anon, "level 1.5" to words)) {
            // Every touch point, hold and key time is still there; where they sit is the row only.
            assertEquals(name, full.global, m.global)
            assertEquals(name, full.rows, m.rows)
            assertEquals(name, full.hold.getValue("all"), m.hold.getValue("all"))
            assertEquals(name, full.interval.getValue("all"), m.interval.getValue("all"))
            assertEquals(name, full.interval.getValue(TypistFitter.TO_SPACE), m.interval.getValue(TypistFitter.TO_SPACE))
            assertEquals(name, full.gapPresses, m.gapPresses)
            assertEquals(name, log.letters, m.source["letterPresses"])
            // The keyboard's corrections and picks give their slips, the undone ones none; the lost
            // press keeps its key times. A slip fixed by hand with Delete needs the letters.
            assertEquals(name, 1, m.slips.getValue(SlipKind.OMISSION).count)
            assertEquals(name, 1, m.slips.getValue(SlipKind.TRANSPOSITION).count)
            assertEquals(name, 1, m.slips.getValue(SlipKind.NEIGHBOUR).count)
            assertEquals(name, full.lostGapRatio!!, m.lostGapRatio!!, 1e-9)
            assertTrue(name, m.keys.isEmpty())
            assertEquals(name, emptyList<String>(), FitPrivacy.problems(Json.parse(Json.write(m.toJson()))))
        }
        assertEquals(2, full.slips.getValue(SlipKind.NEIGHBOUR).count)
        // Where a substitution went needs its letters: the common pair gives one, level 1 none.
        assertEquals(mapOf("E" to 1, "W" to 1), full.substitutionDirections)
        assertEquals(mapOf("W" to 1), words.substitutionDirections)
        assertEquals(emptyMap<String, Int>(), anon.substitutionDirections)
    }

    @Test
    fun `a log without letters counts its spaces, so its space slip rates come from the data`() {
        val log = LogWriter()
        repeat(20) {
            listOf("a", "b", "SPACE").forEach { log.key(it) }
            log.word("ab")
        }
        // Three missed spaces the keyboard split: "ofthe" became "of the".
        repeat(3) {
            listOf("o", "f", "t", "h", "e", "SPACE").forEach { log.key(it) }
            log.word("ofthe", "of the", corrected = true)
        }
        val full = fitOf(log.lines)
        val anonLines = sentAs(log.lines, DumpScrubber.Mode.ANON)
        assertTrue(anonLines.any { it.contains("\"k\":\"space\"") })
        assertFalse(anonLines.any { it.contains("\"k\":\"SPACE\"") })
        assertTrue(anonLines.any { it.contains("MISSED_SPACE") })
        val anon = fitOf(anonLines)
        // The scrubbed key is "space": counted like "SPACE", the spaces are the rates' chances.
        assertEquals(23, full.source["spaces"])
        assertEquals(full.source["spaces"], anon.source["spaces"])
        assertEquals(Rate(3, 23, 3.0 / 23, true), anon.missedSpace)
        assertEquals(full.missedSpace, anon.missedSpace)
        assertTrue(anon.letterForSpace.of == 23 && anon.spaceForLetter.of == 23)
    }

    @Test
    fun `a common word corrected into an uncommon one still gives its slip at level 1_5`() {
        val log = LogWriter()
        repeat(20) {
            listOf("a", "b", "SPACE").forEach { log.key(it) }
            log.word("ab")
        }
        // "cat" is common, "cast" is not: "Also send corrected words" sends "cast" as its length.
        listOf("c", "a", "t", "SPACE").forEach { log.key(it) }
        log.word("cat", "cast", corrected = true)
        listOf("c", "a", "t").forEach { log.key(it) }
        log.event("""{"e":"pick","typed":"cat","picked":"cast","lang":"en"}""")
        val full = fitOf(log.lines)
        val wordsLines = sentAs(log.lines, DumpScrubber.Mode.WORDS, setOf("cat"))
        assertTrue(wordsLines.any { it.contains("\"e\":\"word\"") && it.contains("\"typed\":\"cat\"") && it.contains("\"committed\":4") })
        assertTrue(wordsLines.any { it.contains("\"e\":\"pick\"") && it.contains("\"typed\":\"cat\"") && it.contains("\"picked\":4") })
        val words = fitOf(wordsLines)
        assertEquals(2, full.slips.getValue(SlipKind.OMISSION).count)
        // The mixed events take the word-free way, by their slip, where in the word and length.
        assertEquals(full.slips.getValue(SlipKind.OMISSION).count, words.slips.getValue(SlipKind.OMISSION).count)
        assertEquals(full.source["words"], words.source["words"])
    }

    @Test
    fun `a common correction edited into an uncommon word counts once, as its final edit, at level 1_5`() {
        val log = LogWriter()
        repeat(20) {
            listOf("a", "b", "SPACE").forEach { log.key(it) }
            log.word("ab")
        }
        // "then" corrected to "them" (both common: kept as words), then edited in the text into "than"
        // (not common: sent as its length), as the learner's finished-text check logs it.
        listOf("t", "h", "e", "n", "SPACE").forEach { log.key(it) }
        log.word("then", "them", corrected = true)
        log.event("""{"e":"text","why":"finish"}""")
        log.event("""{"e":"learn_fix","typed":"then","committed":"them","final":"than","corrected":true,"forgotten":false,"lang":"en"}""")
        val full = fitOf(log.lines)
        val wordsLines = sentAs(log.lines, DumpScrubber.Mode.WORDS, setOf("then", "them"))
        assertTrue(wordsLines.any { it.contains("\"e\":\"learn_fix\"") && it.contains("\"typed\":\"then\"") && it.contains("\"final\":4") })
        val words = fitOf(wordsLines)
        // One slip, the final edit "then" to "than"; the superseded correction to "them" is not counted too.
        assertEquals(1, full.slips.values.sumOf { it.count })
        assertEquals(full.slips.mapValues { it.value.count }, words.slips.mapValues { it.value.count })
        assertEquals(full.source["multiEditChanges"], words.source["multiEditChanges"])
    }

    @Test
    fun `an undo that keeps its common word takes back a correction of an uncommon word at level 1_5`() {
        val log = LogWriter()
        repeat(20) {
            listOf("a", "b", "SPACE").forEach { log.key(it) }
            log.word("ab")
        }
        // "teh" (not common: sent as its length) corrected to "the" (common), then undone at once.
        listOf("t", "e", "h", "SPACE").forEach { log.key(it) }
        log.word("teh", "the", corrected = true)
        // An undo logs the committed text with what followed it; with nothing after it, the word alone.
        log.event("""{"e":"undo","committed":"the","restored":"teh","len":3,"lang":"en"}""")
        // And a pick of "the" for "teh", its finished-text edit back to "teh" taken as the typist's word.
        listOf("t", "e", "h").forEach { log.key(it) }
        log.event("""{"e":"pick","typed":"teh","picked":"the","lang":"en"}""")
        val full = fitOf(log.lines)
        val wordsLines = sentAs(log.lines, DumpScrubber.Mode.WORDS, setOf("the"))
        assertTrue(wordsLines.any { it.contains("\"e\":\"undo\"") && it.contains("\"committed\":\"the\"") && it.contains("\"restored\":3") })
        val words = fitOf(wordsLines)
        // Only the pick's transposition: the undone correction is taken back at both levels.
        assertEquals(1, full.slips.values.sumOf { it.count })
        assertEquals(full.slips.mapValues { it.value.count }, words.slips.mapValues { it.value.count })
    }

    @Test
    fun `a press without its letter is centred on its row, never on a place in the row it may not be in`() {
        val lines = ArrayList<String>()
        var t = 1_796_000_000_000L
        fun press(k: String, dx: Double, extra: String = "") {
            t += 2_000
            lines += String.format(Locale.ROOT, """{"e":"key","k":"%s"%s,"mode":"ALPHA","dx":%.2f,"dy":0.05,"hold":80,"t":%d}""", k, extra, dx, t)
        }
        // Full logs: "a" (the left of the middle row) lands left, "g" (its middle) right; the row's
        // offset is in between. Logs without letters: middle-row presses on the row's offset.
        repeat(40) { i ->
            val jitter = if (i % 2 == 0) 0.05 else -0.05
            press("a", -0.3 + jitter)
            press("g", 0.3 + jitter)
            press("letter", jitter, ""","row":"middle"""")
        }
        val model = TypistFitter(layouts).fit(listOf(lines.mapNotNull(TypistFitter::parseLine)))
        assertEquals(0.0, model.rows.getValue("middle").mx, 0.02)
        assertTrue(model.groups.containsKey("middle:middle"))
        // Every press sits 0.05 from its level: the "g" group's offset is not used for the others.
        assertEquals(0.0, model.residual.mx, 0.02)
        assertTrue("${model.residual.sx}", model.residual.sx < 0.1)
    }

    /** Enough plain words for the fit, and nothing else. */
    private fun fillerLog() = LogWriter().apply {
        repeat(20) {
            listOf("a", "b", "SPACE").forEach { key(it) }
            word("ab")
        }
    }

    /** The slips of [log] at each level: as written, as level 1 sends it and as level 1.5 does with [common]. */
    private fun slipsAtLevels(log: LogWriter, common: Set<String>) = listOf(
        "full" to fitOf(log.lines),
        "level 1" to fitOf(sentAs(log.lines, DumpScrubber.Mode.ANON)),
        "level 1.5" to fitOf(sentAs(log.lines, DumpScrubber.Mode.WORDS, common)),
    ).map { (name, fit) -> name to fit.slips.filterValues { it.count > 0 }.mapValues { it.value.count } }

    @Test
    fun `an undo after a late correction of the word before takes back the last word's correction (#285)`() {
        val log = fillerLog()
        // "cst" finished while the corrector loaded; it came during "hllo", whose own correction is logged
        // first, then the late correction of "cst". Backspace undoes "hello", the last word.
        listOf("c", "s", "t", "SPACE").forEach { log.key(it) }
        log.event("""{"e":"word","typed":"cst","committed":"cst","corrected":false,"checked":false,"why":"loading","n":1,"lang":"en"}""")
        listOf("h", "l", "l", "o", "SPACE").forEach { log.key(it) }
        log.event("""{"e":"word","typed":"hllo","committed":"hello","corrected":true,"checked":true,"n":2,"lang":"en"}""")
        log.event("""{"e":"word","typed":"cst","committed":"cat","corrected":true,"checked":true,"n":1,"late":"fixed","lang":"en"}""")
        log.key("DELETE")
        log.event("""{"e":"undo","committed":"hello ","restored":"hllo","len":4,"lang":"en"}""")
        for ((name, slips) in slipsAtLevels(log, setOf("cat", "hello"))) {
            assertEquals(name, mapOf(SlipKind.NEIGHBOUR to 1), slips)
        }
    }

    @Test
    fun `a capitalized correction put back by hand counts no slip at any level`() {
        val log = fillerLog()
        // "Then" corrected to "Them": a capital is never sent as a word, so level 1.5 has its lengths.
        // The learner's check logs the finished-text words in lower case, with its capital flag: lengths too.
        listOf("t", "h", "e", "n", "SPACE").forEach { log.key(it) }
        log.word("Then", "Them", corrected = true)
        log.event("""{"e":"text","why":"finish"}""")
        log.event("""{"e":"learn_revert","typed":"then","corrected":"them","capital":true,"lang":"en"}""")
        val common = setOf("then", "them")
        val wordsLines = sentAs(log.lines, DumpScrubber.Mode.WORDS, common)
        assertTrue(wordsLines.any { it.contains("\"e\":\"word\"") && it.contains("\"typed\":4") && it.contains("\"committed\":4") })
        assertTrue(wordsLines.any { it.contains("\"e\":\"learn_revert\"") && it.contains("\"typed\":4") && it.contains("\"corrected\":4") })
        // A log of the old learner, without the flag: its lower-case words still find the claim.
        val old = fillerLog()
        log.lines.drop(old.lines.size).dropLast(1).forEach { old.lines += it }
        old.event("""{"e":"learn_revert","typed":"then","corrected":"them","lang":"en"}""")
        for ((name, slips) in slipsAtLevels(old, common)) assertEquals("old $name", emptyMap<SlipKind, Int>(), slips)
        for ((name, slips) in slipsAtLevels(log, common)) assertEquals(name, emptyMap<SlipKind, Int>(), slips)
    }

    @Test
    fun `a capitalized correction edited by hand counts once, as its final edit, at every level`() {
        val log = fillerLog()
        listOf("t", "h", "e", "n", "SPACE").forEach { log.key(it) }
        log.word("Then", "Them", corrected = true)
        log.event("""{"e":"text","why":"finish"}""")
        log.event("""{"e":"learn_fix","typed":"then","committed":"them","final":"than","corrected":true,"forgotten":false,"capital":true,"lang":"en"}""")
        val levels = slipsAtLevels(log, setOf("then", "them", "than"))
        val full = levels.first().second
        assertEquals(1, full.values.sum())
        for ((name, slips) in levels) assertEquals(name, full, slips)
    }

    /** "then" corrected to "them" in lower case, word number 5: level 1.5 keeps the correction's words. */
    private fun lowerCaseCorrection() = fillerLog().apply {
        listOf("t", "h", "e", "n", "SPACE").forEach { key(it) }
        event("""{"e":"word","typed":"then","committed":"them","corrected":true,"n":5,"lang":"en"}""")
        event("""{"e":"text","why":"finish"}""")
    }

    @Test
    fun `a lower-case correction put back by hand as a capitalized word counts no slip at any level`() {
        val log = lowerCaseCorrection()
        // Put back as "Then": the check's capital flag sends its words as lengths, the claim has words.
        log.event("""{"e":"learn_revert","typed":"then","corrected":"them","capital":true,"n":5,"lang":"en"}""")
        val common = setOf("then", "them")
        val wordsLines = sentAs(log.lines, DumpScrubber.Mode.WORDS, common)
        assertTrue(wordsLines.any { it.contains("\"e\":\"word\"") && it.contains("\"typed\":\"then\"") && it.contains("\"committed\":\"them\"") })
        assertTrue(wordsLines.any { it.contains("\"e\":\"learn_revert\"") && it.contains("\"typed\":4") && it.contains("\"n\":5") })
        for ((name, slips) in slipsAtLevels(log, common)) assertEquals(name, emptyMap<SlipKind, Int>(), slips)
    }

    @Test
    fun `a lower-case correction edited by hand into a capitalized word counts once, as its final edit, at every level`() {
        val log = lowerCaseCorrection()
        // Edited into "Than": one slip, "then" to "than"; the correction to "them" is not counted too.
        log.event("""{"e":"learn_fix","typed":"then","committed":"them","final":"than","corrected":true,"forgotten":false,"capital":true,"n":5,"lang":"en"}""")
        val common = setOf("then", "them", "than")
        val wordsLines = sentAs(log.lines, DumpScrubber.Mode.WORDS, common)
        assertTrue(wordsLines.any { it.contains("\"e\":\"learn_fix\"") && it.contains("\"typed\":4") && it.contains("\"n\":5") })
        val levels = slipsAtLevels(log, common)
        val full = levels.first().second
        assertEquals(1, full.values.sum())
        for ((name, slips) in levels) assertEquals(name, full, slips)
    }

    @Test
    fun `a merged word sent as lengths takes back the correction of a part that kept its words`() {
        val log = fillerLog()
        // "ti" corrected to "to" (common, kept as words), then "day", merged into "Today" at the start
        // of a sentence: its capital sends the parts as lengths.
        listOf("t", "i", "SPACE").forEach { log.key(it) }
        log.event("""{"e":"word","typed":"ti","committed":"to","corrected":true,"n":7,"lang":"en"}""")
        listOf("d", "a", "y", "SPACE").forEach { log.key(it) }
        log.event("""{"e":"word","typed":"day","committed":"day","corrected":false,"n":8,"lang":"en"}""")
        log.event("""{"e":"merge","parts":["ti","day"],"merged":"Today","n":9,"lang":"en"}""")
        val common = setOf("ti", "to", "day", "today")
        val wordsLines = sentAs(log.lines, DumpScrubber.Mode.WORDS, common)
        assertTrue(wordsLines.any { it.contains("\"e\":\"word\"") && it.contains("\"typed\":\"ti\"") })
        assertTrue(wordsLines.any { it.contains("\"e\":\"merge\"") && it.contains("\"lens\":[2,3]") && !it.contains("\"parts\":[\"") })
        val levels = slipsAtLevels(log, common)
        val full = levels.first().second
        for ((name, slips) in levels) assertEquals(name, full, slips)
    }

    @Test
    fun `a capitalized word edited by hand sends no word at level 1_5, and counts its slip at every level`() {
        val log = fillerLog()
        // "Mark" typed and kept by the keyboard, then edited into "Park": the learner logs "mark", "park".
        listOf("m", "a", "r", "k", "SPACE").forEach { log.key(it) }
        log.event("""{"e":"word","typed":"Mark","committed":"Mark","corrected":false,"n":21,"lang":"en"}""")
        log.event("""{"e":"text","why":"finish"}""")
        log.event("""{"e":"learn_fix","typed":"mark","committed":"mark","final":"park","corrected":false,"forgotten":false,"capital":true,"n":21,"lang":"en"}""")
        val common = setOf("mark", "park")
        val sent = sentAs(log.lines, DumpScrubber.Mode.WORDS, common).joinToString("\n")
        for (word in listOf("mark", "park", "Mark", "Park")) assertFalse(word, sent.contains("\"$word\""))
        val levels = slipsAtLevels(log, common)
        val full = levels.first().second
        assertEquals(1, full.values.sum())
        for ((name, slips) in levels) assertEquals(name, full, slips)
    }

    @Test
    fun `a word edited by hand after a correction of the same length counts both slips at every level`() {
        val log = fillerLog()
        // "ct" corrected to "cat", kept; then "go", left alone by the keyboard, changed by hand to "to".
        listOf("c", "t", "SPACE").forEach { log.key(it) }
        log.event("""{"e":"word","typed":"ct","committed":"cat","corrected":true,"n":21,"lang":"en"}""")
        listOf("g", "o", "SPACE").forEach { log.key(it) }
        log.event("""{"e":"word","typed":"go","committed":"go","corrected":false,"n":22,"lang":"en"}""")
        log.event("""{"e":"text","why":"finish"}""")
        log.event("""{"e":"learn_fix","typed":"go","committed":"go","final":"to","corrected":false,"forgotten":false,"capital":false,"n":22,"lang":"en"}""")
        val levels = slipsAtLevels(log, setOf("cat", "go", "to"))
        val full = levels.first().second
        assertEquals(1, full[SlipKind.OMISSION])
        assertEquals(2, full.values.sum())
        for ((name, slips) in levels) assertEquals(name, full, slips)
    }

    @Test
    fun `a log without letters fits through the keyboard's own keys after a letter`() {
        val log = LogWriter()
        repeat(TypistFitter.MIN_LEVEL) {
            log.lines += """{"e":"key","k":"letter","row":"middle","mode":"ALPHA","dx":0.1,"dy":0.0,"hold":80,"t":${log.t + it * 400L}}"""
            for ((i, k) in listOf("MODE_NUM", "LANG", "CURSOR_LEFT", "SPACE", "DELETE").withIndex()) {
                log.lines += """{"e":"key","k":"$k","mode":"ALPHA","t":${log.t + it * 400L + 50L * (i + 1)}}"""
            }
        }
        val model = fitOf(log.lines)
        assertEquals(TypistFitter.MIN_LEVEL, model.source["touchPoints"])
    }

    @Test
    fun `a word typed in parts takes back the correction of a part at every level`() {
        val log = fillerLog()
        // "ti" corrected to "to", then "day", merged into "today": the parts' correction is taken back.
        listOf("t", "i", "SPACE").forEach { log.key(it) }
        log.word("ti", "to", corrected = true)
        listOf("d", "a", "y", "SPACE").forEach { log.key(it) }
        log.word("day")
        log.event("""{"e":"merge","parts":["ti","day"],"merged":"today","lang":"en"}""")
        val levels = slipsAtLevels(log, setOf("to", "day", "today"))
        val full = levels.first().second
        for ((name, slips) in levels) assertEquals(name, full, slips)
    }

    @Test
    fun `a contraction's correction put back by hand counts no slip at any level, with or without a capital`() {
        for ((typed, committed) in listOf("o'm" to "i'm", "O'm" to "I'm")) {
            val log = fillerLog()
            listOf(typed.take(1).lowercase(), "'").forEach { log.key(it) }
            log.word(typed.take(1))
            listOf("m", "SPACE").forEach { log.key(it) }
            log.event("""{"e":"contraction","typed":"$typed","committed":"$committed","lang":"en"}""")
            // Without the revert, one slip at every level; the check names the word before the apostrophe.
            for ((name, slips) in slipsAtLevels(log, setOf("o", "i"))) assertEquals("$typed $name", mapOf(SlipKind.NEIGHBOUR to 1), slips)
            log.event("""{"e":"text","why":"finish"}""")
            log.event("""{"e":"learn_revert","typed":"o","corrected":"i","lang":"en"}""")
            for ((name, slips) in slipsAtLevels(log, setOf("o", "i"))) assertEquals("$typed $name", emptyMap<SlipKind, Int>(), slips)
        }
    }

    /**
     * A log made of [steps]: typed keys ('<' Delete, '_' Space), a special key by name ("[SHIFT]"),
     * or an event ("{...}"). It shows [slips], [timed] lost presses with their key times, and
     * [spaceInWord] spaces typed inside a word.
     */
    private class Repair(val steps: List<String>, val slips: Map<SlipKind, Int>, val timed: Int = 0, val spaceInWord: Int = 0) {
        constructor(keys: String, slips: Map<SlipKind, Int>, timed: Int = 0) : this(listOf(keys), slips, timed)
    }

    private fun wordEvent(typed: String, committed: String = typed, corrected: Boolean = false) =
        """{"e":"word","typed":"$typed","committed":"$committed","corrected":$corrected}"""

    private fun event(name: String, vararg fields: Pair<String, String>) =
        "{\"e\":\"$name\"" + fields.joinToString("") { (k, v) -> ",\"$k\":${if (v.startsWith("[")) v else "\"$v\""}" } + "}"

    @Test
    fun `hand repairs, picks and the events around them give the slips they show`() {
        val none = emptyMap<SlipKind, Int>()
        val contraction = listOf("o'", wordEvent("o"), "m_", event("contraction", "typed" to "o'm", "committed" to "i'm"))
        val merge = listOf("пр_", wordEvent("пр"), "ивет_", event("merge", "parts" to """["пр","ивет"]""", "merged" to "привет"))
        // A correction of "hllo", and what the learner's check of the finished text says of one such word.
        val hllo = listOf("hllo_", wordEvent("hllo", "hello", corrected = true))
        val undo = listOf("<", event("undo", "committed" to "hello ", "restored" to "hllo"))
        val reverted = event("learn_revert", "typed" to "hllo", "corrected" to "hello")
        val fixed = event("learn_fix", "typed" to "hllo", "committed" to "hello", "final" to "hlo")
        val pickUp = """{"e":"pick_up","word":"hello","undone":false}"""
        val corrected = listOf("пр_", wordEvent("пр", "по", corrected = true))
        // "hllo" finished while the corrector loaded, and checked once it came (#285).
        val lateFixed = listOf("hllo_", wordEvent("hllo"), """{"e":"word","typed":"hllo","committed":"hello","corrected":true,"late":"fixed"}""")
        val lateKept = listOf("hllo_", wordEvent("hllo"), """{"e":"word","typed":"hllo","committed":"hllo","corrected":false,"late":"kept"}""")
        val rows = listOf(
            // A doubled letter deleted, nothing typed again.
            Repair("catt<_", mapOf(SlipKind.DOUBLING to 1)),
            // A letter deleted and typed again; a repair that changes nothing, then the word goes on.
            Repair("cat<t_", none),
            Repair("ca<at_", none),
            // A lost letter typed back in: the whole repaired word, not its first letters.
            Repair("ct<at_", mapOf(SlipKind.OMISSION to 1), timed = 1),
            // A lost letter fixed by a suggestion: its key times are kept for the lost-press table.
            Repair(listOf("hllo", event("pick", "typed" to "hllo", "picked" to "hello")), mapOf(SlipKind.OMISSION to 1), timed = 1),
            Repair("cst<<at_", mapOf(SlipKind.NEIGHBOUR to 1)),
            // An extra letter in the middle, fixed by deleting back to it.
            Repair("caxt<<t_", mapOf(SlipKind.INSERTION to 1)),
            // A repair judged mid-word, as a second one starts; and a word that goes on after its repair.
            Repair("cs<at<t_", mapOf(SlipKind.NEIGHBOUR to 1)),
            Repair("cs<ats_", mapOf(SlipKind.NEIGHBOUR to 1)),
            // The whole word deleted and another typed: not one slip.
            Repair("cat<<<dog_", none),
            // A Delete run cut off by another field or a cursor move is not judged against what follows.
            Repair(listOf("cat<", event("field", "app" to "x"), "x_"), none),
            Repair(listOf("cat<", "[CURSOR_LEFT]", "x_"), none),
            // Shift in the middle of a repair changes nothing.
            Repair(listOf("cst<<", "[SHIFT]", "at_"), mapOf(SlipKind.NEIGHBOUR to 1)),
            // A correction made when the ending after an apostrophe came: one slip of the word before it,
            // unless Delete undoes it right away or the typed word is put back in the finished text.
            Repair(contraction, mapOf(SlipKind.NEIGHBOUR to 1)),
            Repair(contraction + "<" + event("undo", "committed" to "i'm ", "restored" to "o'm"), none),
            Repair(contraction + event("learn_revert", "typed" to "o", "corrected" to "i"), none),
            // A word corrected late, once the corrector came (#285): one slip, unless Delete undoes it;
            // a late check that kept the word is not a second word, and the next word keeps its keys.
            Repair(lateFixed, mapOf(SlipKind.OMISSION to 1)),
            Repair(lateFixed + "<" + event("undo", "committed" to "hello ", "restored" to "hllo"), none),
            Repair(lateKept + "cst<<at_", mapOf(SlipKind.NEIGHBOUR to 1)),
            // An emoji tapped for the code being typed replaces it: a repair in the code is not judged.
            Repair(listOf(":cst<<at", event("emoji_code", "typed" to "cat", "emoji" to "*")), none),
            // Spaces given back before a colon, after the key of the letter that follows it: the word goes on.
            Repair(listOf("so :c", event("colon_unglue", "spaces" to "1"), "st<<at_"), mapOf(SlipKind.NEIGHBOUR to 1)),
            // A word typed in two parts is a space in the word, unless Delete undoes the merge.
            Repair(merge, none, spaceInWord = 1),
            Repair(merge + "<" + event("undo", "committed" to "привет ", "restored" to "пр ивет"), none),
            // The learner's check names each word once: the same correction twice, both put back, one
            // put back, both edited.
            Repair(hllo + hllo + reverted + reverted, none),
            Repair(hllo + hllo + reverted, mapOf(SlipKind.OMISSION to 1), timed = 1),
            Repair(hllo + hllo + fixed + fixed, mapOf(SlipKind.DOUBLING to 2)),
            // An undo the journal still has (not kept): the check names that word, not the next one.
            Repair(hllo + undo + reverted, none),
            Repair(hllo + undo + hllo + reverted, mapOf(SlipKind.OMISSION to 1), timed = 1),
            // An undo kept, or its text picked up and retyped, leaves the journal: the check names the next one.
            Repair(hllo + undo + event("learn_undo", "restored" to "hllo") + hllo + reverted, none),
            Repair(hllo + undo + """{"e":"pick_up","word":"hllo","undone":true}""" + "_" + hllo + reverted, none),
            // The first kept, the second picked up and put back by hand: the check names the second.
            Repair(hllo + hllo + pickUp + "<<<<<hllo_" + wordEvent("hllo") + reverted, mapOf(SlipKind.OMISSION to 1), timed = 1),
            // A check of an earlier message closed its journal, even one that wrote nothing (the word
            // picked up and deleted, the field sent empty); a merge replaced its parts.
            Repair(hllo + undo + event("learn_word", "word" to "x") + hllo + reverted, none),
            Repair(hllo + pickUp + "<<<<<" + event("text", "why" to "sent", "text" to "") + hllo + event("text", "why" to "sent", "text" to "hllo") + reverted, none),
            Repair(corrected + merge.drop(2) + corrected + event("learn_revert", "typed" to "пр", "corrected" to "по"), none, spaceInWord = 1),
        )
        for (r in rows) {
            val log = LogWriter()
            for (step in r.steps) when {
                step.startsWith("{") -> log.event(step)
                step.startsWith("[") -> log.key(step.trim('[', ']'))
                else -> for (k in step) log.key(when (k) { '<' -> "DELETE"; '_' -> "SPACE"; else -> k.toString() })
            }
            val result = slipsOf(log)
            val name = r.steps.joinToString(" ")
            assertEquals(name, r.slips, result.slips)
            assertEquals(name, r.timed, result.lostAt.size)
            assertEquals(name, r.spaceInWord, result.spaceForLetter)
        }
    }

    private fun slipsOf(log: LogWriter) = SlipFit(layouts).fit(listOf(log.lines.mapNotNull(TypistFitter::parseLine)))

    @Test
    fun `a correction put back for an address and given back again counts as before (#774)`() {
        /** "abc" corrected to "abd" at its period as word 7, then [after]. */
        fun corrected(vararg after: String): Map<SlipKind, Int> {
            val log = LogWriter()
            listOf("a", "b", "c", ".").forEach { log.key(it) }
            log.event("""{"e":"word","typed":"abc","committed":"abd","corrected":true,"n":7,"lang":"en"}""")
            after.forEach(log::event)
            return slipsOf(log).slips
        }
        val plain = corrected()
        assertEquals(1, plain.values.sum())
        val kept = """{"e":"address_kept","n":7}"""
        // Put back as typed when a letter came after the period: no slip.
        assertEquals(emptyMap<SlipKind, Int>(), corrected(kept))
        // The letter deleted again, or a stray one: the correction is in the text again, a slip as before.
        for (how in listOf("deleted", "single")) {
            assertEquals(how, plain, corrected(kept, """{"e":"address_dropped","n":7,"how":"$how"}"""))
        }
        // Back and put back again by the next letter: no slip.
        assertEquals(emptyMap<SlipKind, Int>(), corrected(kept, """{"e":"address_dropped","n":7,"how":"deleted"}""", kept))
        // Another word's number gives nothing back.
        assertEquals(emptyMap<SlipKind, Int>(), corrected(kept, """{"e":"address_dropped","n":8,"how":"deleted"}"""))
    }

    /** A correction of "abc" to "abd", then enough other words that an undo could no longer take it back. */
    private fun settledCorrection(): LogWriter {
        val log = LogWriter()
        listOf("a", "b", "c", "SPACE").forEach { log.key(it) }
        log.word("abc", "abd", corrected = true)
        repeat(SlipFit.SETTLE_EVENTS) { log.key("q"); log.key("SPACE"); log.word("q") }
        return log
    }

    @Test
    fun `a correction put back in the finished text long after is not a slip`() {
        assertEquals(1, slipsOf(settledCorrection()).slips.values.sum())
        val log = settledCorrection()
        log.event("""{"e":"learn_revert","typed":"abc","corrected":"abd"}""")
        val result = slipsOf(log)
        assertEquals(emptyMap<SlipKind, Int>(), result.slips)
        assertEquals(0, result.otherChanges)
    }

    @Test
    fun `a correction edited again in the finished text is one slip, against the final word`() {
        val log = settledCorrection()
        log.event("""{"e":"learn_fix","typed":"abc","committed":"abd","final":"abv","corrected":true}""")
        val result = slipsOf(log)
        assertEquals(mapOf(SlipKind.NEIGHBOUR to 1), result.slips)
        assertEquals(1, result.directions.values.sum())
    }

    /**
     * Writes [parts] as the files of one folder, in order, each opened by the app's `log_start` line
     * naming app version [apps], and reads them back as logs. [cut]: each file but the last grew past
     * the size limit (padded with an event the fit ignores), as the app leaves a file it cuts
     * mid-session; otherwise each is short, as an upload or a new session leaves it. [paths]: where
     * each file is put under the folder read.
     */
    private fun logsOf(
        parts: List<LogWriter.() -> Unit>, cut: Boolean, apps: List<String> = parts.map { "1.0" },
        paths: List<String> = parts.indices.map { "f$it.jsonl" },
    ): List<List<Map<String, Any?>>> {
        val dir = tmp.newFolder()
        val log = LogWriter()
        parts.forEachIndexed { i, part ->
            log.lines.clear()
            log.event("""{"e":"log_start","maker":"m","model":"p","android":35,"app":"${apps[i]}"}""")
            log.part()
            if (cut && i < parts.lastIndex) log.event("""{"e":"stall","pad":"${"x".repeat(DebugLog.MAX_FILE_BYTES.toInt())}"}""")
            File(dir, paths[i]).apply { parentFile!!.mkdirs() }.writeText(log.lines.joinToString("\n") + "\n", Charsets.UTF_8)
        }
        return TypistFitter.readLogs(dir)
    }

    @Test
    fun `files from the relay go on only with a file of the same install and level`() {
        val a = "0f8fad5b-d9cb-469f-a165-70867728950e"
        val b = "7c9e6679-7425-40de-944b-e07fc1f90ae7"
        // Two phones alike: the scrubbed log_start cannot tell them apart, the folders can.
        val apart = logsOf(listOf(corrected, undone), cut = true, paths = listOf("anon/$a/2026-12-10/f0.jsonl", "anon/$b/2026-12-10/f1.jsonl"))
        assertEquals(2, apart.size)
        assertEquals(1, SlipFit(layouts).fit(apart).slips.values.sum())
        val levels = logsOf(listOf(corrected, undone), cut = true, paths = listOf("anon/$a/2026-12-10/f0.jsonl", "words/$a/2026-12-10/f1.jsonl"))
        assertEquals(2, levels.size)
        // One phone's session past midnight goes on in the next day's folder.
        val sameInstall = logsOf(listOf(corrected, undone), cut = true, paths = listOf("anon/$a/2026-12-10/f0.jsonl", "anon/$a/2026-12-11/f1.jsonl"))
        assertEquals(1, sameInstall.size)
        assertEquals(emptyMap<SlipKind, Int>(), SlipFit(layouts).fit(sameInstall).slips)
    }

    private val corrected: LogWriter.() -> Unit = { listOf("a", "b", "c", "SPACE").forEach { key(it) }; word("abc", "abd", corrected = true) }
    private val undone: LogWriter.() -> Unit = { event("""{"e":"undo","committed":"abd ","restored":"abc"}""") }
    private val edited: LogWriter.() -> Unit = { event("""{"e":"learn_fix","typed":"abc","committed":"abd","final":"abv","corrected":true}""") }

    @Test
    fun `a correction undone in the file after a cut at the size limit is not a slip`() {
        val logs = logsOf(listOf(corrected, undone), cut = true)
        assertEquals(1, logs.size)
        assertEquals(emptyMap<SlipKind, Int>(), SlipFit(layouts).fit(logs).slips)
    }

    @Test
    fun `a correction edited in the file after a cut at the size limit is one slip, against the final word`() {
        val logs = logsOf(listOf(corrected, edited), cut = true)
        assertEquals(1, logs.size)
        assertEquals(mapOf(SlipKind.NEIGHBOUR to 1), SlipFit(layouts).fit(logs).slips)
    }

    @Test
    fun `files of separate sessions carry no correction over`() {
        // Short files (an upload, a new process), and a full file followed by another app version.
        val separate = listOf(
            logsOf(listOf(corrected, undone), cut = false),
            logsOf(listOf(corrected, undone), cut = true, apps = listOf("1.0", "1.1")),
        )
        for (logs in separate) {
            assertEquals(2, logs.size)
            assertEquals(1, SlipFit(layouts).fit(logs).slips.values.sum())
        }
        assertEquals(2, SlipFit(layouts).fit(logsOf(listOf(corrected, edited), cut = false)).slips.values.sum())
    }

    @Test
    fun `a word typed in two parts is one space slip, not also a correction of its first part`() {
        val log = LogWriter()
        listOf("h", "e", "l", "SPACE").forEach { log.key(it) }
        log.word("hel", "her", corrected = true)
        listOf("l", "o").forEach { log.key(it) }
        log.event("""{"e":"merge","parts":["hel","lo"],"merged":"hello"}""")
        val result = slipsOf(log)
        assertEquals(emptyMap<SlipKind, Int>(), result.slips)
        assertEquals(1, result.spaceForLetter)
    }

    @Test
    fun `a key of a shipped layout that is not a letter gets its own offsets and passes the privacy guard`() {
        // The Hebrew layout has keys for ־ ׳ ״; enough presses on ׳ reach the per-key level.
        val log = LogWriter()
        val rnd = java.util.Random(11)
        repeat(TypistFitter.MIN_LEVEL + 5) {
            log.key("ש", 0.1 * rnd.nextGaussian(), 0.1 * rnd.nextGaussian())
            log.key("׳", 0.3 + 0.1 * rnd.nextGaussian(), 0.1 * rnd.nextGaussian(), touch = true)
            log.key("SPACE")
        }
        val dir = tmp.newFolder("he", "2026-12-10")
        File(dir, "a.jsonl").writeText(log.lines.joinToString("\n") + "\n", Charsets.UTF_8)
        val model = TypistFitter(layouts).fit(TypistFitter.readLogs(tmp.root.resolve("he")))
        assertEquals(0.3, model.keys.getValue("he:׳").mx, 0.05)
        assertEquals(emptyList<String>(), FitPrivacy.problems(Json.parse(Json.write(model.toJson()))))
    }

    @Test
    fun `slips with the space bar are counted by place, never by letter (#1132)`() {
        val log = fillerLog()
        repeat(40) { "да".forEach { c -> log.key(c.toString()) }; log.key("SPACE"); log.word("да") }
        // Three times "и" (above the middle of the bar) and once "м" (left of it) for a space.
        repeat(3) { "привет".forEach { c -> log.key(c.toString()) }; log.key("SPACE"); log.word("даидом", "да дом", corrected = true) }
        log.word("дамдом", "да дом", corrected = true)
        // Glued after a letter of the middle row ("а"), three times.
        repeat(3) { log.word("датам", "да там", corrected = true) }
        // A space too many after "и" (bottom row), and the bar hit for the "м" of "думал".
        log.event("""{"e":"merge","parts":["при","вет"],"merged":"привет"}""")
        log.event("""{"e":"merge","parts":["ду","ал"],"merged":"думал"}""")
        val m = fitOf(log.lines)
        val p = m.spacePlaces!!
        assertEquals(mapOf("middle:bottom" to 3, "left1:bottom" to 1), p.letterForSpace)
        assertEquals(mapOf("left1:bottom" to 1), p.spaceForLetter)
        assertEquals(3, p.missedAfter.getValue("middle").count)
        assertEquals(1, p.extraAfter.getValue("bottom").count)
        // Chances: every space typed, all of them after a letter, and the three missed.
        assertEquals(log.lines.count { "\"SPACE\"" in it } + 3, p.missedAfter.values.sumOf { it.of })
        // The rows together miss as many as all spaces do.
        assertEquals(3, m.missedSpace.count)
        val all = p.missedAfter.values.sumOf { it.of * if (it.fromData) it.rate else 0.0 }
        assertEquals(m.missedSpace.rate * p.missedAfter.values.sumOf { it.of }, all, 1e-9)

        val json = Json.write(m.toJson())
        assertEquals(emptyList<String>(), FitPrivacy.problems(Json.parse(json)))
        @Suppress("UNCHECKED_CAST")
        val back = TypistModel.fromJson(Json.parse(json) as Map<String, Any?>)
        assertEquals(p.letterForSpace, back.spacePlaces!!.letterForSpace)
        assertEquals(json, Json.write(back.toJson()))
        assertTrue(FitReport.text(m, null).contains("missed after the middle"))
    }

    @Test
    fun `a fit made before the places of the space slips came still reads (#1132)`() {
        val old = fitOf(fillerLog().lines).copy(spacePlaces = null)
        val json = Json.write(old.toJson())
        assertFalse("places" in json)
        @Suppress("UNCHECKED_CAST")
        assertNull(TypistModel.fromJson(Json.parse(json) as Map<String, Any?>).spacePlaces)
    }

    @Test
    fun `the privacy guard catches text in a fit`() {
        assertEquals(1, FitPrivacy.problems(mapOf("touch" to mapOf("n" to 3, "word" to "hello"))).size)
        assertEquals(1, FitPrivacy.problems(mapOf("two words" to 1)).size)
        assertEquals(1, FitPrivacy.problems(mapOf("ru:слово" to 1)).size)
        // One key of that layout only: not two, not a character the layout has no key for.
        assertEquals(1, FitPrivacy.problems(mapOf("he:׳׳" to 1)).size)
        assertEquals(1, FitPrivacy.problems(mapOf("he:!" to 1)).size)
        assertEquals(1, FitPrivacy.problems(mapOf("ru:׳" to 1)).size)
        assertEquals(emptyList<String>(), FitPrivacy.problems(mapOf("ru:ф" to mapOf("p10" to 1.0), "he:׳" to 1, "from" to "2026-12-10")))
    }

    @Test
    fun `what goes into the repository has no dates and no count under five (#1132)`() {
        fun rate(n: Int) = Rate.of(n, 1000, 0.002)
        val m = SimTypists.model.copy(
            source = mapOf("from" to "2026-01-01", "to" to "2026-01-02", "words" to 100),
            lost = listOf(LostBin(0, 80, 0, 1, 0.1), LostBin(80, 120, 5, 26, 0.2), LostBin(120, null, 900, 9, 0.01)),
            substitutionDirections = mapOf("E" to 9, "N" to 2),
            spacePlaces = SpacePlaces(
                mapOf("left1:bottom" to 7, "middle:bottom" to 13, "right3:bottom" to 1, "right1:bottom" to 9, "middle:top" to 2), mapOf("middle:bottom" to 4),
                mapOf("top" to rate(20), "middle" to rate(30)), mapOf("top" to rate(4), "middle" to rate(7), "bottom" to rate(3)),
            ),
        )
        val clean = PublicFit.of(m)
        assertTrue(PublicFit.problems(Json.parse(Json.write(m.toJson()))).size >= 9)
        assertEquals(emptyList<String>(), PublicFit.problems(Json.parse(Json.write(clean.toJson()))))
        assertEquals(mapOf("words" to 100), clean.source)
        val p = clean.spacePlaces!!
        assertEquals(mapOf("left1:bottom" to 5, "middle:bottom" to 15, "right1:bottom" to 10), p.letterForSpace)
        assertEquals(emptyMap<String, Int>(), p.spaceForLetter)
        assertEquals(mapOf("top" to 20, "middle" to 30), p.missedAfter.mapValues { it.value.count })
        assertEquals(mapOf("top" to true, "middle" to false, "bottom" to true), p.extraAfter.mapValues { it.value.few })
        assertEquals(5, p.extraAfter.getValue("middle").count)
        assertEquals(listOf(0 to 120, 120 to null), clean.lost.map { it.fromMs to it.toMs })
        assertEquals(listOf(25, 10), clean.lost.map { it.lost })
        val level = clean.lost.sumOf { it.p * (it.presses + it.lost) } / clean.lost.sumOf { it.presses + it.lost }
        assertEquals(clean.slips.getValue(SlipKind.OMISSION).rate, level, 1e-6)
    }

    @Test
    fun `the committed fit is statistics only and has real data behind it`() {
        val file = File(TestData.resourceDir, TypistModel.RESOURCE)
        assertEquals(emptyList<String>(), FitPrivacy.problems(Json.parse(file.readText(Charsets.UTF_8))))
        assertEquals("no dates, no thin counts", emptyList<String>(), PublicFit.problems(Json.parse(file.readText(Charsets.UTF_8))))
        val model = TypistModel.read(file)
        assertTrue((model.source["touchPoints"] as Number).toInt() >= 1000)
        assertTrue(model.keyHeight > 1.0)
        assertTrue(model.global.sx in 0.05..0.5 && model.global.sy in 0.05..0.5)
        assertTrue("with the places of the space slips", model.spacePlaces!!.letterForSpace.isNotEmpty())
        // The older fit, kept for the gate whose numbers were made with it.
        assertEquals(emptyList<String>(), FitPrivacy.problems(Json.parse(Json.write(SimTypists.modelOf20261211.toJson()))))
        assertEquals(4181, (SimTypists.modelOf20261211.source["touchPoints"] as Number).toInt())
    }

    @Test
    fun `a key's offsets come back from touches logged on whatever key they landed on`() {
        val rnd = java.util.Random(3)
        // Aimed 0.25 right of the centre, spread 0.2: about one touch in ten lands on the next key.
        val logged = DoubleArray(5000) { val x = 0.25 + 0.2 * rnd.nextGaussian(); x - round(x) }
        val fit = KeyNormal.fit(logged, 1.0)
        assertEquals(0.25, fit.mean, 0.02)
        assertEquals(0.2, fit.sd, 0.02)
        // The plain mean is pulled left by the neighbours' touches near this key's left edge.
        assertTrue(abs(logged.average() - 0.25) > 0.05)
    }

    @Test
    fun `slips are told apart by one edit`() {
        val fit = SlipFit(layouts)
        assertEquals(SlipKind.NEIGHBOUR, fit.classify("cst", "cat")!!.kind)
        assertEquals(SlipKind.OTHER_SUBSTITUTION, fit.classify("cpt", "cat")!!.kind)
        assertEquals(SlipKind.OMISSION, fit.classify("ct", "cat")!!.kind)
        assertEquals(SlipKind.DOUBLING, fit.classify("caat", "cat")!!.kind)
        assertEquals(SlipKind.INSERTION, fit.classify("caxt", "cat")!!.kind)
        assertEquals(SlipKind.TRANSPOSITION, fit.classify("cta", "cat")!!.kind)
        assertNull(fit.classify("cat", "cat"))
        assertNull(fit.classify("dog", "cat"))
    }

    @Test
    fun `json reads back what it writes`() {
        val value = linkedMapOf("a" to listOf(1, 2.5, -0.125), "s" to "q\"\\\n\u0001ф", "n" to null, "b" to true, "m" to emptyMap<String, Any>())
        @Suppress("UNCHECKED_CAST")
        val back = Json.parse(Json.write(value)) as Map<String, Any?>
        assertEquals(listOf(1.0, 2.5, -0.125), back["a"])
        assertEquals("q\"\\\n\u0001ф", back["s"])
        assertEquals(null, back["n"])
        assertEquals(true, back["b"])
        assertEquals(emptyMap<String, Any>(), back["m"])
    }

    @Test
    fun `only the logs begun under a consent that names the model are used`() {
        fun log(mark: Any?) = listOf(listOfNotNull("e" to "log_start", mark?.let { "forModel" to it }).toMap(), mapOf("e" to "key"))
        val used = log(true)
        // No mark: an app before it (#1179). False: recorded while the consent was still to be asked.
        assertEquals(listOf(used), TypistFitter.agreed(listOf(log(null), used, log(false), emptyList())))
    }
}
