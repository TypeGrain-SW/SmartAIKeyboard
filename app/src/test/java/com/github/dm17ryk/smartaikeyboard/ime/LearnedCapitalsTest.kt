package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The user's own capitals (#679): what the learner counts when a message ends, and what the corrector then
 * does with it. Names are made up. The cases that must not happen are each a test.
 */
class LearnedCapitalsTest {
    private val corrector = TestData.corrector("en").also { it.personal = PersonalModel("en") }
    private val capitals = LearnedCapitals()
    private val learner = FinalEditLearner { corrector }.also { it.capitals = { lang -> capitals.takeIf { lang == "en" } } }

    /** The user types [typed] word by word (the keyboard commits each as it is) and the message ends as [final]. */
    private fun send(final: String, typed: String = final) {
        typed.split(' ').filter { it.isNotEmpty() }.forEach { learner.onCommitted(CommittedWord(it, it, corrected = false, touches = null)) }
        learner.finish(final)
    }

    private fun row(word: String) = capitals.row(word)

    @Test
    fun `a name written with a capital in two messages is put in, in one it is only offered`() {
        send("we met Zorbex today")
        assertEquals(1, row("zorbex")!!.capitalUses)
        assertFalse(capitals.entryFor("zorbex")!!.putIn)
        send("then we saw Zorbex again")
        assertEquals(LearnedCapitals.Entry("Zorbex", putIn = true), capitals.entryFor("zorbex"))
    }

    @Test
    fun `a word written ten times in one message is one use`() {
        send("see Zorbex and Zorbex and Zorbex and Zorbex and Zorbex and Zorbex")
        assertEquals(1, row("zorbex")!!.capitalUses)
    }

    @Test
    fun `a word after a period, a question mark or a newline counts nothing`() {
        send("It ended. Zorbex left. Why? Zorbex came.\nZorbex waved")
        assertNull(row("zorbex"))
        send("It ended: Zorbex left - Zorbex came (Zorbex) \"Zorbex\"")
        assertNull(row("zorbex"))
    }

    @Test
    fun `a word at the start of the field counts nothing`() {
        send("Zorbex left")
        assertNull(row("zorbex"))
    }

    @Test
    fun `after a comma nothing counts, unless that is switched on to be measured`() {
        send("hi, Zorbex came")
        assertNull(row("zorbex"))
        learner.countAfterComma = true
        send("hi, Zorbex came")
        assertEquals(1, row("zorbex")!!.capitalUses)
    }

    @Test
    fun `ALL CAPS and a lone letter count nothing`() {
        send("we met ZORBEX and NASA with X")
        assertEquals(0, capitals.size)
    }

    @Test
    fun `a capital the keyboard put in is no use`() {
        repeat(3) {
            learner.onCommitted(CommittedWord("we", "we", false, null))
            learner.onCommitted(CommittedWord("met", "met", false, null))
            learner.onCommitted(CommittedWord("zorbex", "Zorbex", corrected = true, touches = null))
            learner.finish("we met Zorbex")
        }
        assertNull(row("zorbex"))
    }

    @Test
    fun `a lower case word fixed to a capital by hand is a use`() {
        send("we met Zorbex", typed = "we met zorbex")
        assertEquals(1, row("zorbex")!!.capitalUses)
    }

    @Test
    fun `a name or title field counts nothing`() {
        learner.fieldCapitalizes = true
        repeat(2) { send("we met Zorbex") }
        assertEquals(0, capitals.size)
    }

    @Test
    fun `a headline of capitalised words counts nothing`() {
        repeat(2) { send("we read The Zorbex Quillan Report Today") }
        assertNull(row("zorbex"))
        assertNull(row("quillan"))
    }

    @Test
    fun `incognito and private fields count nothing`() {
        learner.enabled = false
        repeat(2) { send("we met Zorbex") }
        assertEquals(0, capitals.size)
    }

    @Test
    fun `a part of an address counts nothing`() {
        repeat(2) {
            learner.onCommitted(CommittedWord("we", "we", false, null))
            learner.onCommitted(CommittedWord("met", "met", false, null))
            learner.onCommitted(CommittedWord("Zorbex", "Zorbex", false, null, address = true))
            learner.finish("we met Zorbex")
        }
        assertNull(row("zorbex"))
    }

    @Test
    fun `a language that takes no part counts nothing`() {
        val german = FinalEditLearner { corrector }
        val other = LearnedCapitals()
        german.capitals = { null }
        repeat(2) {
            listOf("we", "met", "Zorbex").forEach { german.onCommitted(CommittedWord(it, it, false, null)) }
            german.finish("we met Zorbex")
        }
        assertEquals(0, other.size)
        assertFalse(LearnedCapitals.takesPart("de"))
        assertFalse(LearnedCapitals.takesPart("he"))
        assertTrue(LearnedCapitals.takesPart("ru"))
    }

    @Test
    fun `a common word needs more capital uses than lower case uses`() {
        // Used before in lower case six times: two capitals by accident do not make it a name.
        repeat(6) { corrector.personal!!.learnWord("saw", "quillan") }
        repeat(2) { send("we saw Quillan") }
        val common = capitals.entryFor("quillan")!!
        assertFalse(common.putIn)
        repeat(5) { send("we saw Quillan") }
        assertTrue(capitals.entryFor("quillan")!!.putIn)
    }

