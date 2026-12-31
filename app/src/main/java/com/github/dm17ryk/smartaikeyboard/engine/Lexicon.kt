package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader
import java.util.BitSet
import kotlin.math.ln

// Compiled into buildSrc as well (the dictionary compiler, #644): this file, WordIndex.kt,
// LexiconFile.kt, Misspellings.kt, Casing.kt and, for the word pairs (stage 2), BigramModel.kt, Endings.kt,
// LongIntMap.kt and CompiledPairs.kt, and for the letter model (stage 3) CharModel.kt, use only the Kotlin and Java libraries and one another, never
// Android or another engine type.

/**
 * Word list with frequencies, stored as a compact array-based trie.
 *
 * Input format: one `word<TAB>count` per line (lower-case words). Lines that do not parse are skipped.
 * The words after a [GENERATED_MARKER] line are generated: forms no corpus counted ([countedWords], #246).
 * Every node also keeps its [TOP_PER_NODE] most frequent words below it, for fast completions.
 *
 * The words, the trie and the word index live either in arrays on the heap ([load], [build]) or in a
 * file compiled at build time and mapped into memory ([LexiconFile], #644 stage 1); both give the same
 * words, ids, frequencies and trie.
 */
class Lexicon internal constructor(
    /** The words and trie; [LexiconFile.write] reads a heap one. */
    internal val store: LexiconStore,
    /** Word -> id; null for the store's own index. Only a test gives another ([withIndex]). */
    index: WordIndex? = null,
) {
    private val index: WordIndex = index ?: store.index

    val size: Int get() = store.size

    /**
     * Words of the list left out when it was loaded ([load]'s exclude that the list really had): a
     * known misspelling the dictionary file has, not one only the table lists (#497).
     */
    val leftOut: Set<String> get() = store.leftOut

    /**
     * log P of the rarest word, the ceiling of every word the dictionary lacks (Corrector,
     * Inflections, [AttachedPrefixes]); [Double.NaN] for an empty list. Ids are frequency ranks, so
     * today it is the last word's; the compiled file keeps it as a field of its own (#644).
     */
    val floorLogProb: Double get() = store.floorLogProb

    /**
     * Whether the words are read from a compiled file ([LexiconFile]) rather than built from their
     * text: mapped off the heap, or read into it whole ([inHeap]).
     */
    val isMapped: Boolean get() = store is MappedLexiconStore

    /** Whether the compiled file was read into the Java heap ([LexiconFile.read], #698) because it could not be mapped. */
    val inHeap: Boolean get() = (store as? MappedLexiconStore)?.onHeap == true

    fun word(id: Int): String = store.word(id)
    fun words(): List<String> = store.words()

    /**
     * The words a corpus counted: all but the generated ones. Forms made from a morphology
     * dictionary (tools/dict_paradigms, #246) are words to know and to correct to, but the letter
     * model learns from these only ([Languages.charModel]).
     */
    fun countedWords(): List<String> =
        if (!store.hasGenerated) words() else (0 until size).mapNotNull { id -> if (store.isGenerated(id)) null else store.word(id) }

    /**
     * [countedWords] one at a time, in the same order: of a mapped list, each word is a String only
     * while the caller looks at it, so going through them all keeps none on the heap.
     */
    fun countedWordSequence(): Sequence<String> =
        (0 until size).asSequence().filter { id -> !store.isGenerated(id) }.map { id -> store.word(id) }

    fun logProb(id: Int): Double = store.logProb(id)

    /** Log-probability of [word] (lower-case), or null when the word is unknown. */
    fun logProb(word: String): Double? {
        val id = index.idOf(folded(word))
        return if (id == WordIndex.ABSENT) null else store.logProb(id)
    }

    fun contains(word: String): Boolean = index.idOf(folded(word)) != WordIndex.ABSENT

    /** Rank of a word by frequency, 0 = most frequent; null when unknown. */
    fun rank(word: String): Int? {
        val id = index.idOf(folded(word))
        return if (id == WordIndex.ABSENT) null else id
    }

    /** [rank] without boxing it, for a loop of many lookups: [WordIndex.ABSENT] when unknown. */
    internal fun idOf(word: String): Int = index.idOf(folded(word))

    /** Whether word [id] is a generated form ([GENERATED_MARKER]). */
    internal fun isGenerated(id: Int): Boolean = store.isGenerated(id)

    /** The number of trie nodes, the root included. */
    internal val nodeCount: Int get() = store.nodeCount

    /** The letter of trie [node] (the root's is '\u0000'). */
    internal fun nodeChar(node: Int): Char = store.nodeChar(node)

    /** The first child of trie [node], or -1. */
    internal fun firstChild(node: Int): Int = store.firstChild(node)

    /** The next sibling of trie [node], or -1. */
    internal fun nextSibling(node: Int): Int = store.nextSibling(node)

    /** The id of the word that ends at trie [node], or -1. */
    internal fun wordAt(node: Int): Int = store.wordAt(node)

    /** The [k]th most frequent word at or below trie [node] (k < [TOP_PER_NODE]), or -1. */
    internal fun top(node: Int, k: Int): Int = store.top(node, k)

    /**
     * This list with the word -> id lookup [make] builds from its words, for a test that compares
     * lookups (#644): everything else, the trie included, is shared.
     */
    internal fun withIndex(make: (Array<String>) -> WordIndex): Lexicon = Lexicon(store, make(words().toTypedArray()))

    /** Most frequent words that start at trie [node] (including the node's own word). */
    internal fun topWords(node: Int): List<Int> {
        val out = ArrayList<Int>(TOP_PER_NODE)
        for (k in 0 until TOP_PER_NODE) {
            val id = store.top(node, k)
            if (id < 0) break
            out.add(id)
        }
        return out
    }

    /** Trie node reached by spelling [prefix] exactly, or null. */
    internal fun nodeFor(prefix: String): Int? {
        var node = ROOT
        for (ch in folded(prefix)) {
            var c = store.firstChild(node)
            while (c >= 0 && store.nodeChar(c) != ch) c = store.nextSibling(c)
            if (c < 0) return null
            node = c
        }
        return node
    }

    companion object {
        const val ROOT = 0
        const val TOP_PER_NODE = 3

        /** The Hebrew geresh (U+05F3), which the lists write as the apostrophe ('), as the subtitles and Wikipedia do (#761). */
        private const val GERESH = '׳'

        /** [word] with a geresh read as the apostrophe the lists spell it with ("צ׳יפס" = "צ'יפס"); the same string when it has none. */
        internal fun folded(word: String): String = if (word.indexOf(GERESH) < 0) word else word.replace(GERESH, '\'')

        /** Marks a word may have for [variants] to give every spelling of it (2^3 = 8); more marks are not real words. */
        private const val MAX_VARIANT_MARKS = 3

        /**
         * Every spelling of [word]: each of its marks written as the apostrophe or as the geresh, [word] itself
         * first. What the user's own words, picks and counts are kept under is what the user wrote, so they are
         * read under all of these and one word is one word however it was written (#761). A word with no mark has
         * only itself (no cost). A word with more than [MAX_VARIANT_MARKS] marks is no word: it has itself, the
         * all-apostrophe and the all-geresh spelling only.
         */
        internal fun variants(word: String): List<String> {
            var marks = 0
            for (c in word) if (c == '\'' || c == GERESH) marks++
            if (marks == 0) return listOf(word)
            val folded = folded(word)
            if (marks > MAX_VARIANT_MARKS) return listOf(word, folded, folded.replace('\'', GERESH)).distinct()
            val out = ArrayList<String>(1 shl marks)
            out += word
            for (bits in 0 until (1 shl marks)) {
                var i = 0
                val sb = StringBuilder(folded.length)
                for (c in folded) sb.append(if (c == '\'' && (bits shr i++) and 1 == 1) GERESH else c)
                val s = sb.toString()
                if (s != word) out += s
            }
            return out
        }

        /**
         * The line that starts the generated part of a word list (#246): the forms that
         * tools/dict_paradigms adds below the corpus words, each with a count under the corpus cut.
         */
        const val GENERATED_MARKER = "#generated"

        /**
         * The line that starts the added part of a word list (#761, #868): words a corpus counted that the
         * list lacked (Hebrew words with a geresh, loan words ending in a non-final letter). They are counted
         * words, but come after the list's own: the shares of the other words, and so every threshold made from
         * them (the "very rare" limit, the corpus cut), are as before the words were added.
         */
        const val ADDED_MARKER = "#added"

        /** [exclude]: words left out (lower case), such as known misspellings ([Misspellings]); [casing]: that of the list's language. */
        fun load(reader: BufferedReader, exclude: Set<String> = emptySet(), casing: Casing = Casing.PLAIN): Lexicon {
            val counts = LinkedHashMap<String, Long>()
            val leftOut = HashSet<String>()
            // Words first met after a marker come after every word in [counts] before it.
            var counted = -1
            var addedEnd = -1
            reader.forEachLine { line ->
                if (counted < 0 && line.startsWith(ADDED_MARKER)) counted = counts.size
                if (addedEnd < 0 && line.startsWith(GENERATED_MARKER)) {
                    addedEnd = counts.size
                    if (counted < 0) counted = addedEnd
                }
                val tab = line.indexOf('\t')
                if (tab <= 0) return@forEachLine
                // A geresh sign in a list line is the apostrophe the lists spell it with: two lines that fold to one word add up.
                val word = folded(casing.lower(line.substring(0, tab).trim()))
                val count = line.substring(tab + 1).trim().toLongOrNull() ?: return@forEachLine
                if (word.isEmpty() || count <= 0) return@forEachLine
                if (word in exclude) leftOut += word else counts[word] = (counts[word] ?: 0L) + count
            }
            val end = if (addedEnd < 0) counts.size else addedEnd
            return build(counts, leftOut, if (counted < 0) end else counted, end)
        }

        /**
         * [counted]: the first [counted] words of [counts] (in its order) are the list's own; the words up to
         * [addedEnd] are [ADDED_MARKER] ones (counted, but not part of the shares), the rest are generated.
         */
        fun build(
            counts: Map<String, Long>,
            leftOut: Set<String> = emptySet(),
            counted: Int = counts.size,
            addedEnd: Int = counted,
        ): Lexicon {
            // Ids are frequency ranks: id 0 is the most frequent word.
            val byFreq = counts.entries.withIndex().sortedByDescending { it.value.value }
            val words = Array(byFreq.size) { byFreq[it].value.key }
            // Shares of the counted words: generated forms stand for uses the corpus had below its
            // cut, which it never counted either, so they take nothing from the words it did count
            // (#246). A word counted before keeps its probability, and every score made with it.
            val total = byFreq.sumOf { if (it.index < counted || counted == 0) it.value.value else 0L }.toDouble()
            val logProbs = DoubleArray(byFreq.size) { ln(byFreq[it].value.value / total) }
            val generated = BitSet(byFreq.size)
            byFreq.forEachIndexed { id, entry -> if (entry.index >= addedEnd) generated.set(id) }
            // A generated form scores as the rarest counted word: its count, under the cut, only
            // ranks it among the others. The rarest word stays the corpus cut, the ceiling of every
            // word the dictionary lacks (Corrector, Inflections); with it lowered to the forms'
            // counts, rare words the generator left out were changed more (#246).
            var floor = Double.NEGATIVE_INFINITY // the last counted id is the rarest counted word
            for (id in byFreq.indices) if (!generated[id] && (byFreq[id].index < counted || counted == 0)) floor = logProbs[id]
            for (id in byFreq.indices) if (generated[id] && logProbs[id] < floor) logProbs[id] = floor
            return Lexicon(TrieBuilder(words, logProbs, leftOut, generated).build())
        }
    }

    private class TrieBuilder(
        val words: Array<String>,
        val logProbs: DoubleArray,
        val leftOut: Set<String>,
        val generated: BitSet,
    ) {
        private var size = 0
        private var chars = CharArray(1024)
        private var first = IntArray(1024)
        private var next = IntArray(1024)
        private var last = IntArray(1024)
        private var wordIds = IntArray(1024)

        private fun newNode(ch: Char): Int {
            if (size == chars.size) {
                val cap = size * 2
                chars = chars.copyOf(cap); first = first.copyOf(cap); next = next.copyOf(cap)
                last = last.copyOf(cap); wordIds = wordIds.copyOf(cap)
            }
            chars[size] = ch; first[size] = -1; next[size] = -1; last[size] = -1; wordIds[size] = -1
            return size++
        }

        fun build(): HeapLexiconStore {
            newNode('\u0000') // root
            val order = words.indices.sortedBy { words[it] }
            val path = IntArray((words.maxOfOrNull { it.length } ?: 0) + 1)
            var prev = ""
            for (id in order) {
                val w = words[id]
                val common = w.commonPrefixWith(prev).length
                var node = path[common]
                for (i in common until w.length) {
                    val child = newNode(w[i])
                    // Words are sorted, so a new child is always the greatest sibling: append it.
                    if (last[node] < 0) first[node] = child else next[last[node]] = child
                    last[node] = child
                    node = child
                    path[i + 1] = child
                }
                wordIds[node] = id
                prev = w
            }
            return HeapLexiconStore(
                words, logProbs, generated,
                chars.copyOf(size), first.copyOf(size), next.copyOf(size), wordIds.copyOf(size),
                computeTop(),
                leftOut,
            )
        }

        /** Children always have larger indices than parents, so one reverse pass fills every node. */
        private fun computeTop(): IntArray {
            val top = IntArray(size * TOP_PER_NODE) { -1 }
            val pool = ArrayList<Int>()
            for (node in size - 1 downTo 0) {
                pool.clear()
                if (wordIds[node] >= 0) pool.add(wordIds[node])
                var c = first[node]
                while (c >= 0) {
                    for (k in 0 until TOP_PER_NODE) {
                        val id = top[c * TOP_PER_NODE + k]
                        if (id < 0) break
                        pool.add(id)
                    }
                    c = next[c]
                }
                pool.sort() // id order == frequency order
                for (k in 0 until minOf(TOP_PER_NODE, pool.size)) top[node * TOP_PER_NODE + k] = pool[k]
            }
            return top
        }
    }
}

