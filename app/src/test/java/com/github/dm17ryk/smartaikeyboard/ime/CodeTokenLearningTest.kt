package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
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

        fun commit(typed: String, committed: String = typed, corrected: Boolean = false, picked: Boolean = false, follow: WordLessons.Word? = null) =
            learner.onCommitted(CommittedWord(typed, committed, corrected, touches = null, picked = picked, follow = follow))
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

    private inner class Keys(val l: Lang) {
        val editor = Editor()
        val session = AutocorrectSession(editor) { l.corrector }.also { s ->
            s.onCommitted = { l.learner.onCommitted(it) }
            s.onUndone = { restored, learned, after -> l.learner.onUndone(restored, learned, after) }
            s.lessons = l.learner.lessons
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

    @Test
    fun `another word picked inside a name teaches no fix`() {
        val l = languages[0]
        val k = Keys(l)
        k.type("ab12zorbez")
        k.session.pick("zorbex")
        assertTrue(l.model.fixesOf("zorbez").isEmpty())
        k.send(readable = true)
        k.type("zorbez")
        k.session.pick("zorbex")
        k.type("h") // the space the pick added stays
        assertEquals("alone it does", setOf("zorbex"), l.model.fixesOf("zorbez"))
    }

    // ------------------------------------------------------------------ the rest of a name typed after the undo or the pick

    /** "teh" undone and kept by typing on: [rest] makes it a piece of a name, or ends it as a word. */
    private fun undoThen(rest: String, readable: Boolean, setUp: (Lang) -> Unit = {}): Lang {
        val l = Lang("en", "zorbex", "hello")
        setUp(l)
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
    fun `an undo kept by typing the rest of a name teaches nothing`() {
        for (rest in listOf("7 ", "_qrnt ", "@qrnt ", ".qrnt ", "7", "@qrnt")) for (readable in listOf(false, true)) {
            val l = undoThen(rest, readable)
            assertFalse("$rest, read: $readable", "teh" in l.corrector.learnedWords())
            assertEquals("$rest, read: $readable", 0.0, l.model.keptOverCorrectionCount("teh"), 0.0)
        }
    }

    @Test
    fun `an undo of a word that ends as a word teaches as before`() {
        for (rest in listOf(" ", ", ", ". ", "! ", " 7")) assertTrue(rest, "teh" in undoThen(rest, readable = false).corrector.learnedWords())
        // Ended by the field's text alone.
        for (rest in listOf("", ".")) {
            assertTrue(rest, "teh" in undoThen(rest, readable = true).corrector.learnedWords())
            assertFalse("never known what came after", "teh" in undoThen(rest, readable = false).corrector.learnedWords())
        }
    }

    @Test
    fun `an undo inside a name leaves a learned fix and the boldness as they were`() {
        for (rest in listOf("7 ", "@qrnt ")) {
            val l = undoThen(rest, readable = true) { it.model.learnFix("teh", "the") }
            assertEquals(rest, 1.0, l.model.fixCount("teh", "the"), 0.0)
            assertEquals(rest, 0.0, l.model.boldness, 0.0)
        }
        val k = Keys(Lang("en", "zorbex", "hello"))
        k.l.model.learnFix("teh", "the")
        k.type("user_teh ")
        k.session.onBackspace { k.editor.deleteBefore(1) }
        k.type(" ")
        assertEquals(1.0, k.l.model.fixCount("teh", "the"), 0.0)
        assertEquals(0.0, k.l.model.boldness, 0.0)
    }

    /** With no space after a pick, what follows the picked word is not typed yet. */
    private fun pickThen(rest: String, readable: Boolean): Lang {
        val l = Lang("en", "zorbex", "hello")
        val k = Keys(l)
        k.session.autoSpace = AutoSpace(afterPick = false)
        k.type("zorbez")
        k.session.pick("zorbex")
        assertTrue("$rest: not before what follows is known", l.model.fixesOf("zorbez").isEmpty())
        k.type(rest)
        k.send(readable)
        return l
    }

    @Test
    fun `a pick followed by the rest of a name teaches nothing, by a word's end it teaches`() {
        for (rest in listOf("7 ", "_qrnt ", "@qrnt ", ".qrnt ", "7")) for (readable in listOf(false, true))
            assertTrue("$rest, read: $readable", pickThen(rest, readable).model.fixesOf("zorbez").isEmpty())
        for (rest in listOf(" ", ", ", ". ")) assertEquals(rest, setOf("zorbex"), pickThen(rest, readable = false).model.fixesOf("zorbez"))
        assertEquals(setOf("zorbex"), pickThen("", readable = true).model.fixesOf("zorbez"))
        assertTrue(pickThen("", readable = false).model.fixesOf("zorbez").isEmpty())
    }

    @Test
    fun `the typed word picked and followed by the rest of a name is not learned`() {
        for ((rest, learned) in listOf("7 " to false, "@qrnt " to false, " " to true)) {
            val l = Lang("en", "zorbex", "hello")
            val k = Keys(l)
            k.session.autoSpace = AutoSpace(afterPick = false)
            l.model.learnWord(null, "zorbex") // kept in an earlier message: a pick confirms it
            k.type("zorbex")
            val willBe = k.session.learnTypedPick()
            k.session.pick("zorbex", willBe)
            k.type(rest)
            k.send(readable = false)
            assertEquals(rest, learned, l.corrector.isKnown("zorbex"))
        }
    }
    /** Nothing typed or picked in incognito is ever learned, also when what follows the word is typed after it. */
    @Test
    fun `a pick made in incognito teaches nothing once incognito is off`() {
        val l = Lang("en", "zorbex", "hello")
        val asked = ArrayList<String>()
        assertTrue(l.corrector.addUserWord("zorbex"))
        l.corrector.onWordAsked = { asked += it }
        val k = Keys(l)
        k.session.autoSpace = AutoSpace(afterPick = false)
        for (private in listOf(true, false)) {
            // As the keyboard switches: the word is ended first, then learning goes on or off.
            k.session.learningEnabled = !private
            l.learner.enabled = !private
            k.type("zorbez")
            k.session.pick("zorbex")
            if (private) {
                k.session.reset()
                k.session.learningEnabled = true
                l.learner.enabled = true
            }
            k.type(" ")
            k.send(readable = true)
            assertEquals("private: $private", if (private) emptyList() else listOf("zorbex"), asked)
        }
    }

    /** A pick made before incognito is not decided by what is typed in it. */
    @Test
    fun `a pick that waits when incognito goes on is forgotten`() {
        val l = Lang("en", "zorbex", "hello")
        val k = Keys(l)
        k.session.autoSpace = AutoSpace(afterPick = false)
        k.type("zorbez")
        k.session.pick("zorbex")
        k.session.reset()
        k.session.learningEnabled = false
        k.session.learningEnabled = true
        k.type(" ")
        assertTrue(l.model.fixesOf("zorbez").isEmpty())
    }

    @Test
    fun `a pick far into a long text is told by the next key`() {
        val l = Lang("en", "zorbex", "hello")
        val k = Keys(l)
        k.session.autoSpace = AutoSpace(afterPick = false)
        k.editor.text.append("hello ".repeat(60))
        k.type("zorbez")
        k.session.pick("zorbex")
        k.type(" ")
        assertEquals(setOf("zorbex"), l.model.fixesOf("zorbez"))
    }
    // ------------------------------------------------------------------ nothing is decided at the undo or the pick

    /** "teh" typed after "hello ", corrected, and the correction undone. */
    private fun undone(k: Keys) {
        k.type("hello teh ")
        assertEquals("hello the ", k.editor.text.toString())
        k.session.onBackspace { k.editor.deleteBefore(1) }
        assertEquals("hello teh", k.editor.text.toString())
    }

    /** The cursor is tapped into the text, [at] characters from its start. */
    private fun tap(k: Keys, at: Int) {
        val all = k.editor.text.toString() + k.editor.after
        k.editor.text.setLength(0)
        k.editor.text.append(all.substring(0, at))
        k.editor.after = all.substring(at)
        k.session.onCursorMoved()
    }

    @Test
    fun `a cursor move after an undo decides by the text around the word, not around the cursor`() {
        for ((at, readable) in listOf(2 to false, 2 to true, 0 to false, 6 to true)) {
            val k = Keys(Lang("en", "zorbex", "hello"))
            undone(k)
            tap(k, at)
            k.l.learner.finish("hello teh".takeIf { readable })
            assertEquals("$at, read: $readable", 1.0, k.l.model.keptOverCorrectionCount("teh"), 0.0)
        }
    }

    @Test
    fun `in the middle of a text the next key still counts`() {
        for ((rest, taught) in listOf("7 " to false, "@qrnt " to false, " now " to true)) {
            val k = Keys(Lang("en", "zorbex", "hello"))
            k.editor.after = " world"
            k.type("teh ")
            k.session.onBackspace { k.editor.deleteBefore(1) }
            k.type(rest)
            assertEquals(rest, if (taught) 1.0 else 0.0, k.l.model.keptOverCorrectionCount("teh"), 0.0)

            val p = Keys(Lang("en", "zorbex", "hello"))
            p.session.autoSpace = AutoSpace(afterPick = false)
            p.editor.after = " world"
            p.type("zorbez")
            p.session.pick("zorbex")
            p.type(rest)
            assertEquals(rest, if (taught) setOf("zorbex") else emptySet<String>(), p.l.model.fixesOf("zorbez"))
        }
    }

    @Test
    fun `a picked word that becomes a site name is not learned, with the space after a pick on`() {
        for ((rest, taught) in listOf(".com " to false, "com " to true)) {
            val k = Keys(Lang("en", "zorbex", "hello"))
            k.type("zorbez")
            k.session.pick("zorbex")
            k.type(rest)
            assertEquals(k.editor.text.toString(), if (taught) setOf("zorbex") else emptySet<String>(), k.l.model.fixesOf("zorbez"))
        }
    }

    @Test
    fun `a pick of a word already the user's is not told as newly learned`() {
        val k = Keys(Lang("en", "zorbex", "hello"))
        assertTrue(k.l.corrector.addUserWord("zorbex"))
        k.session.autoSpace = AutoSpace(afterPick = false)
        k.type("zorbex")
        assertFalse(k.session.learnTypedPick())
    }
    @Test
    fun `a word picked right before the rest of a name teaches nothing, unless a space parts them`() {
        for (rest in listOf("-7", "7", "@qrnt", "_qrnt", ".qrnt")) for (space in listOf(false, true)) {
            val l = Lang("en", "zorbex", "hello")
            val k = Keys(l)
            k.session.autoSpace = AutoSpace(afterPick = space)
            k.editor.after = rest
            k.type("zorbez")
            k.session.pick("zorbex")
            if (space) k.type("h") // the space the pick added stays
            assertEquals("$rest, space $space", if (space) setOf("zorbex") else emptySet<String>(), l.model.fixesOf("zorbez"))
            k.send(readable = false)
            l.model.learnWord(null, "zorbex")
            k.type("zorbex")
            assertEquals("$rest, space $space", space, k.session.learnTypedPick())
        }
    }
    @Test
    fun `a word picked at the cursor inside a name teaches no fix`() {
        val l = languages[0]
        // As the keyboard does it: the word is followed as it stands in the field once picked.
        fun pick(after: String) {
            val found = CursorWord.find("zorbez", true, after, true, Character.UnicodeScript.LATIN)!!
            val follow = l.learner.lessons.word(found.textBefore + "zorbex", "zorbex".length)
            l.learner.onReplaced(
                CommittedWord(found.word, "zorbex", corrected = false, touches = null, picked = true, follow = follow),
                found.textBefore, found.fieldStart, fix = found.learnedPick("zorbex"), head = found.headPick("zorbex", 0)?.copy(follow = follow),
            )
        }
        pick("-7")
        assertTrue(l.model.fixesOf("zorbez").isEmpty())
        pick(" 7")
        l.learner.finish("zorbex 7") // sent
        assertEquals(setOf("zorbex"), l.model.fixesOf("zorbez"))
    }

    @Test
    fun `a word picked at the end of the text waits for what is typed after it`() {
        for ((typedAfter, taught) in listOf("7 " to false, " " to true)) {
            val l = Lang("en", "zorbex", "hello")
            val k = Keys(l)
            k.editor.text.append("zorbex")
            val follow = l.learner.lessons.word("zorbex", "zorbex".length)
            l.learner.onReplaced(
                CommittedWord("zorbez", "zorbex", corrected = false, touches = null, picked = true, follow = follow),
                "", fieldStart = true, fix = "zorbez" to "zorbex",
            )
            assertTrue(l.model.fixesOf("zorbez").isEmpty())
            k.type(typedAfter)
            assertEquals(typedAfter, if (taught) setOf("zorbex") else emptySet<String>(), l.model.fixesOf("zorbez"))
        }
    }
}