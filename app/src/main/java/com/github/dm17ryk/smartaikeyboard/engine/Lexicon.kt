package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader
import java.io.File
import java.util.BitSet
import kotlin.math.ln

/**
 * Word list with frequencies, stored as a compact array-based trie.
 *
 * Input format: one `word<TAB>count` per line (lower-case words). Lines that do not parse are skipped.
 * The words after a [GENERATED_MARKER] line are generated: forms no corpus counted ([countedWords], #246).
 * Every node also keeps its [TOP_PER_NODE] most frequent words below it, for fast completions.
 *
 * Spike #644: the words, frequencies and trie sit behind a [LexiconStore], either on the Java heap
 * ([HeapLexiconStore], as before) or in a memory-mapped file ([MappedLexiconStore], [map]).
 */
class Lexicon internal constructor(
    internal val store: LexiconStore,
    /**
     * Words of the list left out when it was loaded ([load]'s exclude that the list really had): a
     * known misspelling the dictionary file has, not one only the table lists (#497).
     */
    val leftOut: Set<String>,
) {
    val size: Int get() = store.size

    fun word(id: Int): String = store.word(id)
    fun words(): List<String> = object : AbstractList<String>() {
        override val size: Int get() = store.size
        override fun get(index: Int): String = store.word(index)
    }

    /**
     * The words a corpus counted: all but the generated ones. Forms made from a morphology
     * dictionary (tools/dict_paradigms, #246) are words to know and to correct to, but the letter
     * model learns from these only ([Languages.charModel]).
     */
    fun countedWords(): List<String> =
        if (!store.hasGenerated) words() else (0 until size).filter { !store.isGenerated(it) }.map(store::word)

    fun logProb(id: Int): Double = store.logProb(id)

    /** Log-probability of [word] (lower-case), or null when the word is unknown. */
    fun logProb(word: String): Double? = store.idOf(word).let { if (it < 0) null else store.logProb(it) }

    fun contains(word: String): Boolean = store.idOf(word) >= 0

    /** Rank of a word by frequency, 0 = most frequent; null when unknown. */
    fun rank(word: String): Int? = store.idOf(word).let { if (it < 0) null else it }

    internal fun nodeChar(node: Int): Char = store.nodeChar(node)
    internal fun firstChild(node: Int): Int = store.firstChild(node)
    internal fun nextSibling(node: Int): Int = store.nextSibling(node)
    internal fun wordAt(node: Int): Int = store.wordAt(node)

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
        for (ch in prefix) {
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

        /**
         * The line that starts the generated part of a word list (#246): the forms that
         * tools/dict_paradigms adds below the corpus words, each with a count under the corpus cut.
         */
        const val GENERATED_MARKER = "#generated"

        /** Spike #644: called with each build phase's name and its nanoseconds, when set. */
        @Volatile internal var phaseTimer: ((String, Long) -> Unit)? = null

        internal inline fun <T> timed(phase: String, block: () -> T): T {
            val timer = phaseTimer ?: return block()
            val t0 = System.nanoTime()
            val r = block()
            timer(phase, System.nanoTime() - t0)
            return r
        }

        /** [exclude]: words left out (lower case), such as known misspellings ([Misspellings]). */
        fun load(reader: BufferedReader, exclude: Set<String> = emptySet()): Lexicon {
            val (counts, leftOut, counted) = timed("lexicon.parse") { parse(reader, exclude) }
            return build(counts, leftOut, counted)
        }

        /** The counts of a word list, the words of [exclude] it had, and how many words a corpus counted. */
        internal fun parse(reader: BufferedReader, exclude: Set<String>): Triple<LinkedHashMap<String, Long>, Set<String>, Int> {
            val counts = LinkedHashMap<String, Long>()
            val leftOut = HashSet<String>()
            // Words first met after the marker come after every counted word in [counts].
            var counted = -1
            reader.forEachLine { line ->
                if (counted < 0 && line.startsWith(GENERATED_MARKER)) counted = counts.size
                val tab = line.indexOf('\t')
                if (tab <= 0) return@forEachLine
                val word = line.substring(0, tab).trim().lowercase()
                val count = line.substring(tab + 1).trim().toLongOrNull() ?: return@forEachLine
                if (word.isEmpty() || count <= 0) return@forEachLine
                if (word in exclude) leftOut += word else counts[word] = (counts[word] ?: 0L) + count
            }
            return Triple(counts, leftOut, if (counted < 0) counts.size else counted)
        }

        /** [counted]: the first [counted] words of [counts] (in its order) a corpus counted, the rest are generated. */
        fun build(counts: Map<String, Long>, leftOut: Set<String> = emptySet(), counted: Int = counts.size): Lexicon {
            // Ids are frequency ranks: id 0 is the most frequent word.
            val byFreq = timed("lexicon.sort") { counts.entries.withIndex().sortedByDescending { it.value.value } }
            val words = Array(byFreq.size) { byFreq[it].value.key }
            // Shares of the counted words: generated forms stand for uses the corpus had below its
            // cut, which it never counted either, so they take nothing from the words it did count
            // (#246). A word counted before keeps its probability, and every score made with it.
            val total = byFreq.sumOf { if (it.index < counted || counted == 0) it.value.value else 0L }.toDouble()
            val logProbs = DoubleArray(byFreq.size) { ln(byFreq[it].value.value / total) }
            val generated = BitSet(byFreq.size)
            byFreq.forEachIndexed { id, entry -> if (entry.index >= counted) generated.set(id) }
            // A generated form scores as the rarest counted word: its count, under the cut, only
            // ranks it among the others. The rarest word stays the corpus cut, the ceiling of every
            // word the dictionary lacks (Corrector, Inflections); with it lowered to the forms'
            // counts, rare words the generator left out were changed more (#246).
            var floor = Double.NEGATIVE_INFINITY // the last counted id is the rarest counted word
            for (id in byFreq.indices) if (!generated[id]) floor = logProbs[id]
            for (id in byFreq.indices) if (generated[id] && logProbs[id] < floor) logProbs[id] = floor
            return TrieBuilder(words, logProbs, leftOut, generated).build()
        }

        /** Spike #644: a lexicon read from a file [MappedLexiconStore.write] made, mapped, not loaded. */
        fun map(file: File): Lexicon {
            val store = MappedLexiconStore.open(file)
            return Lexicon(store, store.leftOut())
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

        fun build(): Lexicon {
            timed("lexicon.trie") {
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
            }
            val top = timed("lexicon.top") { computeTop() }
            val index = timed("lexicon.index") {
                HashMap<String, Int>(words.size * 2).apply { words.forEachIndexed { i, w -> put(w, i) } }
            }
            return Lexicon(
                HeapLexiconStore(
                    words, logProbs,
                    chars.copyOf(size), first.copyOf(size), next.copyOf(size), wordIds.copyOf(size),
                    top, index, generated,
                ),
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

/** Spike #644: where a [Lexicon] keeps its words, frequencies and trie. */
internal interface LexiconStore {
    val size: Int
    val nodeCount: Int
    val hasGenerated: Boolean
    fun word(id: Int): String
    fun logProb(id: Int): Double
    /** Id of [word], -1 when the list lacks it. */
    fun idOf(word: String): Int
    fun isGenerated(id: Int): Boolean
    fun nodeChar(node: Int): Char
    fun firstChild(node: Int): Int
    fun nextSibling(node: Int): Int
    fun wordAt(node: Int): Int
    /** The [k]-th most frequent word at or below [node], -1 past the last. */
    fun top(node: Int, k: Int): Int
}

/** The lexicon on the Java heap, as before #644: arrays, and a HashMap from each word to its id. */
internal class HeapLexiconStore(
    internal val words: Array<String>,
    internal val logProbs: DoubleArray,
    internal val nodeChars: CharArray,
    internal val firstChildren: IntArray,
    internal val nextSiblings: IntArray,
    internal val wordAtNode: IntArray,
    internal val tops: IntArray,
    internal val index: HashMap<String, Int>,
    internal val generated: BitSet,
) : LexiconStore {
    override val size: Int get() = words.size
    override val nodeCount: Int get() = nodeChars.size
    override val hasGenerated: Boolean get() = !generated.isEmpty
    override fun word(id: Int): String = words[id]
    override fun logProb(id: Int): Double = logProbs[id]
    override fun idOf(word: String): Int = index[word] ?: -1
    override fun isGenerated(id: Int): Boolean = generated[id]
    override fun nodeChar(node: Int): Char = nodeChars[node]
    override fun firstChild(node: Int): Int = firstChildren[node]
    override fun nextSibling(node: Int): Int = nextSiblings[node]
    override fun wordAt(node: Int): Int = wordAtNode[node]
    override fun top(node: Int, k: Int): Int = tops[node * Lexicon.TOP_PER_NODE + k]
}