/**
 * Where a [Lexicon] keeps its words and trie (#644): arrays on the heap ([HeapLexiconStore]) or a
 * compiled file mapped into memory ([MappedLexiconStore]). Read from several threads: an
 * implementation keeps no state that a read changes.
 */
internal interface LexiconStore {
    val size: Int
    val nodeCount: Int
    val leftOut: Set<String>
    val floorLogProb: Double
    /** Whether any word is a generated form. */
    val hasGenerated: Boolean
    val index: WordIndex
    fun word(id: Int): String
    fun words(): List<String>
    fun logProb(id: Int): Double
    fun isGenerated(id: Int): Boolean
    fun nodeChar(node: Int): Char
    fun firstChild(node: Int): Int
    fun nextSibling(node: Int): Int
    fun wordAt(node: Int): Int
    fun top(node: Int, k: Int): Int
}

/** A [LexiconStore] in arrays on the heap: built from a word list's text ([Lexicon.load], [Lexicon.build]). */
internal class HeapLexiconStore(
    val wordArray: Array<String>,
    val logProbs: DoubleArray,
    val generated: BitSet,
    val nodeChars: CharArray,
    val firstChildren: IntArray,
    val nextSiblings: IntArray,
    val wordsAt: IntArray,
    /** [Lexicon.TOP_PER_NODE] ids per node, -1 past the last. */
    val tops: IntArray,
    override val leftOut: Set<String>,
) : LexiconStore {
    override val size: Int get() = wordArray.size
    override val nodeCount: Int get() = nodeChars.size
    override val floorLogProb: Double = if (logProbs.isEmpty()) Double.NaN else logProbs[logProbs.size - 1]
    override val hasGenerated: Boolean get() = !generated.isEmpty
    override val index: CompactWordIndex = CompactWordIndex(wordArray)
    override fun word(id: Int): String = wordArray[id]
    override fun words(): List<String> = wordArray.asList()
    override fun logProb(id: Int): Double = logProbs[id]
    override fun isGenerated(id: Int): Boolean = generated[id]
    override fun nodeChar(node: Int): Char = nodeChars[node]
    override fun firstChild(node: Int): Int = firstChildren[node]
    override fun nextSibling(node: Int): Int = nextSiblings[node]
    override fun wordAt(node: Int): Int = wordsAt[node]
    override fun top(node: Int, k: Int): Int = tops[node * Lexicon.TOP_PER_NODE + k]
}
