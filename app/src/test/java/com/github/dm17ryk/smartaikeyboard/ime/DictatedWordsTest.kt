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
