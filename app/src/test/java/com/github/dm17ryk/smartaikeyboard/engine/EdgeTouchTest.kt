package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** An unknown typed word with one key hit near its edge, and a rare dictionary word on the other side of it (#570). */
class EdgeTouchTest {

    private val correctors = HashMap<String, Corrector>()
    private fun corrector(lang: String) = correctors.getOrPut(lang) { RegressionSet.corrector(lang) }

    /**
     * The touches of [typed]: every key in its middle, but for a letter that differs from [meant], hit
     * [part] of the way to the key of [meant] (0.5 is the border between the two).
     */
    private fun touches(lang: String, typed: String, meant: String, part: Double): List<Touch?> {
        val g = TestData.geometry(lang)
        return typed.indices.map { i ->
            if (typed[i] == meant[i]) return@map Touch(0f, 0f)
            val (x, y) = g.center(typed[i])!!
            val (mx, my) = g.center(meant[i])!!
            Touch(((mx - x) * part).toFloat(), ((my - y) * part).toFloat())
        }
    }

    private val cases = listOf(
        Triple("ru", "паскают", "пачкают"), Triple("ru", "снейр", "снейп"), Triple("ru", "брелое", "брелок"),
        Triple("en", "eneages", "enrages"), Triple("en", "retron", "retton"),
        Triple("he", "שחברמו", "שחברנו"), Triple("he", "ובעודנט", "ובעודנו"),
    )

    @Test
    fun `a key hit at the border to the next one gives the rare word`() {
        for ((lang, typed, meant) in cases) {
            val r = corrector(lang).correct(typed, null, touches(lang, typed, meant, 0.5))
            assertEquals(r.toString(), meant, r.autoCorrection)
        }
        // After another word too.
        for (previous in listOf(BigramModel.START, "они", "а")) {
            val r = corrector("ru").correct("снейр", previous, touches("ru", "снейр", "снейп", 0.5))
            assertEquals("$previous: $r", "снейп", r.autoCorrection)
        }
    }

    @Test
    fun `a key hit in its middle keeps the unknown word`() {
        for ((lang, typed, meant) in cases.filter { it.second != "брелое" }) {
            val r = corrector(lang).correct(typed, null, touches(lang, typed, meant, 0.0))
            assertNull("$typed: $r", r.autoCorrection)
        }
    }

    @Test
    fun `without every touch the word is judged as before`() {
        for ((lang, typed, meant) in cases) {
            val c = corrector(lang)
            val none = c.correct(typed, null).autoCorrection
            assertEquals(typed, none, c.correct(typed, null, typed.map { null }).autoCorrection)
            if (typed == "снейр") assertNull(none)
            // The first letter's touch is not known: a word picked up from the text.
            val some = touches(lang, typed, meant, 0.5).toMutableList().also { it[0] = null }
            if (typed == "снейр") assertNull(c.correct(typed, null, some).autoCorrection)
        }
    }
}