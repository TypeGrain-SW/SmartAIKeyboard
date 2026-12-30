package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Emoticons
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutocorrectSessionTest {

    /** Editor with a cursor at the end and an optional composing region, like InputConnection. */
    private class FakeEditor : TextTarget {
        val text = StringBuilder()
        private var composingStart = -1

        override fun setComposing(text: CharSequence) {
            clearComposing()
            composingStart = this.text.length
            this.text.append(text)
            if (text.isEmpty()) composingStart = -1
        }
        override fun commit(text: CharSequence) { clearComposing(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        /** How many times text was deleted before the cursor. */
        var deletions = 0
        override fun deleteBefore(count: Int) { deletions++; text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))
        /** Text after the cursor (the cursor is always at the end of [text]). */
        var after = ""
        override fun textAfter(count: Int): CharSequence = after.take(count)
        /** Like the app with a known cursor: the text becomes the composing region in place, then [text] replaces it. */
        override fun composeBefore(count: Int, text: CharSequence) {
            composingStart = maxOf(0, this.text.length - count)
            setComposing(text)
        }

        private fun clearComposing() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }

    private val editor = FakeEditor()
    private val ru = TestData.corrector("ru")
    private val session = AutocorrectSession(editor) { ru }

    private fun type(s: String) {
        for (ch in s) when (ch) {
            ' ' -> session.onSpace()
            ',', '.', '!', '?', ':' -> session.onSeparator(ch.toString())
            else -> session.onLetter(ch.toString())
        }
    }
    private fun backspace() = session.onBackspace { editor.deleteBefore(1) }

    @Test
    fun `letters are composed and a known word is committed as typed`() {
        type("привет")
        assertEquals("привет", editor.toString())
        assertEquals("привет", session.currentWord)
        type(" ")
        assertEquals("привет ", editor.toString())
        assertEquals("", session.currentWord)
    }

    /** "првиет" typed with the cursor right before "умба" and ended by [end]: the text and what was journaled. */
    private fun typedBeforeLetters(end: () -> Unit): Pair<String, List<String>> {
        val got = ArrayList<String>()
        session.onCommitted = { got += it.typed }
        editor.after = "умба"
        type("првиет")
        end()
        return editor.toString() to got
    }

    @Test
    fun `letters typed before a word stay as typed on an Enter that runs an action (#898)`() {
        var sent = false
        val (text, journal) = typedBeforeLetters { session.onEnter(splits = false) { sent = true } }
        assertEquals("првиет", text)
        assertEquals(emptyList<String>(), journal)
        assertEquals("", session.currentWord)
        assertTrue(sent)
    }

    @Test
    fun `Space after letters typed before a word checks them (#898)`() {
        val (text, journal) = typedBeforeLetters { session.onSpace() }
        assertEquals("привет ", text)
        assertEquals(listOf("првиет"), journal)
    }

    @Test
    fun `punctuation after letters typed before a word checks them (#898)`() {
        val (text, journal) = typedBeforeLetters { session.onSeparator(",") }
        assertEquals("привет,", text)
        assertEquals(listOf("првиет"), journal)
    }

    @Test
    fun `an Enter that makes a new line checks letters typed before a word (#898)`() {
        val (text, journal) = typedBeforeLetters { session.onEnter { editor.commit("\n") } }
        assertEquals("привет\n", text)
        assertEquals(listOf("првиет"), journal)
    }

    @Test
    fun `an Enter that runs an action still checks a word at the end of the text (#898)`() {
        type("првиет")
        session.onEnter(splits = false) {}
        assertEquals("привет", editor.toString())
    }

    @Test
    fun `an emoji ends the word as Space does, and Backspace takes both back (#940)`() {
        val got = ArrayList<String>()
        session.onCommitted = { got += "${it.typed}>${it.committed}" }
        type("привкт")
        session.onEmoji("😀")
        assertEquals("привет😀", editor.toString())
        assertEquals(listOf("привкт>привет"), got)
        backspace()
        assertEquals("привкт", editor.toString())
        session.onEmoji("1\uFE0F\u20E3")
        assertEquals("привкт1\uFE0F\u20E3", editor.toString())
    }

    @Test
    fun `an emoji leaves the word as typed with autocorrect off (#940)`() {
        session.autoCorrectEnabled = false
        type("привкт")
        session.onEmoji("😀")
        assertEquals("привкт😀", editor.toString())
    }

    @Test
    fun `a word typed after letters already in the field is a fragment (#189)`() {
        type("при")
        assertFalse("a word of its own", session.continuesText)
        type(" ")
        editor.after = "ла" // the cursor sits inside a word: "при" cannot be picked up again (#188)
        backspace() // removes the space: the cursor is right after "при"
        type("вет")
        assertTrue("only the letters after the cursor are known", session.continuesText)
        type(" ")
        assertFalse("no word is being typed", session.continuesText)
    }

    @Test
    fun `a word picked up again after a backspace is not a fragment (#189)`() {
        type("при ")
        backspace() // nothing after the cursor: "при" becomes the word being typed again (#188)
        type("вет")
        assertEquals("привет", session.currentWord)
        assertFalse("the whole word is known", session.continuesText)
    }

    @Test
    fun `space auto-corrects a typo`() {
        type("привкт как дела ")
        assertEquals("привет как дела ", editor.toString())
    }

    @Test
    fun `punctuation finishes and corrects the word`() {
        type("привкт, пожлуйста.")
        assertEquals("привет, пожалуйста.", editor.toString())
    }

    @Test
    fun `a space typed before punctuation moves after it`() {
        type("не косячит ли . да")
        assertEquals("не косячит ли. да", editor.toString())
    }

    @Test
    fun `a space typed again after backspace still moves after the punctuation`() {
        type("привет ")
        backspace()
        type(" .")
        assertEquals("привет.", editor.toString())
    }

    @Test
    fun `two spaces typed by hand before punctuation both go`() {
        type("да")
        session.reset() // the cursor moved: the keyboard forgets the word
        type("  ,")
        assertEquals("да,", editor.toString())
    }

    @Test
    fun `a space after a picked suggestion moves after the punctuation`() {
        type("прив")
        session.pick("привет")
        type(".")
        assertEquals("привет.", editor.toString())
    }

    @Test
    fun `a space after a number or a closing mark moves after the punctuation`() {
        editor.commit("100%")
        type(" ,")
        assertEquals("100%,", editor.toString())
        editor.commit(" (да)")
        type(" .")
        assertEquals("100%, (да).", editor.toString())
    }

    @Test
    fun `a space after punctuation or at the start of the field stays`() {
        type(" .")
        assertEquals(" .", editor.toString())
        editor.commit("- ")
        type(",")
        assertEquals(" .- ,", editor.toString())
    }

    @Test
    fun `a smiley after a space typed by hand keeps the space`() {
        type("прив")
        session.pick("привет")
        session.onSeparator(":")
        assertEquals("привет :", editor.toString())
    }

    @Test
    fun `a colon right after a finished word takes its space`() {
        type("итак ")
        session.onSeparator(":")
        assertEquals("итак:", editor.toString())
    }

    @Test
    fun `an emoji code is neither corrected nor learned (#42)`() {
        val got = ArrayList<CommittedWord>()
        session.onCommitted = { got += it }
        type(":привкт")
        assertEquals("привкт", session.emojiCode)
        type(" ")
        assertEquals(":привкт ", editor.toString())
        type(":привкт.")
        assertEquals(":привкт :привкт.", editor.toString())
        type(" :привкт")
        session.reset() // the cursor moved away from the code
        assertTrue("nothing was journaled: $got", got.isEmpty())
    }

    @Test
    fun `the words of an address are journaled with the address mark, the others without it (#662)`() {
        val got = ArrayList<CommittedWord>()
        session.onCommitted = { got += it }
        type("напиши anna@zorbex.qrnt ок ")
        val marked = got.filter { it.address }.map { it.typed }
        assertTrue("the parts of the address: $got", marked.any { "@" in it } && "qrnt" in marked)
        assertEquals(listOf("напиши", "ок"), got.filter { !it.address }.map { it.typed })
    }

    @Test
    fun `an emoji code left by tapping elsewhere is not learned (#42)`() {
        val got = ArrayList<CommittedWord>()
        session.onCommitted = { got += it }
        type("да :thumbsup")
        // The editor moves the cursor first (here: to the end of other text), then the keyboard resets.
        editor.text.append(" и дальше")
        session.reset()
        assertEquals(listOf("да"), got.map { it.typed })
    }

    @Test
    fun `a colon that took a space gives it back when a code follows (#42)`() {
        type("итак :роз")
        assertEquals("итак :роз", editor.toString())
        assertEquals("роз", session.emojiCode)
    }

    @Test
    fun `picking an emoji replaces the whole code, colon included (#42)`() {
        val got = ArrayList<CommittedWord>()
        session.onCommitted = { got += it }
        type("итак :роз")
        assertTrue(session.replaceEmojiCode("🌹"))
        assertEquals("итак 🌹 ", editor.toString())
        assertEquals("", session.currentWord)
        assertEquals(listOf("итак"), got.map { it.typed })
    }

    @Test
    fun `a colon inside a word or a time starts no code (#42)`() {
        type("да:нет")
        assertEquals(null, session.emojiCode)
        assertFalse(session.replaceEmojiCode("🌹"))
        assertEquals("да:нет", editor.toString())
        session.reset()
        editor.commit(" 10:")
        type("ab")
        assertEquals(null, session.emojiCode)
    }

    /** Keys as the keyboard sends them: letters and '-' build words, anything else is a separator. */
    private fun keys(s: String) {
        for (ch in s) when {
            ch == ' ' -> session.onSpace()
            ch.isLetter() || ch == '-' -> session.onLetter(ch.toString())
            else -> session.onSeparator(ch.toString())
        }
    }

    /** The session's `emoticon` events, by their fields. */
    private fun emoticonEvents(): MutableList<Map<String, Any?>> {
        val events = ArrayList<Map<String, Any?>>()
        session.trace = { event, fields -> if (event == "emoticon") events += fields.toMap() }
        return events
    }

    @Test
    fun `a smiley after a finished word keeps its space (#288)`() {
        listOf("итак :)", "итак ;)", "итак :-)", "итак :'(", "итак :3", "итак :/", "итак ;-)", "итак ;P", "итак :D").forEach { typed ->
            editor.text.setLength(0)
            session.reset()
            keys(typed)
            assertEquals(typed, editor.toString())
        }
    }

    @Test
    fun `a colon or semicolon followed by anything else still takes the space (#288)`() {
        keys("итак :1")
        assertEquals("итак:1", editor.toString())
        editor.text.setLength(0)
        session.reset()
        keys("итак ;да")
        assertEquals("итак; да", editor.toString())
    }

    @Test
    fun `an emoticon typed as a word is neither corrected nor learned (#288)`() {
        val got = ArrayList<CommittedWord>()
        session.onCommitted = { got += it }
        val why = ArrayList<Any?>()
        session.trace = { event, fields -> if (event == "word") why += fields.toMap()["why"] }
        keys("да xD ")
        assertEquals("да xD ", editor.toString())
        assertEquals(listOf("да"), got.map { it.typed })
        assertEquals("emoticon", why.last())
    }

    @Test
    fun `a word's edit count is not worked out on the keyboard thread, only when the event is recorded (#336)`() {
        val fields = ArrayList<Map<String, Any?>>()
        session.trace = { event, f -> if (event == "word") fields += f.toMap() }
        keys("да ")
        // The length is cheap; the edit distance is left to WordFree.extra, which runs only for a recorded event.
        assertEquals(2, fields.last()["len"])
        assertFalse(fields.last().containsKey("edits"))
    }

    @Test
    fun `a tapped emoji replaces only the emoticon, and Delete brings it back (#288)`() {
        val events = emoticonEvents()
        keys("итак :)")
        assertTrue(session.swap(":)", "🙂 ", "", listOf("emoticon" to ":)", "direction" to "to_emoji")))
        assertEquals("итак 🙂 ", editor.toString())
        assertEquals(listOf(mapOf("emoticon" to ":)", "direction" to "to_emoji", "taken" to true)), events)
        backspace()
        assertEquals("итак :)", editor.toString())
        assertEquals(true, events.last()["undone"])
    }

    @Test
    fun `an emoticon ending in letters is swapped with the word being typed (#288)`() {
        keys("итак :D")
        assertEquals("D", session.currentWord)
        assertTrue(session.swap(":D", "😀 ", "", listOf("emoticon" to ":D")))
        assertEquals("итак 😀 ", editor.toString())
        assertEquals("", session.currentWord)
        editor.text.setLength(0)
        keys("xD")
        assertTrue(session.swap("xD", "😆 ", "", listOf("emoticon" to "xD")))
        assertEquals("😆 ", editor.toString())
    }

    @Test
    fun `typing on after a swap keeps it (#288)`() {
        keys("итак :)")
        session.swap(":)", "🙂 ", "", emptyList())
        keys("да")
        backspace()
        assertEquals("итак 🙂 д", editor.toString())
    }

    @Test
    fun `an emoji swaps for its text form, whole, and Delete brings it back (#288)`() {
        editor.commit("ну 🤷🏽‍♂️")
        assertTrue(session.swap("🤷🏽‍♂️", "¯\\_(ツ)_/¯", "", listOf("emoticon" to "¯\\_(ツ)_/¯", "direction" to "to_text")))
        assertEquals("ну ¯\\_(ツ)_/¯", editor.toString())
        backspace()
        assertEquals("ну 🤷🏽‍♂️", editor.toString())
        // With the space the strip put after the emoji: the space stays after the text form.
        editor.text.setLength(0)
        editor.commit("я ❤️ ")
        assertTrue(session.swap("❤️", "<3", " ", emptyList()))
        assertEquals("я <3 ", editor.toString())
        backspace()
        assertEquals("the space that was there stays", "я ❤️ ", editor.toString())
    }

    @Test
    fun `every emoticon of the table is typed as it is, with the English corrector (#288)`() {
        val en = TestData.corrector("en")
        val editor = FakeEditor()
        val session = AutocorrectSession(editor) { en }
        val got = ArrayList<CommittedWord>()
        session.onCommitted = { got += it }
        fun keys(s: String) {
            for (ch in s) when {
                ch == ' ' -> session.onSpace()
                ch.isLetter() || ch == '-' -> session.onLetter(ch.toString())
                else -> session.onSeparator(ch.toString())
            }
        }
        // "ok O:)" must not become "ok I:)", nor "ok o_O" "ok i_I": the letters are kept while the
        // emoticon is still being typed, as well as once it is whole.
        Emoticons.TABLE.flatMap { it.texts }.forEach { text ->
            editor.text.setLength(0)
            session.reset()
            got.clear()
            keys("ok $text ")
            assertEquals(text, "ok $text ", editor.toString())
            assertEquals(text, listOf("ok"), got.map { it.typed })
        }
        // A word before punctuation is still corrected.
        editor.text.setLength(0)
        session.reset()
        keys("ok teh:")
        assertEquals("ok the:", editor.toString())
    }

    @Test
    fun `an emoticon left by moving the cursor is not learned (#288)`() {
        val got = ArrayList<CommittedWord>()
        session.onCommitted = { got += it }
        keys("да xD")
        session.reset() // the keyboard is hidden or the language switched
        assertEquals(listOf("да"), got.map { it.typed })
        keys(" да")
        session.reset()
        assertEquals(listOf("да", "да"), got.map { it.typed })
    }

    @Test
    fun `nothing is swapped once the text before the cursor changed (#288)`() {
        keys("итак :(")
        assertFalse(session.swap(":)", "🙂 ", "", emptyList()))
        assertEquals("итак :(", editor.toString())
    }

    @Test
    fun `punctuation typed in the middle of text keeps the space before the next word`() {
        editor.commit("hello ")
        editor.after = "world"
        type(",")
        assertEquals("hello ,", editor.toString())
    }

    @Test
    fun `a space after a letter gets the auto space back after the comma`() {
        type("да")
        session.reset()
        type(" ,х")
        assertEquals("да, х", editor.toString())
    }

    @Test
    fun `three spaces are left alone`() {
        type("да")
        session.reset()
        type("   .")
        assertEquals("да   .", editor.toString())
    }

    @Test
    fun `no glue where correction is off`() {
        session.correctionEnabled = false
        type("да ,")
        assertEquals("да ,", editor.toString())
    }

    @Test
    fun `a letter right after a comma gets a space first`() {
        type("клавиатура,насколько")
        assertEquals("клавиатура, насколько", editor.toString())
    }

    @Test
    fun `a period between letters stays glued`() {
        type("site.com")
        assertEquals("site.com", editor.toString())
    }

    @Test
    fun `backspace right after a correction restores the typed word and learns it once kept`() {
        ru.personal = PersonalModel("ru").also { it.learnWord(null, "привкт") } // kept in an earlier message (#89)
        type("привкт ")
        assertEquals("привет ", editor.toString())
        backspace()
        assertEquals("привкт", editor.toString())
        assertFalse(ru.isKnown("привкт")) // not yet: the user may still edit it
        type(" привкт ")
        assertEquals("привкт привкт ", editor.toString())
        assertTrue(ru.isKnown("привкт"))
    }

    @Test
    fun `an undo kept is not learned when no earlier message kept the word (#89)`() {
        ru.personal = PersonalModel("ru")
        type("привкт ")
        backspace()
        type(" ")
        assertEquals("привкт ", editor.toString())
        assertFalse(ru.isKnown("привкт"))
    }

    @Test
    fun `backspace into a corrected word picks the whole word up again`() {
        type("клавиаткрв ")
        assertEquals("клавиатура ", editor.toString()) // "клавиатуры" on the phone, with context
        backspace() // undoes the correction
        assertEquals("клавиаткрв", editor.toString())
        backspace()
        assertEquals("клавиаткр", editor.toString())
        assertEquals("клавиаткр", session.currentWord)
        type("а")
        assertEquals("клавиаткра", session.currentWord)
        assertEquals(List(10) { null }, session.currentTouches()) // letters already in the field
        type(" ")
        assertEquals("клавиатура ", editor.toString())
    }

    @Test
    fun `a letter typed right after a word picks the whole word up`() {
        editor.commit("спасиб")
        type("о")
        assertEquals("спасибо", session.currentWord)
        assertEquals("спасибо", editor.toString())
        assertEquals(0, editor.deletions) // marked as composing where it is, not deleted and typed again
        backspace()
        assertEquals("спасиб", editor.toString())
        editor.text.setLength(0)
        session.reset()
        editor.commit("пожлуйст")
        type("а ")
        assertEquals("пожалуйста ", editor.toString())
    }

    @Test
    fun `a word restored by undo stays on the next space and is learned then`() {
        ru.personal = PersonalModel("ru").also { it.learnWord(null, "клавиаткрв") } // kept in an earlier message (#89)
        val undone = ArrayList<Pair<String, String?>>()
        session.onUndone = { restored, learned, _ -> undone += restored to learned }
        type("клавиаткрв ")
        backspace()
        assertFalse(ru.isKnown("клавиаткрв"))
        assertTrue(undone.isEmpty())
        type(" ")
        assertEquals("клавиаткрв ", editor.toString())
        assertTrue(ru.isKnown("клавиаткрв"))
        assertEquals(listOf("клавиаткрв" to "клавиаткрв"), undone)
    }

    @Test
    fun `a word restored by undo and edited at once is corrected and its typo is not learned`() {
        val undone = ArrayList<String>()
        session.onUndone = { restored, _, _ -> undone += restored }
        val got = ArrayList<CommittedWord>()
        session.onCommitted = { got += it }
        type("клавиаткрв ")
        backspace()
        backspace()
        type("а ")
        assertEquals("клавиатура ", editor.toString())
        assertFalse(ru.isKnown("клавиаткрв"))
        assertTrue(undone.isEmpty()) // the correction was not rejected, only edited
        assertEquals("клавиаткра", got.last().typed)
        assertEquals(1, got.last().replaces) // takes the place of the undone correction in the journal
    }

    @Test
    fun `a word with letters right after the cursor is not picked up`() {
        editor.commit("при")
        editor.after = "вет"
        type("в")
        assertEquals("в", session.currentWord)
        backspace()
        backspace()
        assertEquals("пр", editor.toString())
        assertEquals("", session.currentWord)
    }

    @Test
    fun `a word cut off at the start of what the editor returns is not picked up`() {
        editor.commit("а".repeat(60))
        type("б")
        assertEquals("б", session.currentWord)
    }

    @Test
    fun `backspace in a word after an apostrophe deletes one letter as before`() {
        val (editor, session) = typeEnglish("nine o'clock ")
        session.onBackspace { editor.deleteBefore(1) }
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("nine o'cloc", editor.toString())
        assertEquals("", session.currentWord)
    }

    @Test
    fun `undo in a private field restores the word without learning it`() {
        session.learningEnabled = false
        type("спасибл ")
        assertEquals("спасибо ", editor.toString())
        backspace()
        assertEquals("спасибл", editor.toString())
        assertFalse(ru.isKnown("спасибл"))
    }

    @Test
    fun `a cursor move forgets the pending undo`() {
        type("привкт ")
        assertTrue(session.hasPendingEdit)
        session.onCursorMoved()
        assertFalse(session.hasPendingEdit)
        backspace()
        assertEquals("привет", editor.toString())
    }

    @Test
    fun `hebrew words with geresh or gershayim are kept as typed`() {
        val he = TestData.corrector("he")
        val hebrew = AutocorrectSession(editor) { he }
        for (ch in "צה״ל צ׳רלי ") if (ch == ' ') hebrew.onSpace() else hebrew.onLetter(ch.toString())
        assertEquals("צה״ל צ׳רלי ", editor.toString())
    }

    /** Types [s] into a new Hebrew session: the marks `"` and `'` as the separators the keyboard sends, the signs ״ ׳ as letters. */
    private fun typeHebrew(s: String): String {
        val fresh = FakeEditor()
        val he = TestData.corrector("he", withAbbreviations = true)
        val hebrew = AutocorrectSession(fresh) { he }
        for (ch in s) when (ch) {
            ' ' -> hebrew.onSpace()
            '"', '\'' -> hebrew.onSeparator(ch.toString())
            else -> hebrew.onLetter(ch.toString())
        }
        return fresh.toString()
    }

    @Test
    fun `a known Hebrew abbreviation typed with a plain or a typographic mark stays as typed, with or without a prefix`() {
        val abbreviations = TestData.abbreviations("he")
        val prefixes = listOf("", "ו", "ה", "ב", "ל", "מ", "ש", "כ")
        val failures = ArrayList<String>()
        for (entry in abbreviations.entries) for (prefix in prefixes) for (mark in listOf("\"", "״")) {
            val typed = prefix + entry.form.replace("״", mark)
            val got = typeHebrew("$typed ")
            if (got != "$typed ") failures += "$typed -> $got"
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `a known Hebrew short form typed with a geresh stays as typed, with or without a prefix`() {
        val abbreviations = TestData.abbreviations("he")
        val failures = ArrayList<String>()
        for (entry in abbreviations.shortForms) for (prefix in listOf("", "ל", "ב", "ה")) for (mark in listOf("'", "׳")) {
            val typed = prefix + entry.form.trimEnd('.') + mark
            val got = typeHebrew("$typed ")
            if (got != "$typed ") failures += "$typed -> $got"
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `a real closing quote or geresh after a Hebrew word still lets the word be corrected`() {
        assertEquals("\"שלום\" ", typeHebrew("\"שלומ\" "))
        assertEquals("שלום' ", typeHebrew("שלומ' "))
        assertEquals("שלום\" ", typeHebrew("שלומ\" "))
    }

    @Test
    fun `a Hebrew abbreviation the list lacks is one word around its plain quote, neither part corrected`() {
        for (typed in listOf("ק\"מ", "ס\"מ", "מ\"מ", "קמ\"ר", "הרמב\"ם")) assertEquals("$typed ", typeHebrew("$typed "))
    }

    @Test
    fun `an English word typed right after a Hebrew closing quote is corrected (#873)`() {
        val fresh = FakeEditor()
        fresh.commit("\"שלום\"")
        val en = TestData.corrector("en")
        val english = AutocorrectSession(fresh) { en }
        for (ch in "teh") english.onLetter(ch.toString())
        english.onSpace()
        assertEquals("\"שלום\"the ", fresh.toString())
    }

    @Test
    fun `an apostrophe after a Russian short form is no geresh (#873)`() {
        val ru = TestData.corrector("ru", withAbbreviations = true)
        assertFalse(ru.keepsAtGeresh("др'"))
        val fresh = FakeEditor()
        val russian = AutocorrectSession(fresh) { ru }
        for (ch in "др") russian.onLetter(ch.toString())
        russian.onSeparator("'")
        russian.onSpace()
        assertNotEquals("др' ", fresh.toString())
    }

    @Test
    fun `a single Hebrew letter with a geresh stays as typed`() {
        for (typed in listOf("מ'", "כ'")) assertEquals("$typed ", typeHebrew("$typed "))
    }

    @Test
    fun `a long-press letter with a stress mark or dagesh stays inside the word, kept as typed`() {
        val ru = TestData.corrector("ru")
        val russian = AutocorrectSession(editor) { ru }
        for (part in listOf("з", "а́", "м", "о", "к")) russian.onLetter(part)
        russian.onSpace()
        val he = TestData.corrector("he")
        val hebrew = AutocorrectSession(editor) { he }
        for (part in listOf("ש", "בּ", "ת")) hebrew.onLetter(part)
        hebrew.onSpace()
        assertEquals("за́мок שבּת ", editor.toString())
    }

    @Test
    fun `stress and dagesh marks are word characters`() {
        assertTrue(AutocorrectSession.isWordChar('́'))
        assertTrue(AutocorrectSession.isWordChar('ּ'))
        assertTrue(AutocorrectSession.isWordChar('׳'))
        assertFalse(AutocorrectSession.isWordChar(','))
        assertEquals(listOf("за́мок"), FinalEditLearner.tokens("За́мок."))
    }

    @Test
    fun `backspace without a pending correction deletes one character`() {
        type("да ")
        backspace()
        assertEquals("да", editor.toString())
        backspace()
        assertEquals("д", editor.toString())
    }

    @Test
    fun `backspace while typing edits the composing word`() {
        type("прив")
        backspace()
        assertEquals("при", editor.toString())
        assertEquals("при", session.currentWord)
    }

    @Test
    fun `an accidental space inside a word is merged and can be undone`() {
        type("пр ивет ")
        assertEquals("привет ", editor.toString())
        backspace()
        assertEquals("пр ивет", editor.toString())
    }

    @Test
    fun `an accidental space merged in a word typed in two alphabets is undone to the very letters typed`() {
        session.script = Character.UnicodeScript.CYRILLIC
        // "пр" with a Latin "p" (U+0070): checked as Russian "пр", merged into "привет".
        type("пp ивет ")
        assertEquals("привет ", editor.toString())
        backspace()
        assertEquals("the letters as typed, the Latin \"p\" with them", "пp ивет", editor.toString())
        // The last part too, still composing as typed: "ивeт" with a Latin "e" (U+0065).
        editor.text.setLength(0)
        session.reset()
        type("пр ивeт ")
        assertEquals("привет ", editor.toString())
        backspace()
        assertEquals("пр ивeт", editor.toString())
    }

    @Test
    fun `a late correction of a word before the last is taken back by the toolbar as typed (#381)`() {
        val en = TestData.corrector("en")
        var ready: com.github.dm17ryk.smartaikeyboard.engine.Corrector? = null
        val editor = FakeEditor()
        val session = AutocorrectSession(editor) { ready }
        session.script = Character.UnicodeScript.LATIN
        // "teh" with a Russian "е" (U+0435), then "cat", typed while the corrector loads.
        for (ch in "tеh cat ") if (ch == ' ') session.onSpace() else session.onLetter(ch.toString())
        assertEquals("teh cat ", editor.toString())
        ready = en
        session.onCorrectorReady()
        assertEquals("the cat ", editor.toString())
        assertEquals("the toolbar's Undo puts back the words as typed", "the cat " to "tеh cat", session.correctionToTakeBack)
        // Backspace deletes as always: only a correction of the last word is Backspace's to take back.
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("the cat", editor.toString())
    }

    @Test
    fun `a word corrected once the corrector loaded is undone to the very letters typed (#381)`() {
        val en = TestData.corrector("en")
        var ready: com.github.dm17ryk.smartaikeyboard.engine.Corrector? = null
        val editor = FakeEditor()
        val session = AutocorrectSession(editor) { ready }
        session.script = Character.UnicodeScript.LATIN
        // "teh" with a Russian "е" (U+0435), typed while the corrector loads: it goes in as Latin "teh".
        for (ch in "a tеh ") if (ch == ' ') session.onSpace() else session.onLetter(ch.toString())
        assertEquals("a teh ", editor.toString())
        ready = en
        var now = 0L
        session.clock = { now }
        session.onCorrectorReady()
        now += 1500
        assertEquals("a the ", editor.toString())
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("the letters as typed, the Russian \"е\" with them", "a tеh", editor.toString())
    }

    @Test
    fun `space pressed instead of a letter above it is undone`() {
        type("бол шое спаси о по ню ")
        assertEquals("большое спасибо помню ", editor.toString())
    }

    @Test
    fun `a split word is joined in the middle of a sentence too`() {
        type("привет бол шое спаси о ")
        assertEquals("привет большое спасибо ", editor.toString())
    }

    @Test
    fun `two accidental spaces in one word are undone`() {
        type("при в ет ")
        assertEquals("привет ", editor.toString())
    }

    @Test
    fun `a space typed for a letter is merged when the word has one more slip, and undone to the pieces typed (#499)`() {
        type("ан мауия ")
        assertEquals("анимация ", editor.toString())
        backspace()
        assertEquals("ан мауия", editor.toString())
    }

    @Test
    fun `merges with nothing else wrong still work (#499)`() {
        type("в егда о крытия шр фты ")
        assertEquals("всегда открытия шрифты ", editor.toString())
    }

    @Test
    fun `a merge starts from the correction already made to its first piece (#507)`() {
        type("Но ро")
        type(" ")
        assertEquals("the first piece is corrected on its own", "Но по ", editor.toString())
        type("ом ")
        assertEquals("Но потом ", editor.toString())
        backspace()
        assertEquals("undo puts back the pieces as typed", "Но ро ом", editor.toString())
    }

    @Test
    fun `a word stays apart from the fragments after it that make a word of their own (#109)`() {
        val en = TestData.corrector("en")
        val english = FakeEditor()
        val session = AutocorrectSession(english) { en }
        for (ch in "No o e ") if (ch == ' ') session.onSpace() else session.onLetter(ch.toString())
        assertEquals("No one ", english.toString())
    }

    @Test
    fun `the space bar's touch point is kept with the word it ends (#304)`() {
        val first = Touch(0.4f, -0.6f)
        val second = Touch(-1.1f, 0.2f)
        fun word(w: String) = w.forEach { session.onLetter(it.toString()) }
        word("мама")
        session.onSpace(first)
        word("мыла")
        session.onSpace(second)
        assertEquals("мама мыла ", editor.toString())
        assertEquals(listOf(first, second), session.previousSpaceTouches())
        word("раму")
        session.onSpace() // a space without a touch
        assertEquals(listOf(second, null), session.previousSpaceTouches())
    }

    @Test
    fun `a space with a touch commits exactly what one without does (#304)`() {
        val texts = mapOf(
            "ru" to listOf("при в ет как дела ", "мне на до идти ", "првиет друг ", "бол шое спасибо "),
            "en" to listOf("a e ", "No o e ", "you r house ", "teh cat sat "),
            "he" to listOf("א מה שלום ", "של ום לך "),
        )
        val touches = listOf(Touch(0f, 0f), Touch(0.3f, -0.7f), Touch(-2f, 0.4f))
        for ((lang, lines) in texts) {
            val corrector = TestData.corrector(lang)
            for (line in lines) {
                fun typeWith(touch: (Int) -> Touch?): String {
                    val out = FakeEditor()
                    val s = AutocorrectSession(out) { corrector }
                    var spaces = 0
                    for (ch in line) if (ch == ' ') s.onSpace(touch(spaces++)) else s.onLetter(ch.toString())
                    return out.toString()
                }
                assertEquals("$lang: $line", typeWith { null }, typeWith { touches[it % touches.size] })
            }
        }
    }

    @Test
    fun `context decides when both halves are words`() {
        type("мне на до идти ")
        assertEquals("мне надо идти ", editor.toString())
    }

    @Test
    fun `real two-word phrases are not joined`() {
        type("и так ясно, так же как дела ")
        assertEquals("и так ясно, так же как дела ", editor.toString())
    }

    @Test
    fun `a word glued to an apostrophe is not merged with the next one`() {
        val en = FakeEditor()
        val s = AutocorrectSession(en) { TestData.corrector("en") }
        for (ch in "didn't he know ") when (ch) {
            ' ' -> s.onSpace()
            '\'' -> s.onSeparator("'")
            else -> s.onLetter(ch.toString())
        }
        assertEquals("didn't he know ", en.toString())
    }

    private val english by lazy { TestData.corrector("en") }

    private fun typeEnglish(s: String): Pair<FakeEditor, AutocorrectSession> {
        val en = FakeEditor()
        val session = AutocorrectSession(en) { english }
        for (ch in s) when (ch) {
            ' ' -> session.onSpace()
            '\'', '’', '.', ',' -> session.onSeparator(ch.toString())
            else -> session.onLetter(ch.toString())
        }
        return en to session
    }

    @Test
    fun `a word before an apostrophe is kept when a whole word follows`() {
        assertEquals("nine o'clock, y'all ", typeEnglish("nine o'clock, y'all ").first.toString())
    }

    @Test
    fun `a word before an apostrophe is corrected when a contraction ending follows`() {
        assertEquals("i'm here ", typeEnglish("o'm here ").first.toString())
        assertEquals("i’ve ", typeEnglish("o’ve ").first.toString())
        assertEquals("the dogs' ", typeEnglish("the dpgs' ").first.toString())
    }

    @Test
    fun `a Hebrew word the list has with its apostrophe is left as typed, its head is not put right (761)`() {
        val hebrew = TestData.corrector("he")
        // "ריצ" alone is put right ("ריץ"); the whole word with its geresh is a word of the list.
        for (word in listOf("ריצ'רד", "הצ'ק", "רייצ'ל", "צ'יפס", "ג'ינס", "ג'ירפה", "צ'כיה")) {
            if (!hebrew.isListedWhole(word)) continue
            val editor = FakeEditor()
            val session = AutocorrectSession(editor) { hebrew }
            for (ch in "$word ") when (ch) {
                ' ' -> session.onSpace()
                '\'' -> session.onSeparator("'")
                else -> session.onLetter(ch.toString())
            }
            assertEquals(word, "$word ", editor.toString())
        }
        assertTrue("a word of the issue is in the list", hebrew.isListedWhole("צ'יפס"))
    }

    @Test
    fun `backspace right after a contraction correction restores what was typed`() {
        val (editor, session) = typeEnglish("o'm ")
        assertEquals("i'm ", editor.toString())
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("o'm", editor.toString())
    }

    @Test
    fun `fixing the letters after an apostrophe keeps the waiting correction`() {
        val (editor, session) = typeEnglish("o'mm")
        assertTrue(session.hasPendingEdit)
        session.onBackspace { editor.deleteBefore(1) }
        session.onSpace()
        assertEquals("i'm ", editor.toString())
    }

    @Test
    fun `letters typed right after existing letters are not corrected on their own`() {
        val en = FakeEditor()
        val s = AutocorrectSession(en) { TestData.corrector("en") }
        for (ch in "an ") if (ch == ' ') s.onSpace() else s.onLetter(ch.toString())
        s.onBackspace { en.deleteBefore(1) }
        for (ch in "ything ") if (ch == ' ') s.onSpace() else s.onLetter(ch.toString())
        assertEquals("anything ", en.toString())
    }

    @Test
    fun `nothing is corrected when correction is disabled`() {
        session.correctionEnabled = false
        type("привкт пр ивет ")
        assertEquals("привкт пр ивет ", editor.toString())
    }

    @Test
    fun `the previous word is read from the editor`() {
        val start = com.github.dm17ryk.smartaikeyboard.engine.BigramModel.START
        assertEquals(start, AutocorrectSession.previousWordOf("", atFieldStart = true))
        assertEquals(start, AutocorrectSession.previousWordOf("Привет. ", atFieldStart = true))
        assertEquals(start, AutocorrectSession.previousWordOf("ок!\n", atFieldStart = true))
        assertEquals("всем", AutocorrectSession.previousWordOf("привет всем ", atFieldStart = true))
        assertEquals("всем", AutocorrectSession.previousWordOf("всем ", atFieldStart = true))
        assertEquals(null, AutocorrectSession.previousWordOf("всем ", atFieldStart = false)) // may be cut off
        assertEquals(null, AutocorrectSession.previousWordOf("в 12 ", atFieldStart = true))
        assertEquals(null, AutocorrectSession.previousWordOf("   ", atFieldStart = false))
    }

    @Test
    fun `the last letters of an address are no previous word (#662)`() {
        // The words after "write anna@zorbex.qrnt " have no "qrnt" as context, so the debug log never carries it.
        listOf("write anna@zorbex.qrnt ", "anna@zorbex.qrnt", "mail an_na＠zor。bex ", "(anna@zorbex.qrnt) ", "anna@ ").forEach {
            assertEquals(it, null, AutocorrectSession.previousWordOf(it, atFieldStart = true))
        }
        // A mention is no address: the word before stays context.
        assertEquals("bob", AutocorrectSession.previousWordOf("hi @bob ", atFieldStart = true))
        // A sentence that ends right after an address still ends: the address check is behind the sentence-end rules.
        val start = com.github.dm17ryk.smartaikeyboard.engine.BigramModel.START
        assertEquals(start, AutocorrectSession.previousWordOf("mail me@x.com. ", atFieldStart = true))
        assertEquals(start, AutocorrectSession.previousWordOf("mail me@x.com! ", atFieldStart = true))
    }

    @Test
    fun `a sentence starts where auto caps starts one (#605)`() {
        val start = com.github.dm17ryk.smartaikeyboard.engine.BigramModel.START
        // Behind the marks of a quote, auto caps starts a sentence: so does the context.
        assertEquals(start, AutocorrectSession.previousWordOf("Да. \"", atFieldStart = true))
        assertEquals(start, AutocorrectSession.previousWordOf("Да.) ", atFieldStart = true))
        // Every period ends a sentence for the context, as in the text it learned from, also where
        // auto caps starts none: an ellipsis, a domain's last period, an abbreviation's.
        assertEquals(start, AutocorrectSession.previousWordOf("Wait... ", atFieldStart = true))
        assertEquals(start, AutocorrectSession.previousWordOf("Visit example.com. ", atFieldStart = true))
        assertEquals(start, AutocorrectSession.previousWordOf("e.g. ", atFieldStart = true))
        assertEquals(start, AutocorrectSession.previousWordOf("это т.е. ", atFieldStart = true))
        // A period with no space yet still ends a sentence, as before.
        assertEquals(start, AutocorrectSession.previousWordOf("Да.", atFieldStart = true))
    }

    /** A session with the abbreviations on, or off, its editor holding [before] already, with the user's [personal] model. */
    private fun abbreviationSession(
        lang: String,
        before: String,
        abbreviations: Boolean = true,
        personal: com.github.dm17ryk.smartaikeyboard.engine.PersonalModel? = null,
    ): Pair<FakeEditor, AutocorrectSession> {
        val corrector = TestData.corrector(lang, withAbbreviations = abbreviations).also { it.personal = personal }
        val editor = FakeEditor().apply { commit(before) }
        return editor to AutocorrectSession(editor) { corrector }
    }

    /** Types [s]; with [autoCapital] auto caps put in the capital of its first letter. */
    private fun typeInto(session: AutocorrectSession, s: String, autoCapital: Boolean = false) {
        s.forEachIndexed { i, ch ->
            if (ch == ' ') session.onSpace() else session.onLetter(ch.toString(), autoCapital = autoCapital && i == 0)
        }
    }

    @Test
    fun `a word after an ellipsis or a domain is still corrected at a sentence start (#605)`() {
        for (abbreviations in listOf(false, true)) {
            for (before in listOf("Wait... ", "Visit example.com. ")) {
                val (editor, session) = abbreviationSession("en", before, abbreviations)
                typeInto(session, "yhe ")
                assertEquals("abbreviations $abbreviations", "${before}the ", editor.toString())
            }
        }
    }

    @Test
    fun `a word auto caps capitalised behind a quote is at a sentence start (#605)`() {
        val (editor, session) = abbreviationSession("en", "Hi. \"")
        typeInto(session, "Un ", autoCapital = true)
        assertEquals("Hi. \"In ", editor.toString())
        // With the user's Shift it is the abbreviation: the rule above, not the context alone, made "In".
        val (manual, manualSession) = abbreviationSession("en", "Hi. \"")
        typeInto(manualSession, "Un ")
        assertEquals("Hi. \"UN ", manual.toString())
    }

    @Test
    fun `a capital after an abbreviation's period is the user's own (#605)`() {
        // Auto caps starts no sentence after "e.g.": the capital came from the user's Shift.
        val (editor, session) = abbreviationSession("en", "e.g. ")
        typeInto(session, "Un ")
        assertEquals("e.g. UN ", editor.toString())
        // A field that capitalises every word gets one from auto caps there too: no sentence's.
        for (before in listOf("e.g. ", "Wait... ")) {
            val (words, wordsSession) = abbreviationSession("en", before)
            typeInto(wordsSession, "Un ", autoCapital = true)
            assertEquals("${before}UN ", words.toString())
        }
    }

    @Test
    fun `only a capital auto caps put in gives way to the word at a sentence start (#605)`() {
        val (auto, autoSession) = abbreviationSession("en", "")
        typeInto(autoSession, "Un ", autoCapital = true)
        assertEquals("In ", auto.toString())
        // Typed with Shift, at the start of the field, "Un" is the abbreviation.
        val (manual, manualSession) = abbreviationSession("en", "")
        typeInto(manualSession, "Un ")
        assertEquals("UN ", manual.toString())
        // A capital of the sentence is the first letter's alone: one typed later is the user's.
        val (later, laterSession) = abbreviationSession("en", "")
        laterSession.onLetter("U")
        laterSession.onLetter("n", autoCapital = true)
        laterSession.onSpace()
        assertEquals("UN ", later.toString())
    }

    @Test
    fun `after a learned fix a short abbreviation does not replace a word mid-sentence (#615)`() {
        // One fix of "тв" to "ты" by hand: the corrector picks "ты" after "что" but holds it back (#498).
        fun learned() = com.github.dm17ryk.smartaikeyboard.engine.PersonalModel("ru").apply { learnFix("тв", "ты") }
        val (editor, session) = abbreviationSession("ru", "Я знаю, что ", personal = learned())
        typeInto(session, "тв ")
        assertEquals("Я знаю, что тв ", editor.toString())
        // Typed in capitals, it is the abbreviation.
        val (caps, capsSession) = abbreviationSession("ru", "Я знаю, что ", personal = learned())
        typeInto(capsSession, "ТВ ")
        assertEquals("Я знаю, что ТВ ", caps.toString())
    }

    @Test
    fun `the session passes the previous word to the corrector`() {
        type("всем прив")
        assertEquals("всем", session.contextWord())
        session.reset()
        type(". Прив")
        assertEquals(com.github.dm17ryk.smartaikeyboard.engine.BigramModel.START, session.contextWord())
    }

    @Test
    fun `a picked suggestion replaces the word being typed`() {
        type("спаси")
        session.pick("спасибо")
        assertEquals("спасибо ", editor.toString())
    }
}
