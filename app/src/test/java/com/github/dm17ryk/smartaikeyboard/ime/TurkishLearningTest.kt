package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Turkish
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a Turkish message teaches is kept under the words' own small letters (#1100). */
class TurkishLearningTest {

    private val phone = Locale.getDefault()

    @After
    fun tearDown() = Locale.setDefault(phone)

    private val turkish = Turkish.corrector().also { it.personal = PersonalModel("tr") }
    private val english = TestData.corrector("en").also { it.personal = PersonalModel("en") }
    private var page = turkish
    private val learner = FinalEditLearner { page }.apply { correctorOf = { if (it == "tr") turkish else english } }

    private fun type(text: String) =
        Regex("\\p{L}+").findAll(text).forEach { learner.onCommitted(CommittedWord(it.value, it.value, corrected = false, touches = null)) }

    @Test
    fun `the words of a message are counted in their own small letters`() {
        for (tag in listOf("tr-TR", "en-US")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            type("Işık IŞIK İyi İYİ")
            learner.finish("Işık IŞIK İyi İYİ")
        }
        val model = turkish.personal!!
        assertEquals(4.0, model.wordCount("ışık"), 0.0)
        assertEquals(4.0, model.wordCount("iyi"), 0.0)
        assertEquals(0.0, model.wordCount("işık"), 0.0)
        assertEquals(0.0, model.wordCount("i\u0307yi"), 0.0)
    }

    @Test
    fun `a word goes by the language it was typed in, also when the page was changed before the message was sent`() {
        type("Irmak")
        page = english
        type("Is")
        learner.finish("Irmak Is")
        assertEquals(1.0, turkish.personal!!.wordCount("ırmak"), 0.0)
        assertEquals(1.0, english.personal!!.wordCount("is"), 0.0)
        assertEquals(0.0, english.personal!!.wordCount("ıs"), 0.0)
    }

    @Test
    fun `one spelling typed in two languages is counted in each`() {
        for (first in listOf(turkish, english)) {
            turkish.personal = PersonalModel("tr")
            english.personal = PersonalModel("en")
            page = first
            type("Irak")
            page = if (first === turkish) english else turkish
            type("Irak")
            learner.finish("Irak Irak")
            assertEquals(1.0, turkish.personal!!.wordCount("ırak"), 0.0)
            assertEquals(1.0, english.personal!!.wordCount("irak"), 0.0)
            assertEquals(0.0, turkish.personal!!.wordCount("irak"), 0.0)
            assertEquals(0.0, english.personal!!.wordCount("ırak"), 0.0)
        }
    }

    @Test
    fun `a word edited by hand goes by the language of the one it replaces`() {
        type("Irmak")
        page = english
        type("Ilinois")
        page = turkish
        learner.finish("Irmak Illinois")
        assertEquals("the page on the screen says nothing", 1.0, english.personal!!.wordCount("illinois"), 0.0)
        assertEquals(0.0, english.personal!!.wordCount("ıllinois"), 0.0)
        assertEquals(1.0, turkish.personal!!.wordCount("ırmak"), 0.0)
    }

    @Test
    fun `a phrase is learned with a small first letter and offered with its capital`() {
        repeat(3) {
            type("Işık var")
            learner.finish("Işık var")
        }
        assertEquals("Işık var", turkish.learnedPhrases().complete(emptyList(), "Işı"))
        assertEquals("ışık var", turkish.learnedPhrases().complete(emptyList(), "ışı"))
    }

    @Test
    fun `a correction undone stays undone for the word with its capital`() {
        val word = CommittedWord("Işıl", "Işık", corrected = true, touches = null)
        learner.onCommitted(word)
        learner.onUndone("Işıl")
        assertEquals(true, learner.rejectedHere("Işıl", "Işık"))
    }

    @Test
    fun `Case in the menu goes by the language of the keyboard`() {
        fun next(text: String, lang: String) = UndoMenu(FieldState(text, 0, text.length), redo = false, paste = false, fix = false, casing = Casing.of(lang)).nextCase()
        for (tag in listOf("tr-TR", "en-US")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            assertEquals(listOf("İyi", "İYİ", "iyi"), listOf("iyi", "İyi", "İYİ").map { next(it, "tr") })
            assertEquals(listOf("Işık", "IŞIK", "ışık"), listOf("ışık", "Işık", "IŞIK").map { next(it, "tr") })
            assertEquals(listOf("In", "IN", "in"), listOf("in", "In", "IN").map { next(it, "en") })
        }
    }
}
