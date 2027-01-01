package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.util.Locale
import kotlin.math.max
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Messages in two languages (#977): Russian and Hebrew with English words, typed by the typist fitted to
 * real typing ([FittedTypist]) through the real typing path, the page switched for each word of the other
 * language ([MixedRun]). For the words of each language: typos put right, words typed right that were
 * changed, words changed into a word of the other language, and the guess of a word's language
 * ([MixedLanguages.guess]: its letters, the word lists and the words before it, #978). Also each language alone, on the held-out sentences
 * [TypingSimulatorTest] types.
 *
 * [TODAY] is typed by the fit of 2026-12-11 ([SimTypists.modelOf20261211]), with which its numbers were made: a gate
 * that compares with old numbers needs the old input. The newer fit types more like its owner, with other slips (#1132),
 * so it has numbers of its own, [TODAY_NEWER_FIT], held in the same way.
 *
 * The gate: no number of [TODAY] may get worse by more than its margin. The margin is the noise: twice the
 * standard deviation of the number over groups of as many seeds as CI types, and at least one word.
 * A change that makes a number better raises it here. The FROZEN rows judge a change; never tune on them.
 *
 * "other" leaves out an English word that only got the Hebrew prefix the message really has ([MixedRun.isPrefixMend],
 * #1168): 35 of 36 of the cases it counted with that fix were correct mends, and the owner agreed on 2026-12-31. Their
 * number is printed on a line of its own. Another prefix than the message's always counts ([MixedRun.isOtherPrefix]).
 * No limit was changed for it.
 *
 * To measure the noise and print a new [TODAY] (long, skipped otherwise): `MIXED_GROUPS=20` in the environment and
 * `./gradlew :app:testDebugUnitTest --tests "*MixedMessagesEvalTest.measure*"`; with `MIXED_NEWER_FIT=1` for [TODAY_NEWER_FIT].
 */
class MixedMessagesEvalTest {

    private enum class Metric(val label: String, val higherIsBetter: Boolean) {
        FIXED("fixed", true), BROKEN("broken", false), OTHER("other", false), GUESS("guess", true),
        /** Words typed on the wrong page that became a word of that page's language. */
        PAGE_OTHER("page-other", false),
    }

    /** A share in percent [of] so many words. */
    private class Share(val pct: Double, val of: Int)

    /** What a number was when it was written down, and by how much it may get worse. */
    private class Bound(val pct: Double, val margin: Double)

    @Test
    fun `mixed messages and each language alone are no worse than today`() {
        val measured = measure(SEEDS, print = true)
        val problems = worse(measured, today())
        assertTrue("worse than today by more than the noise:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun `typed by the newer fit they are no worse than today either`() {
        val problems = worse(measure(SEEDS, print = false, fit = SimTypists.modelOf20261231), today(TODAY_NEWER_FIT))
        assertTrue("worse than today by more than the noise:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    /**
     * The gate must be able to fail: the same messages typed with an English dictionary that lacks their words,
     * and with a corrector that trusts what was typed far too much.
     */
    @Test
    fun `the gate fails for a worse corrector`() {
        val pair = MixedPair("ru", "en")
        val english = MixedMessages.load(MixedMessages.TUNING, pair).flatten().flatMap { it.parts }
            .filter { it.lang == "en" }.map { it.text.lowercase().filter(Char::isLetter) }.toSet()
        val ru = SimLanguage.load("ru").corrector
        val poor = problemsWith(pair, mapOf("ru" to ru, "en" to TestData.correctorWithout("en", english)))
        println("MIXED gate, English words missing: $poor")
        assertTrue("words missing: $poor", poor.any { " en: ${Metric.BROKEN.label}" in it } && poor.any { " en: ${Metric.FIXED.label}" in it })
        val timid = problemsWith(pair, pair.languages.associateWith {
            TestData.corrector(it, Corrector.Config(oovLogPrior = TIMID_OOV), withNames = true)
        })
        println("MIXED gate, too timid: $timid")
        assertTrue("too timid: $timid", pair.languages.all { lang -> timid.any { " $lang: ${Metric.FIXED.label}" in it } })
    }

    private fun problemsWith(pair: MixedPair, correctors: Map<String, Corrector>): List<String> {
        val rows = LinkedHashMap<String, Map<Metric, Share>>()
        measureMixed(rows, MixedMessages.TUNING, pair, PageHabit.AT_ONCE, SEEDS, print = false) { correctors.getValue(it) }
        return worse(rows, today().filterKeys { it in rows })
    }

    @Test
    fun `every number fails the gate once it is worse by more than its margin`() {
        val bounds = today()
        fun moved(row: String, metric: Metric, by: Double) = bounds.mapValues { (r, cells) ->
            cells.mapValues { (m, b) -> Share(b.pct + if (r == row && m == metric) by else 0.0, 1) }
        }
        assertEquals(emptyList<String>(), worse(moved("", Metric.FIXED, 0.0), bounds))
        for ((row, cells) in bounds) for ((metric, bound) in cells) {
            val worseBy = if (metric.higherIsBetter) -1 else 1
            assertEquals("$row ${metric.label} at its margin", 0, worse(moved(row, metric, worseBy * bound.margin), bounds).size)
            assertEquals("$row ${metric.label} past its margin", 1, worse(moved(row, metric, worseBy * (bound.margin + 0.1)), bounds).size)
            assertEquals("$row ${metric.label} better", 0, worse(moved(row, metric, -worseBy * (bound.margin + 0.1)), bounds).size)
        }
        assertEquals("a row that is not measured", bounds.values.first().size, worse(moved("", Metric.FIXED, 0.0) - bounds.keys.first(), bounds).size)
    }
    @Test
    fun `measure the noise (opt in)`() {
        val groups = System.getenv("MIXED_GROUPS")?.toIntOrNull()
        assumeTrue("set MIXED_GROUPS to a number of seed groups", groups != null)
        val fit = if (System.getenv("MIXED_NEWER_FIT") == null) SimTypists.modelOf20261211 else SimTypists.modelOf20261231
        val runs = (0 until groups!!).map { g -> measure(SEEDS.map { it + g * SEEDS.count() }, print = false, fit) }
        println("MIXED TODAY: the numbers of the first group, ± the margin from $groups groups of ${SEEDS.count()} seeds")
        for ((row, first) in runs.first()) println(row + " | " + first.entries.joinToString(" | ") { (metric, share) ->
            val all = runs.map { it.getValue(row).getValue(metric).pct }
            val sd = sqrt(all.sumOf { (it - all.average()) * (it - all.average()) } / max(1, all.size - 1))
            "%s %.2f ±%.2f".format(Locale.ROOT, metric.label, share.pct, max(2 * sd, 100.0 / max(1, share.of)))
        })
    }

    @Test
    fun `the message files are well formed and the frozen ones stand apart`() {
        for (pair in MixedPair.ALL) {
            val sets = MixedMessages.SETS.associateWith { MixedMessages.load(it, pair) }
            for ((set, messages) in sets) {
                val name = "$set ${pair.id}"
                assertTrue("$name: ${messages.size} messages", messages.size >= MIN_MESSAGES)
                for (message in messages) {
                    val text = MixedMessages.text(message)
                    val parts = message.flatMap { it.parts }
                    assertEquals("$name: both languages in '$text'", pair.languages.toSet(), parts.mapNotNull { it.lang }.toSet())
                    for (part in parts) if (part.text.any(Char::isLetter)) {
                        assertEquals("$name: the mark of '${part.text}' in '$text'", MixedMessages.byLetters(part.text, pair), part.lang)
                    } else assertEquals("$name: '${part.text}' in '$text' is no word", null, part.lang)
                }
            }
            val (tuning, frozen) = MixedMessages.SETS.map { sets.getValue(it).flatMapTo(HashSet(), ::runs) }
            assertEquals("${pair.id}: runs of $RUN words in both sets", emptySet<String>(), tuning intersect frozen)
        }
    }

    /** Every [RUN] words in a row of [message], without case and punctuation. */
    private fun runs(message: List<MixedWord>): List<String> =
        message.map { w -> w.text.lowercase().filter { it.isLetterOrDigit() } }.windowed(RUN).map { it.joinToString(" ") }

    /** The count "into the other language" leaves out a right Hebrew prefix and nothing else (#1168). */
    @Test
    fun `only the prefix the message has is left out of the words turned into the other language`() {
        val word = MixedWord(listOf(MixedPart("ה-", "he"), MixedPart("update", "en")))
        val en = SimLanguage.load("en").corrector
        val he = SimLanguage.load("he").corrector
        fun turned(before: String, after: String) = MixedRun.turnedInto(before, after, en, he) || MixedRun.isOtherPrefix(word, before, after)
        // Right: the word as meant, its own slip mended too, or left as typed.
        for ((before, after) in listOf("נ-update" to "ה-update", "נ-updste" to "ה-update", "נ-updste" to "ה-updste")) {
            assertTrue("$before -> $after is seen", turned(before, after))
            assertTrue("$before -> $after is left out", MixedRun.isPrefixMend(word, before, after))
        }
        // Counted: another prefix, a changed English word, a Hebrew word for the English one, one more Hebrew word,
        // and the right word in place of what was no word with a prefix.
        for ((before, after) in listOf(
            "נ-update" to "מ-update", "ה-update" to "ב-update", "נ-update" to "ה-upset", "נ-update" to "ה-שלום",
            "ה-update" to "ה-שלום", "נ-update" to "ה-update שלום", "נ-update" to "הבית", "תכתןב" to "ה-update",
        )) {
            assertTrue("$before -> $after is seen", turned(before, after))
            assertFalse("$before -> $after is counted", MixedRun.isPrefixMend(word, before, after))
        }
        // A word with no prefix in the message has none to put right.
        val plain = MixedWord(listOf(MixedPart("update", "en")))
        assertFalse(MixedRun.isPrefixMend(plain, "update", "ה-update"))
        assertFalse(MixedRun.isPrefixMend(word, null, "ה-update"))
        assertFalse(MixedRun.isPrefixMend(word, "נ-update", null))
    }

    @Test
    fun `letters tell the language only when the pages differ`() {
        val ruEn = MixedPair("ru", "en")
        assertEquals("en", MixedMessages.byLetters("meeting", ruEn))
        assertEquals("ru", MixedMessages.byLetters("Привет", ruEn))
        assertEquals(null, MixedMessages.byLetters("15", ruEn))
        assertEquals(null, MixedMessages.byLetters("", ruEn))
    }

    @Test
    fun `an exact message changes the page for each language and comes out as meant`() {
        // Without slips the raw text is the message itself, so a page or a space lost on the way shows here.
        for (pair in MixedPair.ALL) for (message in MixedMessages.load(MixedMessages.TUNING, pair)) {
            assertEquals(MixedMessages.text(message), MixedRun.exactText(message, pair, PageHabit.AT_ONCE))
        }
        // Late: "на" lies on the English page where y and f lie nearest, and the page is Russian again after it.
        val late = MixedRun.exactText(MixedMessages.load(MixedMessages.TUNING, MixedPair("ru", "en")).first(), MixedPair("ru", "en"), PageHabit.LATE)
        val words = late.split(' ')
        assertEquals(late, listOf("скинь", "мне", "link"), words.take(3))
        assertEquals(late, "en", MixedMessages.byLetters(words[3], MixedPair("ru", "en")))
        assertEquals(late, listOf("этот", "файл"), words.drop(4))
    }

    /** Every row of [TODAY] for [seeds]. */
    private fun measure(seeds: Iterable<Int>, print: Boolean, fit: TypistModel = SimTypists.modelOf20261211): Map<String, Map<Metric, Share>> {
        val rows = LinkedHashMap<String, Map<Metric, Share>>()
        for (code in TestData.shippedLanguages.sorted()) {
            val lang = SimLanguage.load(code)
            val t = SimTally(code, FittedTypist.NAME)
            for (seed in seeds) SimRun.runInto(t, lang, seed, ALONE_SENTENCES, SimTypists.fitted(lang, fit = fit))
            rows["alone $code"] = mapOf(Metric.FIXED to Share(t.fixedPct, t.typos), Metric.BROKEN to Share(t.brokenPct, t.words - t.typos))
            if (print) println("MIXED alone $code: ${t.words} words, ${t.typos} typos, fixed %.1f%%, right words changed %.2f%%".format(t.fixedPct, t.brokenPct))
        }
        for (set in MixedMessages.SETS) for (pair in MixedPair.ALL) for (habit in PageHabit.entries) {
            measureMixed(rows, set, pair, habit, seeds, print, fit) { SimLanguage.load(it).corrector }
        }
        return rows
    }

    private fun measureMixed(
        rows: MutableMap<String, Map<Metric, Share>>, set: String, pair: MixedPair, habit: PageHabit,
        seeds: Iterable<Int>, print: Boolean, fit: TypistModel = SimTypists.modelOf20261211, correctorOf: (String) -> Corrector,
    ) {
        val name = "$set ${pair.id} ${habit.label}"
        val tallies = MixedRun.run(pair, MixedMessages.load(set, pair), habit, seeds, correctorOf = correctorOf, fit = fit)
        for ((lang, t) in tallies) {
            val s = t.sim
            rows["$name $lang"] = mapOf(
                Metric.FIXED to Share(s.fixedPct, s.typos), Metric.BROKEN to Share(s.brokenPct, s.words - s.typos),
                Metric.OTHER to Share(t.toOtherPct, s.words), Metric.GUESS to Share(t.guessPct, t.guesses),
            )
            // Always, also where the rest is not printed: what "other" leaves out is not hidden.
            if (t.prefixMends.isNotEmpty()) println("MIXED $name $lang, ${if (fit === SimTypists.modelOf20261211) "older" else "newer"} fit: " +
                "Hebrew prefixes put right, not counted as into the other language: ${t.prefixMends.size}: ${t.prefixMends}")
            if (!print) continue
            println(("MIXED $name $lang: ${s.words} words, ${s.typos} typos, fixed %.1f%%, right words changed %.2f%%, " +
                "into the other language ${t.toOther}, language guessed %.1f%% of ${t.guesses}").format(s.fixedPct, s.brokenPct, t.guessPct))
            println("  changed: " + s.top(s.brokenExamples.groupingBy { it }.eachCount(), EXAMPLES))
            println("  missed: " + s.missedExamples.shuffled(kotlin.random.Random(1)).take(EXAMPLES))
        }
        if (habit != PageHabit.LATE) return
        val all = tallies.values
        val n = all.sumOf { it.wrongPage }
        val turned = all.sumOf { it.wrongPageToOther }
        rows["$name page"] = mapOf(Metric.PAGE_OTHER to Share(100.0 * turned / max(1, n), n))
        if (print) {
            println("MIXED $name, words typed on the wrong page: $n, changed ${all.sumOf { it.wrongPageChanged }}, into a word of that page's language $turned")
            println("  into the other language: " + all.flatMap { it.toOtherExamples }.shuffled(kotlin.random.Random(1)).take(EXAMPLES))
        }
    }

    /** The numbers of [measured] that are worse than [bounds] allow; a row on one side only is a problem too. */
    private fun worse(measured: Map<String, Map<Metric, Share>>, bounds: Map<String, Map<Metric, Bound>>): List<String> {
        val out = ArrayList<String>()
        for (row in measured.keys + bounds.keys) {
            val now = measured[row].orEmpty()
            val then = bounds[row].orEmpty()
            for (metric in now.keys + then.keys) {
                val share = now[metric]
                val bound = then[metric]
                if (share == null || bound == null) { out += "$row: ${metric.label} is ${if (share == null) "not measured" else "not in TODAY"}"; continue }
                val loss = if (metric.higherIsBetter) bound.pct - share.pct else share.pct - bound.pct
                if (loss > bound.margin + ROUNDING) out += "%s: %s %.2f, was %.2f ±%.2f".format(Locale.ROOT, row, metric.label, share.pct, bound.pct, bound.margin)
            }
        }
        return out
    }

    private fun today(numbers: String = TODAY): Map<String, Map<Metric, Bound>> = numbers.trim().lines().associate { line ->
        val cells = line.split(" | ").map(String::trim)
        cells.first() to cells.drop(1).associate { cell ->
            val (label, pct, margin) = cell.split(' ')
            Metric.entries.first { it.label == label } to Bound(pct.toDouble(), margin.removePrefix("±").toDouble())
        }
    }

    private companion object {
        val SEEDS = 977..979
        const val ALONE_SENTENCES = 150
        const val MIN_MESSAGES = 150
        /** So many words in a row may not stand in both sets. */
        const val RUN = 4
        const val EXAMPLES = 15
        /** The two decimals of [TODAY]. */
        const val ROUNDING = 0.005
        /** [Corrector.Config.oovLogPrior] of a corrector that trusts the typed word far too much (shipped: 2). */
        const val TIMID_OOV = 10.0

        /**
         * The keyboard on 2026-12-29, percent, with the margins from 16 groups of [SEEDS] (`MIXED_GROUPS=16`), after #978: a cell was
         * replaced only where its bound got stricter. A row is
         * the set, the pair, the [PageHabit] and the language of the words; "page" is the words typed on the wrong page.
         */
        val TODAY = """
            alone en | fixed 90.64 ±1.90 | broken 0.04 ±0.10
            alone he | fixed 72.31 ±3.19 | broken 0.28 ±0.20
            alone ru | fixed 89.15 ±1.43 | broken 0.13 ±0.16
            tuning ru-en at once ru | fixed 88.73 ±2.00 | broken 0.00 ±0.16 | other 0.00 ±0.07 | guess 100.00 ±0.07
            tuning ru-en at once en | fixed 48.02 ±7.82 | broken 1.81 ±1.08 | other 0.20 ±0.20 | guess 100.00 ±0.20
            tuning ru-en late ru | fixed 88.77 ±1.81 | broken 0.00 ±0.15 | other 0.00 ±0.06 | guess 96.77 ±0.57
            tuning ru-en late en | fixed 48.03 ±7.69 | broken 1.45 ±1.00 | other 0.00 ±0.20 | guess 100.00 ±0.20
            tuning ru-en late page | page-other 2.36 ±1.23
            tuning he-en at once he | fixed 63.98 ±3.86 | broken 0.32 ±0.16 | other 0.11 ±0.05 | guess 100.00 ±0.05
            tuning he-en at once en | fixed 64.35 ±6.03 | broken 1.46 ±0.99 | other 0.00 ±0.45 | guess 100.00 ±0.20
            tuning he-en late he | fixed 64.15 ±3.76 | broken 0.40 ±0.21 | other 0.00 ±0.07 | guess 91.81 ±0.73
            tuning he-en late en | fixed 65.09 ±6.23 | broken 1.47 ±0.91 | other 0.20 ±0.47 | guess 100.00 ±0.20
            tuning he-en late page | page-other 4.66 ±2.31
            frozen ru-en at once ru | fixed 87.58 ±2.62 | broken 0.81 ±0.40 | other 0.00 ±0.05 | guess 100.00 ±0.07
            frozen ru-en at once en | fixed 45.03 ±4.89 | broken 0.00 ±0.34 | other 0.00 ±0.21 | guess 100.00 ±0.21
            frozen ru-en late ru | fixed 86.62 ±3.57 | broken 0.28 ±0.27 | other 0.00 ±0.09 | guess 96.92 ±0.52
            frozen ru-en late en | fixed 43.81 ±5.34 | broken 0.00 ±0.35 | other 0.00 ±0.21 | guess 100.00 ±0.21
            frozen ru-en late page | page-other 0.99 ±1.26
            frozen he-en at once he | fixed 70.71 ±3.27 | broken 0.00 ±0.26 | other 0.00 ±0.07 | guess 99.95 ±0.08
            frozen he-en at once en | fixed 54.67 ±6.51 | broken 0.00 ±0.38 | other 0.00 ±0.37 | guess 100.00 ±0.21
            frozen he-en late he | fixed 71.23 ±3.43 | broken 0.00 ±0.30 | other 0.00 ±0.07 | guess 92.64 ±0.76
            frozen he-en late en | fixed 54.67 ±6.27 | broken 0.00 ±0.38 | other 0.00 ±0.50 | guess 100.00 ±0.21
            frozen he-en late page | page-other 4.62 ±1.85
        """

        /** As [TODAY], typed by the newer fit ([SimTypists.modelOf20261231]) on 2026-12-31, with the margins from 16 groups of [SEEDS]. */
        val TODAY_NEWER_FIT = """
            alone en | fixed 83.61 ±3.32 | broken 0.07 ±0.08
            alone he | fixed 70.11 ±3.57 | broken 0.28 ±0.18
            alone ru | fixed 89.04 ±2.25 | broken 0.00 ±0.12
            tuning ru-en at once ru | fixed 84.56 ±2.65 | broken 0.06 ±0.10 | other 0.00 ±0.05 | guess 99.91 ±0.10
            tuning ru-en at once en | fixed 53.45 ±8.76 | broken 0.77 ±0.75 | other 0.20 ±0.25 | guess 100.00 ±0.20
            tuning ru-en late ru | fixed 84.14 ±3.13 | broken 0.00 ±0.13 | other 0.00 ±0.06 | guess 96.63 ±0.43
            tuning ru-en late en | fixed 51.72 ±9.05 | broken 1.03 ±0.69 | other 0.00 ±0.20 | guess 100.00 ±0.20
            tuning ru-en late page | page-other 1.05 ±1.01
            tuning he-en at once he | fixed 63.27 ±4.21 | broken 0.14 ±0.16 | other 0.00 ±0.05 | guess 99.85 ±0.12
            tuning he-en at once en | fixed 60.00 ±8.80 | broken 0.73 ±0.74 | other 0.00 ±0.20 | guess 100.00 ±0.20
            tuning he-en late he | fixed 66.05 ±5.39 | broken 0.17 ±0.16 | other 0.00 ±0.07 | guess 92.30 ±0.43
            tuning he-en late en | fixed 61.05 ±8.43 | broken 0.73 ±0.86 | other 0.00 ±0.45 | guess 100.00 ±0.20
            tuning he-en late page | page-other 5.15 ±1.61
            frozen ru-en at once ru | fixed 83.83 ±3.47 | broken 0.45 ±0.31 | other 0.00 ±0.05 | guess 99.95 ±0.11
            frozen ru-en at once en | fixed 37.65 ±10.91 | broken 0.00 ±0.25 | other 0.00 ±0.21 | guess 100.00 ±0.21
            frozen ru-en late ru | fixed 82.37 ±3.13 | broken 0.00 ±0.19 | other 0.00 ±0.06 | guess 97.48 ±0.51
            frozen ru-en late en | fixed 37.93 ±10.18 | broken 0.25 ±0.25 | other 0.00 ±0.21 | guess 100.00 ±0.21
            frozen ru-en late page | page-other 1.48 ±1.23
            frozen he-en at once he | fixed 64.68 ±5.31 | broken 0.14 ±0.17 | other 0.00 ±0.05 | guess 99.90 ±0.08
            frozen he-en at once en | fixed 47.31 ±8.30 | broken 0.00 ±0.26 | other 0.21 ±0.36 | guess 100.00 ±0.21
            frozen he-en late he | fixed 65.40 ±4.78 | broken 0.18 ±0.18 | other 0.00 ±0.07 | guess 94.14 ±0.54
            frozen he-en late en | fixed 48.94 ±7.62 | broken 0.00 ±0.26 | other 0.63 ±0.45 | guess 100.00 ±0.21
            frozen he-en late page | page-other 6.15 ±1.61
        """
    }
}
