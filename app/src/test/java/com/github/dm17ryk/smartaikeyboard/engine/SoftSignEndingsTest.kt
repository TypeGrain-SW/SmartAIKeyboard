package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Endings that lost their soft sign (assets/misspell/ru.endings, #773, #762): "нарежте" is "нарежьте",
 * not "нарежет"; "подкидыват" is "подкидывать", and the keyboard never makes up "подкидыват" as a form.
 */
class SoftSignEndingsTest {

    private val ru = TestData.corrector("ru")

    /** The same corrector without the endings file: the table of misspellings alone. */
    private val ruWithoutEndings = TestData.corrector(
        "ru",
        misspellings = TestData.source("ru").open(LanguageEntry.MISSPELLINGS)!!.use { Misspellings.load(it) },
    )

    // ------------------------------------------------------------ the file

    @Test
    fun `the endings file loads its pairs and the words it leaves alone`() {
        val table = Misspellings.EMPTY.withEndings(
            """
            # a comment
            жте	жьте
            ват	вать	forms   # no made-up forms only
            чте	чьте	cheap
            вороват
            """.trimIndent().reader().buffered(),
        )
        assertEquals(Misspellings.EndingFix("нарежьте", putIn = true), table.endingFixOf("нарежте"))
        assertEquals(Misspellings.EndingFix("подкидывать", putIn = false), table.endingFixOf("подкидыват"))
        assertNull("a third field it does not know", table.endingFixOf("спрячте"))
        assertNull("a word the file leaves alone", table.endingFixOf("вороват"))
        assertNull("nothing but the ending", table.endingFixOf("ват"))
        assertNull("another ending", table.endingFixOf("нарежьте"))
        assertNull("no misspellings come with it", table.fixOf("нарежте"))
    }

    @Test
    fun `the longest wrong ending wins`() {
        val table = Misspellings(emptyMap(), listOf(Misspellings.Ending("те", "ьте"), Misspellings.Ending("жте", "жьте")))
        assertEquals("нарежьте", table.endingFixOf("нарежте")?.form)
    }

    @Test
    fun `without the file a table has no endings`() {
        val table = Misspellings.load("сдесь\tздесь".reader().buffered())
        assertSame(table, table.withEndings(null))
        assertNull(table.endingFixOf("нарежте"))
        assertNull(TestData.misspellings("en").endingFixOf("нарежте"))
    }

    @Test
    fun `the Russian file lists the four endings`() {
        val table = TestData.misspellings("ru")
        for ((typed, right) in listOf("нарежте" to "нарежьте", "ешьте" to null, "еште" to "ешьте", "спрячте" to "спрячьте", "подкидыват" to "подкидывать")) {
            assertEquals(typed, right, table.endingFixOf(typed)?.form)
        }
        // "-ват" is also "-вает" with a vowel lost: it is not put in.
        assertEquals(true, table.endingFixOf("нарежте")?.putIn)
        assertEquals(false, table.endingFixOf("подкидыват")?.putIn)
        for (word in listOf("вороват", "пустоват")) assertNull(word, table.endingFixOf(word))
    }

    // ------------------------------------------------------------ 1. the form with the soft sign first

    @Test
    fun `an imperative without its soft sign gets it`() {
        for ((typed, right) in listOf("нарежте" to "нарежьте", "отрежте" to "отрежьте", "еште" to "ешьте")) {
            for (previous in listOf(null, BigramModel.START, "ну")) {
                val result = ru.correct(typed, previous)
                assertFalse(typed, result.typedIsKnown)
                assertEquals("$typed after $previous", right, result.autoCorrection?.lowercase())
                assertEquals("$typed after $previous", right, result.suggestions.first().text.lowercase())
            }
        }
        assertEquals("Нарежьте", ru.correct("Нарежте", BigramModel.START).autoCorrection)
    }

    /**
     * "убиват" is "убивает" as often as "убивать": a word typed in -ват is judged as without the file, also
     * where its form is spelled with "ё" ("завоевыват", "завоёвыват").
     */
    @Test
    fun `a word typed in -vat is judged as before`() {
        for (typed in listOf("подкидыват", "убиват", "кроват", "переоцениват", "завоевыват", "завоёвыват", "прочесыват")) {
            for (previous in listOf(null, BigramModel.START, "надо", "он")) {
                assertEquals("$typed after $previous", ruWithoutEndings.correct(typed, previous), ru.correct(typed, previous))
            }
        }
        assertTrue(ru.correct("подкидыват", BigramModel.START).suggestions.any { it.text == "подкидывать" })
    }

    @Test
    fun `without the file the word is judged as before`() {
        // At the start of a message the word stayed as typed, "нарежь" first on the strip.
        val before = ruWithoutEndings.correct("нарежте", BigramModel.START)
        assertNull(before.autoCorrection)
        assertEquals("нарежь", before.suggestions.first().text)
        assertEquals("нарежьте", ru.correct("нарежте", BigramModel.START).autoCorrection)
    }

    // ------------------------------------------------------------ 2. no made-up form without its soft sign

    /** #762: no -ват form is made from another typed word, neither put in nor on the strip. */
    @Test
    fun `a slip on top never leads to a form without its soft sign`() {
        for (previous in listOf(null, BigramModel.START, "надо", "они")) {
            val result = ru.correct("подкибыват", previous)
            assertNotEquals("after $previous", "подкидыват", result.autoCorrection)
            assertTrue("after $previous: ${result.suggestions}", result.suggestions.none { it.text == "подкидыват" })
            if (previous != "они") {
                assertTrue("after $previous: ${result.autoCorrection}", result.autoCorrection == null || result.autoCorrection == "подкидывать")
            }
        }
    }

    // ------------------------------------------------------------ 3. words with the ending stay

    @Test
    fun `a dictionary word with such an ending stays`() {
        for (word in listOf("хват", "ват", "почте", "мечте", "мачте")) {
            assertTrue(word, ru.isKnown(word))
            for (previous in listOf(null, "в", "и")) assertNull("$word after $previous", ru.correct(word, previous).autoCorrection)
        }
    }

    @Test
    fun `a word the user added stays`() {
        val c = TestData.corrector("ru")
        assertTrue(c.addUserWord("нарежте", WordSource.HAND))
        assertNull(c.correct("нарежте").autoCorrection)
        assertTrue(c.addUserWord("подкидыват", WordSource.HAND))
        assertNull(c.correct("подкидыват").autoCorrection)
    }

    // ------------------------------------------------------------ the units and "севодня" of the same issue

    @Test
    fun `a unit with one m and sevodnya are put right`() {
        for ((typed, right) in listOf(
            "килограм" to "килограмм", "миллиграм" to "миллиграмм", "грам" to "грамм", "грама" to "грамма",
            "севодня" to "сегодня",
        )) {
            assertFalse(typed, ru.isKnown(typed))
            assertEquals(typed, right, ru.correct(typed).autoCorrection)
            assertEquals(typed, right, ru.correct(typed).suggestions.first().text)
        }
        assertEquals("Сегодня", ru.correct("Севодня", BigramModel.START).autoCorrection)
    }

    @Test
    fun `kolograms is offered kilograms first`() {
        assertEquals("килограмм", ru.correct("колограм").suggestions.first().text)
        assertTrue(ru.correct("колограм").suggestions.none { it.text == "килограм" })
    }
}
