package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a new user is offered first (#1119): the bundled word lists, word pairs and names as the app reads them, nothing
 * learned, no neural model. Tatoeba, where the word pairs come from, is full of sentences about Tom and Mary; ordinary
 * talk is not (tools/dict_pairs/even_names.py).
 */
class FirstSuggestionsTest {

    @Test
    fun `the likeliest first words of a message are no names`() {
        for (lang in LANGUAGES) {
            val top = likeliest(lang, BigramModel.START)
            assertEquals("$lang: $top", emptyList<String>(), top.filter { isName(lang, it) })
        }
        assertEquals("i", likeliest("en", BigramModel.START).first())
        assertEquals("я", likeliest("ru", BigramModel.START).first())
        assertEquals("אני", likeliest("he", BigramModel.START).first())
    }

    @Test
    fun `the likeliest words after the commonest first words are no names`() {
        val names = LANGUAGES.flatMap { lang ->
            firstWords(lang).flatMap { first -> likeliest(lang, first).filter { isName(lang, it) }.map { "$lang: $first $it" } }
        }
        assertEquals(emptyList<String>(), names)
    }

    @Test
    fun `the first letter of a word offers no name`() {
        val names = ArrayList<String>()
        for (lang in LANGUAGES) {
            for ((typed, previous) in firstLetters(lang)) {
                val offered = correct(lang, typed, previous).suggestions.map { it.text }.filter { it.lowercase() != typed.lowercase() }
                // The strip has two places beside the word typed (LlmKeyboardService.renderSuggestions).
                offered.take(2).filter { isName(lang, it.lowercase()) }.mapTo(names) { "$lang: $previous $typed: $it" }
            }
        }
        assertEquals(emptyList<String>(), names)
    }

    @Test
    fun `the english I is written with its capital wherever it is offered`() {
        for (previous in listOf(BigramModel.START) + firstWords("en")) {
            assertEquals("after $previous", "I", correct("en", "i", previous).autoCorrection)
        }
        var offered = 0
        for ((typed, previous) in firstLetters("en")) {
            val result = correct("en", typed, previous)
            for (text in result.suggestions.map { it.text } + listOfNotNull(result.autoCorrection)) {
                assertTrue("$previous $typed: $text", text != "i" && !text.startsWith("i'"))
                if (text == "I") offered++
            }
        }
        assertTrue("I is offered", offered > 0)
    }

    /** What was taken from the names still counts after the word before, so no other word is likelier there than it was. */
    @Test
    fun `words seen that are not named count after the word before, and for no word`() {
        val lexicon = Lexicon.load("he\t60\nis\t30\ntom\t10\nmary\t5\n".reader().buffered())
        val named = BigramModel.load("<s> he\t5\n<s> is\t1\n<s> tom\t4\n<s> mary\t2\n".reader().buffered(), lexicon)
        val others = BigramModel.load("<s> he\t5\n<s> *\t5\n<s> is\t1\n<s> tom\t1\n<s> #\t1\n".reader().buffered(), lexicon)
        val start = lexicon.size
        assertEquals(named.pairs.total(start), others.pairs.total(start))
        assertEquals(named.pairs.types(start), others.pairs.types(start))
        for (word in listOf("he", "is")) {
            val id = lexicon.rank(word)!!
            assertEquals(word, named.logProb(start, id), others.logProb(start, id), 0.0)
            assertEquals(word, named.formLogProb(start, id), others.formLogProb(start, id), 0.0)
        }
        val tom = lexicon.rank("tom")!!
        assertTrue(others.logProb(start, tom) < named.logProb(start, tom))
    }

    private fun correct(lang: String, typed: String, previous: String) =
        corrector(lang).correct(typed, previous, autoCapital = previous == BigramModel.START)

    private fun corrector(lang: String) =
        correctors.getOrPut(lang) { TestData.corrector(lang, withAbbreviations = true, withNames = true) }

    /** Every letter key, at the start of a message (with the keyboard's capital) and after the commonest first words. */
    private fun firstLetters(lang: String): List<Pair<String, String>> {
        val letters = TestData.letterRows(lang).flatten().filter { it.length == 1 && it[0].isLetter() }
        return letters.map { it.uppercase() to BigramModel.START } + firstWords(lang).flatMap { first -> letters.map { it to first } }
    }

    /** The [FIRST_WORDS] commonest first words of a sentence that are no names. */
    private fun firstWords(lang: String): List<String> = likeliest(lang, BigramModel.START, FIRST_WORDS + 5).filterNot { isName(lang, it) }.take(FIRST_WORDS)

    /** The [count] likeliest words after [previous] by the word pairs, over the whole word list. */
    private fun likeliest(lang: String, previous: String, count: Int = 3): List<String> {
        val pairs = TestData.bigrams(lang)
        val lexicon = TestData.lexicon(lang)
        val context = pairs.contextId(previous) ?: error("$lang: no word $previous")
        return (0 until lexicon.size).map { it to pairs.logProb(context, it) }.sortedByDescending { it.second }.take(count).map { lexicon.word(it.first) }
    }

    /** A person's first name that is no ordinary word; for Hebrew, which has no capitals to tell one, the stock names. */
    private fun isName(lang: String, word: String): Boolean = word in STOCK_NAMES ||
        lang != "he" && word in given(lang) && corrector(lang).isCapitalOnly(word)

    private fun given(lang: String): Set<String> = givenNames.getOrPut(lang) {
        File(TestData.moduleDir, "../tools/wikidata_names/given_names_$lang.tsv").readLines().mapTo(HashSet()) { it.substringBefore('\t').lowercase() }
    }

    private companion object {
        val LANGUAGES = listOf("en", "ru", "he")
        const val FIRST_WORDS = 30
        val STOCK_NAMES = setOf(
            "tom", "mary", "sami", "yanni", "layla", "ziri", "john",
            "том", "тома", "томом", "томе", "мэри", "джон",
            "תום", "טום", "לתום", "שתום", "ותום", "מרי", "ומרי", "למרי", "סמי", "סאמי", "ג'ון", "ג'ק",
        )
        val correctors = HashMap<String, Corrector>()
        val givenNames = HashMap<String, Set<String>>()
    }
}
