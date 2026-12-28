package com.github.dm17ryk.smartaikeyboard.ime

import android.text.InputType
import com.github.dm17ryk.smartaikeyboard.debug.LogMask
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An e-mail address or a link typed in an ordinary text field (a web page's text box) is never
 * auto-corrected (#411): neither the word before "@", nor the word before a period a letter follows,
 * nor any word glued after an "@", a "://" or a period between letters. Sentence ends are corrected
 * as before. The same in every language.
 */
class AddressSessionTest {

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
        override fun textAfter(count: Int): CharSequence = ""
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

    private val en = TestData.corrector("en")
    private val ru = TestData.corrector("ru")
    private val he = TestData.corrector("he")

    /** Types [text] into [session], key by key, as the keyboard sends it: letters, Space, everything else a separator. */
    private fun typeInto(session: AutocorrectSession, text: String) {
        for (ch in text) when {
            ch == ' ' -> session.onSpace()
            ch.isLetter() -> session.onLetter(ch.toString())
            else -> session.onSeparator(ch.toString())
        }
    }

    /** Types [text] into a fresh session over [c]; returns what the editor holds. */
    private fun type(c: Corrector, text: String): String {
        val editor = Editor()
        typeInto(AutocorrectSession(editor) { c }, text)
        return editor.toString()
    }

    /** What the keyboard makes of [typo] typed as a word of its own and finished by Space. */
    private fun fixed(c: Corrector, typo: String): String = type(c, "$typo ").trimEnd()

    /**
     * Four of [typos] the keyboard does correct as words of their own, at a space and at a period, so a
     * test that keeps them as typed proves the keeping.
     */
    private fun corrected(c: Corrector, typos: List<String>): List<String> {
        val found = typos.filter { fixed(c, it) != it && type(c, "$it.") != "$it." }
        assertTrue("too few typos the corrector changes: $found", found.size >= PARTS)
        return found.take(PARTS)
    }

    private val languages = listOf(en to EN_TYPOS, ru to RU_TYPOS, he to HE_TYPOS)

    @Test
    fun `an e-mail address in a text field is committed exactly as typed (#411)`() {
        for ((c, typos) in languages) {
            val (user, part, host, domain) = corrected(c, typos)
            val address = "$user.$part@$host.$domain"
            assertEquals("$address ", type(c, "$address "))
            assertEquals(address, type(c, address))
            // Typed in the middle of a sentence, after ordinary words.
            val sentence = type(c, "${typos.last()} $address ")
            assertTrue(sentence, sentence.endsWith(" $address "))
        }
    }

    @Test
    fun `a link in a text field is committed exactly as typed (#411)`() {
        for ((c, typos) in languages) {
            val (scheme, host, domain, path) = corrected(c, typos)
            for (link in listOf("$scheme://$host.$domain/$path", "www.$host.$domain", "$host.$domain/$path")) {
                assertEquals("$link ", type(c, "$link "))
            }
        }
    }

    @Test
    fun `a sentence end is still corrected`() {
        for ((c, typos) in languages) {
            val (first, second) = corrected(c, typos)
            val (a, b) = fixed(c, first) to fixed(c, second)
            assertEquals("$a. $b ", type(c, "$first. $second "))
            assertEquals("$a.", type(c, "$first."))
            assertEquals("$a. ", type(c, "$first. "))
        }
    }

    @Test
    fun `an abbreviation keeps its letters`() {
        // "e.g", "т.е": the period comes right before a letter, so the word before it is put back as typed.
        val (typo) = corrected(en, EN_TYPOS)
        assertEquals("$typo.x ", type(en, "$typo.x "))
        val (ruTypo) = corrected(ru, RU_TYPOS)
        // With its own period: one Cyrillic letter ended by Space was a slip next to the period (#774).
        assertEquals("$ruTypo.е. ", type(ru, "$ruTypo.е. "))
    }

    @Test
    fun `the strip offers no correction inside an address`() {
        // LlmKeyboardService.renderSuggestions shows session.correctionOnSpace in the middle slot.
        val (user, host) = corrected(en, EN_TYPOS)
        for ((text, inAddress) in listOf("$user@$host" to true, "$user.$host" to true, "$user $host" to false)) {
            val session = AutocorrectSession(Editor()) { en }
            typeInto(session, text)
            val result = en.correct(session.unmixed(session.currentWord), session.contextWord(), session.currentTouches())
            val onStrip = session.correctionOnSpace(result)
            if (inAddress) {
                assertNotNull("the corrector would change it: $text", result.autoCorrection)
                assertNull(text, onStrip)
            } else {
                assertEquals(text, result.autoCorrection, onStrip)
            }
        }
    }

    @Test
    fun `the debug log and the learner see an address word kept as typed`() {
        val (user, part, host) = corrected(en, EN_TYPOS)
        val editor = Editor()
        val session = AutocorrectSession(editor) { en }
        val events = ArrayList<Pair<String, Map<String, Any?>>>()
        val committed = ArrayList<CommittedWord>()
        session.trace = { event, fields -> events += event to fields.toMap() }
        session.onCommitted = { committed += it }
        typeInto(session, "$user.$part@$host ")
        assertEquals("$user.$part@$host ", editor.toString())
        // The first part was corrected at its period, then put back when a letter came: logged by its number only.
        val first = events.first { it.first == "word" }.second
        assertEquals(true, first["corrected"])
        assertEquals(listOf(mapOf("n" to first["n"])), events.filter { it.first == "address_kept" }.map { it.second })
        // The parts after it were never checked.
        val rest = events.filter { it.first == "word" }.drop(1).map { it.second }
        assertEquals(listOf("address", "address"), rest.map { it["why"] })
        assertTrue(rest.none { it["corrected"] == true || it["checked"] == true })
        // The learner's journal ends with every part as typed: the restored one replaces its corrected entry.
        assertTrue(committed[0].corrected)
        assertEquals(listOf(user, part, host), committed.drop(1).map { it.committed })
        assertEquals(listOf(1, 0, 0), committed.drop(1).map { it.replaces })
        assertFalse(committed.drop(1).any { it.corrected })
    }

    /** Types [text] into a fresh session over [c]: the `word` events and the learner's journal. */
    private fun typeLogged(c: Corrector, text: String): Pair<List<Map<String, Any?>>, List<CommittedWord>> {
        val session = AutocorrectSession(Editor()) { c }
        val events = ArrayList<Map<String, Any?>>()
        val committed = ArrayList<CommittedWord>()
        session.trace = { event, fields -> if (event == "word") events += fields.toMap() }
        session.onCommitted = { committed += it }
        typeInto(session, text)
        return events to committed
    }

    @Test
    fun `after a fullwidth or a small at sign the domain is kept as typed and its words carry the mark (#742)`() {
        val (user, host, domain) = corrected(en, EN_TYPOS)
        for (at in listOf("＠", "﹫")) {
            val address = "$user$at$host.$domain"
            assertEquals("$address ", type(en, "$address "))
            val (events, committed) = typeLogged(en, "$address ")
            assertEquals(at, listOf(true, true, true), committed.map { it.address })
            assertEquals(at, listOf(true, true, true), events.map { it[LogMask.AD_FIELD] == true })
        }
    }

    @Test
    fun `the words of a local part put back at a period carry the mark too (#742)`() {
        val (user, part, host) = corrected(en, EN_TYPOS)
        val (events, committed) = typeLogged(en, "$user.$part@$host ")
        // The first entry is the correction at the period, replaced by the word as typed when the letter came.
        assertEquals(listOf(user, part, host), committed.drop(1).map { it.committed })
        assertTrue("every word of the address: $committed", committed.drop(1).all { it.address })
        // The word events of the parts after the period: the one before the at sign and the domain's.
        assertEquals(listOf(false, true, true), events.map { it[LogMask.AD_FIELD] == true })
    }

    @Test
    fun `a link, an abbreviation and a mention are kept as typed but are no e-mail address for the log (#742)`() {
        val (host, domain, name) = corrected(en, EN_TYPOS)
        for (text in listOf("www.$host.$domain ", "@$name ", "e.g ")) {
            val (events, _) = typeLogged(en, text)
            assertTrue(text, events.isNotEmpty())
            assertFalse("$text: $events", events.any { it[LogMask.AD_FIELD] == true })
        }
        val (events, _) = typeLogged(en, "www.$host.$domain ")
        assertEquals("the words of a link are not checked", "address", events.last()["why"])
    }

    @Test
    fun `a contraction that goes on into an address carries the mark (#742)`() {
        val (_, committed) = typeLogged(en, "o'm@zorbex ")
        val contraction = committed.firstOrNull { it.typed == "o" && it.corrected }
        assertNotNull("the contraction was made: $committed", contraction)
        assertTrue(contraction!!.address)
    }

    @Test
    fun `Backspace after the first part of an address gives the correction back, then works as after the period`() {
        // The letter after the period deleted again: the text is no address, and the correction is back
        // (#774). The next Backspace does what it does right after the period.
        val (user) = corrected(en, EN_TYPOS)
        val editor = Editor()
        val session = AutocorrectSession(editor) { en }
        typeInto(session, "$user.x")
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("${fixed(en, user)}.", editor.toString())
        session.onBackspace { editor.deleteBefore(1) }
        val plain = Editor()
        val after = AutocorrectSession(plain) { en }
        typeInto(after, "$user.")
        after.onBackspace { plain.deleteBefore(1) }
        assertEquals(plain.toString(), editor.toString())
    }

    @Test
    fun `the text before a word tells an address by its shape, in any alphabet`() {
        for (head in listOf("name.", "x@", "@", "x＠", "x﹫", "＠", "https://", "www.", "host.com/", "e.", "т.", "ש.", "a1.", "site2.", "v1.2")) {
            assertTrue(head, AutocorrectSession.isAddressHead(head))
        }
        for (head in listOf("", ".", "3.", "1.", "3.5", "...", "word...", "word,", "(", "\"", "word-", "100%")) {
            assertFalse(head, AutocorrectSession.isAddressHead(head))
        }
    }

    @Test
    fun `fields for e-mail addresses and links are typed exactly as pressed`() {
        val text = InputType.TYPE_CLASS_TEXT
        for (variation in listOf(
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_PASSWORD,
        )) {
            assertFalse("variation $variation", FieldPrivacy.allowsCorrection(text or variation))
            assertFalse("with auto-correct $variation", FieldPrivacy.allowsCorrection(text or variation or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT))
        }
        // The field of #411: a web page's text box asking for auto-correction. Its addresses are told by their shape.
        val webEdit = text or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        assertTrue(FieldPrivacy.allowsCorrection(webEdit))
        assertTrue(FieldPrivacy.allowsCorrection(text))
        assertFalse(FieldPrivacy.allowsCorrection(InputType.TYPE_CLASS_NUMBER))
        assertFalse(FieldPrivacy.allowsCorrection(text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        assertNotEquals(webEdit and InputType.TYPE_MASK_VARIATION, InputType.TYPE_TEXT_VARIATION_URI)
    }

    private companion object {
        /** How many corrected typos an address or link of the tests is built of. */
        const val PARTS = 4
        val EN_TYPOS = listOf(
            "teh", "wrold", "helo", "becuase", "thnaks", "pleese", "exmaple", "frined", "agian", "tomorow", "recieve",
        )
        val RU_TYPOS = listOf(
            "привкт", "пожлуйста", "спасибл", "хорощо", "сегодян", "работв", "друщья", "почат", "пливет", "здраствуйте",
        )
        val HE_TYPOS = listOf(
            "שלמו", "תדוה", "בבקשח", "עכשוי", "אנחנר", "היוי", "חברמ", "ילדיפ", "מחרת", "תודב", "שלוח", "אנחמו",
        )
    }
}
