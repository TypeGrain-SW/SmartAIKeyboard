package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Does the previous word help? Uses held-out sentences that were not counted into the bigram
 * files (src/test/resources/eval/sentences_*.txt).
 *
 * - Typos: one word per sentence gets a synthetic in-word error; we compare what space would
 *   commit without context and with the previous word as context. Typos that produce another
 *   dictionary word ("real-word" errors) can only be fixed with context and are counted apart.
 * - False alarms: every correctly typed dictionary word of every sentence is run with its
 *   context; with context a known word may now be replaced, and that must stay very rare.
 * - Rare-word harm: valid words missing from the dictionary (eval/heldout_*.txt) placed after a
 *   real previous word must not be changed more often than without context.
 */
class ContextEvalTest {

    private class Tally(val name: String) {
        var fixed = 0; var wrong = 0; var missed = 0
        val total get() = fixed + wrong + missed
        fun pct(n: Int) = if (total == 0) 0.0 else 100.0 * n / total
        fun add(result: String?, expected: String) = when (result) {
            expected -> fixed++
            null -> missed++
            else -> wrong++
        }
        override fun toString() = "%-26s n=%5d fixed %5.1f  wrong %5.1f  missed %5.1f".format(
            name, total, pct(fixed), pct(wrong), pct(missed))
    }

    @Test
    fun evaluate() {
        for (lang in listOf("en", "ru", "he")) {
            val r = evaluate(lang, Corrector.Config(), verbose = true)
            assertTrue("$lang: context made non-word typos worse", r.withContext.fixed >= r.noContext.fixed)
            assertTrue("$lang: false alarms ${r.falseAlarmPct}", r.falseAlarmPct <= MAX_FALSE_ALARM_PCT)
            assertTrue("$lang: rare-word harm ${r.harmNoContextPct} -> ${r.harmPct}",
                r.harmPct <= r.harmNoContextPct + MAX_EXTRA_HARM_PCT)
        }
    }

    /** Typos from a real typing session on a phone (2026-12-08) that the keyboard left alone. */
    @Test
    fun phoneSessionTypos() {
        val ru = TestData.corrector("ru")
        val cases = listOf<Triple<String?, String, String?>>(
            Triple(null, "неного", "немного"),   // missed letter inside
            Triple(null, "еально", "реально"),   // missed first letter
            Triple(null, "можн", "можно"),       // missed last letter
            Triple("не", "коччит", null),        // too far from any word to replace on its own
        )
        for ((prev, typed, expected) in cases) {
            assertEquals("$prev $typed", expected, ru.correct(typed, prev).autoCorrection)
        }
    }

