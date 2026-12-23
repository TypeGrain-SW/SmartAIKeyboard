package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader

/**
 * The entries the personal store keeps (#719): a model and the learned words rebuilt from them are the
 * ones their text gives, and a deleted word leaves the model everywhere (Dmitry on #644).
 */
class PersonalEntriesTest {
    private fun model(): PersonalModel = PersonalModel("ru").apply {
        learnWord(null, "привет")
        learnWord("привет", "мама")
        learnWord("зелёная", "ёлка")
        learnFix("ёлак", "ёлка")
        learnFix("превет", "привет")
        learnKeptOverCorrection("ёлко")
        learnPhrase("наша ёлка")
        learnPhrase("кто-то звонил")
        learnTouch('а', Touch(0.1f, -0.2f))
        learnTouch('б', Touch(-0.3f, 0.4f), large = true)
        learnMissedCorrection()
    }

    private fun PersonalModel.lines(): List<String> = StringBuilder().also(::save).lines().filter { it.isNotEmpty() && !it.startsWith("personal-model") }.sorted()

    @Test
    fun `a model rebuilt from its entries saves the lines it was saved with`() {
        val m = model()
        val fromText = PersonalModel.load("ru", BufferedReader(StringReader(StringBuilder().also(m::save).toString())))
        val fromEntries = PersonalModel.fromEntries("ru", m.entries())
        assertEquals(m.lines(), fromText.lines())
        assertEquals(m.lines(), fromEntries.lines())
        assertEquals(setOf("ёлка"), fromEntries.fixesOf("ёлак"))
    }

    @Test
    fun `entries a saved line could not hold are left out, as when the text is read`() {
        val bad = sequenceOf(
            PersonalModel.Entry(PersonalModel.WORD, "два\tслова", doubleArrayOf(1.0)),
            PersonalModel.Entry(PersonalModel.PAIR, "одно", doubleArrayOf(1.0)),
            PersonalModel.Entry(PersonalModel.FIX, "а\tб", doubleArrayOf(3.0)),
            PersonalModel.Entry(PersonalModel.FIX, "на\tнас", doubleArrayOf(3.0)),
            PersonalModel.Entry(PersonalModel.CONFUSION, "абв", doubleArrayOf(1.0)),
            PersonalModel.Entry(PersonalModel.PHRASE, "одно", doubleArrayOf(5.0)),
            PersonalModel.Entry(PersonalModel.TOUCH, "аб", doubleArrayOf(1.0, 0.0, 0.0)),
            PersonalModel.Entry(PersonalModel.TOUCH, "а", doubleArrayOf(1.0)),
            PersonalModel.Entry(PersonalModel.BOLDNESS, "", doubleArrayOf(99.0)),
        )
        val m = PersonalModel.fromEntries("ru", bad)
        assertEquals(listOf("b\t1.5"), m.lines())
    }

    @Test
    fun `learned words rebuilt from their entries give the same text`() {
        val words = LearnedWords()
        words.add("Ёлка", WordSource.TYPED, 10L)
        words.add("мама", WordSource.HAND, 20L, count = 4)
        words.setKept("мама", true)
        words.add("превед", WordSource.UNDO, 30L)
        words.rename("превед", "привет", 40L)
        words.add("кот", WordSource.PICKED, 50L)
        words.remove("кот", RemovedReason.DELETED, 60L)
        val back = LearnedWords.of(words.entries(), words.removedEntries())
        assertEquals(words.toText(), back.toText())
    }

    @Test
    fun `learned words rebuilt from entries are checked as their lines are`() {
        val e = LearnedWord("мама", WordSource.TYPED, 0, 1L, 2L)
        val back = LearnedWords.of(
            listOf(e, e.copy(word = "Мама"), e.copy(word = "два слова"), e.copy(word = "")),
            listOf(RemovedWord(e.copy(word = "мама"), 3L, RemovedReason.DELETED), RemovedWord(e.copy(word = "кот"), 3L, RemovedReason.FIXED, "два слова")),
        )
        assertEquals(listOf("мама"), back.entries().map { it.word })
        assertEquals(1, back.entries().single().count)
        assertEquals(listOf("кот"), back.removedEntries().map { it.word })
        assertEquals(null, back.removedEntries().single().note)
    }

    @Test
    fun `a deleted word leaves the model everywhere`() {
        val m = model()
        m.learnWord(null, "Елка")
        m.learnWord("ёлка", "горит")
        m.forgetWord("ЁЛКА")
        val left = m.lines().joinToString("\n")
        assertFalse(left, "елка" in left.lowercase().replace('ё', 'е').split('\t', ' ', '\n'))
        assertEquals(0.0, m.wordCount("ёлка"), 0.0)
        assertEquals(0.0, m.wordCount("Елка"), 0.0)
        assertEquals(0.0, m.pairCount("зелёная", "ёлка"), 0.0)
        assertEquals(0.0, m.pairCount("ёлка", "горит"), 0.0)
        assertEquals(0.0, m.fixCount("ёлак", "ёлка"), 0.0)
        assertTrue(m.fixesOf("ёлак").isEmpty())
        assertEquals(0.0, m.phraseCount("наша ёлка"), 0.0)
        // Its fix's letters are no longer cheap to swap; the other fix's still are.
        assertEquals(1.0, m.confusionFactor('к', 'а'), 0.0)
        assertEquals(1.0, m.confusionFactor('а', 'к'), 0.0)
        assertTrue(m.confusionFactor('и', 'е') < 1.0)
        // What does not hold the word as a whole word stays.
        assertEquals(1.0, m.wordCount("привет"), 0.0)
        assertEquals(1.0, m.phraseCount("кто-то звонил"), 0.0)
        assertEquals(1.0, m.keptOverCorrectionCount("ёлко"), 0.0)
        assertEquals(1.0, m.fixCount("превет", "привет"), 0.0)
    }

    @Test
    fun `a phrase goes only when it holds the word as a whole word`() {
        val m = PersonalModel("ru")
        listOf("то есть", "кто-то звонил", "потом увидим", "ну и что то").forEach(m::learnPhrase)
        m.forgetWord("то")
        assertEquals(0.0, m.phraseCount("то есть"), 0.0)
        assertEquals(0.0, m.phraseCount("ну и что то"), 0.0)
        assertEquals(1.0, m.phraseCount("кто-то звонил"), 0.0)
        assertEquals(1.0, m.phraseCount("потом увидим"), 0.0)
    }
}
