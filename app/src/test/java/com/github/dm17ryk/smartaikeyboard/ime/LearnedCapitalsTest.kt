package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.ForgottenWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
    private fun send(final: String, typed: String = final, on: FinalEditLearner = learner) {
        typed.split(' ').filter { it.isNotEmpty() }.forEach { on.onCommitted(CommittedWord(it, it, corrected = false, touches = null)) }
        on.finish(final)
    }

    private fun row(word: String) = capitals.row(word)
    private fun offered(word: String) = capitals.offeredFor(word, corrector.isOrdinaryWord(word))

    /** The words a name stands after, one for each message: a name comes after different words, a phrase after the same. */
    private val before = listOf("met", "saw", "with", "for", "to", "of", "about", "near")
    private var used = 0

    /** A message with [name] in the middle, after another word each time. */
    private fun sendName(name: String = "Zorbex", on: FinalEditLearner = learner) =
        send("then ${before[used++ % before.size]} $name today", on = on)

    @Test
    fun `a name written with a capital in two messages after different words is offered, one is not`() {
        sendName()
        assertEquals(1, row("zorbex")!!.capitalUses)
        assertNull("one is not enough", offered("zorbex"))
        sendName()
        assertEquals("Zorbex", offered("zorbex"))
    }

    @Test
    fun `the same word before the name counts once, a phrase is no name`() {
        repeat(5) { send("big Zorbex today") }
        assertEquals(1, row("zorbex")!!.capitalUses)
        send("my Zorbex today")
        assertEquals(2, row("zorbex")!!.capitalUses)
        send("my Zorbex today")
        assertEquals(2, row("zorbex")!!.capitalUses)
        send("big Zorbex today")
        assertEquals("another word before it counts again", 3, row("zorbex")!!.capitalUses)
        assertEquals("Zorbex", offered("zorbex"))
    }

    @Test
    fun `a name with no vowel, a chat abbreviation, is never counted`() {
        repeat(8) { send("then ${before[it]} Thx and Tbh") }
        assertEquals(0, capitals.size)
    }

    @Test
    fun `only a capital at the front, or one inside after a small letter, makes a name`() {
        repeat(4) { sendName("zELLO") }
        repeat(4) { sendName("ZELLO") }
        repeat(4) { sendName("ZeLLo") }
        assertEquals("stressed, mistaken and shouted words are no names", 0, capitals.size)
        repeat(3) { sendName("McZorbex") }
        repeat(3) { sendName("iZorbex") }
        assertEquals(setOf("mczorbex", "izorbex"), capitals.snapshot().keys)
    }

    @Test
    fun `a name is offered on the strip and never written, also after it became one of the user's words, over five messages`() {
        corrector.learnedCapitals = capitals
        for (message in 1..5) {
            sendName()
            val out = corrector.correct("zorbex", previous = "met")
            assertNotEquals("message $message", "Zorbex", out.autoCorrection)
            assertEquals("message $message", message >= 2, out.suggestions.any { it.text == "Zorbex" })
        }
        assertTrue("it was learned as a word meanwhile", corrector.isKnown("zorbex"))
    }

    @Test
    fun `a name the user deleted is not counted again while it is on the Removed list, until it is restored (#811)`() {
        val learned = LearnedWords()
        corrector.mayLearn = { word -> !learned.isRemoved(word) }
        sendName()
        sendName()
        assertEquals("Zorbex", offered("zorbex"))
        // Delete on the Learned words page: the row goes, the word is on the Removed list.
        assertTrue(learned.removeName("zorbex", now = 1L))
        capitals.forgetWord(ForgottenWord("zorbex"))
        corrector.personal!!.forgetWord("zorbex") // the counts go as a word's
        assertNull(offered("zorbex"))
        repeat(3) { sendName() }
        assertNull("three new uses with the capital count nothing", row("zorbex"))
        assertNull(offered("zorbex"))
        assertEquals("nor does the model count them, nor a pair with the word (#831)", 0.0, corrector.personal!!.wordCount("zorbex"), 0.0)
        // Restore from Removed: the name may be learned again, and the uses made meanwhile weigh nothing against it.
        assertTrue(learned.restore("zorbex"))
        repeat(2) { sendName() }
        assertEquals("its capital uses are counted again", 2, row("zorbex")!!.capitalUses)
        assertEquals("Zorbex", offered("zorbex"))
    }

    @Test
    fun `an ordinary word the keyboard itself put on the Removed list is counted as always, a deleted name is counted nowhere (#831)`() {
        val learned = LearnedWords()
        corrector.mayLearn = { word -> !learned.isRemoved(word) }
        val model = corrector.personal!!
        // "in" is on the list with the reason the keyboard gives (an undone correction put right by hand).
        assertTrue(corrector.isOrdinaryWord("in"))
        learned.add("in", WordSource.UNKNOWN, 1L)
        assertTrue(learned.remove("in", RemovedReason.FIXED, 2L))
        assertTrue(learned.isRemoved("in"))
        send("see in it")
        assertEquals("its count stays, it stops the autocorrection of a rare word", 1.0, model.wordCount("in"), 0.0)
        assertEquals(1.0, model.pairCount("see", "in"), 0.0)
        // A name the user deleted: no count, no pair either way, no phrase; the words around it are counted.
        assertTrue(learned.removeName("zorbex", now = 3L))
        send("with Zorbex today again")
        assertEquals(0.0, model.wordCount("zorbex"), 0.0)
        assertEquals(0.0, model.pairCount("with", "zorbex"), 0.0)
        assertEquals(0.0, model.pairCount("zorbex", "today"), 0.0)
        assertEquals(1.0, model.wordCount("today"), 0.0)
        assertEquals("no phrase with it", 0.0, model.phraseCount("with zorbex today again"), 0.0)
        send("with her today again")
        assertEquals("a phrase of ordinary words is learned", 1.0, model.phraseCount("with her today again"), 0.0)
    }

    @Test
    fun `a name on the Removed list is offered nothing, whatever source the entry has, and the rows an older build counted do not show (#811)`() {
        corrector.learnedCapitals = capitals
        repeat(3) { sendName() }
        fun strip() = corrector.correct("zorbex", previous = "met").suggestions.any { it.text == "Zorbex" }
        assertTrue("offered before", strip())
        val learned = LearnedWords()
        corrector.mayLearn = { word -> !learned.isRemoved(word) }
        // An older build reads the mark of a deleted name as a word of unknown source and may count on.
        learned.add("zorbex", WordSource.UNKNOWN, 1L)
        learned.remove("zorbex", RemovedReason.DELETED, 2L)
        corrector.capitalsChanged() // the keyboard answers again after the list changed (the dictionary changed mark)
        assertFalse("on Removed: not offered, though the row is there", strip())
        learned.restore("zorbex")
        learned.remove("zorbex", RemovedReason.DELETED, 3L)
        learned.dropRemoved("zorbex")
        corrector.capitalsChanged()
        assertTrue("off the list: offered again", strip())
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
    fun `a short form kept at its period is no name, the same word without the mark is`() {
        fun message(i: Int, shortForm: Boolean) {
            learner.onCommitted(CommittedWord("then", "then", false, null))
            learner.onCommitted(CommittedWord(before[i], before[i], false, null))
            learner.onCommitted(CommittedWord("Zorb", "Zorb", corrected = false, touches = null, shortForm = shortForm))
            learner.onCommitted(CommittedWord("today", "today", false, null))
            learner.finish("then ${before[i]} Zorb. today")
        }
        repeat(3) { message(it, shortForm = true) }
        assertNull(row("zorb"))
        message(3, shortForm = false)
        assertEquals(1, row("zorb")!!.capitalUses)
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
    fun `a capital picked from the strip is no use of the user's own, whether or not Space would have committed it`() {
        listOf("met", "saw", "with").forEach { word ->
            learner.onCommitted(CommittedWord("we", "we", false, null))
            learner.onCommitted(CommittedWord(word, word, false, null))
            learner.onCommitted(CommittedWord("zorbex", "Zorbex", corrected = false, touches = null, picked = true))
            learner.finish("we $word Zorbex")
        }
        assertNull(row("zorbex"))
        // A form the user typed himself and then picked, with no capital added by the pick, is.
        listOf("met", "saw").forEach { word ->
            learner.onCommitted(CommittedWord("we", "we", false, null))
            learner.onCommitted(CommittedWord(word, word, false, null))
            learner.onCommitted(CommittedWord("Zorbex", "Zorbex", corrected = false, touches = null, picked = true))
            learner.finish("we $word Zorbex")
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
        repeat(2) { sendName(on = ofAnotherLanguage) }
        assertEquals(0, other.size)
        assertEquals(0, capitals.size)
        repeat(2) { sendName() }
        assertEquals(2, row("zorbex")!!.capitalUses)
        assertFalse(LearnedCapitals.takesPart("de"))
        assertFalse(LearnedCapitals.takesPart("he"))
        assertTrue(LearnedCapitals.takesPart("ru"))
    }

    @Test
    fun `an ordinary word never gets a capital of its own, however often it is written with one`() {
        for (word in listOf("will", "mark", "rose")) assertTrue(word, corrector.isOrdinaryWord(word))
        repeat(12) { sendName("Will") }
        repeat(12) { sendName("Mark") }
        assertEquals("no row is kept of them", 0, capitals.size)
        // A row an older build wrote, or a backup brought, is not applied either, nor offered.
        val old = LearnedCapitals().also { c -> repeat(12) { c.noteCapital("will", "Will", "w$it") } }
        corrector.learnedCapitals = old
        val out = corrector.correct("will", previous = "it")
        assertNotEquals("Will", out.autoCorrection)
        assertFalse(out.suggestions.any { it.text == "Will" })
    }

    @Test
    fun `a word the user wrote in lower case many times before is not offered with a capital after two`() {
        repeat(30) { corrector.personal!!.learnWord("saw", "zorbex") }
        repeat(2) { sendName() }
        assertEquals(30, row("zorbex")!!.lowerUses)
        assertNull(offered("zorbex"))
        repeat(2) { sendName() }
        assertNull("four capitals are not more than thirty words in lower case", offered("zorbex"))
    }

    @Test
    fun `lower case uses after a capital are counted, once a message`() {
        send("we met Zorbex")
        send("we met zorbex and zorbex")
        assertEquals(1, row("zorbex")!!.lowerUses)
    }

    @Test
    fun `a hyphen name counts as one word, a possessive counts nothing`() {
        send("we met Zorba-Mexa and O'Zorbex")
        send("we saw Zorba-Mexa or O'Zorbex")
        assertEquals(2, row("zorba-mexa")!!.capitalUses)
        assertEquals(2, row("o'zorbex")!!.capitalUses)
        assertNull(row("zorba"))
        send("we met Quillan's friend and Jean-claude")
        assertNull(row("quillan"))
        assertNull(row("jean"))
    }

    @Test
    fun `an undone capital comes back only after three new capital uses`() {
        repeat(3) { sendName() }
        assertEquals("Zorbex", offered("zorbex"))
        // The keyboard capitalised it, the user undid that.
        learner.onCommitted(CommittedWord("we", "we", false, null))
        learner.onCommitted(CommittedWord("met", "met", false, null))
        learner.onCommitted(CommittedWord("zorbex", "Zorbex", corrected = true, touches = null))
        learner.onUndone("zorbex")
        learner.finish("we met zorbex")
        assertNull(offered("zorbex"))
        assertEquals("the word put back is no use in lower case", 0, row("zorbex")!!.lowerUses)
        repeat(2) { sendName() }
        assertNull(offered("zorbex"))
        sendName()
        assertEquals("Zorbex", offered("zorbex"))
    }

    @Test
    fun `the owner is told when a capital is counted or undone, not when nothing changed`() {
        var told = 0
        learner.onCapitalsChanged = { told++ }
        send("we met people")
        assertEquals("a message with no name changes nothing", 0, told)
        sendName()
        assertEquals(1, told)
        repeat(2) { sendName() }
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
            listOf("we", before[it], "Zorbex").forEach { switching.onCommitted(CommittedWord(it, it, corrected = false, touches = null)) }
            current = TestData.corrector("en").also { it.personal = PersonalModel("en") } // another dictionary is loaded now
            switching.finish("we met Zorbex")
            current = corrector
        }
        assertNull("no dictionary to ask: no row", own.row("zorbex"))
        sendName(on = switching)
        assertEquals(1, own.row("zorbex")!!.capitalUses)
    }

    @Test
    fun `a name the list keeps only where the user types its capital is never learned, nor offered over a slip`() {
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
        // Any other name is offered.
        repeat(6) { own.noteCapital("зорбекс", "Зорбекс") }
        assertTrue(ru.correct("зорбекс", previous = "встретили").suggestions.any { it.text == "Зорбекс" })
    }

    @Test
    fun `an undone capital at the start of a sentence does not block the name`() {
        repeat(3) { sendName() }
        learner.onCommitted(CommittedWord("zorbex", "Zorbex", corrected = true, touches = null, startOfSentence = true))
        learner.onUndone("zorbex")
        learner.finish("zorbex")
        assertEquals(0L, row("zorbex")!!.undoneAt)
        assertEquals("Zorbex", offered("zorbex"))
    }

    @Test
    fun `two fields count one use each`() {
        sendName()
        learner.newField()
        sendName()
        assertEquals(2, row("zorbex")!!.capitalUses)
    }

    @Test
    fun `only the last 600 words of a long message are looked at`() {
        val filler = List(700) { "word" }
        send("we met Zorbex " + filler.joinToString(" ") + " and Zorbal")
        assertNull("far out of the window", row("zorbex"))
        assertEquals(1, row("zorbal")!!.capitalUses)
    }

    @Test
    fun `a name with a form of its own capitals is kept as the user writes it`() {
        repeat(2) { sendName("McZorbex") }
        assertEquals("McZorbex", row("mczorbex")!!.form)
        sendName("Mczorbex")
        assertEquals("McZorbex", row("mczorbex")!!.form)
    }

    // Russian, with a letter that has a second form.

    @Test
    fun `Russian names count too, with ё`() {
        val ru = TestData.corrector("ru", withNames = true).also { it.personal = PersonalModel("ru") }
        val store = LearnedCapitals()
        val russian = FinalEditLearner { ru }.also { it.capitals = { lang -> store.takeIf { lang == "ru" } } }
        listOf("видели", "знали", "ждали").forEach { send("мы $it Алёна вчера", on = russian) }
        listOf("видели", "знали", "ждали").forEach { send("мы $it Зорбек вчера", on = russian) }
        assertEquals("Алёна", store.row("алёна")!!.form)
        assertEquals(3, store.row("алёна")!!.capitalUses)
        assertEquals("Зорбек", store.offeredFor("зорбек", ru.isOrdinaryWord("зорбек")))
        send("мы видели ЗОРБЕК. Зорбек пришёл", on = russian)
        assertEquals(3, store.row("зорбек")!!.capitalUses)
    }

    // The corrector's side.

    private fun result(typed: String, auto: String? = null, vararg suggestions: String) = Corrector.Result(
        typed, suggestions.map { Corrector.Suggestion(it, 1.0, 1.0, Corrector.Kind.CORRECTION) }, auto, typedIsKnown = false, typedScore = 0.0,
    )

    private fun learned(times: Int = 2, form: String = "Zorbex") =
        LearnedCapitals().also { c -> repeat(times) { c.noteCapital(form.lowercase(), form) } }

    private val notOrdinary: (String) -> Boolean = { false }

    @Test
    fun `an offered name is second on the strip, and nothing is written`() {
        val out = learned().apply(result("zorbex", null, "zorbez", "zorbey"), "met", notOrdinary)
        assertNull(out.autoCorrection)
        assertEquals(listOf("zorbez", "Zorbex", "zorbey"), out.suggestions.map { it.text })
    }

    @Test
    fun `the offer cuts nothing from the list, so the checks read it as without the offer`() {
        val r = result("zorbex", null, "zorbez", "zorbey", "zorbel")
        val out = learned().apply(r, "met", notOrdinary)
        assertEquals(r.suggestions.size + 1, out.suggestions.size)
        assertEquals(r.suggestions.map { it.text }, out.suggestions.map { it.text }.filter { it != "Zorbex" })
        assertEquals("the strip's three slots still get a word each", listOf("zorbez", "Zorbex", "zorbey"), out.suggestions.take(3).map { it.text })
        assertFalse(out.capitalized)
    }

    @Test
    fun `a word the corrector changes, a slip or a correction, is offered no capital`() {
        val c = learned()
        val r = result("zorbexx", "zorbex", "zorbex")
        assertEquals(r, c.apply(r, "met", notOrdinary))
    }

    @Test
    fun `at a sentence start or with no word before nothing changes`() {
        val c = learned()
        for (previous in listOf(BigramModel.START, null)) {
            val r = result("zorbex")
            assertEquals(r, c.apply(r, previous, notOrdinary))
        }
    }

    @Test
    fun `a word typed in capitals or with capitals of its own stays as typed`() {
        val c = learned()
        for (typed in listOf("ZORBEX", "ZorBex", "Zorbex")) {
            val r = result(typed)
            assertEquals(r, c.apply(r, "met", notOrdinary))
        }
    }

    @Test
    fun `a name used once, or one whose capital was undone, is not offered`() {
        val undone = learned(3).also { it.noteUndone("zorbex") }
        for (c in listOf(learned(1), undone)) {
            val r = result("zorbex", null, "zorbez", "zorbey")
            assertEquals(r, c.apply(r, "met", notOrdinary))
        }
    }

    // What the Learned words page lists (#811): the rows the strip offers from, and those an undo stops.

    @Test
    fun `listed has the names offered now and those only an undo stops, each with its form`() {
        val c = LearnedCapitals()
        repeat(2) { c.noteCapital("zorbex", "Zorbex") }
        repeat(3) { c.noteCapital("zorbal", "Zorbal") }
        c.noteUndone("zorbal")
        c.noteCapital("zorbel", "Zorbel")
        val listed = c.listed(ordinary = notOrdinary)
        assertEquals(setOf("zorbex", "zorbal"), listed.map { it.word }.toSet())
        assertEquals("Zorbex", listed.first { it.word == "zorbex" }.form)
        assertFalse(listed.first { it.word == "zorbex" }.stoppedByUndo)
        assertTrue(listed.first { it.word == "zorbal" }.stoppedByUndo)
        // Offered by the same rule: what is listed as offered is what the strip offers.
        for (n in listed) {
            val offer = c.offeredFor(n.word, ordinary = false)
            assertEquals(if (n.stoppedByUndo) null else n.form, offer)
        }
    }

    @Test
    fun `listed leaves out an ordinary word, as the strip offers none`() {
        val c = LearnedCapitals()
        repeat(2) { c.noteCapital("zorbex", "Zorbex") }
        repeat(2) { c.noteCapital("will", "Will") }
        assertEquals(listOf("zorbex"), c.listed(ordinary = { it == "will" }).map { it.word })
        assertNull(c.offeredFor("will", ordinary = true))
    }

    @Test
    fun `listed has the most recently used name first`() {
        var now = 1_800_000_000_000L
        val c = LearnedCapitals(clock = { now })
        for (name in listOf("Zorbex", "Zorbal")) {
            repeat(2) { c.noteCapital(name.lowercase(), name) }
            now += 1000
        }
        assertEquals(listOf("zorbal", "zorbex"), c.listed(ordinary = notOrdinary).map { it.word })
    }

    @Test
    fun `a name the list keeps as a slip is not listed, as the strip does not offer it`() {
        val c = learned()
        assertEquals(listOf("zorbex"), c.listed(ordinary = notOrdinary).map { it.word })
        assertTrue(c.listed(ordinary = notOrdinary, capitalOnly = { it == "zorbex" }).isEmpty())
        val r = result("zorbex", null, "zorbez")
        assertEquals(r, c.apply(r, "met", notOrdinary, capitalOnly = { it == "zorbex" }))
    }

    @Test
    fun `it changes the strip only, never the letters`() {
        val out = learned().apply(result("zorbex", null, "zorbez"), "met", notOrdinary)
        assertEquals(setOf("zorbex", "zorbez"), out.suggestions.map { it.text.lowercase() }.toSet())
    }

    @Test
    fun `the user's form is offered beside the list's, McDonald and Mcdonald`() {
        val c = learned(form = "Mcdonald")
        val out = c.apply(result("mcdonald", null, "McDonald"), "met", notOrdinary)
        assertNull(out.autoCorrection)
        assertEquals(listOf("McDonald", "Mcdonald"), out.suggestions.map { it.text })
        // What the user typed with capitals of their own is left alone.
        val typedSo = result("McDonald")
        assertEquals(typedSo, c.apply(typedSo, "met", notOrdinary))
    }

    @Test
    fun `the corrector offers it after a word, only with personal data and capitalize names on, and Space writes nothing`() {
        val without = TestData.corrector("en").also { it.personal = PersonalModel("en") }.correct("zorbex", previous = "met")
        corrector.learnedCapitals = learned()
        val out = corrector.correct("zorbex", previous = "met")
        assertEquals("Space is as without it", without.autoCorrection, out.autoCorrection)
        assertTrue(out.suggestions.any { it.text == "Zorbex" })
        corrector.usePersonal = false
        assertFalse(corrector.correct("zorbex", previous = "met").suggestions.any { it.text == "Zorbex" })
        corrector.usePersonal = true
        corrector.capitalizeNames = false
        assertFalse(corrector.correct("zorbex", previous = "met").suggestions.any { it.text == "Zorbex" })
        corrector.capitalizeNames = true
        assertFalse(corrector.correct("zorbex", previous = BigramModel.START).suggestions.any { it.text == "Zorbex" })
    }

    // The stories of a second review (#807): who must not get a capital nobody wanted.

    /** A learner, its dictionary and capitals, for [lang]; the names list on, as in the keyboard. */
    private class Language(lang: String) {
        val corrector = TestData.corrector(lang, withNames = true).also { it.personal = PersonalModel(lang) }
        val capitals = LearnedCapitals().also { corrector.learnedCapitals = it }
        val learner = FinalEditLearner { corrector }.also { it.capitals = { l -> capitals.takeIf { l == lang } } }

        fun send(text: String) {
            text.split(' ').filter { it.isNotEmpty() }.forEach { learner.onCommitted(CommittedWord(it, it, corrected = false, touches = null)) }
            learner.finish(text)
        }

        /** What the keyboard writes for [word] typed in lower case after [previous]. */
        fun written(word: String, previous: String): String =
            corrector.correct(word, previous = previous).let { it.autoCorrection ?: it.typed }

        fun strip(word: String, previous: String): List<String> = corrector.correct(word, previous = previous).suggestions.map { it.text }
    }

    @Test
    fun `a user who starts each thought with Shift and no period gets no capitals on ordinary words, in English`() {
        val en = Language("en")
        // "it will rain" after a thought with no period: the Shift of the new thought is no name.
        listOf("we left Will you come", "ok Will it rain", "so sure Will they win", "is it Mark this one", "please Mark this", "well Mark the date").forEach(en::send)
        repeat(6) { en.send("see you then Will it rain today") }
        assertEquals(0, en.capitals.size)
        assertEquals("it will rain", "it " + en.written("will", "it") + " rain")
        assertEquals("please mark this", "please " + en.written("mark", "please") + " this")
        assertFalse(en.strip("will", "it").contains("Will"))
    }

    @Test
    fun `a user who starts each thought with Shift and no period gets no capitals on ordinary words, in Russian`() {
        val ru = Language("ru")
        listOf("дело в Том что", "ребята Вы где", "понял Спасибо", "конец Света", "все Вы знаете", "ну Спасибо тебе").forEach(ru::send)
        repeat(6) { ru.send("давай потом Спасибо тебе за все") }
        repeat(6) { ru.send("ну я Спс") }
        assertEquals("ordinary words and a word with no vowel have no row", 0, ru.capitals.size)
        for ((word, previous) in listOf("том" to "в", "вы" to "ребята", "спасибо" to "большое", "света" to "конец")) {
            assertEquals(word, word, ru.written(word, previous))
        }
    }

    @Test
    fun `a burst of messages about one friend with an ordinary name leaves the word as typed`() {
        val en = Language("en")
        repeat(10) { en.send("then ${before[it % before.size]} Will today") }
        assertEquals("it will rain", "it " + en.written("will", "it") + " rain")
        val ru = Language("ru")
        repeat(10) { ru.send("мы ${listOf("видели", "знали", "ждали", "ели", "пели")[it % 5]} Света вчера") }
        assertEquals("конец света", "конец " + ru.written("света", "конец"))
    }

    @Test
    fun `a name the dictionary does not have is offered after two messages in both languages, and Space leaves it as typed`() {
        val en = Language("en")
        val ru = Language("ru")
        repeat(2) {
            en.send("then ${before[it]} Zorbex today")
            ru.send("мы ${listOf("видели", "знали")[it]} Зорбек вчера")
        }
        assertEquals("zorbex", en.written("zorbex", "met"))
        assertEquals("зорбек", ru.written("зорбек", "видели"))
        assertTrue(en.strip("zorbex", "met").contains("Zorbex"))
        assertTrue(ru.strip("зорбек", "видели").contains("Зорбек"))
    }

    @Test
    fun `everyday words the dictionary lacks, written with Shift at new thoughts with no period, are never written with a capital`() {
        val en = Language("en")
        val ru = Language("ru")
        val enWords = listOf("Gif", "Config")
        val ruWords = listOf("Найс", "Сорян", "Кринж", "Имба")
        repeat(4) { n ->
            enWords.forEach { en.send("ok ${before[n]} $it today") }
            ruWords.forEach { ru.send("ну ${listOf("вот", "так", "да", "все")[n]} $it же") }
        }
        for (word in enWords) assertEquals(word, word.lowercase(), en.written(word.lowercase(), "ok"))
        for (word in ruWords) assertEquals(word, word.lowercase(), ru.written(word.lowercase(), "ну"))
    }

    @Test
    fun `a slip of a word typed with a capital three times is not mended to the capital word`() {
        val ru = Language("ru")
        val fresh = Language("ru")
        listOf("чтобы", "если", "когда").forEach { ru.send("мы ждали, $it Ыы пришли") }
        listOf("чтобы", "если", "когда").forEach { ru.send("ждали $it Ыы пришли") }
        assertEquals(fresh.written("ыы", "чтобы"), ru.written("ыы", "чтобы"))
        assertNotEquals("Вы", ru.written("ыы", "чтобы"))
        // The offer moves a word of the strip, it does not push one out.
        val offer = ru.strip("ыы", "чтобы")
        assertEquals(fresh.strip("ыы", "чтобы"), offer.filter { it != "Ыы" })
    }

    // A capital the keyboard put in is a correction for the learner, as on master: it teaches no touch points.

    @Test
    fun `a word the keyboard capitalised teaches no touch points, one kept as typed does`() {
        val touches = List(5) { com.github.dm17ryk.smartaikeyboard.engine.Touch(0.3f, 0.1f) }
        fun send(committed: String, corrected: Boolean) {
            learner.onCommitted(CommittedWord("we", "we", false, null))
            learner.onCommitted(CommittedWord("table", committed, corrected = corrected, touches = touches))
            learner.finish("we $committed")
        }
        repeat(30) { send("Table", corrected = true) }
        assertNull(corrector.personal!!.touchOffset('t'))
        repeat(30) { send("table", corrected = false) }
        assertNotNull(corrector.personal!!.touchOffset('t'))
    }

    @Test
    fun `a real correction of a slip is not a word kept, a capital apart`() {
        repeat(3) {
            learner.onCommitted(CommittedWord("we", "we", false, null))
            learner.onCommitted(CommittedWord("met", "met", false, null))
            learner.onCommitted(CommittedWord("zorbec", "Zorbex", corrected = true, touches = null))
            learner.finish("we met Zorbex")
        }
        assertFalse(corrector.isKnown("zorbec"))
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
        assertTrue("a pick is not a capital of the user's own", CapitalUses.keyboardCapital(word("anna", "Anna", picked = true)))
        assertTrue(CapitalUses.keyboardCapital(word("anna", "Anna", picked = true, autoPick = true)))
        assertFalse(CapitalUses.keyboardCapital(word("Anna", "Anna", picked = true)))
    }
}
