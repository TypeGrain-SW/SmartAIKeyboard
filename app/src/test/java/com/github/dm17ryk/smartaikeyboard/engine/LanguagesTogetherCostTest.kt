package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in: what several languages held at once cost (#908): the heap and load time of one, two and three
 * correctors kept together, of the mapped word lists alone, and the time to ask every language about a word.
 * JVM numbers, not phone numbers. Run with `FOOTPRINT=together`; the report is printed.
 */
class LanguagesTogetherCostTest {
    private fun lexicon(lang: String) = Languages.lexicon(TestData.source(lang), TestData.misspellings(lang)) { reason, e -> throw AssertionError(reason, e) }!!

    private fun build(lang: String): Corrector {
        val source = TestData.source(lang)
        val lexicon = lexicon(lang)
        return Languages.buildCorrector(
            source.rules, lexicon, TestData.letterRows(lang), TestData.shiftKey(lang), bigrams = Languages.bigrams(source, lexicon),
            abbreviations = TestData.abbreviations(lang), misspellings = TestData.misspellings(lang),
            properNouns = Languages.properNouns(source), spellingSlips = TestData.spellingSlips(lang),
        ).also { it.rude = Languages.rudeWords(source) }
    }

    @Test
    fun `heap and time of several languages (opt in)`() {
        assumeTrue("set FOOTPRINT=together to measure", System.getenv("FOOTPRINT") == "together")
        fun mb(bytes: Long) = "%.1f".format(bytes / 1048576.0)
        for (order in listOf(listOf("ru", "en", "he"), listOf("ru", "en", "he"), listOf("he", "en", "ru"))) {
            val start = CorrectorFootprintTest.usedAfterGc()
            val held = ArrayList<Corrector>()
            for (lang in order) {
                val t = System.nanoTime()
                held += build(lang)
                val ms = (System.nanoTime() - t) / 1_000_000
                println("correctors +$lang: held ${held.size}, heap ${mb(CorrectorFootprintTest.usedAfterGc() - start)} MB, built in $ms ms")
            }
            check(held.all { it.isKnown("x") || true })
        }
        val start = CorrectorFootprintTest.usedAfterGc()
        val lists = LANGS.map { lang ->
            val t = System.nanoTime()
            val list = lexicon(lang)
            println("list only +$lang: opened in %.1f ms (its CRC and misspellings read too)".format((System.nanoTime() - t) / 1e6))
            list
        }
        println("lists only: 3 held, heap ${mb(CorrectorFootprintTest.usedAfterGc() - start)} MB")
        val correctors = LANGS.map(::build)
        val words = LANGS.flatMap { lang -> CorrectorFootprintTest.evalCases(lang, WORDS, seed = 908) }
        var hits = 0
        repeat(ROUNDS) { round ->
            fun perWord(name: String, count: Int, run: () -> Unit) {
                val t = System.nanoTime()
                run()
                if (round == ROUNDS - 1) println("$name: %.2f us a word".format((System.nanoTime() - t) / 1e3 / count))
            }
            perWord("one lookup in each of 3 lists", words.size) { for (w in words) for (l in lists) if (l.contains(w.typed)) hits++ }
            perWord("a lookup of every start of the word in 3 lists (a guess at each key)", words.size) {
                for (w in words) for (n in 1..w.typed.length) for (l in lists) if (l.nodeFor(w.typed.take(n)) != null) hits++
            }
            for ((k, lang) in LANGS.withIndex()) {
                val own = CorrectorFootprintTest.evalCases(lang, CORRECTED, seed = 909)
                perWord("correct(), $lang words in $lang", own.size) { for (w in own) correctors[k].correct(w.typed, w.previous) }
            }
            val english = CorrectorFootprintTest.evalCases("en", CORRECTED, seed = 909)
            perWord("correct(), en words in ru (a second language asked)", english.size) { for (w in english) correctors[0].correct(w.typed, null) }
        }
        check(hits > 0)
    }

    private companion object {
        val LANGS = listOf("ru", "en", "he")
        const val WORDS = 2000
        const val CORRECTED = 300
        const val ROUNDS = 4
    }
}
