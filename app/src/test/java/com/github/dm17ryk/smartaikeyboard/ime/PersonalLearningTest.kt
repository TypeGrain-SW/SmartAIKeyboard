package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Learning on the phone: from the final text, from undo, from where the keys are touched. */
class PersonalLearningTest {

    private val ru: Corrector = TestData.corrector("ru").also { it.personal = PersonalModel("ru") }
    private val model get() = ru.personal!!
    private val learner = FinalEditLearner { ru }

    private fun commit(typed: String, committed: String = typed, corrected: Boolean = false) =
        learner.onCommitted(CommittedWord(typed, committed, corrected, touches = null))

    @Test
    fun `one retyped word confirms only the last deletion and a new message confirms again (#501)`() {
        repeat(2) { message ->
            listOf("тв", "тв", "ты").forEach { commit(it) }
            learner.finish("ты")
            assertEquals(message + 1.0, model.fixCount("тв", "ты"), 0.0)
            assertEquals(message + 1.0, model.wordCount("ты"), 0.0)
        }
    }

    @Test
    fun `different deleted spellings cannot claim the same final occurrence (#501)`() {
        listOf("превет", "привкт", "привет").forEach { commit(it) }
        learner.finish("привет")
        assertEquals(0.0, model.fixCount("превет", "привет"), 0.0)
        assertEquals(1.0, model.fixCount("привкт", "привет"), 0.0)
    }

    @Test
    fun `two replacements in one message count once even with two surviving words (#501)`() {
        commit("коччит")
        commit("коччит")
        learner.finish("косячит косячит")
        assertEquals(1.0, model.fixCount("коччит", "косячит"), 0.0)
        assertEquals(2.0, model.wordCount("косячит"), 0.0)
    }

    @Test
    fun `a repeated unknown typo of a Russian dictionary word becomes automatic (#498)`() {
        // Two slips outside the usual automatic cost limit, in the shipped Russian layout.
        val typo = "прювкт"
        assertFalse(ru.inDictionary(typo))
        assertTrue(ru.inDictionary("привет"))
        assertNull(ru.correct(typo).autoCorrection)
        repeat(2) { message ->
            commit(typo)
            learner.finish("привет")
            assertEquals(message == 1, ru.trustedFix(typo, "привет"))
            if (message == 0) assertNull(ru.correct(typo).autoCorrection)
        }
        assertEquals("привет", ru.correct(typo).autoCorrection)
    }

    @Test
    fun `a typo the user fixed by hand twice is corrected on its own afterwards`() {
        assertNull(ru.correct("коччит", "не").autoCorrection) // too far for the defaults
        repeat(2) {
            commit("не")
            commit("коччит")
            learner.finish("Не косячит")
        }
        assertEquals("косячит", ru.correct("коччит", "не").autoCorrection)
    }

    @Test
    fun `a typo deleted and typed again is learned as a fix`() {
        commit("не")
        commit("коччит")
        commit("косячит") // the typo was deleted, the word typed again with this keyboard
        learner.finish("Не косячит")
        assertEquals(setOf("косячит"), model.fixesOf("коччит"))
        assertEquals("no candidate was recorded", 0.0, model.boldness, 0.0)
        assertEquals(1.0, model.wordCount("косячит"), 0.0) // counted once
    }

    @Test
    fun `one fix by hand already puts the word first among the suggestions`() {
        commit("тв")
        learner.finish("ты")
        assertEquals("ты", ru.correct("тв").suggestions.first().text)
    }

    @Test
    fun `only a dictionary candidate actually held back can raise boldness (#502)`() {
        ru.strength = -100.0 // deliberately keep the typo despite an available correction
        val editor = object : TextTarget {
            override fun setComposing(text: CharSequence) {}
            override fun commit(text: CharSequence) {}
            override fun finishComposing() {}
            override fun deleteBefore(count: Int) {}
            override fun textBefore(count: Int): CharSequence = ""
        }
        val session = AutocorrectSession(editor) { ru }
        session.onCommitted = learner::onCommitted
        for (enabled in listOf(false, true)) {
            session.autoCorrectEnabled = enabled
            "привкт".forEach { session.onLetter(it.toString()) }
            session.onSpace()
            session.autoCorrectEnabled = !enabled // the setting at commit time is what counts
            learner.finish("привет")
            assertEquals(enabled, model.boldness > 0)
        }
    }

