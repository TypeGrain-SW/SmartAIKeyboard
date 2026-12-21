package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.CharBuffer
import java.nio.DoubleBuffer
import java.nio.IntBuffer
import java.nio.channels.FileChannel

/**
 * Spike #644: a [Lexicon] in one file per language, memory-mapped ([FileChannel.map]), so the words,
 * frequencies and trie stay off the Java heap. The pages are clean and file-backed: the system can
 * drop them under memory pressure and read them back when touched.
 *
 * Layout (little-endian), version [VERSION]:
 * - header: magic, version, word count, node count, alphabet size, generated count, section count,
 *   then (offset, length) of each section; every section starts at a multiple of 8.
 * - [CHARS]: the alphabet, one UTF-16 unit each; a word's letters are stored as 1-byte indices into it.
 * - [WORD_OFFSETS] (int per word + 1) and [WORD_BYTES]: the words in id (frequency) order.
 * - [LOG_PROBS]: a double per word, exactly the heap lexicon's.
 * - [GENERATED]: a bit per word ([Lexicon.countedWords]).
 * - [NODE_CHARS] (UTF-16 unit per node), [HAS_CHILD] (bit per node), [NEXT] (int per node),
 *   [WORD_AT] (int per node), [TOP] (3 ints per node): the trie of [Lexicon], node for node. Nodes
 *   are in depth-first order, so a node's first child, when it has one, is the next node.
 * - [LEFT_OUT]: the misspellings left out of the list, UTF-8, one per line.
 * - [INDEX]: open-addressing hash table of word ids (2 slots per word, -1 empty) for exact lookups.
 */