    /**
     * Accidental spaces: a word split by an extra space, or with a letter near the space bar typed
     * as a space, must be joined back; neighbouring words of a sentence must not be glued together.
     */
    @Test
    fun accidentalSpaces() {
        for (lang in listOf("en", "ru", "he")) {
            val corrector = TestData.corrector(lang)
            val geometry = TestData.geometry(lang)
            val nearSpace = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }
                .filter { it.isLetter() && (geometry.spaceDistance(it) ?: 99.0) <= NEAR_SPACE }.toSet()
            val sentences = File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8)
                .map(::spacedTokens).filter { it.first.size >= 2 }
            val rnd = Random(SEED)
            val extra = IntArray(4); val instead = IntArray(4); val glued = IntArray(4) // fixed/n with ctx, fixed/n without
            // #499, drawn apart so the figures above stay as they were: a space for a letter with one
            // more slip in a piece (fixed, wrong, n with context; the same without), and two words
            // of a sentence, one of them with a slip, glued together (harm).
            val slipRnd = Random(SEED + 1)
            val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
            val insteadSlip = IntArray(6); val slipGlued = IntArray(4)
            val wrongExamples = ArrayList<String>()
            val slipExamples = ArrayList<String>()
            val slipGluedExamples = ArrayList<String>()
            for ((words, spaced) in sentences) {
                for (i in 0 until words.size - 1) { // false merges
                    // The keyboard only merges words that stand between spaces: never "can" + "t" in "can't".
                    if (!spaced[i] || !spaced[i + 1]) continue
                    val previous = previousOf(words, i)
                    glued[1]++
                    if (corrector.tryMerge(words[i], words[i + 1], previous) != null) {
                        glued[0]++; if (wrongExamples.size < 200) wrongExamples += "$previous [${words[i]} ${words[i + 1]}]"
                    }
                    glued[3]++
                    if (corrector.tryMerge(words[i], words[i + 1]) != null) glued[2]++
                    // The same pair with a slip in its longer word, which the dictionary then lacks.
                    val second = words[i + 1].length >= words[i].length
                    val word = if (second) words[i + 1] else words[i]
                    val slipped = Typos.typo(word, Typos.pickOp(slipRnd, Typos.IN_WORD_WEIGHTS), geometry, letters, slipRnd)
                    if (slipped == null || slipped.isEmpty() || corrector.isKnown(slipped)) continue
                    val (a, b) = if (second) words[i] to slipped else slipped to words[i + 1]
                    slipGlued[1]++; slipGlued[3]++
                    corrector.tryMerge(a, b, previous)?.let {
                        slipGlued[0]++; if (slipGluedExamples.size < 200) slipGluedExamples += "$previous [$a $b] -> $it"
                    }
                    if (corrector.tryMerge(a, b) != null) slipGlued[2]++
                }
                val positions = words.indices.filter { words[it].length >= 4 && TestData.lexicon(lang).contains(words[it]) }
                if (positions.isEmpty()) continue
                val i = positions[rnd.nextInt(positions.size)]
                val w = words[i]
                val previous = previousOf(words, i)
                val cut = 1 + rnd.nextInt(w.length - 1)
                tally(extra, corrector, w.substring(0, cut), w.substring(cut), previous, w)
                val holes = (1 until w.length - 1).filter { w[it] in nearSpace }
                if (holes.isNotEmpty()) {
                    val h = holes[rnd.nextInt(holes.size)]
                    val left = w.substring(0, h)
                    val right = w.substring(h + 1)
                    tally(instead, corrector, left, right, previous, w)
                    // One more slip in the longer piece (#499).
                    val inLeft = left.length >= right.length
                    val slipped = Typos.typo(if (inLeft) left else right, Typos.pickOp(slipRnd, Typos.IN_WORD_WEIGHTS), geometry, letters, slipRnd)
                    if (slipped != null && slipped.isNotEmpty()) {
                        val (a, b) = if (inLeft) slipped to right else left to slipped
                        insteadSlip[2]++
                        when (val merged = corrector.tryMerge(a, b, previous)) {
                            w -> insteadSlip[0]++
                            null -> {}
                            else -> { insteadSlip[1]++; if (slipExamples.size < 200) slipExamples += "$previous [$a $b] -> $merged ($w)" }
                        }
                        insteadSlip[5]++
                        when (corrector.tryMerge(a, b)) { w -> insteadSlip[3]++; null -> {}; else -> insteadSlip[4]++ }
                    }
                }
            }
            fun pct(a: IntArray, k: Int) = 100.0 * a[k] / maxOf(1, a[k + 1])
            fun pct3(a: IntArray, k: Int, n: Int) = 100.0 * a[k] / maxOf(1, a[n])
            println("===== $lang accidental spaces")
            println("extra space joined back:      %5.1f%% with context, %5.1f%% without (n=%d)".format(pct(extra, 0), pct(extra, 2), extra[1]))
            println("space instead of letter:      %5.1f%% with context, %5.1f%% without (n=%d)".format(pct(instead, 0), pct(instead, 2), instead[1]))
            println("space for letter + one slip:  %5.1f%% with context (wrong %4.1f%%), %5.1f%% without (wrong %4.1f%%) (n=%d)".format(
                pct3(insteadSlip, 0, 2), pct3(insteadSlip, 1, 2), pct3(insteadSlip, 3, 5), pct3(insteadSlip, 4, 5), insteadSlip[2]))
            println("real word pairs glued (harm): %5.2f%% with context, %5.2f%% without (n=%d)".format(pct(glued, 0), pct(glued, 2), glued[1]))
            println("pairs with a slip glued (harm): %5.2f%% with context, %5.2f%% without (n=%d)".format(pct(slipGlued, 0), pct(slipGlued, 2), slipGlued[1]))
            println("  glued: " + wrongExamples.shuffled(Random(1)).take(15))
            println("  slip pairs glued: " + slipGluedExamples.shuffled(Random(1)).take(15))
            println("  slip merges wrong: " + slipExamples.shuffled(Random(1)).take(15))
            assertTrue("$lang: glued ${pct(glued, 0)}", pct(glued, 0) <= MAX_GLUED_PCT)
        }
    }

    /**
     * A dictionary word split in two once the next word is finished ([Corrector.splitBack], #190).
     * Harm: every dictionary word of the sentences, followed by the next word after a space, read
     * with the word before it and the word after it: split, it was typed right and broken. Fixed:
     * two words of a sentence that make a dictionary word together ("а" + "так" = "атак"), typed
     * glued, with the words on both sides: split back into the very two words. The figures with
     * margins below and above [Corrector.Config.splitBackMargin] show how the margin was chosen.
     */
    @Test
    fun splitByNextWord() {
        val margins = listOf(0.0, 2.0, 4.0, 6.0, 8.0, 10.0)
        for (lang in listOf("en", "ru", "he")) {
            val corrector = TestData.corrector(lang)
            val lexicon = TestData.lexicon(lang)
            val margin = Corrector.Config().splitBackMargin
            val sentences = File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8)
                .map(::spacedTokens).filter { it.first.size >= 2 }
            var checked = 0
            val harmLeads = ArrayList<Pair<Double, String>>()
            var glued = 0
            val fixLeads = ArrayList<Double>()
            var wrongSplits = 0
            val missedExamples = ArrayList<String>()
            val fixedExamples = ArrayList<String>()
            for ((words, spaced) in sentences) {
                for (i in 0 until words.size - 1) {
                    if (!spaced[i + 1]) continue // the next word comes after a space, as the keyboard requires
                    val previous = previousOf(words, i)
                    val word = words[i]
                    if (lexicon.contains(word)) {
                        checked++
                        corrector.splitBack(word, previous, words[i + 1])?.let { s ->
                            harmLeads += s.lead to "$previous [$word] ${words[i + 1]} -> ${s.split}"
                        }
                    }
                    // Two words of the sentence typed glued, when that makes a dictionary word.
                    if (i + 2 >= words.size || !spaced[i + 2]) continue
                    val joined = word + words[i + 1]
                    if (!lexicon.contains(joined)) continue
                    glued++
                    val s = corrector.splitBack(joined, previous, words[i + 2])
                    when {
                        s == null -> fixLeads += Double.NEGATIVE_INFINITY
                        s.split == "$word ${words[i + 1]}" -> fixLeads += s.lead
                        else -> { fixLeads += Double.NEGATIVE_INFINITY; if (s.made) wrongSplits++ }
                    }
                    if ((s?.made != true) && missedExamples.size < 200) missedExamples += "$previous [$joined] ${words[i + 2]} (${s?.lead})"
                    if (s?.made == true && fixedExamples.size < 200) fixedExamples += "$previous [$joined] ${words[i + 2]} -> ${s.split} (%.1f)".format(s.lead)
                }
            }
            val harm = harmLeads.count { it.first > margin }
            val fixed = fixLeads.count { it > margin }
            println("===== $lang split by the next word (#190), margin %.1f".format(margin))
            println("SPLIT BY NEXT WORD %s: words typed right split %d of %d (%.3f%%); glued word pairs split back %d of %d (%.1f%%), split wrong %d".format(
                lang, harm, checked, 100.0 * harm / maxOf(1, checked), fixed, glued, 100.0 * fixed / maxOf(1, glued), wrongSplits))
            for (m in margins) {
                println("  margin %4.1f: typed right split %4d, glued pairs split back %4d of %d".format(
                    m, harmLeads.count { it.first > m }, fixLeads.count { it > m }, glued))
            }
            println("  highest leads of words typed right: " + harmLeads.sortedByDescending { it.first }.take(25)
                .map { "%.1f %s".format(it.first, it.second) })
            println("  glued pairs kept: " + missedExamples.shuffled(Random(1)).take(15))
            println("  glued pairs split back: " + fixedExamples.shuffled(Random(1)).take(15))
            assertTrue("$lang: words typed right split $harm of $checked", harm <= MAX_SPLIT_BY_NEXT_WORD)
        }
    }

    /**
     * Words no list has, kept as typed and read again with the word after them (#414), on the sentences that did not choose
     * [Corrector.Config.unknownSplitBackMargin] (every second one). Harm: held-out right words in the place of a word of a
     * sentence. Fixed: two words of a sentence typed glued that stayed as typed.
     */
    @Test
    fun splitUnknownByNextWord() {
        for ((lang, least) in listOf("en" to 25, "ru" to 55, "he" to 60)) {
            val c = TestData.corrector(lang)
            val lexicon = TestData.lexicon(lang)
            val slots = ArrayList<Triple<String, String, String>>()
            var kept = 0; var fixed = 0; var wrong = 0
            File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8).filterIndexed { i, _ -> i % 2 == 1 }.map(::spacedTokens).forEach { (w, spaced) ->
                for (i in 0 until w.size - 1) {
                    if (!spaced[i + 1]) continue
                    val previous = previousOf(w, i)
                    slots += Triple(previous, w[i], w[i + 1])
                    if (i + 2 >= w.size || !spaced[i + 2] || lexicon.contains(w[i] + w[i + 1])) continue
                    val r = c.correct(w[i] + w[i + 1], previous)
                    if (r.autoCorrection != null) continue
                    kept++
                    val s = c.splitBack(r.typed, previous, w[i + 2], r)?.takeIf { it.made } ?: continue
                    if (s.split == w[i] + " " + w[i + 1]) fixed++ else wrong++
                }
            }
            val rnd = Random(SEED)
            val harmed = ArrayList<String>()
            val right = File(TestData.resourceDir, "eval/heldout_$lang.txt").readLines(Charsets.UTF_8).map { it.trim().lowercase() }
                .filter { it.length > 1 && it.all(Char::isLetter) && !lexicon.contains(it) }
            // Each before the words that most often follow another, in the place of a word of a sentence, and with a capital too.
            val common = slots.groupingBy { it.third }.eachCount().entries.sortedByDescending { it.value }.take(COMMON_NEXT_WORDS).map { it.key }
            for (word in right) {
                val (previous, _, next) = slots[rnd.nextInt(slots.size)]
                for (typed in setOf(word, word.replaceFirstChar(Char::uppercase))) {
                    val r = c.correct(typed, previous)
                    if (r.autoCorrection != null) continue
                    (common + next).firstOrNull { c.splitBack(typed, previous, it, r)?.made == true }?.let { harmed += "$previous [$typed] $it" }
                }
            }
            println("SPLIT UNKNOWN BY NEXT WORD %s: glued pairs kept %d, then split right %d, wrong %d; right words split %d of %d %s".format(
                lang, kept, fixed, wrong, harmed.size, right.size, harmed.take(5)))
            assertTrue("$lang: right words split $harmed", harmed.size <= MAX_SPLIT_BY_NEXT_WORD)
            assertTrue("$lang: glued pairs split right $fixed of $kept", fixed >= least)
        }
    }

    /**
     * Every Hebrew word of the eval sentences and the held-out words that no list has and that counts as right (a prefix and a
     * listed word), typed right, before the most frequent next words: never split, as before the words no list has were (#414).
     */
    @Test
    fun rightPrefixedWordsAreNotSplit() {
        val c = TestData.corrector("he")
        val lexicon = TestData.lexicon("he")
        val sentences = File(TestData.resourceDir, "eval/sentences_he.txt").readLines(Charsets.UTF_8).map(::tokens)
        val held = File(TestData.resourceDir, "eval/heldout_he.txt").readLines(Charsets.UTF_8).map { it.trim() }
        val follows = HashMap<String, LinkedHashSet<String>>()
        for (w in sentences) for (i in 0 until w.size - 1) follows.getOrPut(w[i]) { LinkedHashSet() }.add(w[i + 1])
        val common = sentences.flatten().groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(COMMON_NEXT_WORDS).map { it.key }
        val right = (sentences.flatten() + held).toSet().filter { !lexicon.contains(it) && c.isKnown(it) }
        val harmed = ArrayList<String>()
        for (word in right) {
            val r = c.correct(word, BigramModel.START)
            if (r.autoCorrection != null) continue
            (common + follows[word].orEmpty()).firstOrNull { c.splitBack(word, BigramModel.START, it, r) != null }?.let { harmed += "$word $it" }
        }
        println("SPLIT PREFIXED BY NEXT WORD he: right words split ${harmed.size} of ${right.size}")
        assertTrue("right prefixed words checked ${right.size}", right.size > 100)
        assertTrue("right words split ${harmed.take(20)}", harmed.isEmpty())
    }

    private fun tally(t: IntArray, c: Corrector, left: String, right: String, previous: String, expected: String) {
        t[1]++; if (c.tryMerge(left, right, previous) == expected) t[0]++
        t[3]++; if (c.tryMerge(left, right) == expected) t[2]++
    }

    /** Sweep, run only when app/build/sweep_ctx.txt exists. Each line: `realWordMargin unseenContextWeight`. */
    @Test
    fun sweep() {
        val file = listOf(File("build/sweep_ctx.txt"), File("app/build/sweep_ctx.txt")).firstOrNull { it.isFile }
        org.junit.Assume.assumeTrue(file != null)
        val settings = file!!.readLines().map { it.trim().split(' ') }.filter { it.size == 2 }
            .map { (m, u) -> Corrector.Config(realWordMargin = m.toDouble(), unseenContextWeight = u.toDouble()) }
        for (lang in listOf("en", "ru", "he")) for (cfg in settings) {
            val r = evaluate(lang, cfg, verbose = false, maxSentences = SWEEP_SENTENCES)
            println("SWEEP %s margin=%4.1f unseen=%.2f  nonword fixed %5.1f (no ctx %5.1f)  realword fixed %5.1f wrong %5.1f  false alarms %.2f%%  harm %.1f%% (no ctx %.1f%%)".format(
                lang, cfg.realWordMargin, cfg.unseenContextWeight, r.withContext.pct(r.withContext.fixed), r.noContext.pct(r.noContext.fixed),
                r.realWord.pct(r.realWord.fixed), r.realWord.pct(r.realWord.wrong), r.falseAlarmPct,
                r.harmPct, r.harmNoContextPct))
        }
    }

    private class Report(
        val noContext: Tally, val withContext: Tally, val realWord: Tally, val falseAlarmPct: Double,
        val harmPct: Double, val harmNoContextPct: Double,
    )

    private fun evaluate(lang: String, config: Corrector.Config, verbose: Boolean, maxSentences: Int = Int.MAX_VALUE): Report {
        val lexicon = TestData.lexicon(lang)
        val geometry = TestData.geometry(lang)
        val corrector = TestData.corrector(lang, config)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val sentences = File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8)
            .map(::tokens).filter { it.size >= 2 }.take(maxSentences)
        val rnd = Random(SEED)

        val noContext = Tally("non-word, no context")
        val withContext = Tally("non-word, previous word")
        val realWord = Tally("real-word, previous word")
        val changed = ArrayList<String>()
        val examples = ArrayList<String>()
        var checked = 0
        var falseAlarms = 0

        for (words in sentences) {
            // False alarms: correctly typed words must stay as they are.
            words.forEachIndexed { i, w ->
                if (!lexicon.contains(w)) return@forEachIndexed
                checked++
                val auto = corrector.correct(w, previousOf(words, i)).autoCorrection
                if (auto != null) { falseAlarms++; if (changed.size < 400) changed += "${previousOf(words, i)} $w -> $auto" }
            }
            // One typo per sentence.
            val positions = words.indices.filter { i ->
                val w = words[i]
                w.length >= 3 && lexicon.contains(w) && w.all { it in letters }
            }
            if (positions.isEmpty()) continue
            val i = positions[rnd.nextInt(positions.size)]
            val intended = words[i]
            val typed = Typos.typo(intended, Typos.pickOp(rnd, Typos.IN_WORD_WEIGHTS), geometry, letters, rnd) ?: continue
            val previous = previousOf(words, i)
            val auto = corrector.correct(typed, previous).autoCorrection
            if (corrector.isKnown(typed)) {
                realWord.add(auto, intended)
            } else {
                noContext.add(corrector.correct(typed).autoCorrection, intended)
                withContext.add(auto, intended)
                if (auto != intended && examples.size < 400) examples += "$previous $typed -> $auto ($intended)"
            }
        }

        val falseAlarmPct = 100.0 * falseAlarms / checked

        // Rare valid words the dictionary does not know, each after a real previous word.
        val rare = File(TestData.resourceDir, "eval/heldout_$lang.txt").readLines(Charsets.UTF_8)
            .filter { w -> w.isNotBlank() && !corrector.isKnown(w) }.take(maxSentences)
        var harmed = 0
        var harmedNoContext = 0
        val harmExamples = ArrayList<String>()
        for (w in rare) {
            val words = sentences[rnd.nextInt(sentences.size)]
            val previous = previousOf(words, rnd.nextInt(words.size))
            corrector.correct(w, previous).autoCorrection?.let { harmed++; if (harmExamples.size < 200) harmExamples += "$previous $w -> $it" }
            if (corrector.correct(w).autoCorrection != null) harmedNoContext++
        }
        val harmPct = 100.0 * harmed / rare.size
        val harmNoContextPct = 100.0 * harmedNoContext / rare.size

        // Words with an attached prefix that the dictionary lacks ("במרגרינה", #504), one per
        // sentence that has one, typed with one in-word error. Their own random numbers leave the
        // figures above as they were; a language without prefixes has none.
        val prefixedNoContext = Tally("prefixed, no context")
        val prefixed = Tally("prefixed, previous word")
        val prefixRnd = Random(SEED + 1)
        for (words in sentences) {
            val positions = words.indices.filter { i ->
                val w = words[i]
                w.length >= 3 && !lexicon.contains(w) && corrector.isKnown(w) && w.all { it in letters }
            }
            if (positions.isEmpty()) continue
            val i = positions[prefixRnd.nextInt(positions.size)]
            val intended = words[i]
            val typed = Typos.typo(intended, Typos.pickOp(prefixRnd, Typos.IN_WORD_WEIGHTS), geometry, letters, prefixRnd) ?: continue
            if (corrector.isKnown(typed)) continue
            prefixedNoContext.add(corrector.correct(typed).autoCorrection, intended)
            prefixed.add(corrector.correct(typed, previousOf(words, i)).autoCorrection, intended)
        }
        if (verbose) {
            println("===== $lang  (${sentences.size} held-out sentences)")
            listOf(noContext, withContext, realWord).forEach(::println)
            if (prefixed.total > 0) listOf(prefixedNoContext, prefixed).forEach(::println)
            println("FALSE ALARMS: %.2f%% of %d correctly typed words were changed".format(falseAlarmPct, checked))
            println("  changed:  " + changed.shuffled(Random(1)).take(15))
            println("  not fixed: " + examples.shuffled(Random(1)).take(15))
            println("RARE-WORD HARM: %.1f%% with context, %.1f%% without (%d words)".format(harmPct, harmNoContextPct, rare.size))
            println("  harmed: " + harmExamples.shuffled(Random(1)).take(15))
        }
        return Report(noContext, withContext, realWord, falseAlarmPct, harmPct, harmNoContextPct)
    }

    private fun previousOf(words: List<String>, i: Int) = if (i == 0) BigramModel.START else words[i - 1]

    private fun tokens(text: String): List<String> = WORD.findAll(text).map { it.value.lowercase() }.toList()

    /**
     * Words of [text] and, for each, whether only whitespace separates it from the word before
     * (for the first word: from the start of the text), as the keyboard requires for a merge.
     */
    private fun spacedTokens(text: String): Pair<List<String>, BooleanArray> {
        val matches = WORD.findAll(text).toList()
        val spaced = BooleanArray(matches.size) { i ->
            val gapStart = if (i == 0) 0 else matches[i - 1].range.last + 1
            val gap = text.substring(gapStart, matches[i].range.first)
            gap.all { it.isWhitespace() } && (i == 0 || gap.isNotEmpty())
        }
        return matches.map { it.value.lowercase() } to spaced
    }

    private companion object {
        const val SEED = 11
        const val MAX_FALSE_ALARM_PCT = 1.0
        const val SWEEP_SENTENCES = 700
        const val MAX_EXTRA_HARM_PCT = 3.0
        const val MAX_GLUED_PCT = 0.5
        /** Dictionary words of the eval sentences, typed right, that a split by the next word may break (#190). */
        const val MAX_SPLIT_BY_NEXT_WORD = 0
        const val COMMON_NEXT_WORDS = 30
        const val NEAR_SPACE = 2.0 // same reach as the corrector's letters "above the space bar"
        val WORD = Regex("\\p{L}+")
    }
}