    @Test
    fun `an edit to a different word from the held candidate is no miss (#502)`() {
        learner.onCommitted(CommittedWord("привкт", "привкт", false, null, heldBack = setOf("привет")))
        learner.finish("привки")
        assertEquals(0.0, model.boldness, 0.0)
    }

    @Test
    fun `undo removes exactly this fix's confusions even after saving (#502)`() {
        model.learnFix("привкт", "привет")
        val before = model.confusionFactor('е', 'к')
        assertTrue(before < 1.0)
        repeat(2) { model.learnFix("ккк", "еек") }
        assertTrue(model.confusionFactor('е', 'к') < before)
        ru.personal = PersonalModel.load("ru", buildString { model.save(this) }.reader().buffered())
        commit("ккк", "еек", corrected = true)
        learner.onUndone("ккк")
        assertEquals(before, model.confusionFactor('е', 'к'), 0.0)
        model.learnRejectedCorrection("привкт", "привет")
        assertEquals(1.0, model.confusionFactor('е', 'к'), 0.0)
    }

    @Test
    fun `reverting a correction keeps the typed word and makes the keyboard gentler`() {
        commit("привкт", "привет", corrected = true)
        learner.finish("привкт")
        assertTrue(model.boldness < 0)
        assertFalse(ru.isKnown("привкт")) // one revert is not enough to learn an unknown word (#89)
        commit("привкт", "привет", corrected = true)
        learner.finish("привкт") // the next message confirms it
        assertTrue(ru.isKnown("привкт"))
    }

    @Test
    fun `an undone correction makes the keyboard gentler`() {
        commit("привкт", "привет", corrected = true)
        learner.onUndone("привкт")
        assertTrue(model.boldness < 0)
    }

    /** What the keyboard journals when the user picks [picked] for [typed] after picking up the text an undo restored. */
    private fun pickOverUndone(typed: String, picked: String, learned: Boolean = false) =
        learner.onCommitted(CommittedWord(typed, picked, corrected = false, touches = null, picked = true, replaces = 1, pickLearned = learned))

    @Test
    fun `picking the typed word back over an undone correction rejects it, as an undo kept does (#410)`() {
        val events = ArrayList<Pair<String, Map<String, Any?>>>()
        learner.trace = { e, fields -> events += e to fields.toMap() }
        model.learnFix("привкт", "привет") // a habit of the fix
        commit("привкт", "привет", corrected = true)
        pickOverUndone("привкт", "привкт")
        assertTrue(model.boldness < 0)
        assertTrue(model.fixesOf("привкт").isEmpty()) // the habit is forgotten
        assertEquals(listOf("learn_undo"), events.map { it.first })
        assertEquals("привкт", events.single().second["restored"])
        assertNull(events.single().second["learned"])
        assertEquals(1, learner.pending) // the pick took the correction's place
    }

    @Test
    fun `the learn_undo of a pick back names the word the pick added`() {
        val events = ArrayList<Pair<String, Map<String, Any?>>>()
        learner.trace = { e, fields -> events += e to fields.toMap() }
        commit("кот", "кит", corrected = true)
        pickOverUndone("кот", "кот", learned = true)
        assertEquals("кот", events.single { it.first == "learn_undo" }.second["learned"])
    }

    @Test
    fun `picking a third word over an undone correction learns the fix and rejects the correction (#410)`() {
        model.learnFix("тв", "та") // a habit of the fix the keyboard made
        commit("тв", "та", corrected = true)
        pickOverUndone("тв", "ты")
        assertEquals(setOf("ты"), model.fixesOf("тв"))
        assertTrue(model.boldness < 0)
    }

