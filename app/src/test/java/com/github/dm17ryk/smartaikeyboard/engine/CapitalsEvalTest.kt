package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the two rules of [Corrector] about capitals do to words typed right and to typos, on the held-out words and
 * sentences (no user text). Hebrew has no capitals.
 *
 * - SURNAMES (#1261): a held-out word the dictionary lacks, with a capital, after another one (a first name nobody
 *   knows) and after an ordinary word: how many are changed. TYPOS there: a dictionary word with one slip and a capital.
 * - CAPITALS (#1262): held-out sentences in capitals. One slip in a word after another: put right, made wrong, left; after
 *   a word of one letter, which tells nothing of capitals and so always leaves the typo, on a line of its own. And
 *   words typed right: the sentences' own, held-out ones and the names and brands, which must stay.
 */
class CapitalsEvalTest {

    private class Tally(val name: String) {
        var fixed = 0; var wrong = 0; var left = 0
        val examples = ArrayList<String>()
        val total get() = fixed + wrong + left
        fun pct(n: Int) = 100.0 * n / maxOf(1, total)
        fun add(previous: String, typed: String, out: String?, meant: String) {
            when (out) { meant -> fixed++; null -> left++; else -> wrong++ }
            if (out != null && out != meant) examples += "$previous $typed -> $out"
        }
        override fun toString() = "%-34s n=%5d fixed %5.1f  wrong %5.2f  left %5.1f".format(name, total, pct(fixed), pct(wrong), pct(left))
    }

    private fun capital(word: String) = word.replaceFirstChar(Char::uppercaseChar)

    @Test
    fun evaluate() {
        for (lang in listOf("en", "ru")) {
            println("===== CAPITALS $lang")
            val tallies = measure(lang)
            for (t in tallies) println("$t  ${t.examples.shuffled(Random(1)).take(12)}")
            fun of(name: String) = tallies.first { it.name == name }
            // With a wide margin around the first run (2027-01-02, in the pull request of #1261 and #1262).
            assertTrue("$lang: surnames changed", of(SURNAME).let { it.pct(it.wrong) } <= MAX_SURNAMES_PCT)
            assertTrue("$lang: typos put right in capitals", of(SLIP_IN_CAPITALS).let { it.pct(it.fixed) } >= MIN_FIXED_PCT)
            assertTrue("$lang: typos made wrong in capitals", of(SLIP_IN_CAPITALS).let { it.pct(it.wrong) } <= MAX_WRONG_PCT)
            assertTrue("$lang: unknown words changed in capitals", of(RARE_IN_CAPITALS).let { it.pct(it.wrong) } <= MAX_HARM_PCT)
            for (name in listOf(RIGHT_IN_CAPITALS, LISTED_IN_CAPITALS)) assertEquals("$lang: $name changed: ${of(name).examples}", 0, of(name).wrong)
        }
    }

    private fun measure(lang: String): List<Tally> {
        val corrector = TestData.corrector(lang, withAbbreviations = true, withNames = true)
        val lexicon = TestData.lexicon(lang)
        val geometry = TestData.geometry(lang)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        fun lines(path: String) = File(TestData.resourceDir, "eval/$path").readLines(Charsets.UTF_8).filter { it.isNotBlank() && !it.startsWith("#") }
        val sentences = lines("sentences_$lang.txt").map { s -> WORD.findAll(s).map { it.value.lowercase() }.toList() }.filter { it.size >= 2 }
        val rare = lines("heldout_$lang.txt").filter { it.length >= 3 && !corrector.isKnown(it) && it.all(Char::isLetter) }
        val rnd = Random(SEED)
        fun ordinaryWord(): String { while (true) sentences.random(rnd).random(rnd).let { if (it.length >= 2 && corrector.isOrdinaryWord(it)) return it } }
        fun typo(word: String) = Typos.typo(word, Typos.pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd)?.takeUnless(corrector::isKnown)
        fun meant(word: String) = word.length >= 3 && lexicon.contains(word) && word.all { it in letters }

        val surname = Tally(SURNAME)
        val control = Tally("the same after an ordinary word")
        for (w in rare) {
            val first = capital(rare.random(rnd))
            surname.add(first, capital(w), corrector.correct(capital(w), first).autoCorrection, capital(w))
            val word = ordinaryWord()
            control.add(word, capital(w), corrector.correct(capital(w), word).autoCorrection, capital(w))
        }
        val slipAfterName = Tally("typo after an unknown name")
        val slipAfterWord = Tally("typo after an ordinary word")
        val slipInCapitals = Tally(SLIP_IN_CAPITALS)
        val slipAfterLetter = Tally(SLIP_AFTER_LETTER)
        val rightInCapitals = Tally(RIGHT_IN_CAPITALS)
        for (words in sentences) {
            for (i in 1 until words.size) {
                val (before, word) = words[i - 1].uppercase() to words[i].uppercase()
                if (meant(words[i])) rightInCapitals.add(before, word, corrector.correct(word, before).autoCorrection, word)
            }
            val i = (1 until words.size).filter { meant(words[it]) }.randomOrNull(rnd) ?: continue
            val typed = typo(words[i]) ?: continue
            (if (words[i - 1].length == 1) slipAfterLetter else slipInCapitals).add(words[i - 1].uppercase(), typed.uppercase(), corrector.correct(typed.uppercase(), words[i - 1].uppercase()).autoCorrection, words[i].uppercase())
            val first = capital(rare.random(rnd))
            slipAfterName.add(first, capital(typed), corrector.correct(capital(typed), first).autoCorrection, capital(words[i]))
            slipAfterWord.add(words[i - 1], capital(typed), corrector.correct(capital(typed), words[i - 1]).autoCorrection, capital(words[i]))
        }
        val rareInCapitals = Tally(RARE_IN_CAPITALS)
        val byLength = sortedMapOf<Int, Tally>()
        for (w in rare) {
            val before = ordinaryWord().uppercase()
            val out = corrector.correct(w.uppercase(), before).autoCorrection
            rareInCapitals.add(before, w.uppercase(), out, w.uppercase())
            byLength.getOrPut(minOf(w.length, 9)) { Tally("  of ${minOf(w.length, 9)} letters") }.add(before, w.uppercase(), out, w.uppercase())
        }
        val listed = Tally(LISTED_IN_CAPITALS)
        for (line in lines("names/names_$lang.txt")) {
            val name = line.substringBefore('#').trim().split(' ').getOrNull(1)?.uppercase() ?: continue
            val before = ordinaryWord().uppercase()
            // "iOS" for "IOS" is the same name, as the list of abbreviations writes it.
            listed.add(before, name, corrector.correct(name, before).autoCorrection?.takeUnless { it.equals(name, ignoreCase = true) }, name)
        }
        // The abbreviations that are ordinary words too ("US", "ВОЗ"), then an unknown word: it may be another abbreviation.
        val both = TestData.abbreviations(lang).let { list -> ABBREVIATED.getValue(lang).filter { list.lookup(it) != null && corrector.isOrdinaryWord(it) } }
        val afterAbbreviation = Tally("unknown word after an abbreviation")
        rare.forEachIndexed { i, w -> both[i % both.size].let { a -> afterAbbreviation.add(a, w.uppercase(), corrector.correct(w.uppercase(), a).autoCorrection, w.uppercase()) } }
        return listOf(surname, control, slipAfterName, slipAfterWord, slipInCapitals, slipAfterLetter, rightInCapitals, listed, rareInCapitals, afterAbbreviation) + byLength.values
    }

    private companion object {
        const val SEED = 1261
        val WORD = Regex("\\p{L}+")
        const val SURNAME = "surname after an unknown name"
        const val SLIP_IN_CAPITALS = "typo in a sentence in capitals"
        const val SLIP_AFTER_LETTER = "the same after a word of one letter"
        const val RIGHT_IN_CAPITALS = "right word in capitals"
        const val RARE_IN_CAPITALS = "unknown word in capitals"
        const val LISTED_IN_CAPITALS = "names and brands in capitals"
        val ABBREVIATED = mapOf("en" to listOf("WHO", "US", "IT", "RAM", "ID", "AM", "PM", "AIDS"), "ru" to listOf("РАН", "ВОЗ", "ООО", "ИП", "УК"))
        const val MAX_SURNAMES_PCT = 3.0
        const val MIN_FIXED_PCT = 40.0
        const val MAX_WRONG_PCT = 1.5
        const val MAX_HARM_PCT = 10.0
    }
}
