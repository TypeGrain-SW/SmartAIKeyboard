package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The one list of known languages (#476): the ids, names and rules the dictionaries, the settings and
 * the layouts share, and the ids users' files are already stored under.
 */
class KnownLanguagesTest {

    @Test
    fun `the bundled languages keep the ids their files and settings are stored under`() {
        // files/userdict/<id>.txt, personal/, the start-language setting: never rename these.
        assertEquals(listOf("en", "ru", "he"), KnownLanguages.ids)
        assertEquals(TestData.shippedLanguages, KnownLanguages.ids.toSet())
    }

    @Test
    fun `each language has its names and its rules`() {
        assertEquals(listOf("English", "Russian", "Hebrew"), KnownLanguages.bundled.map { it.englishName })
        assertEquals(listOf("English", "Русский", "עברית"), KnownLanguages.bundled.map { it.nativeName })
        assertSame(LanguageRules.DEFAULT, KnownLanguages.byId("en")!!.rules)
        assertEquals(listOf("то", "либо", "нибудь"), KnownLanguages.byId("ru")!!.rules.hyphenParticles!!.suffixes)
        assertEquals("כמנפצ", KnownLanguages.byId("he")!!.rules.nonFinalLetters)
        for (id in KnownLanguages.ids) assertSame(id, KnownLanguages.byId(id)!!.rules, LanguageRules.builtIn(id))
        assertNull(KnownLanguages.byId("de"))
        assertNull(KnownLanguages.byId("EN")) // ids are exact
    }

    @Test
    fun `every letter layout names its language by a known id, the one its label gave before`() {
        val layouts = File(TestData.moduleDir, "src/main/res/xml").listFiles { f -> f.name.startsWith("layout_") }.orEmpty()
        assertEquals(KnownLanguages.ids.size, layouts.size)
        for (file in layouts) {
            val keyboard = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
            val lang = keyboard.getAttribute("lang")
            assertNotNull(file.name, KnownLanguages.byId(lang))
            // The id the keyboard used before #476 (the label in lower case): stored keys stay valid.
            assertEquals(file.name, keyboard.getAttribute("label").lowercase(), lang)
            assertEquals(file.name, KnownLanguages.byId(lang)!!.nativeName, keyboard.getAttribute("name"))
        }
    }

    @Test
    fun `words are read with the word marks of every known language`() {
        assertEquals(LanguageRules.builtIn("he").wordMarks, KnownLanguages.wordMarks)
    }
}
