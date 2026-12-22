package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import com.github.dm17ryk.smartaikeyboard.ime.AutocorrectSession
import com.github.dm17ryk.smartaikeyboard.ime.TextTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Names that are also ordinary words, decided by the word before them (#643): "пришла роза" is
 * "пришла Роза", "подарил розу" stays a rose. The rule and its cue words are in engine/ProperNouns.kt
 * and tools/make_proper_nouns.py (CUES); the eval with numbers is NameCoverageEvalTest.
 */
class ProperNounsContextTest {

    private val ru = TestData.corrector("ru", withNames = true)
    private val en = TestData.corrector("en", withNames = true)

    // ------------------------------------------------------------ the shipped lists

    @Test
    fun `роза after a verb of motion or speech is the name, after a verb that takes a thing it is the flower`() {
        assertEquals("Роза", ru.correct("роза", "пришла").autoCorrection)
        assertEquals("Роза", ru.correct("роза", "сказала").autoCorrection)
        assertEquals("Розе", ru.correct("розе", "позвони").autoCorrection)
        assertEquals("Розе", ru.correct("розе", "позвонил").autoCorrection)
        assertEquals("Роза", ru.correct("роза", "тётя").autoCorrection)
        assertEquals("Роза", ru.correct("роза", "привет").autoCorrection)
        for ((word, before) in listOf(
            "розу" to "подарил", "розу" to "купил", "роза" to "красная", "розу" to "на", "розы" to "у",
            // A verb's object in another case than the dative may be the flower.
            "розу" to "просил", "розы" to "просила", "розу" to "написала", "розу" to "спросила",
        )) {
            assertNull("$before $word", ru.correct(word, before).autoCorrection)
        }
    }

    @Test
    fun `the context names the rule, and the strip still offers the name elsewhere`() {
        val named = ru.correct("роза", "пришла")
        assertTrue(named.capitalized)
        assertTrue(named.nameCue)
        val flower = ru.correct("роза", "и")
        assertNull(flower.autoCorrection)
        assertFalse(flower.nameCue)
        assertTrue("Роза" in shownOnStrip(flower))
    }

    @Test
    fun `a past-tense verb goes with a name of its own gender in the nominative`() {
        // "пришла слава" (fame came): Слава is a man's name, so "пришла" is no cue for it.
        assertNull(ru.correct("слава", "пришла").autoCorrection)
        assertEquals("Слава", ru.correct("слава", "пришёл").autoCorrection)
        // "написал роман" (wrote a novel): "написал" takes a thing as its object, and is no cue.
        assertNull(ru.correct("роман", "написал").autoCorrection)
        assertEquals("Роман", ru.correct("роман", "сказал").autoCorrection)
        // The dative goes with either gender: "позвонила Роману".
        assertEquals("Роману", ru.correct("роману", "позвонила").autoCorrection)
    }

    @Test
    fun `english greetings and relatives before a name that is also a word`() {
        assertEquals("Rose", en.correct("rose", "hi").autoCorrection)
        assertEquals("Rose", en.correct("rose", "aunt").autoCorrection)
        assertEquals("Ruby", en.correct("ruby", "dear").autoCorrection)
        for ((word, before) in listOf("rose" to "red", "rose" to "sun", "ruby" to "the", "daisy" to "a")) {
            val auto = en.correct(word, before).autoCorrection
            assertTrue("$before $word -> $auto", auto == null || auto.first().isLowerCase())
        }
    }

    @Test
    fun `a frequent word that is also a name is put in after a cue only, and never offered elsewhere`() {
        assertEquals("Mark", en.correct("mark", "hi").autoCorrection)
        assertEquals("Bill", en.correct("bill", "uncle").autoCorrection)
        val word = en.correct("mark", "the")
        assertNull(word.autoCorrection)
        assertFalse("Mark" in shownOnStrip(word))
    }

    @Test
    fun `a greeting before an address comma is a cue, while the context model still reads no word there`() {
        assertEquals("привет, Роза ", type(ru, "привет, роза ").first)
        assertEquals("hi, Rose ", type(en, "hi, rose ").first)
        assertEquals("красная, роза ", type(ru, "красная, роза ").first)
        assertNull(AutocorrectSession.previousWordOf("привет, ", atFieldStart = true))
        assertEquals("привет", AutocorrectSession.cueWordOf("привет, ", atFieldStart = true))
        assertNull(AutocorrectSession.cueWordOf("привет ", atFieldStart = true))
        assertNull(AutocorrectSession.cueWordOf("Пока. ", atFieldStart = true))
        // The strip asks with the same cue as Space.
        val editor = Editor()
        val session = AutocorrectSession(editor) { ru }
        typeInto(session, "привет, роза")
        assertEquals(AutocorrectSession.WordBefore(null, "привет"), session.wordBefore())
    }

    @Test
    fun `a name typed after an address comma while the corrector loads gets its capital once it is there`() {
        var ready: Corrector? = null
        val editor = Editor()
        val session = AutocorrectSession(editor) { ready }
        typeInto(session, "привет, роза ")
        assertEquals("привет, роза ", editor.toString())
        ready = ru
        session.onCorrectorReady()
        assertEquals("привет, Роза ", editor.toString())
    }

    @Test
    fun `a late check gives the address-comma cue to the first word of the run only (#677)`() {
        // Both words wait for the corrector. The first is read after "привет" and its comma; the
        // second after the first, which is no cue: it stays as typed, as when checked on the spot.
        var ready: Corrector? = null
        val editor = Editor()
        val session = AutocorrectSession(editor) { ready }
        typeInto(session, "привет, роза роза ")
        assertEquals("привет, роза роза ", editor.toString())
        ready = ru
        session.onCorrectorReady()
        assertEquals("привет, Роза роза ", editor.toString())
        assertEquals("привет, Роза роза ", type(ru, "привет, роза роза ").first)
        // A cue word inside the run still counts for the word after it: "пришла вера" is "пришла Вера".
        ready = null
        val second = Editor()
        val waiting = AutocorrectSession(second) { ready }
        typeInto(waiting, "привет, пришла вера ")
        ready = ru
        waiting.onCorrectorReady()
        assertEquals("привет, пришла Вера ", second.toString())
    }

    @Test
    fun `at the start of a sentence the capital is there anyway, and stays`() {
        assertNull(ru.correct("Роза", BigramModel.START).autoCorrection)
        val (text, _) = type(ru, "Роза пришла. Роза ")
        assertEquals("Роза пришла. Роза ", text)
    }

    @Test
    fun `a name the user typed in lower case after undoing its capital stays so, and is still offered`() {
        val c = TestData.corrector("ru", withNames = true)
        c.addUserWord("роза", WordSource.UNDO)
        val result = c.correct("роза", "пришла")
        assertNull(result.autoCorrection)
        assertTrue("Роза" in shownOnStrip(result))
    }

    @Test
    fun `undoing the capital in a session keeps the word in lower case from then on`() {
        val c = TestData.corrector("ru", withNames = true)
        val editor = Editor()
        val session = AutocorrectSession(editor) { c }
        typeInto(session, "пришла роза ")
        assertEquals("пришла Роза ", editor.toString())
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("пришла роза", editor.toString())
        typeInto(session, " и пришла роза ")
        assertEquals("пришла роза и пришла роза ", editor.toString())
    }

    @Test
    fun `with the setting off, or in a field without corrections, the case stays as typed`() {
        val c = TestData.corrector("ru", withNames = true)
        c.capitalizeNames = false
        assertNull(c.correct("роза", "пришла").autoCorrection)
        assertEquals("пришла роза ", type(c, "пришла роза ").first)
        val editor = Editor()
        val session = AutocorrectSession(editor) { ru }
        session.correctionEnabled = false
        typeInto(session, "пришла роза ")
        assertEquals("пришла роза ", editor.toString())
    }

    @Test
    fun `the debug log says the context put the capital in, and never the word`() {
        val (text, words) = type(ru, "пришла роза и ")
        assertEquals("пришла Роза и ", text)
        assertEquals(listOf(false, true, false), words.map { it["nameCue"] })
        assertEquals(listOf(false, true, false), words.map { it["capitalized"] })
        val scrubbed = DumpScrubber.events(
            listOf("""{"t":1,"e":"word","typed":"роза","len":4,"committed":"Роза","context":"пришла","corrected":true,"capitalized":true,"nameCue":true,"lang":"ru"}"""),
        )
        assertEquals(1, scrubbed.size)
        assertTrue(scrubbed[0], "\"nameCue\":true" in scrubbed[0])
        assertFalse(scrubbed[0], "роза" in scrubbed[0].lowercase() || "пришла" in scrubbed[0])
    }

    @Test
    fun `hebrew, which has no capitals, is unaffected`() {
        val plain = TestData.corrector("he")
        val named = TestData.corrector("he", withNames = true)
        for (word in listOf("שלום", "רוזה", "ורד")) assertEquals(word, plain.correct(word, "היי"), named.correct(word, "היי"))
    }

    // ------------------------------------------------------------ the rule, with made-up words

    private val madeUp = ProperNouns.load(
        """
        Zorvania
        Florpa ?f
        Florpu ?d
        Florpo ?o
        Blimpo ?m
        Quax ?p
        Grosh !p
        Turnip ?
        @name-after * hiya auntie
        @name-after f wentshe
        @name-after m wenthe
        """.trimIndent().reader().buffered(),
    )

    private fun result(typed: String) = Corrector.Result(typed, emptyList(), null, true, 0.0, kept = Corrector.Kept.KNOWN)

    @Test
    fun `a cue line gives its words, and a mark gives the name's class`() {
        assertEquals('f', madeUp.lookup("florpa")!!.person)
        assertEquals('d', madeUp.lookup("florpu")!!.person)
        assertEquals('o', madeUp.lookup("florpo")!!.person)
        assertNull(madeUp.lookup("turnip")!!.person)
        assertNull(madeUp.lookup("@name-after"))
        assertFalse(madeUp.isName("florpa"))
        assertTrue(madeUp.isName("zorvania"))
    }

    @Test
    fun `a cue puts in a marked name of its class only`() {
        fun out(word: String, before: String?) = madeUp.apply(result(word), 3, before) { false }.autoCorrection
        assertEquals("Florpa", out("florpa", "hiya"))
        assertEquals("Florpa", out("florpa", "wentshe"))
        assertNull(out("florpa", "wenthe"))
        assertEquals("Florpu", out("florpu", "wenthe"))
        assertEquals("Florpu", out("florpu", "wentshe"))
        assertNull("another case goes with a greeting only", out("florpo", "wenthe"))
        assertEquals("Florpo", out("florpo", "hiya"))
        assertEquals("Blimpo", out("blimpo", "WentHe"))
        assertEquals("Quax", out("quax", "auntie"))
        assertNull(out("quax", "wentshe"))
        assertNull("an unmarked word that is also a name never", out("turnip", "hiya"))
        assertNull(out("florpa", null))
        assertNull(out("florpa", "the"))
    }

    @Test
    fun `a name marked with an exclamation is offered only after a cue`() {
        val there = madeUp.apply(Corrector.Result("grosh", listOf(Corrector.Suggestion("gross", 0.0, 1.0, Corrector.Kind.CORRECTION)), null, true, 0.0), 3, "the") { false }
        assertNull(there.autoCorrection)
        assertEquals(listOf("gross"), there.suggestions.map { it.text })
        assertEquals("Grosh", madeUp.apply(result("grosh"), 3, "hiya") { false }.autoCorrection)
        val florpa = madeUp.apply(result("florpa"), 3, "the") { false }
        assertEquals(listOf("Florpa"), florpa.suggestions.map { it.text })
    }

    @Test
    fun `a name the user keeps in lower case is never put in by a cue`() {
        val r = madeUp.apply(result("florpa"), 3, "hiya") { it == "florpa" }
        assertNull(r.autoCorrection)
        assertFalse(r.nameCue)
    }

    // ------------------------------------------------------------ helpers

    /** What the strip shows besides the typed word (as ProperNounsTest.shownOnStrip). */
    private fun shownOnStrip(result: Corrector.Result): List<String> {
        val auto = result.autoCorrection
        val others = result.suggestions.map { it.text }.filter { it != auto && it != result.typed }
        return listOfNotNull(auto) + others.take(if (auto != null) 1 else 2)
    }

    private fun typeInto(session: AutocorrectSession, text: String) = text.forEach {
        when {
            it == ' ' -> session.onSpace()
            it.isLetter() -> session.onLetter(it.toString())
            else -> session.onSeparator(it.toString())
        }
    }

    /** Types [text] into a fresh session; returns the editor's text and the `word` events. */
    private fun type(c: Corrector, text: String): Pair<String, List<Map<String, Any?>>> {
        val editor = Editor()
        val session = AutocorrectSession(editor) { c }
        val words = ArrayList<Map<String, Any?>>()
        session.trace = { event, fields -> if (event == "word") words += fields.toMap() }
        typeInto(session, text)
        return editor.toString() to words
    }

    /** Editor with the cursor at the end of the text. */
    private class Editor : TextTarget {
        private val text = StringBuilder()
        private var composingStart = -1
        override fun textAfter(count: Int): CharSequence = ""
        override fun setComposing(text: CharSequence) {
            clear()
            composingStart = this.text.length
            this.text.append(text)
            if (text.isEmpty()) composingStart = -1
        }
        override fun commit(text: CharSequence) { clear(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))
        private fun clear() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }
}
