package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The learned capitals of a simulated user (#679): 200 made-up names written with a capital in two
 * messages each must all be put in, and 40 ordinary words written in lower case again and again, with
 * a capital twice by accident, must never be. The same for a capital after a comma ("Hi, Anna"), which
 * is off: the printed line says what switching it on would cost.
 */
class LearnedCapitalsEvalTest {
    private val syllables = listOf("zor", "bex", "quil", "lan", "mur", "dov", "kra", "sel", "vim", "tor")
    private val names = List(200) { i -> syllables[i % 10] + syllables[(i / 10) % 10] + syllables[(i / 100 + 3) % 10] + "q" }
    private val common = listOf(
        "table", "river", "window", "garden", "bridge", "candle", "forest", "mirror", "ladder", "basket",
        "pencil", "button", "ticket", "wallet", "pillow", "carpet", "bottle", "camera", "engine", "market",
        "island", "silver", "violin", "winter", "summer", "castle", "rocket", "anchor", "orange", "pepper",
        "meadow", "harbor", "lantern", "blanket", "compass", "puzzle", "saddle", "tunnel", "feather", "kettle",
    )

    private class User(afterComma: Boolean) {
        val corrector = TestData.corrector("en").also { it.personal = PersonalModel("en") }
        val capitals = LearnedCapitals()
        val learner = FinalEditLearner { corrector }.also { l ->
            l.capitals = { capitals }
            l.countAfterComma = afterComma
        }

        fun send(text: String) {
            text.split(' ').filter { it.isNotEmpty() }.forEach { learner.onCommitted(CommittedWord(it, it, false, null)) }
            learner.finish(text)
        }
    }

    private fun simulate(afterComma: Boolean): Triple<Int, Int, Int> {
        val u = User(afterComma)
        for (w in common) repeat(5) { u.send("we saw the $w there") }
        for (n in names) {
            val name = n.replaceFirstChar(Char::uppercase)
            u.send("today we met $name at home")
            u.send("later we called $name again")
        }
        // By accident: a capital twice in mid-sentence, once after a comma.
        for (w in common) {
            u.send("we saw ${w.replaceFirstChar(Char::uppercase)} there")
            u.send("hi, ${w.replaceFirstChar(Char::uppercase)} came by")
        }
        val namesPut = names.count { u.capitals.entryFor(it)?.putIn == true }
        val commonPut = common.count { u.capitals.entryFor(it)?.putIn == true }
        val commonRows = common.count { u.capitals.row(it) != null }
        return Triple(namesPut, commonPut, commonRows)
    }

    @Test
    fun `names are put in after two messages and ordinary words never, with and without the comma`() {
        val (off, offCommon, offRows) = simulate(afterComma = false)
        val (on, onCommon, onRows) = simulate(afterComma = true)
        println("learned capitals eval: names put in ${off}/200 (comma on: ${on}/200); ordinary words put in $offCommon/40 " +
            "(comma on: $onCommon/40); ordinary words with a row $offRows (comma on: $onRows)")
        assertEquals(200, off)
        assertEquals(200, on)
        assertEquals("an ordinary word written in lower case five times is not made a name by two accidents", 0, offCommon)
        assertEquals(0, onCommon)
        assertTrue(offRows <= onRows)
    }
}
