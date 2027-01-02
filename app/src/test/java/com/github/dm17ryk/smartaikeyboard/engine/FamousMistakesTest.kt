package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The famous misspellings of each language (#1236), the ones a person types to try an autocorrect, each typed alone and followed
 * by a space. Cases: src/test/resources/famous/<lang>.tsv. [floors] is the result of the day it was written: it may only rise.
 * Those that become another word stay so: "мошина", "бабушко", "картошко" and "ошибко" are also surnames; "хто" ("это"), "здача" ("задача"),
 * "смотреш" ("смотрел"), "колеги" ("колени"), "ненавидить" ("ненавидит"), "ребенак" and "желудак" (two letters swapped), "насмарк"
 * ("насмарку"), "ommit" ("commit"), "eigth" ("eight"), "theif" ("their"), "humerous" ("numerous") and "sinse" ("sense") are as likely a slip of
 * that word, and in a sentence the word before tells: some have a line with the words that ask for the right form ("мои колеги", "ever sinse",
 * [Misspellings.fixAfter]).
 */
class FamousMistakesTest {

    private enum class Outcome { RIGHT, OFFERED, LEFT, OTHER }

    /** At least [right] cases are put right, and at most [other] are changed into something else. */
    private class Floor(val right: Int, val other: Int)

    private val floors = mapOf("ru" to Floor(right = 868, other = 12), "en" to Floor(right = 434, other = 6), "he" to Floor(right = 163, other = 10))

    private fun cases(lang: String): List<Pair<String, String>> =
        File(TestData.resourceDir, "famous/$lang.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map {
            val parts = it.split('\t')
            assertEquals("$lang: $it", 2, parts.size)
            parts[0] to parts[1]
        }

    /** "ё" typed as "е" is the same word. */
    private fun same(a: String, b: String) = a.lowercase().replace('ё', 'е') == b.lowercase().replace('ё', 'е')

    @Test
    fun `famous misspellings are put right`() {
        for ((lang, floor) in floors) {
            val corrector = TestData.corrector(lang, withAbbreviations = true, withNames = true)
            val cases = cases(lang)
            assertEquals("$lang: a case twice", cases.size, cases.map { it.first }.toSet().size)
            val results = cases.groupBy { (typed, right) ->
                val result = corrector.correct(typed)
                val put = result.autoCorrection
                when {
                    put != null -> if (same(put, right)) Outcome.RIGHT else Outcome.OTHER
                    result.suggestions.take(3).any { same(it.text, right) } -> Outcome.OFFERED
                    else -> Outcome.LEFT
                }
            }
            fun count(outcome: Outcome) = results[outcome].orEmpty().size
            println("FAMOUS $lang ${cases.size}: " + Outcome.entries.joinToString { "${it.name.lowercase()} ${count(it)}" })
            for (outcome in Outcome.entries - Outcome.RIGHT) {
                println("  ${outcome.name.lowercase()}: " + results[outcome].orEmpty().joinToString { "${it.first} (${it.second})" })
            }
            assertTrue("$lang: put right ${count(Outcome.RIGHT)}, was ${floor.right}", count(Outcome.RIGHT) >= floor.right)
            assertTrue("$lang: changed into another word ${results[Outcome.OTHER]}", count(Outcome.OTHER) <= floor.other)
        }
    }
}
