package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The user's Never suggest words (#45) in the corrector and the learner: never in the strip, never put
 * in on their own, never learned, and still kept when typed in full.
 */
class NeverSuggestCorrectorTest {

    private fun blocked(vararg words: String) = BlockedWords.of(words.toList())

    private fun Corrector.Result.texts() = suggestions.map { it.text.lowercase() }

    // ------------------------------------------------------------ never suggested, never put in

    @Test
    fun `a blocked word is never the correction and never in the strip`() {
        val en = TestData.corrector("en")
        val before = en.correct("hrllo")
        assertEquals("hello", before.autoCorrection)
        assertTrue(before.suggestions.toString(), "hello" in before.texts())

        en.blocked = blocked("Hello") // the cached answer is not reused
        val after = en.correct("hrllo")
        assertNull(after.autoCorrection)
        assertEquals(Corrector.Kept.BLOCKED, after.kept)
        assertFalse(after.suggestions.toString(), "hello" in after.texts())
        assertTrue("the strip still has other words", after.suggestions.isNotEmpty())
    }

    @Test
    fun `in Russian and Hebrew, in any case`() {
        // Without the list, the word is offered: so its absence below is the list's doing.
        val ruPlain = TestData.corrector("ru")
        listOf("привкт", "Привкт").forEach { typed ->
            val r = ruPlain.correct(typed)
            assertEquals(typed, "привет", r.autoCorrection?.lowercase())
            assertTrue(r.suggestions.toString(), "привет" in r.texts())
        }
        val hePlain = TestData.corrector("he").correct("שלומ")
        assertEquals("שלום", hePlain.autoCorrection)
        assertTrue(hePlain.suggestions.toString(), "שלום" in hePlain.texts())

        val ru = TestData.corrector("ru").apply { blocked = blocked("ПРИВЕТ") }
        listOf("привкт", "Привкт").forEach { typed ->
            val r = ru.correct(typed)
            assertNotEquals(typed, "привет", r.autoCorrection?.lowercase())
            assertFalse(r.suggestions.toString(), "привет" in r.texts())
        }
        val he = TestData.corrector("he").apply { blocked = blocked("שלום") }
        val r = he.correct("שלומ")
        assertNotEquals("שלום", r.autoCorrection)
        assertFalse(r.suggestions.toString(), "שלום" in r.texts())
    }

    @Test
    fun `a word saved with yo is not offered for the word with ye`() {
        val ru = TestData.corrector("ru")
        assertEquals("the baseline offers it", "привет", ru.correct("привкт").autoCorrection?.lowercase())
        ru.blocked = blocked("привёт") // not a real spelling: it only has to fold to the same key
        assertFalse(ru.correct("привкт").texts().contains("привет"))
    }

    @Test
    fun `a completion of a blocked word is not offered`() {
        val en = TestData.corrector("en")
        val word = en.correct("hel").suggestions.first().text.lowercase()
        en.blocked = blocked(word)
        assertFalse(word in en.correct("hel").texts())
        assertNotEquals(word, en.correct("hel").autoCorrection?.lowercase())
    }

    @Test
    fun `a name is not written with its capitals when it is blocked`() {
        val en = TestData.corrector("en", withNames = true)
        assertEquals("Paris", en.correct("parsi", "in").autoCorrection)
        en.blocked = blocked("paris")
        val r = en.correct("parsi", "in")
        assertNotEquals("Paris", r.autoCorrection)
        if (r.autoCorrection == null) assertFalse("no capitals without a correction", r.capitalized)
        // Typed in full, the name is not capitalized for the user either: that would put it in.
        assertNull(en.correct("paris", "in").autoCorrection)
        assertFalse(r.suggestions.toString(), "paris" in r.texts())
    }

    @Test
    fun `two typed parts are never merged into a blocked word`() {
        val en = TestData.corrector("en")
        assertEquals("hello", en.tryMerge("hel", "lo"))
        en.blocked = blocked("hello")
        assertNull(en.tryMerge("hel", "lo"))
        assertNull(en.tryMerge(listOf("he", "l", "lo")))
        val ru = TestData.corrector("ru")
        assertEquals("кто-то", ru.hyphenWord(listOf("кто", "то")))
        ru.blocked = blocked("Кто-то")
        assertNull(ru.hyphenWord(listOf("кто", "то")))
    }

