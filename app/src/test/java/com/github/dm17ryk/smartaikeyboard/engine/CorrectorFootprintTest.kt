package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import java.io.StringReader
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in: the heap, load time and `correct()` time of one corrector per language, to compare a change
 * to the dictionary structures with master (#644). JVM numbers from the unit-test JVM, not phone
 * numbers. The heap is measured as the #644 spike did: used heap after full collections, before and
 * after each part loads.
 *
 * Run: `FOOTPRINT=1 ./gradlew :app:testDebugUnitTest --tests "*CorrectorFootprintTest*"`. The report
 * is printed and written to app/build/footprint/report.txt. Each language is measured twice: with the
 * word list built from its text (as before #644 stage 1) and with the compiled file mapped
 * ([LexiconFile]); the rest of the corrector is the same in both.
 */
class CorrectorFootprintTest {

    @Test
    fun `heap, load and correct time (opt in)`() {
        assumeTrue("set FOOTPRINT=1 to measure", System.getenv("FOOTPRINT") == "1")
        val text = StringBuilder("# Corrector footprint (JVM unit-test run)\n")
        warmUp()
        for (lang in listOf("ru", "en", "he")) {
            val misspellings = TestData.misspellings(lang)
            val wordsText = TestData.source(lang).open(LanguageEntry.WORDS)!!.use { it.readText() }
            text.append(measure(lang, "from text") { Lexicon.load(StringReader(wordsText).buffered(), misspellings.leftOut) })
            // The compiled file (#644): mapped, checked and opened, as the app opens it.
            val compiled = File(TestData.lexiconDir, "$lang.${LexiconFile.EXTENSION}")
            text.append(measure(lang, "mapped") { LexiconFile.open(LexiconFile.map(compiled), misspellings.leftOut) })
        }
        text.append("\n## Text and mapped word lists in alternating blocks\n")
        for (lang in listOf("ru", "en", "he")) text.append(alternating(lang))
        File(TestData.moduleDir, "build/footprint").apply { mkdirs() }.resolve("report.txt").writeText(text.toString())
        println(text)
    }

    /**
     * The heap of the parts of a corrector built over the word list (#644 stage 1b), with the word list
     * from the text and mapped: the helpers that read every word ([Inflections], [Hyphens],
     * [AttachedPrefixes], the prefix words, the letter model) and the corrector built on top of them
     * (its glued pairs among the rest). Run with `FOOTPRINT=parts` (or `1`); written to
     * app/build/footprint/parts.txt.
     */
    @Test
    fun `heap of the parts of a corrector (opt in)`() {
        assumeTrue("set FOOTPRINT=parts to measure", System.getenv("FOOTPRINT") in setOf("1", "parts"))
        val text = StringBuilder("# Corrector parts (JVM unit-test run, MB after GC, median of $HEAP_ROUNDS)\n")
        for (lang in listOf("ru", "en", "he")) {
            val misspellings = TestData.misspellings(lang)
            val compiled = File(TestData.lexiconDir, "$lang.${LexiconFile.EXTENSION}")
            val kinds = listOf<Pair<String, () -> Lexicon>>(
                "from text" to { TestData.textLexicon(lang) },
                "mapped" to { LexiconFile.open(LexiconFile.map(compiled), misspellings.leftOut) },
            )
            for ((how, load) in kinds) {
                val lexicon = load()
                val pairs = TestData.source(lang).open(LanguageEntry.BIGRAMS)!!.use { BigramModel.load(it, lexicon) }
                val rules = TestData.source(lang).rules
                val parts = linkedMapOf<String, () -> Any>(
                    "inflections" to { Inflections(lexicon, rules.finalForms) },
                    "hyphens" to { Hyphens(lexicon, rules.hyphenParticles) },
                    "attached prefixes" to { AttachedPrefixes(lexicon, rules.wordPrefixes) },
                    "prefix words" to { Corrector.prefixWords(lexicon, Corrector.Config().prefixWords) },
                    "letter model" to { Languages.charModel(lexicon, misspellings) },
                    "whole corrector" to { corrector(lang, lexicon, pairs) },
                )
                val line = parts.entries.joinToString(", ") { (name, build) ->
                    val sizes = (1..HEAP_ROUNDS).map {
                        val before = usedAfterGc()
                        val built = build()
                        val size = usedAfterGc() - before
                        check(built.hashCode() != 0 || size != 0L)
                        size
                    }.sorted()
                    "$name ${mb(sizes[sizes.size / 2])}"
                }
                text.append("- $lang, word list $how: $line\n")
            }
        }
        File(TestData.moduleDir, "build/footprint").apply { mkdirs() }.resolve("parts.txt").writeText(text.toString())
        println(text)
    }

    /**
     * The word pairs read from their text (as before #644 stage 2) against those compiled into the
     * mapped word list: their heap, the whole corrector's heap, their load time, a pair lookup
     * ([BigramModel.logProb] and [BigramModel.formLogProb] of the eval words after the words before
     * them) and `correct()` per word, the two timed in alternating blocks in one JVM. Run with
     * `FOOTPRINT=pairs`; written to app/build/footprint/pairs.txt.
     */
    @Test
    fun `heap and time of the word pairs, text and compiled (opt in)`() {
        assumeTrue("set FOOTPRINT=pairs to measure", System.getenv("FOOTPRINT") == "pairs")
        val text = StringBuilder("# Word pairs from the text and compiled (JVM unit-test run)\n")
        for (lang in listOf("ru", "en", "he")) {
            val lexicon = TestData.lexicon(lang)
            val pairsText = TestData.source(lang).open(LanguageEntry.BIGRAMS)!!.use { it.readText() }
            val kinds = listOf<Pair<String, () -> BigramModel>>(
                "text" to { BigramModel.load(StringReader(pairsText).buffered(), lexicon) },
                "compiled" to { BigramModel.compiled(lexicon)!! },
            )
            text.append("\n## $lang\n")
            val models = ArrayList<BigramModel>()
            val correctors = ArrayList<Corrector>()
            for ((how, load) in kinds) {
                val heaps = (1..HEAP_ROUNDS).map {
                    val g0 = usedAfterGc()
                    val pairs = load()
                    val g1 = usedAfterGc()
                    val corrector = corrector(lang, lexicon, pairs)
                    val g2 = usedAfterGc()
                    check(corrector.inDictionary(lexicon.word(0)))
                    longArrayOf(g1 - g0, g2 - g0)
                }
                fun heap(k: Int) = mb(heaps.map { it[k] }.sorted()[heaps.size / 2])
                val loads = (1..LOAD_ROUNDS).map { nanos { load() } }.drop(1).sorted()
                text.append("- $how: heap of the pairs ${heap(0)} MB, pairs and corrector ${heap(1)} MB (median of $HEAP_ROUNDS); " +
                    "load %.2f ms (median of ${LOAD_ROUNDS - 1} warm)\n".format(loads[loads.size / 2] / 1e6))
                models += load()
                correctors += corrector(lang, lexicon, models.last())
            }
            val cases = evalCases(lang, CASES, seed = SEED)
            val lookups = cases.mapNotNull { c -> models[0].contextId(c.previous)?.let { it to lexicon.idOf(c.intended) } }
            val warm = evalCases(lang, WARM_CASES, seed = SEED + 1)
            for (k in models.indices) {
                repeat(20) { for ((ctx, id) in lookups) models[k].formLogProb(ctx, id) }
                for (c in warm) correctors[k].correct(c.typed, c.previous)
            }
            val lookupTimes = Array(models.size) { DoubleArray(AB_BLOCKS) }
            val correctTimes = Array(models.size) { DoubleArray(AB_BLOCKS) }
            var sink = 0.0
            for (block in 0 until AB_BLOCKS) {
                val order = if (block % 2 == 0) models.indices else models.indices.reversed()
                for (k in order) {
                    lookupTimes[k][block] = nanos {
                        repeat(AB_LOOKUP_ROUNDS) { for ((ctx, id) in lookups) sink += models[k].logProb(ctx, id) + models[k].formLogProb(ctx, id) }
                    } / (2.0 * AB_LOOKUP_ROUNDS * lookups.size)
                    correctTimes[k][block] = nanos { for (c in cases.take(AB_CORRECT_CASES)) correctors[k].correct(c.typed, c.previous) } / 1e6 / AB_CORRECT_CASES
                }
            }
            fun line(name: String, unit: String, times: Array<DoubleArray>, format: String): String {
                val median = times.map { it.sorted()[AB_BLOCKS / 2] }
                val min = times.map { it.min() }
                return "- $name ($unit, $AB_BLOCKS alternating blocks): median text $format, compiled $format (x%.2f); min text $format, compiled $format (x%.2f)\n".format(
                    median[0], median[1], median[1] / median[0], min[0], min[1], min[1] / min[0])
            }
            text.append(line("pair lookup, logProb and formLogProb of ${lookups.size} eval pairs", "ns per call", lookupTimes, "%.1f"))
            text.append(line("correct() of $AB_CORRECT_CASES eval typos", "ms per word", correctTimes, "%.3f"))
            if (sink == 42.0) text.append(" ")
        }
        File(TestData.moduleDir, "build/footprint").apply { mkdirs() }.resolve("pairs.txt").writeText(text.toString())
        println(text)
    }

    /**
     * The letter model trained at every load (as before #644 stage 3) against the compiled one: the heap the correctors of
     * ru, en and he hold together, the load of a language, and `correct()` of single words (median and 99th percentile),
     * both kinds in one JVM, the order swapped every round. Run with `FOOTPRINT=letters`; written to
     * app/build/footprint/letters.txt.
     */
    @Test
    fun `heap and time of the letter model, trained and compiled (opt in)`() {
        assumeTrue("set FOOTPRINT=letters to measure", System.getenv("FOOTPRINT") == "letters")
        val langs = listOf("ru", "en", "he")
        val kinds = listOf<(Lexicon, Misspellings) -> CharModel>(
            { lexicon, table -> CharModel.train((lexicon.countedWordSequence() + table.leftOut.asSequence().filter { it in lexicon.leftOut }).asIterable()) },
            { lexicon, _ -> CharModel.compiled(lexicon)!! },
        )
        fun load(lang: String, kind: Int): Corrector {
            val misspellings = TestData.misspellings(lang)
            val lexicon = LexiconFile.open(LexiconFile.map(File(TestData.lexiconDir, "$lang.${LexiconFile.EXTENSION}")), misspellings.leftOut, checkBody = false)
            return Languages.buildCorrector(
                TestData.source(lang).rules, lexicon, TestData.letterRows(lang), TestData.shiftKey(lang),
                charModel = kinds[kind](lexicon, misspellings), bigrams = BigramModel.compiled(lexicon),
                abbreviations = TestData.abbreviations(lang), misspellings = misspellings,
                properNouns = TestData.properNouns(lang), spellingSlips = TestData.spellingSlips(lang),
            )
        }
        val text = StringBuilder("# The letter model trained at load and compiled (JVM unit-test run)\n")
        for (lang in langs) for (k in kinds.indices) load(lang, k) // what TestData keeps is there before the heap is read
        val heaps = kinds.indices.map { k ->
            (1..HEAP_ROUNDS).map {
                val before = usedAfterGc()
                val held = langs.map { load(it, k) }
                val size = usedAfterGc() - before
                check(held.all { it.learnedWords().isEmpty() })
                size
            }.sorted()[HEAP_ROUNDS / 2]
        }
        text.append("- heap of ru + en + he: trained ${mb(heaps[0])} MB, compiled ${mb(heaps[1])} MB\n")
        for (lang in langs) {
            val loads = Array(kinds.size) { ArrayList<Long>() }
            repeat(LOAD_ROUNDS + 4) { round ->
                for (k in if (round % 2 == 0) listOf(0, 1) else listOf(1, 0)) nanos { load(lang, k) }.let { if (round >= 2) loads[k] += it }
            }
            val load = loads.map { it.sorted()[it.size / 2] / 1e6 }
            text.append("- $lang load: trained %.0f ms, compiled %.0f ms\n".format(load[0], load[1]))
            val correctors = kinds.indices.map { load(lang, it) }
            for (c in evalCases(lang, WARM_CASES, seed = SEED + 1)) correctors.forEach { it.correct(c.typed, c.previous) }
            val cases = evalCases(lang, 400, seed = SEED)
            val times = Array(kinds.size) { Array(cases.size) { DoubleArray(5) } }
            repeat(5) { round ->
                for ((i, c) in cases.withIndex()) for (k in if ((round + i) % 2 == 0) listOf(0, 1) else listOf(1, 0)) {
                    times[k][i][round] = nanos { correctors[k].correct(c.typed, c.previous) } / 1e6
                }
            }
            // Each word's median of its rounds, so that a pause of the machine is no slow word.
            val words = times.map { of -> of.map { it.sorted()[2] }.sorted() }
            fun at(k: Int, share: Double) = words[k][(share * (cases.size - 1)).toInt()]
            text.append("- $lang correct(), ms: median trained %.3f, compiled %.3f (x%.3f); 99th percentile trained %.3f, compiled %.3f (x%.3f)\n".format(
                at(0, 0.5), at(1, 0.5), at(1, 0.5) / at(0, 0.5), at(0, 0.99), at(1, 0.99), at(1, 0.99) / at(0, 0.99)))
        }
        File(TestData.moduleDir, "build/footprint").apply { mkdirs() }.resolve("letters.txt").writeText(text.toString())
        println(text)
    }
    /**
     * The whole corrector when its compiled file is mapped, and when it is read into the heap instead
     * (#698: no copy can be mapped, and the APK has no text): CorrectorRepository's CORRECTOR_MB and
     * CORRECTOR_IN_HEAP_MB. Run with `FOOTPRINT=inheap`; written to app/build/footprint/inheap.txt.
     */
    @Test
    fun `heap of the corrector with its file mapped and read into the heap (opt in)`() {
        assumeTrue("set FOOTPRINT=inheap to measure", System.getenv("FOOTPRINT") == "inheap")
        val text = StringBuilder("# The whole corrector, its compiled file mapped or read into the heap (JVM unit-test run)\n")
        for (lang in listOf("ru", "en", "he")) {
            val misspellings = TestData.misspellings(lang)
            val file = File(TestData.lexiconDir, "$lang.${LexiconFile.EXTENSION}")
            val kinds = listOf<Pair<String, () -> Lexicon>>(
                "mapped" to { LexiconFile.open(LexiconFile.map(file), misspellings.leftOut) },
                "read into the heap" to { LexiconFile.open(file.inputStream().buffered(1 shl 16).use { LexiconFile.read(it) }, misspellings.leftOut) },
            )
            text.append("\n## $lang (file ${mb(file.length())} MB)\n")
            for ((how, load) in kinds) {
                val heaps = (1..HEAP_ROUNDS).map {
                    val g0 = usedAfterGc()
                    val lexicon = load()
                    val corrector = corrector(lang, lexicon, BigramModel.compiled(lexicon)!!)
                    val g1 = usedAfterGc()
                    check(corrector.inDictionary(lexicon.word(0)))
                    g1 - g0
                }.sorted()
                val loads = (1..LOAD_ROUNDS).map { nanos { load() } }.drop(1).sorted()
                text.append("- $how: whole corrector ${mb(heaps[heaps.size / 2])} MB (median of $HEAP_ROUNDS); " +
                    "word list load %.2f ms (median of ${LOAD_ROUNDS - 1} warm)\n".format(loads[loads.size / 2] / 1e6))
            }
        }
        File(TestData.moduleDir, "build/footprint").apply { mkdirs() }.resolve("inheap.txt").writeText(text.toString())
        println(text)
    }

    /**
     * Lookups and pair loads on both kinds of word list of every language before anything is timed.
     * The JIT compiles a call for the kinds of word list it has seen so far, so without this the
     * order of the measurements (ru from text first) could favour one kind (#644 review).
     */
    private fun warmUp() {
        for (lang in listOf("ru", "en", "he")) {
            val misspellings = TestData.misspellings(lang)
            val compiled = File(TestData.lexiconDir, "$lang.${LexiconFile.EXTENSION}")
            val kinds = listOf(TestData.textLexicon(lang), LexiconFile.open(LexiconFile.map(compiled), misspellings.leftOut))
            val queries = evalCases(lang, WARM_CASES, seed = SEED + 2).flatMap { listOf(it.typed, it.intended, it.previous) }
            var sink = 0
            repeat(WARM_ROUNDS) {
                for (lexicon in kinds) {
                    repeat(WARM_LOOKUP_ROUNDS) { for (q in queries) sink += lexicon.rank(q) ?: -1 }
                    sink += TestData.source(lang).open(LanguageEntry.BIGRAMS)!!.use { BigramModel.load(it, lexicon) }.hashCode()
                }
            }
            check(sink != 42)
        }
    }

    private fun measure(lang: String, how: String, loadLexicon: () -> Lexicon): String {
        val out = StringBuilder("\n## $lang, word list $how\n")
        val pairsText = TestData.source(lang).open(LanguageEntry.BIGRAMS)!!.use { it.readText() }
        fun loadPairs(lexicon: Lexicon) = BigramModel.load(StringReader(pairsText).buffered(), lexicon)

        // Heap: each part's growth of the used heap after GC; the median of three loads.
        val heaps = (1..HEAP_ROUNDS).map {
            val g0 = usedAfterGc()
            val lexicon = loadLexicon()
            val g1 = usedAfterGc()
            val pairs = loadPairs(lexicon)
            val g2 = usedAfterGc()
            val corrector = corrector(lang, lexicon, pairs)
            val g3 = usedAfterGc()
            check(corrector.inDictionary(lexicon.word(0)))
            longArrayOf(g1 - g0, g2 - g1, g3 - g2, g3 - g0)
        }
        fun heap(k: Int) = mb(heaps.map { it[k] }.sorted()[heaps.size / 2])
        out.append("- heap after GC (MB, median of $HEAP_ROUNDS): word list ${heap(0)}, + word pairs ${heap(1)}, " +
            "+ letter model and corrector ${heap(2)}, whole corrector ${heap(3)}\n")

        // The build's peak (#625, #644): the most heap in use while one corrector is built as the app
        // builds it (the word pairs read from their file), above what was in use before.
        val build = peakDuring {
            val lexicon = loadLexicon()
            val pairs = TestData.source(lang).open(LanguageEntry.BIGRAMS)!!.use { BigramModel.load(it, lexicon) }
            corrector(lang, lexicon, pairs)
        }
        out.append("- build (MB, live heap sampled after a full GC every ${PEAK_SAMPLE_MS} ms): peak ${mb(build.peak)}, " +
            "kept ${mb(build.kept)}, margin ${mb(build.peak - build.kept)} (${build.samples} samples)\n")

        // Load times: warm rounds, from the text already in memory.
        val lexTimes = (1..LOAD_ROUNDS).map { nanos { loadLexicon() } }.drop(1).sorted()
        val lexicon = loadLexicon()
        val pairTimes = (1..LOAD_ROUNDS).map { nanos { loadPairs(lexicon) } }.drop(1).sorted()
        out.append("- load (ms, median / min of ${LOAD_ROUNDS - 1} warm rounds): word list ${ms(lexTimes[lexTimes.size / 2])} / ${ms(lexTimes[0])}, " +
            "word pairs ${ms(pairTimes[pairTimes.size / 2])} / ${ms(pairTimes[0])}\n")

        // Exact lookups: the typos, the words meant and the words before them.
        val cases = evalCases(lang, CASES, seed = SEED)
        val queries = cases.flatMap { listOf(it.typed, it.intended, it.previous) }
        val rounds = (LOOKUPS + queries.size - 1) / queries.size
        var sink = 0
        repeat(rounds) { for (q in queries) sink += lexicon.rank(q) ?: -1 }
        val lookupTimes = (1..TIME_ROUNDS).map { nanos { repeat(rounds) { for (q in queries) sink += lexicon.rank(q) ?: -1 } } / (rounds * queries.size).toDouble() }.sorted()
        out.append("- exact lookup (ns, median / min of $TIME_ROUNDS rounds of ${rounds * queries.size}, ${queries.count { !lexicon.contains(it) }} of ${queries.size} words absent): " +
            "%.1f / %.1f\n".format(lookupTimes[TIME_ROUNDS / 2], lookupTimes[0]))

        // correct(): warmed up on other typos, then the eval typos with the word before them.
        val corrector = corrector(lang, lexicon, loadPairs(lexicon))
        for (c in evalCases(lang, WARM_CASES, seed = SEED + 1)) corrector.correct(c.typed, c.previous)
        val correctTimes = (1..TIME_ROUNDS).map { nanos { for (c in cases) corrector.correct(c.typed, c.previous) } / 1e6 / cases.size }.sorted()
        out.append("- correct() (ms per word, median / min of $TIME_ROUNDS rounds of ${cases.size} typos): " +
            "%.3f / %.3f\n".format(correctTimes[TIME_ROUNDS / 2], correctTimes[0]))
        if (sink == 42) out.append("")
        return out.toString()
    }

    /**
     * The text and the mapped word list of [lang] timed against each other in one JVM, in short
     * alternating blocks (#644 review): [AB_BLOCKS] blocks of each, the order swapped every block, so
     * a busy machine slows both alike. Each block times exact lookups and one load of the word pairs.
     * Reports the median and the minimum of the blocks, and the ratio mapped / text of each.
     */
    private fun alternating(lang: String): String {
        val misspellings = TestData.misspellings(lang)
        val compiled = File(TestData.lexiconDir, "$lang.${LexiconFile.EXTENSION}")
        val kinds = listOf(TestData.textLexicon(lang), LexiconFile.open(LexiconFile.map(compiled), misspellings.leftOut))
        val pairsText = TestData.source(lang).open(LanguageEntry.BIGRAMS)!!.use { it.readText() }
        val queries = evalCases(lang, CASES, seed = SEED).flatMap { listOf(it.typed, it.intended, it.previous) }
        val lookups = Array(kinds.size) { DoubleArray(AB_BLOCKS) }
        val pairLoads = Array(kinds.size) { DoubleArray(AB_BLOCKS) }
        var sink = 0
        for (block in 0 until AB_BLOCKS) {
            val order = if (block % 2 == 0) kinds.indices else kinds.indices.reversed()
            for (k in order) {
                val lexicon = kinds[k]
                lookups[k][block] = nanos {
                    repeat(AB_LOOKUP_ROUNDS) { for (q in queries) sink += lexicon.rank(q) ?: -1 }
                } / (AB_LOOKUP_ROUNDS * queries.size).toDouble()
                pairLoads[k][block] = nanos { sink += BigramModel.load(StringReader(pairsText).buffered(), lexicon).hashCode() } / 1e6
            }
        }
        fun line(name: String, unit: String, times: Array<DoubleArray>): String {
            val median = times.map { it.sorted()[AB_BLOCKS / 2] }
            val min = times.map { it.min() }
            return "  - $name ($unit): median text %.1f, mapped %.1f (x%.2f); min text %.1f, mapped %.1f (x%.2f)\n".format(
                median[0], median[1], median[1] / median[0], min[0], min[1], min[1] / min[0])
        }
        val out = "- $lang ($AB_BLOCKS blocks of each, order swapped every block):\n" +
            line("exact lookup, ${AB_LOOKUP_ROUNDS * queries.size} per block", "ns", lookups) +
            line("word pairs load", "ms", pairLoads)
        return if (sink == 42) "$out " else out
    }

    private fun corrector(lang: String, lexicon: Lexicon, pairs: BigramModel): Corrector {
        val misspellings = TestData.misspellings(lang)
        return Languages.buildCorrector(
            TestData.source(lang).rules, lexicon, TestData.letterRows(lang), TestData.shiftKey(lang),
            charModel = Languages.charModel(lexicon, misspellings),
            bigrams = pairs,
            abbreviations = TestData.abbreviations(lang),
            misspellings = misspellings,
            properNouns = TestData.properNouns(lang),
            spellingSlips = TestData.spellingSlips(lang),
        )
    }

    private inline fun nanos(block: () -> Unit): Long { val t = System.nanoTime(); block(); return System.nanoTime() - t }

    /** A build's heap, above the heap in use before it: the most seen, and what it kept. */
    private class Build(val peak: Long, val kept: Long, val samples: Int)

    /**
     * Runs [build] while another thread collects the garbage every [PEAK_SAMPLE_MS] ms and notes the
     * heap still in use: the live heap, which is what an out-of-memory error counts. Each full
     * collection stops the build too, so the samples are dense in the build's own progress. A
     * sample cannot catch a peak shorter than the gap between two, so the peak is a lower bound.
     */
    private fun peakDuring(build: () -> Any): Build {
        val before = usedAfterGc()
        val peak = AtomicLong(before)
        val samples = AtomicInteger()
        val running = AtomicBoolean(true)
        val sampler = thread(isDaemon = true, name = "heap-sampler") {
            val rt = Runtime.getRuntime()
            while (running.get()) {
                System.gc()
                peak.accumulateAndGet(rt.totalMemory() - rt.freeMemory()) { a, b -> maxOf(a, b) }
                samples.incrementAndGet()
                Thread.sleep(PEAK_SAMPLE_MS)
            }
        }
        val built = build()
        running.set(false)
        sampler.join()
        val after = usedAfterGc()
        check(built.hashCode() != 0 || after > 0) // keeps what was built alive until the heap after it is read
        return Build(peak.get() - before, after - before, samples.get())
    }

    private fun mb(bytes: Long) = "%.1f".format(bytes / 1048576.0)

    private fun ms(nanos: Long) = "%.0f".format(nanos / 1e6)

    /** A typo of a word of the held-out sentences, with the word before it or [BigramModel.START]. */
    internal data class Case(val typed: String, val previous: String, val intended: String)

    internal companion object {
        const val SEED = 644
        const val CASES = 2000
        const val WARM_CASES = 400
        const val HEAP_ROUNDS = 3
        const val LOAD_ROUNDS = 6
        const val TIME_ROUNDS = 5
        const val LOOKUPS = 200_000
        const val PEAK_SAMPLE_MS = 10L
        const val WARM_ROUNDS = 2
        const val WARM_LOOKUP_ROUNDS = 20
        const val AB_BLOCKS = 30
        const val AB_LOOKUP_ROUNDS = 5
        const val AB_CORRECT_CASES = 300
        private val WORD = Regex("[\\p{L}\\p{M}'’-]+")

        /**
         * Used heap once the garbage is collected, in bytes: full collections until two readings in a row
         * agree within [SETTLED_BYTES], at most [GC_MAX_ROUNDS] (#722). Garbage that other test classes in
         * this JVM left behind can take more than one collection to go (objects to finalize, a thread
         * still letting go of its work); read before it went, it made a heap grown by a corrector look
         * smaller than before.
         */
        fun usedAfterGc(): Long {
            val rt = Runtime.getRuntime()
            var last = -1L
            repeat(GC_MAX_ROUNDS) {
                System.gc()
                Thread.sleep(GC_PAUSE_MS)
                val used = rt.totalMemory() - rt.freeMemory()
                if (last >= 0 && abs(used - last) <= SETTLED_BYTES) return used
                last = used
            }
            return last
        }

        private const val GC_MAX_ROUNDS = 12
        private const val GC_PAUSE_MS = 100L
        private const val SETTLED_BYTES = 256L * 1024

        /** [n] typos (no space typos) of the held-out sentences' words that the dictionary has. */
        fun evalCases(lang: String, n: Int, seed: Int): List<Case> {
            val lexicon = TestData.lexicon(lang)
            val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
            val geometry = TestData.geometry(lang)
            val rnd = Random(seed)
            val out = ArrayList<Case>()
            for (line in File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8)) {
                val words = WORD.findAll(line.lowercase()).map { it.value }.toList()
                for ((i, w) in words.withIndex()) {
                    if (w.length < 3 || !lexicon.contains(w) || !w.all { it in letters }) continue
                    var op = Typos.pickOp(rnd)
                    if (op == Typos.Op.EXTRA_SPACE || op == Typos.Op.MISSING_SPACE) op = Typos.Op.NEIGHBOUR
                    val typed = Typos.typo(w, op, geometry, letters, rnd) ?: continue
                    out += Case(typed, if (i == 0) BigramModel.START else words[i - 1], w)
                    if (out.size == n) return out
                }
            }
            return out
        }
    }
}
