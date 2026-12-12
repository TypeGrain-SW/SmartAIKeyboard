package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Words drawn out on purpose by repeating their last letter (#346). */
class StretchedWordsTest {

    private val en = TestData.corrector("en")
    private val ru = TestData.corrector("ru")
    private val he = TestData.corrector("he")

    private fun assertKept(c: Corrector, typed: String, previous: String? = null) {
        val result = c.correct(typed, previous)
        assertNull("$typed must stay as typed, got ${result.autoCorrection}", result.autoCorrection)
        assertEquals("$typed: why", Corrector.Kept.STRETCHED, result.kept)
    }

    // ------------------------------------------------------------ kept as typed

    @Test
    fun `a name drawn out at the end stays as typed (the log of #346)`() {
        assertKept(ru, "Даняяя") // was "Давняя"
        assertKept(ru, "Даняяя", BigramModel.START)
        assertKept(ru, "даняяя")
    }

    @Test
    fun `drawn-out russian words stay as typed`() {
        assertKept(ru, "дааа")
        assertKept(ru, "дааа", "ну")
        assertKept(ru, "Баа", BigramModel.START) // was "Ба"
        assertKept(ru, "Баа", "ну")
    }

    @Test
    fun `drawn-out english words stay as typed`() {
        assertKept(en, "nooo")
        assertKept(en, "yesss")
        assertKept(en, "sooo")
        assertKept(en, "sooo", "i")
        assertKept(en, "NOOO")
    }

    @Test
    fun `drawn-out hebrew words stay as typed`() {
        assertKept(he, "כןןן")
    }

    @Test
    fun `the strip offers the word that was drawn out first`() {
        assertEquals("да", ru.correct("дааа").suggestions.first().text)
        assertEquals("no", en.correct("nooo").suggestions.first().text)
        assertEquals("Даня", ru.correct("Даняяя").suggestions.first().text)
        assertEquals("כן", he.correct("כןןן").suggestions.first().text)
    }

    // ------------------------------------------------------------ still corrected

    @Test
    fun `a run of letters inside the word is a typo`() {
        assertEquals("hello", en.correct("helllo").autoCorrection)
        assertNull(en.stretchedBase("helllo"))
    }

    @Test
    fun `a doubled last letter of a longer word is a typo`() {
        assertEquals("ссылка", ru.correct("ссылкаа").autoCorrection)
        assertNull(ru.stretchedBase("ссылкаа"))
    }

    @Test
    fun `real double letters are not drawn out`() {
        for (w in listOf("too", "see", "all", "off")) {
            assertNull("$w", en.stretchedBase(w))
            assertNull("$w must stay", en.correct(w).autoCorrection)
        }
        for (w in listOf("книжка", "ссора", "ссылка")) {
            assertNull("$w", ru.stretchedBase(w))
            assertNull("$w must stay", ru.correct(w).autoCorrection)
        }
    }

    // ------------------------------------------------------------ the rule

    @Test
    fun `the word drawn out is the run cut to one letter, or to two where that is the known word`() {
        assertEquals("да", ru.stretchedBase("дааа"))
        assertEquals("да", ru.stretchedBase("ДААА"))
        assertEquals("даня", ru.stretchedBase("Даняяя"))
        assertEquals("ба", ru.stretchedBase("Баа"))
        assertEquals("no", en.stretchedBase("nooo"))
        assertEquals("yes", en.stretchedBase("yesss"))
        assertEquals("so", en.stretchedBase("sooo"))
        assertEquals("כן", he.stretchedBase("כןןן"))
        // Only the doubled spelling is a word: "seee" draws out "see".
        assertEquals("see", en.stretchedBase("seeee"))
    }

    @Test
    fun `short words and words without a run are not drawn out`() {
        for (w in listOf("", "a", "да", "нет", "aa'", "привет")) assertNull(w, ru.stretchedBase(w))
    }

    // ------------------------------------------------------------ abbreviations

    private val ruAbbr = TestData.corrector("ru", withAbbreviations = true)
    private val enAbbr = TestData.corrector("en", withAbbreviations = true)

    @Test
    fun `a known abbreviation is never drawn out, whatever its case`() {
        // Without the list, "ии" reads as a drawn-out "и", "ООО" as "о", "css" as "cs".
        assertEquals("и", ru.stretchedBase("ИИ"))
        for (w in listOf("ИИ", "ии", "Ии", "ИНН", "инн", "ООО")) assertNull(w, ruAbbr.stretchedBase(w))
        for (w in listOf("CSS", "css")) assertNull(w, enAbbr.stretchedBase(w))
    }

    @Test
    fun `an abbreviation that is also an ordinary word is the abbreviation only in its capitals`() {
        // "ООО ?" in the list: "ооо" is also the drawn-out "о".
        assertEquals("о", ruAbbr.stretchedBase("ооо"))
        assertEquals("о", ruAbbr.stretchedBase("Ооо"))
        assertKept(ruAbbr, "ооо")
    }

    @Test
    fun `a typed abbreviation is not kept as a drawn-out word`() {
        for ((c, typed) in listOf(ruAbbr to "ИИ", ruAbbr to "ООО", ruAbbr to "ИНН", enAbbr to "CSS")) {
            for (previous in listOf(null, BigramModel.START, "the", "про")) {
                val result = c.correct(typed, previous)
                assertNull("$typed after $previous", result.autoCorrection)
                assertNotEquals("$typed after $previous: why", Corrector.Kept.STRETCHED, result.kept)
            }
        }
        // Not a typo of the common word next to it either: before the drawn-out rule, "ИИ" after "про" became "И".
        assertEquals(Corrector.Kept.ABBREVIATION, ruAbbr.correct("ИИ", "про").kept)
        // Typed in lower case, it is written as the abbreviation.
        assertEquals("ИИ", ruAbbr.correct("ии").autoCorrection)
        assertEquals("CSS", enAbbr.correct("css").autoCorrection)
    }

    @Test
    fun `a known abbreviation may still be learned by use`() {
        assertTrue(ruAbbr.addUserWord("ИИ", WordSource.UNDO))
        assertTrue(enAbbr.addUserWord("css", WordSource.TYPED))
        // The ordinary word "ооо" is a drawn-out "о": still never learned by use.
        assertFalse(ruAbbr.addUserWord("ооо", WordSource.UNDO))
    }

    // ------------------------------------------------------------ learning

    @Test
    fun `a drawn-out word is never learned by use`() {
        for (source in listOf(WordSource.UNDO, WordSource.TYPED, WordSource.EDITED, WordSource.PICKED)) {
            assertFalse("$source", ru.addUserWord("Баа", source))
            assertFalse("$source", ru.addUserWord("Даняяя", source))
            assertFalse("$source", en.addUserWord("nooo", source))
        }
        assertFalse("баа" in ru.learnedWords())
        assertFalse("даняяя" in ru.learnedWords())
    }

    @Test
    fun `the user may still add a drawn-out word by hand`() {
        assertTrue(en.addUserWord("nooo", WordSource.HAND))
        assertTrue(en.isKnown("nooo"))
    }
}
