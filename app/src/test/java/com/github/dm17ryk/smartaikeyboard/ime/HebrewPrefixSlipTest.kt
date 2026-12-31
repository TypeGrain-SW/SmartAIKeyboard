package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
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
        val session = AutocorrectSession(editor) { corrector(page) }
        val committed = ArrayList<CommittedWord>()

        init {
            session.script = scriptOf(page)
            session.onCommitted = { committed += it }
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

        fun backspace() = apply { session.onBackspace { editor.deleteBefore(1) } }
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
}