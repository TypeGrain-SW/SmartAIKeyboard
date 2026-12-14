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
 * One edit, undo or pick no longer adds a word to the user's dictionary (#89): a word the keyboard
 * learns on its own must look like a word and be confirmed, kept in an earlier message too. Every
 * word here is made up.
 */
class LearningJunkTest {

    /** An editor with a composing region at the end, like InputConnection. */
    private class Editor : TextTarget {
        val text = StringBuilder()
        private var composingStart = -1
        var after = ""
        private fun clearComposing() {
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
        override fun textAfter(count: Int): CharSequence = after.take(count)
        override fun composeBefore(count: Int, text: CharSequence) {
            composingStart = maxOf(0, this.text.length - count)
            setComposing(text)
        }
        override fun toString() = text.toString()
    }

    private var now = 1_000L

    /** A corrector of [lang] with a personal model, wired to [store] like CorrectorRepository. */
    private fun corrector(lang: String, store: LearnedWords): Corrector =
        TestData.corrector(lang).also { c ->
            c.personal = PersonalModel(lang)
            c.onWordLearned = { w, source, inUse ->
                store.add(w, source, now++, count = c.personal!!.wordCount(w).toInt() + if (inUse) 1 else 0)
            }
            c.onWordUsed = { w -> store.bump(w, now++) }
            c.onWordForgotten = { w -> store.remove(w, RemovedReason.FIXED, now++) }
            c.mayLearn = { w -> !store.isRemoved(w) }
            c.mayForget = { w -> store.get(w)?.kept != true }
        }

    private val store = LearnedWords()
    private val ru = corrector("ru", store)
    private val learner = FinalEditLearner { ru }

    private val heStore = LearnedWords()
    private val he = corrector("he", heStore)
    private val heLearner = FinalEditLearner { he }

    private fun commit(typed: String, committed: String = typed, corrected: Boolean = false, learner: FinalEditLearner = this.learner) =
        learner.onCommitted(CommittedWord(typed, committed, corrected, touches = null))

    // ------------------------------------------------------------------ a word edited by hand

    @Test
    fun `one hand edit does not learn the word it was edited into`() {
        assertFalse(ru.isKnown("куздра"))
        commit("куздоа")
        learner.finish("куздра")
        assertFalse(ru.isKnown("куздра"))
        assertNull(store.get("куздра"))
        assertEquals(setOf("куздра"), ru.personal!!.fixesOf("куздоа")) // the fix itself is still learned
    }

    @Test
    fun `a hand edit learns the word once it was kept in an earlier message`() {
        commit("куздра")
        learner.finish("Вот куздра") // kept once: not a word of the user's yet
        assertFalse(ru.isKnown("куздра"))
        commit("куздоа")
        learner.finish("куздра")
        assertTrue(ru.isKnown("куздра"))
        assertEquals(WordSource.EDITED, store.get("куздра")!!.source)
    }

    @Test
    fun `the same edit twice in one message is not two messages`() {
        commit("куздоа")
        commit("и")
        commit("куздоа")
        learner.finish("куздра и куздра")
        assertFalse(ru.isKnown("куздра"))
    }

    // ------------------------------------------------------------------ a correction reverted

    @Test
    fun `one revert by hand does not learn the typed word`() {
        commit("куздоа", "куздра", corrected = true)
        learner.finish("куздоа")
        assertFalse(ru.isKnown("куздоа"))
        assertTrue(ru.personal!!.boldness < 0) // the keyboard still becomes gentler
    }

    @Test
    fun `a dictionary word put back over a correction is kept as typed at once`() {
        assertTrue(ru.isKnown("кот"))
        commit("кот", "кит", corrected = true)
        learner.finish("кот")
        assertTrue("кот" in ru.learnedWords()) // not a new word: only never replaced again
    }

    @Test
    fun `a Hebrew word reverted in two messages is learned as an undo`() {
        assertFalse(he.isKnown("זבנגו"))
        commit("זבנגו", "זבנגה", corrected = true, learner = heLearner)
        heLearner.finish("זבנגו")
        assertFalse(he.isKnown("זבנגו"))
        commit("זבנגו", "זבנגה", corrected = true, learner = heLearner)
        heLearner.finish("זבנגו")
        assertTrue(he.isKnown("זבנגו"))
        assertEquals(WordSource.UNDO, heStore.get("זבנגו")!!.source)
    }

    // ------------------------------------------------------------------ an undo in the session

    private val editor = Editor()
    private val session = AutocorrectSession(editor) { ru }.also { s ->
        s.onCommitted = { learner.onCommitted(it) }
        s.onUndone = { restored, learned -> learner.onUndone(restored, learned) }
    }

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') session.onSpace() else session.onLetter(ch.toString())
    }

    /** One message: the field is cleared, the text sent. */
    private fun send() {
        session.reset()
        learner.finish(editor.toString())
        editor.text.setLength(0)
    }

    @Test
    fun `one undo kept does not learn the typed word`() {
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
        session.onBackspace { editor.deleteBefore(1) } // undoes the correction
        type(" ") // keeps what the undo restored
        assertEquals("клавиаткрв ", editor.toString())
        assertFalse(ru.isKnown("клавиаткрв"))
        send()
        assertFalse(ru.isKnown("клавиаткрв"))
        assertNull(store.get("клавиаткрв"))
    }

