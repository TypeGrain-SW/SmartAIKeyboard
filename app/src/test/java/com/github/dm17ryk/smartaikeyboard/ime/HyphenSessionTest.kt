package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Hyphens put back while typing, and Delete right after taking them out again (#177). */
class HyphenSessionTest {

    /** Editor with the cursor at the end and an optional composing region, like InputConnection. */
    private class FakeEditor : TextTarget {
        val text = StringBuilder()
        private var composingStart = -1

        override fun setComposing(text: CharSequence) {
            clearComposing()
            composingStart = if (text.isEmpty()) -1 else this.text.length
            this.text.append(text)
        }
        override fun commit(text: CharSequence) { clearComposing(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))

        private fun clearComposing() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }

    private val editor = FakeEditor()
    private val ru = TestData.corrector("ru")
    private val session = AutocorrectSession(editor) { ru }
    private val committed = ArrayList<CommittedWord>()

    init {
        session.onCommitted = { committed += it }
    }

    private fun type(s: String) {
        for (ch in s) when {
            ch == ' ' -> session.onSpace()
            ch.isLetter() || ch == '-' -> session.onLetter(ch.toString())
            else -> session.onSeparator(ch.toString())
        }
    }

    private fun backspace() = session.onBackspace { editor.deleteBefore(1) }

    @Test
    fun `a word typed without its hyphen gets it back, and Delete restores what was typed`() {
        type("ктото ")
        assertEquals("кто-то ", editor.toString())
        backspace()
        assertEquals("ктото", editor.toString())
    }

    @Test
    fun `two words split by a space become the hyphenated word, and Delete splits them again`() {
        type("кто то ")
        assertEquals("кто-то ", editor.toString())
        // Word number 2: "кто" was the first.
        assertEquals(CommittedWord("кто то", "кто-то", corrected = true, touches = null, replaces = 1, id = 2, startOfSentence = true), committed.last())
        backspace()
        assertEquals("кто то", editor.toString())
        type(" пришёл ")
        assertEquals("кто то пришёл ", editor.toString())
    }

    @Test
    fun `a dash typed for the hyphen is replaced`() {
        for (dash in listOf("–", "—", "−")) {
            editor.text.setLength(0)
            session.reset()
            type("Он кто${dash}то ")
            assertEquals("Он кто-то ", editor.toString())
            backspace()
            assertEquals("Он кто${dash}то", editor.toString())
        }
    }

    @Test
    fun `a dash join of words typed in two alphabets is undone to the very letters typed (#381)`() {
        session.script = Character.UnicodeScript.CYRILLIC
        // "кoе" with a Latin "o" (U+006F): it goes in as Russian "кое" before the dash.
        type("Он кoе–что ")
        assertEquals("Он кое-что ", editor.toString())
        backspace()
        assertEquals("the letters as typed, the Latin \"o\" with them", "Он кoе–что", editor.toString())
        // The word after the dash too: "тo" with a Latin "o".
        editor.text.setLength(0)
        session.reset()
        type("Он кто–тo ")
        assertEquals("Он кто-то ", editor.toString())
        backspace()
        assertEquals("Он кто–тo", editor.toString())
    }

    @Test
    fun `a dash between words that do not make a hyphenated word stays`() {
        type("Москва–Петербург ")
        assertEquals("Москва–Петербург ", editor.toString())
    }

    @Test
    fun `a hyphen at the end of a word stays, before Space, Enter and a comma, in every language (#796)`() {
        val words = mapOf("en" to "hello", "ru" to "привет", "he" to "שלום")
        for ((lang, word) in words) {
            val c = TestData.corrector(lang)
            for ((end, shown) in listOf(" " to " ", "\n" to "\n", "," to ",")) {
                val field = FakeEditor()
                val s = AutocorrectSession(field) { c }
                for (ch in word + "-") s.onLetter(ch.toString())
                when (end) {
                    " " -> s.onSpace()
                    "\n" -> s.onEnter { field.commit("\n") }
                    else -> s.onSeparator(end)
                }
                assertEquals("$lang, \"${end}\"", "$word-$shown", field.toString())
            }
        }
    }

    @Test
    fun `words left open by a hyphen stay as typed, the hyphens inside are still put back (#796)`() {
        type("пред- и пост- ")
        assertEquals("пред- и пост- ", editor.toString())
        editor.text.setLength(0)
        session.reset()
        type("какой-то -то - ктото ")
        assertEquals("какой-то -то - кто-то ", editor.toString())
    }

    /** [s] typed into a new field whose corrector is [corrector]: the field. */
    private fun typeNew(corrector: () -> Corrector?, s: String, ready: AutocorrectSession.() -> Unit = {}): FakeEditor {
        val field = FakeEditor()
        val other = AutocorrectSession(field, corrector)
        for (ch in s) if (ch == ' ') other.onSpace() else other.onLetter(ch.toString())
        other.ready()
        return field
    }

    @Test
    fun `a hyphenated word typed with a space beside its hyphen is joined, and Delete puts back what was typed (#796)`() {
        type("кто -то ")
        assertEquals("кто-то ", editor.toString())
        // Word number 2: "кто" was the first; its entry is replaced.
        assertEquals(CommittedWord("кто -то", "кто-то", corrected = true, touches = null, replaces = 1, id = 2, startOfSentence = true), committed.last())
        backspace()
        assertEquals("кто -то", editor.toString())
        for ((typed, joined) in listOf(
            "как - то " to "как-то ", "по- моему " to "по-моему ", "что -то " to "что-то ", "из - за " to "из-за ",
            "во- первых " to "во-первых ", "кто -нибудь " to "кто-нибудь ", "Кто -то " to "Кто-то ",
        )) {
            assertEquals(typed, joined, typeNew({ ru }, typed).toString())
        }
        // The hyphen beside a space joins every word of it: both entries are replaced.
        committed.clear()
        editor.text.setLength(0)
        session.reset()
        type("как - то ")
        val joined = committed.last()
        assertEquals(CommittedWord("как - то", "как-то", corrected = true, touches = null, replaces = 2, id = joined.id, startOfSentence = true), joined)
        backspace()
        assertEquals("как - то", editor.toString())
    }

    @Test
    fun `in English and Hebrew too, and only into a hyphenated word the dictionary has (#796)`() {
        val en = TestData.corrector("en")
        for ((typed, shown) in listOf(
            "e - mail " to "e-mail ", "x- ray " to "x-ray ", "well -known " to "well-known ", "so- called " to "so-called ",
            // No such word: the words and the hyphen stay as typed.
            "hello - hello " to "hello - hello ", "hello -hello " to "hello -hello ", "hello- hello " to "hello- hello ",
            // A hyphen before the first word or after the last is no hyphen between parts.
            "- hello " to "- hello ", "-well known " to "-well known ", "well known- " to "well known- ",
            // A word left open at a hyphen is never read again with the word before it either (#495).
            "th violin- " to "th violin- ",
        )) {
            assertEquals(typed, shown, typeNew({ en }, typed).toString())
        }
        for ((typed, shown) in listOf("привет - привет " to "привет - привет ", "- привет " to "- привет ", "кто- -то " to "кто- -то ")) {
            assertEquals(typed, shown, typeNew({ ru }, typed).toString())
        }
        val he = TestData.corrector("he")
        for ((typed, shown) in listOf("תל -אביב " to "תל-אביב ", "בית - ספר " to "בית-ספר ", "שלום - שלום " to "שלום - שלום ")) {
            assertEquals(typed, shown, typeNew({ he }, typed).toString())
        }
    }

    @Test
    fun `a word the dictionary often has twice is joined at a hyphen, a repetition stays (#818)`() {
        for ((typed, shown) in listOf(
            "вот - вот " to "вот-вот ", "чуть -чуть " to "чуть-чуть ", "Еле- еле " to "Еле-еле ", "привет -привет " to "привет -привет ",
        )) {
            assertEquals(typed, shown, typeNew({ ru }, typed).toString())
        }
        val en = TestData.corrector("en")
        for ((typed, shown) in listOf("win - win " to "win-win ", "bye- bye " to "bye-bye ", "that - that " to "that - that ")) {
            assertEquals(typed, shown, typeNew({ en }, typed).toString())
        }
        val he = TestData.corrector("he")
        for ((typed, shown) in listOf("סוף - סוף " to "סוף-סוף ", "אני - אני " to "אני - אני ")) {
            assertEquals(typed, shown, typeNew({ he }, typed).toString())
        }
    }

    @Test
    fun `a hyphen typed for the comma before an emphatic particle joins only words that often take it (#818)`() {
        for ((typed, shown) in listOf(
            "меня- то " to "меня- то ", "так- то " to "так- то ", "есть- то " to "есть- то ",
            "вообще- то " to "вообще-то ", "наконец- то " to "наконец-то ", "что- то " to "что-то ", "кто- нибудь " to "кто-нибудь ",
            // The space before the hyphen, or on both sides: no comma is typed so.
            "меня -то " to "меня-то ", "меня - то " to "меня-то ",
        )) {
            assertEquals(typed, shown, typeNew({ ru }, typed).toString())
        }
    }

    @Test
    fun `the strip never offers to correct a word with a hyphen at its edge (#796)`() {
        type("привет-")
        val result = ru.correct("привет-")
        assertEquals("the corrector alone would drop the hyphen", "привет", result.autoCorrection)
        assertNull("what Space puts in: the word as typed", session.correctionOnSpace(result))
        assertEquals("a word without one still is", "привет", session.correctionOnSpace(ru.correct("превет")))
    }

    @Test
    fun `a word finished while the dictionary loads is checked once it is there, with a hyphen word after it (#796)`() {
        val en = TestData.corrector("en")
        for ((c, typed, shown) in listOf(
            Triple(ru, "превет - ", "привет - "), Triple(ru, "превет -то ", "привет -то "), Triple(ru, "превет- ", "превет- "),
            Triple(en, "wrold teh- ", "world teh- "), Triple(en, "wrold - ", "world - "),
        )) {
            var loaded: Corrector? = null
            val field = typeNew({ loaded }, typed) { loaded = c; onCorrectorReady() }
            assertEquals(typed, shown, field.toString())
        }
    }

    @Test
    fun `real-word pairs stay as typed`() {
        type("я также думаю, я так же думаю, я тоже, то же самое, чтобы что бы ни было ")
        assertEquals("я также думаю, я так же думаю, я тоже, то же самое, чтобы что бы ни было ", editor.toString())
    }
}
