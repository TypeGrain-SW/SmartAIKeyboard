package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LetterPlaces
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.TouchedPage
import com.github.dm17ryk.smartaikeyboard.engine.WrongLetters
import com.github.dm17ryk.smartaikeyboard.engine.WrongLetters.RANK_LIMITS
import com.github.dm17ryk.smartaikeyboard.engine.WrongLetters.RANK_LIMITS_IF_CORRECTED
import java.io.File
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Words typed by place on the wrong page of a phone (#982): how often the meant word is found, and how often a
 * word is offered that was not meant, by today's guess (the places of a computer keyboard, [WrongLetters]) and
 * by the touches read against the other page as the phone draws it ([TouchedPage]).
 *
 * The words are those of the mixed messages (#977), typed by [FittedTypist] in two ways: by the places of the
 * phone's own page, or on the keys that lie at the word's places of a computer keyboard. The harm is counted on
 * the held-out sentences and rare words, typed on their own page.
 *
 * The words are typed by the fit of 2026-12-11 ([SimTypists.modelOf20261211]), with which the limits were set: a gate
 * that compares with old numbers needs the old input (#1132).
 *
 * CI runs a small part with limits. The whole count is opt in: `PLACE_EVAL=tuning`, also with other settings, to
 * choose by; `PLACE_EVAL=frozen` for the last numbers only. The numbers of 2026-12-29 are in #982 and its PR.
 */
class WordsByPlaceEvalTest {

    /** One typed word: what is on the screen, its touches, and what the page's corrector says of it. */
    private class Case(val meant: String, val typed: String, val touches: List<Touch?>, val here: String, val corrector: Corrector, val others: List<String>, context: String?) {
        val result: Corrector.Result? = if (typed.length >= 3) corrector.correct(typed, context, touches) else null
        val something = result == null || WrongLetters.meansSomething(typed, typed.lowercase(Locale.ROOT), corrector, result)
        val corrected = result?.autoCorrection != null
        val today = if (result == null || something) null else
            WrongLetters.offer(typed, placesOf(here), others.map(::pageOf), corrector, result)?.text
        /** What the keyboard offers. */
        val app = if (result == null || something) null else
            WrongLetters.offer(typed, placesOf(here), others.map(::pageOf), corrector, result, touches, touchedOf(here))?.text
        /** Every word of another page the touches may have meant, with what its slips cost. */
        val found: List<TouchedPage.Found> = if (something) emptyList() else others.flatMap { there ->
            TouchedPage.read(typed.lowercase(Locale.ROOT), touches, touchedOf(here), touchedOf(there), TestData.lexicon(there), WIDEST)
        }

        fun touched(s: Setting): String? {
            val limits = if (corrected) RANK_LIMITS_IF_CORRECTED else RANK_LIMITS
            val limit = limits[minOf(typed.length, limits.lastIndex)] * s.share
            return found.filter { it.cost <= s.slack && it.id < limit }.minByOrNull { it.cost + it.surprise }?.word
        }
    }

    private class Setting(val slack: Double, val share: Double)

    private class Count { var n = 0; var found = 0; var wrong = 0
        fun add(offer: String?, meant: String) { n++; if (offer != null) { if (same(offer, meant)) found++ else wrong++ } }
        override fun toString() = "%5.1f/%4.1f".format(Locale.ROOT, 100.0 * found / maxOf(1, n), 100.0 * wrong / maxOf(1, n))
    }

    @Test
    fun `how often a word typed by place is found (opt in)`() {
        val set = System.getenv("PLACE_EVAL")
        assumeTrue("set PLACE_EVAL to tuning or frozen", set in MixedMessages.SETS)
        count(set!!, full = true).forEach { report(it, if (set == MixedMessages.FROZEN) emptyList() else SETTINGS) }
    }

    @Test
    fun `words typed by the phone's places are offered, and hardly ever a word meant on its own page`() {
        for (groups in count(MixedMessages.TUNING, full = false)) for ((name, cases) in groups) {
            val c = Count().also { c -> cases.forEach { c.add(it.app, it.meant) } }
            println("PLACE $name: ${cases.size}, found/wrong % $c ${notMeant(cases)}")
            when {
                name.endsWith("typed right") -> assertEquals(name, 0, c.wrong)
                // Half a word, too, may be nothing yet on its own page and a word of another by chance.
                name.startsWith("harm") -> assertTrue("$name: ${c.wrong}", c.wrong <= maxOf(2.0, cases.size * MOST_HARM))
                else -> {
                    assertTrue("$name: found ${c.found} of ${cases.size}", c.found >= cases.size * LEAST_FOUND)
                    assertTrue("$name: wrong ${c.wrong} of ${cases.size}", c.wrong <= maxOf(2.0, cases.size * MOST_WRONG))
                }
            }
        }
    }

    private fun count(set: String, full: Boolean): List<Map<String, List<Case>>> {
        // Everything shared is loaded first: then each page's own corrector is asked by one thread only.
        val langs = listOf("en", "ru", "he")
        langs.forEach { SimLanguage.load(it); correctorOf(it); pageOf(it); touchedOf(it) }
        SimTypists.modelOf20261211
        val pool = Executors.newFixedThreadPool(langs.size)
        try {
            return pool.invokeAll(langs.map { here -> Callable { groups(here, set, full) } }).map { it.get() }
        } finally { pool.shutdown() }
    }

    private fun report(groups: Map<String, List<Case>>, settings: List<Setting>) {
        for ((name, cases) in groups) {
            fun count(offer: (Case) -> String?) = Count().also { c -> cases.forEach { c.add(offer(it), it.meant) } }
            println("PLACE $name: ${cases.size}, found/wrong %, computer places only ${count { it.today }}, touches first ${count { it.app }}")
            if (settings.isEmpty()) continue
            println("  touches: " + settings.joinToString("  ") { s -> "%.0f,%.1f=${count { it.touched(s) }}".format(Locale.ROOT, s.slack, s.share) })
            println("  computer places first: " + settings.joinToString("  ") { s -> "%.0f,%.1f=${count { it.today ?: it.touched(s) }}".format(Locale.ROOT, s.slack, s.share) })
            println("  not meant: " + notMeant(cases))
        }
    }

    private fun notMeant(cases: List<Case>) =
        cases.mapNotNull { c -> c.app?.takeIf { !same(it, c.meant) }?.let { "${c.meant}: ${c.typed} -> $it" } }.shuffled(Random(1)).take(12)

    private fun groups(here: String, set: String, full: Boolean): Map<String, List<Case>> {
        val out = LinkedHashMap<String, List<Case>>()
        val corrector = correctorOf(here)
        val rnd = Random(SEED)
        // Shift and Delete as wide as a letter, as the phone draws them: here the places matter, not only the neighbours.
        val keyboards = listOf("en", "ru", "he").associateWith { SimKeyboard(TestData.letterRows(it), TestData.shiftKey(it), edgeKeysAsLetters = true) }
        val typists = keyboards.mapValues { (lang, kb) -> SimTypists.fitted(SimLanguage.load(lang), fit = SimTypists.modelOf20261211)(kb, rnd) }
        fun case(meant: String, text: String, page: String, others: List<String>, context: String? = null): Case {
            val strokes = TypingSimulator.type(text, keyboards.getValue(page), typists.getValue(page), keyboards.getValue(here)).strokes.dropLast(1)
            // A space or a mark among the letters cuts the word: nothing is found then.
            val letters = strokes.filterIsInstance<Stroke.Letter>().takeIf { it.size == strokes.size }.orEmpty()
            return Case(meant, letters.joinToString("") { it.text }, letters.map { it.touch }, here, corrector, others, context)
        }
        for (pair in MixedPair.ALL) {
            val there = when (here) { pair.main -> pair.other; pair.other -> pair.main; else -> continue }
            val words = MixedMessages.load(set, pair).flatten().flatMap { it.parts }.filter { it.lang == there }
                .map { p -> p.text.lowercase(Locale.ROOT).filter(Char::isLetter) }.filter { it.length >= 3 && it !in setOf("npm", "git") }
            val repeat = if (!full) 1 else if (there == "en") 6 else 2
            out["$there typed on $here by the phone's places"] = (1..repeat).flatMap { words.map { case(it, it, there, listOf(there)) } }
            out["$there typed on $here by a computer's places"] = (1..repeat).flatMap { words.mapNotNull { w ->
                placesOf(there).retype(w, placesOf(here))?.takeIf { t -> t.all { keyboards.getValue(here).center(it) != null } }?.let { case(w, it, here, listOf(there)) }
            } }
        }
        // The harm: words meant on this page. Even lines to choose on, odd ones for the last count.
        val odd = if (set == MixedMessages.FROZEN) 1 else 0
        fun lines(file: String) = File(TestData.resourceDir, "eval/$file").readLines(Charsets.UTF_8).filterIndexed { i, _ -> i % 2 == odd }
        val others = if (here == "en") listOf("ru", "he") else listOf("en")
        val words = lines("sentences_$here.txt").flatMap { WORD.findAll(it.lowercase(Locale.ROOT)).map { m -> m.value } }.filter { it.length >= 3 }.take(if (full) HARM_WORDS else HARM_WORDS / 4)
        val (right, slipped) = words.map { case(it, it, here, others) }.partition { it.typed == it.meant }
        out["harm, $here words typed right"] = right
        out["harm, $here words with a slip"] = slipped
        out["harm, $here words on the way, right so far"] = right.take(if (full) WAY_WORDS else WAY_WORDS / 4).filter { it.meant.length > 3 }.flatMap { c ->
            (3 until c.meant.length).map { n -> Case(c.meant, c.typed.take(n), c.touches.take(n), here, corrector, others, null) }
        }
        out["harm, $here rare words"] = lines("heldout_$here.txt").map { it.trim().lowercase(Locale.ROOT) }.filter { w -> w.length >= 3 && w.all(Char::isLetter) }
            .take(if (full) RARE_WORDS else RARE_WORDS / 4).map { case(it, it, here, others) }.filter { it.typed == it.meant }
        return out
    }

    private companion object {
        const val SEED = 982
        const val HARM_WORDS = 3000
        const val WAY_WORDS = 500
        const val RARE_WORDS = 1500
        const val WIDEST = 4.0
        val SETTINGS = listOf(0.0, 1.0, 2.0, 4.0).flatMap { slack -> listOf(1.0, 0.3).map { Setting(slack, it) } }
        // Limits of the small part, well below what was measured: 45 to 78% found, at most 1.7% wrong, 0.6% harm.
        const val LEAST_FOUND = 0.35
        const val MOST_WRONG = 0.03
        const val MOST_HARM = 0.015
        val WORD = Regex("\\p{L}+")

        fun same(a: String, b: String) = a.replace('ё', 'е') == b.replace('ё', 'е')

        private val places = listOf("en", "ru", "he").associateWith { LetterPlaces.of(it, TestData.letterRows(it)) }
        fun placesOf(lang: String) = places.getValue(lang)
        private val touched = places.mapValues { (lang, _) -> TouchedPage(TestData.letterRows(lang), TestData.shiftKey(lang)) }
        fun touchedOf(lang: String) = touched.getValue(lang)
        private val pages = places.mapValues { (lang, p) -> WrongLetters.Page(lang, p, TestData.lexicon(lang), TestData.rudeWords(lang), touchedOf(lang)) }
        fun pageOf(lang: String) = pages.getValue(lang)
        private val correctors = places.mapValues { (lang, _) -> TestData.corrector(lang, withAbbreviations = true, withNames = true) }
        fun correctorOf(lang: String) = correctors.getValue(lang)
    }
}
