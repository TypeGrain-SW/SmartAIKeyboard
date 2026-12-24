package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
    private fun send(final: String, typed: String = final, on: FinalEditLearner = learner) {
        typed.split(' ').filter { it.isNotEmpty() }.forEach { on.onCommitted(CommittedWord(it, it, corrected = false, touches = null)) }
        on.finish(final)
    }

    private fun row(word: String) = capitals.row(word)
    private fun entry(word: String) = capitals.entryFor(word, corrector.isOrdinaryWord(word))

    @Test
    fun `a name written with a capital in two messages is put in, in one it is only offered`() {
        send("we met Zorbex today")
        assertEquals(1, row("zorbex")!!.capitalUses)
        assertFalse(entry("zorbex")!!.putIn)
        send("then we saw Zorbex again")
        assertEquals(LearnedCapitals.Entry("Zorbex", putIn = true), entry("zorbex"))
    }

    @Test
    fun `a name the corrector goes on writing after it became one of the user's words, over five messages`() {
        corrector.learnedCapitals = capitals
        for (message in 1..5) {
            send("we met Zorbex today")
            val out = corrector.correct("zorbex", previous = "met")
            if (message >= 2) assertEquals("message $message", "Zorbex", out.autoCorrection)
        }
        assertTrue("it was learned as a word meanwhile", corrector.isKnown("zorbex"))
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
    fun `a capital inside the word that the keyboard put in is no use either`() {
        repeat(3) {
            learner.onCommitted(CommittedWord("we", "we", false, null))
            learner.onCommitted(CommittedWord("met", "met", false, null))
            learner.onCommitted(CommittedWord("iphone", "iPhone", corrected = true, touches = null))
            learner.onCommitted(CommittedWord("Mcdonald", "McDonald", corrected = true, touches = null))
            learner.finish("we met iPhone McDonald")
        }
        assertEquals(0, capitals.size)
    }

    @Test
    fun `a word picked from the strip is the user's choice, the one Space would have committed is not`() {
        repeat(2) {
            learner.onCommitted(CommittedWord("we", "we", false, null))
            learner.onCommitted(CommittedWord("met", "met", false, null))
            learner.onCommitted(CommittedWord("zorbex", "Zorbex", corrected = false, touches = null, picked = true))
            learner.finish("we met Zorbex")
        }
        assertEquals(2, row("zorbex")!!.capitalUses)
        repeat(3) {
            learner.onCommitted(CommittedWord("we", "we", false, null))
            learner.onCommitted(CommittedWord("met", "met", false, null))
            learner.onCommitted(CommittedWord("quillan", "Quillan", corrected = false, touches = null, picked = true, autoPick = true))
            learner.finish("we met Quillan")
        }
        assertNull(row("quillan"))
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
    fun `a language that takes no part counts nothing, one that does counts`() {
        val other = LearnedCapitals()
        val ofAnotherLanguage = FinalEditLearner { corrector }.also { it.capitals = { lang -> other.takeIf { lang == "ru" } } }
        repeat(2) { send("we met Zorbex", on = ofAnotherLanguage) }
        assertEquals(0, other.size)
        assertEquals(0, capitals.size)
        repeat(2) { send("we met Zorbex") }
        assertEquals(2, row("zorbex")!!.capitalUses)
        assertFalse(LearnedCapitals.takesPart("de"))
        assertFalse(LearnedCapitals.takesPart("he"))
        assertTrue(LearnedCapitals.takesPart("ru"))
    }

    @Test
    fun `an ordinary word needs five capital uses and nine in ten of its uses, however little it was typed before`() {
        assertTrue(corrector.isOrdinaryWord("will"))
        repeat(2) { send("we saw Will there") }
        assertFalse("two capitals of a common word are no name", entry("will")!!.putIn)
        repeat(3) { send("we saw Will there") }
        assertTrue("five of five", entry("will")!!.putIn)
        send("we saw will there")
        assertFalse("five of six is under nine in ten", entry("will")!!.putIn)
        repeat(4) { send("we saw Will there") }
        assertTrue("nine of ten", entry("will")!!.putIn)
    }

    @Test
    fun `an ordinary word written in lower case before is not held against a name, and a name used before is not either`() {
        repeat(30) { corrector.personal!!.learnWord("saw", "zorbex") } // the user's counts say nothing
        repeat(2) { send("we saw Zorbex") }
        assertTrue(entry("zorbex")!!.putIn)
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
        assertTrue(entry("zorbex")!!.putIn)
        // The keyboard capitalised it, the user undid that.
        learner.onCommitted(CommittedWord("we", "we", false, null))
        learner.onCommitted(CommittedWord("met", "met", false, null))
        learner.onCommitted(CommittedWord("zorbex", "Zorbex", corrected = true, touches = null))
        learner.onUndone("zorbex")
        learner.finish("we met zorbex")
        assertFalse(entry("zorbex")!!.putIn)
        assertEquals("the word put back is no use in lower case", 0, row("zorbex")!!.lowerUses)
        repeat(2) { send("we met Zorbex") }
        assertFalse(entry("zorbex")!!.putIn)
        send("we met Zorbex")
        assertTrue(entry("zorbex")!!.putIn)
    }

    @Test
    fun `the owner is told when a capital is counted or undone, not when nothing changed`() {
        var told = 0
        learner.onCapitalsChanged = { told++ }
        send("we met people")
        assertEquals("a message with no name changes nothing", 0, told)
        send("we met Zorbex")
        assertEquals(1, told)
        repeat(2) { send("we met Zorbex") }
        learner.onCommitted(CommittedWord("we", "we", false, null))
        learner.onCommitted(CommittedWord("met", "met", false, null))
        learner.onCommitted(CommittedWord("zorbex", "Zorbex", corrected = true, touches = null))
        val before = told
        learner.onUndone("zorbex")
        learner.finish("we met zorbex")
        assertTrue("the undo is saved too", told > before)
    }

    @Test
    fun `nothing is counted for a word whose dictionary is not loaded any more after a language switch`() {
        var current: Corrector? = corrector
        val own = LearnedCapitals()
        val switching = FinalEditLearner { current }.also { it.capitals = { lang -> own.takeIf { lang == "en" } } }
        repeat(2) {
            listOf("we", "met", "Zorbex").forEach { switching.onCommitted(CommittedWord(it, it, corrected = false, touches = null)) }
            current = TestData.corrector("en").also { it.personal = PersonalModel("en") } // another dictionary is loaded now
            switching.finish("we met Zorbex")
            current = corrector
        }
        assertNull("no dictionary to ask: no row", own.row("zorbex"))
        send("we met Zorbex", on = switching)
        assertEquals(1, own.row("zorbex")!!.capitalUses)
    }

    @Test
    fun `a name the list keeps only where the user types its capital is never learned, nor put in over a slip`() {
        // "Юля" is a name the list keeps only typed with Shift: a lower-case "юля" is mostly a slip of "для".
        val ru = TestData.corrector("ru", withNames = true).also { it.personal = PersonalModel("ru") }
        assertTrue(ru.isCapitalOnly("Юля"))
        val own = LearnedCapitals()
        val ruLearner = FinalEditLearner { ru }.also { it.capitals = { lang -> own.takeIf { lang == "ru" } } }
        repeat(6) { send("мы встретили Юля", on = ruLearner) }
        assertNull("typed with the user's own Shift, still no row", own.row("юля"))
        // A row that an older build wrote, or a backup brought, is not applied either.
        repeat(6) { own.noteCapital("юля", "Юля") }
        ru.learnedCapitals = own
        assertNotEquals("Юля", ru.correct("юля", previous = "встретили").autoCorrection)
        // Any other name is.
        repeat(6) { own.noteCapital("зорбекс", "Зорбекс") }
        assertEquals("Зорбекс", ru.correct("зорбекс", previous = "встретили").autoCorrection)
    }

    @Test
    fun `an undone capital at the start of a sentence does not block the name`() {
        repeat(2) { send("we met Zorbex") }
        learner.onCommitted(CommittedWord("zorbex", "Zorbex", corrected = true, touches = null, startOfSentence = true))
        learner.onUndone("zorbex")
        learner.finish("zorbex")
        assertEquals(0L, row("zorbex")!!.undoneAt)
        assertTrue(entry("zorbex")!!.putIn)
    }

    @Test
    fun `two fields count one use each`() {
        send("we met Zorbex")
        learner.newField()
        send("we met Zorbex")
        assertEquals(2, row("zorbex")!!.capitalUses)
    }

    @Test
    fun `only the last 600 words of a long message are looked at`() {
        val filler = List(700) { "word" }
        send("we met Zorbex " + filler.joinToString(" ") + " and Quillan")
        assertNull("far out of the window", row("zorbex"))
        assertEquals(1, row("quillan")!!.capitalUses)
    }

    @Test
    fun `a name with a form of its own capitals is kept as the user writes it`() {
        repeat(2) { send("we met McDonald") }
        assertEquals("McDonald", row("mcdonald")!!.form)
        send("we met Mcdonald")
        assertEquals("McDonald", row("mcdonald")!!.form)
    }

    // Russian, with a letter that has a second form.

    @Test
    fun `Russian names count too, with ё`() {
        val ru = TestData.corrector("ru", withNames = true).also { it.personal = PersonalModel("ru") }
        val store = LearnedCapitals()
        val russian = FinalEditLearner { ru }.also { it.capitals = { lang -> store.takeIf { lang == "ru" } } }
        repeat(2) { send("мы видели Алёна вчера", on = russian) }
        repeat(2) { send("мы видели Зорбек вчера", on = russian) }
        assertEquals("Алёна", store.row("алёна")!!.form)
        assertEquals(2, store.row("алёна")!!.capitalUses)
        assertEquals(LearnedCapitals.Entry("Зорбек", true), store.entryFor("зорбек", ru.isOrdinaryWord("зорбек")))
        send("мы видели ЗОРБЕК. Зорбек пришёл", on = russian)
        assertEquals(2, store.row("зорбек")!!.capitalUses)
    }

    // The corrector's side.

    private fun result(typed: String, auto: String? = null, vararg suggestions: String) = Corrector.Result(
        typed, suggestions.map { Corrector.Suggestion(it, 1.0, 1.0, Corrector.Kind.CORRECTION) }, auto, typedIsKnown = false, typedScore = 0.0,
    )

    private fun learned(times: Int = 2, form: String = "Zorbex") =
        LearnedCapitals().also { c -> repeat(times) { c.noteCapital(form.lowercase(), form) } }

    private val notOrdinary: (String) -> Boolean = { false }

    @Test
    fun `a put in name is written with its capital in the middle of a sentence, leading the strip`() {
        val out = learned().apply(result("zorbex", null, "zorbez"), 3, "met", notOrdinary)
        assertEquals("Zorbex", out.autoCorrection)
        assertEquals(listOf("Zorbex", "zorbez"), out.suggestions.map { it.text })
        assertTrue(out.capitalized)
    }

    @Test
    fun `a correction to the name is written with its capital too`() {
        val out = learned().apply(result("zorbexx", "zorbex", "zorbex"), 3, "met", notOrdinary)
        assertEquals("Zorbex", out.autoCorrection)
        assertEquals("Zorbex", out.suggestions.first().text)
    }

    @Test
    fun `at a sentence start, after a comma or with no word before nothing changes`() {
        val c = learned()
        for (previous in listOf(BigramModel.START, null)) {
            val r = result("zorbex")
            assertEquals(r, c.apply(r, 3, previous, notOrdinary))
        }
    }

    @Test
    fun `a word typed in capitals or with capitals of its own stays as typed`() {
        val c = learned()
        for (typed in listOf("ZORBEX", "ZorBex", "Zorbex")) {
            val r = result(typed)
            assertEquals(r, c.apply(r, 3, "met", notOrdinary))
        }
    }

    @Test
    fun `a name used once, or one whose capital was undone, is only offered second`() {
        val undone = learned().also { it.noteUndone("zorbex") }
        for (c in listOf(learned(1), undone)) {
            val out = c.apply(result("zorbex", null, "zorbez", "zorbey"), 3, "met", notOrdinary)
            assertNull(out.autoCorrection)
            assertEquals(listOf("zorbez", "Zorbex", "zorbey"), out.suggestions.map { it.text })
        }
    }

    @Test
    fun `it changes the case only, never the letters`() {
        val out = learned().apply(result("zorbex", null, "zorbez"), 3, "met", notOrdinary)
        assertEquals("zorbex", out.autoCorrection!!.lowercase())
        assertEquals(setOf("zorbex", "zorbez"), out.suggestions.map { it.text.lowercase() }.toSet())
    }

    @Test
    fun `the user's form leads the list's, McDonald and Mcdonald`() {
        val c = learned(form = "Mcdonald")
        // The list wrote the word as it knows it; the user writes it otherwise.
        val out = c.apply(result("mcdonald", "McDonald", "McDonald"), 3, "met", notOrdinary)
        assertEquals("Mcdonald", out.autoCorrection)
        assertEquals("Mcdonald", out.suggestions.first().text)
        // What the user typed with capitals of their own is left alone.
        val typedSo = result("McDonald")
        assertEquals(typedSo, c.apply(typedSo, 3, "met", notOrdinary))
    }

    @Test
    fun `the corrector uses it after a word, only with personal data and capitalize names on`() {
        corrector.learnedCapitals = learned()
        assertEquals("Zorbex", corrector.correct("zorbex", previous = "met").autoCorrection)
        corrector.usePersonal = false
        assertNotEquals("Zorbex", corrector.correct("zorbex", previous = "met").autoCorrection)
        corrector.usePersonal = true
        corrector.capitalizeNames = false
        assertNotEquals("Zorbex", corrector.correct("zorbex", previous = "met").autoCorrection)
        corrector.capitalizeNames = true
        assertNotEquals("Zorbex", corrector.correct("zorbex", previous = BigramModel.START).autoCorrection)
    }

    // What the keyboard put in.

    @Test
    fun `what counts as a capital the keyboard put in`() {
        fun word(typed: String, committed: String, picked: Boolean = false, autoPick: Boolean = false) =
            CommittedWord(typed, committed, corrected = !picked, touches = null, picked = picked, autoPick = autoPick)
        assertTrue(CapitalUses.keyboardCapital(word("anna", "Anna")))
        assertTrue(CapitalUses.keyboardCapital(word("iphone", "iPhone")))
        assertTrue(CapitalUses.keyboardCapital(word("Mcdonald", "McDonald")))
        assertFalse(CapitalUses.keyboardCapital(word("iPhone", "iPhone")))
        assertFalse(CapitalUses.keyboardCapital(word("Anna", "Anna")))
        assertFalse(CapitalUses.keyboardCapital(word("anna", "Anna", picked = true)))
        assertTrue(CapitalUses.keyboardCapital(word("anna", "Anna", picked = true, autoPick = true)))
    }
}
