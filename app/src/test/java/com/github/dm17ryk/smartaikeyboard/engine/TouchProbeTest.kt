package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.math.hypot
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in probe (off by default): how many corrections a rule adds that are right, and how many are
 * wrong, when the words are typed with touch scatter, the way the phone sees them. Every new
 * correction rule is measured with it; the bar is ten right for one wrong.
 *
 * The evals above have no touches, so a near-key slip costs about 1.0 there and 0.1 to 0.5 on the
 * phone: a rule can look harmless in them and still fire on the wrong word on the phone (#724).
 *
 * Run: `TOUCH_PROBE=ru,en,he` (languages; `1` means all three) and optionally
 * `TOUCH_PROBE_SEEDS=7,8` (the default; pick seeds the rule was not tuned on for a check) and
 * `TOUCH_PROBE_MIN_LEN=7`. The words come from eval/sentences_*.txt and are typed with a Gaussian
 * scatter of 0.28, 0.35 and 0.42 key widths, the nearest key taking the press. Three scenarios:
 * `plain` (ordinary typing, typos only), `drop` (one letter of the first double letter left out,
 * the slip of #704) and `whole` (the word typed right, or reaching another valid word: every
 * change there is harm). Give the scenarios apart: a rule of the `drop` kind gains only in `drop`,
 * and a ratio over all three says little. Only the calls where [baseline] and [candidate] differ
 * are counted: `null->right` and `wrong->right` are gains, `null->WRONG`, `right->WRONG` and
 * `wrong->wrong` are harm, and `lost` (`other->null`) counts corrections the candidate no longer
 * makes, which a rule that holds corrections back would show. The result goes to
 * build/touch-probe/<lang>.txt (the summary at the end of the file, every changed call before it).
 *
 * To measure another rule, change [baseline] and [candidate] and the `drop` scenario.
 */
class TouchProbeTest {
    private val baseline = Corrector.Config(maxResults = 8, doubleSlipMinLength = Int.MAX_VALUE)
    private val candidate = Corrector.Config(maxResults = 8)

    private val languages: List<String>? = System.getenv("TOUCH_PROBE")?.let { v ->
        if (v == "1") listOf("ru", "en", "he") else v.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }
    private val seeds = (System.getenv("TOUCH_PROBE_SEEDS") ?: "7,8").split(",").map { it.trim().toLong() }
    private val minLen = System.getenv("TOUCH_PROBE_MIN_LEN")?.toInt() ?: 7

    private val doubled = Regex("(\\p{L})\\1")

    @Test
    fun scatter() {
        assumeTrue("set TOUCH_PROBE=ru,en,he to measure", languages != null)
        for (lang in languages.orEmpty()) scatter(lang)
    }

    private fun scatter(lang: String) {
        val out = outFile(lang)
        val old = TestData.corrector(lang, baseline)
        val new = TestData.corrector(lang, candidate)
        val lex = TestData.lexicon(lang)
        val g = TestData.geometry(lang)
        val sentences = File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8)
            .map { l -> Regex("\\p{L}+").findAll(l.lowercase()).map { it.value }.toList() }.filter { it.isNotEmpty() }
        val keys = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull()?.lowercaseChar() }
            .filter { it.isLetter() && g.contains(it) }
        // scenario, length of the word meant, category -> count
        val tally = HashMap<Triple<String, Int, String>, Int>()
        val calls = HashMap<String, Int>()
        for (seed in seeds) {
            val r = java.util.Random(seed)
            for (sd in listOf(0.28, 0.35, 0.42)) for (x in sentences) for (k in x.indices) {
                val w = x[k]
                if (w.length < minLen) continue
                val dbl = doubled.find(w)
                for (scenario in listOf("plain", "drop", "whole")) {
                    val src = if (scenario == "drop") dbl?.let { w.removeRange(it.range.first, it.range.first + 1) } ?: continue else w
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
                    val typed = sb.toString()
                    // `whole`: the word typed right, or reaching another valid word, with the same scatter:
                    // any change there is harm. The other scenarios are typos, valid words left out.
                    val valid = typed == w || lex.contains(typed)
                    if (valid != (scenario == "whole")) continue
                    calls.merge(scenario, 1, Int::plus)
                    val prev = if (k == 0) BigramModel.START else x[k - 1]
                    val before = old.correct(typed, prev, touches)
                    val after = new.correct(typed, prev, touches)
                    if (after.autoCorrection == before.autoCorrection) continue
                    val good = after.autoCorrection?.lowercase() == w
                    val beforeGood = before.autoCorrection?.lowercase() == w
                    val cat = when {
                        good && before.autoCorrection == null -> "null->right"
                        good -> "wrong->right"
                        after.autoCorrection == null -> "other->null"
                        before.autoCorrection == null -> "null->WRONG"
                        beforeGood -> "right->WRONG"
                        else -> "wrong->wrong"
                    }
                    tally.merge(Triple(scenario, w.length, cat), 1, Int::plus)
                    out.println("CASE $lang seed=$seed sd=$sd $scenario $cat [${prev.replace(BigramModel.START, "<s>")}] $typed want=$w " +
                        "before=${before.autoCorrection} after=${after.autoCorrection} kept=${before.kept?.tag}")
                }
            }
        }
        out.println("SUMMARY $lang seeds=$seeds typed-wrong calls $calls")
        for (from in minLen..12) {
            val row = listOf("plain", "drop", "whole").joinToString("; ") { sc ->
                val right = count(tally, sc, from) { it.endsWith("right") }
                val wrong = count(tally, sc, from) { it.endsWith("WRONG") }
                val lost = count(tally, sc, from) { it == "other->null" }
                "$sc $right:$wrong lost $lost"
            }
            val right = count(tally, null, from) { it.endsWith("right") }
            val wrong = count(tally, null, from) { it.endsWith("WRONG") }
            val lost = count(tally, null, from) { it == "other->null" }
            out.println("SUMMARY $lang word length >= $from: right $right wrong $wrong lost $lost ($row)")
        }
        out.close()
    }

    private fun count(t: Map<Triple<String, Int, String>, Int>, scenario: String?, from: Int, cat: (String) -> Boolean) =
        t.filter { (k, _) -> (scenario == null || k.first == scenario) && k.second >= from && cat(k.third) }.values.sum()

    /**
     * Valid words the dictionary lacks (the held-out words), 9 letters or more, typed as they are:
     * how many does the candidate change that the baseline leaves alone? Alone and after a few words.
     */
    @Test
    fun rareWords() {
        assumeTrue("set TOUCH_PROBE=ru,en,he to measure", languages != null)
        for (lang in languages.orEmpty()) {
            val out = File("build/touch-probe").also { it.mkdirs() }.resolve("rare_$lang.txt").printWriter(Charsets.UTF_8)
            val old = TestData.corrector(lang, baseline)
            val new = TestData.corrector(lang, candidate)
            val words = File(TestData.resourceDir, "eval/heldout_$lang.txt").readLines(Charsets.UTF_8)
                .map { it.trim().lowercase() }.filter { it.length >= 9 && !new.isKnown(it) }.distinct()
            val prevs = listOf(null, BigramModel.START, "the", "это", "של")
            var tested = 0
            var withDouble = 0
            val changed = ArrayList<String>()
            for (w in words) {
                tested++
                if (doubled.containsMatchIn(w)) withDouble++
                for (p in prevs) {
                    val a = if (p == null) old.correct(w) else old.correct(w, p)
                    val b = if (p == null) new.correct(w) else new.correct(w, p)
                    if (a.autoCorrection != b.autoCorrection) changed += "$w after ${p ?: "-"}: ${a.autoCorrection} -> ${b.autoCorrection}"
                }
            }
            changed.forEach { out.println("CHANGED $it") }
            out.println("RARE $lang: ${words.size} valid words of 9+ letters missing from the dictionary ($withDouble with a double letter), changed calls: ${changed.size}")
            out.close()
        }
    }

    private fun outFile(lang: String) =
        File("build/touch-probe").also { it.mkdirs() }.resolve("$lang.txt").printWriter(Charsets.UTF_8)
}
