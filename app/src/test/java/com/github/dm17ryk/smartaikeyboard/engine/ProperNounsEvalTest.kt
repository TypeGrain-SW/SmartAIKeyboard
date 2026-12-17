package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Case-aware eval of proper nouns (#370): every word of the held-out sentences that follows another
 * word (not a sentence start, where Shift decides) is typed in lower case, and the corrector with its
 * names list puts it in, as on the phone. It counts:
 * - **restored**: words written with a capital that come out exactly as written ("Paris", "YouTube");
 * - **offered**: of the rest, those whose written form is on the strip, one tap away;
 * - **wrongly capitalised**: words written in lower case that come out capitalised (the harm).
 *
 * Shipped languages use the app's lists (assets/names); German and Ukrainian, not shipped, use test
 * lists made the same way (sim/lang/<code>/names.txt) and show the method on another cased language,
 * German capitalising every noun. The sentences are Tatoeba's held-out ones (every 50th by id), never
 * counted into the lists. Report-only beyond the bounds below.
 */
class ProperNounsEvalTest {

    private data class Score(
        val capitals: Int, val restored: Int, val offered: Int,
        val lower: Int, val wronglyCapitalised: Int, val wrongBefore: Int, val wrongAfter: Int,
    ) {
        fun pct(n: Int, of: Int) = if (of == 0) "-" else String.format(Locale.ROOT, "%.1f", 100.0 * n / of)
    }

    private fun shipped(code: String) = Triple(
        File(TestData.resourceDir, "eval/sentences_$code.txt"),
        TestData.corrector(code),
        TestData.corrector(code, withNames = true),
    )

    private fun testOnly(code: String): Triple<File, Corrector, Corrector> {
        val dir = File(TestData.resourceDir, "sim/lang/$code")
        val rows = TestData.letterRows(File(dir, "layout.xml"))
        val shift = TestData.shiftKey(File(dir, "layout.xml"))
        val lexicon = File(dir, "dict.txt").bufferedReader(Charsets.UTF_8).use { Lexicon.load(it) }
        val names = TestData.properNouns(File(dir, "names.txt"))
        return Triple(
            File(dir, "sentences.txt"),
            Languages.buildCorrector(LanguageRules.builtIn(code), lexicon, rows, shift),
            Languages.buildCorrector(LanguageRules.builtIn(code), lexicon, rows, shift, properNouns = names),
        )
    }

    /** Words after another word: (previous word, word as written). The split is the generator's (tools/make_proper_nouns.py). */
    private fun pairs(sentence: String): List<Pair<String, String>> {
        val words = WORD.findAll(sentence).toList()
        return words.zipWithNext().filter { (a, b) -> JOINER.matches(sentence.substring(a.range.last + 1, b.range.first)) }
            .map { (a, b) -> a.value to b.value }
            .filter { (_, w) -> w.length == 1 || w != w.uppercase() } // all capitals: typed with Caps Lock
    }

    private fun score(file: File, plain: Corrector, named: Corrector): Score {
        var capitals = 0; var restored = 0; var offered = 0
        var lower = 0; var wrongCaps = 0; var wrongBefore = 0; var wrongAfter = 0
        for (sentence in file.readLines(Charsets.UTF_8).filter { it.isNotBlank() }) {
            for ((previous, written) in pairs(sentence)) {
                val typed = written.lowercase()
                val context = previous.lowercase()
                val result = named.correct(typed, context)
                val out = result.autoCorrection ?: typed
                val before = plain.correct(typed, context).autoCorrection ?: typed
                if (before != written) wrongBefore++
                if (out != written) wrongAfter++
                if (written != typed) {
                    capitals++
                    when {
                        out == written -> restored++
                        result.suggestions.take(STRIP).any { it.text == written } -> offered++
                    }
                } else {
                    lower++
                    if (out != typed && out.lowercase() == typed) wrongCaps++
                }
            }
        }
        return Score(capitals, restored, offered, lower, wrongCaps, wrongBefore, wrongAfter)
    }

    @Test
    fun `names come back with their capitals, and lower-case words are almost never capitalised`() {
        val rows = linkedMapOf(
            "en" to shipped("en"), "ru" to shipped("ru"), "de" to testOnly("de"), "uk" to testOnly("uk"),
        ).mapValues { (_, t) -> score(t.first, t.second, t.third) }
        val report = buildString {
            appendLine("| lang | capitalised words | restored % | offered % | lower-case words | wrongly capitalised % | words wrong without names % | with names % |")
            appendLine("|---|---:|---:|---:|---:|---:|---:|---:|")
            for ((lang, s) in rows) {
                appendLine(
                    "| $lang | ${s.capitals} | ${s.pct(s.restored, s.capitals)} | ${s.pct(s.offered, s.capitals)} | ${s.lower} | " +
                        "${s.pct(s.wronglyCapitalised, s.lower)} | ${s.pct(s.wrongBefore, s.capitals + s.lower)} | ${s.pct(s.wrongAfter, s.capitals + s.lower)} |",
                )
            }
        }
        println(report)
        for ((lang, s) in rows) {
            assertTrue("$lang: lower-case words wrongly capitalised\n$report", s.wronglyCapitalised * 1000 <= s.lower * MAX_WRONG_PER_MILLE)
            assertTrue("$lang: more words wrong with names than without\n$report", s.wrongAfter <= s.wrongBefore)
        }
        for ((lang, floor) in MIN_RESTORED_PCT) {
            val s = rows.getValue(lang)
            assertTrue("$lang: names restored\n$report", s.restored * 100 >= s.capitals * floor)
        }
    }

    private companion object {
        val WORD = Regex("""[\p{L}\p{M}]+""")
        val JOINER = Regex("""^[ ,]*$|^[-'’]$""")
        /** What the strip shows besides the typed word. */
        const val STRIP = 2
        /** At most this many lower-case words per thousand come out capitalised. */
        const val MAX_WRONG_PER_MILLE = 5
        /**
         * At least this share (%) of the capitalised words after another word come back in the shipped
         * languages (measured 77.4 and 37.3). Russian is lower: Tatoeba's most common name, Том, and its
         * forms Тома and Тому (88 of the 370) are also ordinary words ("том", "тома", "тому назад"), so
         * they are never capitalised, and Томе and Томом (about 15 more) are only offered: "во втором томе",
         * "с первым томом" are the volume. So are Боб and its forms ("боб", a bean). Polite Вы and Бог
         * are not names at all.
         */
        val MIN_RESTORED_PCT = mapOf("en" to 75, "ru" to 35)
    }
}
