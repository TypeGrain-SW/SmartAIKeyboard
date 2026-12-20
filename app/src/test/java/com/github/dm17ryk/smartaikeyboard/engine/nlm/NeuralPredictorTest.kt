package com.github.dm17ryk.smartaikeyboard.engine.nlm

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.Corrector.Kind
import com.github.dm17ryk.smartaikeyboard.engine.Corrector.Suggestion
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Next words, completions, word and sentence probabilities, the strip's order and the re-check (#489, #495). */
class NeuralPredictorTest {
    private fun predictor(lang: String) = NeuralPredictor(TestData.neuralModel(lang))

    @Test
    fun `the next word is the likely one in every language`() {
        val cases = listOf(
            Triple("en", listOf("thank"), "you"),
            Triple("ru", listOf("большое"), "спасибо"),
            Triple("he", listOf("תודה"), "רבה"),
        )
        for ((lang, context, expected) in cases) {
            val words = predictor(lang).nextWords(context, 3).map { it.word }
            assertTrue("$lang $context -> $words", expected in words)
        }
    }

    @Test
    fun `predictions come best first, as many as asked, only the accepted ones`() {
        val p = predictor("en")
        val all = p.nextWords(listOf("i", "want", "to"), 5)
        assertEquals(5, all.size)
        assertEquals(all.sortedByDescending { it.logProb }, all)
        val noFirst = p.nextWords(listOf("i", "want", "to"), 5) { it != all[0].word }
        assertTrue(all[0].word !in noFirst.map { it.word })
        assertEquals(all[1].word, noFirst[0].word)
    }

    @Test
    fun `completions start with what was typed and are longer`() {
        val p = predictor("en")
        val words = p.completions(listOf("i", "want", "to"), "ge", 3)
        assertTrue("$words", words.isNotEmpty())
        for (w in words) assertTrue(w.word, w.word.startsWith("ge") && w.word.length > 2)
        assertEquals(p.nextWords(listOf("i"), 3), p.completions(listOf("i"), "", 3))
    }

    @Test
    fun `a context reused or extended gives what a fresh one does`() {
        val p = predictor("ru")
        val first = p.wordLogProb(listOf("я", "хочу"), "пойти")
        val again = p.wordLogProb(listOf("я", "хочу"), "пойти")
        val longer = p.wordLogProb(listOf("я", "хочу", "пойти"), "домой")
        assertEquals(first, again, 1e-9)
        assertEquals(predictor("ru").wordLogProb(listOf("я", "хочу", "пойти"), "домой"), longer, 1e-4)
        assertTrue(first > p.wordLogProb(listOf("я", "хочу"), "пойтиии"))
    }

    @Test
    fun `a whole sentence scores higher with the right word`() {
        val p = predictor("en")
        assertTrue(p.continuationLogProb(listOf("thank"), listOf("you", "very", "much")) >
            p.continuationLogProb(listOf("thank"), listOf("yon", "very", "much")))
    }

    @Test
    fun `the personal layer brings the user's own words`() {
        val model = PersonalModel("en")
        repeat(200) { model.learnWord("hello", "zorblax") }
        repeat(2000) { model.learnWord("the", "day") }
        val cache = PersonalCache().also { it.update(model) }
        val p = predictor("en")
        assertTrue("zorblax" !in p.nextWords(listOf("hello"), 3).map { it.word })
        assertTrue("zorblax" in p.nextWords(listOf("hello"), 3, cache).map { it.word })
    }

    @Test
    fun `the strip's alternatives follow the model, Space's word stays`() {
        val s = NeuralSuggestions(predictor("en"))
        val result = Corrector.Result(
            "gi",
            listOf(Suggestion("hi", -5.0, 1.0, Kind.CORRECTION), Suggestion("go", -6.0, 1.0, Kind.CORRECTION)),
            null, false, -12.0,
        )
        val ranked = s.rerank("I want to ", result) { false }
        assertEquals(listOf("go", "hi"), ranked.suggestions.map { it.text })
        assertNull(ranked.autoCorrection)
        val auto = result.copy(autoCorrection = "hi")
        assertEquals("hi", s.rerank("I want to ", auto) { false }.autoCorrection)
    }

    @Test
    fun `the model's completions join the alternatives in the typed case`() {
        val s = NeuralSuggestions(predictor("en"))
        val result = Corrector.Result("Ge", emptyList(), null, false, -12.0)
        val ranked = s.rerank("i want to ", result) { true }
        assertTrue(ranked.suggestions.isNotEmpty())
        for (x in ranked.suggestions) assertTrue(x.text, x.text.startsWith("Ge") && x.kind == Kind.COMPLETION)
        assertTrue(s.rerank("i want to ", result) { false }.suggestions.isEmpty())
    }

    @Test
    fun `the re-check offers the word the rest of the sentence asks for`() {
        val s = NeuralSuggestions(predictor("en"))
        fun word(text: String, score: Double = -8.0, cost: Double = 0.0, kind: Kind = Kind.TYPED) = Suggestion(text, score, cost, kind)
        val wrong = listOf(
            NeuralSuggestions.Checked(word("thank"), emptyList()),
            NeuralSuggestions.Checked(word("yon", -11.0), listOf(word("you", -12.0, 1.0, Kind.CORRECTION))),
            NeuralSuggestions.Checked(word("very"), emptyList()),
            NeuralSuggestions.Checked(word("much"), emptyList()),
        )
        val offer = s.recheck(wrong)
        assertNotNull(offer)
        assertEquals(1, offer!!.index)
        assertEquals("you", offer.to)
        val right = listOf(
            NeuralSuggestions.Checked(word("thank"), emptyList()),
            NeuralSuggestions.Checked(word("you", -6.0), listOf(word("yon", -14.0, 1.0, Kind.CORRECTION))),
            NeuralSuggestions.Checked(word("very"), emptyList()),
            NeuralSuggestions.Checked(word("much"), emptyList()),
        )
        assertNull(s.recheck(right))
    }

    @Test
    fun `the case of the typed word is kept`() {
        assertEquals("Going", NeuralSuggestions.sameCase("Go", "going"))
        assertEquals("GOING", NeuralSuggestions.sameCase("GO", "going"))
        assertEquals("going", NeuralSuggestions.sameCase("go", "going"))
        assertEquals("going", NeuralSuggestions.sameCase("g", "going"))
    }
}