    @Test
    fun `an accepted correction is not taken for a rejected one (#410)`() {
        model.learnFix("привкт", "привет")
        val events = ArrayList<String>()
        learner.trace = { e, _ -> events += e }
        // Kept, with the next word typed or picked after it.
        commit("привкт", "привет", corrected = true)
        commit("клод")
        learner.onCommitted(CommittedWord("ты", "ты", corrected = false, touches = null, picked = true))
        // Undone, then the correction itself picked in the strip.
        commit("привкт", "привет", corrected = true)
        pickOverUndone("привкт", "Привет")
        learner.finish("привет клод ты Привет")
        assertEquals(0.0, model.boldness, 0.0)
        assertEquals(setOf("привет"), model.fixesOf("привкт"))
        assertFalse("learn_undo" in events)
        assertFalse("learn_revert" in events)
    }

    @Test
    fun `a rejected correction is blocked until the field closes, an accepted one never (#410)`() {
        commit("привкт", "Привет", corrected = true)
        learner.onUndone("привкт")
        commit("тв", "та", corrected = true)
        pickOverUndone("тв", "ты") // a third word
        commit("клод", "кот", corrected = true)
        pickOverUndone("клод", "кот") // the correction itself
        assertTrue(learner.rejectedHere("Привкт", "привет"))
        assertTrue(learner.rejectedHere("тв", "та"))
        assertFalse(learner.rejectedHere("клод", "кот"))
        assertFalse(learner.rejectedHere("тв", "ты"))
        learner.finish("привкт ты кот") // a message sent: still the same field
        assertTrue(learner.rejectedHere("привкт", "привет"))
        learner.newField()
        assertFalse(learner.rejectedHere("привкт", "привет"))
        assertFalse(learner.rejectedHere("тв", "та"))
    }

    @Test
    fun `nothing is blocked or counted while learning is off (#410)`() {
        commit("привкт", "привет", corrected = true)
        learner.enabled = false
        learner.onUndone("привкт")
        assertFalse(learner.rejectedHere("привкт", "привет"))
        assertEquals(0.0, model.keptOverCorrectionCount("привкт"), 0.0)
    }

    @Test
    fun `the typed word kept over its correction counts once a field, and joins the user's words in the third (#410)`() {
        val saved = ArrayList<PersonalModel>()
        learner.onModelChanged = { saved += it }
        repeat(FinalEditLearner.KEPT_FIELDS_TO_LEARN.toInt() - 1) {
            commit("привкт", "привет", corrected = true)
            learner.onUndone("привкт")
            commit("привкт", "привет", corrected = true)
            pickOverUndone("привкт", "привкт") // again in the same field
            learner.finish(null)
            learner.newField()
        }
        assertEquals(2.0, model.keptOverCorrectionCount("привкт"), 0.0)
        assertFalse(ru.isKnown("привкт"))
        assertTrue(saved.isNotEmpty()) // saved at once, whatever happens to the message
        val events = ArrayList<Map<String, Any?>>()
        learner.trace = { e, fields -> if (e == "learn_undo") events += fields.toMap() }
        commit("привкт", "привет", corrected = true)
        pickOverUndone("привкт", "привкт")
        assertTrue(ru.isKnown("привкт"))
        assertEquals(0.0, model.keptOverCorrectionCount("привкт"), 0.0)
        assertEquals(3.0, events.single()["kept"])
        assertEquals(true, events.single()["added"])
    }

    /** Two fields whose text could not be read, each with the correction of "привкт" undone and kept. */
    private fun keptInTwoUnreadFields() = repeat(2) {
        commit("привкт", "привет", corrected = true)
        learner.onUndone("привкт")
        learner.finish(null)
        learner.newField()
    }

    @Test
    fun `a word an undo learned by its count of kept fields is forgotten when the user fixes it after all (#410)`() {
        keptInTwoUnreadFields()
        commit("привкт", "привет", corrected = true)
        learner.onUndone("привкт", learned = null) // the session did not add it: no earlier message confirmed it
        assertTrue(ru.isKnown("привкт")) // the third field added it
        learner.finish("привет") // the restored typo fixed by hand
        assertFalse(ru.isKnown("привкт"))
    }

