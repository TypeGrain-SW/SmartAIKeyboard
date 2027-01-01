package com.github.dm17ryk.smartaikeyboard.engine

import kotlin.math.hypot
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * In a close call the word one wrong key away goes in before a word that needs two slips, when that key was hit towards the
 * right one (#849, [Corrector.Config.touchedSlipCost]).
 */
class TouchedSlipTest {

    /** [typed] with every key hit in its middle, but the one that differs from [meant], hit [lean] key widths towards the right key. */
    private fun touches(lang: String, typed: String, meant: String, lean: Double): List<Touch?> {
        val keys = TestData.geometry(lang)
        return typed.indices.map { i ->
            if (typed[i] == meant[i]) Touch(0f, 0f) else {
                val from = keys.center(typed[i])!!; val to = keys.center(meant[i])!!
                val far = hypot(to.first - from.first, to.second - from.second)
                Touch((lean * (to.first - from.first) / far).toFloat(), (lean * (to.second - from.second) / far).toFloat())
            }
        }
    }

    private fun correct(lang: String, config: Corrector.Config, before: String, typed: String, meant: String, lean: Double) =
        TestData.corrector(lang, config, withNames = true, withAbbreviations = true).correct(typed, before, touches(lang, typed, meant, lean))

    @Test
    fun `a key hit towards the right one decides a close call with a word two slips away`() {
        val wrong = ArrayList<String>()
        for ((lang, before, typed, meant) in listOf(
            listOf("en", "he", "bkotted", "blotted"), listOf("ru", "и", "выезал", "выехал"),
            listOf("ru", "и", "измеги", "измени"), listOf("he", "של", "סכן", "סגן"),
        )) for (lean in listOf(0.4, 0.45)) {
            val without = correct(lang, Corrector.Config(touchedSlipCost = 0.0), before, typed, meant, lean)
            if (without.autoCorrection != null && lean < 0.45) wrong += "$typed is ${without.autoCorrection} without the rule"
            val got = correct(lang, Corrector.Config(), before, typed, meant, lean).autoCorrection
            if (got != meant) wrong += "$typed at $lean: $got, not $meant"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** Right words the dictionary lacks, one key from a listed word that barely leads them: kept, however the key was hit. */
    @Test
    fun `a word the dictionary lacks stays where the listed word barely leads it`() {
        val wrong = ArrayList<String>()
        for ((lang, before, typed, near) in listOf(
            listOf("en", "the", "ubnie", "unnie"), listOf("en", "the", "nobiru", "noboru"), listOf("ru", "это", "эриес", "эрикс"), listOf("he", "של", "ריסין", "ריסים"),
        )) for (lean in listOf(0.0, 0.3, 0.4)) {
            val before0 = correct(lang, Corrector.Config(touchedSlipCost = 0.0), before, typed, near, lean).autoCorrection
            val got = correct(lang, Corrector.Config(), before, typed, near, lean).autoCorrection
            if (got != before0) wrong += "$typed at $lean: $got, was $before0"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
