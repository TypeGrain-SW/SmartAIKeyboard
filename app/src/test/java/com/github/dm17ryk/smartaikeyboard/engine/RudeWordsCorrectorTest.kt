package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rude words in the corrector (#907), over every rude word of the shipped dictionaries: none is offered or
 * put in by itself, one typed in full stays, and an adult's setting or the user's own use brings them back.
 * The words are taken from the lists by their place, never written here; a failure names the place too.
 */
class RudeWordsCorrectorTest {

    private fun rudeCorrector(lang: String) = TestData.corrector(lang, withNames = true).apply { rude = TestData.rudeWords(lang) }

    /** The dictionary's rude words of [lang], the most used first. */
    private fun rudeWordsOf(lang: String): List<String> {
        val rude = TestData.rudeWords(lang)
        return TestData.lexicon(lang).words().filter { it in rude }
    }

    private fun Corrector.Result.offered(): List<String> = suggestions.map { it.text } + listOfNotNull(autoCorrection)

    /** [word] typed with one slip or not to its end: without its last letter, two letters swapped, one lost, one doubled. */
    private fun slips(word: String): List<String> {
        val mid = word.length / 2
        return listOf(
            word.dropLast(1),
            word.substring(0, mid - 1) + word[mid] + word[mid - 1] + word.substring(mid + 1),
            word.removeRange(mid, mid + 1),
            word.substring(0, mid) + word[mid] + word.substring(mid),
        ).filter { it.length >= 2 && it != word }.distinct()
    }

    @Test
    fun `no slip and no start of a word brings a rude word`() {
        for (lang in TestData.shippedLanguages) {
            val rude = TestData.rudeWords(lang)
            val corrector = rudeCorrector(lang)
            val plain = TestData.corrector(lang, withNames = true)
            var wouldOffer = 0
            rudeWordsOf(lang).forEachIndexed { i, word ->
                for ((k, typed) in slips(word).withIndex()) {
                    val own = BlockedWords.key(typed)
                    val shown = corrector.correct(typed).offered().filter { rude.rudeIn(it).isNotEmpty() && BlockedWords.key(it) != own }
                    assertTrue("$lang: rude word $i, slip $k: ${shown.size} rude offers", shown.isEmpty())
                    // Every tenth word is enough to show that the list is what hides them.
                    if (i % 10 == 0 && plain.correct(typed).offered().any { rude.rudeIn(it).isNotEmpty() }) wouldOffer++
                }
            }
            assertTrue("$lang: the list made no difference", wouldOffer > 10)
        }
    }

    @Test
    fun `a rude word typed in full is never changed by the list`() {
        for (lang in TestData.shippedLanguages) {
            val corrector = rudeCorrector(lang)
            val plain = TestData.corrector(lang, withNames = true)
            rudeWordsOf(lang).forEachIndexed { i, word ->
                val before = plain.correct(word).autoCorrection
                val after = corrector.correct(word).autoCorrection
                assertTrue("$lang: rude word $i", after == null || after == before)
                assertTrue("$lang: rude word $i is known", corrector.isKnown(word))
            }
        }
    }

    @Test
    fun `where a slip was corrected to a rude word, it is kept as typed`() {
        val en = rudeCorrector("en")
        val plain = TestData.corrector("en", withNames = true)
        val rude = TestData.rudeWords("en")
        var kept = 0
        for (word in rudeWordsOf("en")) for (typed in slips(word)) {
            val fix = plain.correct(typed).autoCorrection ?: continue
            if (rude.rudeIn(fix).isEmpty() || BlockedWords.key(fix) == BlockedWords.key(typed)) continue
            val r = en.correct(typed)
            assertNull(r.autoCorrection)
            assertEquals(Corrector.Kept.BLOCKED, r.kept)
            kept++
        }
        assertTrue("no slip was corrected to a rude word before", kept > 10)
    }

    @Test
    fun `an adult's setting offers them as other words, and off again hides them`() {
        val en = rudeCorrector("en")
        val plain = TestData.corrector("en", withNames = true)
        val rude = TestData.rudeWords("en")
        val typed = rudeWordsOf("en").flatMap(::slips).first { t -> plain.correct(t).autoCorrection?.let { rude.rudeIn(it).isNotEmpty() } == true }
        assertNull(en.correct(typed).autoCorrection)
        en.offerRude = true // the cached answer is not reused
        assertEquals(plain.correct(typed), en.correct(typed))
        en.offerRude = false
        assertNull(en.correct(typed).autoCorrection)
    }

    @Test
    fun `a rude word the user writes often, or saved, is offered as their own`() {
        val rude = TestData.rudeWords("en")
        val plain = TestData.corrector("en", withNames = true)
        val typed = rudeWordsOf("en").flatMap(::slips).first { t -> plain.correct(t).autoCorrection?.let { it in rude } == true }
        val word = plain.correct(typed).autoCorrection!!.lowercase()

        val model = PersonalModel("en")
        val byUse = rudeCorrector("en").apply { personal = model }
        repeat(Corrector.RUDE_TAUGHT_COUNT.toInt() - 1) { model.learnWord(null, word) }
        assertFalse("too early", byUse.correct(typed).offered().any { it.lowercase() == word })
        model.learnWord(null, word)
        assertTrue("written often", byUse.correct(typed).offered().any { it.lowercase() == word })

        val saved = rudeCorrector("en")
        saved.addUserWord(word, WordSource.HAND)
        assertTrue("saved", saved.correct(typed).offered().any { it.lowercase() == word })
    }

    @Test
    fun `parts are not joined into a rude word`() {
        for (lang in TestData.shippedLanguages) {
            val corrector = rudeCorrector(lang)
            val rude = TestData.rudeWords(lang)
            var before = 0
            val plain = TestData.corrector(lang, withNames = true)
            rudeWordsOf(lang).filter { it.length >= 4 && it.all(Char::isLetter) }.forEachIndexed { i, word ->
                val parts = listOf(word.take(word.length / 2), word.drop(word.length / 2))
                if (plain.tryMerge(parts)?.let { rude.rudeIn(it).isNotEmpty() } == true) before++
                assertTrue("$lang: rude word $i", corrector.tryMerge(parts)?.let(rude::rudeIn).orEmpty().isEmpty())
            }
            assertTrue("$lang: none was joined before", before > 0)
        }
    }

    @Test
    fun `the list changes nothing for other words`() {
        val samples = mapOf(
            "en" to listOf("hrllo", "teh", "the", "alot", "parsi", "assistnat", "clas", "shot", "duck"),
            "ru" to listOf("привкт", "вме", "ноч", "сравнени", "педикюр", "мандарин", "страховк"),
            "he" to listOf("שלומ", "תוד", "מזונ", "הזנה"),
        )
        for ((lang, words) in samples) {
            val rude = TestData.rudeWords(lang)
            val plain = TestData.corrector(lang, withNames = true)
            val corrector = rudeCorrector(lang)
            for (typed in words) {
                val expected = plain.correct(typed)
                val actual = corrector.correct(typed)
                assertEquals(typed, expected.autoCorrection, actual.autoCorrection)
                val fine = expected.suggestions.map { it.text }.filter { rude.rudeIn(it).isEmpty() }
                assertEquals(typed, fine, actual.suggestions.map { it.text }.take(fine.size))
            }
        }
    }

    @Test
    fun `a rude word is learned as any word is`() {
        val word = rudeWordsOf("en").first()
        val used = mutableListOf<String>()
        val model = PersonalModel("en")
        val en = rudeCorrector("en").apply { personal = model; onWordUsed = { used += it } }
        model.learnWord(null, word)
        assertEquals(1.0, model.wordCount(word), 0.0)
        assertNotNull(en.addUserWord(word))
        en.noteUsed(word)
        assertEquals(listOf(word), used)
    }
}
