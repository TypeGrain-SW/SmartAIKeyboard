package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.dm17ryk.smartaikeyboard.engine.Typos.Op
import com.github.dm17ryk.smartaikeyboard.engine.Typos.pickOp
import com.github.dm17ryk.smartaikeyboard.engine.Typos.typo

/**
 * Offline quality evaluation of the corrector.
 *
 * Benefit: frequent words are typed with one synthetic, geometry-based error and we check what
 * the space key would commit. Harm: rare but valid words that are not in the dictionary
 * (src/test/resources/eval/heldout_*.txt) must not be changed.
 *
 * The report is printed to stdout (see the test report); the asserts only guard against regressions.
 */
class CorrectorEvalTest {

    private class Tally {
        var fixed = 0; var wrong = 0; var missed = 0; var top3 = 0; var realWord = 0
        val total get() = fixed + wrong + missed
        fun pct(n: Int) = if (total == 0) "  -  " else "%5.1f".format(100.0 * n / total)
    }

    data class LangReport(val lang: String, val fixedPct: Double, val wrongPct: Double, val harmPct: Double)

    @Test
    fun evaluate() {
        val reports = listOf("en", "ru", "he").map { evaluate(it, Corrector.Config(), verbose = true) }
        for (r in reports) {
            assertTrue("${r.lang}: fixed ${r.fixedPct}", r.fixedPct >= MIN_FIXED_PCT)
            assertTrue("${r.lang}: harm ${r.harmPct}", r.harmPct <= MAX_HARM_PCT)
            assertTrue("${r.lang}: wrong ${r.wrongPct}", r.wrongPct <= MAX_WRONG_PCT.getValue(r.lang)) // #506
        }
    }

    /**
     * The Russian typos and rare words with the personal model of a tester (#475) as it loads: learned
     * while word swaps, completions and letters typed through the cursor counted as missed typos, so its
     * boldness is at the cap, one-letter words are "fixed" into other ones, and letters far apart on the
     * keyboard are learned as confusions. Printed next to the run with no personal model, with what the
     * corrector makes of the words that model learned to replace.
     */
    @Test
    fun `a polluted personal model (#475)`() {
        val plain = evaluate("ru", Corrector.Config(), verbose = false)
        val polluted = evaluate("ru", Corrector.Config(), verbose = false, personal = ::pollutedModel)
        println("POLLUTED ru: fixed %.1f wrong %.1f harm %.1f; without a personal model: fixed %.1f wrong %.1f harm %.1f".format(
            polluted.fixedPct, polluted.wrongPct, polluted.harmPct, plain.fixedPct, plain.wrongPct, plain.harmPct))
        val ru = TestData.corrector("ru").also { it.personal = pollutedModel() }
        val probes = listOf("т", "в", "о", "п", "ю", "е", "но", "ну", "на", "мен", "толь", "ьоль").map { typed ->
            "$typed -> " + listOf(BigramModel.START, "и", null).joinToString("/") { ru.correct(typed, it).autoCorrection ?: "=" }
        }
        println("POLLUTED ru probes (after a sentence end / after \"и\" / unknown context): $probes")
    }

    /** The tester's model of #475 in the saved form, as it loads. */
    private fun pollutedModel(): PersonalModel = PersonalModel.load("ru", POLLUTED.reader().buffered())

