package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.ScriptNormalizer
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A wrong key for the Hebrew prefix before an English word, "נ-update" for "ה-update" (#1168). */
class HebrewPrefixSlipTest {

    private class Editor : TextTarget {
        val text = StringBuilder()
        private var composingStart = -1
        override fun setComposing(text: CharSequence) {
            clear()
            composingStart = if (text.isEmpty()) -1 else this.text.length
            this.text.append(text)
        }
        override fun commit(text: CharSequence) { clear(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.takeLast(count)
        override fun textAfter(count: Int): CharSequence = ""
        private fun clear() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
    }

    private val correctors = HashMap<String, Corrector>()
    private fun corrector(lang: String) = correctors.getOrPut(lang) { TestData.corrector(lang) }
    private fun scriptOf(lang: String) = ScriptNormalizer.mainScript(TestData.letterRows(lang).flatten())

    private inner class Keyboard {
        var page = "he"
        val editor = Editor()
        /** The English dictionary is still loading. */
        var loading = false
        val session = AutocorrectSession(editor) { if (loading && page == "en") null else corrector(page) }
        val committed = ArrayList<CommittedWord>()
        private var now = 10_000L

        init {
            session.script = scriptOf(page)
            session.onCommitted = { committed += it }
            session.clock = { now }
        }

        fun switchTo(lang: String) = apply {
            session.languageSwitched(page, lang, ::corrector)
            page = lang
            session.script = scriptOf(lang)
        }

        /** [text], each letter hit in the middle of its key, the first of it at [touch]. */
        fun type(text: String, touch: Touch? = Touch(0f, 0f)) = apply {
            text.forEachIndexed { i, c ->
                if (c == ' ') session.onSpace()
                else if (c.isLetter() || c == '-') session.onLetter(c.toString(), if (i == 0) touch else Touch(0f, 0f))
                else session.onSeparator(c.toString())
            }
        }

        /** Backspace [after] ms, by default long enough for the user to have seen what went in. */
        fun backspace(after: Long = 1000L) = apply {
            now += after
            session.onBackspace { editor.deleteBefore(1) }
        }
        fun loaded(): Int? {
            loading = false
            return session.onCorrectorReady()
        }

        override fun toString() = editor.text.toString()
    }

    /** "[before]" on the Hebrew page, [prefix] hit at [touch], a hyphen, and [word] on the English page. */
    private fun typed(prefix: String, touch: Touch?, word: String = "update ", before: String = "זה "): Keyboard =
        Keyboard().type(before).type("$prefix-", touch).switchTo("en").type(word)

    private val towardsHe = Touch(-0.4f, 0f)
    private val towardsMem = Touch(0.4f, 0f)

    @Test
    fun `the prefix clearly nearest to the touch goes in`() {
        assertEquals("זה ה-update ", typed("נ", towardsHe).toString())
        assertEquals("זה מ-update ", typed("נ", towardsMem).toString())
        // Only one prefix is near these keys, wherever they are hit.
        assertEquals("זה ל-update ", typed("ך", Touch(0f, 0f)).toString())
        assertEquals("זה ב-update ", typed("ס", Touch(0f, 0f)).toString())
        // Also before a mark.
        assertEquals("זה ה-update,", typed("נ", towardsHe, "update,").toString())
    }

    @Test
    fun `the English word behind it is corrected as before`() {
        assertEquals("זה ה-because ", typed("נ", towardsHe, "becuase ").toString())
    }

    @Test
    fun `one Backspace puts back what was typed, and it stays`() {
        val k = typed("נ", towardsHe).backspace()
        assertEquals("זה נ-update", k.toString())
        assertEquals("זה נ-update ", k.type(" ").toString())
        assertEquals("זה נ-becuase", typed("נ", towardsHe, "becuase ").backspace().toString())
    }

    @Test
    fun `two prefixes about equally near are only offered`() {
        val k = typed("נ", Touch(0f, 0f))
        assertEquals("זה נ-update ", k.toString())
        val offered = k.session.recheckOffered!!
        assertEquals("נ-update", offered.first)
        assertTrue(offered.second, offered.second in listOf("ה-update", "מ-update"))
        val entries = k.committed.size
        assertTrue(k.session.takeRecheckOffer())
        assertEquals("זה ${offered.second} ", k.toString())
        // Nothing with a prefix is learned as a word.
        assertEquals(entries, k.committed.size)
        assertFalse(k.committed.any { "update" in it.committed && '-' in it.committed })
    }

    @Test
    fun `without a touch, or with autocorrect off, it is only offered`() {
        assertEquals("זה נ-update ", typed("נ", null).toString())
        val off = Keyboard().apply { session.autoCorrectEnabled = false }.type("זה ").type("נ-", towardsHe).switchTo("en").type("update ")
        assertEquals("זה נ-update ", off.toString())
        assertEquals("נ-update" to "ה-update", off.session.recheckOffered)
    }

    @Test
    fun `a letter picked with the lens stays`() {
        val k = typed("נ", Touch(-0.4f, 0f, picked = true))
        assertEquals("זה נ-update ", k.toString())
        assertNull(k.session.recheckOffered)
    }

    @Test
    fun `a valid prefix stays wherever it is hit`() {
        for (prefix in "והבכלמש") for (touch in listOf(Touch(0f, 0f), towardsHe, towardsMem, Touch(0f, 0.4f), Touch(0f, -0.4f))) {
            val k = typed(prefix.toString(), touch)
            assertEquals("זה $prefix-update ", k.toString())
            assertNull("$prefix $touch", k.session.recheckOffered)
        }
    }

    @Test
    fun `a letter that marks an item of a list stays`() {
        for (letter in "אבגדהוזחטינ") for (before in listOf("", "זה: ", "זה. ")) for (touch in listOf(Touch(0f, 0f), towardsHe, towardsMem)) {
            val k = typed(letter.toString(), touch, before = before)
            assertEquals("$before$letter-update ", k.toString())
            assertNull("$before$letter", k.session.recheckOffered)
        }
        // Inside a line too: such a letter is at most offered.
        for (letter in "אגדזחטי") for (touch in listOf(Touch(0f, 0f), towardsHe, towardsMem)) {
            assertEquals("זה $letter-update ", typed(letter.toString(), touch).toString())
        }
    }

    @Test
    fun `a prefix the user went back to stays`() {
        // The word and the hyphen deleted and typed again: the letter before them was seen and left.
        val k = typed("נ", towardsHe, "up")
        repeat(3) { k.backspace() }
        assertEquals("זה נ", k.toString())
        assertEquals("זה נ-update ", k.type("-update ").toString())
    }

    /** The keyboard with the learner of the English words behind it, as the service sets it up. */
    private inner class Learning(word: String, touch: Touch = towardsHe, loading: Boolean = false) {
        val model = PersonalModel("en").also { corrector("en").personal = it }
        val k = Keyboard()
        val learner = FinalEditLearner { k.session.corrector() }.also { l ->
            l.language = { k.page }
            l.loading = { k.loading && it == "en" }
        }
        val undone = ArrayList<String>()

        init {
            k.session.onCommitted = { learner.onCommitted(it) }
            k.session.onUndone = { restored, learned, after -> undone += restored; learner.onUndone(restored, learned, after) }
            k.session.rejectedHere = learner::rejectedHere
            k.session.onTakenBack = learner::takenBack
            k.loading = loading
            k.type("זה ").type("נ-", touch).switchTo("en").type(word)
        }

        fun touched(letter: Char): Boolean = model.entries().any { it.tag == PersonalModel.TOUCH && it.key == letter.toString() }
    }

    @Test
    fun `a prefix taken back teaches nothing about the English word`() {
        val l = Learning("update ")
        assertEquals("זה נ-update ", l.k.backspace().type(" ").toString())
        assertEquals("the word was not corrected", emptyList<String>(), l.undone)
        assertEquals(0.0, l.model.boldness, 0.0)
        assertEquals(0.0, l.model.keptOverCorrectionCount("update"), 0.0)
        l.learner.finish(l.k.toString())
        assertEquals(0.0, l.model.boldness, 0.0)
        assertEquals("used once", 1.0, l.model.wordCount("update"), 0.0)
        for (letter in "update") assertTrue("$letter: its touch is learned", l.touched(letter))
    }

    @Test
    fun `a prefix and a corrected word taken back together count for the word`() {
        val l = Learning("becuase ")
        assertEquals("זה ה-because ", l.k.toString())
        assertEquals("זה נ-becuase ", l.k.backspace().type(" ").toString())
        assertEquals(listOf("becuase"), l.undone)
        assertTrue("${l.model.boldness}", l.model.boldness < 0.0)
        assertEquals(1.0, l.model.keptOverCorrectionCount("becuase"), 0.0)
        assertTrue(l.learner.rejectedHere("becuase", "because"))
    }

    @Test
    fun `a prefix taken back stays in this field`() {
        for (word in listOf("update ", "becuase ")) {
            val l = Learning(word)
            val k = l.k.backspace().type(" ")
            fun again() = k.switchTo("he").type("זה ").type("נ-", towardsHe).switchTo("en").type(word)
            assertEquals("זה נ-${word}זה נ-$word", again().toString())
            assertNull(k.session.recheckOffered)
            // Another word is another prefix, and so is another field.
            k.switchTo("he").type("זה ").type("נ-", towardsHe).switchTo("en").type("file ")
            assertTrue(k.toString(), k.toString().endsWith("זה ה-file "))
            k.session.fieldStarted()
            assertTrue(k.toString(), again().toString().contains("זה ה-file זה ה-"))
        }
    }

    @Test
    fun `a Backspace too soon to have seen the prefix leaves it`() {
        for (after in listOf(300L, AutocorrectSession.UNSEEN_MS - 1)) {
            val soon = typed("נ", towardsHe).backspace(after).toString()
            assertTrue(soon, soon.startsWith("זה ה-updat"))
            // The word's own correction is taken back at once, as always.
            assertEquals("זה ה-becuase", typed("נ", towardsHe, "becuase ").backspace(after).toString())
        }
        assertEquals("זה נ-update", typed("נ", towardsHe).backspace(AutocorrectSession.UNSEEN_MS).toString())
    }

    @Test
    fun `the prefix goes in before a word picked on the strip`() {
        val k = typed("נ", towardsHe, "upd")
        k.session.pick("update")
        assertEquals("זה ה-update ", k.toString())
        assertEquals("the pick is journaled alone", "update", k.committed.last().committed)
        assertEquals("זה נ-update", k.backspace().toString())
        // About equally near: offered, as before a word that Space ended.
        val offered = typed("נ", Touch(0f, 0f), "upd")
        offered.session.pick("update")
        assertEquals("זה נ-update ", offered.toString())
        assertEquals("נ-update", offered.session.recheckOffered?.first)
        // Text that is no single English word goes in whole, and the prefix stays.
        val phrase = typed("נ", towardsHe, "upd")
        phrase.session.pick("update it")
        assertEquals("זה נ-update it ", phrase.toString())
    }

    @Test
    fun `while the dictionary loads the prefix waits, and one Backspace takes back all that changed`() {
        val l = Learning("becuase ", loading = true)
        assertEquals("זה נ-becuase ", l.k.toString())
        assertEquals("the text changed, not its length", 0, l.k.loaded())
        assertEquals("זה ה-because ", l.k.toString())
        assertEquals("ה-because " to "נ-becuase", l.k.session.correctionToTakeBack)
        assertEquals("זה נ-becuase ", l.k.backspace().type(" ").toString())
        assertEquals(listOf("becuase"), l.undone)
        assertEquals(1.0, l.model.keptOverCorrectionCount("becuase"), 0.0)
        // Neither was seen yet: only the space goes.
        val soon = Learning("becuase ", loading = true).k.apply { loaded() }.backspace(300L)
        assertEquals("זה ה-because", soon.toString())
    }

    @Test
    fun `a word the late check leaves gets its prefix, and an undo teaches nothing`() {
        val l = Learning("update ", loading = true)
        assertEquals(0, l.k.loaded())
        assertEquals("זה ה-update ", l.k.toString())
        assertEquals("זה נ-update ", l.k.backspace().type(" ").toString())
        assertEquals(emptyList<String>(), l.undone)
        assertEquals(0.0, l.model.boldness, 0.0)
        l.learner.finish(l.k.toString())
        for (letter in "update") assertTrue("$letter: its touch is learned", l.touched(letter))
        // Before a mark too, and it stays.
        assertEquals("זה ה-update,", Learning("update,", loading = true).k.apply { loaded() }.toString())
    }

    @Test
    fun `a prefix only offered is offered for the word as the late check left it`() {
        val k = Learning("becuase ", touch = Touch(0f, 0f), loading = true).k
        assertNull(k.session.recheckOffered)
        k.loaded()
        assertEquals("זה נ-because ", k.toString())
        val offered = k.session.recheckOffered!!
        assertEquals("נ-because", offered.first)
        assertTrue(k.session.takeRecheckOffer())
        assertEquals("זה ${offered.second} ", k.toString())
    }

    @Test
    fun `text changed before the dictionary came keeps its prefix`() {
        assertEquals("the space deleted", "זה נ-update", Learning("update ", loading = true).k.backspace().apply { loaded() }.toString())
        assertEquals("typed on", "זה נ-update now ", Learning("update now ", loading = true).k.apply { loaded() }.toString())
        val moved = Learning("update ", loading = true).k
        moved.session.onCursorMoved()
        moved.loaded()
        assertEquals("the cursor moved", "זה נ-update ", moved.toString())
    }

    @Test
    fun `a prefix taken back stays before the same word typed in another way`() {
        for ((first, then, shown) in listOf(
            Triple("update ", "updste ", "update "), Triple("becuase ", "because ", "because "), Triple("update ", "Update ", "Update "),
        )) {
            val k = Learning(first).k.backspace().type(" ")
            k.switchTo("he").type("זה ").type("נ-", towardsHe).switchTo("en").type(then)
            assertTrue("$first then $then: $k", k.toString().endsWith("זה נ-$shown"))
        }
    }

    @Test
    fun `Backspace after an emoji takes back the prefix, the word's correction and the emoji`() {
        fun ended(word: String, loading: Boolean = false) = Learning(word, loading = loading).k.apply { session.onEmoji("😀") }
        assertEquals("זה ה-because😀", ended("becuase").toString())
        assertEquals("זה נ-becuase", ended("becuase").backspace().toString())
        assertEquals("the word's own correction, at once", "זה ה-becuase", ended("becuase").backspace(300L).toString())
        assertEquals("זה נ-update", ended("update").backspace().toString())
        // The late check leaves a word before an emoji as typed; its prefix still goes in.
        val late = ended("update", loading = true).apply { loaded() }
        assertEquals("זה ה-update😀", late.toString())
        assertEquals("זה נ-update", late.backspace().toString())
    }

    @Test
    fun `a word with an apostrophe gets its prefix once it is whole`() {
        val k = typed("נ", towardsHe, "don't")
        assertEquals("not in the middle of the word", "זה נ-don't", k.toString())
        assertEquals("זה ה-don't ", k.type(" ").toString())
        assertEquals("זה נ-don't", k.backspace().toString())
        // Offered as before any other word.
        assertEquals("נ-don't", typed("נ", Touch(0f, 0f), "don't ").session.recheckOffered?.first)
        // The correction of its first part is taken back with the prefix, and counts for the word.
        val l = Learning("cna't ")
        assertEquals("זה ה-can't ", l.k.toString())
        assertEquals("זה נ-cna't ", l.k.backspace().type(" ").toString())
        assertEquals(listOf("cna't"), l.undone)
        // While the dictionary loads too, and with nothing after the apostrophe.
        assertEquals("זה ה-don't ", Learning("don't ", loading = true).k.apply { loaded() }.toString())
        assertEquals("זה ה-users' ", typed("נ", towardsHe, "users' ").toString())
    }

    @Test
    fun `a prefix deleted and typed again by hand stays`() {
        val k = typed("נ", towardsHe).backspace(300L)
        assertEquals("זה ה-update", k.toString())
        repeat("ה-update".length) { k.backspace() }
        assertEquals("זה ", k.toString())
        k.switchTo("he").type("נ-", towardsHe).switchTo("en").type("update ")
        assertEquals("זה נ-update ", k.toString())
        // The same slip at another place is a slip again.
        val twice = typed("נ", towardsHe).switchTo("he").type("זה ").type("נ-", towardsHe).switchTo("en").type("update ")
        assertEquals("זה ה-update זה ה-update ", twice.toString())
    }

    @Test
    fun `the prefix goes in before a word corrected into two (#1191)`() {
        val k = typed("נ", towardsHe, "alot ")
        assertEquals("זה ה-a lot ", k.toString())
        assertEquals("זה נ-alot", k.backspace().toString())
        assertEquals("taken back, it stays", "זה נ-alot ", k.type(" ").toString())
        assertEquals("זה ה-a lot,", typed("נ", towardsHe, "alot,").toString())
        assertEquals("זה ה-a lot ", Learning("alot ", loading = true).k.apply { loaded() }.toString())
        // About equally near: offered with both words.
        assertEquals("נ-a lot", typed("נ", Touch(0f, 0f), "alot ").session.recheckOffered?.first)
    }

    @Test
    fun `a slip left without its word does not reach another line (#1191)`() {
        val k = typed("נ", towardsHe, "u").backspace()
        assertEquals("זה נ-", k.toString())
        assertTrue("a move must be told", k.session.hasPendingEdit)
        k.editor.text.append("\nשלום נ-")
        k.session.onCursorMoved()
        assertEquals("זה נ-\nשלום נ-update ", k.type("update ").toString())
        // With no move the slip still counts.
        assertEquals("זה ה-update ", typed("נ", towardsHe, "u").backspace().type("update ").toString())
    }

    @Test
    fun `of several words typed while the dictionary loads, the toolbar takes back the last with its prefix`() {
        // The Hebrew letter ends the wait of the words before it: the late check never changes them with this one.
        val k = Learning("becuase ", loading = true).k.switchTo("he").type("זה ").type("נ-", towardsHe).switchTo("en").type("becuase ")
        k.loaded()
        assertEquals("זה נ-becuase זה ה-because ", k.toString())
        assertEquals("ה-because " to "נ-becuase", k.session.correctionToTakeBack)
        val same = Learning("becuase now teh ", loading = true).k.apply { loaded() }
        assertTrue(same.toString(), same.toString().startsWith("זה נ-because now "))
        assertTrue("${same.session.correctionToTakeBack}", same.session.correctionToTakeBack!!.first.startsWith("because now "))
    }
}
