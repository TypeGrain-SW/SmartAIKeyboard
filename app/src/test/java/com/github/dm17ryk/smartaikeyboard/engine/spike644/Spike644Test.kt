package com.github.dm17ryk.smartaikeyboard.engine.spike644

import com.github.dm17ryk.smartaikeyboard.engine.Abbreviations
import com.github.dm17ryk.smartaikeyboard.engine.AttachedPrefixes
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.CharModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.Endings
import com.github.dm17ryk.smartaikeyboard.engine.HeapLexiconStore
import com.github.dm17ryk.smartaikeyboard.engine.Hyphens
import com.github.dm17ryk.smartaikeyboard.engine.Inflections
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.LexiconStore
import com.github.dm17ryk.smartaikeyboard.engine.MappedLexiconStore
import com.github.dm17ryk.smartaikeyboard.engine.Misspellings
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.ProperNouns
import com.github.dm17ryk.smartaikeyboard.engine.SpellingSlips
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Typos
import com.github.dm17ryk.smartaikeyboard.engine.spike644.Spike644HeapSize.Layout
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.nio.channels.FileChannel
import java.sql.DriverManager
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spike #644: measurements for moving the dictionaries off the Java heap. JVM numbers (HotSpot, the
 * unit-test JVM), not phone numbers. Each test writes its report to app/build/spike644/<test>.txt.
 * Run: gradlew :app:testDebugUnitTest --tests '*Spike644Test*'
 */
class Spike644Test {

    private val outDir = File(TestData.moduleDir, "build/spike644").apply { mkdirs() }
    private val langs = listOf("ru", "en")

    private fun report(name: String, text: String) {
        File(outDir, "$name.txt").writeText(text)
        println(text)
    }

    private fun mb(b: Long) = "%.1f".format(b / 1048576.0)
    private fun ms(nanos: Long) = "%.0f".format(nanos / 1e6)

    // ------------------------------------------------------------------ inputs

    private fun misspellings(lang: String) = TestData.misspellings(lang)

    private fun loadLexicon(lang: String): Lexicon =
        TestData.source(lang).open(LanguageEntry.WORDS)!!.use { Lexicon.load(it, misspellings(lang).words) }

    private fun corrector(lang: String, lexicon: Lexicon, bigrams: BigramModel?, charModel: CharModel? = null): Corrector =
        Languages.buildCorrector(
            TestData.source(lang).rules, lexicon, TestData.letterRows(lang), TestData.shiftKey(lang),
            charModel = charModel ?: Languages.charModel(lexicon, misspellings(lang)),
            bigrams = bigrams,
            abbreviations = TestData.abbreviations(lang),
            misspellings = misspellings(lang),
            properNouns = TestData.properNouns(lang),
            spellingSlips = TestData.spellingSlips(lang),
        )

    private data class Case(val typed: String, val previous: String?, val intended: String)

    private val wordRegex = Regex("[\\p{L}\\p{M}'’-]+")

    /** [n] typos of words of the held-out sentences, each with the word before it (or a sentence start). */
    private fun evalCases(lang: String, n: Int, seed: Int, skip: Int = 0): List<Case> {
        val lexicon = TestData.lexicon(lang)
        val geometry = TestData.geometry(lang)
        val letters = TestData.letterRows(lang).flatten().mapNotNull { it.singleOrNull() }.filter(Char::isLetter)
        val rnd = Random(seed)
        val out = ArrayList<Case>()
        var skipped = 0
        for (line in File(TestData.resourceDir, "eval/sentences_$lang.txt").readLines(Charsets.UTF_8)) {
            val words = wordRegex.findAll(line.lowercase()).map { it.value }.toList()
            for ((i, w) in words.withIndex()) {
                if (w.length < 3 || !lexicon.contains(w) || !w.all { it in letters }) continue
                var op = Typos.pickOp(rnd)
                if (op == Typos.Op.EXTRA_SPACE || op == Typos.Op.MISSING_SPACE) op = Typos.Op.NEIGHBOUR
                val typed = Typos.typo(w, op, geometry, letters, rnd) ?: continue
                if (skipped++ < skip) continue
                out += Case(typed, if (i == 0) BigramModel.START else words[i - 1], w)
                if (out.size == n) return out
            }
        }
        return out
    }