internal class MappedLexiconStore private constructor(
    private val chars: CharArray,
    override val size: Int,
    override val nodeCount: Int,
    private val generatedCount: Int,
    private val wordOffsets: IntBuffer,
    private val wordBytes: ByteBuffer,
    private val logProbs: DoubleBuffer,
    private val generated: ByteBuffer,
    private val nodeChars: CharBuffer,
    private val hasChild: ByteBuffer,
    private val next: IntBuffer,
    private val wordAtNode: IntBuffer,
    private val tops: IntBuffer,
    private val leftOutBytes: ByteBuffer,
    private val index: IntBuffer,
) : LexiconStore {

    override val hasGenerated: Boolean get() = generatedCount > 0

    override fun word(id: Int): String {
        val start = wordOffsets.get(id)
        val end = wordOffsets.get(id + 1)
        val out = CharArray(end - start)
        for (i in out.indices) out[i] = chars[wordBytes.get(start + i).toInt() and 0xff]
        return String(out)
    }

    override fun logProb(id: Int): Double = logProbs.get(id)

    /** [idOf] through the [INDEX] hash table: one probe or two, each a length and letter compare. */
    override fun idOf(word: String): Int {
        val mask = index.limit() - 1
        var i = mix(word.hashCode()) and mask
        while (true) {
            val id = index.get(i)
            if (id < 0) return -1
            if (sameWord(id, word)) return id
            i = (i + 1) and mask
        }
    }

    private fun sameWord(id: Int, word: String): Boolean {
        val start = wordOffsets.get(id)
        if (wordOffsets.get(id + 1) - start != word.length) return false
        for (k in word.indices) if (chars[wordBytes.get(start + k).toInt() and 0xff] != word[k]) return false
        return true
    }

    /** [idOf] by walking the trie, without the index (spike: kept to compare). */
    fun idOfByTrie(word: String): Int {
        var node = Lexicon.ROOT
        for (ch in word) {
            var c = firstChild(node)
            while (c >= 0 && nodeChars.get(c) != ch) c = next.get(c)
            if (c < 0) return -1
            node = c
        }
        return wordAtNode.get(node)
    }

    override fun isGenerated(id: Int): Boolean = bit(generated, id)
    override fun nodeChar(node: Int): Char = nodeChars.get(node)
    override fun firstChild(node: Int): Int = if (bit(hasChild, node)) node + 1 else -1
    override fun nextSibling(node: Int): Int = next.get(node)
    override fun wordAt(node: Int): Int = wordAtNode.get(node)
    override fun top(node: Int, k: Int): Int = tops.get(node * Lexicon.TOP_PER_NODE + k)

    fun leftOut(): Set<String> {
        if (leftOutBytes.remaining() == 0) return emptySet()
        val bytes = ByteArray(leftOutBytes.remaining())
        leftOutBytes.duplicate().get(bytes)
        return String(bytes, Charsets.UTF_8).split('\n').filter { it.isNotEmpty() }.toHashSet()
    }

    companion object {
        const val MAGIC = 0x58444754 // "TGDX"
        const val VERSION = 2
        const val CHARS = 0
        const val WORD_OFFSETS = 1
        const val WORD_BYTES = 2
        const val LOG_PROBS = 3
        const val GENERATED = 4
        const val NODE_CHARS = 5
        const val HAS_CHILD = 6
        const val NEXT = 7
        const val WORD_AT = 8
        const val TOP = 9
        const val LEFT_OUT = 10
        const val INDEX = 11
        private const val SECTIONS = 12
        private const val HEADER_INTS = 7
        private const val MAX_ALPHABET = 255

        private fun bit(buf: ByteBuffer, i: Int): Boolean = (buf.get(i ushr 3).toInt() ushr (i and 7)) and 1 != 0

        private fun align8(n: Int) = (n + 7) and 7.inv()

        private fun mix(h: Int): Int { val x = h * -0x61c88647; return x xor (x ushr 16) }

        /**
         * Writes [lexicon] (any store) to [file]: to a temporary file first, renamed over [file] once
         * complete, so a cut-off write never leaves a broken file in its place. Returns the file size.
         */
        fun write(lexicon: Lexicon, file: File): Long {
            val s = lexicon.store
            val n = s.size
            val nodes = s.nodeCount
            // The alphabet: every letter of every word, in code order.
            val seen = java.util.BitSet(65536)
            for (id in 0 until n) for (ch in s.word(id)) seen.set(ch.code)
            val alphabet = CharArray(seen.cardinality())
            run { var i = 0; var c = seen.nextSetBit(0); while (c >= 0) { alphabet[i++] = c.toChar(); c = seen.nextSetBit(c + 1) } }
            require(alphabet.size <= MAX_ALPHABET) { "alphabet of ${alphabet.size} letters: the 1-byte word encoding holds $MAX_ALPHABET" }
            val code = IntArray(65536) { -1 }
            alphabet.forEachIndexed { i, ch -> code[ch.code] = i }

            var wordBytesLen = 0
            for (id in 0 until n) wordBytesLen += s.word(id).length
            val leftOut = lexicon.leftOut.sorted().joinToString("\n").toByteArray(Charsets.UTF_8)
            val lengths = IntArray(SECTIONS)
            lengths[CHARS] = alphabet.size * 2
            lengths[WORD_OFFSETS] = (n + 1) * 4
            lengths[WORD_BYTES] = wordBytesLen
            lengths[LOG_PROBS] = n * 8
            lengths[GENERATED] = (n + 7) / 8
            lengths[NODE_CHARS] = nodes * 2
            lengths[HAS_CHILD] = (nodes + 7) / 8
            lengths[NEXT] = nodes * 4
            lengths[WORD_AT] = nodes * 4
            lengths[TOP] = nodes * Lexicon.TOP_PER_NODE * 4
            lengths[LEFT_OUT] = leftOut.size
            val slots = Integer.highestOneBit(maxOf(1, 2 * n - 1)) shl 1
            lengths[INDEX] = slots * 4
            val offsets = IntArray(SECTIONS)
            var pos = align8((HEADER_INTS + 2 * SECTIONS) * 4)
            for (i in 0 until SECTIONS) { offsets[i] = pos; pos = align8(pos + lengths[i]) }
            val buf = ByteBuffer.allocate(pos).order(ByteOrder.LITTLE_ENDIAN)

            var generatedCount = 0
            for (id in 0 until n) if (s.isGenerated(id)) generatedCount++
            buf.putInt(MAGIC).putInt(VERSION).putInt(n).putInt(nodes).putInt(alphabet.size).putInt(generatedCount).putInt(SECTIONS)
            for (i in 0 until SECTIONS) buf.putInt(offsets[i]).putInt(lengths[i])

            alphabet.forEachIndexed { i, ch -> buf.putChar(offsets[CHARS] + 2 * i, ch) }
            var at = 0
            for (id in 0 until n) {
                buf.putInt(offsets[WORD_OFFSETS] + 4 * id, at)
                for (ch in s.word(id)) buf.put(offsets[WORD_BYTES] + at++, code[ch.code].toByte())
                buf.putDouble(offsets[LOG_PROBS] + 8 * id, s.logProb(id))
                if (s.isGenerated(id)) setBit(buf, offsets[GENERATED], id)
            }
            buf.putInt(offsets[WORD_OFFSETS] + 4 * n, at)
            for (node in 0 until nodes) {
                val first = s.firstChild(node)
                check(first < 0 || first == node + 1) { "node $node: first child $first is not the next node" }
                buf.putChar(offsets[NODE_CHARS] + 2 * node, s.nodeChar(node))
                if (first >= 0) setBit(buf, offsets[HAS_CHILD], node)
                buf.putInt(offsets[NEXT] + 4 * node, s.nextSibling(node))
                buf.putInt(offsets[WORD_AT] + 4 * node, s.wordAt(node))
                for (k in 0 until Lexicon.TOP_PER_NODE) buf.putInt(offsets[TOP] + 4 * (node * Lexicon.TOP_PER_NODE + k), s.top(node, k))
            }
            for (i in leftOut.indices) buf.put(offsets[LEFT_OUT] + i, leftOut[i])
            for (i in 0 until slots) buf.putInt(offsets[INDEX] + 4 * i, -1)
            for (id in 0 until n) {
                var i = mix(s.word(id).hashCode()) and (slots - 1)
                while (buf.getInt(offsets[INDEX] + 4 * i) >= 0) i = (i + 1) and (slots - 1)
                buf.putInt(offsets[INDEX] + 4 * i, id)
            }

            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            RandomAccessFile(tmp, "rw").use { raf ->
                raf.setLength(0)
                raf.channel.write(ByteBuffer.wrap(buf.array()))
                raf.fd.sync()
            }
            if (!tmp.renameTo(file)) {
                file.delete()
                check(tmp.renameTo(file)) { "cannot rename $tmp to $file" }
            }
            return pos.toLong()
        }

        private fun setBit(buf: ByteBuffer, sectionOffset: Int, i: Int) {
            val p = sectionOffset + (i ushr 3)
            buf.put(p, (buf.get(p).toInt() or (1 shl (i and 7))).toByte())
        }

        /** Maps [file] read-only; nothing of it is read into the heap but the header and the alphabet. */
        fun open(file: File): MappedLexiconStore {
            val mapped = RandomAccessFile(file, "r").use { raf -> raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length()) }
            val buf = mapped.order(ByteOrder.LITTLE_ENDIAN)
            require(buf.getInt(0) == MAGIC) { "$file is no lexicon file" }
            require(buf.getInt(4) == VERSION) { "$file: version ${buf.getInt(4)}, expected $VERSION" }
            val n = buf.getInt(8)
            val nodes = buf.getInt(12)
            val alphabetSize = buf.getInt(16)
            val generatedCount = buf.getInt(20)
            val sections = buf.getInt(24)
            require(sections == SECTIONS) { "$file: $sections sections, expected $SECTIONS" }
            fun section(i: Int): ByteBuffer {
                val off = buf.getInt(HEADER_INTS * 4 + 8 * i)
                val len = buf.getInt(HEADER_INTS * 4 + 8 * i + 4)
                val d = buf.duplicate()
                d.limit(off + len)
                d.position(off)
                return d.slice().order(ByteOrder.LITTLE_ENDIAN)
            }
            val alphabet = CharArray(alphabetSize).also { section(CHARS).asCharBuffer().get(it) }
            return MappedLexiconStore(
                alphabet, n, nodes, generatedCount,
                section(WORD_OFFSETS).asIntBuffer(), section(WORD_BYTES), section(LOG_PROBS).asDoubleBuffer(),
                section(GENERATED), section(NODE_CHARS).asCharBuffer(), section(HAS_CHILD),
                section(NEXT).asIntBuffer(), section(WORD_AT).asIntBuffer(), section(TOP).asIntBuffer(),
                section(LEFT_OUT), section(INDEX).asIntBuffer(),
            )
        }
    }
}