    // ------------------------------------------------------------ still typable

    @Test
    fun `a blocked word typed in full is kept as typed`() {
        val en = TestData.corrector("en").apply { blocked = blocked("hello") }
        listOf("hello", "Hello", "HELLO").forEach { typed ->
            assertTrue(typed, en.isKnown(typed))
            assertNull(typed, en.correct(typed).autoCorrection)
        }
        val ru = TestData.corrector("ru").apply { blocked = blocked("блин") }
        assertNull(ru.correct("блин").autoCorrection)
        assertNull(ru.correct("Блин").autoCorrection)
    }

    @Test
    fun `a learned word put on the list stays a word the user can type`() {
        val en = TestData.corrector("en")
        assertTrue(en.addUserWord("zorbly"))
        en.blocked = blocked("zorbly")
        assertTrue(en.isKnown("zorbly"))
        assertNull(en.correct("zorbly").autoCorrection)
        assertFalse(en.correct("zorbl").texts().contains("zorbly"))
    }

    // ------------------------------------------------------------ never learned

    @Test
    fun `a blocked word is never added to the learned words nor counted as used`() {
        val en = TestData.corrector("en").apply { blocked = blocked("Zorbly") }
        assertFalse(en.addUserWord("zorbly"))
        assertFalse(en.isKnown("zorbly"))

        val used = mutableListOf<String>()
        val other = TestData.corrector("en").apply { onWordUsed = { used += it } }
        other.addUserWord("zorbly")
        other.addUserWord("quixly")
        other.blocked = blocked("zorbly")
        other.noteUsed("zorbly")
        other.noteUsed("quixly")
        assertEquals(listOf("quixly"), used)
    }

    @Test
    fun `the personal model learns nothing of a blocked word`() {
        val model = PersonalModel("en")
        val en = TestData.corrector("en").apply { personal = model; blocked = blocked("damn") }
        assertEquals("the corrector hands its list to its model", en.blocked, model.blocked)

        model.learnWord(null, "damn")
        model.learnWord("damn", "it")
        model.learnWord("oh", "damn")
        model.learnFix("dmn", "damn")
        model.learnFix("damn", "dam")
        repeat(3) { model.learnKeptOverCorrection("damn") }

        assertEquals(0.0, model.wordCount("damn"), 0.0)
        assertEquals("the next word is still learned", 1.0, model.wordCount("it"), 0.0)
        assertEquals("but not as following the blocked word", 0.0, model.pairBonus("damn", "it"), 0.0)
        assertEquals(0.0, model.fixCount("dmn", "damn"), 0.0)
        assertEquals(0.0, model.fixCount("damn", "dam"), 0.0)
        assertEquals(0.0, model.keptOverCorrectionCount("damn"), 0.0)
    }

    @Test
    fun `a model set after the list gets the list too`() {
        val en = TestData.corrector("en").apply { blocked = blocked("damn") }
        val model = PersonalModel("en")
        en.personal = model
        assertEquals(en.blocked, model.blocked)
    }

    // ------------------------------------------------------------ no list, no change

    @Test
    fun `an empty list or one of unrelated words changes no answer`() {
        val inputs = listOf("hrllo" to null, "teh" to null, "hel" to null, "fsr" to "a", "the" to null, "alot" to null, "parsi" to "in")
        val plain = TestData.corrector("en", withNames = true)
        val empty = TestData.corrector("en", withNames = true).apply { blocked = BlockedWords.EMPTY }
        val unrelated = TestData.corrector("en", withNames = true).apply { blocked = blocked("zzyzx", "qwfp") }
        inputs.forEach { (typed, previous) ->
            val expected = plain.correct(typed, previous)
            assertEquals(typed, expected, empty.correct(typed, previous))
            assertEquals(typed, expected, unrelated.correct(typed, previous))
        }
        val ru = TestData.corrector("ru")
        val ruEmpty = TestData.corrector("ru").apply { blocked = BlockedWords.EMPTY }
        listOf("привкт", "вме", "ноч", "нлрм").forEach { assertEquals(it, ru.correct(it), ruEmpty.correct(it)) }
    }
}
