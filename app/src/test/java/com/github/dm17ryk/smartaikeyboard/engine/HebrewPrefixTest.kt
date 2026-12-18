package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A typo in a word with an attached prefix that the dictionary lacks (#504): Hebrew writes its
 * prepositions, article and conjunctions as one word with the next, and the dictionary has
 * "מרגרינה" but not "במרגרינה". [Corrector.isKnown] accepted the word typed right, but a typo in it
 * ("במרגרינב") had no candidate: the search looked only for whole dictionary words.
 */
class HebrewPrefixTest {

    private val he = TestData.corrector("he")
    private val heAlone = TestData.corrector("he", withContext = false)
    private val lexicon = TestData.lexicon("he")

    @Test
    fun `a typo in a prefixed word the dictionary lacks is put right (#504)`() {
        // The held-out sentence of the engine review: "היא השתמשה במרגרינה כתחליף לחמאה".
        assertTrue(lexicon.contains("מרגרינה"))
        assertFalse(lexicon.contains("במרגרינה"))
        assertTrue(he.isKnown("במרגרינה"))
        for ((c, previous) in listOf(he to "השתמשה", he to BigramModel.START, heAlone to null)) {
            assertEquals("$previous", "במרגרינה", c.correct("במרגרינב", previous).autoCorrection)
        }
        // More words the dictionary has only without the prefix, a chain of two prefixes too
        // ("וב", "כש", "כשה"), each typed with a slip to a neighbouring key.
        for ((typed, meant) in listOf(
            "ונוכדה" to "ונועדה", "ומיניעם" to "ומיניים", "ובמרגרינב" to "ובמרגרינה", "לצאורות" to "לצרורות",
            "כשמםריעה" to "כשמפריעה", "כשהפילעם" to "כשהפילים",
        )) {
            assertFalse(meant, lexicon.contains(meant))
            assertEquals(typed, meant, he.correct(typed, BigramModel.START).autoCorrection)
            assertEquals(typed, meant, heAlone.correct(typed).autoCorrection)
        }
    }

    @Test
    fun `a prefixed word too unsure to put in is offered (#504)`() {
        // Each reads too much like a word of its own to be replaced, but the word meant is in the strip.
        for ((typed, meant) in listOf("ונדלטים" to "ונשלטים", "ולנסיפה" to "ולנזיפה")) {
            val r = he.correct(typed, BigramModel.START)
            assertNull(typed, r.autoCorrection)
            assertTrue("$typed: ${r.suggestions}", r.suggestions.any { it.text == meant })
        }
    }

    @Test
    fun `a prefixed word typed with a regular letter for its final one gets the final letter (#504)`() {
        // "פתרון" with "ו" in front, its last letter typed as "נ": no word ends so, and the
        // dictionary lacks "ופתרון". Without the prefix search it became "פתרון", the "ו" dropped.
        for ((typed, meant) in listOf("ופתרונ" to "ופתרון", "ותיכונ" to "ותיכון", "וצעדימ" to "וצעדים")) {
            assertFalse(meant, lexicon.contains(meant))
            assertEquals(typed, meant, he.correct(typed, BigramModel.START).autoCorrection)
        }
    }

    @Test
    fun `a dictionary word as close wins over a prefixed word (#504)`() {
        // "מסובךים": "מסובכים" (a final letter for its regular one) is in the dictionary; "מ" +
        // "סובלים" is one slip away, but a form the dictionary lacks never outscores a word it has.
        val r = he.correct("מסובךים", BigramModel.START)
        assertEquals("מסובכים", r.autoCorrection)
        val prefixed = r.suggestions.firstOrNull { it.text == "מסובלים" }
        if (prefixed != null) assertTrue(r.suggestions.first().score > prefixed.score)
    }

    @Test
    fun `two prefixes the language never chains are not stacked (#504)`() {
        // "ליד התחנה" glued with a slip: "ל" + "שהתחנה" ("ש" + "התחנה") would stack "ל" on "ש".
        // Glued pairs of the corrector eval that became such a word.
        for ((previous, typed, bad) in listOf(
            Triple("רכבת", "לדהתחנה", "לשהתחנה"), Triple("זו", "מונהחדשה", "מוהחדשה"),
            Triple("את", "הצתובשמחה", "הובשמחה"), Triple("היה", "בשקלמען", "בשלמען"),
        )) {
            val r = he.correct(typed, previous)
            assertTrue("$typed: ${r.autoCorrection}", r.autoCorrection != bad)
            assertTrue("$typed: ${r.suggestions}", r.suggestions.none { it.text == bad })
        }
    }

    @Test
    fun `a word typed right stays as typed (#504)`() {
        // Prefixed words the dictionary lacks, and dictionary words that start with a prefix letter.
        for (word in listOf("במרגרינה", "ונועדה", "כשמפריעה", "ופתרון", "כשהפילים", "מרגרינה", "המרגרינה", "מסובכים", "התפוזים")) {
            for ((c, previous) in listOf(he to BigramModel.START, he to "השתמשה", heAlone to null)) {
                val r = c.correct(word, previous)
                assertNull("$previous $word", r.autoCorrection)
                assertTrue(word, r.typedIsKnown)
            }
        }
    }

    @Test
    fun `rare words the dictionary lacks are hardly ever read as a prefixed word (#504)`() {
        val rare = File(TestData.resourceDir, "eval/heldout_he.txt").readLines(Charsets.UTF_8)
            .filter { w -> w.isNotBlank() && !heAlone.isKnown(w) }
        val intoPrefixed = rare.mapNotNull { w -> heAlone.correct(w).autoCorrection?.let { w to it } }
            .filter { (_, auto) -> ' ' !in auto && !lexicon.contains(auto) && heAlone.isKnown(auto) }
        println("PREFIX rare words read as a prefixed word: ${intoPrefixed.size} of ${rare.size}")
        assertTrue("$intoPrefixed", intoPrefixed.size * 100 <= rare.size * MAX_RARE_INTO_PREFIXED_PCT)
    }

    @Test
    fun `a learned word, a blocked word and an abbreviation are kept (#504)`() {
        val learned = TestData.corrector("he")
        learned.addUserWord("במרגרינב")
        assertNull(learned.correct("במרגרינב", BigramModel.START).autoCorrection)

        val blocked = TestData.corrector("he")
        blocked.blocked = BlockedWords.of(listOf("במרגרינה"))
        val r = blocked.correct("במרגרינב", BigramModel.START)
        assertTrue("${r.autoCorrection}", r.autoCorrection != "במרגרינה")
        assertTrue("${r.suggestions}", r.suggestions.none { it.text == "במרגרינה" })

        // An abbreviation behind a prefix is still written as one ("בצהל" -> "בצה״ל").
        val abbreviations = TestData.corrector("he", withAbbreviations = true)
        assertEquals("בצה״ל", abbreviations.correct("בצהל", BigramModel.START).autoCorrection)
    }

    @Test
    fun `prefixes are read from the rules and measured on the dictionary (#504)`() {
        val words = Lexicon.build(mapOf(
            "בית" to 100L, "ספר" to 80L, "גן" to 60L, "בבית" to 20L, "הבית" to 30L, "והבית" to 2L, "מרגרינה" to 5L,
        ))
        val prefixes = AttachedPrefixes(words, listOf("ו", "ה", "ב", "וה"))
        // Longest first, and the stem keeps MIN_STEM letters: "גן" behind "ב" is not searched.
        assertEquals(listOf("וה", "ו"), prefixes.of("והבית"))
        assertEquals(emptyList<String>(), prefixes.of("בגן"))
        // Every word of three letters or more counts (237 in all); "ב" is in front of one of them 20 times.
        assertEquals(kotlin.math.ln(20.0 / 237.0), prefixes.logShare("ב"), 1e-9)
        // Never more common than the rarest dictionary word.
        val floor = words.logProb(words.size - 1)
        assertEquals(floor, prefixes.logProb("ב", words.logProb("בית")!!), 1e-9)
        assertTrue(prefixes.logProb("ב", words.logProb("מרגרינה")!!) < floor)
        // "ב" + "הבית" stacks "ב" on "ה", a chain the rules lack; "ו" + "הבית" is the chain "וה".
        assertTrue(prefixes.stacks("ב", "הבית"))
        assertFalse(prefixes.stacks("ו", "הבית"))
        assertFalse(prefixes.stacks("ב", "מרגרינה"))
        // A language with no prefixes searches no stems.
        assertEquals(emptyList<String>(), AttachedPrefixes(words, emptyList()).of("והבית"))
    }

    @Test
    fun `long prefixed typos are fast (#504)`() {
        val words = listOf("ובמרגרינב", "כשהפילעם", "ושהתפקידעם", "וכשהמשתמשיןם", "שבשמוציהם", "ולהתפזאו", "והבאיגטד")
        repeat(3) { words.forEach { he.correct(it, BigramModel.START) } }
        val worst = words.maxOf { w ->
            he.correct("א")
            val t0 = System.nanoTime()
            he.correct(w, BigramModel.START)
            (System.nanoTime() - t0) / 1e6
        }
        println("PREFIX SPEED worst %.2f ms".format(worst))
        assertTrue("slowest word took $worst ms", worst < MAX_MS)
    }

    /**
     * Dictionary words that are a prefix and another dictionary word ("ב" + "מרגרינה") are left out
     * of the dictionary and typed with one in-word error, as [CorrectorEvalTest] types its words;
     * the words the dictionary keeps that no prefix reads ("plain") are typed the same way with the
     * same corrector. Prints fixed, wrong and missed, and how often the word was in the strip,
     * for each; and how many of the prefixed words typed right were changed.
     */
    @Test
    fun `prefixed words left out of the dictionary (eval, #504)`() {
        val source = TestData.source("he")
        val prefixes = source.rules.wordPrefixes
        val full = TestData.lexicon("he")
        val geometry = TestData.geometry("he")
        val letters = TestData.letterRows("he").flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        fun prefixOf(word: String, lex: Lexicon): String? = prefixes.sortedByDescending { it.length }.firstOrNull { p ->
            word.length - p.length >= AttachedPrefixes.MIN_STEM && word.startsWith(p) && lex.contains(word.substring(p.length))
        }
        val band = (EVAL_FROM until minOf(EVAL_TO, full.size)).map(full::word)
            .filter { w -> w.length >= EVAL_MIN_LETTERS && w.all { it in letters } }
        val rnd = Random(SEED)
        val heldOut = band.filter { prefixOf(it, full) != null }.shuffled(rnd).take(EVAL_WORDS).toSet()
        val plain = band.filter { w -> w !in heldOut && prefixes.none { w.startsWith(it) && full.contains(w.substring(it.length)) } }
            .shuffled(rnd).take(EVAL_WORDS)
        val misspellings = TestData.misspellings("he")
        val lex = source.open(LanguageEntry.WORDS)!!.use { Lexicon.load(it, misspellings.words + heldOut) }
        val corrector = Languages.buildCorrector(source.rules, lex, TestData.letterRows("he"), TestData.shiftKey("he"),
            misspellings = misspellings)

        class Tally { var fixed = 0; var wrong = 0; var missed = 0; var top3 = 0; var realWord = 0
            val wrongExamples = ArrayList<String>()
            val total get() = fixed + wrong + missed
            fun pct(n: Int) = if (total == 0) 0.0 else 100.0 * n / total
            override fun toString() = "n=%4d fixed %5.1f wrong %5.1f missed %5.1f top3 %5.1f (real words skipped %d)".format(
                total, pct(fixed), pct(wrong), pct(missed), pct(top3), realWord) }
        fun typeWithTypo(word: String, tally: Tally, intact: Tally?) {
            val typed = Typos.typo(word, Typos.pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd) ?: return
            if (corrector.isKnown(typed)) { tally.realWord++; return }
            val r = corrector.correct(typed)
            val prefix = prefixOf(word, lex)
            for (t in listOfNotNull(tally, intact?.takeIf { prefix != null && typed.startsWith(prefix) })) {
                if (r.autoCorrection == word || r.suggestions.take(3).any { it.text == word }) t.top3++
                when (r.autoCorrection) {
                    word -> t.fixed++
                    null -> t.missed++
                    else -> { t.wrong++; t.wrongExamples += "$typed -> ${r.autoCorrection} ($word)" }
                }
            }
        }
        val prefixed = Tally()
        val intact = Tally()
        val plainTally = Tally()
        var unknown = 0
        var changed = 0
        for (word in heldOut.sorted()) {
            if (!corrector.isKnown(word)) { unknown++; continue }
            if (corrector.correct(word).autoCorrection != null) changed++
            typeWithTypo(word, prefixed, intact)
        }
        plain.forEach { typeWithTypo(it, plainTally, null) }
        println("PREFIX-EVAL he: ${heldOut.size} prefixed words left out ($unknown unknown without them), typed right changed $changed")
        println("PREFIX-EVAL prefixed, one typo:        $prefixed")
        println("PREFIX-EVAL prefixed, prefix intact:   $intact")
        println("PREFIX-EVAL plain dictionary words:    $plainTally")
        println("PREFIX-EVAL prefixed, wrong: " + prefixed.wrongExamples.shuffled(Random(1)).take(EXAMPLES))
        assertEquals(0, changed)
        assertTrue("prefixed: $prefixed", prefixed.pct(prefixed.fixed) >= MIN_PREFIXED_FIXED_PCT)
    }

    private companion object {
        const val SEED = 504
        /** Regression guard on a desktop JVM, as [CorrectorSpeedTest]. */
        const val MAX_MS = 250.0
        /** 2026-12-17: 2 of 840 held-out rare words became a form only a prefix reads. */
        const val MAX_RARE_INTO_PREFIXED_PCT = 1
        /** The eval's words: ranks [EVAL_FROM] to [EVAL_TO] of the dictionary, [EVAL_MIN_LETTERS] letters or more. */
        const val EVAL_FROM = 3000
        const val EVAL_TO = 60_000
        const val EVAL_MIN_LETTERS = 5
        const val EVAL_WORDS = 1000
        /**
         * Regression guard: 2026-12-17, 21.2% of the prefixed typos fixed (2.9% before #504, when
         * only 9.3% had the word in the strip; 52.5% now).
         */
        const val MIN_PREFIXED_FIXED_PCT = 15.0
        const val EXAMPLES = 40
    }
}