    @Test
    fun `a word a pick back learned by its count of kept fields is forgotten when the user fixes it after all (#410)`() {
        keptInTwoUnreadFields()
        commit("привкт", "привет", corrected = true)
        pickOverUndone("привкт", "привкт")
        assertTrue(ru.isKnown("привкт"))
        learner.finish("привет")
        assertFalse(ru.isKnown("привкт"))
    }

    @Test
    fun `a merge or a dash join put back is not counted as a kept word (#410)`() {
        repeat(3) {
            commit("пр ивет", "привет", corrected = true)
            learner.onUndone("пр ивет")
            assertTrue(learner.rejectedHere("пр ивет", "привет"))
            learner.newField()
        }
        assertEquals(0.0, model.keptOverCorrectionCount("пр ивет"), 0.0)
    }

    @Test
    fun `a third word picked over a correction is not counted as keeping the typed word (#410)`() {
        repeat(4) {
            commit("тв", "та", corrected = true)
            pickOverUndone("тв", "ты")
            learner.newField()
        }
        assertEquals(0.0, model.keptOverCorrectionCount("тв"), 0.0)
        assertFalse("тв" in ru.learnedWords())
    }

    @Test
    fun `fixing the typed word by hand starts its count of kept fields again (#410)`() {
        commit("привкт", "привет", corrected = true)
        learner.onUndone("привкт")
        assertEquals(1.0, model.keptOverCorrectionCount("привкт"), 0.0)
        learner.finish("привет") // the restored word edited after all
        assertEquals(0.0, model.keptOverCorrectionCount("привкт"), 0.0)
    }

    @Test
    fun `a word learned by an undo is forgotten when the user replaces it`() {
        commit("клавиаткрв", "клавиатуры", corrected = true)
        ru.addUserWord("клавиаткрв") // what the session does once the restored word is kept
        learner.onUndone("клавиаткрв", learned = "клавиаткрв")
        assertTrue(ru.isKnown("клавиаткрв"))
        val forgotten = ArrayList<String>()
        ru.onWordForgotten = { forgotten += it } // the app removes it from the saved file
        learner.finish("Клавиатура")
        assertFalse(ru.isKnown("клавиаткрв"))
        assertFalse("клавиаткрв" in ru.learnedWords())
        assertEquals(listOf("клавиаткрв"), forgotten)
    }

    @Test
    fun `a word learned by an undo stays when the user keeps it`() {
        commit("привкт", "привет", corrected = true)
        ru.addUserWord("привкт")
        learner.onUndone("привкт", learned = "привкт")
        learner.finish("привкт")
        assertTrue(ru.isKnown("привкт"))
    }

    @Test
    fun `a user word the undo did not add is not forgotten`() {
        ru.addUserWord("клавиаткрв") // saved before, by other means
        commit("клавиаткрв", "клавиатуры", corrected = true)
        learner.onUndone("клавиаткрв", learned = null)
        learner.finish("Клавиатура")
        assertTrue(ru.isKnown("клавиаткрв"))
    }

    @Test
    fun `an unknown word kept three times joins the dictionary`() {
        repeat(3) {
            assertFalse(ru.isKnown("зюзяка"))
            commit("зюзяка")
            learner.finish("Вот зюзяка!")
        }
        assertTrue(ru.isKnown("зюзяка"))
    }

    @Test
    fun `a drawn-out word kept counts as the word it draws out (#346)`() {
        commit("ну")
        commit("дааа")
        learner.finish("Ну дааа")
        assertEquals(1.0, model.wordCount("да"), 0.0)
        assertEquals(0.0, model.wordCount("дааа"), 0.0)
        assertTrue(model.pairBonus("ну", "да") > 0)
    }

    @Test
    fun `a drawn-out name kept three times teaches the name, not its drawn-out spelling (#346)`() {
        repeat(3) {
            commit("Даняяя")
            learner.finish("Даняяя")
        }
        assertTrue(ru.isKnown("даня"))
        assertFalse("даняяя" in ru.learnedWords())
    }

    @Test
    fun `an undone correction of a drawn-out word does not learn it (#346)`() {
        commit("Баа", "Ба", corrected = true)
        learner.finish("Баа") // reverted by hand
        assertFalse("баа" in ru.learnedWords())
    }

