package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A word picked from the strip that only completes what was typed ("на" -> "нас", "толь" -> "только")
 * is a completion, not a typo fixed (#488): it counts as a use of the word, but is never learned as a
 * fix, so typing the prefix and Space never turns it into the long word. A pick that corrects the typed
 * word is still learned as a fix, and saved completion fixes are dropped when the model loads.
 */
class StripCompletionsTest {

    private val ru: Corrector = TestData.corrector("ru").also { it.personal = PersonalModel("ru") }
    private val model get() = ru.personal!!
    private val learner = FinalEditLearner { ru }

    /** An editor with the cursor at the end of [text]. */
    private class Editor : TextTarget {
        val text = StringBuilder()
        override fun setComposing(text: CharSequence) {}
        override fun commit(text: CharSequence) { this.text.append(text) }
        override fun finishComposing() {}
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.takeLast(count)
        override fun textAfter(count: Int): CharSequence = ""
    }

    private val editor = Editor()
    private val session = AutocorrectSession(editor) { ru }.also { it.onCommitted = learner::onCommitted }

    private fun type(word: String) = word.forEach { session.onLetter(it.toString()) }

    /** One message: "и", then [typed] completed to [picked] from the strip, then "так", sent. */
    private fun pickInMessage(typed: String, picked: String) {
        type("и")
        session.onSpace()
        type(typed)
        session.pick(picked)
        type("так")
        session.onSpace()
        learner.finish(editor.text.toString())
        learner.newField()
        session.reset()
        editor.text.setLength(0)
    }

    @Test
    fun `a completion picked from the strip is no fix, and its prefix and Space stay as typed (#488)`() {
        // Learned as fixes, "сво" and "эт" with Space became "свой" and "эти" after "и".
        for ((prefix, word) in listOf("сво" to "свой", "эт" to "эти", "на" to "нас")) {
            repeat(3) { pickInMessage(prefix, word) }
            // Typing the prefix and Space keeps it.
            type("и")
            session.onSpace()
            type(prefix)
            session.onSpace()
            assertEquals("и $prefix ", editor.text.toString())
            assertTrue(model.fixesOf(prefix).toString(), model.fixesOf(prefix).isEmpty())
            assertEquals(0.0, model.boldness, 0.0)
            // Each pick counts as a use of the word: the strip ranks it higher.
            assertEquals(3.0, model.wordCount(word), 0.0)
            assertTrue(model.wordBonus(word) > 0)
            session.reset()
            editor.text.setLength(0)
        }
    }

    @Test
    fun `longer completions picked many times are not learned as fixes either (#488)`() {
        repeat(4) {
            pickInMessage("толь", "только")
            pickInMessage("слад", "сладких")
            pickInMessage("акку", "аккуратно")
        }
        for (prefix in listOf("толь", "слад", "акку")) assertTrue(prefix, model.fixesOf(prefix).isEmpty())
        assertEquals(4.0, model.wordCount("только"), 0.0)
        assertEquals(0.0, model.boldness, 0.0)
    }

    @Test
    fun `a completion picked in another case is a completion too (#488)`() {
        learner.onCommitted(CommittedWord("На", "Нас", corrected = false, touches = null, picked = true))
        assertTrue(model.fixesOf("на").isEmpty())
    }

    @Test
    fun `a completion picked for a word the cursor was put in is no fix either (#488)`() {
        learner.onCommitted(CommittedWord("у", "у", corrected = false, touches = null))
        learner.onCommitted(CommittedWord("на", "на", corrected = false, touches = null))
        var saved = 0
        learner.onModelChanged = { saved++ }
        learner.onReplaced(
            CommittedWord("на", "нас", corrected = false, touches = null, picked = true), "у ", fieldStart = true, fix = "на" to "нас",
        )
        assertTrue(model.fixesOf("на").isEmpty())
        assertEquals("nothing learned, nothing to save", 0, saved)
    }

    @Test
    fun `a correction picked from the strip is still learned as a fix (#488)`() {
        repeat(2) { pickInMessage("превет", "привет") }
        assertEquals(setOf("привет"), model.fixesOf("превет"))
        assertEquals(2.0, model.fixCount("превет", "привет"), 0.0)
        // A pick never makes the keyboard bolder: it was the keyboard's own suggestion.
        assertEquals(0.0, model.boldness, 0.0)
    }

    @Test
    fun `a correction picked that is longer than the typed word but not its completion is still learned (#488)`() {
        pickInMessage("тольо", "только")
        assertEquals(setOf("только"), model.fixesOf("тольо"))
    }

    @Test
    fun `a pick is told as a completion by its typed and picked words (#488)`() {
        assertEquals("completion", FinalEditLearner.pickSkipped("на", "нас"))
        assertEquals("completion", FinalEditLearner.pickSkipped("На", "нас"))
        assertNull(FinalEditLearner.pickSkipped("превет", "привет"))
        assertNull(FinalEditLearner.pickSkipped("нас", "на"))
        assertNull(FinalEditLearner.pickSkipped("на", "на"))
        assertNull(FinalEditLearner.pickSkipped("", "на"))
    }

    @Test
    fun `why a pick was learned as no fix stays in the log, without its words (#488)`() {
        val pick = """{"t":1,"e":"pick","typed":"на","picked":"нас","len":2,"skipped":"completion","lang":"ru"}"""
        assertEquals("""{"t":1,"e":"pick","len":2,"skipped":"completion","lang":"ru"}""", DumpScrubber.event(pick))
        val cursorPick = """{"t":1,"e":"cursor_pick","typed":"на","picked":"нас","len":2,"at":"end","skipped":"completion","lang":"ru"}"""
        assertEquals("""{"t":1,"e":"cursor_pick","len":2,"at":"end","skipped":"completion","lang":"ru"}""", DumpScrubber.event(cursorPick))
    }

    @Test
    fun `saved completion fixes are dropped when the model loads, its words and other fixes kept (#488)`() {
        val saved = listOf(
            "personal-model v1", "b\t0.3", "w\tнас\t5.0", "w\tтолько\t9.0", "p\tу\tнас\t2.0",
            "f\tна\tнас\t2.0", "f\tтоль\tтолько\t6.0", "f\tслад\tсладких\t3.0",
            "f\tпривкт\tпривет\t2.0", "f\tтв\tты\t1.0", "f\tтольо\tтолько\t1.0", "f\tнас\tна\t1.0",
        ).joinToString("\n", postfix = "\n")
        val loaded = PersonalModel.load("ru", saved.reader().buffered())
        for (prefix in listOf("на", "толь", "слад")) assertTrue(prefix, loaded.fixesOf(prefix).isEmpty())
        assertEquals(0.0, loaded.fixCount("на", "нас"), 0.0)
        assertEquals(setOf("привет"), loaded.fixesOf("привкт"))
        assertEquals(setOf("ты"), loaded.fixesOf("тв"))
        assertEquals(setOf("только"), loaded.fixesOf("тольо"))
        assertEquals(setOf("на"), loaded.fixesOf("нас")) // shorter, not a completion: kept
        assertEquals(5.0, loaded.wordCount("нас"), 0.0)
        assertEquals(9.0, loaded.wordCount("только"), 0.0)
        assertTrue(loaded.pairBonus("у", "нас") > 0)
        assertEquals(0.3, loaded.boldness, 0.0)
        // What is dropped stays dropped once saved.
        val again = PersonalModel.load("ru", StringBuilder().also { loaded.save(it) }.toString().reader().buffered())
        assertTrue(again.fixesOf("толь").isEmpty())
        assertEquals(setOf("привет"), again.fixesOf("привкт"))
    }

    @Test
    fun `the model itself never learns a completion as a fix (#488)`() {
        model.learnFix("на", "нас")
        model.learnFix("толь", "только")
        assertTrue(model.fixesOf("на").isEmpty())
        assertTrue(model.fixesOf("толь").isEmpty())
        model.learnFix("превет", "привет")
        assertEquals(setOf("привет"), model.fixesOf("превет"))
    }
}
