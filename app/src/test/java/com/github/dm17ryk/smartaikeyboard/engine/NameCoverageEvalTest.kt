package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How many names and brands typed in lower case come out with their capitals, and how many ordinary
 * words do (#643). Three parts, every one printed as a table for the PR:
 *
 * - **Test list** (eval/names/names_<lang>.txt): common first names and well-known brands, typed in
 *   lower case after a neutral word ("и", "and"). A sure name should be **capitalised**; one marked
 *   " ?" is also an ordinary word ("роза", "bill") and must not be (**wrong**), only offered.
 * - **Context** (eval/names/context_<lang>.txt, sentences written by hand; and Tatoeba's held-out
 *   sentences): every word whose lower case is a " ?" form of the test list, typed in lower case after
 *   the word before it. Written with a capital: **right capital** or **left as typed** (offered or not);
 *   written in lower case: **right lower** or **wrong capital**.
 * - The harm on ordinary words over every held-out sentence is [ProperNounsEvalTest]'s "wrongly
 *   capitalised" column.
 *
 * Hebrew has no letter case: no list, no context, nothing changes (checked at the end). The lists are
 * made by hand, and the sentences are Tatoeba's held-out ones or written for this eval: no user text.
 */
class NameCoverageEvalTest {

    private data class Listed(val kind: String, val form: String, val ambiguous: Boolean)

    private fun listed(lang: String): List<Listed> =
        File(TestData.resourceDir, "eval/names/names_$lang.txt").readLines(Charsets.UTF_8)
            .map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
            .map { line -> line.split(' ').let { Listed(it[0], it[1], it.getOrNull(2) == "?") } }

    /** What the strip shows besides the typed word (as ProperNounsTest.shownOnStrip). */
    private fun shownOnStrip(result: Corrector.Result): List<String> {
        val auto = result.autoCorrection
        val others = result.suggestions.map { it.text }.filter { it != auto && it != result.typed }
        return listOfNotNull(auto) + others.take(if (auto != null) 1 else 2)
    }

    private class Tally {
        var total = 0; var capitalised = 0; var offered = 0; var left = 0; var changed = 0; var unknown = 0
        fun pct(n: Int) = if (total == 0) "-" else String.format(Locale.ROOT, "%.1f", 100.0 * n / total)
    }

    private fun listTallies(lang: String, c: Corrector, lexicon: Lexicon): Map<String, Tally> {
        val out = linkedMapOf<String, Tally>()
        for (e in listed(lang)) {
            val t = out.getOrPut(e.kind + if (e.ambiguous) ALSO_A_WORD else "") { Tally() }
            val typed = e.form.lowercase()
            val result = c.correct(typed, NEUTRAL.getValue(lang))
            val outWord = result.autoCorrection ?: typed
            t.total++
            if (!lexicon.contains(typed)) t.unknown++
            when {
                outWord == e.form -> t.capitalised++
                outWord == typed && e.form in shownOnStrip(result) -> t.offered++
                outWord == typed -> t.left++
                else -> t.changed++
            }
        }
        return out
    }

    private class Context {
        var capitals = 0; var rightCapital = 0; var leftAsTyped = 0
        var lower = 0; var rightLower = 0; var wrongCapital = 0
        fun pct(n: Int, of: Int) = if (of == 0) "-" else String.format(Locale.ROOT, "%.1f", 100.0 * n / of)
    }

    /** Words after another word: (previous word, word as written); the split of ProperNounsEvalTest. */
    private fun pairs(sentence: String): List<Pair<String, String>> {
        val words = WORD.findAll(sentence).toList()
        return words.zipWithNext().filter { (a, b) -> JOINER.matches(sentence.substring(a.range.last + 1, b.range.first)) }
            .map { (a, b) -> a.value to b.value }
    }

    private fun context(lang: String, c: Corrector, file: File): Context {
        val ambiguous = listed(lang).filter { it.ambiguous }.mapTo(HashSet()) { it.form.lowercase() }
        val s = Context()
        for (sentence in file.readLines(Charsets.UTF_8).filter { it.isNotBlank() && !it.startsWith("#") }) {
            for ((previous, written) in pairs(sentence)) {
                val typed = written.lowercase()
                if (typed !in ambiguous) continue
                val out = c.correct(typed, previous.lowercase()).autoCorrection ?: typed
                if (written != typed) {
                    s.capitals++
                    if (out == written) s.rightCapital++ else if (out == typed) s.leftAsTyped++
                } else {
                    s.lower++
                    if (out == typed) s.rightLower++ else if (out.lowercase() == typed) s.wrongCapital++
                }
            }
        }
        return s
    }

    @Test
    fun `names and brands on the test list, and words that are also names in context`() {
        val failures = ArrayList<String>()
        val report = buildString {
            appendLine("Test list, typed in lower case after a neutral word (\"и\", \"and\"):")
            appendLine("| lang | kind | forms | capitalised % | offered only % | left as typed % | changed % | not in dictionary |")
            appendLine("|---|---|---:|---:|---:|---:|---:|---:|")
            for (lang in LANGS) {
                val c = TestData.corrector(lang, withNames = true)
                for ((kind, t) in listTallies(lang, c, TestData.lexicon(lang))) {
                    appendLine(
                        "| $lang | $kind | ${t.total} | ${t.pct(t.capitalised)} | ${t.pct(t.offered)} | ${t.pct(t.left)} | " +
                            "${t.pct(t.changed)} | ${t.unknown} |",
                    )
                    if (kind.endsWith(ALSO_A_WORD) && t.capitalised > 0) failures += "$lang $kind: ${t.capitalised} capitalised with no cue"
                    val floor = NAME_FLOOR[lang]
                    if (kind == "name" && floor != null && t.capitalised * 100 < floor * t.total) {
                        failures += "$lang names: ${t.pct(t.capitalised)}% capitalised, under $floor%"
                    }
                }
            }
            appendLine()
            appendLine("Words that are also names, in context (typed in lower case after the word before):")
            appendLine("| lang | sentences | written with a capital | right capital % | left as typed % | written in lower case | right lower % | wrong capital % |")
            appendLine("|---|---|---:|---:|---:|---:|---:|---:|")
            for (lang in LANGS) {
                val c = TestData.corrector(lang, withNames = true)
                for ((name, file) in listOf(
                    "by hand" to File(TestData.resourceDir, "eval/names/context_$lang.txt"),
                    "held-out" to File(TestData.resourceDir, "eval/sentences_$lang.txt"),
                )) {
                    val s = context(lang, c, file)
                    appendLine(
                        "| $lang | $name | ${s.capitals} | ${s.pct(s.rightCapital, s.capitals)} | ${s.pct(s.leftAsTyped, s.capitals)} | " +
                            "${s.lower} | ${s.pct(s.rightLower, s.lower)} | ${s.pct(s.wrongCapital, s.lower)} |",
                    )
                    if (s.wrongCapital > 0) failures += "$lang $name: ${s.wrongCapital} ordinary words given a capital"
                    if (name == "by hand" && s.rightCapital * 100 < CONTEXT_FLOOR * s.capitals) {
                        failures += "$lang $name: ${s.pct(s.rightCapital, s.capitals)}% right capitals, under $CONTEXT_FLOOR%"
                    }
                }
            }
            appendLine()
            appendLine("he: no letter case, so no list and no context rule; nothing changes.")
        }
        println(report)
        val he = TestData.corrector("he")
        val heNamed = TestData.corrector("he", withNames = true)
        for (word in listOf("שלום", "ישראל", "רוזה", "ורה")) assertEquals(word, he.correct(word, "של"), heNamed.correct(word, "של"))
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private companion object {
        const val ALSO_A_WORD = " (also a word)"
        /**
         * The share (%) of the test list's sure names that must get their capital: master (#370) had
         * 35.1 (ru) and 80.3 (en); #643 brought 75.7 and 93.4.
         */
        val NAME_FLOOR = mapOf("ru" to 70, "en" to 90)
        /** The share (%) of the hand-written context sentences' names that must get their capital (#643: 65.4 ru, 70.4 en). */
        const val CONTEXT_FLOOR = 60
        val LANGS = listOf("ru", "en")
        val NEUTRAL = mapOf("ru" to "и", "en" to "and")
        val WORD = Regex("""[\p{L}\p{M}]+""")
        val JOINER = Regex("""^[ ,]*$|^[-'’]$""")
    }
}
