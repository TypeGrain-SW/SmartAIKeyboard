package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.math.hypot
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in measurement of the Hebrew words with a geresh the list got (#761): the same corrector with the
 * words and without them (the list as it was), what each does with the same input.
 *
 * Run: `GERESH_EVAL=1`. It writes build/geresh-eval/he.txt: every changed call, then a summary.
 *   * Words typed right (a sentence list of the repo; with `GERESH_TEXT` the running text of a file made of
 *     another source, such as Hebrew Wikipedia, nothing of it in the repo): any change of a word typed right
 *     is a wrong one. The words of the text are cut at everything that is no letter, as the keyboard cuts
 *     them (an abbreviation "צה"ל" is "צה" and "ל"); a word with a geresh inside is kept as typed by
 *     the keyboard and is not checked.
 *   * Words typed with the touch scatter of the phone (0.24, 0.30, 0.36 key widths, seeds nobody tuned on),
 *     with a learned touch table and without: the sentences' words typed right or reaching another valid
 *     word (every change is harm) and as typos (a gain when right), and the geresh words typed without
 *     their geresh (a gain when it is put back). The bar is ten right for one wrong.
 *   * The held-out rare words the list lacks.
 */
class GereshEvalTest {
    private val after = TestData.corrector("he")
    private val geresh: Set<String> = TestData.lexicon("he").words().filter { '\'' in it }.toSet()
    private val before: Corrector by lazy { TestData.correctorLeaving("he", geresh) }
    private val g = TestData.geometry("he")
    private val keys: List<Char> = TestData.letterRows("he").flatten().mapNotNull { it.singleOrNull() }.filter { it.isLetter() && g.contains(it) }
    /** Every this many words of the list with a geresh are typed without it (all of them take long). */
    private val GERESH_STEP = System.getenv("GERESH_STEP")?.toInt() ?: 5
    private val seeds =(System.getenv("GERESH_SEEDS") ?: "41,42,43").split(",").map { it.trim().toLong() }

    @Test
    fun measure() {
        assumeTrue("set GERESH_EVAL=1 to measure", System.getenv("GERESH_EVAL") != null)
        val out = File("build/geresh-eval").also { it.mkdirs() }.resolve("he.txt").printWriter(Charsets.UTF_8)
        out.println("geresh words in the list: ${geresh.size}")
        loadTime(out)
        for (typed in listOf("צכיה", "ציפס", "צפיס", "גירפה", "גינס", "חברה", "סנדוויץ", "קולג", "מאץ")) for (p in listOf("אכלתי", BigramModel.START)) {
            val r = after.correct(typed, p)
            val b = before.correct(typed, p)
            out.println("PROBE [$p] $typed after: auto=${r.autoCorrection} strip=${r.suggestions.map { it.text }}; before: auto=${b.autoCorrection} strip=${b.suggestions.map { it.text }}")
        }
        prefixControl(out)
        typedRight(out, "sentences", sentenceWords())
        System.getenv("GERESH_TEXT")?.let { path -> typedRight(out, "running text", textWords(File(path))) }
        heldOut(out)
        for (learned in listOf(false, true)) for (sd in listOf(0.24, 0.30, 0.36)) scatter(out, sd, learned)
        out.close()
    }

    /** The list built from its text on the heap, with the words and without: size and the time it takes (median of 7). */
    private fun loadTime(out: java.io.PrintWriter) {
        for ((name, excluded) in listOf("without" to geresh, "with" to emptySet())) {
            val times = (0 until 7).map {
                val t = System.nanoTime()
                val lex = TestData.textLexiconExcluding("he", excluded)
                if (lex.size == 0) error("no words")
                (System.nanoTime() - t) / 1_000_000
            }.sorted()
            val lex = TestData.textLexiconExcluding("he", excluded)
            out.println("LOAD $name the geresh words: ${lex.size} words, text build ${times[3]} ms (median of 7: $times)")
            println("GERESH load $name: ${lex.size} words, ${times[3]} ms")
        }
    }

    /**
     * A word with a prefix that the list has only as its stem ("לצ'יפס") typed right, with no slip: how often
     * the corrector changes it, for the words of the list without a mark (a control, the same code) and for
     * the words with one. A prefix form without a mark is a word the list has too, so the control takes only
     * those the list lacks.
     */
    private fun prefixControl(out: java.io.PrintWriter) {
        val lex = TestData.lexicon("he")
        val plain = DictionaryEvalInputs.rankedWords(lex, "he").filter { it.length >= 4 }.take(6000)
        for (prefix in listOf("ל", "ב")) for ((name, list) in listOf("plain" to plain, "geresh" to geresh.filter { it.length >= 5 }.sorted())) {
            var total = 0
            var changed = 0
            val samples = ArrayList<String>()
            for (w in list) {
                val form = prefix + w
                if (lex.contains(form)) continue
                total++
                val r = after.correct(form, "אכלתי")
                if (r.autoCorrection != null) {
                    changed++
                    if (samples.size < 6) samples += "$form->${r.autoCorrection}"
                }
            }
            out.println("PREFIX-CONTROL $prefix $name: $total prefixed forms the list lacks typed right, changed $changed ($samples)")
            println("GERESH prefix control $prefix $name: $changed of $total")
        }
    }

    private fun sentenceWords(): List<Pair<String, String>> =
        File(TestData.resourceDir, "eval/sentences_he.txt").readLines(Charsets.UTF_8).flatMap { line -> pairs(line) }

    private fun textWords(file: File): List<Pair<String, String>> {
        val limit = System.getenv("GERESH_TOKENS")?.toInt() ?: 120_000
        val out = ArrayList<Pair<String, String>>()
        for (line in file.useLines(Charsets.UTF_8) { it.toList() }) {
            out += pairs(line)
            if (out.size >= limit) break
        }
        return out.take(limit)
    }

    /** The words of [line] with the word before each, cut at what is no letter; a word with a geresh in it is left out. */
    private fun pairs(line: String): List<Pair<String, String>> {
        val words = Regex("[א-ת]+(?:['׳][א-ת]+)*").findAll(line).map { it.value }.toList()
        return words.mapIndexedNotNull { i, w ->
            if ('\'' in w || '׳' in w) return@mapIndexedNotNull null
            w to (if (i == 0) BigramModel.START else words[i - 1])
        }
    }

    private fun typedRight(out: java.io.PrintWriter, name: String, words: List<Pair<String, String>>) {
        var wrongBefore = 0
        var wrongAfter = 0
        val worse = ArrayList<String>()
        var offeredGeresh = 0
        for ((w, p) in words) {
            val rb = before.correct(w, p)
            val ra = after.correct(w, p)
            val b = rb.autoCorrection
            val a = ra.autoCorrection
            if (ra.suggestions.any { '\'' in it.text } && rb.suggestions.none { '\'' in it.text }) {
                offeredGeresh++
                out.println("TYPED-RIGHT-OFFERED $name [$p] $w offered=${ra.suggestions.map { it.text }.filter { '\'' in it }}")
            }
            if (b != null) wrongBefore++
            if (a != null) wrongAfter++
            if (a != b) {
                out.println("TYPED-RIGHT $name [$p] $w before=$b after=$a")
                if (a != null && b == null) worse += w
            }
        }
        out.println("SUMMARY $name: ${words.size} words typed right, changed before $wrongBefore, after $wrongAfter, " +
            "newly changed ${worse.size}: ${worse.distinct().take(40)}; a word with a geresh newly on the strip: $offeredGeresh")
        println("GERESH $name: ${words.size} words typed right, changed before $wrongBefore, after $wrongAfter")
    }

    private fun heldOut(out: java.io.PrintWriter) {
        val words = File(TestData.resourceDir, "eval/heldout_he.txt").readLines(Charsets.UTF_8)
            .map { it.trim() }.filter { it.isNotEmpty() && !after.isKnown(it) }.distinct()
        var changedBefore = 0
        var changedAfter = 0
        for (w in words) for (p in listOf(null, BigramModel.START, "של")) {
            val b = before.correct(w, p).autoCorrection
            val a = after.correct(w, p).autoCorrection
            if (b != null) changedBefore++
            if (a != null) changedAfter++
            if (a != b) out.println("HELD-OUT [$p] $w before=$b after=$a")
        }
        out.println("SUMMARY held-out: ${words.size} rare valid words, changed calls before $changedBefore, after $changedAfter")
        println("GERESH held-out: ${words.size} words, changed before $changedBefore, after $changedAfter")
    }

    /** The made-up habit of a typist: every letter hit a little right and low of its centre, the way a thumb does. */
    private fun learnedTable(): PersonalModel = PersonalModel.fromEntries("he", keys.asSequence().map { c ->
        PersonalModel.Entry(PersonalModel.TOUCH, c.toString(), doubleArrayOf(200.0, 200 * 0.10, 200 * 0.07))
    })

    private fun scatter(out: java.io.PrintWriter, sd: Double, learned: Boolean) {
        val lex = TestData.lexicon("he")
        val sentences = File(TestData.resourceDir, "eval/sentences_he.txt").readLines(Charsets.UTF_8)
            .map { l -> Regex("[א-ת]+").findAll(l).map { it.value }.toList() }.filter { it.isNotEmpty() }
        val gereshTargets = geresh.filter { w -> w.length >= 5 && !lex.contains(w.replace("'", "")) }.sorted()
            .filterIndexed { i, _ -> i % GERESH_STEP == 0 }
        val plainTargets = DictionaryEvalInputs.rankedWords(lex, "he").filter { it.length >= 5 }.take(6000)
            .filterIndexed { i, _ -> i % (GERESH_STEP * 8 / 10).coerceAtLeast(1) == 0 }
        val table = if (learned) learnedTable() else null
        after.personal = table
        before.personal = table
        try {
            val tally = HashMap<String, Int>()
            for (seed in seeds) {
                val r = java.util.Random(seed * 1000 + (sd * 100).toInt())
                fun type(src: String): Pair<String, List<Touch?>> {
                    val sb = StringBuilder()
                    val touches = ArrayList<Touch?>()
                    for (ch in src) {
                        val c = g.center(ch)
                        if (c == null) { sb.append(ch); touches += null; continue }
                        val px = c.first + r.nextGaussian() * sd
                        val py = c.second + r.nextGaussian() * sd
                        val key = keys.minByOrNull { val q = g.center(it)!!; hypot(q.first - px, q.second - py) }!!
                        val q = g.center(key)!!
                        sb.append(key)
                        touches += Touch((px - q.first).toFloat(), (py - q.second).toFloat())
                    }
                    return sb.toString() to touches
                }
                for (x in sentences) for (k in x.indices) {
                    val w = x[k]
                    if (w.length < 3) continue
                    val (typed, touches) = type(w)
                    val prev = if (k == 0) BigramModel.START else x[k - 1]
                    judge(out, tally, if (typed == w || lex.contains(typed)) "whole" else "typo", sd, learned, prev, typed, w, touches)
                }
                for (w in gereshTargets) {
                    val plain = w.replace("'", "")
                    val (typed, touches) = type(plain)
                    if (lex.contains(typed)) continue
                    judge(out, tally, "geresh-left-out", sd, learned, "אכלתי", typed, w, touches)
                }
                // The new words typed with their mark (the apostrophe, the geresh sign), with a prefix, each letter
                // with the scatter: a slip of the finger is the same word with a wrong letter, a gain when put right.
                for (w in gereshTargets) for ((name, form) in listOf(
                    "geresh-apostrophe" to w, "geresh-sign" to w.replace('\'', '׳'), "geresh-prefix-b" to "ב$w", "geresh-prefix-l" to "ל$w",
                )) {
                    // The mark itself is no key of the letter rows: it is typed as it is (the sign comes from the long press).
                    val (typedApostrophes, touches) = type(form.replace('׳', '\''))
                    val typed = if ('׳' in form) typedApostrophes.replace('\'', '׳') else typedApostrophes
                    judge(out, tally, name, sd, learned, "אכלתי", typed, form, touches)
                }
                // A control for the prefix rows, the same code on both sides of the change: the words of the list
                // without a mark, typed with a prefix and the scatter, and the new words the same way, what the
                // corrector answers (right, another word, nothing), with no comparison with the list before.
                for ((name, list) in listOf("plain" to plainTargets, "geresh" to gereshTargets)) for (prefix in listOf("ב", "ל")) for (w in list) {
                    val (typed, touches) = type(prefix + w)
                    if (lex.contains(typed)) continue
                    val a = after.correct(typed, "אכלתי", touches).autoCorrection
                    val cls = when { a == null -> "nothing"; a == prefix + w -> "right"; else -> "WRONG" }
                    tally.merge("control $name prefix $cls", 1, Int::plus)
                }
            }
            val line = tally.entries.sortedBy { it.key }.joinToString("; ") { "${it.key} ${it.value}" }
            out.println("SUMMARY scatter sd=$sd learned=$learned seeds=$seeds: $line")
            println("GERESH scatter sd=$sd learned=$learned: $line")
        } finally {
            after.personal = null
            before.personal = null
        }
    }

    private fun judge(
        out: java.io.PrintWriter, tally: MutableMap<String, Int>, scenario: String, sd: Double, learned: Boolean,
        prev: String, typed: String, want: String, touches: List<Touch?>,
    ) {
        val rb = before.correct(typed, prev, touches)
        val ra = after.correct(typed, prev, touches)
        val b = rb.autoCorrection
        val a = ra.autoCorrection
        // A word without a geresh taken for one with it: put in, or only offered on the strip, where it was not.
        if ('\'' !in want && '׳' !in want) {
            if (a != null && '\'' in a && a != b) tally.merge("$scenario PUT-IN-A-GERESH-WORD", 1, Int::plus)
            val offered = ra.suggestions.map { it.text }.filter { '\'' in it }
            if (offered.isNotEmpty() && rb.suggestions.none { '\'' in it.text }) tally.merge("$scenario OFFERED-A-GERESH-WORD", 1, Int::plus)
            if (offered.isNotEmpty() && rb.suggestions.none { '\'' in it.text })
                out.println("OFFERED sd=$sd learned=$learned $scenario [$prev] $typed want=$want offered=$offered")
        }
        if (a == b) return
        val cat = when {
            a == want && b == null -> "null->right"
            a == want -> "wrong->right"
            a == null -> "other->null"
            b == null -> "null->WRONG"
            b == want -> "right->WRONG"
            else -> "wrong->wrong"
        }
        tally.merge("$scenario $cat", 1, Int::plus)
        out.println("CASE sd=$sd learned=$learned $scenario $cat [$prev] $typed want=$want before=$b after=$a")
    }
}
