package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A wrong neighbour key that makes a prefix and a rare word (#1187): "החה" is ה and "חה", so it stayed for "היה". The likelier
 * word goes in where the touch was near its key; a real word behind a prefix stays.
 */
class HebrewPrefixedSlipTest {

    private val he = TestData.corrector("he", withNames = true)
    private val geometry = TestData.geometry("he")

    /** Each letter of [typed] hit in the middle of its key, but one that [meant] has another letter for: [share] of the way to that key. */
    private fun touches(typed: String, meant: String, share: Double) = typed.mapIndexed { i, c ->
        val (x, y) = geometry.center(c) ?: return@mapIndexed null // behind a long press
        val (mx, my) = geometry.center(meant[i])!!
        Touch(((mx - x) * share / geometry.keyWidth).toFloat(), ((my - y) * share / geometry.keyWidth).toFloat())
    }

    private val slips = listOf("החה" to "היה", "שךי" to "שלי", "בהקשה" to "בבקשה", "משנו" to "משהו")

    @Test
    fun `a slip that makes a prefix and a rare word is put right`() {
        for ((typed, meant) in slips) {
            assertTrue("$typed is known only behind a prefix", he.isKnown(typed) && !he.inDictionary(typed))
            assertEquals(typed, meant, he.correct(typed, touches = touches(typed, meant, 0.45)).autoCorrection)
        }
    }

    @Test
    fun `hit in the middle of its keys, or with no touch known, it stays`() {
        for ((typed, meant) in slips) {
            assertEquals(typed, null, he.correct(typed, touches = touches(typed, meant, 0.0)).autoCorrection)
            assertEquals(typed, null, he.correct(typed).autoCorrection)
        }
    }

    @Test
    fun `a word of the user stays`() {
        val (typed, meant) = slips.first()
        val near = touches(typed, meant, 0.45)
        for (source in listOf(WordSource.UNDO, WordSource.TYPED)) {
            val own = TestData.corrector("he")
            assertEquals("$source: before", meant, own.correct(typed, touches = near).autoCorrection)
            assertTrue("$source: learned", own.addUserWord(typed, source))
            assertEquals("$source: after", null, own.correct(typed, touches = near).autoCorrection)
        }
    }

    @Test
    fun `rare words behind a prefix stay as typed`() {
        val rare = File(TestData.resourceDir, "eval/heldout_he.txt").readLines(Charsets.UTF_8).map(String::trim)
            .filter { w -> w.all { it in 'א'..'ת' } && !he.inDictionary(w) && he.isKnown(w) }.distinct()
        assertTrue("${rare.size} words", rare.size >= 1000)
        assertEquals(emptyList<String>(), rare.mapNotNull { w -> he.correct(w, touches = touches(w, w, 0.0)).autoCorrection?.let { "$w -> $it" } })
    }
}