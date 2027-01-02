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
        s.onUndone = { restored, learned, after -> learner.onUndone(restored, learned, after) }
        s.rejectedHere = learner::rejectedHere
        s.onTakenBack = learner::takenBack
        s.wasDictated = learner::wasDictated
        s.undoneWasDictated = learner::undoneWasDictated
    }

    private fun type(s: String) {
        for (ch in s) if (ch == ' ') session.onSpace() else session.onLetter(ch.toString())
    }

    /**
     * One message in a field of its own: the text sent, the field closed. [readable] false: the
     * keyboard could not read the field's text, so the learner drops its journal unlearned.
     */
    private fun send(readable: Boolean = true) {
        session.reset()
        learner.finish(editor.toString().takeIf { readable })
        learner.newField()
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

    /** The word typed in this field, its correction undone, deleted by hand to the last letter. */
    private fun undoAndDelete(word: String) {
        type("$word ")
        assertFalse("$word was corrected", editor.toString() == "$word ")
        session.onBackspace { editor.deleteBefore(1) } // undoes the correction
        assertEquals(word, editor.toString())
        repeat(word.length) { session.onBackspace { editor.deleteBefore(1) } }
        assertEquals("", editor.toString())
    }

    @Test
    fun `a word whose correction was undone stays when it is deleted and typed again (#1078)`() {
        undoAndDelete("клавиаткрв")
        type("клавиаткрв ")
        assertEquals("клавиаткрв ", editor.toString())
        type("и Клавиаткрв ")
        assertEquals("клавиаткрв и Клавиаткрв ", editor.toString())
        // Nothing is learned from it, and another field starts afresh.
        assertFalse(ru.isKnown("клавиаткрв"))
        send()
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
    }

    @Test
    fun `a word whose correction was undone is not replaced by another word either (#1078)`() {
        undoAndDelete("клавиаткрв")
        assertTrue(learner.rejectedHere("клавиаткрв", "клавиатура"))
        assertTrue(learner.rejectedHere("клавиаткрв", "клавиатуре"))
        assertFalse(learner.rejectedHere("клавиаткрв", "Клавиаткрв"))
        assertFalse(learner.rejectedHere("клавиаткр", "клавиатура"))
    }

    @Test
    fun `an undo kept holds for every other word too (#1078)`() {
        type("клавиаткрв ")
        session.onBackspace { editor.deleteBefore(1) }
        assertFalse("not before it is kept: Redo may still come", learner.rejectedHere("клавиаткрв", "клавиатура"))
        type(" ")
        assertTrue(learner.rejectedHere("клавиаткрв", "клавиатура"))
        assertTrue(learner.rejectedHere("клавиаткрв", "клавиатуре"))
    }

    /** "т" is "и" after "что": the user goes back, deletes the "и" and types the "т" again (#918). */
    @Test
    fun `a word typed again in place of its correction stays (#918)`() {
        type("что т вот ")
        assertEquals("что и вот ", editor.toString())
        repeat(6) { session.onBackspace { editor.deleteBefore(1) } }
        assertEquals("что ", editor.toString())
        type("т ")
        assertEquals("что т ", editor.toString())
        type("что т ")
        assertEquals("it holds for the field", "что т что т ", editor.toString())
        assertTrue(learner.rejectedHere("т", "и"))
        send()
        assertFalse("another field starts afresh", learner.rejectedHere("т", "и"))
    }

    @Test
    fun `a longer word typed again over what is left of its correction stays (#918)`() {
        type("клавиаткрв да ")
        assertEquals("клавиатура да ", editor.toString())
        repeat(7) { session.onBackspace { editor.deleteBefore(1) } }
        assertEquals("клавиат", editor.toString())
        type("крв ")
        assertEquals("клавиаткрв ", editor.toString())
    }

    /** The same slip made again elsewhere in the field is no word typed again in its place. */
    @Test
    fun `the same slip made twice is corrected twice (#918)`() {
        type("что т что т ")
        assertEquals("что и что и ", editor.toString())
        type("да ")
        repeat(3) { session.onBackspace { editor.deleteBefore(1) } }
        type("что т ")
        assertEquals("что и что и что и ", editor.toString())
    }

    /** The correction deleted after a restart of the field, and the word typed again. */
    private fun typeAgainOverRestart() {
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
        session.restarted()
        repeat("клавиатура ".length) { session.onBackspace { editor.deleteBefore(1) } }
        session.restarted()
        type("клавиаткрв ")
        assertEquals("клавиаткрв ", editor.toString())
    }

    @Test
    fun `a word typed again over a restart is corrected again after some minutes (#1230)`() {
        var time = 0L
        session.clock = { time }
        typeAgainOverRestart()
        send()
        session.fieldStarted()
        time += TypedAgain.TYPED_AGAIN_MS - 1
        type("клавиаткрв ")
        assertEquals("клавиаткрв ", editor.toString())
        send()
        session.fieldStarted()
        time += TypedAgain.TYPED_AGAIN_MS
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
    }

    @Test
    fun `where nothing is learned a word typed again is forgotten with the field (#1230)`() {
        session.learningEnabled = false
        typeAgainOverRestart()
        session.reset()
        session.fieldStarted()
        learner.newField()
        editor.text.setLength(0)
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
    }
    @Test
    fun `a word typed again in incognito is forgotten when incognito goes off in the same field (#1230)`() {
        session.learningEnabled = false
        typeAgainOverRestart()
        session.reset()
        session.learningEnabled = true
        learner.forgetRejected() // as the service does (the same field goes on)
        editor.text.setLength(0)
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
    }

    @Test
    fun `a correction deleted in one field is not being typed again in the next one (#1230)`() {
        for (left in listOf(0, 3)) { // all of it deleted, or a part
            type("клавиаткрв ")
            session.restarted()
            repeat("клавиатура ".length - left) { session.onBackspace { editor.deleteBefore(1) } }
            session.restarted()
            session.reset()
            learner.newField()
            session.fieldStarted()
            editor.text.setLength(0)
            type("клавиаткрв ")
            assertEquals("$left letters left", "клавиатура ", editor.toString())
            session.reset()
            editor.text.setLength(0)
        }
    }
    /** "клавиаткрв" is corrected, something typed after it (so Backspace deletes, no undo), and the correction deleted. */
    private fun correctedAndDeleted(before: String = "") {
        type("${before}клавиаткрв да ")
        assertTrue("corrected: $editor", editor.toString().startsWith("${before}клавиатур"))
        repeat(editor.toString().length - before.length) { session.onBackspace { editor.deleteBefore(1) } }
        assertEquals(before, editor.toString())
    }
    @Test
    fun `in one open field a word typed again stays however long ago it was corrected (#1230)`() {
        var time = 0L
        session.clock = { time }
        type("клавиаткрв да ")
        time += 60 * 60_000L
        repeat("клавиатура да ".length) { session.onBackspace { editor.deleteBefore(1) } }
        type("клавиаткрв ")
        assertEquals("клавиаткрв ", editor.toString())
        time += 60 * 60_000L
        type("клавиаткрв ")
        assertEquals("and for the rest of the field", "клавиаткрв клавиаткрв ", editor.toString())
    }

    @Test
    fun `a restart while the word is being typed again keeps the choice, whatever its letters and capitals (#1230)`() {
        for ((first, rest) in listOf("клавиатк" to "рв ", "Кл" to "авиаткрв ", "К" to "лавиаткрв ")) {
            correctedAndDeleted()
            type(first)
            session.restarted()
            type(rest)
            assertEquals(first + rest, editor.toString())
            send(readable = false)
            session.fieldStarted()
            session.fieldOf(null)
        }
    }

    @Test
    fun `a field restarted after every key keeps the choice (#1230)`() {
        type("клавиаткрв да ")
        session.restarted()
        repeat("клавиатура да ".length) {
            session.onBackspace { editor.deleteBefore(1) }
            session.restarted()
        }
        for (ch in "клавиаткрв") {
            type(ch.toString())
            session.restarted()
            session.restarted()
        }
        // Typed on after the last restart: checked at the Space.
        repeat(1) { session.onBackspace { editor.deleteBefore(1) } }
        session.restarted()
        type("в ")
        assertEquals("клавиаткрв ", editor.toString())
    }

    /** The app's Send: the field is emptied and restarted. */
    private fun appSends() {
        editor.finishComposing()
        editor.text.setLength(0)
        session.restarted()
    }

    @Test
    fun `a saved correction does not go over to the next message (#1230)`() {
        // Another word in progress, a field emptied of it, and a field emptied of the text before the deleted word.
        for ((before, typedThen) in listOf("" to "ка", "" to "кла", "вот " to "")) {
            correctedAndDeleted(before)
            type(typedThen)
            appSends()
            type("клавиаткрв ")
            assertTrue("$before|$typedThen: $editor", editor.toString().startsWith("клавиатур"))
            send(readable = false)
            session.fieldStarted()
            session.fieldOf(null)
        }
    }

    @Test
    fun `a word in progress with nothing of the correction forgets it at a restart (#1230)`() {
        correctedAndDeleted("вот ")
        type("ну")
        session.restarted()
        repeat(2) { session.onBackspace { editor.deleteBefore(1) } }
        type("клавиаткрв ")
        assertTrue("corrected: $editor", editor.toString().startsWith("вот клавиатур"))
    }
    @Test
    fun `a field that restarted keeps a correction however old, as the same field (#1230)`() {
        var time = 0L
        session.clock = { time }
        type("клавиаткрв да ")
        session.restarted()
        time += 60 * 60_000L
        repeat(editor.toString().length) { session.onBackspace { editor.deleteBefore(1) } }
        type("клавиаткрв ")
        assertEquals("клавиаткрв ", editor.toString())
    }

    @Test
    fun `anything but Delete, a restart and the word's letters ends the retyping (#1230)`() {
        val events = listOf<Pair<String, () -> Unit>>(
            "a sign" to { session.onSeparator("?") },
            "a digit" to { session.onSeparator("1") },
            "a space" to { session.onSpace() },
            "an emoji" to { session.onEmoji("\uD83D\uDE00") },
            "Enter" to { session.onEnter { } },
            "a paste" to { session.endedByPaste("") },
            "a pick" to { session.pick("да") },
            "a cursor move" to { session.onCursorMoved() },
            "a panel or mode switch" to { session.reset() },
            "Send" to { session.fieldEmptied() },
        )
        for ((name, event) in events) for (restartBefore in listOf(false, true)) for (restartAfter in listOf(false, true)) {
            correctedAndDeleted()
            if (restartBefore) session.restarted()
            event()
            editor.finishComposing()
            editor.text.setLength(0)
            if (restartAfter) session.restarted()
            type("клавиаткрв ")
            assertTrue("$name, restart $restartBefore/$restartAfter: $editor", editor.toString().startsWith("клавиатур"))
            session.reset()
            session.fieldStarted()
            session.fieldOf(null)
            learner.newField()
            editor.text.setLength(0)
        }
    }

    @Test
    fun `a correction deleted before other text does not go into the next message (#1230)`() {
        type("клавиаткрв ")
        // The cursor is put right after the correction, before " да".
        session.reset()
        editor.text.setLength(editor.text.length - 1)
        editor.after = " да"
        repeat(editor.toString().length) { session.onBackspace { editor.deleteBefore(1) } }
        assertEquals("", editor.toString())
        editor.after = ""
        appSends()
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
    }
    /** The cursor put into the "и", and "т" picked from its strip. */
    @Test
    fun `a word picked back over its correction is not corrected again (#918)`() {
        type("что т ")
        assertEquals("что и ", editor.toString())
        learner.onReplaced(CommittedWord("и", "т", corrected = false, touches = null, picked = true), "что ", fieldStart = true, fix = "и" to "т")
        assertTrue(learner.rejectedHere("т", "и"))
        assertFalse(learner.rejectedHere("и", "т"))
        type("что т ")
        assertEquals("что и что т ", editor.toString())
    }

    /** The third field in which it is kept learns the word; the user then fixes it by hand before sending. */
    @Test
    fun `a word learned by picking it back is forgotten when it is fixed after all (#918)`() {
        repeat(2) {
            type("клавиаткрв ")
            undoKept()
            send(readable = false)
        }
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
        learner.onReplaced(CommittedWord("клавиатура", "клавиаткрв", corrected = false, touches = null, picked = true), "", fieldStart = true, fix = "клавиатура" to "клавиаткрв")
        assertTrue(ru.isKnown("клавиаткрв"))
        send() // the text reads "клавиатура"
        assertFalse(ru.isKnown("клавиаткрв"))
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

    /** [word] goes into the field, dictated or as an older text; an earlier message confirmed [confirmed]. */
    private fun putIn(word: String, dictated: Boolean, confirmed: String) {
        ru.personal!!.learnWord(null, confirmed)
        editor.commit(word)
        if (dictated) learner.onDictated(word)
    }

    @Test
    fun `a dictated word edited by hand and picked as typed is not learned, another one is (#947)`() {
        for (dictated in listOf(true, false)) {
            putIn("куздро", dictated, confirmed = "куздра")
            session.onBackspace { editor.deleteBefore(1) }
            type("а")
            assertEquals(!dictated, pickTyped())
            assertEquals(!dictated, ru.isKnown("куздра"))
            assertEquals(if (dictated) 0 else 1, store.size)
            send()
            learner.newField()
        }
    }

    @Test
    fun `a dictated word edited, corrected and undone is not learned, another one is (#947)`() {
        for (dictated in listOf(true, false)) {
            putIn("клавиаткрф", dictated, confirmed = "клавиаткрв")
            session.onBackspace { editor.deleteBefore(1) }
            type("в ")
            assertEquals("клавиатура ", editor.toString())
            undoKept()
            assertEquals("клавиаткрв ", editor.toString())
            assertEquals(!dictated, ru.isKnown("клавиаткрв"))
            assertEquals(if (dictated) 0 else 1, store.size)
            send()
            learner.newField()
        }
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
        val last = editor.toString().last()
        session.onBackspace { editor.deleteBefore(1) } // picks the restored word up, less its last letter
        type(last.toString()) // typed again
        return pickTyped()
    }

    /** The correction undone, and the word it restored kept with a space. */
    private fun undoKept() {
        session.onBackspace { editor.deleteBefore(1) }
        type(" ")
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
        type("не коччит ") // the same field: the correction is not made again
        assertEquals("не коччит не коччит ", editor.toString())
        send()
        // Another field: corrected again; the earlier message confirms the word, so picked back it joins the user's words.
        type("не коччит ")
        assertEquals("не косячит ", editor.toString())
        assertTrue(pickBack())
        send()
        type("не коччит ")
        assertEquals("не коччит ", editor.toString())
    }

    @Test
    fun `an undone correction is not made again in the same field, but is in the next one (#410)`() {
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
        undoKept()
        type("клавиаткрв ")
        assertEquals("клавиаткрв клавиаткрв ", editor.toString())
        send(readable = false)
        type("клавиаткрв ") // only one field rejected it
        assertEquals("клавиатура ", editor.toString())
    }

    @Test
    fun `a word kept over the correction in three fields is learned and no longer corrected (#410)`() {
        // Fields whose text cannot be read: only the count of fields can learn the word (#89 needs a use read).
        type("клавиаткрв ")
        undoKept()
        send(readable = false)
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
        assertFalse(pickBack())
        type("клавиаткрв ") // a second rejection in the same field is not a second field
        send(readable = false)
        assertEquals(2.0, ru.personal!!.keptOverCorrectionCount("клавиаткрв"), 0.0)
        assertFalse(ru.isKnown("клавиаткрв"))
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
        undoKept() // the third field
        assertTrue(ru.isKnown("клавиаткрв"))
        assertEquals(WordSource.UNDO, store.get("клавиаткрв")!!.source)
        assertEquals(0.0, ru.personal!!.keptOverCorrectionCount("клавиаткрв"), 0.0)
        send(readable = false)
        type("клавиаткрв ")
        assertEquals("клавиаткрв ", editor.toString())
    }

    @Test
    fun `an undone merge of words split by a space is not made again in the same field (#410)`() {
        type("пр ивет ")
        assertEquals("привет ", editor.toString())
        undoKept()
        assertEquals("пр ивет ", editor.toString())
        type("пр ивет ")
        assertEquals("пр ивет пр ивет ", editor.toString())
        send()
        type("пр ивет ") // another field
        assertEquals("привет ", editor.toString())
    }

    @Test
    fun `an undone join of words across a wrong dash is not made again in the same field (#410)`() {
        /** Types [s], a dash as punctuation. */
        fun typeDashed(s: String) {
            for (ch in s) when (ch) {
                ' ' -> session.onSpace()
                '–' -> session.onSeparator("–")
                else -> session.onLetter(ch.toString())
            }
        }
        typeDashed("он кто–то ")
        assertEquals("он кто-то ", editor.toString())
        undoKept()
        assertEquals("он кто–то ", editor.toString())
        typeDashed("кто–то ")
        assertEquals("он кто–то кто–то ", editor.toString())
        send()
        typeDashed("он кто–то ") // another field
        assertEquals("он кто-то ", editor.toString())
    }

    @Test
    fun `a correction accepted in every field never counts as rejected (#410)`() {
        repeat(3) {
            type("клавиаткрв ")
            assertEquals("клавиатура ", editor.toString())
            send()
        }
        assertEquals(0.0, ru.personal!!.keptOverCorrectionCount("клавиаткрв"), 0.0)
        assertFalse(ru.isKnown("клавиаткрв"))
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString())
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
