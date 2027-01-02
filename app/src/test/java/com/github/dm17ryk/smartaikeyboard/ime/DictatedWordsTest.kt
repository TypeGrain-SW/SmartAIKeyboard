package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dictated words teach nothing (#947), whatever was typed or fixed around them. */
class DictatedWordsTest {
    private val en: Corrector = TestData.corrector("en").also { it.personal = PersonalModel("en") }
    private val model get() = en.personal!!
    private val learner = FinalEditLearner { en }

    private fun type(vararg words: String) = words.forEach {
        learner.onCommitted(CommittedWord(it, it, corrected = false, touches = null))
    }

    @Test
    fun `dictated words are not counted, typed ones around them are`() {
        type("hello")
        learner.onDictated(" the weather is fine")
        type("today")
        learner.finish("hello the weather is fine today")
        assertEquals(1.0, model.wordCount("hello"), 0.0)
        assertEquals(1.0, model.wordCount("today"), 0.0)
        for (word in listOf("the", "weather", "is", "fine")) assertEquals(word, 0.0, model.wordCount(word), 0.0)
    }

    @Test
    fun `a typo deleted and said instead teaches no fix`() {
        // The same text without dictation does: that is what the user's own hand fixed.
        type("weathwr")
        learner.finish("weather")
        assertEquals(1.0, model.fixCount("weathwr", "weather"), 0.0)

        type("mornimg")
        learner.onDictated("morning")
        learner.finish("morning")
        assertEquals(0.0, model.fixCount("mornimg", "morning"), 0.0)
        assertEquals(0.0, model.wordCount("morning"), 0.0)
    }

    @Test
    fun `a pick over a dictated word teaches nothing`() {
        learner.onDictated("their house")
        learner.onReplaced(
            CommittedWord("their", "there", corrected = false, touches = null, picked = true), "", fieldStart = true, fix = "their" to "there",
        )
        type("today")
        learner.finish("there house today")
        assertEquals(0.0, model.fixCount("their", "there"), 0.0)
        assertEquals(0.0, model.wordCount("there"), 0.0)
        assertEquals(1.0, model.wordCount("today"), 0.0)
    }

    /** [from], a word in the text, made into [typed] by hand and put in as [committed]. */
    private fun edit(from: String, typed: String, committed: String = typed, replaces: Int = 0, picked: Boolean = false) = learner.onCommitted(
        CommittedWord(typed, committed, corrected = !picked && typed != committed, touches = null, picked = picked, replaces = replaces, pickedUp = from),
    )

    @Test
    fun `a dictated word edited by hand teaches nothing, a typed one does`() {
        type("cat")
        edit("cat", "car")
        learner.finish("car")
        assertEquals(1.0, model.wordCount("car"), 0.0)

        learner.onDictated("the dog")
        edit("dog", "dig")
        edit("dig", "digs") // and once more
        type("today")
        learner.finish("the digs today")
        assertEquals(0.0, model.wordCount("dig") + model.wordCount("digs"), 0.0)
        assertEquals(1.0, model.wordCount("today"), 0.0)
    }

    @Test
    fun `nor does it corrected, picked over, undone or merged`() {
        learner.onDictated("the weather")
        edit("weather", "weathr", "weather")
        learner.onUndone("weathr", learned = null)
        assertTrue(learner.rejectedHere("weathr", "weather"))
        edit("weathr", "weath", "wealth", picked = true)
        type("to")
        edit("wealth", "to day", "today", replaces = 1)
        learner.finish("the wealth today")
        for (word in listOf("weathr", "weather", "weath", "wealth", "to", "day", "today")) assertEquals(word, 0.0, model.wordCount(word), 0.0)
        assertEquals(0.0, model.fixCount("weathr", "weather") + model.fixCount("weath", "wealth"), 0.0)
        assertEquals(0.0, model.keptOverCorrectionCount("weathr"), 0.0)
    }

    /** The word [from] of the text made into [to] by hand, the message sent: whether [to] counts as the user's. */
    private fun learnsEdit(from: String, to: String): Boolean {
        val before = model.wordCount(to)
        edit(from, to)
        learner.finish(to)
        return model.wordCount(to) > before
    }

    @Test
    fun `dictated text undone and put back is still dictated`() {
        learner.onDictated("the cat")
        learner.finish(null) // Undo left the field empty
        learner.onHistoryMoved()
        assertFalse(learnsEdit("cat", "car"))
        // Sent: the next message is a new one, until an Undo brings the old text back.
        assertTrue(learnsEdit("cat", "cats"))
        learner.onHistoryMoved()
        assertFalse(learnsEdit("cat", "cut"))
        learner.newField()
        learner.onHistoryMoved()
        assertTrue(learnsEdit("cat", "cot"))
    }

    @Test
    fun `the keyboard hidden and shown again, dictated text is still dictated`() {
        learner.onDictated("the cat")
        learner.finish("the cat", stays = true)
        assertFalse(learnsEdit("cat", "car"))
    }

    @Test
    fun `dictated while nothing may be learned, it teaches nothing after either`() {
        learner.enabled = false
        learner.onDictated("the cat")
        learner.enabled = true
        assertFalse(learnsEdit("cat", "car"))
        learner.onDictated("the dog")
        learner.enabled = false
        learner.enabled = true
        assertFalse(learnsEdit("dog", "dig"))
    }

    /** Letters typed by hand that dictated text makes a piece of a name of are no word (#1229), nor is one an undo added. */
    @Test
    fun `a typed word that dictated text goes on into a name is not learned`() {
        for ((said, text, learns) in listOf(
            Triple("_7 today", "zorbex_7 today", false),
            Triple("@quibbix.com", "zorbex@quibbix.com", false),
            Triple(" 7 today", "zorbex 7 today", true),
        )) {
            val before = model.wordCount("zorbex")
            en.addUserWord("zorbex")
            learner.wordAdded(en, "zorbex")
            type("zorbex")
            learner.onDictated(said)
            learner.finish(text)
            assertEquals(said, learns, model.wordCount("zorbex") > before)
            assertEquals(said, learns, "zorbex" in en.learnedWords())
            for (word in listOf("today", "quibbix", "com")) assertEquals(word, 0.0, model.wordCount(word), 0.0)
        }
    }

    @Test
    fun `the message after is a new one`() {
        learner.onDictated("morning")
        learner.finish("morning")
        type("morning")
        learner.finish("morning")
        assertEquals(1.0, model.wordCount("morning"), 0.0)
    }

    @Test
    fun `where the dictated words are in the text`() {
        val words = DictatedWords()
        words.add("One two three.")
        words.add("two")
        assertEquals(setOf(1, 2, 3, 5), words.placesIn(listOf("zero", "one", "two", "three", "four", "two", "two")))
        // Edited since: what is left of it.
        assertEquals(setOf(0, 2, 3), words.placesIn(listOf("one", "typed", "three", "two")))
        assertTrue(words.holds("Three"))
        assertFalse(words.holds("four"))
        words.clear()
        assertEquals(emptySet<Int>(), words.placesIn(listOf("one")))
    }
}
