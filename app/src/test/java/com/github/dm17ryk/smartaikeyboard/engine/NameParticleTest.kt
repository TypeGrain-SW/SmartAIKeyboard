package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Particles of foreign names typed after a name ("Шарль де Голль") are no slips of a more common word (#899). */
class NameParticleTest {

    /** A corrector whose user writes "же", "да" and "дом" a lot: that is what put them in. */
    private fun corrector() = TestData.corrector("ru", withNames = true).also { c ->
        c.personal = PersonalModel("ru").apply { repeat(20) { for (word in listOf("же", "да", "дом", "ли", "день")) learnWord(null, word) } }
    }

    private val c = corrector()

    /** The first key hit towards its neighbour by [dx] key widths. */
    private fun touches(typed: String, dx: Float): List<Touch?> = List(typed.length) { Touch(if (it == 0) dx else 0f, 0f) }

    @Test
    fun `a particle stays after a name`() {
        for (name in listOf("Шарль", "Валери", "Леонардо", "Роберт", "Анна", "Вера")) for (particle in PARTICLES) {
            for (dx in listOf(0f, -0.4f, 0.4f)) {
                val r = c.correct(particle, name, touches(particle, dx))
                assertNull("$name $particle $dx: ${r.suggestions}", r.autoCorrection)
            }
        }
    }

    @Test
    fun `a particle stays after a word the dictionary lacks`() {
        for (word in listOf("Кожебрюн", "кожебрюн")) for (particle in PARTICLES) {
            assertNull("$word $particle", c.correct(particle, word).autoCorrection)
        }
        // And after another particle: "Кожебрюн де ла".
        assertNull(c.correct("ла", "де").autoCorrection)
    }

    @Test
    fun `a slip of the common word is still fixed after an ordinary word`() {
        for (word in listOf("ты", "так", "что", "это", "сказал", "Ты", "Так", "роза")) assertEquals(word, "же", c.correct("де", word).autoCorrection)
        for (word in listOf("так", "сказал")) assertEquals(word, "да", c.correct("ла", word).autoCorrection)
        // No name before it: the start of a sentence, or a number.
        assertEquals("же", c.correct("де", BigramModel.START).autoCorrection)
        assertEquals("же", c.correct("де", "5").autoCorrection)
    }

    private companion object {
        val PARTICLES = listOf("де", "да", "ди", "ла", "ле", "фон", "ван", "дер", "ден", "дель", "дю", "дос", "ду", "эль", "аль", "бен", "сан")
    }
}
