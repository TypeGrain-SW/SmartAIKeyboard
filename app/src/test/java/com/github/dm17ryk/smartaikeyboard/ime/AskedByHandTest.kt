package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.store.PersonalStore
import com.github.dm17ryk.smartaikeyboard.store.TextMerge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Every way the keyboard has for the user to ask for a word by hand sets the time they asked for it (#750), whatever
 * the word was before: not learned, learned by typing, or their own. Through the keyboard's own repository, so its
 * hooks are the ones tested. A deletion from before that time leaves the word, one from after it takes it.
 */
@RunWith(RobolectricTestRunner::class)
class AskedByHandTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private lateinit var repository: CorrectorRepository
    private lateinit var learner: FinalEditLearner
    private lateinit var session: AutocorrectSession
    private lateinit var editor: Editor

    /** An editor with a composing region at the end, like InputConnection. */
    private class Editor : TextTarget {
        val text = StringBuilder()
        private var composingStart = -1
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
    }

    @Before
    fun setUp() = PersonalData.resetForTest()

    @After
    fun letGo() = PersonalData.resetForTest()

    private val corrector: Corrector get() = repository.get("ru")!!
    private val words: LearnedWords get() = PersonalData.of(app).getBlocking("ru").words

    /** The keyboard on an empty store: what a case before learned is saved at the reset. */
    private fun start() {
        PersonalData.resetForTest()
        app.deleteDatabase(PersonalStore.NAME)
        repository = CorrectorRepository(app)
        repository.configure(strength = 0.0, usePersonal = true)
        repository.request("ru", CorrectorRepository.Keys(TestData.letterRows("ru"), TestData.shiftKey("ru")))
        val deadline = System.currentTimeMillis() + LOAD_TIMEOUT_MS
        while (repository.get("ru") == null && System.currentTimeMillis() < deadline) Thread.sleep(LOAD_POLL_MS)
        assertNotNull("ru loaded", repository.get("ru"))
        assertEquals("nothing learned yet", 0, words.size)
        learner = FinalEditLearner { repository.get("ru") }
        editor = Editor()
        session = AutocorrectSession(editor) { repository.get("ru") }
    }

    private fun type(text: String) = text.forEach { session.onLetter(it.toString()) }

    private fun commit(typed: String, committed: String = typed, corrected: Boolean = false, picked: Boolean = false, replaces: Int = 0) =
        learner.onCommitted(CommittedWord(typed, committed, corrected, touches = null, picked = picked, replaces = replaces))

    /** What the word is when the user asks for it. */
    private enum class Was { UNKNOWN, TYPED, OWN }

    /**
     * One way to ask: [before] is done while the word is not learned yet, [ask] is what asks. [learns]: it also
     * learns a word used in an earlier message (else a word that is not learned stays so).
     */
    private class Way(val learns: Boolean, val before: () -> Unit = {}, val ask: () -> Unit)

    private val ways = mapOf(
        "undone back to, and kept" to Way(
            learns = true,
            before = {
                type(WORD)
                session.onSpace()
                assertEquals("corrected", "$FIXED ", editor.text.toString())
                session.onBackspace { editor.deleteBefore(1) }
            },
        ) { session.onSpace() },
        "picked as typed" to Way(learns = true, before = { type(WORD) }) { session.pick(WORD, session.learnTypedPick()) },
        "picked for another word" to Way(learns = false, before = { type(WORD.dropLast(2)) }) { session.pick(WORD) },
        "picked at the cursor" to Way(learns = false) {
            learner.onReplaced(CommittedWord(OTHER, WORD, corrected = false, touches = null, picked = true), "", fieldStart = true, fix = null)
        },
        "undone back to, in the journal" to Way(learns = false, before = { commit(WORD, FIXED, corrected = true) }) { learner.onUndone(WORD) },
        "picked over the correction undone" to Way(learns = false, before = { commit(WORD, FIXED, corrected = true) }) {
            commit(WORD.dropLast(1), WORD, picked = true, replaces = 1)
        },
        "reverted before sending" to Way(learns = true, before = { commit(WORD, FIXED, corrected = true) }) { learner.finish(WORD) },
        "edited to before sending" to Way(learns = true, before = { commit(OTHER) }) { learner.finish(WORD) },
    )

    @Test
    fun `asking for a word by hand keeps when, whatever the word was (#750)`() {
        val wrong = ArrayList<String>()
        for ((name, way) in ways) for (was in Was.entries) {
            val label = "$name, $was"
            start()
            corrector.personal!!.learnWord(null, WORD) // kept in an earlier message, which confirms it (#89)
            way.before()
            when (was) {
                Was.UNKNOWN -> Unit
                Was.TYPED -> assertTrue(label, corrector.addUserWord(WORD, WordSource.TYPED))
                Was.OWN -> assertTrue(label, corrector.addUserWord(WORD, WordSource.HAND))
            }
            Thread.sleep(CLOCK_STEP_MS)
            val start = System.currentTimeMillis()
            way.ask()
            val row = words.get(WORD)
            if (was == Was.UNKNOWN && !way.learns) {
                if (row != null) wrong += "$label: learned"
                continue
            }
            if (row == null || row.asked < start) wrong += "$label: asked=${row?.asked}, start=$start"
            for ((deletedAt, stays) in listOf(start - 1 to true, System.currentTimeMillis() + 1 to false)) {
                val file = LearnedWords().apply { add(WORD, WordSource.TYPED, 1L); forget(WORD, deletedAt) }
                if (WORD in TextMerge.words(words, file).words != stays) wrong += "$label: ${if (stays) "deleted by an older" else "stayed after a later"} deletion"
            }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test
    fun `typing a word, or picking it where nothing may be learned, is no asking (#750)`() {
        start()
        assertTrue(corrector.addUserWord(WORD, WordSource.HAND))
        val asked = words.get(WORD)!!.asked
        Thread.sleep(CLOCK_STEP_MS)
        repeat(4) {
            commit(WORD)
            learner.finish("вот $WORD тут")
        }
        type(WORD)
        session.onSpace()
        assertEquals(asked, words.get(WORD)!!.asked)
        session.learningEnabled = false
        type(WORD)
        session.pick(WORD, session.learnTypedPick())
        assertEquals(asked, words.get(WORD)!!.asked)
        assertEquals("typing counted its uses", 5, words.get(WORD)!!.count)
    }

    @Test
    fun `a word the user deleted is not brought back by a pick (#750)`() {
        start()
        assertTrue(corrector.addUserWord(WORD, WordSource.HAND))
        assertTrue(words.remove(WORD, RemovedReason.DELETED, System.currentTimeMillis()))
        type(WORD)
        session.pick(WORD, session.learnTypedPick())
        assertTrue(words.isRemoved(WORD))
        assertEquals(null, words.get(WORD))
    }

    /** #1266: the piece of a user name is off the list while the keyboard is hidden, and comes back as it was. */
    @Test
    fun `a word taken back when the keyboard hid is given back with its count, source and times`() {
        start()
        corrector.personal!!.learnWord(null, WORD)
        assertTrue(corrector.addUserWord(WORD, WordSource.PICKED, inUse = true))
        learner.wordAdded(corrector, WORD)
        val before = words.get(WORD)!!
        assertEquals(WordSource.PICKED to 2, before.source to before.count)
        Thread.sleep(CLOCK_STEP_MS)
        learner.finish("вот $WORD.com", stays = true)
        assertEquals(null, words.get(WORD))
        learner.finish("вот $WORD")
        assertEquals(before, words.get(WORD))
        assertTrue(corrector.isOwnWord(WORD))
    }

    /** The language of the word was dropped for another one before the field ended (a phone with little memory). */
    @Test
    fun `a word taken back is given back to its list when its language is not loaded`() {
        start()
        var loaded = true
        val one = FinalEditLearner { repository.get("ru")?.takeIf { loaded } }.also { it.givenBackElsewhere = repository::giveBack }
        assertTrue(corrector.addUserWord(WORD, WordSource.PICKED))
        one.wordAdded(corrector, WORD)
        val before = words.get(WORD)!!
        one.finish("вот $WORD.com", stays = true)
        assertEquals(null, words.get(WORD))
        loaded = false
        one.finish("вот $WORD")
        assertEquals(before, words.get(WORD))
    }

    /** The word itself is edited into a piece, so it is not in the text of the hidden keyboard. */
    @Test
    fun `a word an undo added and a half edit took back is given back`() {
        start()
        commit(WORD, FIXED, corrected = true)
        assertTrue(corrector.addUserWord(WORD, WordSource.UNDO))
        learner.wordAdded(corrector, WORD)
        learner.onUndone(WORD, learned = WORD)
        val before = words.get(WORD)!!
        learner.finish("вот ${WORD.dropLast(1)}_", stays = true)
        assertEquals(null, words.get(WORD))
        learner.finish("вот $WORD")
        assertEquals(before, words.get(WORD))
    }

    /** Typed again before the field ends, in a third message with it: it is the word picked before, not one learned by use. */
    @Test
    fun `a word taken back and typed again keeps its source and time`() {
        start()
        repeat(2) { corrector.personal!!.learnWord(null, WORD) }
        assertTrue(corrector.addUserWord(WORD, WordSource.PICKED))
        learner.wordAdded(corrector, WORD)
        val before = words.get(WORD)!!
        learner.finish("вот $WORD.com", stays = true)
        commit(WORD)
        learner.finish("вот $WORD тут")
        val after = words.get(WORD)!!
        assertEquals(before.source to before.asked, after.source to after.asked)
        assertEquals("the new use is counted", before.count + 1, after.count)
    }

    @Test
    fun `a word removed by hand while it was taken back is not given back`() {
        start()
        assertTrue(corrector.addUserWord(WORD, WordSource.PICKED))
        learner.wordAdded(corrector, WORD)
        learner.finish("вот $WORD.com", stays = true)
        assertTrue(words.removeName(WORD, System.currentTimeMillis()))
        learner.finish("вот $WORD")
        assertEquals(null, words.get(WORD))
        assertTrue(!corrector.isOwnWord(WORD))
    }

    private companion object {
        const val WORD = "клавиаткрв"
        const val FIXED = "клавиатура"
        const val OTHER = "клавиаткрф"
        const val CLOCK_STEP_MS = 5L
        const val LOAD_TIMEOUT_MS = 60_000L
        const val LOAD_POLL_MS = 20L
    }
}