    @Test
    fun `an abbreviation ending in a repeated letter counts as itself, not as a drawn-out word (#346)`() {
        val ru = TestData.corrector("ru", withAbbreviations = true).also { it.personal = PersonalModel("ru") }
        val learner = FinalEditLearner { ru }
        for (w in listOf("про", "ИИ", "и", "ООО", "ИНН")) learner.onCommitted(CommittedWord(w, w, corrected = false, touches = null))
        learner.finish("Про ИИ и ООО ИНН")
        val model = ru.personal!!
        assertEquals(1.0, model.wordCount("ии"), 0.0)
        assertEquals(1.0, model.wordCount("ооо"), 0.0)
        assertEquals(1.0, model.wordCount("инн"), 0.0)
        assertEquals(1.0, model.wordCount("и"), 0.0) // only the "и" typed as a word
        assertEquals(0.0, model.wordCount("о"), 0.0)
        assertEquals(0.0, model.wordCount("ин"), 0.0)
        assertTrue(model.pairBonus("про", "ии") > 0)
        assertEquals(0.0, model.pairBonus("про", "и"), 0.0)
        assertTrue(model.pairBonus("и", "ооо") > 0)
    }

    @Test
    fun `a use of an abbreviation in the user's dictionary is counted (#346)`() {
        val ru = TestData.corrector("ru", withAbbreviations = true).also { it.personal = PersonalModel("ru") }
        ru.addUserWord("ИИ", WordSource.HAND)
        val used = ArrayList<String>()
        ru.onWordUsed = { used += it }
        val learner = FinalEditLearner { ru }
        learner.onCommitted(CommittedWord("ИИ", "ИИ", corrected = false, touches = null))
        learner.finish("ИИ")
        assertEquals(listOf("ии"), used)
    }

    @Test
    fun `the ordinary word an abbreviation also is still counts as drawn out in lower case (#346)`() {
        val ru = TestData.corrector("ru", withAbbreviations = true).also { it.personal = PersonalModel("ru") }
        val learner = FinalEditLearner { ru }
        learner.onCommitted(CommittedWord("ооо", "ооо", corrected = false, touches = null))
        learner.finish("ооо")
        assertEquals(1.0, ru.personal!!.wordCount("о"), 0.0)
        assertEquals(0.0, ru.personal!!.wordCount("ооо"), 0.0)
    }

    @Test
    fun `kept words count as the user's words and pairs`() {
        commit("клод")
        commit("ты")
        learner.finish("Клод ты видишь?")
        assertEquals(1.0, model.wordCount("ты"), 0.0)
        assertTrue(model.pairBonus("клод", "ты") > 0)
    }

    @Test
    fun `word pairs are learned with the context the keyboard asks with`() {
        commit("да")
        commit("привет")
        commit("клод")
        commit("ты")
        learner.finish("Да. Привет, клод ты")
        assertTrue(model.pairBonus(BigramModel.START, "привет") > 0) // after a sentence end
        assertEquals(0.0, model.pairBonus("да", "привет"), 0.0)
        assertEquals(0.0, model.pairBonus("привет", "клод"), 0.0) // after a comma the context is unknown
        assertTrue(model.pairBonus("клод", "ты") > 0)
    }

    @Test
    fun `a correction deleted and the original typed again counts as reverted`() {
        repeat(2) { // twice: one message does not confirm an unknown word (#89)
            commit("привкт", "привет", corrected = true)
            commit("привкт")
            learner.finish("привкт")
            assertTrue(model.boldness < 0)
        }
        assertTrue(ru.isKnown("привкт"))
    }

    @Test
    fun `a typo learned as a word is still fixed once the user keeps fixing it`() {
        repeat(3) {
            commit("не")
            commit("коччит")
            learner.finish("Не коччит")
        }
        assertTrue(ru.isKnown("коччит"))
        repeat(4) {
            commit("не")
            commit("коччит")
            learner.finish("Не косячит")
        }
        assertEquals("косячит", ru.correct("коччит", "не").autoCorrection)
    }

