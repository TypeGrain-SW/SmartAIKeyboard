package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.TouchPlace
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors

/**
 * The letters of a user name, an address or a site are no words (#1229): each road that learns something leaves them
 * alone ([CodeToken]). Every word and name here is made up.
 */
class CodeTokenLearningTest {

    /** A language: its [corrector], a made-up [word] and a word of its dictionary. */
    private class Lang(val code: String, val word: String, val known: String) {
        val corrector: Corrector = TestData.corrector(code).also { it.personal = PersonalModel(code) }
        val model get() = corrector.personal!!
        val capitals = LearnedCapitals()
        val stayed = ArrayList<String>()
        val learner = FinalEditLearner { corrector }.also { l ->
            l.capitals = { lang -> capitals.takeIf { lang == code } }
        }

        /** The names [word] is a piece of: each shape of the issue. */
        val tokens = listOf("ab12$word", "${word}7", "7$word.qrnt", "$word-7", "$word@qrnt", "qrnt@$word", "@$word", "${word}_qrnt", "qrnt_$word", "$word.qrnt", "qrnt.$word")

        fun send(text: String) {
            FinalEditLearner.tokens(text).forEach { commit(it) }
            learner.finish(text)
        }

        fun commit(typed: String, committed: String = typed, corrected: Boolean = false, picked: Boolean = false) =
            learner.onCommitted(CommittedWord(typed, committed, corrected, touches = null, picked = picked))
    }

    private val languages by lazy { listOf(Lang("en", "zorbex", "hello"), Lang("ru", "куздра", "привет"), Lang("he", "זבנגו", "שלום")) }

