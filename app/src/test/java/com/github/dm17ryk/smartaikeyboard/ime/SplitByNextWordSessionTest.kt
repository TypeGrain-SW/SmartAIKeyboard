package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A dictionary word that should have been two ("атак" for "а так") is split once the next word is
 * finished and shows it (#190), next to the merge of accidental spaces: Backspace puts back what
 * was typed, the debug log says why, and the learner's journal holds the two words as one entry.
 */
class SplitByNextWordSessionTest {

    /** Editor with the cursor at the end of its text and nothing after it, like InputConnection. */
    private class Editor : TextTarget {
        private val text = StringBuilder()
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
        override fun composeBefore(count: Int, text: CharSequence) {
            composingStart = maxOf(0, this.text.length - count)
            setComposing(text)
        }
        private fun clear() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }

    private val ru = TestData.corrector("ru")
    private val editor = Editor()
    private val session = AutocorrectSession(editor) { ru }
    private val events = ArrayList<Pair<String, Map<String, Any?>>>()
    private val journal = ArrayList<CommittedWord>()

    init {
        session.trace = { event, fields -> events += event to fields.toMap() }
        // As FinalEditLearner keeps its journal: an entry takes the place of the last [replaces] ones.
        session.onCommitted = { w -> repeat(minOf(w.replaces, journal.size)) { journal.removeAt(journal.lastIndex) }; journal += w }
    }

    private fun type(text: String) {
        for (ch in text) when {
            ch == ' ' -> session.onSpace()
            ch.isLetter() -> session.onLetter(ch.toString())
            else -> session.onSeparator(ch.toString())
        }
    }

    private fun backspace() = session.onBackspace { editor.deleteBefore(1) }

    @Test
    fun `a known word is split once the next word shows it, and Backspace puts it back (#190)`() {
        type("ну, такты думаешь ")
        assertEquals("ну, так ты думаешь ", editor.toString())
        backspace()
        assertEquals("ну, такты думаешь", editor.toString())
    }

    @Test
    fun `a split at a period is made too, and the next word stays as it is`() {
        type("такты думаешь.")
        assertEquals("так ты думаешь.", editor.toString())
    }

    @Test
    fun `the split is logged with its lead and the learner journals both words as one entry`() {
        type("такты думаешь ")
        assertEquals("так ты думаешь ", editor.toString())
        val split = events.single { it.first == "split_back" }.second
        assertEquals("такты", split["typed"])
        assertEquals("так ты", split["split"])
        assertEquals("думаешь", split["next"])
        assertEquals(true, split["made"])
        assertNull(split["why"])
        assertTrue((split["lead"] as Double) > 0)
        assertEquals(listOf("такты думаешь" to "так ты думаешь"), journal.map { it.typed to it.committed })
        assertTrue(journal.single().corrected)
        assertEquals(1, journal.single().replaces)
        // The split's event names the journal entry's word number.
        assertEquals(split["n"], journal.single().id)
    }

    @Test
    fun `a split that leads but not by the margin is logged as kept, with why`() {
        // Dmitry's recording (#190): "атак" right after a comma, so with no word before to read it by.
        type("ещё раз, атак вообще ")
        assertEquals("ещё раз, атак вообще ", editor.toString())
        val near = events.single { it.first == "split_back" && it.second["typed"] == "атак" }.second
        assertEquals("а так", near["split"])
        assertEquals(false, near["made"])
        assertEquals("margin", near["why"])
        assertNull(near["n"])
    }

    @Test
    fun `words meant as one stay as typed`() {
        for (text in listOf("итак, начнём ", "потом пойдём ", "зато быстро ", "атак было много ", "итак понятно ")) {
            val editor = Editor()
            val s = AutocorrectSession(editor) { ru }
            for (ch in text) when {
                ch == ' ' -> s.onSpace()
                ch.isLetter() -> s.onLetter(ch.toString())
                else -> s.onSeparator(ch.toString())
            }
            assertEquals(text, editor.toString())
        }
    }

    @Test
    fun `a split the user undid in this field is not made again`() {
        session.rejectedHere = { typed, corrected -> typed == "такты думаешь" && corrected == "так ты думаешь" }
        type("такты думаешь ")
        assertEquals("такты думаешь ", editor.toString())
        assertEquals("rejected", events.single { it.first == "split_back" }.second["why"])
    }

    @Test
    fun `nothing is split with autocorrect off, nor after a word that was not followed by one space`() {
        session.autoCorrectEnabled = false
        type("такты думаешь ")
        assertEquals("такты думаешь ", editor.toString())
        session.autoCorrectEnabled = true
        type("такты, думаешь ")
        assertEquals("такты думаешь такты, думаешь ", editor.toString())
        assertNull(events.firstOrNull { it.first == "split_back" && it.second["made"] == true })
    }

    @Test
    fun `the next word going on as a hyphenated word or an identifier splits nothing`() {
        type("такты думаешь-то ")
        assertEquals("такты думаешь-то ", editor.toString())
    }

    /** Glued to an identifier, a word is never split at once either; alone it is, and its other fixes stay (#986). */
    @Test
    fun `a word of an identifier is not split on Space, nor on the strip`() {
        val en = TestData.corrector("en")
        for ((c, text, then) in listOf(
            Triple(ru, "user_воттак ", "user_воттак "), Triple(ru, "photos/воттак ", "photos/воттак "), Triple(ru, "@воттак ", "@воттак "),
            Triple(en, "user_aboutyou ", "user_aboutyou "), Triple(en, "photos/aboutyou ", "photos/aboutyou "),
            Triple(ru, "воттак ", "вот так "), Triple(en, "aboutyou ", "about you "), Triple(en, "user_teh ", "user_the "),
        )) for (late in listOf(false, true)) {
            var current: Corrector? = if (late) null else c
            val editor = Editor()
            val s = AutocorrectSession(editor) { current }
            val journaled = ArrayList<CommittedWord>()
            s.onCommitted = { journaled += it }
            for (ch in text) when {
                ch == ' ' -> {
                    val typed = s.currentWord
                    val put = then.trimEnd().substring(text.length - 1 - typed.length)
                    if (!late) assertEquals("$text on the strip", put, s.correctionOnSpace(c.correct(typed, s.contextWord())) ?: typed)
                    s.onSpace()
                }
                ch.isLetter() -> s.onLetter(ch.toString())
                else -> s.onSeparator(ch.toString())
            }
            if (late) {
                current = c
                s.onCorrectorReady()
            }
            assertEquals("late $late", then, editor.toString())
            // Kept three times it would be learned as a word, and then never split alone either. A mention is
            // not checked at all, so nothing tells that it would be split (as before).
            val kept = !then.startsWith("@") && ("воттак" in then || "aboutyou" in then)
            assertEquals("$text teaches no word, late $late", kept, journaled.last().shortForm)
        }
    }

    @Test
    fun `a word that ends an identifier is not split by the word after it`() {
        for (text in listOf("user_такты думаешь ", "photos/такты думаешь ", "a\\такты думаешь ")) {
            val editor = Editor()
            val s = AutocorrectSession(editor) { ru }
            for (ch in text) when {
                ch == ' ' -> s.onSpace()
                ch.isLetter() -> s.onLetter(ch.toString())
                else -> s.onSeparator(ch.toString())
            }
            assertEquals(text, editor.toString())
        }
    }

    @Test
    fun `splits one after another keep every word in the journal, and Backspace takes back the last`() {
        val en = TestData.corrector("en")
        val editor = Editor()
        val s = AutocorrectSession(editor) { en }
        val journal = ArrayList<CommittedWord>()
        s.onCommitted = { w -> repeat(minOf(w.replaces, journal.size)) { journal.removeAt(journal.lastIndex) }; journal += w }
        for (ch in "itis howwe do ") if (ch == ' ') s.onSpace() else s.onLetter(ch.toString())
        assertEquals("it is how we do ", editor.toString())
        // Every word typed and every word put in, in order: the learner learns each word and pair.
        assertEquals("itis howwe do", journal.joinToString(" ") { it.typed })
        assertEquals("it is how we do", journal.joinToString(" ") { it.committed })
        s.onBackspace { editor.deleteBefore(1) }
        assertEquals("it is howwe do", editor.toString())
    }

    /** Types [text] with the corrector of [lang], and gives what the editor then holds. */
    private fun typed(lang: String, text: String, set: (AutocorrectSession, Editor) -> Unit = { _, _ -> }): String {
        val c = TestData.corrector(lang)
        val editor = Editor()
        val s = AutocorrectSession(editor) { c }
        for (ch in text) if (ch == ' ') s.onSpace() else s.onLetter(ch.toString())
        set(s, editor)
        return editor.toString()
    }

    @Test
    fun `glued words no list has are split once the next word shows it, and Backspace puts them back (#414)`() {
        for ((lang, glued, meant) in listOf(
            Triple("he", "אפגוש אותךבשש וחצי ", "אפגוש אותך בשש וחצי "), Triple("ru", "многое значатв политических ", "многое значат в политических "),
        )) {
            assertEquals("before the next word", glued.substringBeforeLast(' ').substringBeforeLast(' ') + " ", typed(lang, glued.substringBeforeLast(' ').substringBeforeLast(' ') + " "))
            assertEquals(meant, typed(lang, glued))
            assertEquals(glued.trimEnd(), typed(lang, glued) { s, e -> s.onBackspace { e.deleteBefore(1) } })
        }
    }

    @Test
    fun `a right word no list has stays whole whatever follows it (#414)`() {
        for ((lang, text) in listOf("en" to "over the smartwatchband is ", "ru" to "мне кому незадолго до ", "he" to "מעט יירד גשם ", "he" to "שאלתי מיזה הוא ")) {
            assertEquals(text, typed(lang, text))
        }
    }

    @Test
    fun `a word typed with a capital inside a sentence is never split by the next word (#414)`() {
        for (text in listOf("Шевроле Сильверадо конца ", "Шевроле Сильверадо белого ", "многое Значатв политических ")) {
            assertEquals(text, typed("ru", text))
        }
    }

    @Test
    fun `a split refused on Space whatever its lead is not made by the next word (#414)`() {
        for (text in listOf("шевроле сильверадо конца ", "шевроле сильверадо белого ")) assertEquals(text, typed("ru", text))
    }

    @Test
    fun `a Hebrew word typed right behind a prefix is never split by the next word (#414)`() {
        for (text in listOf("יש לישנים מאוחר ", "יש לישנים בבית ", "גם לישנים רבות ", "אני מאשראי מייל ")) assertEquals(text, typed("he", text))
    }

    @Test
    fun `a listed word typed in capitals is still split (#414)`() {
        type("НУ, ТАКТЫ ДУМАЕШЬ ")
        assertEquals("НУ, ТАК ТЫ ДУМАЕШЬ ", editor.toString())
    }

    @Test
    fun `a capital the keyboard put in is no name, one the user typed is (#414)`() {
        fun inside(auto: Boolean): String {
            val editor = Editor()
            val s = AutocorrectSession(editor) { ru }
            for (word in listOf("ну", "Такты", "думаешь")) {
                word.forEachIndexed { i, ch -> s.onLetter(ch.toString(), autoCapital = auto && i == 0 && ch.isUpperCase()) }
                s.onSpace()
            }
            return editor.toString()
        }
        assertEquals("ну Так ты думаешь ", inside(auto = true))
        assertEquals("ну Такты думаешь ", inside(auto = false))
    }
    @Test
    fun `a split taken back is not made again, in this field or the next (#414)`() {
        val c = TestData.corrector("ru").also { it.personal = PersonalModel("ru") }
        val learner = FinalEditLearner { c }
        val editor = Editor()
        val s = AutocorrectSession(editor) { c }
        s.onCommitted = { learner.onCommitted(it) }
        s.onUndone = { restored, word, after -> learner.onUndone(restored, word, after) }
        s.rejectedHere = learner::rejectedHere
        s.onTakenBack = learner::takenBack
        fun type(text: String) { for (ch in text) if (ch == ' ') s.onSpace() else s.onLetter(ch.toString()) }
        type("многое значатв политических ")
        assertEquals("многое значат в политических ", editor.toString())
        s.onBackspace { editor.deleteBefore(1) }
        type(" многое значатв этих ")
        assertEquals("the same field, another next word", "многое значатв политических многое значатв этих ", editor.toString())
        learner.finish(editor.toString())
        editor.deleteBefore(editor.toString().length)
        learner.newField()
        s.reset()
        s.fieldStarted()
        type("многое значатв этих ")
        assertEquals("the next field", "многое значатв этих ", editor.toString())
    }
}