    @Test
    fun `the learner's events say when a word had a capital, and which word they are about`() {
        val events = ArrayList<Pair<String, Map<String, Any?>>>()
        learner.trace = { e, fields -> events += e to fields.toMap() }
        // Capital as typed, as sent, and none: the events' words are in lower case all the same.
        learner.onCommitted(CommittedWord("Тв", "Тв", corrected = false, touches = null, id = 7))
        learner.finish("ты")
        learner.onCommitted(CommittedWord("тв", "тв", corrected = false, touches = null, id = 8))
        learner.finish("Ты")
        learner.onCommitted(CommittedWord("тв", "тв", corrected = false, touches = null))
        learner.finish("ты")
        // A correction put back: the word the undo restored is still the same word.
        learner.onCommitted(CommittedWord("привкт", "Привет", corrected = true, touches = null, id = 9))
        learner.finish("привкт")
        assertEquals(listOf("learn_fix", "learn_fix", "learn_fix", "learn_revert"), events.map { it.first })
        assertEquals(listOf("тв", "тв", "тв", "привкт"), events.map { it.second["typed"] })
        assertEquals(listOf(true, true, false, true), events.map { it.second["capital"] })
        assertEquals(listOf(7, 8, null, 9), events.map { it.second["n"] })
    }

    @Test
    fun `a word put back by an undo keeps the number of the word it replaced`() {
        val events = ArrayList<Pair<String, Map<String, Any?>>>()
        learner.trace = { e, fields -> events += e to fields.toMap() }
        learner.onCommitted(CommittedWord("тв", "ты", corrected = true, touches = null, id = 5))
        learner.onUndone("тв")
        learner.finish("та")
        val fix = events.single { it.first == "learn_fix" }.second
        assertEquals(5, fix["n"])
        assertEquals(false, fix["capital"])
    }

    @Test
    fun `a rewritten word is not taken for a typo`() {
        commit("кошка")
        learner.finish("собака")
        assertTrue(model.fixesOf("кошка").isEmpty())
        assertEquals(0.0, model.boldness, 0.0)
    }

    @Test
    fun `nothing is learned in private fields`() {
        learner.enabled = false
        commit("неного")
        learner.finish("немного")
        assertEquals(0.0, model.boldness, 0.0)
        assertTrue(model.fixesOf("неного").isEmpty())
    }

    @Test
    fun `older text before the typed words does not confuse the alignment`() {
        commit("поткстирую")
        commit("как")
        learner.finish("Привет! Сейчас потестирую как")
        assertEquals(setOf("потестирую"), model.fixesOf("поткстирую"))
    }

    @Test
    fun `kept letters teach where the finger lands`() {
        repeat(20) {
            learner.onCommitted(CommittedWord("ты", "ты", false, listOf(Touch(0.3f, 0f), Touch(0f, 0f))))
            learner.finish("ты")
        }
        val (dx, _) = model.touchOffset('т')!!
        assertEquals(0.3, dx, 0.01)
    }

    @Test
    fun `letters picked with the lens and kept teach nothing about where the finger lands`() {
        // Enough taps for an offset of 'т' to be known; 'ы' is never touched by a finger.
        repeat(20) {
            learner.onCommitted(CommittedWord("ты", "ты", false, listOf(Touch(0.3f, 0f), null)))
            learner.finish("ты")
        }
        val before = model.touchOffset('т')!!
        assertNull("nothing learned yet for 'ы'", model.touchOffset('ы'))
        // Lens mode (#401): every letter a pick on the key's centre.
        repeat(20) {
            learner.onCommitted(CommittedWord("ты", "ты", false, listOf(Touch(0f, 0f, picked = true), Touch(0f, 0f, picked = true))))
            learner.finish("ты")
        }
        assertEquals(before, model.touchOffset('т'))
        assertNull(model.touchOffset('ы'))
    }

    @Test
    fun `a letter picked with the lens is scored as a touch on the key's centre`() {
        val en = TestData.corrector("en")
        fun suggestions(touch: Touch) = en.correct("thw", touches = listOf(touch, touch, touch)).suggestions.map { it.text to it.score }
        assertEquals(suggestions(Touch(0f, 0f)), suggestions(Touch(0f, 0f, picked = true)))
    }