    private val place = TouchPlace("en", "en", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), cased = true, tablet = false, sideways = false)
    private val counts = TypingCounts(File("unused"), Executors.newSingleThreadExecutor { Thread(it).apply { isDaemon = true } }) { 1L }

    private fun everyShape(test: (Lang, String) -> Unit) = languages.forEach { l -> l.tokens.forEach { test(l, it) } }

    // ------------------------------------------------------------------ the rule

    @Test
    fun `the rule tells a piece of a name from a word`() {
        fun piece(text: String, word: String) = text.indexOf(word).let { CodeToken.holds(text, it until it + word.length) }
        for (l in languages) {
            for (token in l.tokens) assertTrue(token, piece("a $token b", l.word))
            val w = l.word
            for (text in listOf(w, "$w.", "$w...", "$w..a", "7 $w", "$w 7", "$w, 7", "$w,7", "($w)", "a-$w", "$w: 7", "$w?", "a/$w", "ab12 $w", "a.b $w", "$w!\n7"))
                assertFalse(text, piece(text, w))
        }
    }

    // ------------------------------------------------------------------ the finished text

    @Test
    fun `a piece of a name is not learned as a word, however often it is sent`() = everyShape { l, token ->
        repeat(4) { l.send("$token ${l.known}") }
        assertFalse(token, l.corrector.isKnown(l.word))
        assertEquals(token, 0.0, l.model.wordCount(l.word), 0.0)
        assertEquals(token, 0.0, l.model.wordCount("qrnt"), 0.0)
    }

    @Test
    fun `the same word alone is learned, also beside a number`() {
        for (l in languages) {
            repeat(3) { l.send("${l.word}, 7 ${l.known}.") }
            assertTrue(l.corrector.isKnown(l.word))
        }
    }

    @Test
    fun `no pair is learned with a piece of a name, before it or after it`() = everyShape { l, token ->
        l.send("${l.known} $token ${l.known}")
        for (piece in FinalEditLearner.tokens(token)) {
            assertEquals(token, 0.0, l.model.pairCount(l.known, piece), 0.0)
            assertEquals(token, 0.0, l.model.pairCount(piece, l.known), 0.0)
        }
        assertTrue("the words around it count", l.model.pairCount(BigramModel.START, l.known) > 0)
    }

    @Test
    fun `no phrase is learned with a piece of a name`() = everyShape { l, token ->
        l.send("${l.known} $token")
        l.send("$token ${l.known}")
        assertTrue(token, l.model.learnedPhrases().complete(emptyList(), l.known.take(3)) == null)
        for (piece in FinalEditLearner.tokens(token)) {
            assertEquals(token, 0.0, l.model.phraseCount("${l.known} $piece"), 0.0)
            assertEquals(token, 0.0, l.model.phraseCount("$piece ${l.known}"), 0.0)
        }
    }

    @Test
    fun `a name's capital is not learned from a piece, nor its small letters, nor the piece as the word before it`() {
        for (l in languages.take(2)) { // Hebrew has no capitals
            val name = l.word.replaceFirstChar(Char::uppercaseChar)
            for (token in l.tokens) {
                l.send("${l.known} ${token.replace(l.word, name)} ${l.known}")
                assertNull(token, l.capitals.row(l.word))
            }
            l.send("${l.known} $name ${l.known}")
            assertEquals(1, l.capitals.row(l.word)!!.capitalUses)
            for (token in l.tokens) l.send("${l.known} $token ${l.known}")
            assertEquals(0, l.capitals.row(l.word)!!.lowerUses)
        }
    }

    @Test
    fun `a piece of a name is not counted for My typing`() = everyShape { l, token ->
        val told = ArrayList<String>()
        l.learner.countsIn = { counts.mark(place) }
        l.learner.onWordStayed = { _, typed, _, _ -> told += typed }
        l.send("${l.known} $token")
        assertEquals(token, listOf(l.known), told)
    }

    // ------------------------------------------------------------------ changed by hand

    @Test
    fun `a piece of a name put right by hand teaches no fix and no word`() = everyShape { l, token ->
        val slip = l.word.dropLast(1)
        repeat(3) {
            FinalEditLearner.tokens(token).forEach { l.commit(if (it == l.word) slip else it) }
            l.learner.finish(token)
        }
        assertTrue(token, l.model.fixesOf(slip).isEmpty())
        assertFalse(token, l.corrector.isKnown(l.word))
        assertEquals(token, 0.0, l.model.wordCount(l.word), 0.0)
    }

    @Test
    fun `a correction in a name taken back by hand teaches no word`() = everyShape { l, token ->
        repeat(3) {
            FinalEditLearner.tokens(token).forEach { if (it == l.word) l.commit(it, it.dropLast(1), corrected = true) else l.commit(it) }
            l.learner.finish(token)
        }
        assertFalse(token, l.corrector.isKnown(l.word))
        assertEquals(token, 0.0, l.model.wordCount(l.word), 0.0)
    }

    @Test
    fun `a piece of a name is no slip of the word after it`() {
        val l = languages[0]
        l.commit("ab")
        l.commit("zorbex")
        l.commit("zorbez")
        l.learner.finish("ab12zorbex zorbez")
        assertTrue(l.model.fixesOf("zorbex").isEmpty())
    }

    // ------------------------------------------------------------------ on the spot: undo and picks

    private class Editor : TextTarget {
        val text = StringBuilder()
        var after = ""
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
        override fun textAfter(count: Int): CharSequence = after.take(count)
        override fun composeBefore(count: Int, text: CharSequence) {
            composingStart = maxOf(0, this.text.length - count)
            setComposing(text)
        }
    }

    private inner class Keys(val l: Lang, var ready: Boolean = true) {
        val editor = Editor()
        val session = AutocorrectSession(editor) { l.corrector.takeIf { ready } }.also { s ->
            s.onCommitted = { l.learner.onCommitted(it) }
            s.onUndone = { restored, learned, after -> l.learner.onUndone(restored, learned, after, s.undoneInName, s.undonePieces) }
            s.onWordAdded = l.learner::wordAdded
            s.rejectedHere = l.learner::rejectedHere
            s.onTakenBack = l.learner::takenBack
        }

        fun type(s: String) {
            for (ch in s) when {
                ch == ' ' -> session.onSpace()
                ch.isLetter() -> session.onLetter(ch.toString())
                else -> session.onSeparator(ch.toString())
            }
        }

        fun send(readable: Boolean) {
            session.reset()
            l.learner.finish(editor.text.toString().takeIf { readable })
            l.learner.newField()
            editor.text.setLength(0)
        }
    }

    /** "teh" is "the" after Space, also glued to an identifier. */
    @Test
    fun `an undo inside a name teaches no word, however often`() {
        // In the third field kept the word would join the user's, or in the second one whose text was read.
        for ((readable, fields) in listOf(false to 3, true to 2)) {
            val k = Keys(Lang("en", "zorbex", "hello"))
            repeat(fields) { field ->
                k.type("user_teh ")
                assertEquals("field $field, read: $readable", "user_the ", k.editor.text.toString())
                k.session.onBackspace { k.editor.deleteBefore(1) }
                k.type(" ")
                assertEquals("user_teh ", k.editor.text.toString())
                assertTrue("it still holds in this field", k.l.learner.rejectedHere("teh", "the"))
                k.send(readable)
            }
            assertFalse(k.l.corrector.isKnown("teh"))
            assertEquals(0.0, k.l.model.keptOverCorrectionCount("teh"), 0.0)
        }
    }
    @Test
    fun `an undo of a word alone still counts`() {
        val k = Keys(languages[1])
        k.type("клавиаткрв ")
        k.session.onBackspace { k.editor.deleteBefore(1) }
        k.type(" ")
        assertEquals(1.0, k.l.model.keptOverCorrectionCount("клавиаткрв"), 0.0)
    }

    @Test
    fun `the typed word picked inside a name is not learned`() {
        for (l in languages) for (head in listOf("7", "ab_", "ab12", "ab@", "ab.")) {
            val k = Keys(l)
            l.model.learnWord(null, l.word) // kept in an earlier message: a pick would confirm it
            k.type(head + l.word)
            assertFalse(head, k.session.learnTypedPick())
            k.session.pick(l.word)
            k.send(readable = false)
            assertFalse(head, l.corrector.isKnown(l.word))
        }
    }

    // ------------------------------------------------------------------ the rest of a name typed after

    /** "teh" typed, its correction undone and [rest] typed, in as many fields as make it the user's word. */
    private fun undoThen(rest: String, readable: Boolean): Lang {
        val l = Lang("en", "zorbex", "hello")
        val k = Keys(l)
        repeat(3) {
            if ("teh" in l.corrector.learnedWords()) return l
            k.type("teh ")
            assertEquals("the ", k.editor.text.toString())
            k.session.onBackspace { k.editor.deleteBefore(1) }
            k.type(rest)
            k.send(readable)
        }
        return l
    }

    @Test
    fun `a word an undo added is taken back when the message has it only inside a name`() {
        for (rest in listOf("7 ", "_qrnt ", "@qrnt ", ".qrnt ", "7")) {
            val l = undoThen(rest, readable = true)
            assertFalse(rest, "teh" in l.corrector.learnedWords())
        }
        for (rest in listOf(" ", ", ", ". ", " 7")) assertTrue(rest, "teh" in undoThen(rest, readable = true).corrector.learnedWords())
        // With no text to read it stays, as it always did.
        assertTrue("teh" in undoThen("7 ", readable = false).corrector.learnedWords())
    }

    /** The typed word, kept in an earlier message, picked and [rest] typed. */
    private fun pickThen(rest: String, readable: Boolean = true, space: Boolean = true, edit: (Keys) -> Unit = {}): Lang {
        val l = Lang("en", "zorbex", "hello")
        val k = Keys(l)
        if (!space) k.session.autoSpace = AutoSpace(afterPick = false)
        l.model.learnWord(null, "zorbex")
        k.type("zorbex")
        val learned = k.session.learnTypedPick()
        assertTrue(learned)
        k.session.pick("zorbex", learned)
        k.type(rest)
        edit(k)
        k.send(readable)
        return l
    }

    @Test
    fun `a picked word that the message has only inside a name is taken back`() {
        for (space in listOf(true, false)) for (rest in listOf(".com ", "@qrnt ", "_qrnt ")) {
            // With the space the pick adds, only punctuation takes it back: "_" and "@" stay apart from the word.
            if (space && rest != ".com ") continue
            assertFalse("$rest, space $space", "zorbex" in pickThen(rest, space = space).corrector.learnedWords())
        }
        assertFalse("zorbex" in pickThen("7 ", space = false).corrector.learnedWords())
        assertTrue("zorbex" in pickThen("hello ").corrector.learnedWords())
        assertTrue("no text to read", "zorbex" in pickThen(".com ", readable = false).corrector.learnedWords())
    }

    @Test
    fun `an edit earlier in the text after a pick leaves the word learned`() {
        val l = pickThen("hello ", edit = { it.editor.text.insert(0, "ab12qrnt hello ") })
        assertTrue("zorbex" in l.corrector.learnedWords())
    }

    @Test
    fun `a cursor move after an undo loses nothing`() {
        val k = Keys(Lang("en", "zorbex", "hello"))
        k.type("teh ")
        k.session.onBackspace { k.editor.deleteBefore(1) }
        k.type(" dog and then")
        k.editor.after = k.editor.text.substring(2)
        k.editor.text.setLength(2)
        k.session.onCursorMoved()
        k.l.learner.finish("teh dog and then")
        assertEquals(1.0, k.l.model.keptOverCorrectionCount("teh"), 0.0)
    }

    @Test
    fun `a word known from use that is picked counts once`() {
        var used = 0
        val l = Lang("en", "zorbex", "hello")
        l.corrector.onWordUsed = { used++ }
        val k = Keys(l)
        l.model.learnWord(null, "zorbex")
        k.type("zorbex")
        val learned = k.session.learnTypedPick()
        k.session.pick("zorbex", learned)
        k.send(readable = true)
        assertTrue("zorbex" in l.corrector.learnedWords())
        assertEquals("the pick is its use", 0, used)
    }

    @Test
    fun `another word picked inside a name teaches no fix, typed there or at the cursor`() {
        val l = Lang("en", "zorbex", "hello")
        repeat(2) {
            val k = Keys(l)
            k.type("user_wrold")
            k.session.pick("would")
            k.send(readable = false)
            l.learner.onReplaced(
                CommittedWord("zorbx", "zorbex", corrected = false, touches = null, picked = true, inName = true),
                "7-", fieldStart = true, fix = "zorbx" to "zorbex",
            )
        }
        assertTrue(l.model.fixesOf("wrold").isEmpty())
        assertTrue(l.model.fixesOf("zorbx").isEmpty())
    }

    @Test
    fun `undoing several corrections at once counts no piece of a name`() {
        for ((inName, count) in listOf(false to 1.0, true to 0.0)) {
            val l = Lang("en", "zorbex", "hello")
            l.commit("teh", "the", corrected = true)
            l.commit("wrld", "world", corrected = true)
            l.learner.onUndone("teh wrld", inName = inName)
            assertEquals("in a name: $inName", count, l.model.keptOverCorrectionCount("teh"), 0.0)
            assertEquals(1.0, l.model.keptOverCorrectionCount("wrld"), 0.0)
        }
    }

    @Test
    fun `a hyphenated word added is taken back from a site name too`() {
        val l = Lang("en", "zorbex", "hello")
        assertTrue(l.corrector.addUserWord("zorbex-qrnt", WordSource.PICKED))
        l.learner.wordAdded(l.corrector, "zorbex-qrnt")
        l.learner.finish("hello zorbex-qrnt.com")
        assertFalse("zorbex-qrnt" in l.corrector.learnedWords())
    }

    @Test
    fun `a word the user had in the other geresh spelling is not newly added`() {
        val l = languages[2]
        l.corrector.addUserWord("צ'זבנג", WordSource.TYPED)
        l.model.learnWord(null, "צ׳זבנג")
        val k = Keys(l)
        val added = ArrayList<String>()
        k.session.onWordAdded = { _, word -> added += word }
        for (ch in "צ׳זבנג") k.session.onLetter(ch.toString())
        assertTrue(k.session.learnTypedPick())
        assertEquals(emptyList<String>(), added)
    }

    @Test
    fun `a word added is taken back from the corrector built again for its language`() {
        val first = TestData.corrector("en").also { it.personal = PersonalModel("en") }
        var current = first
        val learner = FinalEditLearner { current }
        assertTrue(first.addUserWord("zorbex", WordSource.PICKED))
        learner.wordAdded(first, "zorbex")
        // Memory ran low: the language was dropped and built again, its words read from the saved list.
        current = TestData.corrector("en").also { it.personal = PersonalModel("en") }
        current.addUserWord("zorbex", WordSource.PICKED)
        learner.finish("hello zorbex.com")
        assertFalse("zorbex" in current.learnedWords())
    }

    /** #740: no part of an e-mail address is a word of the user's, however often the address is sent. */
    @Test
    fun `an e-mail address sent in three messages teaches none of its parts`() {
        val l = Lang("en", "zorbex", "hello")
        val k = Keys(l)
        repeat(3) {
            k.type("hello zorbex.qrnt+vim@blorp-wex.qunz ")
            k.send(readable = true)
        }
        for (part in listOf("zorbex", "qrnt", "vim", "blorp", "wex", "qunz")) {
            assertFalse(part, part in l.corrector.learnedWords())
            assertEquals(part, 0.0, l.model.wordCount(part), 0.0)
        }
        assertTrue("the word before it is learned as ever", l.model.wordCount("hello") > 0)
    }

    /** The word an undo added is forgotten when it is fixed by hand (master), also where the fix stands in a name. */
    @Test
    fun `a word an undo added is removed when edited by hand into a piece of a name`() {
        for (edited in listOf("the7", "the_x", "the@x")) {
            val l = Lang("en", "zorbex", "hello")
            val k = Keys(l)
            l.model.learnWord(null, "teh") // kept in an earlier message: the undo confirms it
            k.type("teh ")
            k.session.onBackspace { k.editor.deleteBefore(1) }
            k.type("7")
            assertTrue(edited, "teh" in l.corrector.learnedWords())
            k.editor.text.setLength(0)
            k.editor.text.append(edited)
            k.send(readable = true)
            assertFalse(edited, "teh" in l.corrector.learnedWords())
            assertTrue(edited, l.model.fixesOf("teh").isEmpty())
        }
    }

    /** "teh" kept by an undo and added, "hello" typed, then the field edited by hand to [text]. */
    private fun addedThenEdited(text: String): Lang {
        val l = Lang("en", "zorbex", "hello")
        val k = Keys(l)
        l.model.learnWord(null, "teh")
        k.type("teh ")
        k.session.onBackspace { k.editor.deleteBefore(1) }
        k.type(" hello ")
        assertTrue("teh" in l.corrector.learnedWords())
        k.editor.text.setLength(0)
        k.editor.text.append(text)
        k.send(readable = true)
        return l
    }

    @Test
    fun `a name standing elsewhere in the field says nothing of a deleted word`() {
        for (text in listOf("hello\ntech@qrnt.com", "hello tech@qrnt.com", "hello")) {
            assertTrue(text, "teh" in addedThenEdited(text).corrector.learnedWords())
        }
        assertFalse("in its place", "teh" in addedThenEdited("the7 hello").corrector.learnedWords())
    }

    @Test
    fun `a word taken back can be learned again, a removed one cannot`() {
        for (takenBack in listOf(true, false)) {
            val store = LearnedWords()
            val c = TestData.corrector("en").also { it.personal = PersonalModel("en") }
            c.onWordLearned = { word, source, _ -> store.add(word, source, 1L) }
            c.onWordForgotten = { store.remove(it, RemovedReason.FIXED, 2L) }
            c.onWordTakenBack = { store.drop(it) }
            c.mayLearn = { !store.isRemoved(it) }
            assertTrue(c.addUserWord("zorbex", WordSource.UNDO))
            assertTrue(if (takenBack) c.takeBackUserWord("zorbex") != null else c.removeUserWord("zorbex"))
            assertEquals(takenBack, c.addUserWord("zorbex", WordSource.UNDO))
        }
    }

    /** #1264: a phrase sent again is one use, also when the word before the capital is a piece of a name. */
    @Test
    fun `the same message with a name before a capital counts one use, different words before it count each`() {
        for (l in languages.take(2)) { // Hebrew has no capitals
            val name = l.word.replaceFirstChar(Char::uppercaseChar)
            repeat(3) { l.send("${l.known} qrnt_vim $name ${l.known}") }
            assertEquals(l.code, 1, l.capitals.row(l.word)!!.capitalUses)
            l.send("${l.known} $name ${l.known}")
            assertEquals("${l.code}: another word before it", 2, l.capitals.row(l.word)!!.capitalUses)
        }
    }

    /** Another name before it is another phrase, also one that shares a piece. */
    @Test
    fun `different names before the same capital count a use each`() {
        for (other in listOf("abc_def", "abc_vim", "qrnt_def")) {
            val l = Lang("en", "zorbex", "hello")
            l.send("hello qrnt_vim Zorbex hello")
            l.send("hello $other Zorbex hello")
            assertEquals(other, 2, l.capitals.row("zorbex")!!.capitalUses)
        }
    }

    /** #1266, 1: the undo holds in its field only, the word alone is put right again in the next one. */
    @Test
    fun `an undo inside a name leaves the word alone corrected in a later field`() {
        val l = Lang("ru", "куздра", "привет")
        assertTrue(l.corrector.addUserWord("сдесь", WordSource.UNKNOWN)) // a listed misspelling, learned by use
        val k = Keys(l)
        k.type("юзер_сдесь ")
        assertEquals("юзер_здесь ", k.editor.text.toString())
        k.session.onBackspace { k.editor.deleteBefore(1) }
        k.type(" ")
        assertEquals("юзер_сдесь ", k.editor.text.toString())
        k.send(readable = true)
        k.type("сдесь ")
        assertEquals("здесь ", k.editor.text.toString())
    }

    /** Where nothing may be learned the undo holds in its field too, and no longer. */
    @Test
    fun `with learning off an undo inside a name holds in its field only`() {
        val l = Lang("ru", "куздра", "привет")
        assertTrue(l.corrector.addUserWord("сдесь", WordSource.UNKNOWN))
        val k = Keys(l)
        k.session.learningEnabled = false
        l.learner.enabled = false
        k.type("юзер_сдесь ")
        k.session.onBackspace { k.editor.deleteBefore(1) }
        k.type(" юзер_сдесь ")
        assertEquals("юзер_сдесь юзер_сдесь ", k.editor.text.toString())
        k.send(readable = true)
        k.type("сдесь ")
        assertEquals("здесь ", k.editor.text.toString())
    }

    /** The app restarts the field: learning is set off once more, which is no change. */
    @Test
    fun `an undo with learning off outlives a restart of its field`() {
        val l = Lang("en", "zorbex", "hello")
        l.learner.enabled = false
        l.learner.takenBack("teh")
        l.learner.enabled = false
        assertTrue(l.learner.rejectedHere("teh", "the"))
        l.learner.newField()
        assertFalse(l.learner.rejectedHere("teh", "the"))
    }

    /** #1266, 2: each word put back is judged with what stands beside it. */
    @Test
    fun `undoing several corrections at once counts no piece of a name at any place`() {
        for (glue in listOf("_", "@", ".")) {
            val l = Lang("en", "zorbex", "hello")
            l.commit("teh", "the", corrected = true)
            l.commit("user")
            l.commit("wrld", "world", corrected = true)
            l.learner.onUndone("teh user${glue}wrld")
            assertEquals(glue, 1.0, l.model.keptOverCorrectionCount("teh"), 0.0)
            assertEquals(glue, 0.0, l.model.keptOverCorrectionCount("wrld"), 0.0)
        }
    }

    /** The same through the session: the words of a late check reach the learner without the marks between them. */
    @Test
    fun `a late check undone counts no piece of a name at any place`() {
        for ((text, pieceCount) in listOf("teh user wrld " to 1.0, "teh user_wrld " to 0.0)) {
            val k = Keys(Lang("en", "zorbex", "hello"), ready = false)
            k.type(text)
            k.ready = true
            k.session.onCorrectorReady()
            val (now, typed) = k.session.correctionToTakeBack!!
            assertEquals(text, text.replace("teh", "the").replace("wrld", "world"), k.editor.text.toString())
            k.editor.deleteBefore(now.length)
            assertTrue(k.session.undoCorrection())
            assertEquals(text.trimEnd(), typed.trimEnd())
            k.type(" ")
            assertEquals(text, 1.0, k.l.model.keptOverCorrectionCount("teh"), 0.0)
            assertEquals(text, pieceCount, k.l.model.keptOverCorrectionCount("wrld"), 0.0)
        }
    }

    /** #1266, 3: the text of a hidden keyboard is not final. */
    @Test
    fun `hiding the keyboard in the middle of an edit takes no word back for good`() {
        // The text at the end, null when it cannot be read; whether the word is still the user's then.
        for ((end, stays) in listOf("hello zorbex" to true, "hello zorbex.com" to false, null to false, "hello" to false)) {
            val l = Lang("en", "zorbex", "hello")
            assertTrue(l.corrector.addUserWord("zorbex", WordSource.PICKED))
            l.learner.wordAdded(l.corrector, "zorbex")
            l.learner.finish("hello zorbex.com", stays = true)
            assertFalse("what is saved is right while it is hidden", "zorbex" in l.corrector.learnedWords())
            l.learner.finish(end)
            assertEquals("$end", stays, "zorbex" in l.corrector.learnedWords())
        }
        // Hidden with the word alone, and then the rest of the name typed.
        val l = Lang("en", "zorbex", "hello")
        l.corrector.addUserWord("zorbex", WordSource.PICKED)
        l.learner.wordAdded(l.corrector, "zorbex")
        l.learner.finish("hello zorbex", stays = true)
        l.learner.finish("hello zorbex.com")
        assertFalse("zorbex" in l.corrector.learnedWords())
    }

    /** The recognizer chose it, not the user's fingers (#947). */
    @Test
    fun `a piece taken back when the keyboard hid is not given back by the same word dictated`() {
        for (isDictated in listOf(true, false)) {
            val l = Lang("en", "zorbex", "hello")
            assertTrue(l.corrector.addUserWord("zorbex", WordSource.PICKED))
            l.learner.wordAdded(l.corrector, "zorbex")
            l.learner.finish("hello zorbex.com", stays = true)
            if (isDictated) l.learner.onDictated("Zorbex hello.")
            l.learner.finish("hello zorbex.com Zorbex hello.")
            assertEquals("dictated: $isDictated", !isDictated, "zorbex" in l.corrector.learnedWords())
        }
    }

    /** Learning switched off before the field ends: nothing is read then, and the word is not the user's. */
    @Test
    fun `a piece taken back when the keyboard hid stays taken with Incognito on`() {
        val l = Lang("en", "zorbex", "hello")
        assertTrue(l.corrector.addUserWord("zorbex", WordSource.PICKED))
        l.learner.wordAdded(l.corrector, "zorbex")
        l.learner.finish("hello zorbex.com", stays = true)
        l.learner.enabled = false
        l.learner.finish("hello zorbex")
        assertFalse("zorbex" in l.corrector.learnedWords())
    }

    /** "teh" kept by an undo, which adds it, and typed again after "hello"; then each of [texts] is what the field has, all but the last one with the keyboard only hidden. */
    private fun typedTwiceThen(vararg texts: String, dictated: String? = null): Boolean {
        val l = Lang("en", "zorbex", "hello")
        val k = Keys(l)
        l.model.learnWord(null, "teh") // kept in an earlier message: the undo confirms it
        k.type("teh ")
        k.session.onBackspace { k.editor.deleteBefore(1) }
        k.type(" hello ")
        if (dictated == null) {
            k.type("teh ")
            assertEquals("the user's own word by now", "teh hello teh ", k.editor.text.toString())
        } else {
            l.learner.onDictated(dictated)
        }
        assertTrue("teh" in l.corrector.learnedWords())
        k.session.reset()
        texts.forEachIndexed { i, text -> l.learner.finish(text, stays = i < texts.lastIndex) }
        return isKept(k, "teh")
    }

    /** Whether [word] is the user's own after the message; if so, the next message leaves it as typed. */
    private fun isKept(k: Keys, word: String): Boolean {
        k.l.learner.newField()
        k.editor.text.setLength(0)
        if (word !in k.l.corrector.learnedWords()) return false
        k.type("$word ")
        assertEquals("the next message", "$word ", k.editor.text.toString())
        return true
    }

    /** #1274: edited into an ordinary word, or into another form of the word, it is the same rule. */
    @Test
    fun `a word edited by hand into a word in one of its two places stays the user's`() {
        assertTrue("sent directly", typedTwiceThen("the hello teh"))
        assertTrue("hidden first", typedTwiceThen("the hello teh", "the hello teh"))
    }

    @Test
    fun `a word edited by hand into another form of it in one of its two places stays the user's`() {
        for (hidden in listOf(false, true)) {
            val l = Lang("en", "zorbex", "hello")
            l.commit("zorbex", "zorbet", corrected = true)
            assertTrue(l.corrector.addUserWord("zorbex", WordSource.UNDO))
            l.learner.wordAdded(l.corrector, "zorbex")
            l.learner.onUndone("zorbex", "zorbex")
            l.commit("hello")
            l.commit("zorbex")
            if (hidden) l.learner.finish("zorbexs hello zorbex", stays = true)
            l.learner.finish("zorbexs hello zorbex")
            assertTrue("hidden first: $hidden", isKept(Keys(l), "zorbex"))
        }
    }

    @Test
    fun `a word edited by hand into a word everywhere is taken away`() {
        assertFalse("sent directly", typedTwiceThen("the hello the"))
        assertFalse("hidden first", typedTwiceThen("the hello the", "the hello the"))
        assertFalse("its other place edited after the keyboard hid", typedTwiceThen("the hello teh", "the hello the"))
        assertFalse("the other place dictated", typedTwiceThen("the hello teh", dictated = "teh"))
    }

    /** #1274: the other place still has the word. */
    @Test
    fun `a word edited by hand in one of its two places stays the user's`() {
        for (edited in listOf("the7", "the_x", "the@x")) {
            val text = "$edited hello teh"
            assertTrue("$text, sent directly", typedTwiceThen(text))
            assertTrue("$text, hidden first", typedTwiceThen(text, text))
        }
    }

    @Test
    fun `a word edited by hand that stands alone nowhere any more is taken back`() {
        for (text in listOf("the7 hello", "the7 hello teh.com", "the7 hello user_teh")) {
            assertFalse("$text, sent directly", typedTwiceThen(text))
            assertFalse("$text, hidden first", typedTwiceThen(text, text))
            assertFalse("$text, its other place edited after the keyboard hid", typedTwiceThen("the7 hello teh", text))
        }
        // The recognizer chose the other one, not the user's fingers (#947).
        assertFalse("dictated", typedTwiceThen("the7 hello teh", dictated = "teh"))
    }
}
