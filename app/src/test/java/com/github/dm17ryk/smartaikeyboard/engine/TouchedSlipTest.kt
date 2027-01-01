package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * In a close call the word one wrong key away goes in before a word that needs two slips, when that key was hit towards the
 * right one (#849, [Corrector.Config.touchedSlipCost]).
 */
class TouchedSlipTest {

    /** [typed] with every key hit in its middle, but the one that differs from [meant], hit [lean] key widths towards the right key. */
    private fun touches(lang: String, typed: String, meant: String, lean: Double): List<Touch?> = touches(TestData.geometry(lang), typed, meant, lean)

    private fun touches(keys: KeyGeometry, typed: String, meant: String, lean: Double): List<Touch?> {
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

    /** The rule only fills a gap: where another reading puts a word in, that word goes in (review of 222fc626). */
    @Test
    fun `a word that goes in without the rule still does`() {
        val wrong = ArrayList<String>()
        for ((typed, beside, meant) in listOf(listOf("хачет", "зачет", "хочет"), listOf("менеи", "менни", "менее"))) {
            val got = correct("ru", Corrector.Config(), "", typed, beside, 0.4).autoCorrection
            if (got != meant) wrong += "$typed: $got, not $meant"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /**
     * The press itself decides: one in the middle of the key, or none, never counts, though the user's usual slips make the
     * letter cheap enough by cost.
     */
    @Test
    fun `a key not hit towards the right one decides nothing`() {
        val wrong = ArrayList<String>()
        for ((lang, before, typed, meant, fixes) in listOf(
            listOf("en", "he", "bkotted", "blotted", "akk all,akso also"), listOf("ru", "и", "выезал", "выехал", "сзема схема,зорошо хорошо"),
            listOf("ru", "и", "измеги", "измени", "гебо небо,огно окно"), listOf("he", "של", "סכן", "סגן", "כם גם,כדול גדול"),
        )) {
            val me = PersonalModel(lang)
            for (fix in fixes.split(",")) {
                val (a, b) = fix.split(" ")
                repeat(if (lang == "en") 1 else 2) { me.learnFix(a, b) }
            }
            val on = TestData.corrector(lang, Corrector.Config(), withNames = true, withAbbreviations = true).also { it.personal = me }
            for ((name, t) in listOf("middle" to touches(lang, typed, meant, 0.0), "no touch" to null)) {
                val got = on.correct(typed, before, t).autoCorrection
                if (got != null) wrong += "$typed, $name: $got"
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** Where the user has fixed the typed word by hand, the rule changes nothing, wherever that word ranks. */
    @Test
    fun `a fix the user has confirmed stands in the way`() {
        val wrong = ArrayList<String>()
        for (fixed in listOf("booted", "bloated", "batted", "knotted", "spotted", "noted")) {
            val me = PersonalModel("en").also { m -> repeat(2) { m.learnFix("bkotted", fixed) } }
            val (off, on) = listOf(Corrector.Config(touchedSlipCost = 0.0), Corrector.Config()).map { config ->
                TestData.corrector("en", config, withNames = true, withAbbreviations = true).also { it.personal = me }
                    .correct("bkotted", "he", touches("en", "bkotted", "blotted", 0.4)).autoCorrection
            }
            if (on != off) wrong += "fixed to $fixed: $on, without the rule $off"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** One fix by hand is enough to leave the word alone (#1227), as for the rules beside this one. */
    @Test
    fun `a fix made once by hand stands in the way`() {
        val me = PersonalModel("en").also { it.learnFix("bkotted", "booted") }
        val on = TestData.corrector("en", withNames = true, withAbbreviations = true).also { it.personal = me }
        assertEquals(null, on.correct("bkotted", "he", touches("en", "bkotted", "blotted", 0.4)).autoCorrection)
    }

    /** The same lean on every row (#1227): the keys of a narrow last row are so near that a press near the middle costs little. */
    @Test
    fun `a press near the middle of a key decides nothing on a narrow row either`() {
        val rows = TestData.letterRows(File("src/main/assets/layouts/dvorak.xml"))
        val dvorak = Languages.buildCorrector(
            TestData.source("en").rules, TestData.lexicon("en"), rows, TestData.shiftKey("en"), Corrector.Config(),
            bigrams = TestData.bigrams("en"), misspellings = TestData.misspellings("en"), spellingSlips = TestData.spellingSlips("en"),
        )
        val wrong = ArrayList<String>()
        for ((corrector, keys, words) in listOf(
            Triple(TestData.corrector("ru"), TestData.geometry("ru"), "иорем морем,джиси джими"),
            Triple(dvorak, KeyGeometry(rows, TestData.shiftKey("en")), "tojen token,cooje cooke,wenue venue"),
        )) for (pair in words.split(",")) {
            val (typed, meant) = pair.split(" ")
            for (lean in listOf(0.02, 0.15, 0.3)) {
                val got = corrector.correct(typed, null, touches(keys, typed, meant, lean)).autoCorrection
                if (got != meant.takeIf { lean > 0.2 }) wrong += "$typed at $lean: $got"
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** Right words the dictionary lacks, one key from a listed word that barely leads them: nothing goes in, however the key was hit. */
    @Test
    fun `a word the dictionary lacks stays where the listed word barely leads it`() {
        val wrong = ArrayList<String>()
        for ((lang, before, typed, near) in listOf(listOf("ru", "это", "соаве", "славе"), listOf("he", "של", "הנאסד", "הנאבד"))) {
            for (lean in listOf(0.0, 0.3, 0.4)) {
                val got = correct(lang, Corrector.Config(), before, typed, near, lean).autoCorrection
                if (got != null) wrong += "$typed at $lean: $got"
            }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
