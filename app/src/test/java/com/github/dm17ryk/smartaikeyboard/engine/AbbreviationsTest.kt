package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.ime.AutocorrectSession
import com.github.dm17ryk.smartaikeyboard.ime.TextTarget
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AbbreviationsTest {

    private val en = TestData.corrector("en", withAbbreviations = true)
    private val ru = TestData.corrector("ru", withAbbreviations = true)
    private val he = TestData.corrector("he", withAbbreviations = true)

    @Test
    fun `a Hebrew abbreviation written with the plain mark is as known as with the gershayim`() {
        val failures = ArrayList<String>()
        for (entry in TestData.abbreviations("he").entries) for (prefix in listOf("", "ב", "ל")) {
            for (mark in listOf("\"", "״")) {
                val typed = prefix + entry.form.replace("״", mark)
                if (prefix.isNotEmpty() && entry.ambiguous) continue
                val r = he.correct(typed, "אחרי")
                // The word may be written with the sign of the list ("צה"ל" -> "צה״ל"), never another word.
                if (r.autoCorrection != null && !Abbreviations.sameWritten(r.autoCorrection!!, typed)) failures += "$typed -> ${r.autoCorrection}"
            }
        }
        assertEquals(emptyList<String>(), failures)
        assertTrue(he.opensAbbreviation("צה"))
        assertTrue(he.opensAbbreviation("בצה"))
        assertTrue(!he.opensAbbreviation("שלומ"))
    }

    @Test
    fun `every list loads`() {
        for (lang in listOf("en", "ru", "he")) assertTrue(lang, TestData.abbreviations(lang).size >= 20)
    }

    /**
     * Entries put in by themselves whose typed form is also a dictionary word ("ран", the genitive of
     * "рана", is not "РАН"). Each was checked by hand: the abbreviation is what people mean, or the
     * word is too rare to matter. Any other such entry must be marked " ?" in its list.
     */
    private val reviewedDictionaryWords = mapOf(
        // The dictionaries were built from lowercased text, so they hold many abbreviations too.
        "en" to setOf(
            "usa", "uk", "eu", "un", "nyc", "nasa", "fbi", "cia", "nsa", "nato", "bbc", "cnn", "nba", "nfl",
            "nhl", "mlb", "fifa", "uefa", "unesco", "unicef", "ibm", "bmw", "ngo", "ai", "api", "url", "html",
            "pdf", "usb", "gps", "cpu", "gpu", "sms", "vpn", "dvd", "tv", "pc", "ceo", "cfo", "mba", "phd", "cv",
            "vip", "fyi", "asap", "diy", "eta", "atm", "gdp", "dna", "rna", "hiv", "ufo", "lgbt", "iq",
            // Terms added to the dictionary for #195.
            "gpt", "llm", "ios", "sql", "css", "json", "apk",
        ),
        "ru" to setOf(
            "сша", "рф", "ссср", "ес", "оон", "нато", "цру", "фбр", "кгб", "фсб", "мвд", "мчс", "мид", "омон",
            "мвф", "инн", "гост", "загс", "ии", "пк", "тв", "сми", "смс", "днк", "ввп", "ввс", "дтп", "чп",
        ),
        // עי (a heap of ruins) is far rarer than ע״י.
        "he" to setOf("תז", "עי"),
    )

    @Test
    fun `an entry that is also a dictionary word is marked ambiguous unless reviewed`() {
        val clashing = reviewedDictionaryWords.keys.associateWith { lang ->
            val lexicon = TestData.lexicon(lang)
            val abbreviations = TestData.abbreviations(lang)
            abbreviations.entries
                .filter { !it.ambiguous && lexicon.contains(abbreviations.keyOf(it.form)) }
                .map { abbreviations.keyOf(it.form) }
                .toSet()
        }
        assertEquals(reviewedDictionaryWords, clashing)
    }

    @Test
    fun `every hebrew form has gershayim before its last letter`() {
        val file = File(TestData.resourceDir.parentFile.parentFile, "main/assets/abbrev/he.txt")
        val forms = file.readLines(Charsets.UTF_8)
            .map { it.substringBefore('#').trim() }
            .filter { it.isNotEmpty() }
            .map { it.split(' ')[0] }
            // A short form is written with its period instead ("עמ.", #795).
            .filterNot { it.endsWith('.') }
        assertTrue(forms.size >= 20)
        for (form in forms) assertEquals(form, '״', form[form.length - 2])
    }

    @Test
    fun `english abbreviations are put in capitals`() {
        assertEquals("USA", en.correct("usa").autoCorrection)
        assertEquals("AI", en.correct("ai").autoCorrection)
        assertEquals("NASA", en.correct("Nasa").autoCorrection)
        assertEquals("PhD", en.correct("phd").autoCorrection)
        assertEquals("GPT", en.correct("gpt").autoCorrection)
        assertEquals("iOS", en.correct("ios").autoCorrection)
        assertEquals("USA", en.correct("usa").suggestions.first().text)
    }

    @Test
    fun `an abbreviation typed as written is left alone`() {
        assertEquals(null, en.correct("USA").autoCorrection)
        assertEquals(null, ru.correct("США").autoCorrection)
    }

    @Test
    fun `russian abbreviations are put in capitals`() {
        assertEquals("США", ru.correct("сша").autoCorrection)
        assertEquals("ИИ", ru.correct("ии").autoCorrection)
        assertEquals("КГБ", ru.correct("кгб").autoCorrection)
        assertEquals("РФ", ru.correct("рф").autoCorrection)
        for (previous in listOf(null, "в", "после")) assertEquals("$previous", "ПТУ", ru.correct("пту", previous).autoCorrection)
    }

    @Test
    fun `hebrew abbreviations get gershayim before the last letter`() {
        assertEquals("צה״ל", he.correct("צהל").autoCorrection)
        assertEquals("ארה״ב", he.correct("ארהב").autoCorrection)
        assertEquals("מנכ״ל", he.correct("מנכל").autoCorrection)
        assertEquals("בע״מ", he.correct("בעמ").autoCorrection)
        // A town's short form (#748).
        assertEquals("ראשל״צ", he.correct("ראשלצ").autoCorrection)
    }

    @Test
    fun `a hebrew word ending in a final letter is not taken for an abbreviation`() {
        // "בעם" is "in a people"; the abbreviation "בע״מ" is typed with the regular mem.
        assertNotEquals("בע״מ", he.correct("בעם").autoCorrection)
    }

    @Test
    fun `a hebrew abbreviation after an attached prefix keeps the prefix`() {
        assertEquals("בצה״ל", he.correct("בצהל").autoCorrection)
        assertEquals("לארה״ב", he.correct("לארהב").autoCorrection)
    }

    @Test
    fun `ambiguous entries are only offered, never put in`() {
        for ((corrector, typed, form) in listOf(
            Triple(en, "us", "US"), Triple(en, "it", "IT"), Triple(en, "who", "WHO"), Triple(en, "am", "AM"),
            Triple(ru, "воз", "ВОЗ"), Triple(ru, "ран", "РАН"), Triple(ru, "ооо", "ООО"),
            Triple(he, "עוד", "עו״ד"), Triple(he, "דוח", "דו״ח"), Triple(he, "חול", "חו״ל"), Triple(he, "רוח", "רו״ח"),
        )) {
            val result = corrector.correct(typed)
            assertNotEquals(typed, form, result.autoCorrection)
            assertTrue(typed, form in shownOnStrip(result))
        }
    }

    /** "פת" (bread) and "בש" are words: the towns' short forms are only offered, typed with or without a mark (#748). */
    @Test
    fun `the short forms of petah tikva and beersheba are only offered`() {
        for ((typed, form) in listOf("פת" to "פ״ת", "פ\"ת" to "פ״ת", "בש" to "ב״ש", "ב\"ש" to "ב״ש")) {
            val result = he.correct(typed)
            assertNotEquals(typed, form, result.autoCorrection)
            assertTrue(typed, form in shownOnStrip(result))
        }
        for (form in listOf("פ״ת", "ב״ש")) assertEquals(form, null, he.correct(form).autoCorrection)
    }

    @Test
    fun `a prefixed abbreviation stays offered after it was turned back`() {
        val c = TestData.corrector("he", withAbbreviations = true)
        assertEquals("בצה״ל", c.correct("בצהל").autoCorrection)
        c.addUserWord("בצהל")
        val result = c.correct("בצהל")
        assertNotEquals("בצה״ל", result.autoCorrection)
        assertTrue("בצה״ל" in shownOnStrip(result))
    }

    /**
     * What the suggestion strip shows besides the typed word (LlmKeyboardService.renderSuggestions):
     * with an auto-correction, it and the first other suggestion; otherwise the first two suggestions.
     */
    private fun shownOnStrip(result: Corrector.Result): List<String> {
        val auto = result.autoCorrection
        val others = result.suggestions.map { it.text }.filter { it != auto && it != result.typed }
        return listOfNotNull(auto) + others.take(if (auto != null) 1 else 2)
    }

    @Test
    fun `undoing an abbreviation once keeps the word as typed from then on`() {
        val c = TestData.corrector("en", withAbbreviations = true)
        val editor = Editor()
        val session = AutocorrectSession(editor) { c }
        fun type(s: String) = s.forEach { if (it == ' ') session.onSpace() else session.onLetter(it.toString()) }

        type("usa ")
        assertEquals("USA ", editor.toString())
        session.onBackspace { editor.deleteBefore(1) }
        assertEquals("usa", editor.toString())
        type(" usa ")
        assertEquals("usa usa ", editor.toString())
        // Still offered on the strip, so it is one tap away.
        assertTrue("USA" in shownOnStrip(c.correct("usa")))
    }

    @Test
    fun `without a list nothing changes`() {
        assertNotEquals("USA", TestData.corrector("en").correct("usa").autoCorrection)
    }

    /** Editor with the cursor at the end of the text. */
    private class Editor : TextTarget {
        private val text = StringBuilder()
        private var composingStart = -1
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
