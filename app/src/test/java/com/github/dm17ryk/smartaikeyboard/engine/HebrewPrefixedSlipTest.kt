package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.sim.SimLanguage
import com.github.dm17ryk.smartaikeyboard.sim.SimTypists
import com.github.dm17ryk.smartaikeyboard.sim.Stroke
import com.github.dm17ryk.smartaikeyboard.sim.TypingSimulator
import java.io.File
import kotlin.random.Random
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

    /** What the user's fixes teach: ח hit for י, and ם for ן, [times] each. */
    private fun taught(times: Int) = TestData.corrector("he", withNames = true).also { c ->
        c.personal = PersonalModel("he").apply { repeat(times) { learnFix("חד", "יד"); learnFix("לאם", "לאן") } }
        assertTrue("learned", c.personal!!.confusionFactor('י', 'ח') < 1.0 && c.personal!!.confusionFactor('ן', 'ם') < 1.0)
    }

    @Test
    fun `a slip the user often makes does not stand for the touch`() {
        for (times in listOf(1, 8)) {
            val own = taught(times)
            for (word in listOf("החה", "ובכם")) {
                assertEquals("$word after $times, no touches", null, own.correct(word).autoCorrection)
                assertEquals("$word after $times, hit in the middle", null, own.correct(word, touches = touches(word, word, 0.0)).autoCorrection)
            }
            assertEquals("after $times, hit near its key", "היה", own.correct("החה", touches = touches("החה", "היה", 0.45)).autoCorrection)
        }
    }

    private fun withPersonal(learn: PersonalModel.() -> Unit) =
        TestData.corrector("he", withNames = true).also { it.personal = PersonalModel("he").apply(learn) }

    @Test
    fun `fixing the very slip by hand does not switch its correction off`() {
        for (times in listOf(1, 8)) for ((typed, meant) in slips) {
            val own = withPersonal { repeat(times) { learnFix(typed, meant) } }
            assertTrue("$typed: learned", meant in own.personal!!.fixesOf(typed))
            assertEquals("$typed after $times", meant, own.correct(typed, touches = touches(typed, meant, 0.45)).autoCorrection)
            assertEquals("$typed after $times, hit in the middle", null, own.correct(typed, touches = touches(typed, typed, 0.0)).autoCorrection)
        }
    }

    @Test
    fun `a word the user keeps or writes behind the prefix stays`() {
        // The part behind the prefix: of "החה" two letters, of "בהקשה" four.
        for ((typed, stem) in listOf("החה" to "חה", "בהקשה" to "הקשה")) {
            val meant = slips.toMap().getValue(typed)
            val near = touches(typed, meant, 0.45)
            val kept = TestData.corrector("he", withNames = true)
            assertEquals("$typed: before", meant, kept.correct(typed, touches = near).autoCorrection)
            assertTrue("$stem: kept", kept.addUserWord(stem, WordSource.UNDO))
            assertEquals("$typed, $stem kept", null, kept.correct(typed, touches = near).autoCorrection)
            val written = withPersonal { repeat(5) { learnWord(null, stem) } }
            assertTrue("$stem: counted", written.personal!!.wordCount(stem) > 0.0)
            assertEquals("$typed, $stem written", null, written.correct(typed, touches = near).autoCorrection)
            val whole = withPersonal { learnWord(null, typed) }
            assertEquals("$typed written", null, whole.correct(typed, touches = near).autoCorrection)
        }
    }

    @Test
    fun `the rule starts a fifth of a key off the middle, towards the meant letter`() {
        for ((typed, meant) in listOf("החה" to "היה", "שךי" to "שלי")) {
            assertEquals("$typed short of it", null, he.correct(typed, touches = touches(typed, meant, 0.15)).autoCorrection)
            assertEquals("$typed past it", meant, he.correct(typed, touches = touches(typed, meant, 0.25)).autoCorrection)
        }
    }

    @Test
    fun `a letter picked with the lens stays`() {
        val picked = touches("החה", "היה", 0.45).map { it?.copy(picked = true) }
        assertEquals(null, he.correct("החה", touches = picked).autoCorrection)
    }

    /** The touches of the simulated typist on the rare words behind a prefix, where it hit every key meant. */
    private val typedRight: List<Pair<String, List<Touch?>>> by lazy {
        val rare = File(TestData.resourceDir, "eval/heldout_he.txt").readLines(Charsets.UTF_8).map(String::trim)
            .filter { w -> w.all { it in 'א'..'ת' } && !he.inDictionary(w) && he.isKnown(w) }.distinct()
        val lang = SimLanguage.load("he")
        val keyboard = lang.keyboard()
        val typist = SimTypists.fitted(lang)(keyboard, Random(1187))
        (0 until ROUNDS).flatMap { rare }.mapNotNull { w ->
            val typed = TypingSimulator.type(w, keyboard, typist)
            val letters = typed.strokes.filterIsInstance<Stroke.Letter>()
            if (typed.slips.isNotEmpty() || letters.joinToString("") { it.text } != w) null else w to letters.map { it.touch }
        }
    }

    private fun changed(corrector: Corrector) =
        typedRight.mapNotNull { (w, touches) -> corrector.correct(w, touches = touches).autoCorrection?.let { "$w -> $it" } }

    @Test
    fun `right words behind a prefix hardly ever change, touched as the simulated typist touches them`() {
        assertTrue("${typedRight.size} words", typedRight.size >= 2000)
        val plain = changed(he)
        val own = changed(taught(1))
        val noMargin = changed(TestData.corrector("he", Corrector.Config(prefixedWordMargin = 0.0, prefixedWordMaxCost = 1.6), withNames = true))
        println("PREFIXED right words changed: ${plain.size} $plain; after a learned confusion ${own.size} $own; with no margin ${noMargin.size}; of ${typedRight.size}")
        val allowed = typedRight.size * MAX_CHANGED_PER_1000 / 1000
        assertTrue("$plain", plain.size <= allowed)
        assertTrue("$own", own.size <= allowed)
        assertTrue("the rule can act on these words: ${noMargin.size}", noMargin.size > 5 * allowed)
    }

    private companion object {
        const val ROUNDS = 3
        /** 3 of 2,022 changed when written ("בשחיטה" to "בשליטה"): a touch that leans far to the neighbour reads as a slip. */
        const val MAX_CHANGED_PER_1000 = 3
    }
}
