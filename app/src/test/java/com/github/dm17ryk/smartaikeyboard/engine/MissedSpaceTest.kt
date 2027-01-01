package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A very rare listed word that is two very common words with the space missed (#1200): "яне" is "я не", not the name Яне. */
class MissedSpaceTest {

    private val ru = TestData.corrector("ru", withNames = true)

    private fun offers(result: Corrector.Result) = result.suggestions.map { it.text.lowercase() }

    @Test
    fun `a rare name form that is a very frequent pair becomes the two words`() {
        for (before in listOf("ну", "и", "но", null)) assertEquals("after $before", "я не", ru.correct("яне", before).autoCorrection)
        assertEquals("я не", offers(ru.correct("яне", "ну")).first())
    }

    @Test
    fun `at a sentence start the capital is the keyboard's`() {
        assertEquals("Я не", ru.correct("Яне", BigramModel.START, autoCapital = true).autoCorrection)
    }

    @Test
    fun `typed with a capital by hand it stays`() {
        for (before in listOf("ну", "к", "позвони")) {
            for (name in listOf("Яне", "Ане")) assertEquals("$name after $before", null, ru.correct(name, before, ownCapital = true).autoCorrection)
        }
    }

    @Test
    fun `where the word before cannot stand before the two words the name stays`() {
        for (before in listOf("к", "позвони")) {
            val put = ru.correct("яне", before).autoCorrection
            assertTrue("$before: $put", put == null || ' ' !in put)
        }
    }

    @Test
    fun `ordinary words stay`() {
        for (word in listOf("также", "зато", "потом", "итак", "атак", "мыс", "ион", "томна", "вася", "ладе", "меняя", "вводе", "ивы")) {
            for (before in listOf("ну", "и", "вот", null)) {
                val put = ru.correct(word, before).autoCorrection
                assertTrue("$before $word: $put", put == null || ' ' !in put)
            }
        }
    }

    @Test
    fun `with weaker evidence the two words are only offered`() {
        val result = ru.correct("выдумаете", "если")
        assertEquals(null, result.autoCorrection)
        assertTrue("${offers(result)}", "вы думаете" in offers(result))
    }

    @Test
    fun `a word the user keeps or writes stays`() {
        val kept = TestData.corrector("ru", withNames = true).also { assertTrue(it.addUserWord("яне", WordSource.UNDO)) }
        assertEquals(null, kept.correct("яне", "ну").autoCorrection)
    }

    @Test
    fun `two slips that make a rare name form keep the meant word in the strip`() {
        val result = ru.correct("ладе", "ну")
        assertTrue("${result.autoCorrection} ${offers(result)}", result.autoCorrection == "даже" || "даже" in offers(result))
    }

    /** Every listed word, typed in lower case with no word before: what the rule puts in and what it only offers. */
    @Test
    fun `over the whole list few words change`() {
        for ((lang, most) in listOf("ru" to 1, "en" to 1, "he" to 0)) {
            val with = TestData.corrector(lang, withNames = true)
            val without = TestData.corrector(lang, Corrector.Config(missedSpaceLogProb = Double.NEGATIVE_INFINITY), withNames = true)
            val words = File(TestData.assetsDir, "dict/$lang.txt").useLines(Charsets.UTF_8) { lines ->
                lines.map { it.substringBefore('\t') }.filter { w -> w.length > 1 && w.all(Char::isLetter) && with.inDictionary(w) }.toList()
            }
            val changed = ArrayList<String>()
            val offered = ArrayList<String>()
            for (w in words.filter(with::mayBeMissedSpace)) {
                val new = with.correct(w)
                val old = without.correct(w)
                if (new.autoCorrection != old.autoCorrection) changed += "$w: ${old.autoCorrection} -> ${new.autoCorrection}"
                else if (offers(new) != offers(old)) offered += "$w: ${offers(new).firstOrNull { it !in offers(old) }}"
            }
            println("MISSED SPACE $lang: ${words.size} words, ${changed.size} changed $changed")
            println("MISSED SPACE $lang: ${offered.size} only offered $offered")
            assertTrue("$lang $changed", changed.size <= most)
        }
    }

    @Test
    fun `it costs a correction next to nothing`() {
        val off = TestData.corrector("ru", Corrector.Config(missedSpaceLogProb = Double.NEGATIVE_INFINITY), withNames = true)
        val words = listOf("яне", "ладе", "выбудете", "вася", "томна", "владетеля", "нянек", "сним")
        fun round(c: Corrector): Long {
            val start = System.nanoTime()
            for (w in words) for (p in listOf("ну", "и", "вот", "если", "что")) c.correct(w, p)
            return System.nanoTime() - start
        }
        repeat(20) { round(ru); round(off) }
        val times = List(30) { round(ru) to round(off) }
        val calls = words.size * 5
        println("MISSED SPACE us per correction: with %.1f without %.1f".format(
            times.map { it.first }.sorted()[15] / 1e3 / calls, times.map { it.second }.sorted()[15] / 1e3 / calls))
    }
}