    @Test
    fun `deferred touches follow each word's layout even when the same field changes layout`() {
        repeat(20) {
            model.largeKeys = false
            learner.onCommitted(CommittedWord("ты", "ты", false, listOf(Touch(0.2f, 0f), null)))
            model.largeKeys = true
            learner.onCommitted(CommittedWord("ты", "ты", false, listOf(Touch(-0.3f, 0f), null)))
            learner.finish("ты ты")
            assertTrue(model.largeKeys)
        }
        assertEquals(-0.3, model.touchOffset('т')!!.first, 0.001)
        model.largeKeys = false
        assertEquals(0.2, model.touchOffset('т')!!.first, 0.001)
    }

    @Test
    fun `a touch near the edge of a key makes its neighbour on that side cheaper`() {
        val en = TestData.corrector("en")
        fun scoreOfThe(dx: Float): Double = en.correct("thw", touches = listOf(null, null, Touch(dx, 0f)))
            .suggestions.first { it.text == "the" }.score
        // "e" is to the right of "w".
        assertTrue(scoreOfThe(0.45f) > scoreOfThe(-0.45f))
    }

    @Test
    fun `the session passes touches and commits to the learner`() {
        val editor = object : TextTarget {
            val text = StringBuilder()
            override fun setComposing(text: CharSequence) {}
            override fun commit(text: CharSequence) { this.text.append(text) }
            override fun finishComposing() {}
            override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
            override fun textBefore(count: Int): CharSequence = text.takeLast(count)
        }
        val session = AutocorrectSession(editor) { ru }
        val got = ArrayList<CommittedWord>()
        session.onCommitted = { got += it }
        "да".forEach { session.onLetter(it.toString(), Touch(0.1f, 0f)) }
        session.onSpace()
        assertEquals(1, got.size)
        assertEquals("да", got[0].committed)
        assertEquals(2, got[0].touches?.size)
    }

    @Test
    fun `each word the session puts in has a number, logged with its event and given to the learner`() {
        val editor = object : TextTarget {
            val text = StringBuilder()
            override fun setComposing(text: CharSequence) {}
            override fun commit(text: CharSequence) { this.text.append(text) }
            override fun finishComposing() {}
            override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
            override fun textBefore(count: Int): CharSequence = text.takeLast(count)
        }
        val session = AutocorrectSession(editor) { ru }
        val got = ArrayList<CommittedWord>()
        session.onCommitted = { got += it }
        val logged = ArrayList<Any?>()
        session.trace = { e, fields -> if (e == "word") logged += fields.toMap()["n"] }
        for (w in listOf("да", "нет")) {
            w.forEach { session.onLetter(it.toString()) }
            session.onSpace()
        }
        assertEquals(listOf(1, 2), logged)
        assertEquals(listOf(1, 2), got.map { it.id })
        // Only a number: it starts again after 9999.
        repeat(9997) { session.takeWordId() }
        assertEquals(1, session.takeWordId())
    }

    @Test
    fun `the model survives saving and loading`() {
        model.learnWord("клод", "ты")
        model.learnFix("тв", "ты")
        model.learnRejectedCorrection()
        model.learnKeptOverCorrection("привкт")
        repeat(20) { model.learnTouch('т', Touch(0.2f, -0.1f)) }
        val text = StringBuilder().also { model.save(it) }.toString()
        val loaded = PersonalModel.load("ru", text.reader().buffered())
        assertEquals(1.0, loaded.wordCount("ты"), 0.0)
        assertTrue(loaded.pairBonus("клод", "ты") > 0)
        assertEquals(setOf("ты"), loaded.fixesOf("тв"))
        assertEquals(model.boldness, loaded.boldness, 0.0)
        assertEquals(1.0, loaded.keptOverCorrectionCount("привкт"), 0.0)
        assertEquals(0.2, loaded.touchOffset('т')!!.first, 0.001)
        assertNotEquals(1.0, loaded.confusionFactor('ы', 'в'))
    }