    @Test
    fun `lower case uses after a capital are counted, once a message`() {
        send("we met Zorbex")
        send("we met zorbex and zorbex")
        assertEquals(1, row("zorbex")!!.lowerUses)
    }

    @Test
    fun `a hyphen name counts as one word, a possessive counts nothing`() {
        repeat(2) { send("we met Anna-Maria and O'Brien") }
        assertEquals(2, row("anna-maria")!!.capitalUses)
        assertEquals(2, row("o'brien")!!.capitalUses)
        assertNull(row("anna"))
        send("we met Quillan's friend and Jean-claude")
        assertNull(row("quillan"))
        assertNull(row("jean"))
    }

    @Test
    fun `an undone capital comes back only after three new capital uses`() {
        repeat(2) { send("we met Zorbex") }
        assertTrue(capitals.entryFor("zorbex")!!.putIn)
        // The keyboard capitalised it, the user undid that.
        learner.onCommitted(CommittedWord("we", "we", false, null))
        learner.onCommitted(CommittedWord("met", "met", false, null))
        learner.onCommitted(CommittedWord("zorbex", "Zorbex", corrected = true, touches = null))
        learner.onUndone("zorbex")
        learner.finish("we met zorbex")
        assertFalse(capitals.entryFor("zorbex")!!.putIn)
        assertEquals("the word put back is no use in lower case", 0, row("zorbex")!!.lowerUses)
        repeat(2) { send("we met Zorbex") }
        assertFalse(capitals.entryFor("zorbex")!!.putIn)
        send("we met Zorbex")
        assertTrue(capitals.entryFor("zorbex")!!.putIn)
    }

    // The corrector's side.

    private fun result(typed: String, auto: String? = null, vararg suggestions: String) = Corrector.Result(
        typed, suggestions.map { Corrector.Suggestion(it, 1.0, 1.0, Corrector.Kind.CORRECTION) }, auto, typedIsKnown = false, typedScore = 0.0,
    )

    private fun learned(times: Int = 2) = LearnedCapitals().also { c -> repeat(times) { c.noteCapital("zorbex", "Zorbex") } }

    @Test
    fun `a put in name is written with its capital in the middle of a sentence, leading the strip`() {
        val out = learned().apply(result("zorbex", null, "zorbez"), 3, "met") { false }
        assertEquals("Zorbex", out.autoCorrection)
        assertEquals(listOf("Zorbex", "zorbez"), out.suggestions.map { it.text })
        assertTrue(out.capitalized)
    }

    @Test
    fun `a correction to the name is written with its capital too`() {
        val out = learned().apply(result("zorbexx", "zorbex", "zorbex"), 3, "met") { false }
        assertEquals("Zorbex", out.autoCorrection)
        assertEquals("Zorbex", out.suggestions.first().text)
    }

    @Test
    fun `at a sentence start, after a comma or with no word before nothing changes`() {
        val c = learned()
        for (previous in listOf(BigramModel.START, null)) {
            val r = result("zorbex")
            assertEquals(r, c.apply(r, 3, previous) { false })
        }
    }

    @Test
    fun `a word typed in capitals or with capitals of its own stays as typed`() {
        val c = learned()
        for (typed in listOf("ZORBEX", "ZorBex", "Zorbex")) {
            val r = result(typed)
            assertEquals(r, c.apply(r, 3, "met") { false })
        }
    }

    @Test
    fun `a name used once, or kept in lower case by the user, is only offered second`() {
        for ((c, kept) in listOf(learned(1) to false, learned() to true)) {
            val out = c.apply(result("zorbex", null, "zorbez", "zorbey"), 3, "met") { kept }
            assertNull(out.autoCorrection)
            assertEquals(listOf("zorbez", "Zorbex", "zorbey"), out.suggestions.map { it.text })
        }
    }

    @Test
    fun `it changes the case only, never the letters`() {
        val out = learned().apply(result("zorbex", null, "zorbez"), 3, "met") { false }
        assertEquals("zorbex", out.autoCorrection!!.lowercase())
        assertEquals(setOf("zorbex", "zorbez"), out.suggestions.map { it.text.lowercase() }.toSet())
    }

    @Test
    fun `the corrector uses it after a word, only with personal data and capitalize names on`() {
        corrector.learnedCapitals = learned()
        val on = corrector.correct("zorbex", previous = "met")
        assertEquals("Zorbex", on.autoCorrection)
        corrector.usePersonal = false
        assertNotEquals("Zorbex", corrector.correct("zorbex", previous = "met").autoCorrection)
        corrector.usePersonal = true
        corrector.capitalizeNames = false
        assertNotEquals("Zorbex", corrector.correct("zorbex", previous = "met").autoCorrection)
        corrector.capitalizeNames = true
        assertNotEquals("Zorbex", corrector.correct("zorbex", previous = BigramModel.START).autoCorrection)
        assertNotNull(corrector.learnedCapitals)
    }

    private fun assertNotEquals(a: Any?, b: Any?) = org.junit.Assert.assertNotEquals(a, b)
}