    @Test
    fun `an undo kept in a second message learns the word`() {
        repeat(2) {
            type("клавиаткрв ")
            session.onBackspace { editor.deleteBefore(1) }
            type(" ")
            send()
        }
        assertTrue(ru.isKnown("клавиаткрв"))
        assertEquals(WordSource.UNDO, store.get("клавиаткрв")!!.source)
        assertEquals(2, store.get("клавиаткрв")!!.count)
    }

    @Test
    fun `an undo kept, then the word edited by hand, learns neither spelling`() {
        type("клавиаткрв ")
        session.onBackspace { editor.deleteBefore(1) }
        type(" ") // kept for now
        // The user then goes back and edits it by hand into another unknown word.
        session.onCursorMoved()
        learner.finish("клавиатурв ")
        assertFalse(ru.isKnown("клавиаткрв"))
        assertFalse(ru.isKnown("клавиатурв"))
        assertEquals(0, store.size)
        assertEquals(0, store.removedSize) // nothing learned, so nothing taken back either
    }

    // ------------------------------------------------------------------ the typed word picked in the strip

    /** What the keyboard does when the typed word is tapped in the strip (LlmKeyboardService.onSuggestionPicked). */
    private fun pickTyped(): Boolean {
        val learned = session.learnTypedPick()
        session.pick(session.currentWord, learned)
        return learned
    }

    @Test
    fun `one pick of the typed word does not learn it`() {
        type("куздра")
        assertFalse(pickTyped())
        assertFalse(ru.isKnown("куздра"))
        send()
        assertNull(store.get("куздра"))
    }

    @Test
    fun `a pick of the typed word in a second message learns it, counting both uses`() {
        type("куздра")
        pickTyped()
        send()
        type("куздра")
        assertTrue(pickTyped())
        assertEquals(WordSource.PICKED, store.get("куздра")!!.source)
        send()
        assertEquals(2, store.get("куздра")!!.count)
    }

    @Test
    fun `a pick of a fragment of a word is never learned`() {
        ru.personal!!.learnWord(null, "здра") // kept before, as if in an earlier message
        editor.commit("ку")
        editor.after = "ть" // the cursor sits inside a word: only "здра" of it is typed
        type("здра")
        assertTrue(session.continuesText)
        assertFalse(pickTyped())
        assertEquals(0, store.size)
    }

    @Test
    fun `a pick of a word in two alphabets is never learned`() {
        repeat(3) {
            type("куздrа")
            assertFalse(pickTyped())
            send()
        }
        assertEquals(0, store.size)
    }

    @Test
    fun `no pick is learned in a private field`() {
        type("куздра")
        pickTyped()
        send()
        session.learningEnabled = false
        type("куздра")
        assertFalse(pickTyped())
        assertNull(store.get("куздра"))
    }

    // ------------------------------------------------------------------ a correction taken back by a pick (#410)

    /** The correction undone, the restored word picked up, and the typed word tapped in the strip. */
    private fun pickBack(): Boolean {
        session.onBackspace { editor.deleteBefore(1) } // undoes the correction
        session.onBackspace { editor.deleteBefore(1) } // picks the restored word up
        type("т")
        return pickTyped()
    }

    @Test
    fun `the typed word picked back over a correction rejects it at once, as an undo kept does (#410)`() {
        repeat(2) { // the user fixed this typo by hand twice: a habit the keyboard now corrects on its own
            commit("не")
            commit("коччит")
            learner.finish("Не косячит")
        }
        val events = ArrayList<String>()
        learner.trace = { e, _ -> events += e }
        val model = ru.personal!!
        val bolder = model.boldness
        type("не коччит ")
        assertEquals("не косячит ", editor.toString())
        assertFalse(pickBack()) // not a word of the user's yet: one message does not confirm it (#89)
        assertEquals("не коччит ", editor.toString())
        assertTrue(model.fixesOf("коччит").isEmpty()) // the habit is forgotten
        assertTrue(model.boldness < bolder) // and the keyboard is gentler
        assertEquals(listOf("learn_undo"), events.filter { it.startsWith("learn_") })
        send()
        // The next message confirms the word: picked back again, it joins the user's words.
        type("не коччит ")
        assertTrue(pickBack())
        send()
        type("не коччит ")
        assertEquals("не коччит ", editor.toString())
    }

    // ------------------------------------------------------------------ words that are not words

    @Test
    fun `key mashing kept as typed is never learned`() {
        repeat(4) {
            commit("фывааапр")
            learner.finish("фывааапр")
        }
        assertFalse(ru.isKnown("фывааапр"))
        assertEquals(0, store.size)
    }

    @Test
    fun `a word in two alphabets kept as typed is never learned`() {
        repeat(4) {
            commit("куздrа") // a Latin "r" in a Cyrillic word
            learner.finish("куздrа")
        }
        assertFalse("куздrа" in ru.learnedWords())
    }

    @Test
    fun `a mashed edit confirmed twice is still not learned`() {
        repeat(3) {
            commit("куздда")
            learner.finish("кузддда")
        }
        assertFalse("кузддда" in ru.learnedWords())
    }

    @Test
    fun `a new Hebrew word kept as typed three times is learned`() {
        repeat(3) {
            commit("זבנגו", learner = heLearner)
            heLearner.finish("זבנגו")
        }
        assertTrue(he.isKnown("זבנגו"))
        assertEquals(WordSource.TYPED, heStore.get("זבנגו")!!.source)
    }
}