    @Test
    fun `the large keys layout learns its own touches and keeps them apart when saved`() {
        repeat(20) { model.learnTouch('т', Touch(0.2f, -0.1f)) }
        val before = model.version
        model.largeKeys = true
        assertTrue("a result for the other layout's touches is not reused", model.version > before)
        assertNull("nothing learned on the large keys yet", model.touchOffset('т'))
        repeat(20) { model.learnTouch('т', Touch(-0.3f, 0.05f)) }
        assertEquals(-0.3, model.touchOffset('т')!!.first, 0.001)

        val text = StringBuilder().also { model.save(it) }.toString()
        val loaded = PersonalModel.load("ru", text.reader().buffered())
        assertEquals(0.2, loaded.touchOffset('т')!!.first, 0.001) // the standard layout by default
        loaded.largeKeys = true
        assertEquals(-0.3, loaded.touchOffset('т')!!.first, 0.001)
        model.largeKeys = false
        assertEquals(0.2, model.touchOffset('т')!!.first, 0.001)
    }

    @Test
    fun `undoing a correction the user made a habit of forgets the habit`() {
        repeat(2) {
            commit("не")
            commit("коччит")
            learner.finish("Не косячит")
        }
        assertEquals("косячит", ru.correct("коччит", "не").autoCorrection)
        commit("коччит", "косячит", corrected = true)
        learner.onUndone("коччит")
        ru.addUserWord("коччит") // what the session does on undo
        assertNull(ru.correct("коччит", "не").autoCorrection)
    }

    @Test
    fun `the word still being typed when the field closes is journaled`() {
        val editor = object : TextTarget {
            override fun setComposing(text: CharSequence) {}
            override fun commit(text: CharSequence) {}
            override fun finishComposing() {}
            override fun deleteBefore(count: Int) {}
            override fun textBefore(count: Int): CharSequence = ""
        }
        val session = AutocorrectSession(editor) { ru }
        val got = ArrayList<CommittedWord>()
        session.onCommitted = { got += it }
        "да".forEach { session.onLetter(it.toString(), Touch(0f, 0f)) }
        session.reset()
        assertEquals(listOf("да"), got.map { it.committed })
    }

    @Test
    fun `a contraction typed as it is is not taken for a fix`() {
        val en = TestData.corrector("en").also { it.personal = PersonalModel("en") }
        val enLearner = FinalEditLearner { en }
        // The keyboard journals "it"; the apostrophe is a separator and "s" is attached to it.
        enLearner.onCommitted(CommittedWord("it", "it", false, null))
        enLearner.finish("it's")
        assertTrue(en.personal!!.fixesOf("it").isEmpty())
        assertEquals(0.0, en.personal!!.boldness, 0.0)
    }

    @Test
    fun `with personal suggestions off the learned habits are not used`() {
        repeat(2) {
            commit("не")
            commit("коччит")
            learner.finish("Не косячит")
        }
        fun scoreOfFix() = ru.correct("коччит", "не").suggestions.first { it.text == "косячит" }.score
        val withHabits = scoreOfFix()
        ru.usePersonal = false
        // The fixed word stays a saved word, but the habit no longer lifts it.
        assertTrue(scoreOfFix() < withHabits)
    }

    @Test
    fun `the autocorrect setting makes corrections gentler or bolder`() {
        assertEquals("привет", ru.correct("привкт").autoCorrection)
        ru.strength = -100.0
        assertNull(ru.correct("привкт").autoCorrection)
    }

    @Test
    fun `with autocorrect off the typed word is kept`() {
        val editor = object : TextTarget {
            val text = StringBuilder()
            override fun setComposing(text: CharSequence) {}
            override fun commit(text: CharSequence) { this.text.append(text) }
            override fun finishComposing() {}
            override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
            override fun textBefore(count: Int): CharSequence = text.takeLast(count)
        }
        val session = AutocorrectSession(editor) { ru }
        session.autoCorrectEnabled = false
        session.onCommitted = learner::onCommitted
        "привкт".forEach { session.onLetter(it.toString()) }
        session.onSpace()
        assertEquals("привкт ", editor.text.toString())
        learner.finish("привет")
        assertEquals(1.0, model.fixCount("привкт", "привет"), 0.0)
        assertEquals(0.0, model.boldness, 0.0)
    }
}
