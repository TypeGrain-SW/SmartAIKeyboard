package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.util.Locale
import kotlin.math.max
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Messages in two languages (#977): Russian and Hebrew with English words, typed by the typist fitted to
 * real typing ([FittedTypist]) through the real typing path, the page switched for each word of the other
 * language ([MixedRun]). For the words of each language: typos put right, words typed right that were
 * changed, words changed into a word of the other language, and the guess of a word's language (today by its
 * letters only, [MixedMessages.byLetters]). Also each language alone, on the held-out sentences
 * [TypingSimulatorTest] types.
 *
 * The gate: no number of [TODAY] may get worse by more than its margin. The margin is the noise: twice the
 * standard deviation of the number over groups of as many seeds as CI types, and at least one word.
 * A change that makes a number better raises it here. The FROZEN rows judge a change; never tune on them.
 *
 * To measure the noise and print a new [TODAY] (long, skipped otherwise): `MIXED_GROUPS=20` in the environment and
 * `./gradlew :app:testDebugUnitTest --tests "*MixedMessagesEvalTest.measure*"`.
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
        println("MIXED ${MixedPair.PLANNED.joinToString { it.id }}: planned, no messages yet")
        val problems = worse(measured, today())
        assertTrue("worse than today by more than the noise:\n" + problems.joinToString("\n"), problems.isEmpty())
    }

    /** The gate must be able to fail: the same messages with a corrector that corrects too boldly, and with one that corrects nothing. */
    @Test
    fun `the gate fails for a worse corrector`() {
        val pair = MixedPair("ru", "en")
        fun problemsOf(config: Corrector.Config): List<String> {
            val correctors = pair.languages.associateWith { TestData.corrector(it, config, withNames = true) }
            val rows = LinkedHashMap<String, Map<Metric, Share>>()
            measureMixed(rows, MixedMessages.TUNING, pair, PageHabit.AT_ONCE, SEEDS, print = false) { correctors.getValue(it) }
            return worse(rows, today().filterKeys { it in rows })
        }
        assertEquals("today's corrector passes", emptyList<String>(), problemsOf(Corrector.Config()))
        val bold = problemsOf(Corrector.Config(oovLogPrior = BOLD_OOV))
        assertTrue("too bold: $bold", bold.any { Metric.BROKEN.label in it })
        val timid = problemsOf(Corrector.Config(oovLogPrior = TIMID_OOV))
        assertTrue("too timid: $timid", timid.any { Metric.FIXED.label in it })
        println("MIXED gate, a corrector too bold: $bold")
        println("MIXED gate, a corrector too timid: $timid")
    }

    @Test
    fun `measure the noise (opt in)`() {
        val groups = System.getenv("MIXED_GROUPS")?.toIntOrNull()
        assumeTrue("set MIXED_GROUPS to a number of seed groups", groups != null)
        val runs = (0 until groups!!).map { g -> measure(SEEDS.map { it + g * SEEDS.count() }, print = false) }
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
    private fun measure(seeds: Iterable<Int>, print: Boolean): Map<String, Map<Metric, Share>> {
        val rows = LinkedHashMap<String, Map<Metric, Share>>()
        for (code in TestData.shippedLanguages.sorted()) {
            val lang = SimLanguage.load(code)
            val t = SimTally(code, FittedTypist.NAME)
            for (seed in seeds) SimRun.runInto(t, lang, seed, ALONE_SENTENCES, SimTypists.fitted(lang))
            rows["alone $code"] = mapOf(Metric.FIXED to Share(t.fixedPct, t.typos), Metric.BROKEN to Share(t.brokenPct, t.words - t.typos))
            if (print) println("MIXED alone $code: ${t.words} words, ${t.typos} typos, fixed %.1f%%, right words changed %.2f%%".format(t.fixedPct, t.brokenPct))
        }
        for (set in MixedMessages.SETS) for (pair in MixedPair.ALL) for (habit in PageHabit.entries) {
            measureMixed(rows, set, pair, habit, seeds, print) { SimLanguage.load(it).corrector }
        }
        return rows
    }

    private fun measureMixed(
        rows: MutableMap<String, Map<Metric, Share>>, set: String, pair: MixedPair, habit: PageHabit,
        seeds: Iterable<Int>, print: Boolean, correctorOf: (String) -> Corrector,
    ) {
        val name = "$set ${pair.id} ${habit.label}"
        val tallies = MixedRun.run(pair, MixedMessages.load(set, pair), habit, seeds, correctorOf = correctorOf)
        for ((lang, t) in tallies) {
            val s = t.sim
            rows["$name $lang"] = mapOf(
                Metric.FIXED to Share(s.fixedPct, s.typos), Metric.BROKEN to Share(s.brokenPct, s.words - s.typos),
                Metric.OTHER to Share(t.toOtherPct, s.words), Metric.GUESS to Share(t.guessPct, t.guesses),
            )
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

    private fun today(): Map<String, Map<Metric, Bound>> = TODAY.trim().lines().associate { line ->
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
        /** [Corrector.Config.oovLogPrior] of a corrector that trusts the typed word far too little, and far too much (shipped: 2). */
        const val BOLD_OOV = -6.0
        const val TIMID_OOV = 10.0

        val TODAY = """
        """
    }
}
