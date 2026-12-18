package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Each way the keyboard learns a word tells where it came from, uses of learned words are counted,
 * and the user's choices on the dictionary page hold: a removed word is not learned back, a kept
 * one is not forgotten (#90). Wired like CorrectorRepository wires the app's store.
 */
class LearningSourcesTest {

    private val ru: Corrector = TestData.corrector("ru").also { it.personal = PersonalModel("ru") }
    private val learner = FinalEditLearner { ru }
    private val store = LearnedWords()
    private var now = 1_000L

    init {
        // Wired like CorrectorRepository: a word learned as it is put in counts that use.
        ru.onWordLearned = { w, source, inUse ->
            store.add(w, source, now++, count = ru.personal!!.wordCount(w).toInt() + if (inUse) 1 else 0)
        }
        ru.onWordUsed = { w -> store.bump(w, now++) }
        ru.onWordForgotten = { w -> store.remove(w, RemovedReason.FIXED, now++) }
        ru.mayLearn = { w -> !store.isRemoved(w) }
        ru.mayForget = { w -> store.get(w)?.kept != true }
    }

    private fun commit(
        typed: String,
        committed: String = typed,
        corrected: Boolean = false,
        picked: Boolean = false,
        pickLearned: Boolean = false,
    ) = learner.onCommitted(CommittedWord(typed, committed, corrected, touches = null, picked = picked, pickLearned = pickLearned))

    @Test
    fun `picking a word choice or expanding one letter does not teach a typo (#502)`() {
        commit("Но", "не", picked = true)
        commit("е", "не", picked = true)
        learner.finish("не не")
        val model = ru.personal!!
        assertTrue(model.fixesOf("но").isEmpty())
        assertTrue(model.fixesOf("е").isEmpty())
        assertEquals(2.0, model.wordCount("не"), 0.0)
        assertEquals(0.0, model.boldness, 0.0)
    }

    @Test
    fun `a word typed often is learned as typed often`() {
        repeat(3) {
            commit("зюзяка")
            learner.finish("Вот зюзяка!")
        }
        assertEquals(WordSource.TYPED, store.get("зюзяка")!!.source)
        assertEquals(3, store.get("зюзяка")!!.count) // the uses before it joined count too
    }

    /** The word was kept in an earlier message, which confirms it for an edit, an undo or a pick (#89). */
    private fun keptBefore(word: String) {
        commit(word)
        learner.finish(word)
    }

    @Test
    fun `a word the user edited a typo into is learned as edited`() {
        keptBefore("зюзяка")
        commit("зюзякв")
        learner.finish("зюзяка")
        assertEquals(WordSource.EDITED, store.get("зюзяка")!!.source)
    }

    @Test
    fun `a reverted correction is learned as an undo`() {
        keptBefore("привкт")
        commit("привкт", "привет", corrected = true)
        learner.finish("привкт")
        assertEquals(WordSource.UNDO, store.get("привкт")!!.source)
    }

    @Test
    fun `an undo in the session is learned as an undo`() {
        // An editor with a composing region at the end, like InputConnection.
        val editor = object : TextTarget {
            val text = StringBuilder()
            var composingStart = -1
            fun clearComposing() {
                if (composingStart >= 0) text.setLength(composingStart)
                composingStart = -1
            }
            override fun setComposing(text: CharSequence) {
                clearComposing()
                composingStart = if (text.isEmpty()) -1 else this.text.length
                this.text.append(text)
            }
            override fun commit(text: CharSequence) { clearComposing(); this.text.append(text) }
            override fun finishComposing() { composingStart = -1 }
            override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
            override fun textBefore(count: Int): CharSequence = text.takeLast(count)
        }
        val session = AutocorrectSession(editor) { ru }
        keptBefore("клавиаткрв")
        "клавиаткрв".forEach { session.onLetter(it.toString()) }
        session.onSpace()
        session.onBackspace { editor.deleteBefore(1) } // undoes the correction
        session.onSpace() // keeps what the undo restored
        assertEquals(WordSource.UNDO, store.get("клавиаткрв")?.source)
    }

    @Test
    fun `every later use of a learned word counts, once per use`() {
        ru.addUserWord("зюзяка", WordSource.PICKED)
        commit("зюзяка", picked = true, pickLearned = true) // the pick that learned it: its first use
        learner.finish("зюзяка")
        assertEquals(1, store.get("зюзяка")!!.count)
        repeat(2) {
            commit("зюзяка")
            learner.finish("Вот зюзяка!")
        }
        assertEquals(3, store.get("зюзяка")!!.count)
        commit("зюзякв", "зюзяка", corrected = true) // corrected into the learned word: a use too
        learner.finish("зюзяка")
        assertEquals(4, store.get("зюзяка")!!.count)
    }

    @Test
    fun `a pick that learns a word used before counts the earlier uses and this one`() {
        commit("зюзяка") // one message with it, not learned yet
        learner.finish("Вот зюзяка!")
        assertNull(store.get("зюзяка"))
        // The next message: the user picks the typed spelling from the strip, which learns it.
        assertTrue(ru.addUserWord("зюзяка", WordSource.PICKED, inUse = true))
        commit("зюзяка", picked = true, pickLearned = true)
        learner.finish("И снова зюзяка")
        assertEquals(2, store.get("зюзяка")!!.count)
    }

    @Test
    fun `a later pick of a word already learned counts as a use`() {
        ru.addUserWord("зюзяка", WordSource.PICKED)
        commit("зюзяка", picked = true, pickLearned = true)
        learner.finish("зюзяка")
        repeat(2) {
            // Picking the typed word again adds nothing, so it is an ordinary use.
            commit("зюзяка", picked = true)
            learner.finish("Вот зюзяка!")
        }
        assertEquals(3, store.get("зюзяка")!!.count)
    }

    @Test
    fun `a use typed before a switch to another language counts in the word's own language`() {
        ru.addUserWord("зюзяка", WordSource.HAND)
        var active: Corrector = ru
        val switching = FinalEditLearner { active }
        val elsewhere = mutableListOf<Pair<String, String>>()
        switching.usedElsewhere = { lang, word -> elsewhere += lang to word }
        switching.onCommitted(CommittedWord("зюзяка", "зюзяка", corrected = false, touches = null))
        active = TestData.corrector("en").also { it.personal = PersonalModel("en") } // switched before sending
        switching.finish("Вот зюзяка!")
        assertEquals(listOf("ru" to "зюзяка"), elsewhere)
    }

    @Test
    fun `a learned hyphenated word counts its uses as a whole`() {
        ru.addUserWord("кто-то", WordSource.HAND)
        commit("кто")
        commit("то")
        learner.finish("Пришёл кто-то")
        assertEquals(2, store.get("кто-то")!!.count)
        // A compound whose parts were not typed in this message (pasted) is not counted.
        commit("пришёл")
        learner.finish("Пришёл кто-то")
        assertEquals(2, store.get("кто-то")!!.count)
        // Already in the field twice, typed once more: only the new one counts.
        commit("кто")
        commit("то")
        learner.finish("кто-то и кто-то, и вот кто-то")
        assertEquals(3, store.get("кто-то")!!.count)
    }

    @Test
    fun `a learned contraction counts its uses as a whole`() {
        ru.addUserWord("don't", WordSource.HAND)
        commit("don't")
        learner.finish("I don't know")
        assertEquals(2, store.get("don't")!!.count)
        // Its parts alone are not uses of it.
        commit("don")
        learner.finish("don")
        assertEquals(2, store.get("don't")!!.count)
    }

    @Test
    fun `a hyphenated word learned by a pick counts that use once`() {
        assertTrue(ru.addUserWord("кто-то", WordSource.PICKED, inUse = true))
        assertEquals(1, store.get("кто-то")!!.count)
        commit("ктото", "кто-то", picked = true, pickLearned = true)
        learner.finish("Пришёл кто-то")
        assertEquals(1, store.get("кто-то")!!.count)
    }

    @Test
    fun `uses of words that were not learned are not counted`() {
        commit("привет")
        learner.finish("привет")
        assertNull(store.get("привет"))
        assertEquals(0, store.size)
    }

    @Test
    fun `a removed word is not learned back, by any of the keyboard's ways`() {
        ru.addUserWord("зюзяка", WordSource.PICKED)
        store.remove("зюзяка", RemovedReason.DELETED, now++)
        ru.removeUserWord("зюзяка") // what the reload after the page's change amounts to
        repeat(4) {
            commit("зюзяка")
            learner.finish("Вот зюзяка!")
        }
        assertFalse(ru.addUserWord("зюзяка", WordSource.UNDO))
        assertFalse(ru.isKnown("зюзяка"))
        assertFalse("зюзяка" in store)
        assertTrue(store.isRemoved("зюзяка"))
    }

    @Test
    fun `a kept word learned by an undo is not forgotten when the user fixes it`() {
        commit("клавиаткрв", "клавиатуры", corrected = true)
        ru.addUserWord("клавиаткрв", WordSource.UNDO)
        store.setKept("клавиаткрв", true)
        learner.onUndone("клавиаткрв", learned = "клавиаткрв")
        learner.finish("Клавиатура")
        assertTrue(ru.isKnown("клавиаткрв"))
        assertTrue("клавиаткрв" in store)
    }

    @Test
    fun `a word learned by an undo and then fixed goes to the removed list`() {
        commit("клавиаткрв", "клавиатуры", corrected = true)
        ru.addUserWord("клавиаткрв", WordSource.UNDO)
        learner.onUndone("клавиаткрв", learned = "клавиаткрв")
        learner.finish("Клавиатура")
        assertFalse(ru.isKnown("клавиаткрв"))
        assertEquals(RemovedReason.FIXED, store.removedList().single().reason)
    }

    @Test
    fun `adding a word twice tells the store once`() {
        assertTrue(ru.addUserWord("зюзяка", WordSource.HAND))
        assertFalse(ru.addUserWord("зюзяка", WordSource.TYPED))
        assertEquals(WordSource.HAND, store.get("зюзяка")!!.source)
    }
}