    private fun heldout(lang: String, n: Int): List<String> =
        File(TestData.resourceDir, "eval/heldout_$lang.txt").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !TestData.lexicon(lang).contains(it) }.take(n)

    // ------------------------------------------------------------------ 1. heap per structure

    @Test
    fun `1 heap per structure`() {
        val text = StringBuilder()
        text.appendLine("# Heap per structure (JVM unit-test run; walker = reflective deep size, GC = used heap after GC)")
        for (lang in langs) {
            val m = misspellings(lang)
            val g0 = Spike644HeapSize.usedAfterGc()
            val lexicon = loadLexicon(lang)
            val g1 = Spike644HeapSize.usedAfterGc()
            val bigrams = TestData.source(lang).open(LanguageEntry.BIGRAMS)!!.use { BigramModel.load(it, lexicon) }
            val g2 = Spike644HeapSize.usedAfterGc()
            val charModel = Languages.charModel(lexicon, m)
            val g3 = Spike644HeapSize.usedAfterGc()
            val c = corrector(lang, lexicon, bigrams, charModel)
            val g4 = Spike644HeapSize.usedAfterGc()
            text.appendLine()
            text.appendLine("## $lang: ${lexicon.size} words, ${lexicon.store.nodeCount} trie nodes, ${countPairs(bigrams)} word pairs")
            text.appendLine("GC deltas (MB): lexicon ${mb(g1 - g0)}, +bigrams ${mb(g2 - g1)}, +letter model ${mb(g3 - g2)}, +corrector rest ${mb(g4 - g3)}, total ${mb(g4 - g0)}")
            for (layout in Layout.values()) {
                text.appendLine()
                text.appendLine("### $lang, layout ${layout.name}")
                text.appendLine("| structure | MB |")
                text.appendLine("|---|---:|")
                val w = Spike644HeapSize(layout)
                var sum = 0L
                fun row(name: String, bytes: Long) { sum += bytes; text.appendLine("| $name | ${mb(bytes)} |") }
                val s = lexicon.store as HeapLexiconStore
                val n = s.size.toLong()
                val shell = ((layout.arrayHeader + 4 * n + 7) / 8) * 8
                val wordsAll = w.size(s.words)
                row("lexicon: word Strings (objects + chars)", wordsAll - shell)
                row("lexicon: Array<String> of words (refs)", shell)
                val index = w.size(s.index)
                val boxes = (n - 128).coerceAtLeast(0) * 16
                val nodeSize = if (layout == Layout.JVM) 32L else 24L
                row("lexicon: index HashMap table", index - boxes - n * nodeSize)
                row("lexicon: index HashMap nodes", n * nodeSize)
                row("lexicon: index boxed Integers", boxes)
                row("lexicon: logProbs DoubleArray", w.size(s.logProbs))
                row("lexicon: trie nodeChar CharArray", w.size(s.nodeChars))
                row("lexicon: trie firstChild IntArray", w.size(s.firstChildren))
                row("lexicon: trie nextSibling IntArray", w.size(s.nextSiblings))
                row("lexicon: trie wordAt IntArray", w.size(s.wordAtNode))
                row("lexicon: trie top-3 IntArray", w.size(s.tops))
                row("lexicon: generated BitSet + leftOut + objects", w.size(lexicon))
                row("bigrams: pairs LongIntMap (keys+values+used)", w.size(bigrams.pairs))
                row("bigrams: followerTotal + followerTypes", w.size(bigrams.followerTotal) + w.size(bigrams.followerTypes))
                val endings = Spike644HeapSize.field(bigrams, "endings")!!
                for (f in Spike644HeapSize.fieldNames(endings)) row("bigrams: endings.$f", w.size(Spike644HeapSize.field(endings, f)))
                row("bigrams: rest", w.size(bigrams))
                row("letter model (CharModel, 4 orders x 3 LongIntMaps)", w.size(charModel))
                for (f in Spike644HeapSize.fieldNames(c)) {
                    val v = Spike644HeapSize.field(c, f) ?: continue
                    val b = w.size(v)
                    if (b >= 50_000) row("corrector: $f", b) else sum += b
                }
                row("corrector: other fields (< 50 KB each) and the object", w.size(c))
                text.appendLine("| **walker total** | **${mb(sum)}** |")
            }
            text.appendLine()
            text.appendLine("Walker JVM total vs GC delta: the GC delta also holds what a load left behind that is still reachable from nothing else but the test (none here), so the two should agree within a few MB.")
            check(c.inDictionary("и") || c.inDictionary("the"))
        }
        report("1-heap", text.toString())
    }

    private fun countPairs(b: BigramModel): Int { var n = 0; b.pairs.forEach { _, _ -> n++ }; return n }

    // ------------------------------------------------------------------ 2. load time

    @Test
    fun `2 load time breakdown`() {
        val text = StringBuilder()
        text.appendLine("# Load-time breakdown of the current path (JVM; ms). Round 1 is cold (class loading, interpreter), round 3 warm.")
        for (lang in langs) {
            for (round in 1..3) {
                val phases = LinkedHashMap<String, Long>()
                fun add(name: String, nanos: Long) { phases[name] = (phases[name] ?: 0L) + nanos }
                fun <T> time(name: String, block: () -> T): T { val t0 = System.nanoTime(); val r = block(); add(name, System.nanoTime() - t0); return r }
                val src = TestData.source(lang)
                // Read: the asset as text (disk + UTF-8 decoding). On a phone the asset is also inflated from the APK.
                val texts = LanguageEntry.values().associateWith { e -> src.open(e)?.let { r -> time("read+decode ${e.name.lowercase()}") { r.use { it.readText() } } } }
                val wordsText = texts.getValue(LanguageEntry.WORDS)!!
                val pairsText = texts.getValue(LanguageEntry.BIGRAMS)!!
                // What inflating the two big assets from a compressed APK entry costs (zip deflate, level 9).
                for ((name, t) in listOf("words" to wordsText, "pairs" to pairsText)) {
                    val zipped = ByteArrayOutputStream().also { bo -> DeflaterOutputStream(bo, Deflater(9, false)).use { it.write(t.toByteArray()) } }.toByteArray()
                    time("inflate $name (APK asset, simulated)") { InflaterInputStream(ByteArrayInputStream(zipped)).use { it.readBytes() } }
                    if (round == 3) add("~compressed KB $name", zipped.size / 1024L * 1_000_000L)
                }
                val m = time("parse misspellings") { Misspellings.load(StringReader(texts.getValue(LanguageEntry.MISSPELLINGS) ?: "").buffered()) }
                Lexicon.phaseTimer = { phase, nanos -> add(phase, nanos) }
                val lexicon = try {
                    time("lexicon total") { Lexicon.load(StringReader(wordsText).buffered(), m.words) }
                } finally { Lexicon.phaseTimer = null }
                val bigrams = time("bigrams total (parse + rank lookups + LongIntMap + Endings)") { BigramModel.load(StringReader(pairsText).buffered(), lexicon) }
                time("  of it: Endings.build") { Endings.build(lexicon, bigrams.pairs, bigrams.followerTotal) }
                val charModel = time("letter model (CharModel.train)") { Languages.charModel(lexicon, m) }
                val names = time("parse names") { texts.getValue(LanguageEntry.NAMES)?.let { ProperNouns.load(StringReader(it).buffered()) } ?: ProperNouns.EMPTY }
                val slips = time("parse spelling slips") { texts.getValue(LanguageEntry.SPELLING)?.let { SpellingSlips.load(StringReader(it).buffered()) } ?: SpellingSlips.EMPTY }
                val abbrev = time("parse abbreviations") { texts.getValue(LanguageEntry.ABBREVIATIONS)?.let { Abbreviations.load(StringReader(it).buffered()) } ?: Abbreviations.EMPTY }
                val rules = src.rules
                time("  corrector part: Hyphens") { Hyphens(lexicon, rules.hyphenParticles) }
                time("  corrector part: Inflections") { Inflections(lexicon, rules.finalForms) }
                time("  corrector part: AttachedPrefixes") { AttachedPrefixes(lexicon, rules.wordPrefixes) }
                val c = time("corrector constructor total (Hyphens, Inflections, prefixes, glued pairs, ...)") {
                    Languages.buildCorrector(rules, lexicon, TestData.letterRows(lang), TestData.shiftKey(lang), charModel = charModel,
                        bigrams = bigrams, abbreviations = abbrev, misspellings = m, properNouns = names, spellingSlips = slips)
                }
                check(c.inDictionary(lexicon.word(0)))
                if (round == 1 || round == 3) {
                    text.appendLine()
                    text.appendLine("## $lang, round $round")
                    text.appendLine("| phase | ms |")
                    text.appendLine("|---|---:|")
                    for ((k, v) in phases) {
                        if (k.startsWith("~")) text.appendLine("| $k | ${v / 1_000_000} |") else text.appendLine("| $k | ${ms(v)} |")
                    }
                    val total = phases.filterKeys { !it.startsWith(" ") && !it.startsWith("~") && !it.startsWith("lexicon.") && !it.startsWith("inflate") }.values.sum()
                    text.appendLine("| **sum of top-level phases (no inflate)** | **${ms(total)}** |")
                }
            }
        }
        report("2-load", text.toString())
    }

    // ------------------------------------------------------------------ 3 + 6. mapped lexicon

    @Test
    fun `3 mapped lexicon - size, open, heap, speed, correctness`() {
        val text = StringBuilder()
        text.appendLine("# Mapped word list + trie (+ frequencies): JVM numbers")
        for (lang in langs) {
            val heapLex = loadLexicon(lang)
            val file = File(outDir, "$lang.lexicon.bin")
            val t0 = System.nanoTime()
            val size = MappedLexiconStore.write(heapLex, file)
            val writeNanos = System.nanoTime() - t0
            text.appendLine()
            text.appendLine("## $lang: ${heapLex.size} words, ${heapLex.store.nodeCount} nodes")
            text.appendLine("- file: ${mb(size)} MB (${size} bytes), written in ${ms(writeNanos)} ms (converter, from the heap lexicon)")
            text.appendLine("- sections (MB): " + sections(file).joinToString(", ") { (k, v) -> "$k ${"%.2f".format(v / 1048576.0)}" })
            val zipped = ByteArrayOutputStream().also { bo -> DeflaterOutputStream(bo, Deflater(9, false)).use { it.write(file.readBytes()) } }.size()
            text.appendLine("- deflated (as it would weigh in a compressed APK or download): ${mb(zipped.toLong())} MB")

            // Open time.
            val firstOpen = System.nanoTime().let { s -> Lexicon.map(file); System.nanoTime() - s }
            val opens = (1..20).map { System.nanoTime().let { s -> Lexicon.map(file).size; System.nanoTime() - s } }.sorted()
            text.appendLine("- open (map + header + section views): first ${"%.2f".format(firstOpen / 1e6)} ms, median of 20 ${"%.3f".format(opens[10] / 1e6)} ms (file in the OS page cache)")

            // Heap of the reader.
            val gA = Spike644HeapSize.usedAfterGc()
            val mapped = Lexicon.map(file)
            val gB = Spike644HeapSize.usedAfterGc()
            val jvmReader = Spike644HeapSize(Layout.JVM).size(mapped)
            text.appendLine("- reader heap: walker ${jvmReader} bytes (JVM layout), GC delta ${(gB - gA) / 1024} KB; the heap lexicon it replaces: walker ${mb(Spike644HeapSize(Layout.JVM).size(heapLex))} MB")

            // Same words, frequencies, trie.
            val heapStore = heapLex.store as HeapLexiconStore
            val mStore = mapped.store
            for (id in 0 until heapLex.size) {
                if (heapLex.word(id) != mapped.word(id) || heapLex.logProb(id) != mapped.logProb(id) || heapStore.isGenerated(id) != mStore.isGenerated(id)) error("$lang word $id differs")
            }
            for (node in 0 until heapStore.nodeCount) {
                if (heapStore.nodeChar(node) != mStore.nodeChar(node) || heapStore.firstChild(node) != mStore.firstChild(node) ||
                    heapStore.nextSibling(node) != mStore.nextSibling(node) || heapStore.wordAt(node) != mStore.wordAt(node) ||
                    (0 until Lexicon.TOP_PER_NODE).any { heapStore.top(node, it) != mStore.top(node, it) }) error("$lang node $node differs")
            }
            assertEquals(heapLex.leftOut, mapped.leftOut)
            assertEquals(heapLex.countedWords(), mapped.countedWords())
            text.appendLine("- identical: all ${heapLex.size} words, log-probabilities, generated flags, ${heapStore.nodeCount} trie nodes (char, first child, next sibling, word, top 3), left-out set, counted words")

            // Exact lookups.
            val cases = evalCases(lang, 2000, seed = 644)
            val queries = cases.flatMap { listOfNotNull(it.typed, it.intended, it.previous) }
            val ids = IntArray(queries.size) { heapLex.store.idOf(queries[it]) }
            for (i in queries.indices) assertEquals(queries[i], ids[i], mapped.store.idOf(queries[i]))
            fun bench(name: String, store: LexiconStore): String {
                var sink = 0
                repeat(3) { for (q in queries) sink += store.idOf(q) } // warm up
                val rounds = (100_000 + queries.size - 1) / queries.size
                val s = System.nanoTime()
                repeat(rounds) { for (q in queries) sink += store.idOf(q) }
                val per = (System.nanoTime() - s).toDouble() / (rounds * queries.size)
                return "$name %.0f ns".format(per) + if (sink == 42) "!" else ""
            }
            val heapTrie = object : LexiconStore by heapStore {
                override fun idOf(word: String): Int = heapLex.nodeFor(word)?.let { heapStore.wordAt(it) } ?: -1
            }
            val mappedTrie = object : LexiconStore by mapped.store {
                override fun idOf(word: String): Int = (mapped.store as MappedLexiconStore).idOfByTrie(word)
            }
            text.appendLine("- exact lookup (word -> id), ${queries.size} eval words x rounds = 100k+: " +
                listOf(bench("heap HashMap", heapStore), bench("heap trie walk", heapTrie), bench("mapped hash index", mapped.store), bench("mapped trie walk", mappedTrie)).joinToString(", "))
            val rnd = Random(1)
            val randomIds = IntArray(100_000) { rnd.nextInt(heapLex.size) }
            fun benchWord(name: String, l: Lexicon): String {
                var sink = 0
                repeat(2) { for (id in randomIds) sink += l.word(id).length }
                val s = System.nanoTime()
                for (id in randomIds) sink += l.word(id).length
                return "$name %.0f ns".format((System.nanoTime() - s).toDouble() / randomIds.size) + if (sink == 42) "!" else ""
            }
            text.appendLine("- word(id) (decode to String), 100k random ids: ${benchWord("heap", heapLex)}, ${benchWord("mapped", mapped)}")

            // Node-visit benchmark: the corrector's trie search shape (edit-distance rows, pruned), unit costs.
            val trieBench = TrieBench(heapStore)
            for (pass in 1..2) {
                val (aNanos, aVisits, aHits) = trieBench.runArrays(cases)
                val (hNanos, hVisits, hHits) = trieBench.runStore(heapStore, cases)
                val (mNanos, mVisits, mHits) = trieBench.runStore(mapped.store, cases)
                assertEquals(aHits, hHits); assertEquals(aHits, mHits); assertEquals(aVisits, mVisits)
                if (pass == 2) text.appendLine("- trie search (edit distance <= 2, ${cases.size} typos, ${aVisits / cases.size} nodes visited per word): " +
                    "raw arrays (master's code shape) %.0f us/word, heap store via interface %.0f us/word, mapped %.0f us/word; same hits (${aHits} word ids)".format(
                        aNanos / 1e3 / cases.size, hNanos / 1e3 / cases.size, mNanos / 1e3 / cases.size))
            }

            // 6. Correctness of the corrector: full candidate lists, heap vs mapped, with context.
            val heapBigrams = TestData.source(lang).open(LanguageEntry.BIGRAMS)!!.use { BigramModel.load(it, heapLex) }
            val mappedBigrams = TestData.source(lang).open(LanguageEntry.BIGRAMS)!!.use { BigramModel.load(it, mapped) }
            val heapC = corrector(lang, heapLex, heapBigrams)
            val mappedC = corrector(lang, mapped, mappedBigrams)
            val warm = evalCases(lang, 400, seed = 99, skip = 5000)
            for (c in warm) { heapC.correct(c.typed, c.previous); mappedC.correct(c.typed, c.previous) }
            val rare = heldout(lang, 500)
            var differ = 0
            val examples = ArrayList<String>()
            var heapNanos = 0L
            var mappedNanos = 0L
            var withCorrection = 0
            for ((i, c) in cases.withIndex()) {
                // Alternate which backend goes first, so neither always meets a warmer cache.
                val (a, b) = if (i % 2 == 0) {
                    val s1 = System.nanoTime(); val r1 = heapC.correct(c.typed, c.previous); heapNanos += System.nanoTime() - s1
                    val s2 = System.nanoTime(); val r2 = mappedC.correct(c.typed, c.previous); mappedNanos += System.nanoTime() - s2
                    r1 to r2
                } else {
                    val s2 = System.nanoTime(); val r2 = mappedC.correct(c.typed, c.previous); mappedNanos += System.nanoTime() - s2
                    val s1 = System.nanoTime(); val r1 = heapC.correct(c.typed, c.previous); heapNanos += System.nanoTime() - s1
                    r1 to r2
                }
                if (a.autoCorrection != null) withCorrection++
                if (a != b) { differ++; if (examples.size < 5) examples += "${c.typed}: $a / $b" }
            }
            var rareDiffer = 0
            for (w in rare) {
                if (heapC.correct(w, BigramModel.START) != mappedC.correct(w, BigramModel.START)) rareDiffer++
                if (heapC.correct(w) != mappedC.correct(w)) rareDiffer++
            }
            text.appendLine("- corrector check: ${cases.size} eval typos with the word before (${withCorrection} auto-corrected) and ${rare.size} held-out rare words x 2 contexts: " +
                "Result (suggestions with scores, costs, kinds; auto-correction; why kept) differs in $differ typos and $rareDiffer rare-word runs" +
                (if (examples.isEmpty()) "" else "; e.g. $examples"))
            text.appendLine("- correct() time: heap lexicon %.2f ms/word, mapped lexicon %.2f ms/word (bigrams on the heap in both)".format(
                heapNanos / 1e6 / cases.size, mappedNanos / 1e6 / cases.size))
            val wj = Spike644HeapSize(Layout.JVM)
            val heapTotal = wj.size(heapC)
            val wm = Spike644HeapSize(Layout.JVM)
            val mappedTotal = wm.size(mappedC)
            text.appendLine("- whole corrector heap (walker, JVM layout): with the heap lexicon ${mb(heapTotal)} MB, with the mapped lexicon ${mb(mappedTotal)} MB")
            assertEquals(0, differ)
            assertEquals(0, rareDiffer)
        }
        report("3-mapped", text.toString())
    }

    private fun sections(file: File): List<Pair<String, Long>> {
        val names = listOf("alphabet", "wordOffsets", "wordBytes", "logProbs", "generated", "nodeChars", "hasChild", "nextSibling", "wordAt", "top3", "leftOut", "hashIndex")
        val b = ByteBuffer.wrap(file.readBytes(), 0, 7 * 4 + 12 * 8).order(ByteOrder.LITTLE_ENDIAN)
        return names.mapIndexed { i, n -> n to b.getInt(7 * 4 + 8 * i + 4).toLong() }
    }

    /** A pruned edit-distance walk of the trie, the shape of Corrector.TrieSearch with unit costs. */
    private class TrieBench(heap: HeapLexiconStore) {
        private val chars = heap.nodeChars
        private val first = heap.firstChildren
        private val next = heap.nextSiblings
        private val wordAt = heap.wordAtNode

        data class Run(val nanos: Long, val visits: Long, val hits: Long)

        private fun maxCost(len: Int) = if (len <= 4) 1 else 2

        fun runArrays(cases: List<Case>): Run {
            var visits = 0L; var hits = 0L
            val s = System.nanoTime()
            for (c in cases) {
                val t = c.typed
                val rows = Array(t.length + 8) { IntArray(t.length + 1) }
                for (j in 0..t.length) rows[0][j] = j
                val max = maxCost(t.length)
                fun visit(node: Int, depth: Int) {
                    visits++
                    if (depth >= rows.size) return
                    val prev = rows[depth - 1]; val cur = rows[depth]; val ch = chars[node]
                    cur[0] = depth
                    var min = cur[0]
                    for (j in 1..t.length) {
                        val v = minOf(prev[j - 1] + (if (t[j - 1] == ch) 0 else 1), prev[j] + 1, cur[j - 1] + 1)
                        cur[j] = v; if (v < min) min = v
                    }
                    if (wordAt[node] >= 0 && cur[t.length] <= max) hits++
                    if (min > max) return
                    var child = first[node]
                    while (child >= 0) { visit(child, depth + 1); child = next[child] }
                }
                var child = first[0]
                while (child >= 0) { visit(child, 1); child = next[child] }
            }
            return Run(System.nanoTime() - s, visits, hits)
        }

        fun runStore(store: LexiconStore, cases: List<Case>): Run {
            var visits = 0L; var hits = 0L
            val s = System.nanoTime()
            for (c in cases) {
                val t = c.typed
                val rows = Array(t.length + 8) { IntArray(t.length + 1) }
                for (j in 0..t.length) rows[0][j] = j
                val max = maxCost(t.length)
                fun visit(node: Int, depth: Int) {
                    visits++
                    if (depth >= rows.size) return
                    val prev = rows[depth - 1]; val cur = rows[depth]; val ch = store.nodeChar(node)
                    cur[0] = depth
                    var min = cur[0]
                    for (j in 1..t.length) {
                        val v = minOf(prev[j - 1] + (if (t[j - 1] == ch) 0 else 1), prev[j] + 1, cur[j - 1] + 1)
                        cur[j] = v; if (v < min) min = v
                    }
                    if (store.wordAt(node) >= 0 && cur[t.length] <= max) hits++
                    if (min > max) return
                    var child = store.firstChild(node)
                    while (child >= 0) { visit(child, depth + 1); child = store.nextSibling(child) }
                }
                var child = store.firstChild(0)
                while (child >= 0) { visit(child, 1); child = store.nextSibling(child) }
            }
            return Run(System.nanoTime() - s, visits, hits)
        }
    }

    // ------------------------------------------------------------------ 4. word pairs

    @Test
    fun `4 word pair backends`() {
        val text = StringBuilder()
        text.appendLine("# Word-pair (bigram) count lookups: on-heap LongIntMap vs mapped file vs SQLite (sqlite-jdbc on the JVM)")
        for (lang in langs) {
            val lexicon = TestData.lexicon(lang)
            val bigrams = TestData.bigrams(lang)
            // Record the corrector's own lookups over the eval typos.
            val c = corrector(lang, lexicon, bigrams)
            val cases = evalCases(lang, 2000, seed = 644)
            val keys = LongArrayList()
            val contextsPerWord = ArrayList<Int>()
            for (case in cases) {
                val before = keys.size
                bigrams.onPairLookup = { keys.add(it) }
                try { c.correct(case.typed, case.previous) } finally { bigrams.onPairLookup = null }
                val ctx = HashSet<Long>(); for (i in before until keys.size) ctx += keys[i] ushr 32
                contextsPerWord += ctx.size
            }
            val perWord = keys.size.toDouble() / cases.size
            val sorted = (0 until keys.size).map { keys[it] }
            val lookups = LongArray(100_000) { sorted[it % sorted.size] }
            val expected = IntArray(lookups.size) { bigrams.pairs[lookups[it]] }
            val hitShare = expected.count { it > 0 }.toDouble() / expected.size

            val entries = ArrayList<Pair<Long, Int>>()
            bigrams.pairs.forEach { k, v -> entries += k to v }
            entries.sortBy { it.first }
            val contexts = lexicon.size + 1

            text.appendLine()
            text.appendLine("## $lang: ${entries.size} pairs; the corrector made ${keys.size} pair lookups for ${cases.size} typos = %.0f per word (%.1f distinct contexts per word, %.0f%% hits)".format(
                perWord, contextsPerWord.average(), 100 * hitShare))
            text.appendLine("| backend | build | size MB | open | ns/lookup (100k) | per word (x %.0f) |".format(perWord))
            text.appendLine("|---|---:|---:|---:|---:|---:|")

            fun bench(get: (Long) -> Int): Double {
                var sink = 0
                for (k in lookups) sink += get(k) // warm up
                for (i in lookups.indices) assertEquals(expected[i], get(lookups[i]))
                val s = System.nanoTime()
                for (k in lookups) sink += get(k)
                return (System.nanoTime() - s).toDouble() / lookups.size + if (sink == 42) 0.0 else 0.0
            }
            fun row(name: String, build: String, sizeMb: String, open: String, ns: Double) =
                text.appendLine("| $name | $build | $sizeMb | $open | %.0f | %.1f us |".format(ns, ns * perWord / 1000))

            val heapBytes = Spike644HeapSize(Layout.JVM).size(bigrams.pairs)
            row("heap LongIntMap (now)", "parse at load", mb(heapBytes) + " (heap)", "-", bench { bigrams.pairs[it] })

            // Mapped, sorted per context: ctxStart[contexts + 1], follower[P], count[P]; binary search.
            val sortedFile = File(outDir, "$lang.pairs.sorted.bin")
            val tS = System.nanoTime()
            run {
                val p = entries.size
                val buf = ByteBuffer.allocate(4 * (contexts + 1) + 8 * p).order(ByteOrder.LITTLE_ENDIAN)
                val starts = IntArray(contexts + 1)
                for ((k, _) in entries) starts[(k ushr 32).toInt() + 1]++
                for (i in 1..contexts) starts[i] += starts[i - 1]
                for (i in 0..contexts) buf.putInt(4 * i, starts[i])
                entries.forEachIndexed { i, (k, v) -> buf.putInt(4 * (contexts + 1) + 4 * i, k.toInt()); buf.putInt(4 * (contexts + 1) + 4 * p + 4 * i, v) }
                sortedFile.writeBytes(buf.array())
            }
            val buildS = System.nanoTime() - tS
            val oS = System.nanoTime()
            val sortedMap = RandomAccessFile(sortedFile, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }.order(ByteOrder.LITTLE_ENDIAN)
            val startsBuf = sliceAt(sortedMap, 0).asIntBuffer()
            val followers = sliceAt(sortedMap, 4 * (contexts + 1)).asIntBuffer()
            val countsBuf = sliceAt(sortedMap, 4 * (contexts + 1) + 4 * entries.size).asIntBuffer()
            val openS = System.nanoTime() - oS
            row("mapped, sorted per context, binary search", "${ms(buildS)} ms", mb(sortedFile.length()), "%.2f ms".format(openS / 1e6),
                bench { key -> sortedLookup(startsBuf, followers, countsBuf, (key ushr 32).toInt(), key.toInt()) })

            // Mapped open-addressing hash (the LongIntMap layout in a file).
            val hashFile = File(outDir, "$lang.pairs.hash.bin")
            val tH = System.nanoTime()
            val cap = Integer.highestOneBit(entries.size * 2 - 1) shl 1
            run {
                val buf = ByteBuffer.allocate(12 * cap).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until cap) buf.putLong(8 * i, -1L)
                for ((k, v) in entries) {
                    var i = slot(k, cap)
                    while (buf.getLong(8 * i) != -1L) i = (i + 1) and (cap - 1)
                    buf.putLong(8 * i, k); buf.putInt(8 * cap + 4 * i, v)
                }
                hashFile.writeBytes(buf.array())
            }
            val buildH = System.nanoTime() - tH
            val oH = System.nanoTime()
            val hashMap = RandomAccessFile(hashFile, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }.order(ByteOrder.LITTLE_ENDIAN)
            val hKeys = sliceAt(hashMap, 0).asLongBuffer()
            val hValues = sliceAt(hashMap, 8 * cap).asIntBuffer()
            val openH = System.nanoTime() - oH
            row("mapped, open-addressing hash", "${ms(buildH)} ms", mb(hashFile.length()), "%.2f ms".format(openH / 1e6),
                bench { key -> hashLookup(hKeys, hValues, cap, key) })

            // SQLite: one row per pair, (context, word) primary key, no rowid.
            val dbFile = File(outDir, "$lang.pairs.db")
            dbFile.delete()
            val tQ = System.nanoTime()
            DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { db ->
                db.createStatement().use { it.execute("PRAGMA journal_mode=OFF"); it.execute("PRAGMA synchronous=OFF") }
                db.createStatement().use { it.execute("CREATE TABLE pairs(ctx INTEGER NOT NULL, word INTEGER NOT NULL, n INTEGER NOT NULL, PRIMARY KEY(ctx, word)) WITHOUT ROWID") }
                db.autoCommit = false
                db.prepareStatement("INSERT INTO pairs VALUES(?, ?, ?)").use { ins ->
                    for ((k, v) in entries) { ins.setInt(1, (k ushr 32).toInt()); ins.setInt(2, k.toInt()); ins.setInt(3, v); ins.addBatch() }
                    ins.executeBatch()
                }
                db.commit()
            }
            val buildQ = System.nanoTime() - tQ
            val oQ = System.nanoTime()
            DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { db ->
                val point = db.prepareStatement("SELECT n FROM pairs WHERE ctx = ? AND word = ?")
                val openQ = System.nanoTime() - oQ
                row("SQLite point query per lookup (JDBC, JVM)", "${ms(buildQ)} ms", mb(dbFile.length()), "%.2f ms".format(openQ / 1e6), bench { key ->
                    point.setInt(1, (key ushr 32).toInt()); point.setInt(2, key.toInt())
                    point.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
                })
                // One query per context: all its followers once, then lookups in a small map.
                val byCtx = db.prepareStatement("SELECT word, n FROM pairs WHERE ctx = ?")
                var queries = 0
                val cache = HashMap<Int, HashMap<Int, Int>>()
                val nsCtx = bench { key ->
                    val ctx = (key ushr 32).toInt()
                    val m = cache.getOrPut(ctx) {
                        queries++
                        if (cache.size > 64) cache.clear()
                        HashMap<Int, Int>().also { m -> byCtx.setInt(1, ctx); byCtx.executeQuery().use { rs -> while (rs.next()) m[rs.getInt(1)] = rs.getInt(2) } }
                    }
                    m[key.toInt()] ?: 0
                }
                row("SQLite, one query per context, then a small map (64 contexts kept)", "-", "-", "-", nsCtx)
                point.close(); byCtx.close()
            }
        }
        text.appendLine()
        text.appendLine("Android's SQLite goes through JNI (android.database.sqlite) and a CursorWindow per query: expect a point query to cost several times the JVM figure here.")
        report("4-pairs", text.toString())
    }

    private fun sliceAt(b: ByteBuffer, offset: Int): ByteBuffer {
        val d = b.duplicate()
        d.position(offset)
        return d.slice().order(ByteOrder.LITTLE_ENDIAN)
    }

    private class LongArrayList {
        private var a = LongArray(1 shl 16)
        var size = 0; private set
        fun add(v: Long) { if (size == a.size) a = a.copyOf(size * 2); a[size++] = v }
        operator fun get(i: Int) = a[i]
    }

    private fun sortedLookup(starts: IntBuffer, followers: IntBuffer, counts: IntBuffer, ctx: Int, word: Int): Int {
        var lo = starts.get(ctx)
        var hi = starts.get(ctx + 1) - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val f = followers.get(mid)
            if (f < word) lo = mid + 1 else if (f > word) hi = mid - 1 else return counts.get(mid)
        }
        return 0
    }

    private fun slot(key: Long, capacity: Int): Int {
        var h = key * -0x61c8864680b583ebL
        h = h xor (h ushr 29)
        return (h.toInt() and Int.MAX_VALUE) and (capacity - 1)
    }

    private fun hashLookup(keys: LongBuffer, values: IntBuffer, cap: Int, key: Long): Int {
        var i = slot(key, cap)
        while (true) {
            val k = keys.get(i)
            if (k == key) return values.get(i)
            if (k == -1L) return 0
            i = (i + 1) and (cap - 1)
        }
    }

    // ------------------------------------------------------------------ 7. how the corrector reads the lexicon

    private class CountingStore(private val s: LexiconStore) : LexiconStore by s {
        var idOf = 0L; var nodeChar = 0L; var word = 0L; var logProb = 0L; var next = 0L
        val callers = HashMap<String, Long>()
        var sample = false
        private fun note(kind: String, n: Long) {
            if (!sample || n % 31 != 0L) return
            val frames = Throwable().stackTrace.drop(1).filter { f -> !f.className.contains("CountingStore") && !f.className.endsWith(".Lexicon") }
                .take(2).joinToString(" < ") { f -> f.className.substringAfterLast('.') + "." + f.methodName }
            callers.merge(kind + " " + frames, 31L, Long::plus)
        }
        override fun idOf(word: String): Int { idOf++; note("idOf", idOf); return s.idOf(word) }
        override fun nodeChar(node: Int): Char { nodeChar++; return s.nodeChar(node) }
        override fun word(id: Int): String { word++; note("word", word); return s.word(id) }
        override fun logProb(id: Int): Double { logProb++; return s.logProb(id) }
        override fun nextSibling(node: Int): Int { next++; return s.nextSibling(node) }
    }

    @Test
    fun `7 lexicon reads per word`() {
        val text = StringBuilder()
        text.appendLine("# Lexicon reads per corrected word (eval typos with the word before, full corrector)")
        for (lang in langs) {
            val heap = TestData.lexicon(lang)
            val counting = CountingStore(heap.store)
            val lexicon = Lexicon(counting, heap.leftOut)
            val bigrams = TestData.source(lang).open(LanguageEntry.BIGRAMS)!!.use { BigramModel.load(it, lexicon) }
            val c = corrector(lang, lexicon, bigrams, charModel = Languages.charModel(heap, misspellings(lang)))
            val cases = evalCases(lang, 2000, seed = 644)
            counting.idOf = 0; counting.nodeChar = 0; counting.word = 0; counting.logProb = 0; counting.next = 0
            counting.sample = true
            for (case in cases) c.correct(case.typed, case.previous)
            counting.sample = false
            val n = cases.size.toDouble()
            text.appendLine("- $lang: per word %.0f exact lookups (idOf), %.0f trie node reads (nodeChar), %.0f sibling steps, %.0f word(id) decodes, %.0f logProb(id) reads".format(
                counting.idOf / n, counting.nodeChar / n, counting.next / n, counting.word / n, counting.logProb / n))
            for ((k, v) in counting.callers.entries.sortedByDescending { it.value }.take(12)) text.appendLine("  - %.0f per word: %s".format(v / n, k))
        }
        report("7-reads", text.toString())
    }

    // ------------------------------------------------------------------ 5. personal data today

    @Test
    fun `5 personal model at its caps`() {
        val text = StringBuilder()
        text.appendLine("# The personal model as stored today (files/personal/<lang>.txt), filled to its caps")
        val words = TestData.lexicon("ru").words().take(20_000)
        val saved = buildString {
            appendLine("personal-model v1")
            appendLine("b\t0.3")
            words.forEachIndexed { i, w -> appendLine("w\t$w\t${1 + i % 50}.0") }
            for (i in 0 until 30_000) appendLine("p\t${words[i % 20_000]}\t${words[(i * 7 + 1) % 20_000]}\t${1 + i % 9}.0")
            for (i in 0 until 5_000) appendLine("f\t${words[i].reversed()}x\t${words[i]}\t${1 + i % 4}.0")
            for (i in 0 until 5_000) appendLine("r\t${words[i]}q\t1.0")
            for (i in 0 until 2_000) appendLine("s\t${words[i]} ${words[i + 1]}\t3.0")
        }
        val t0 = System.nanoTime()
        val model = PersonalModel.load("ru", StringReader(saved).buffered())
        val loadNanos = System.nanoTime() - t0
        val out = StringBuilder()
        val t1 = System.nanoTime()
        model.save(out)
        val saveNanos = System.nanoTime() - t1
        text.appendLine("- 20k words, 30k pairs, 5k fixes, 5k kept words, 2k phrases: file ${mb(out.toString().toByteArray().size.toLong())} MB; load ${ms(loadNanos)} ms, save (whole file, on every change today) ${ms(saveNanos)} ms (JVM)")
        text.appendLine("- heap: walker JVM ${mb(Spike644HeapSize(Layout.JVM).size(model))} MB, ART ${mb(Spike644HeapSize(Layout.ART).size(model))} MB")
        assertTrue(model.wordCount(words[0]) > 0)
        report("5-personal", text.toString())
    }
}
