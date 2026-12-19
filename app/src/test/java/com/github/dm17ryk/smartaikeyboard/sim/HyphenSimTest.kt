package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hyphenated words typed through the real typing path (#98) without their hyphen or with a space
 * for it (#177): the keyboard puts the hyphen back, and leaves real-word pairs alone.
 */
class HyphenSimTest {

    private val correctors = HashMap<String, Corrector>()

    private fun corrector(lang: String) = correctors.getOrPut(lang) { TestData.corrector(lang) }

    /** What the editor holds after an exact typist types [sentence] with correction on. */
    private fun typed(lang: String, sentence: String): String {
        val keyboard = SimKeyboard(TestData.letterRows(lang), TestData.shiftKey(lang))
        val strokes = TypingSimulator.strokes(sentence, keyboard, Typist(keyboard, EXACT, Random(SEED)))
        return TypingSimulator.replay(strokes, corrector(lang), correct = true).text
    }

    @Test
    fun `russian hyphens come back, real-word pairs stay`() {
        val cases = listOf(
            "ктото пришёл" to "кто-то пришёл",
            "кто то пришёл" to "кто-то пришёл",
            "он гдето рядом" to "он где-то рядом",
            "говори поруски" to "говори по-русски",
            "говори по русски" to "говори по-русски",
            "изза дождя" to "из-за дождя",
            "из за дождя" to "из-за дождя",
            "вопервых это неправда" to "во-первых это неправда",
            "Ктото пришёл" to "Кто-то пришёл",
            "я также думаю" to "я также думаю",
            "я так же думаю" to "я так же думаю",
            "я тоже пойду" to "я тоже пойду",
            "как будто во сне" to "как будто во сне",
            "это то что нужно" to "это то что нужно",
        )
        for ((input, expected) in cases) assertEquals(input, expected, typed("ru", input))
    }

    @Test
    fun `english hyphens follow the dictionary`() {
        assertEquals("he wore a t-shirt", typed("en", "he wore a tshirt"))
        assertEquals("send me an email", typed("en", "send me an email"))
        assertEquals("the car broke down", typed("en", "the car broke down"))
        // #586: a stray "a" before a word at a sentence start is no hyphenated "a-here".
        val ahere = typed("en", "Ahere it is")
        assertTrue(ahere, !ahere.contains('-'))
    }

    /**
     * The eval sentences that have hyphenated words, typed exactly but with every hyphen left out or
     * replaced by a space. Prints how many of those words came back and how many other words changed.
     */
    @Test
    fun `hyphenated words of the eval sentences`() {
        val report = StringBuilder("Hyphen sim: eval sentences with hyphenated words, exact typist\n")
        val failures = ArrayList<String>()
        for (lang in listOf("ru", "en")) {
            val sentences = File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8)
                .filter { line -> TypingSimulator.words(line).any(::isHyphenated) }
            for ((variant, glue) in listOf("joined" to "", "spaced" to " ")) {
                var hyphenated = 0; var restored = 0; var others = 0; var broken = 0
                val missed = ArrayList<String>()
                val changed = ArrayList<String>()
                for (sentence in sentences) {
                    val intended = TypingSimulator.words(sentence)
                    val input = sentence.replace(WORD_HYPHEN, glue)
                    val out = TypingSimulator.align(intended, TypingSimulator.words(typed(lang, input)))
                    intended.forEachIndexed { i, word ->
                        if (isHyphenated(word)) {
                            hyphenated++
                            if (out[i] == word) restored++ else missed += "$word -> ${out[i]}"
                        } else {
                            others++
                            // Parts of a hyphenated word left apart line up after the word before
                            // them ("есть дочка"); only a word that is itself different counts.
                            if (out[i]?.substringBefore(' ') != word) { broken++; changed += "$word -> ${out[i]}" }
                        }
                    }
                }
                // No hyphenated words means the eval data went missing: say so, rather than report NaN%.
                if (hyphenated == 0) { failures += "$lang $variant: no hyphenated words in the eval sentences"; continue }
                report.appendLine("%s %-6s sentences %3d  hyphenated words %3d  restored %3d (%.0f%%)  other words changed %d of %d"
                    .format(lang, variant, sentences.size, hyphenated, restored, 100.0 * restored / hyphenated, broken, others))
                report.appendLine("  not restored: " + missed.take(EXAMPLES))
                report.appendLine("  other words changed: " + changed.take(EXAMPLES))
                if (broken > others * MAX_OTHER_CHANGED) failures += "$lang $variant: changed $broken of $others other words"
            }
        }
        print(report)
        // A convenience copy, as TypingSimulatorTest does; a failure to write it must not hide the assert below.
        runCatching {
            val file = File(TestData.resourceDir, "../../../build/hyphen-sim.txt").normalize()
            file.parentFile?.mkdirs()
            file.writeText(report.toString(), Charsets.UTF_8)
        }.onFailure { println("hyphen-sim.txt not written: $it") }
        assertTrue(failures.joinToString("; "), failures.isEmpty())
    }

    /** A hyphen with letters on both sides of it; an empty or all-punctuation token is not hyphenated. */
    private fun isHyphenated(word: String): Boolean {
        val w = word.trim { !it.isLetter() }
        return w.isNotEmpty() && w.indexOf('-') in 1 until w.lastIndex
    }

    private companion object {
        const val SEED = 177
        /** A hyphen inside a word, not a dash between words. */
        val WORD_HYPHEN = Regex("(?<=\\p{L})-(?=\\p{L})")
        const val EXAMPLES = 25
        /** Share of the words without a hyphen that may change (those sentences hold other typos' fixes). */
        const val MAX_OTHER_CHANGED = 0.03
        /** Hits every key at its centre and never loses or doubles a press. */
        val EXACT = TypistProfile("exact", aim = 0.0, travel = 0.0, overshoot = 0.0, low = 0.0, lost = 0.0, double = 0.0)
    }
}
