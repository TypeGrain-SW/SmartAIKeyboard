package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.ime.StyleMenu.Row
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.llm.StyleGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The style menu (#207): its groups, the playful styles and slangs (#150), and how a slang sets the language. */
class StyleRowTest {
    private val russianSlangs = listOf(Style.FENYA, Style.ODESSA, Style.PADONKI, Style.PUSHKIN, Style.MAYAKOVSKY, Style.YESENIN, Style.POOH)
    private val englishSlangs = listOf(
        Style.COCKNEY, Style.THIEVES_CANT, Style.POLARI, Style.SCOTS, Style.AUSSIE, Style.JAZZ, Style.ELIZABETHAN, Style.HIP_HOP,
        Style.STREET_TALK, Style.WANNABE_STREET, Style.NAIVE_REPORTER, Style.BIRMINGHAM_GANG,
    )
    private val hebrewSlangs = listOf(Style.ARMY, Style.YIDDISH)
    private val playful = listOf(Style.YODA, Style.PIRATE, Style.SHAKESPEARE)

    private fun items(rows: List<Row>) = rows.filterIsInstance<Row.Item>().map { it.style }

    @Test
    fun `the menu has every style once, under Basic, Tone, For fun and Slangs`() {
        val rows = StyleMenu.rows()
        assertEquals(Style.entries.toSet(), items(rows).toSet())
        assertEquals(Style.entries.size, items(rows).size)
        val headings = rows.filterIsInstance<Row.Heading>().map { it.group }
        assertEquals(listOf(StyleGroup.BASIC, StyleGroup.TONE, StyleGroup.FUN, StyleGroup.SLANG), headings)
        assertEquals(Row.Heading(StyleGroup.BASIC), rows[1])
        assertEquals(Row.Item(Style.FIX), rows[2])
    }

    @Test
    fun `Your own comes first in the menu, once (#328)`() {
        val rows = StyleMenu.rows()
        assertEquals(Row.Own, rows.first())
        assertEquals(1, rows.count { it == Row.Own })
    }

    @Test
    fun `Basic holds the fixes and plain language, Tone the registers`() {
        assertEquals(listOf(Style.FIX, Style.PUNCTUATION, Style.PLAIN), Style.entries.filter { it.group == StyleGroup.BASIC })
        val tone = Style.entries.filter { it.group == StyleGroup.TONE }
        assertTrue(tone.containsAll(listOf(Style.FORMAL, Style.CASUAL, Style.MODERN, Style.CLASSIC, Style.LITERARY, Style.SLANG, Style.GEN_Z)))
        assertTrue((tone + Style.entries.filter { it.group == StyleGroup.BASIC }).none { it.forFun || it.base != null })
    }

    @Test
    fun `For fun holds the playful styles, Slangs the slangs under their languages`() {
        assertEquals(playful, Style.entries.filter { it.group == StyleGroup.FUN })
        val rows = StyleMenu.rows()
        val slangs = rows.drop(rows.indexOf(Row.Heading(StyleGroup.SLANG)) + 1)
        assertEquals(
            listOf(Row.Language("ru")) + russianSlangs.map { Row.Item(it) } +
                Row.Language("en") + englishSlangs.map { Row.Item(it) } +
                Row.Language("he") + hebrewSlangs.map { Row.Item(it) },
            slangs,
        )
        assertTrue((playful + russianSlangs + englishSlangs + hebrewSlangs).all { it.forFun })
    }

    @Test
    fun `each slang has its base language, the playful styles none`() {
        assertTrue(russianSlangs.all { it.base == "ru" })
        assertTrue(englishSlangs.all { it.base == "en" })
        assertTrue(hebrewSlangs.all { it.base == "he" })
        assertTrue(playful.all { it.base == null })
    }

    @Test
    fun `fun styles carry the mark on the button, the others do not`() {
        assertEquals("Inverted word order ${StylePanelLogic.FUN_MARK}", StylePanelLogic.chipLabel(Style.YODA, Style.YODA.label))
        assertEquals("Феня ${StylePanelLogic.FUN_MARK}", StylePanelLogic.chipLabel(Style.FENYA, Style.FENYA.label))
        assertEquals("Formal", StylePanelLogic.chipLabel(Style.FORMAL, Style.FORMAL.label))
    }

    @Test
    fun `the poets and the cartoon are labelled in their own language (#282)`() {
        assertEquals("Пушкин", Style.PUSHKIN.label)
        assertEquals("Маяковский", Style.MAYAKOVSKY.label)
        assertEquals("Есенин", Style.YESENIN.label)
        assertEquals("Добродушный философ", Style.POOH.label)
        assertEquals("Elizabethan English", Style.ELIZABETHAN.label)
        assertEquals("Hip-hop", Style.HIP_HOP.label)
        assertEquals("ru", StyleMenu.targetAfterStyle(Style.PUSHKIN, "en"))
        assertEquals("en", StyleMenu.targetAfterStyle(Style.HIP_HOP, "ru"))
    }

    @Test
    fun `street talk sits right after hip-hop under English (#325)`() {
        assertEquals("Street talk", Style.STREET_TALK.label)
        assertEquals("en", StyleMenu.targetAfterStyle(Style.STREET_TALK, "ru"))
        val items = items(StyleMenu.rows())
        assertEquals(items.indexOf(Style.HIP_HOP) + 1, items.indexOf(Style.STREET_TALK))
    }

    // ------------------------------------------------------------------ a slang sets the language

    @Test
    fun `picking a slang sets the answer language to its own, from any text and any language`() {
        assertEquals("en", StyleMenu.targetAfterStyle(Style.COCKNEY, null))
        assertEquals("en", StyleMenu.targetAfterStyle(Style.COCKNEY, "ru"))
        assertEquals("ru", StyleMenu.targetAfterStyle(Style.FENYA, "en"))
        assertEquals("he", StyleMenu.targetAfterStyle(Style.ARMY, null))
    }

    @Test
    fun `picking any other style keeps the answer language`() {
        assertNull(StyleMenu.targetAfterStyle(Style.FORMAL, null))
        assertEquals("de", StyleMenu.targetAfterStyle(Style.YODA, "de"))
        assertEquals("ru", StyleMenu.targetAfterStyle(Style.FIX, "ru"))
    }

    @Test
    fun `another answer language afterwards falls back to Fix errors`() {
        assertEquals(Style.DEFAULT, StyleMenu.styleAfterTarget(Style.COCKNEY, "ru"))
        assertEquals(Style.DEFAULT, StyleMenu.styleAfterTarget(Style.FENYA, null))
        assertEquals(Style.COCKNEY, StyleMenu.styleAfterTarget(Style.COCKNEY, "en"))
        assertEquals(Style.YODA, StyleMenu.styleAfterTarget(Style.YODA, "fr"))
        assertEquals(Style.FORMAL, StyleMenu.styleAfterTarget(Style.FORMAL, null))
    }

    @Test
    fun `a slang rewrites text already in its language and translates any other`() {
        val targets = StylePanelLogic.targets(listOf("ru", "en"))
        val russian = targets.first { it.code == "ru" }
        val english = targets.first { it.code == "en" }
        // Феня on Russian text: a rewrite, so the task keeps the text's language.
        assertNull(StylePanelLogic.promptTarget(Style.FENYA, russian, "ru"))
        // Cockney on Russian text: a translation into English.
        assertEquals("English", StylePanelLogic.promptTarget(Style.COCKNEY, english, "ru"))
        // Text in a language the letters do not tell: a translation, which works either way.
        assertEquals("Russian", StylePanelLogic.promptTarget(Style.ODESSA, russian, null))
        // Not a slang: the answer language as chosen, also when it is the text's own.
        assertEquals("Russian", StylePanelLogic.promptTarget(Style.FORMAL, russian, "ru"))
        assertNull(StylePanelLogic.promptTarget(Style.FORMAL, StylePanelLogic.SAME_LANGUAGE, "ru"))
    }

    @Test
    fun `the targets carry their language codes`() {
        val targets = StylePanelLogic.targets(listOf("Ru"))
        assertNull(targets[0].code)
        assertEquals("ru", targets[1].code)
    }

    // ------------------------------------------------------------------ the text's language

    @Test
    fun `the language is guessed from the letters`() {
        assertEquals("ru", StylePanelLogic.guessLanguage("Привет, как дела? Всё ок."))
        assertEquals("he", StylePanelLogic.guessLanguage("מה נשמע? הכל בסדר"))
        assertEquals("en", StylePanelLogic.guessLanguage("I think the exam was hard"))
        assertEquals("en", StylePanelLogic.guessLanguage("Hello there, see you at 5"))
    }

    @Test
    fun `no guess when it could be another language`() {
        assertNull(StylePanelLogic.guessLanguage(null))
        assertNull(StylePanelLogic.guessLanguage("   "))
        assertNull(StylePanelLogic.guessLanguage("12:30 !!!"))
        // Ukrainian letters: not Russian.
        assertNull(StylePanelLogic.guessLanguage("Привіт, як справи? Їжак"))
        // Latin with accents, or without a common English word.
        assertNull(StylePanelLogic.guessLanguage("Ça va très bien, merci"))
        assertNull(StylePanelLogic.guessLanguage("Hola amigo como estas"))
        // Mostly Cyrillic with an English word: still Russian.
        assertEquals("ru", StylePanelLogic.guessLanguage("Скинь мне link на документ, пожалуйста"))
    }

    // ------------------------------------------------------------------ prompts

    @Test
    fun `a slang is a rewrite in the text's own language, or a translation into its own`() {
        val task = Style.COCKNEY.task(null)
        assertTrue(task.startsWith("Rewrite this text in Cockney rhyming slang"))
        assertTrue(task.endsWith("Keep the meaning and the language of the text."))
        assertTrue(Style.COCKNEY.task("English").startsWith("Translate this text into English, writing it in Cockney"))
        assertTrue(Style.YODA.task("Russian").startsWith("Translate this text into Russian, writing it with the word order inverted"))
        assertFalse(Style.FENYA.fixes)
        assertEquals(Style.Action.REWRITE, Style.PIRATE.action(translating = false))
    }
}
