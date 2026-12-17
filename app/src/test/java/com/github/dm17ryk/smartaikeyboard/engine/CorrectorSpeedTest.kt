package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Speed of [Corrector.correct] on the words that froze the space bar on a phone (debug logs of
 * 2026-12-09: 0.5-2.5 s for 8-14 letter Russian words), with a learned personal model and touch
 * points, as on the phone.
 *
 * Prints the timings and writes every result to build/speed_digest.txt, so a speed-up can be
 * checked to change no suggestion and no correction.
 */
class CorrectorSpeedTest {

    @Test
    fun longWordsAreFast() {
        val corrector = TestData.corrector("ru")
        corrector.personal = learnedModel()
        val digest = StringBuilder()
        val times = ArrayList<Pair<String, Double>>()
        repeat(WARMUP) { WORDS.forEach { corrector.correct(it, CONTEXT, touches(it)) } }
        for (word in WORDS) {
            val runs = DoubleArray(RUNS)
            var result: Corrector.Result? = null
            for (r in 0 until RUNS) {
                corrector.correct(OTHER_WORD) // the same word twice in a row would reuse the result
                val t0 = System.nanoTime()
                result = corrector.correct(word, CONTEXT, touches(word))
                runs[r] = (System.nanoTime() - t0) / 1e6
            }
            runs.sort()
            times += word to runs[RUNS / 2]
            val res = result!!
            digest.append(word).append(" -> ").append(res.autoCorrection).append(" known=").append(res.typedIsKnown)
                .append(" typed=").append("%.6f".format(res.typedScore))
            res.suggestions.forEach { digest.append(" | ").append(it.text).append(' ').append(it.kind).append(' ').append("%.6f".format(it.score)) }
            digest.append('\n')
        }
        // resourceDir is <module>/src/test/resources.
        File(TestData.resourceDir, "../../../build/speed_digest.txt").writeText(digest.toString())
        times.forEach { (w, ms) -> println("SPEED %-16s %3d letters %8.2f ms".format(w, w.length, ms)) }
        val worst = times.maxOf { it.second }
        println("SPEED worst %.2f ms, total %.2f ms".format(worst, times.sumOf { it.second }))
        assertTrue("slowest word took $worst ms", worst < MAX_MS)
    }

    /**
     * A space after a long unknown word (a name) between common words: the keyboard asks for a merge
     * of the last three parts, then of the last two (#499 review). Each search runs once: one per
     * unknown part, one per grouping of two or more parts read with a slip; asked again, none.
     */
    @Test
    fun mergesSearchEachGroupingOnce() {
        val corrector = TestData.corrector("ru")
        corrector.personal = learnedModel()
        val parts = listOf("вчера", "ковальчукевич", "сказал")
        assertEquals("a name between two common words", listOf(true, false, true), parts.map(corrector::isKnown))
        repeat(WARMUP) { TestData.corrector("ru").tryMerge(parts, CONTEXT) }
        val before = corrector.mergeSearchCount.get()
        val t0 = System.nanoTime()
        corrector.tryMerge(parts, CONTEXT)
        corrector.tryMerge(parts.drop(1), parts[0])
        val ms = (System.nanoTime() - t0) / 1e6
        val searches = corrector.mergeSearchCount.get() - before
        println("SPEED merges of %s: %d searches, %.2f ms".format(parts, searches, ms))
        // At most the unknown name alone and the three groupings with it, (1-3), (1-2) and (2-3); here
        // 2, as no grouping makes a word and the parts are then never read apart.
        assertTrue("searches: $searches", searches <= MAX_MERGE_SEARCHES)
        assertTrue("merges took $ms ms", ms < MAX_MS)
        corrector.tryMerge(parts, CONTEXT)
        corrector.tryMerge(parts.drop(1), parts[0])
        assertEquals("the same parts again", searches, corrector.mergeSearchCount.get() - before)
    }

    @Test
    fun theSameWordIsComputedOnce() {
        val corrector = TestData.corrector("ru")
        val first = corrector.correct("руссктй", CONTEXT, touches("руссктй"))
        assertSame(first, corrector.correct("руссктй", CONTEXT, touches("руссктй")))
        assertNotSame(first, corrector.correct("руссктй", null, touches("руссктй")))
    }

    @Test
    fun learningInvalidatesTheReusedResult() {
        val corrector = TestData.corrector("ru")
        val model = PersonalModel("ru")
        corrector.personal = model
        val before = corrector.correct("руссктй")
        model.learnFix("руссктй", "русский")
        assertNotSame(before, corrector.correct("руссктй"))
        val again = corrector.correct("руссктй")
        corrector.addUserWord("руссктй")
        val after = corrector.correct("руссктй")
        assertNotSame(again, after)
        assertTrue(after.typedIsKnown)
        corrector.strength = 1.0
        assertNotSame(after, corrector.correct("руссктй"))
    }

    /** A user who has typed a lot: every key has a learned landing point, a few habits are known. */
    private fun learnedModel(): PersonalModel {
        val model = PersonalModel("ru")
        for (ch in ALPHABET) repeat(TOUCHES_PER_KEY) { i -> model.learnTouch(ch, Touch(0.05f * (i % 3 - 1), 0.12f)) }
        listOf("привет", "как", "дела", "человек", "русский", "работает").forEach { model.learnWord(CONTEXT, it) }
        model.learnFix("руссктй", "русский")
        model.learnFix("оаботает", "работает")
        return model
    }

    /** Each letter touched a little off its key centre, as fingers do. */
    private fun touches(word: String): List<Touch?> = word.indices.map { i -> Touch(0.1f * (i % 3 - 1), 0.15f) }

    private companion object {
        const val CONTEXT = "и"
        const val OTHER_WORD = "я"
        const val WARMUP = 3
        const val RUNS = 5
        /** More than PersonalModel needs before it trusts a key's landing point. */
        const val TOUCHES_PER_KEY = 20
        /** Regression guard on a desktop JVM (about 5 ms now, 31 ms before the cost table), with room for slow CI machines. */
        const val MAX_MS = 250.0
        /** One search for the unknown part alone, one for each grouping of parts read with a slip. */
        const val MAX_MERGE_SEARCHES = 4L
        const val ALPHABET = "йцукенгшщзхъфывапролджэячсмитьбюё"
        val WORDS = listOf(
            "прислушивпются", "тысячилетия", "подкмать", "билиберду", "нлситель", "представь",
            "произносит", "поддержать", "последние", "сращуже", "подражает", "словесная", "плнимают",
            "интересно", "настоящее", "особенно", "носителю", "рроблем", "задержания", "руссктй",
            "человек", "оаботает", "выспалмя", "жто", "ав",
        )
    }
}
