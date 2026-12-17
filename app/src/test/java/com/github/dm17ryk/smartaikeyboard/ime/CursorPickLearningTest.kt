package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A candidate picked for a word already in the text (#385) takes the place of that word's journal
 * entry, so the final text lines up with the journal and the pick is never taken for a fix by hand.
 */
class CursorPickLearningTest {

    private val en: Corrector = TestData.corrector("en").also { it.personal = PersonalModel("en") }
    private val model get() = en.personal!!
    private val learner = FinalEditLearner { en }

    private fun commit(word: String) = learner.onCommitted(CommittedWord(word, word, corrected = false, touches = null))

    /** [textBefore]: what the keyboard read before the word; from the field's start when it is empty. */
    private fun pickAtCursor(word: String, picked: String, textBefore: String, fieldStart: Boolean = textBefore.isEmpty()) =
        learner.onReplaced(CommittedWord(word, picked, corrected = false, touches = null, picked = true), textBefore, fieldStart, fix = word to picked)

    /** The word around the end of [before], as the keyboard finds it in the field "[before][after]". */
    private fun cursorWord(before: String, after: String): CursorWord =
        CursorWord.find(before, beforeWhole = true, after, afterWhole = true, script = Character.UnicodeScript.LATIN)!!

    /** A candidate of [found] picked, as the keyboard reports it. */
    private fun pickFound(found: CursorWord, picked: String) = learner.onReplaced(
        CommittedWord(found.word, picked, corrected = false, touches = null, picked = true), found.textBefore, found.fieldStart,
        fix = found.learnedPick(picked), head = found.headPick(picked, id = 0),
    )

    @Test
    fun `a cursor pick cannot teach a Russian word choice or a one-letter source (#502)`() {
        val ru = TestData.corrector("ru").also { it.personal = PersonalModel("ru") }
        val cursor = FinalEditLearner { ru }
        for (typed in listOf("но", "е")) {
            cursor.onReplaced(CommittedWord(typed, "не", false, null, picked = true), "", true, typed to "не")
            assertTrue(ru.personal!!.fixesOf(typed).isEmpty())
        }
    }

    @Test
    fun `a contraction typed in this message is replaced by its head and is not a fix by hand`() {
        // Typing "I cna't say I can" journals "i", "cna", "say", "i", "can": the ending after the
        // apostrophe is not journaled. A stale "cna" entry would be taken for a typo fixed by retyping it
        // as the "can" right after.
        listOf("I", "cna", "say", "I", "can").forEach(::commit)
        pickFound(cursorWord("I cna", "'t say I can"), "can't")
        assertEquals("the pick took the head's place", 5, learner.pending)
        learner.finish("I can't say I can")
        assertEquals("an explicit pick does not make auto-correction bolder", 0.0, model.boldness, 0.0)
        assertEquals("learned once, by the pick", 1.0, model.fixCount("cna", "can"), 0.0)
        assertEquals(2.0, model.wordCount("can"), 0.0)
        assertEquals(0.0, model.wordCount("cna"), 0.0)
    }

    @Test
    fun `an earlier word of the same letters as a pasted contraction's head is left alone`() {
        commit("cna")
        commit("is")
        commit("a")
        commit("typo")
        // "I cna't" was pasted after the typed words: its head is not the typed "cna".
        pickFound(cursorWord("cna is a typo. I cna", "'t"), "can't")
        learner.finish("cna is a typo. I can't")
        assertEquals("the typed \"cna\" was kept", 1.0, model.wordCount("cna"), 0.0)
        assertEquals(0.0, model.boldness, 0.0)
    }

    @Test
    fun `a head typed earlier with typed words after it fits there, not at the cursor`() {
        commit("the")
        commit("cna")
        commit("is")
        commit("the")
        // "the cna't" pasted after "the cna is the": the typed "cna" is two words before the cursor's place.
        pickFound(cursorWord("the cna is the ", "cna't"), "can't")
        learner.finish("the cna is the can't")
        assertEquals("the typed \"cna\" was kept", 1.0, model.wordCount("cna"), 0.0)
    }

    @Test
    fun `a contraction that opens the field replaces the first entry`() {
        commit("cna")
        commit("go")
        pickFound(cursorWord("", "cna't go"), "can't")
        learner.finish("can't go")
        assertEquals(0.0, model.boldness, 0.0)
        assertEquals(1.0, model.fixCount("cna", "can"), 0.0)
    }

    @Test
    fun `a contraction pick teaches the part the corrector checks`() {
        val found = cursorWord("I cna", "'t go")
        assertEquals("cna", found.checked)
        pickFound(found, "can't")
        assertEquals("what the corrector looks up for \"cna\"", setOf("can"), model.fixesOf("cna"))
        assertTrue("the fix is used when \"cna\" is checked again", model.fixBonus("cna", "can") > 0.0)
        assertTrue("nothing under the whole word, never checked", model.fixesOf("cna't").isEmpty())
        pickFound(found, "can't")
        assertEquals("a repeat in this field is the same evidence", 1.0, model.fixCount("cna", "can"), 0.0)
        learner.newField()
        pickFound(found, "can't")
        assertEquals("a pick in another field strengthens the fix", 2.0, model.fixCount("cna", "can"), 0.0)
    }

    @Test
    fun `a pick of a word without an apostrophe still teaches the whole word`() {
        val found = cursorWord("the quick br", "onw fox")
        assertEquals("bronw" to "brown", found.learnedPick("brown"))
        pickFound(found, "brown")
        assertEquals(setOf("brown"), model.fixesOf("bronw"))
    }

    @Test
    fun `a pick that drops the contraction ending teaches nothing`() {
        val found = cursorWord("I cna", "'t go")
        assertEquals(null, found.learnedPick("can"))
        pickFound(found, "can")
        assertTrue(model.fixesOf("cna").isEmpty())
        assertTrue(model.fixesOf("cna't").isEmpty())
    }

    @Test
    fun `a pick for a word before others replaces its entry and is not a fix by hand`() {
        commit("cat")
        commit("dog")
        pickAtCursor("cat", "car", textBefore = "")
        assertEquals("the pick took the word's place", 2, learner.pending)
        learner.finish("car dog")
        assertEquals("an explicit pick does not make auto-correction bolder", 0.0, model.boldness, 0.0)
        assertEquals(1.0, model.wordCount("car"), 0.0)
        assertEquals(1.0, model.wordCount("dog"), 0.0)
        assertEquals(setOf("car"), model.fixesOf("cat"))
    }

    @Test
    fun `of the same word twice, the one the text before it agrees with is replaced`() {
        commit("cat")
        commit("dog")
        commit("cat")
        pickAtCursor("cat", "car", textBefore = "") // the first "cat", at the start of the field
        learner.finish("car dog cat")
        assertEquals(0.0, model.boldness, 0.0)
        assertEquals(1.0, model.wordCount("car"), 0.0)
        assertEquals(1.0, model.wordCount("cat"), 0.0)
    }

    @Test
    fun `the later of the same word is found by the words before it`() {
        commit("cat")
        commit("dog")
        commit("cat")
        commit("ran")
        pickAtCursor("cat", "car", textBefore = "the cat dog ")
        learner.finish("cat dog car ran")
        assertEquals(0.0, model.boldness, 0.0)
        assertEquals(1.0, model.wordCount("cat"), 0.0)
        assertEquals(1.0, model.wordCount("car"), 0.0)
    }

    @Test
    fun `a pasted copy of a typed word is learned as a pick and leaves the journal alone`() {
        val saved = ArrayList<PersonalModel>()
        learner.onModelChanged = { saved += it }
        val events = ArrayList<String>()
        learner.trace = { event, _ -> events += event }
        commit("cat")
        commit("dog")
        // " cat" pasted at the end, and "car" chosen for it: the typed "cat" is not at the cursor's place.
        pickAtCursor("cat", "car", textBefore = "cat dog ", fieldStart = true)
        assertEquals("the journal stays as typed", 2, learner.pending)
        assertEquals("the explicit fix is learned", setOf("car"), model.fixesOf("cat"))
        assertEquals("and saved at once", listOf(model), saved)
        learner.finish("cat dog car")
        assertEquals("the untouched typed \"cat\" is not taken for a replaced word", emptyList<String>(), events)
        assertEquals("the typed words were kept", 1.0, model.wordCount("cat"), 0.0)
        assertEquals(1.0, model.wordCount("dog"), 0.0)
        assertEquals("nothing taken for a fix by hand", 0.0, model.boldness, 0.0)
        assertEquals("learned once, by the pick", 1.0, model.fixCount("cat", "car"), 0.0)
    }

    /**
     * [typed] typed, which journals [journaled] (a contraction's ending is not journaled), then [picked]
     * picked for [word] at the cursor after [before], then the text sent. The learner's events.
     */
    private fun typedThenPicked(typed: String, journaled: List<String>, before: String, word: String, picked: String): List<String> {
        val events = ArrayList<String>()
        learner.trace = { event, _ -> events += event }
        journaled.forEach(::commit)
        val journaled = learner.pending
        pickAtCursor(word, picked, textBefore = before, fieldStart = true)
        assertEquals("the pick took the word's place", journaled, learner.pending)
        learner.finish(before + picked + typed.substring(before.length + word.length))
        return events
    }

    @Test
    fun `a pick after a typed contraction is found by the contraction's head`() {
        val events = typedThenPicked(
            "I can't cta cat ", journaled = listOf("I", "can", "cta", "cat"), before = "I can't ", word = "cta", picked = "cat",
        )
        assertEquals("not taken for a typo retyped as the later \"cat\"", emptyList<String>(), events)
        assertEquals(0.0, model.boldness, 0.0)
        assertEquals("learned once, by the pick", 1.0, model.fixCount("cta", "cat"), 0.0)
        assertEquals("the pick counted as a kept word", 2.0, model.wordCount("cat"), 0.0)
        assertEquals(0.0, model.wordCount("cta"), 0.0)
    }

    @Test
    fun `a pick a word after a typed contraction is not a typo retyped`() {
        // A stale "cta" entry would be taken for a typo retyped as the "cat" after it.
        val events = typedThenPicked(
            "I can't see cta cat ", journaled = listOf("I", "can", "see", "cta", "cat"), before = "I can't see ", word = "cta", picked = "cat",
        )
        assertEquals(emptyList<String>(), events)
        assertEquals("no learnMissedCorrection", 0.0, model.boldness, 0.0)
        assertEquals(1.0, model.fixCount("cta", "cat"), 0.0)
    }

    @Test
    fun `a pick after two typed contractions is found`() {
        val events = typedThenPicked(
            "I can't say it's so cta cat ", journaled = listOf("I", "can", "say", "it", "so", "cta", "cat"),
            before = "I can't say it's so ", word = "cta", picked = "cat",
        )
        assertEquals(emptyList<String>(), events)
        assertEquals(0.0, model.boldness, 0.0)
        assertEquals(1.0, model.fixCount("cta", "cat"), 0.0)
        assertEquals(0.0, model.wordCount("cta"), 0.0)
    }

    @Test
    fun `a hyphenated word typed in parts is replaced part by part and is not a fix by hand`() {
        // Typing "а кто-тл там" journals "а", "кто", "тл", "там": the hyphen finishes "кто" as a word of
        // its own. A stale "тл" entry would be taken for a typo the user fixed by hand to "то".
        val events = ArrayList<String>()
        learner.trace = { event, _ -> events += event }
        listOf("а", "кто", "тл", "там").forEach(::commit)
        val found = CursorWord.find("а кто-тл", beforeWhole = true, " там", afterWhole = true, script = Character.UnicodeScript.CYRILLIC)!!
        assertEquals("the whole hyphenated word", "кто-тл", found.word)
        pickFound(found, "кто-то")
        assertEquals("the parts took the parts' places", 4, learner.pending)
        learner.finish("а кто-то там")
        assertEquals("not taken for a typo fixed by hand", emptyList<String>(), events)
        assertEquals("an explicit pick does not make auto-correction bolder", 0.0, model.boldness, 0.0)
        assertEquals(0.0, model.fixCount("тл", "то"), 0.0)
        assertEquals(0.0, model.wordCount("тл"), 0.0)
        assertEquals(1.0, model.wordCount("то"), 0.0)
    }

    @Test
    fun `a hyphenated word at the field's start typed in parts is replaced`() {
        commit("кто")
        commit("тл")
        pickAtCursor("кто-тл", "кто-то", textBefore = "")
        assertEquals(2, learner.pending)
        learner.finish("кто-то")
        assertEquals(0.0, model.boldness, 0.0)
        assertEquals(0.0, model.fixCount("тл", "то"), 0.0)
    }

    @Test
    fun `a contraction whose head is hyphenated is replaced part by part`() {
        // Typing "his mother-in-lwa's law firm" journals "his", "mother", "in", "lwa", "law", "firm": the
        // hyphens split the head, and the ending after the apostrophe is not journaled. A stale "lwa"
        // entry would be taken for a typo retyped as the "law" right after.
        val events = ArrayList<String>()
        learner.trace = { event, _ -> events += event }
        listOf("his", "mother", "in", "lwa", "law", "firm").forEach(::commit)
        pickFound(cursorWord("his mother-in-lwa", "'s law firm"), "mother-in-law's")
        assertEquals(6, learner.pending)
        learner.finish("his mother-in-law's law firm")
        assertEquals("not taken for a typo fixed by hand", emptyList<String>(), events)
        assertEquals(0.0, model.boldness, 0.0)
        assertEquals("nothing learned for the part alone", 0.0, model.fixCount("lwa", "law"), 0.0)
        assertEquals("the picked part counted as a kept word", 2.0, model.wordCount("law"), 0.0)
        assertEquals(0.0, model.wordCount("lwa"), 0.0)
    }

    @Test
    fun `the words before the cursor are compared in the journal's form`() {
        assertEquals(listOf("i", "can", "say", "it", "o", "кто", "то"), FinalEditLearner.journaledTokens("I can't say it’s o'clock, кто-то"))
    }

    @Test
    fun `the first word typed after a draft is found`() {
        commit("cta")
        commit("dog")
        pickAtCursor("cta", "cat", textBefore = "Hello ", fieldStart = true)
        learner.finish("Hello cat dog")
        assertEquals(0.0, model.boldness, 0.0)
        assertEquals(1.0, model.wordCount("cat"), 0.0)
        assertEquals(1.0, model.fixCount("cta", "cat"), 0.0)
    }

    @Test
    fun `a word this message did not type is learned as a pick and not journaled`() {
        commit("dog")
        pickAtCursor("Cat", "Car", textBefore = "")
        assertEquals(1, learner.pending)
        learner.finish("Car dog")
        assertEquals(0.0, model.boldness, 0.0)
        assertTrue(model.fixesOf("cat").contains("car"))
    }

    @Test
    fun `a pick in text nothing was typed into is saved at once`() {
        val saved = ArrayList<PersonalModel>()
        learner.onModelChanged = { saved += it }
        pickAtCursor("cat", "car", textBefore = "")
        assertEquals("the learned pick is saved, though no message is finished", listOf(model), saved)
        learner.finish("car")
        assertEquals("nothing more to save", 1, saved.size)
    }

    @Test
    fun `nothing is learned where learning is off`() {
        var saves = 0
        learner.onModelChanged = { saves++ }
        learner.enabled = false
        pickAtCursor("cat", "car", textBefore = "")
        assertTrue(model.fixesOf("cat").isEmpty())
        assertEquals(0, saves)
    }
}