    /**
     * Parameter sweep, run only when app/build/sweep.txt exists. Each line: `oovLogPrior alpha missCost [splitCost]`.
     * Prints one fixed/wrong/harm row per language and setting.
     */
    @Test
    fun sweep() {
        val file = listOf(File("build/sweep.txt"), File("app/build/sweep.txt")).firstOrNull { it.isFile }
        org.junit.Assume.assumeTrue(file != null)
        val settings = file!!.readLines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
            val v = line.split(' ').map(String::toDouble)
            val base = Corrector.Config(oovLogPrior = v[0], alpha = v[1], missCost = v[2])
            if (v.size > 3) base.copy(splitCost = v[3]) else base
        }
        for (lang in listOf("en", "ru", "he")) for (cfg in settings) {
            val r = evaluate(lang, cfg, verbose = false, samples = SWEEP_SAMPLES)
            println("SWEEP %s oov=%5.1f alpha=%.1f miss=%.1f split=%.1f  fixed=%5.1f wrong=%5.1f harm=%5.1f".format(
                lang, cfg.oovLogPrior, cfg.alpha, cfg.missCost, cfg.splitCost, r.fixedPct, r.wrongPct, r.harmPct))
        }
    }

    /**
     * The same typos and rare words, each typed right after a word in another script (#195): an
     * English word after a Russian one, a Russian or Hebrew word after an English one. An English
     * correction there needs [Corrector.Config.otherScriptLead], so fewer typos are fixed and fewer
     * rare words changed; the report shows both. A Russian or Hebrew word after an English term is
     * an ordinary word of the text: its results must equal those with no word before.
     */
    @Test
    fun `after a word in another script`() {
        for ((lang, previous) in OTHER_SCRIPT_BEFORE) {
            val r = evaluate(lang, Corrector.Config(), verbose = true, previous = previous)
            if (lang == "en") {
                assertTrue("${r.lang}: fixed ${r.fixedPct}", r.fixedPct >= MIN_FIXED_OTHER_SCRIPT_PCT)
                assertTrue("${r.lang}: harm ${r.harmPct}", r.harmPct <= MAX_HARM_OTHER_SCRIPT_PCT)
            } else {
                assertEquals(evaluate(lang, Corrector.Config(), verbose = false), r)
            }
        }
    }

    /**
     * Spelling slips (#497): common words with one letter written by its sound (a slip of the
     * language's assets/spelling, in its direction), typed with no word before and at a sentence
     * start, and the held-out rare words, once with the keys alone (as before #497) and once with the
     * spelling channel. The keys' own typos are counted too: the spelling channel must leave them as
     * they were. Hebrew has no slips.
     */
    @Test
    fun `spelling slips (#497)`() {
        for (lang in listOf("en", "ru")) {
            val slips = TestData.spellingSlips(lang)
            val typos = spellingSlipTypos(lang, slips)
            val keyTypos = keyTypos(lang)
            val heldout = File(TestData.resourceDir, "eval/heldout_$lang.txt").readLines(Charsets.UTF_8)
                .take(SPELLING_HELDOUT_LINES.getValue(lang)).filter { it.isNotBlank() }
            val unknown = heldout.count { !TestData.lexicon(lang).contains(it) }
            assertTrue("$lang: only $unknown held-out words are still unknown", unknown >= MIN_SPELLING_UNKNOWN)
            val runs = listOf("keys only" to SpellingSlips.EMPTY, "spelling" to slips).map { (name, s) ->
                val c = TestData.corrector(lang, slips = s)
                val none = tally(c, typos, null)
                val start = tally(c, typos, BigramModel.START)
                val keys = tally(c, keyTypos, null)
                val harm = heldout.count { c.correct(it).autoCorrection != null }
                val harmStart = heldout.count { c.correct(it, BigramModel.START).autoCorrection != null }
                println("SPELLING %s %-9s slips (%d): fixed %5.1f wrong %4.1f | at a start: fixed %5.1f wrong %4.1f | key typos (%d): fixed %5.1f wrong %4.1f | rare words changed (%d): %4.1f%%, at a start %4.1f%%".format(
                    lang, name, typos.size, none.fixedPct, none.wrongPct, start.fixedPct, start.wrongPct,
                    keyTypos.size, keys.fixedPct, keys.wrongPct, heldout.size, 100.0 * harm / heldout.size, 100.0 * harmStart / heldout.size))
                SpellingRun(none, start, keys, harm, harmStart)
            }
            val (before, after) = runs
            assertTrue("$lang: slips fixed ${after.none.fixedPct} vs ${before.none.fixedPct}", after.none.fixedPct >= before.none.fixedPct + MIN_SPELLING_GAIN_PCT)
            assertTrue("$lang: slips at a start fixed ${after.start.fixedPct} vs ${before.start.fixedPct}", after.start.fixedPct >= before.start.fixedPct + MIN_SPELLING_GAIN_PCT)
            assertEquals("$lang: the keys' typos fixed", before.keys.fixed, after.keys.fixed)
            assertTrue("$lang: rare words changed ${after.harm} vs ${before.harm}", after.harm - before.harm <= MAX_SPELLING_HARM)
            assertTrue("$lang: rare words changed at a start ${after.harmStart} vs ${before.harmStart}", after.harmStart - before.harmStart <= MAX_SPELLING_HARM)
        }
    }

    private class SpellingTally(var fixed: Int = 0, var wrong: Int = 0, var total: Int = 0) {
        val fixedPct get() = 100.0 * fixed / total
        val wrongPct get() = 100.0 * wrong / total
    }

    private class SpellingRun(val none: SpellingTally, val start: SpellingTally, val keys: SpellingTally, val harm: Int, val harmStart: Int)

    /** What [c] puts in for each typo of [typos] (typed to meant) after [previous]. */
    private fun tally(c: Corrector, typos: List<Pair<String, String>>, previous: String?) = SpellingTally().apply {
        for ((typed, meant) in typos) {
            total++
            when (c.correct(typed, previous).autoCorrection?.lowercase()) {
                meant -> fixed++
                null -> Unit
                else -> wrong++
            }
        }
    }

    /** Common words with one letter written for another by a slip of [slips], each not a dictionary word. */
    private fun spellingSlipTypos(lang: String, slips: SpellingSlips): List<Pair<String, String>> {
        val lexicon = TestData.lexicon(lang)
        val alphabet = lexicon.words().flatMapTo(HashSet()) { it.toList() }
        val typedFor = HashMap<Char, MutableList<Char>>()
        for (typed in alphabet.sorted()) for ((meant, _) in slips.meantFor(typed)) typedFor.getOrPut(meant) { ArrayList() } += typed
        val pool = DictionaryEvalInputs.topWords(lexicon, lang).filter { w -> w.length >= 4 && w.any { it in typedFor } }
        val rnd = Random(SEED)
        val out = ArrayList<Pair<String, String>>()
        while (out.size < SPELLING_SAMPLES) {
            val meant = pool[rnd.nextInt(pool.size)]
            val at = meant.indices.filter { meant[it] in typedFor }
            val i = at[rnd.nextInt(at.size)]
            val options = typedFor.getValue(meant[i])
            val typed = meant.substring(0, i) + options[rnd.nextInt(options.size)] + meant.substring(i + 1)
            if (!lexicon.contains(typed)) out += typed to meant
        }
        return out
    }

    /** Typos of the keys ([Typos], in-word errors only) of common words, each not a dictionary word. */
    private fun keyTypos(lang: String): List<Pair<String, String>> {
        val lexicon = TestData.lexicon(lang)
        val geometry = TestData.geometry(lang)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val pool = DictionaryEvalInputs.topWords(lexicon, lang).filter { w -> w.length >= 3 && w.all { it in letters } }
        val rnd = Random(SEED)
        val out = ArrayList<Pair<String, String>>()
        while (out.size < SPELLING_SAMPLES) {
            val meant = pool[rnd.nextInt(pool.size)]
            val typed = typo(meant, pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd) ?: continue
            if (!lexicon.contains(typed)) out += typed to meant
        }
        return out
    }

    /**
     * Words typed with several slips as on a phone (#543): each letter typed in place of its
     * neighbour touched on the border of the two keys, so the slip costs little
     * ([Typos.slipsWithTouches]). Common words of five letters or more with three and with four
     * in-word slips, and held-out rare words with one to three, all with no word before. A rare word
     * is meant as typed, so whatever replaces it is wrong. For each replacement that
     * [Corrector.Config.farSlipLead] holds back (the word is kept for [Corrector.Kept.FAR_SLIPS] and the
     * corrector without the rule, [Corrector.Config.nearSlips] past any count, puts a word in), the report says whether it was right. A wrong
     * word put in costs the user an undo and the word typed again, a right one held back a tap in
     * the strip: the lead must hold back fewer than two right corrections for each wrong one.
     */
    @Test
    fun `several slips (#543)`() {
        val held = listOf("en", "ru", "he").map { lang ->
            val corrector = TestData.corrector(lang, withContext = false)
            val noLead = TestData.corrector(lang, Corrector.Config(nearSlips = Int.MAX_VALUE), withContext = false)
            val lexicon = TestData.lexicon(lang)
            val geometry = TestData.geometry(lang)
            val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
            val pool = DictionaryEvalInputs.topWords(lexicon, lang).filter { w -> w.length >= 5 && w.all { it in letters } }
            val heldout = File(TestData.resourceDir, "eval/heldout_$lang.txt").readLines(Charsets.UTF_8)
                .filter { w -> w.isNotBlank() && !corrector.isKnown(w) && w.all { it in letters } }.take(SEVERAL_SLIPS_HELDOUT)
            val rnd = Random(SEED)
            fun slipped(word: String, slips: Int) =
                Typos.slipsWithTouches(word, slips, geometry, letters, rnd)?.takeUnless { corrector.isKnown(it.first) }
            val common = (3..4).map { slips ->
                SlipTally().apply {
                    repeat(SEVERAL_SLIPS_SAMPLES) {
                        val meant = pool[rnd.nextInt(pool.size)]
                        slipped(meant, slips)?.let { (typed, touches) -> count(corrector, noLead, typed, touches, meant) }
                    }
                }
            }
            val rare = SlipTally()
            for (slips in 1..3) for (word in heldout) slipped(word, slips)?.let { (typed, touches) -> rare.count(corrector, noLead, typed, touches, null) }
            for ((i, t) in common.withIndex()) {
                println("SEVERAL SLIPS %s common words, %d slips (%d): fixed %5.1f wrong %5.1f | held back by farSlipLead: right %d, wrong %d".format(
                    lang, i + 3, t.total, t.pct(t.fixed), t.pct(t.wrong), t.heldRight, t.heldWrong))
            }
            println("SEVERAL SLIPS %s rare words, 1-3 slips (%d): changed %5.1f | held back by farSlipLead: %d".format(
                lang, rare.total, rare.pct(rare.wrong), rare.heldWrong))
            Triple(lang, common.sumOf { it.heldRight }, common.sumOf { it.heldWrong } + rare.heldWrong)
        }
        for ((lang, right, wrong) in held) assertTrue("$lang: held back $right right, $wrong wrong", right < 2 * wrong)
    }

    /** [`several slips (#543)`]: what the corrector puts in, and what [Corrector.Config.farSlipLead] held back. */
    private class SlipTally {
        var total = 0; var fixed = 0; var wrong = 0; var heldRight = 0; var heldWrong = 0
        fun pct(n: Int) = 100.0 * n / total

        /** [meant]: the word meant, null for a rare word meant as typed. */
        fun count(corrector: Corrector, noLead: Corrector, typed: String, touches: List<Touch?>, meant: String?) {
            total++
            val r = corrector.correct(typed, null, touches)
            when (r.autoCorrection) {
                null -> if (r.kept == Corrector.Kept.FAR_SLIPS) {
                    when (noLead.correct(typed, null, touches).autoCorrection) {
                        null -> Unit
                        meant -> heldRight++
                        else -> heldWrong++
                    }
                }
                meant -> fixed++
                else -> wrong++
            }
        }
    }

    /**
     * Word pairs of the held-out sentences typed with the space between them missed (#293), in
     * their context (the word before them): once with both words right, once with one in-word slip
     * in one of them. Counts the pairs put back (fixed), the ones turned into something else
     * (wrong) and the ones left as typed (kept).
     */
    @Test
    fun `glued word pairs`() {
        val word = Regex("\\p{L}+")
        for (lang in listOf("en", "ru", "he")) {
            val corrector = TestData.corrector(lang)
            val geometry = TestData.geometry(lang)
            val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
            val rnd = Random(SEED)
            val exact = Tally()
            val slipped = Tally()
            // The pairs with a word of two letters, counted again on their own (#384); the loop below
            // skips one-letter words, which [oneLetterPairs] counts.
            val shortExact = Tally()
            val shortSlipped = Tally()
            fun count(tally: Tally, typed: String, expected: String, previous: String) {
                when (corrector.correct(typed, previous).autoCorrection) {
                    expected -> tally.fixed++
                    null -> tally.missed++
                    else -> tally.wrong++
                }
            }
            for (line in File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8)) {
                val words = word.findAll(line.lowercase()).map { it.value }.toList()
                for (i in 0 until words.lastIndex) {
                    val (left, right) = words[i] to words[i + 1]
                    if (minOf(left.length, right.length) < 2 || corrector.isKnown(left + right)) continue
                    val editLeft = rnd.nextBoolean()
                    val slip = typo(if (editLeft) left else right, pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd)
                        ?: continue
                    val typed = if (editLeft) slip + right else left + slip
                    if (corrector.isKnown(typed)) continue
                    val previous = words.getOrNull(i - 1) ?: BigramModel.START
                    count(exact, left + right, "$left $right", previous)
                    count(slipped, typed, "$left $right", previous)
                    if (minOf(Corrector.letterCount(left), Corrector.letterCount(right)) <= Corrector.MAX_SHORT_HALF) {
                        count(shortExact, left + right, "$left $right", previous)
                        count(shortSlipped, typed, "$left $right", previous)
                    }
                    if (exact.total == GLUED_PAIRS) break
                }
                if (exact.total == GLUED_PAIRS) break
            }
            println("GLUED %s %d pairs: exact fixed %s wrong %s kept %s; one slip fixed %s wrong %s kept %s".format(
                lang, exact.total, exact.pct(exact.fixed), exact.pct(exact.wrong), exact.pct(exact.missed),
                slipped.pct(slipped.fixed), slipped.pct(slipped.wrong), slipped.pct(slipped.missed)))
            println("GLUED %s %d with a word of two letters: exact fixed %d wrong %d; one slip fixed %d wrong %d".format(
                lang, shortExact.total, shortExact.fixed, shortExact.wrong, shortSlipped.fixed, shortSlipped.wrong))
            val slipFixedPct = 100.0 * slipped.fixed / slipped.total
            assertTrue("$lang: glued pairs with a slip fixed $slipFixedPct%", slipFixedPct >= MIN_GLUED_SLIP_FIXED_PCT)
            oneLetterPairs(lang, corrector, ::count)
        }
    }

    /**
     * Word pairs of the held-out sentences with a word of one letter ("в доме", "a cat"), which
     * [`glued word pairs`] leaves out, typed with the space missed (#384): once both words right,
     * once with one in-word slip in the longer word. Its own random numbers leave the other
     * figures as they were.
     */
    private fun oneLetterPairs(lang: String, corrector: Corrector, count: (Tally, String, String, String) -> Unit) {
        val word = Regex("\\p{L}+")
        val geometry = TestData.geometry(lang)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val rnd = Random(SEED + 1)
        val exact = Tally()
        val slipped = Tally()
        for (line in File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8)) {
            val words = word.findAll(line.lowercase()).map { it.value }.toList()
            for (i in 0 until words.lastIndex) {
                val (left, right) = words[i] to words[i + 1]
                val (leftLetters, rightLetters) = Corrector.letterCount(left) to Corrector.letterCount(right)
                if (minOf(leftLetters, rightLetters) != 1 || maxOf(leftLetters, rightLetters) < 2) continue
                if (corrector.isKnown(left + right)) continue
                val editLeft = leftLetters > rightLetters
                val slip = typo(if (editLeft) left else right, pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd)
                    ?: continue
                val typed = if (editLeft) slip + right else left + slip
                if (corrector.isKnown(typed)) continue
                val previous = words.getOrNull(i - 1) ?: BigramModel.START
                count(exact, left + right, "$left $right", previous)
                count(slipped, typed, "$left $right", previous)
                if (exact.total == ONE_LETTER_PAIRS) break
            }
            if (exact.total == ONE_LETTER_PAIRS) break
        }
        println("GLUED %s %d with a word of one letter: exact fixed %d wrong %d kept %d; one slip fixed %d wrong %d kept %d".format(
            lang, exact.total, exact.fixed, exact.wrong, exact.missed, slipped.fixed, slipped.wrong, slipped.missed))
    }

    /**
     * The spelling channel of [Typos] (#550): common words written with one letter the sound-alike
     * way (en "begining", ru "малако", he "טוב" for "תוב"), typed with no word before. Unlike the keys'
     * typos these do not sit near the meant letters, so only spelling work (#497) moves this line:
     * `SPELLING typos <lang> ...`.
     */
    @Test
    fun `spelling channel typos (#550)`() {
        for (lang in listOf("en", "ru", "he")) {
            val lexicon = TestData.lexicon(lang)
            val corrector = TestData.corrector(lang, withContext = false)
            val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
            val pool = DictionaryEvalInputs.topWords(lexicon, lang).filter { w -> w.length >= 4 && w.all { it in letters } }
            val rnd = Random(SEED + 2)
            val t = Tally()
            val examples = ArrayList<String>()
            var attempts = 0
            while (t.total < SPELLING_CHANNEL_SAMPLES && attempts++ < SPELLING_CHANNEL_SAMPLES * 20) {
                val meant = pool[rnd.nextInt(pool.size)]
                val typed = Typos.spelling(meant, lang, rnd) ?: continue
                if (corrector.isKnown(typed)) { t.realWord++; continue }
                val result = corrector.correct(typed)
                if (result.suggestions.take(3).any { it.text == meant } || result.autoCorrection == meant) t.top3++
                when (result.autoCorrection) {
                    meant -> t.fixed++
                    null -> t.missed++
                    else -> t.wrong++
                }
                if (examples.size < 400) examples += "$meant -> $typed"
            }
            println("SPELLING typos %s %d: fixed %s wrong %s missed %s top3 %s (%d more were another real word); e.g. %s".format(
                lang, t.total, t.pct(t.fixed), t.pct(t.wrong), t.pct(t.missed), t.pct(t.top3), t.realWord,
                examples.shuffled(Random(1)).take(8)))
            assertTrue("$lang: the spelling channel made only ${t.total} typos", t.total >= SPELLING_CHANNEL_SAMPLES)
        }
    }

    /** The channel makes its typos: one example per language and rule of [Typos.spellingVariants]. */
    @Test
    fun `spelling channel rules (#550)`() {
        val cases = listOf(
            Triple("en", "beginning", "begining"), Triple("en", "writing", "writting"), Triple("en", "receive", "recieve"),
            Triple("en", "possible", "possable"), Triple("en", "know", "now"), Triple("en", "wrong", "rong"),
            Triple("ru", "молоко", "малоко"), Triple("ru", "лес", "лис"), Triple("ru", "учится", "учиться"),
            Triple("ru", "ученик", "учиник"), Triple("ru", "ссора", "сора"), Triple("ru", "касса", "каса"),
            Triple("he", "טוב", "תוב"), Triple("he", "כל", "חל"), Triple("he", "סוף", "שוף"),
            Triple("he", "אני", "עני"), Triple("he", "טוב", "טב"), Triple("he", "בית", "בוית"),
        )
        for ((lang, word, slip) in cases) {
            val variants = Typos.spellingVariants(word, lang)
            assertTrue("$lang $word: $slip not in $variants", slip in variants)
            assertTrue("$lang $word: the word itself is no variant", word !in variants)
        }
        for (lang in listOf("en", "ru", "he")) {
            val rnd = Random(SEED)
            val word = cases.first { it.first == lang }.second
            val made = (0 until 50).mapNotNull { Typos.spelling(word, lang, rnd) }
            assertEquals("$lang: a spelling typo each time", 50, made.size)
        }
        assertEquals("a word no rule applies to", null, Typos.spelling("xyz", "en", Random(SEED)))
    }

    /** [previous]: the word typed before each typo and rare word; null for none. [personal]: makes the personal model to use. */
    private fun evaluate(
        lang: String,
        config: Corrector.Config,
        verbose: Boolean,
        samples: Int = SAMPLES,
        previous: String? = null,
        personal: (() -> PersonalModel)? = null,
    ): LangReport {
        val lexicon = TestData.lexicon(lang)
        val geometry = TestData.geometry(lang)
        val corrector = TestData.corrector(lang, config, withContext = false).also { c -> personal?.let { c.personal = it() } }
        val rnd = Random(SEED)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val pool = DictionaryEvalInputs.topWords(lexicon, lang)
            .filter { w -> w.length >= 3 && w.all { it in letters } }
        val common = pool.take(2000)

        val byOp = Op.entries.associateWith { Tally() }
        val wrongExamples = ArrayList<String>()
        val timesUs = ArrayList<Long>()
        repeat(samples) {
            val intended = pool[rnd.nextInt(pool.size)]
            val op = pickOp(rnd)
            val tally = byOp.getValue(op)
            when (op) {
                Op.EXTRA_SPACE -> {
                    val cut = 1 + rnd.nextInt(intended.length - 1)
                    val merged = corrector.tryMerge(intended.substring(0, cut), intended.substring(cut))
                    when (merged) {
                        intended -> tally.fixed++
                        null -> tally.missed++
                        else -> { tally.wrong++; wrongExamples += "${intended.substring(0, cut)}|${intended.substring(cut)} -> $merged ($intended)" }
                    }
                }
                else -> {
                    val second = common[rnd.nextInt(common.size)]
                    val expected = if (op == Op.MISSING_SPACE) "$intended $second" else intended
                    val typed = if (op == Op.MISSING_SPACE) intended + second else typo(intended, op, geometry, letters, rnd)
                    if (typed == null || corrector.isKnown(typed)) { tally.realWord++; return@repeat }
                    val t0 = System.nanoTime()
                    val result = corrector.correct(typed, previous)
                    timesUs += (System.nanoTime() - t0) / 1000
                    if (result.suggestions.take(3).any { it.text == expected } || result.autoCorrection == expected) tally.top3++
                    when (result.autoCorrection) {
                        expected -> tally.fixed++
                        null -> tally.missed++
                        else -> { tally.wrong++; if (wrongExamples.size < 400) wrongExamples += "$typed -> ${result.autoCorrection} ($expected)" }
                    }
                }
            }
        }

        val heldout = File(TestData.resourceDir, "eval/heldout_$lang.txt").readLines(Charsets.UTF_8)
            .filter { w -> w.isNotBlank() && !corrector.isKnown(w) }.take(samples)
        val changed = heldout.mapNotNull { w -> corrector.correct(w, previous).autoCorrection?.let { w to it } }
        val harmed = changed.map { (w, it) -> "$w -> $it" }
        // A rare word split into two, one of them of one or two letters (#384): a long word whose
        // ending happens to be a short dictionary word.
        val splitShort = changed.count { (_, it) -> ' ' in it && it.split(' ').any { half -> Corrector.letterCount(half) <= Corrector.MAX_SHORT_HALF } }

        val all = Tally().apply {
            byOp.values.forEach { fixed += it.fixed; wrong += it.wrong; missed += it.missed; top3 += it.top3; realWord += it.realWord }
        }
        val harmPct = 100.0 * harmed.size / heldout.size
        val report = LangReport(lang, 100.0 * all.fixed / all.total, 100.0 * all.wrong / all.total, harmPct)
        if (!verbose) return report
        val after = previous?.let { " after \"$it\"" } ?: ""
        println("===== $lang$after  (dictionary ${lexicon.size} words, $samples typos, ${heldout.size} held-out rare words)")
        println("%-14s %6s %6s %6s %6s %6s".format("error", "n", "fixed", "wrong", "missed", "top3"))
        (byOp.entries.map { it.key.name to it.value } + ("ALL" to all)).forEach { (name, t) ->
            println("%-14s %6d %6s %6s %6s %6s".format(name, t.total, t.pct(t.fixed), t.pct(t.wrong), t.pct(t.missed), t.pct(t.top3)))
        }
        println("typos that produced another valid word (need context, skipped): ${all.realWord}")
        timesUs.sort()
        println("SPEED: correct() avg %.2f ms, p50 %.2f ms, p95 %.2f ms, p99 %.2f ms, max %.2f ms".format(
            timesUs.average() / 1000, timesUs[timesUs.size / 2] / 1000.0, timesUs[timesUs.size * 95 / 100] / 1000.0,
            timesUs[timesUs.size * 99 / 100] / 1000.0, timesUs.last() / 1000.0))
        println("HARM: %.1f%% of valid rare words were changed".format(harmPct))
        println("HARM SPLIT: %d of %d valid rare words split, %d with a word of one or two letters".format(
            changed.count { ' ' in it.second }, heldout.size, splitShort))
        println("  wrong examples: " + wrongExamples.shuffled(Random(1)).take(15))
        println("  harm examples:  " + harmed.shuffled(Random(1)).take(15))
        return report
    }

    private companion object {
        const val SEED = 7
        const val SAMPLES = 3000
        /** Word pairs per language in [`glued word pairs`]. */
        const val GLUED_PAIRS = 500
        /** Regression guard: 2026-12-14, 49% (he) to 63% (ru) of glued pairs with a slip split right. */
        const val MIN_GLUED_SLIP_FIXED_PCT = 40.0
        const val SWEEP_SAMPLES = 700
        /** Word pairs per language with a word of one letter ([oneLetterPairs], #384). */
        const val ONE_LETTER_PAIRS = 300
        /** Shared with FrozenEval, which keeps these words out of the frozen split. */
        const val POOL_SIZE = DictionaryEvalInputs.TOP_RANKS
        /** Spelling-channel typos per language in [`spelling channel typos (#550)`]. */
        const val SPELLING_CHANNEL_SAMPLES = 1000
        /** Typos per language in [`spelling slips (#497)`], of each kind. */
        const val SPELLING_SAMPLES = 1500
        /** Common words typed per language and number of slips in [`several slips (#543)`]. */
        const val SEVERAL_SLIPS_SAMPLES = 2000
        /** Held-out rare words per language in [`several slips (#543)`], each typed with one, two and three slips. */
        const val SEVERAL_SLIPS_HELDOUT = 2000
        /**
         * Lines of `eval/heldout_<lang>.txt` read there: the ones that held its 2,000 unknown words on 2027-01-02. A count of
         * lines, not of unknown words: when a word of the sample comes into the dictionary, no other one takes its place, so the
         * numbers before and after are of the same words. A known one has to stay as typed like the others.
         */
        val SPELLING_HELDOUT_LINES = mapOf("en" to 2000, "ru" to 3807)
        /** With fewer unknown words than this among them the test says little: take more lines then. */
        const val MIN_SPELLING_UNKNOWN = 1500
        /** Regression guards (2026-12-17): the slips fixed 6 (en) and 11% (ru) with the keys alone, over 60% with the slips. */
        const val MIN_SPELLING_GAIN_PCT = 30.0
        /** Rare words of [SPELLING_HELDOUT_LINES] the spelling channel may change more than the keys alone (2026-12-17: 1 to 3). */
        const val MAX_SPELLING_HARM = 6
        // Regression guards, a few points around the tuned baseline (alpha 3, oov prior 4).
        const val MIN_FIXED_PCT = 45.0
        const val MAX_HARM_PCT = 20.0
        /** Wrong fixes (a typo turned into another word than the meant one), per language (#506; 2026-12-17: en 4.0, ru 3.0, he 7.2). */
        val MAX_WRONG_PCT = mapOf("en" to 6.0, "ru" to 5.0, "he" to 9.5)
        // After a word in another script fewer English typos are fixed by design (2026-12-10: 52%)
        // and far fewer rare words changed (6.0%).
        const val MIN_FIXED_OTHER_SCRIPT_PCT = 40.0
        const val MAX_HARM_OTHER_SCRIPT_PCT = 10.0
        /** A word in another script for each language's typos to follow. */
        val OTHER_SCRIPT_BEFORE = listOf("en" to "про", "ru" to "about", "he" to "about")

        /**
         * A personal model like the tester's of #475, in the saved form: boldness at its cap; fixes
         * that are word swaps (one-letter ones made twice, so trusted), prefix completions and two
         * real typos; confusions the tester's model has, most of letters far apart, and two more of
         * neighbouring keys.
         */
        val POLLUTED = listOf(
            "personal-model v1",
            "b\t1.5",
            "f\tт\tи\t2.0", "f\tо\tи\t2.0", "f\tю\tи\t1.0", "f\tв\tи\t2.0", "f\tп\tи\t2.0", "f\tи\tа\t1.0",
            "f\tи\tя\t1.0", "f\tе\tк\t1.0", "f\tно\tне\t1.0", "f\tну\tн\t1.0", "f\tтоль\tтолько\t6.0",
            "f\tмен\tменя\t1.0", "f\tслад\tсладких\t3.0", "f\tакку\tаккуратно\t1.0", "f\tве\tвсе\t1.0",
            "f\tут\tутро\t1.0", "f\tна\tнас\t1.0", "f\tпривкт\tпривет\t2.0", "f\tкоччит\tкосячит\t1.0",
            "c\tви\t3.0", "c\tпи\t2.0", "c\tти\t2.0", "c\tюи\t1.0", "c\tои\t2.0", "c\tиа\t1.0",
            "c\tия\t1.0", "c\tек\t1.0", "c\tто\t1.0", "c\tке\t2.0", "c\tыв\t1.0",
        ).joinToString("\n", postfix = "\n")
    }
}
