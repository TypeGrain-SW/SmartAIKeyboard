package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Only an edit that looks like a typo fixed teaches the personal model a fix, the letters confused in
 * it and more boldness (#475): not a word swapped for another, a word completed, or a letter typed into
 * a word through the cursor. Letters are learned as confused only on neighbouring keys, and a model
 * that learned the rest before recovers as it loads.
 */
class LearnRealTyposTest {

    private val ru: Corrector = TestData.corrector("ru").also { it.personal = PersonalModel("ru") }
    private val model get() = ru.personal!!
    private val learner = FinalEditLearner { ru }
    /** The `learn_fix` events traced, by their fields. */
    private val fixEvents = ArrayList<Map<String, Any?>>().also { events ->
        learner.trace = { name, fields -> if (name == "learn_fix") events += fields.toMap() }
    }

    private fun commit(typed: String) = learner.onCommitted(CommittedWord(typed, typed, corrected = false, touches = null))

    /** "[before] [typed] [after]" typed, and sent with [final] in [typed]'s place. */
    private fun edit(typed: String, final: String, before: String = "это", after: String = "так") {
        commit(before)
        commit(typed)
        commit(after)
        learner.finish("$before $final $after")
    }

    /** Nothing of [typed] changed into [final] was learned as a typo: no fix, no confused letters, no boldness. */
    private fun assertNotLearned(typed: String, final: String) {
        assertTrue("$typed -> $final: ${model.fixesOf(typed)}", model.fixesOf(typed).isEmpty())
        typed.zip(final).filter { (t, f) -> t != f }.forEach { (t, f) ->
            assertEquals("$typed -> $final: $t for $f", 1.0, model.confusionFactor(f, t), 0.0)
        }
        assertEquals("$typed -> $final", 0.0, model.boldness, 0.0)
    }

    // ------------------------------------------------------------------ edits that are not typos

    @Test
    fun `a language switch cannot turn a Russian word choice into a missed typo (#500)`() {
        var active = ru
        val switching = FinalEditLearner { active }
        switching.onCommitted(CommittedWord("но", "но", false, null))
        active = TestData.corrector("en").also { it.personal = PersonalModel("en") }
        switching.finish("не")
        assertNotLearned("но", "не")
        assertEquals(1.0, model.wordCount("не"), 0.0)
        assertEquals(0.0, active.personal!!.wordCount("не"), 0.0)
    }

    @Test
    fun `an unknown source can still be classified after switching away (#500)`() {
        var active: Corrector? = ru
        val switching = FinalEditLearner { active }
        assertTrue(!ru.inDictionary("коччит"))
        switching.onCommitted(CommittedWord("коччит", "коччит", false, null))
        active = null
        switching.finish("косячит")
        assertEquals(1.0, model.fixCount("коччит", "косячит"), 0.0)
    }

    @Test
    fun `a one-letter word changed into another is not a missed typo (#475)`() {
        for ((typed, final) in listOf("т" to "и", "о" to "и", "в" to "и", "и" to "я", "е" to "к", "и" to "а")) {
            edit(typed, final, before = "я", after = "тебя")
            assertNotLearned(typed, final)
        }
        assertEquals(List(6) { "one_letter" }, fixEvents.map { it["skipped"] })
    }

    @Test
    fun `a dictionary word changed into another one other than by a slip is a word chosen (#475)`() {
        for ((typed, final) in listOf("но" to "не", "ну" to "н", "ве" to "все", "работает" to "работают")) {
            edit(typed, final)
            assertNotLearned(typed, final)
        }
        assertEquals(List(4) { "word_choice" }, fixEvents.map { it["skipped"] })
    }

    @Test
    fun `a word completed is not a missed correction, but still counts as used (#475)`() {
        for ((typed, final) in listOf("толь" to "только", "мен" to "меня", "на" to "нас", "ут" to "утро")) {
            edit(typed, final)
            assertNotLearned(typed, final)
            assertEquals(final, 1.0, model.wordCount(final), 0.0)
        }
        assertEquals(List(4) { "completion" }, fixEvents.map { it["skipped"] })
    }

    @Test
    fun `why an edit was no typo stays in the log, without its words (#475)`() {
        val line = """{"t":1,"e":"learn_fix","typed":"т","committed":"т","final":"и","corrected":false,"skipped":"one_letter","lang":"ru"}"""
        assertEquals("""{"t":1,"e":"learn_fix","corrected":false,"skipped":"one_letter","lang":"ru"}""", DumpScrubber.event(line))
    }

    @Test
    fun `a letter journaled as a word of its own is not fixed into the word that starts the next sentence (#475)`() {
        // "п" typed through the cursor before "ривет" and journaled after it, the next sentence typed at the end.
        for (w in listOf("ну", "ривет", "п", "и", "всё")) commit(w)
        learner.finish("Ну привет. И всё")
        assertNotLearned("п", "и")
        assertEquals("one_letter", fixEvents.single()["skipped"])
        assertEquals(true, fixEvents.single()["capital"])
    }

    /** An editor with the cursor at the end of [text] and [after] past it. */
    private class Editor : TextTarget {
        val text = StringBuilder()
        var after = ""
        override fun setComposing(text: CharSequence) {}
        override fun commit(text: CharSequence) { this.text.append(text) }
        override fun finishComposing() {}
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.takeLast(count)
        override fun textAfter(count: Int): CharSequence = after.take(count)
    }

    @Test
    fun `a letter typed through the cursor right before a word is part of it, not a word of its own (#475)`() {
        val editor = Editor()
        val session = AutocorrectSession(editor) { ru }
        val journaled = ArrayList<String>()
        session.onCommitted = { journaled += it.typed }
        editor.text.append("Ну ")
        editor.after = "ривет. И всё" // the cursor put before "ривет"
        session.onLetter("п")
        session.reset() // the cursor moves on
        assertTrue(journaled.toString(), journaled.isEmpty())
        // Typed with a space after it, the letter is a word: journaled as before.
        editor.after = ""
        session.onLetter("в")
        session.onSpace()
        assertEquals(listOf("в"), journaled)
    }

    @Test
    fun `the word a letter was typed into is learned as the typo it was (#475)`() {
        // "ривет" typed, "п" put before it through the cursor and not journaled, the rest typed at the end.
        for (w in listOf("ну", "ривет", "и", "всё")) commit(w)
        learner.finish("Ну привет. И всё")
        assertEquals(setOf("привет"), model.fixesOf("ривет"))
    }

    // ------------------------------------------------------------------ typos still learned

    @Test
    fun `a typo between two dictionary words on neighbouring keys is still learned (#475)`() {
        assertTrue(ru.inDictionary("тв") && ru.inDictionary("ты"))
        edit("тв", "ты")
        assertEquals(setOf("ты"), model.fixesOf("тв"))
        assertTrue(model.confusionFactor('ы', 'в') < 1.0)
        assertEquals("a dictionary swap is not a missed correction", 0.0, model.boldness, 0.0)
        assertEquals(null, fixEvents.single()["skipped"])
    }

    @Test
    fun `a typo with a letter far from the meant one is learned as a fix, its letters are not (#475)`() {
        edit("превет", "привет")
        assertEquals(setOf("привет"), model.fixesOf("превет"))
        assertEquals(1.0, model.confusionFactor('и', 'е'), 0.0) // "е" is two rows above "и"
        assertEquals("no evidence the engine held back", 0.0, model.boldness, 0.0)
    }

    @Test
    fun `a typo the user made a habit of in their own word is still learned (#475)`() {
        ru.addUserWord("коччит") // not a dictionary word: the user's own
        edit("коччит", "косячит", before = "не", after = "он")
        assertEquals(setOf("косячит"), model.fixesOf("коччит"))
        assertEquals("a user word is protected", 0.0, model.boldness, 0.0)
    }

    // ------------------------------------------------------------------ the model's own rules

    @Test
    fun `letters are learned as confused only on neighbouring keys, and never from one-letter words (#475)`() {
        model.learnFix("тв", "ты") // в beside ы
        model.learnFix("кот", "кит") // о and и far apart
        model.learnFix("в", "и")
        assertTrue(model.confusionFactor('ы', 'в') < 1.0)
        assertEquals(1.0, model.confusionFactor('и', 'о'), 0.0)
        assertEquals(1.0, model.confusionFactor('и', 'в'), 0.0)
        assertEquals(setOf("кит"), model.fixesOf("кот")) // the fix itself is learned
        assertTrue(model.fixesOf("в").isEmpty()) // a letter for a letter is never a habit of a fix
    }

    @Test
    fun `a polluted model ignores far-apart confusions and drops letter swaps and completions but keeps words and real fixes (#475)`() {
        val saved = listOf(
            "personal-model v1", "b\t1.5", "w\tпривет\t12.0", "p\tну\tпривет\t3.0",
            "f\tт\tи\t2.0", "f\tв\tи\t2.0", "f\tпривкт\tпривет\t2.0", "f\tтоль\tтолько\t6.0", "f\tну\tн\t1.0",
            "c\tви\t3.0", "c\tюи\t1.0", "c\tке\t2.0", "c\tыв\t1.0", "c\tёе\t1.0",
        ).joinToString("\n", postfix = "\n")
        val loaded = PersonalModel.load("ru", saved.reader().buffered())
        val c = TestData.corrector("ru").also { it.personal = loaded }
        assertEquals(1.0, loaded.confusionFactor('и', 'в'), 0.0)
        assertEquals(1.0, loaded.confusionFactor('и', 'ю'), 0.0)
        assertTrue(loaded.confusionFactor('е', 'к') < 1.0)
        assertTrue(loaded.confusionFactor('в', 'ы') < 1.0)
        assertTrue(loaded.confusionFactor('е', 'ё') < 1.0) // one key
        assertTrue(loaded.fixesOf("т").isEmpty())
        assertTrue(loaded.fixesOf("в").isEmpty())
        assertEquals(setOf("привет"), loaded.fixesOf("привкт"))
        assertTrue(loaded.fixesOf("толь").isEmpty()) // a word completed: dropped too (#488)
        // Even a genuine pick cannot justify replacing a two-letter word with one letter.
        // The old count is only ranking evidence, never permission to auto-correct (#498).
        assertTrue(!loaded.confirmedFix("ну", "н"))
        assertNotEquals("н", c.correct("ну").autoCorrection)
        assertEquals(12.0, loaded.wordCount("привет"), 0.0)
        assertTrue(loaded.pairBonus("ну", "привет") > 0)
        assertEquals(1.5, loaded.boldness, 0.0)
        // The tester's "Т" -> "И" (#475): a learned swap of one letter for another no longer turns one into the other.
        assertNotEquals("и", c.correct("т", BigramModel.START).autoCorrection?.lowercase())
        // The keys decide which counts apply, including after a save and reload.
        val again = PersonalModel.load("ru", StringBuilder().also { loaded.save(it) }.toString().reader().buffered())
        c.personal = again
        assertEquals(1.0, again.confusionFactor('и', 'в'), 0.0)
        assertEquals(1.0, again.confusionFactor('и', 'ю'), 0.0)
        assertEquals(loaded.confusionFactor('е', 'к'), again.confusionFactor('е', 'к'), 0.0)
        assertTrue(again.fixesOf("т").isEmpty())
    }

    @Test
    fun `old short pairs and dictionary swaps are suggestion only even at high counts (#498)`() {
        val pairs = listOf("ну" to "н", "ав" to "в", "ия" to "я", "е" to "не", "это" to "эту", "зоя" to "зря")
        val saved = buildString {
            appendLine("personal-model v1")
            appendLine("b\t1.2")
            pairs.forEach { (a, b) -> appendLine("f\t$a\t$b\t2.0") }
        }
        ru.personal = PersonalModel.load("ru", saved.reader().buffered())
        repeat(2) {
            for ((a, b) in pairs) {
                assertEquals(2.0, model.fixCount(a, b), 0.0)
                assertTrue("$a -> $b", !ru.trustedFix(a, b))
                for (previous in listOf(null, BigramModel.START, "и")) {
                    assertNotEquals("$previous $a", b, ru.correct(a, previous).autoCorrection?.lowercase())
                }
            }
            ru.personal = PersonalModel.load("ru", buildString { model.save(this) }.reader().buffered())
        }
    }

    @Test
    fun `short means letters on either side in every language (#498)`() {
        for ((lang, source, target) in listOf(Triple("en", "abe", "be"), Triple("he", "בּא", "אבא"), Triple("ru", "ав", "так"))) {
            val m = PersonalModel(lang)
            repeat(5) { m.learnFix(source, target) }
            assertEquals(5.0, m.fixCount(source, target), 0.0)
            assertTrue(!m.confirmedFix(source, target))
        }
    }

    @Test
    fun `a saved habit cannot override an explicitly added word (#498)`() {
        repeat(4) { model.learnFix("коччит", "косячит") }
        ru.addUserWord("коччит")
        assertTrue(!ru.trustedFix("коччит", "косячит"))
        assertEquals(null, ru.correct("коччит", "не").autoCorrection)
    }

    @Test
    fun `halving removes only the expired target from a shared source (#498)`() {
        val saved = "personal-model v1\nf\tпривкт\tпривет\t2.0\nf\tпривкт\tпривал\t0.5\n"
        val m = PersonalModel.load("ru", saved.reader().buffered())
        repeat(4999) { m.learnFix("typo$it", "word") }
        assertEquals(1.0, m.fixCount("привкт", "привет"), 0.0)
        assertEquals(0.0, m.fixCount("привкт", "привал"), 0.0)
        assertEquals(setOf("привет"), m.fixesOf("привкт"))
    }

    @Test
    fun `boldness at its cap drifts back toward 0 as the user keeps words (#475)`() {
        val bold = PersonalModel.load("ru", "personal-model v1\nb\t1.5\n".reader().buffered())
        val c = TestData.corrector("ru").also { it.personal = bold }
        val learner = FinalEditLearner { c }
        repeat(100) {
            for (w in listOf("я", "тебя", "жду", "дома")) learner.onCommitted(CommittedWord(w, w, corrected = false, touches = null))
            learner.finish("я тебя жду дома")
        }
        assertTrue("${bold.boldness}", bold.boldness in 0.0..0.5)
    }

    @Test
    fun `the personal model's neighbour test holds the keys, not the corrector that set it (#475)`() {
        // A model is cached per language and outlives the corrector (and dictionary) of a language left.
        val test = PersonalModel::class.java.getDeclaredField("neighbours").apply { isAccessible = true }.get(model)!!
        val held = test.javaClass.declaredFields.map { it.isAccessible = true; it.get(test) }
        assertTrue("$held", held.isNotEmpty() && held.none { it is Corrector })
    }

    @Test
    fun `a user who keeps fixing missed typos stays bold (#475)`() {
        repeat(60) {
            for (w in listOf("я", "тебя", "жду")) commit(w)
            learner.onCommitted(CommittedWord("неного", "неного", false, null, heldBack = setOf("немного")))
            learner.finish("я тебя жду немного")
        }
        assertTrue("${model.boldness}", model.boldness > 1.0)
    }
}
