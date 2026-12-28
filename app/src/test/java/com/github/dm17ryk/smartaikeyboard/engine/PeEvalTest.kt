package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in measurement of the Hebrew loan words that end in פ (#868): the same corrector with the words and
 * without them (the list as it was), what each does with the same input.
 *
 * Run: `PE_EVAL=1`; `PE_TEXT` is the running text of a file made of another source (Hebrew Wikipedia),
 * `PE_TOKENS` how many of its words. It writes build/pe-eval/he.txt: every call that differs, then a summary.
 *   * Words typed right (the sentences of the repo, the running text): a change of one is wrong.
 *   * Words with the final ף typed with a פ ("סופ", "כספ", "בסופ"): the right word must win, as before.
 *   * The loan words and their prefixed forms typed right: changed before, after.
 *   * The word typed with a ף ("קליף" for "קליפ"): put right to the loan word, or left as a word.
 */
class PeEvalTest {
    private val after = TestData.corrector("he")
    private val lexicon = TestData.lexicon("he")
    private val pe: Set<String> = lexicon.words().filter { it.endsWith('פ') }.toSet()
    private val before: Corrector by lazy { TestData.correctorLeaving("he", pe) }
    private val contexts = listOf("אכלתי", BigramModel.START)
    private val prefixes = listOf("", "ה", "ב", "ל")

    @Test
    fun measure() {
        assumeTrue("set PE_EVAL=1 to measure", System.getenv("PE_EVAL") != null)
        val out = File("build/pe-eval").also { it.mkdirs() }.resolve("he.txt").printWriter(Charsets.UTF_8)
        out.println("words that end in a non-final פ in the list: ${pe.size}")
        typedRight(out, "sentences", sentenceWords())
        System.getenv("PE_TEXT")?.let { typedRight(out, "running text", textWords(File(it))) }
        finalForms(out)
        loanWords(out)
        slipsToFinal(out)
        out.close()
    }

    private fun sentenceWords(): List<Pair<String, String>> =
        File(TestData.resourceDir, "eval/sentences_he.txt").readLines(Charsets.UTF_8).flatMap { pairs(it) }

    private fun textWords(file: File): List<Pair<String, String>> {
        val limit = System.getenv("PE_TOKENS")?.toInt() ?: 120_000
        val out = ArrayList<Pair<String, String>>()
        for (line in file.useLines(Charsets.UTF_8) { it.toList() }) {
            out += pairs(line)
            if (out.size >= limit) break
        }
        return out.take(limit)
    }

    private fun pairs(line: String): List<Pair<String, String>> {
        val words = Regex("[א-ת]+(?:['׳][א-ת]+)*").findAll(line).map { it.value }.toList()
        return words.mapIndexedNotNull { i, w ->
            if ('\'' in w || '׳' in w) null else w to (if (i == 0) BigramModel.START else words[i - 1])
        }
    }

    private fun typedRight(out: java.io.PrintWriter, name: String, words: List<Pair<String, String>>) {
        var wrongBefore = 0
        var wrongAfter = 0
        val worse = ArrayList<String>()
        for ((w, p) in words) {
            val b = before.correct(w, p).autoCorrection
            val a = after.correct(w, p).autoCorrection
            if (b != null) wrongBefore++
            if (a != null) wrongAfter++
            if (a != b) {
                out.println("TYPED-RIGHT $name [$p] $w before=$b after=$a")
                if (a != null && b == null) worse += w
            }
        }
        out.println("SUMMARY $name: ${words.size} words typed right, changed before $wrongBefore, after $wrongAfter, newly changed ${worse.size}: ${worse.distinct().take(40)}")
        println("PE $name: ${words.size} words typed right, changed before $wrongBefore, after $wrongAfter")
    }

    /** The words of the list with a final ף, typed with a פ: the same word must come out, before and after. */
    private fun finalForms(out: java.io.PrintWriter) {
        val ranked = DictionaryEvalInputs.rankedWords(lexicon, "he").filter { it.endsWith('ף') && it.length >= 3 }.take(1500)
        var calls = 0
        var rightBefore = 0
        var rightAfter = 0
        for (w in ranked) for (prefix in prefixes) {
            val right = prefix + w
            val typed = right.dropLast(1) + 'פ'
            if (lexicon.contains(typed)) continue
            for (p in contexts) {
                calls++
                val b = before.correct(typed, p).autoCorrection
                val a = after.correct(typed, p).autoCorrection
                if (b == right) rightBefore++
                if (a == right) rightAfter++
                if (a != b) out.println("FINAL-FORM [$p] $typed right=$right before=$b after=$a")
            }
        }
        out.println("SUMMARY final forms typed with פ: $calls calls, right before $rightBefore, right after $rightAfter")
        println("PE final forms typed with a פ: $calls calls, right before $rightBefore, after $rightAfter")
    }

    /** The loan words, alone and with a prefix, typed right. */
    private fun loanWords(out: java.io.PrintWriter) {
        var calls = 0
        var changedBefore = 0
        var changedAfter = 0
        for (w in pe.sorted()) for (prefix in prefixes) {
            val typed = prefix + w
            if (prefix.isNotEmpty() && lexicon.contains(typed)) continue
            for (p in contexts) {
                calls++
                val b = before.correct(typed, p).autoCorrection
                val a = after.correct(typed, p).autoCorrection
                if (b != null) changedBefore++
                if (a != null) {
                    changedAfter++
                    out.println("LOAN-WORD-CHANGED [$p] $typed -> $a")
                }
            }
        }
        out.println("SUMMARY loan words typed right: $calls calls, changed before $changedBefore, after $changedAfter")
        println("PE loan words typed right: $calls calls, changed before $changedBefore, after $changedAfter")
    }

    /** A loan word typed with ף at its end, where the list has no word so spelled: is it put right? */
    private fun slipsToFinal(out: java.io.PrintWriter) {
        var calls = 0
        var putRight = 0
        var left = 0
        for (w in pe.sorted()) {
            val typed = w.dropLast(1) + 'ף'
            if (lexicon.contains(typed)) continue
            for (p in contexts) {
                calls++
                val a = after.correct(typed, p).autoCorrection
                if (a == w) putRight++ else if (a == null) left++
                if (a != w) out.println("SLIP-TO-FINAL [$p] $typed -> $a (the word is $w)")
            }
        }
        out.println("SUMMARY loan words typed with ף: $calls calls, put right $putRight, left as typed $left")
        println("PE loan words typed with a ף: $calls calls, put right $putRight, left $left")
    }
}
