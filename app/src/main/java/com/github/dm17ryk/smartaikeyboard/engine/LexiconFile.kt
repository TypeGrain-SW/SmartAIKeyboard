package com.github.dm17ryk.smartaikeyboard.engine

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.CharBuffer
import java.nio.DoubleBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.nio.channels.FileChannel
import java.util.zip.CRC32

// Compiled into buildSrc as well (the dictionary compiler, #644): see Lexicon.kt.

/**
 * A compiled word list ([LexiconFile]) that cannot be read: not one, of another format version,
 * damaged, or compiled with other misspellings left out. The caller loads the word list's text instead.
 */
class LexiconFormatException(message: String) : IOException(message)

/**
 * The word list of one language compiled at build time (#644 stage 1): its words, frequencies, trie,
 * word index and the words left out, in one file that is mapped into memory, so none of it takes
 * Java heap. The text dictionary (assets/dict/<lang>.txt) stays the source: the Gradle task
 * buildLexicons runs [Lexicon.load] on it, with the language's misspellings left out as the app
 * leaves them out, and writes the result with [write]. The app maps the file ([open]) and reads the
 * very words, ids and trie that [Lexicon.load] would have built.
 *
 * **Format, version [VERSION].** Little-endian throughout. A header of [HEADER_SIZE] bytes:
 *
 * | offset | field |
 * |---:|---|
 * | 0 | magic [MAGIC] (the bytes "TGLX") |
 * | 4 | format version |
 * | 8 | header size |
 * | 12 | file size |
 * | 16 | CRC-32 of every byte after the header |
 * | 20 | word count |
 * | 24 | UTF-16 code units of all words |
 * | 28 | trie node count, the root included |
 * | 32 | slot bits of the word index ([CompactWordIndex.slotBits]) |
 * | 36 | id bits of the word index ([CompactWordIndex.idBitsFor]) |
 * | 40 | top words per node ([Lexicon.TOP_PER_NODE]) |
 * | 44 | words left out ([Lexicon.leftOut]) |
 * | 48 | UTF-16 code units of the words left out |
 * | 52 | CRC-32 of the excluded words ([excludedHash]) |
 * | 56 | floor: log P of the rarest word ([Lexicon.floorLogProb]), a double |
 * | 64 | section count |
 * | 68 | reserved, 0 |
 * | 72 | the section table: per [Section], its offset and its size in bytes |
 *
 * Every section starts at a multiple of [ALIGN] bytes, in [Section] order, after the header. Ids are
 * frequency ranks (0 = most frequent); a node or word id of -1 means none. The reader checks the
 * magic, the version, every count and section bound, the CRC, and that the file left out the same
 * words as the app ([excludedHash]); any mismatch is a [LexiconFormatException].
 */
object LexiconFile {
    /** "TGLX" read as a little-endian int. */
    const val MAGIC = 0x584C4754

    /** The format version this code writes and reads. A change to the layout or to [CompactWordIndex]'s rules needs a new one. */
    const val VERSION = 1

    /** The file extension of a compiled word list: assets/dict/<lang>.lex. */
    const val EXTENSION = "lex"

    /** Sections start at multiples of this many bytes. */
    const val ALIGN = 8

    /** The sections, in file order. */
    internal enum class Section {
        /** int per word, and one more: where its UTF-16 code units start in [WORD_CHARS]. */
        WORD_STARTS,
        WORD_CHARS,
        /** double per word: its log-probability ([Lexicon.logProb]). */
        LOG_PROBS,
        /** bit per word (64 to a long, word id % 64 the bit): whether it is generated ([Lexicon.countedWords]). */
        GENERATED,
        /** char per node: its letter. */
        NODE_CHARS,
        /** int per node: its first child. */
        FIRST_CHILD,
        /** int per node: its next sibling. */
        NEXT_SIBLING,
        /** int per node: the id of the word that ends there. */
        WORD_AT,
        /** [Lexicon.TOP_PER_NODE] ints per node: the most frequent words at or below it. */
        TOP,
        /** int per slot: the [CompactWordIndex] table. */
        INDEX,
        /** int per word left out, and one more: where it starts in [LEFT_OUT_CHARS]. */
        LEFT_OUT_STARTS,
        LEFT_OUT_CHARS,
    }

    private const val MAGIC_AT = 0
    private const val VERSION_AT = 4
    private const val HEADER_SIZE_AT = 8
    private const val FILE_SIZE_AT = 12
    private const val CRC_AT = 16
    private const val WORDS_AT = 20
    private const val WORD_CHARS_AT = 24
    private const val NODES_AT = 28
    private const val SLOT_BITS_AT = 32
    private const val ID_BITS_AT = 36
    private const val TOP_AT = 40
    private const val LEFT_OUT_AT = 44
    private const val LEFT_OUT_CHARS_AT = 48
    private const val EXCLUDED_AT = 52
    private const val FLOOR_AT = 56
    private const val SECTIONS_AT = 64
    private const val TABLE_AT = 72

    /** The header, the section table included. */
    val HEADER_SIZE: Int = TABLE_AT + Section.entries.size * 2 * Int.SIZE_BYTES

    /** CRC-32 of [exclude] (the words left out), sorted, each in UTF-8 and ended by '\n'. */
    fun excludedHash(exclude: Set<String>): Int {
        val crc = CRC32()
        for (w in exclude.sorted()) crc.update((w + "\n").toByteArray(Charsets.UTF_8))
        return crc.value.toInt()
    }

    /** The counts a file's sizes follow from. */
    private class Counts(
        val words: Int, val wordChars: Int, val nodes: Int, val slotBits: Int,
        val leftOut: Int, val leftOutChars: Int,
    ) {
        /** The size in bytes of each [Section]; a Long, so that a damaged count cannot overflow. */
        fun bytes(section: Section): Long = when (section) {
            Section.WORD_STARTS -> 4L * (words + 1L)
            Section.WORD_CHARS -> 2L * wordChars
            Section.LOG_PROBS -> 8L * words
            Section.GENERATED -> 8L * ((words + 63L) / 64)
            Section.NODE_CHARS -> 2L * nodes
            Section.FIRST_CHILD, Section.NEXT_SIBLING, Section.WORD_AT -> 4L * nodes
            Section.TOP -> 4L * nodes * Lexicon.TOP_PER_NODE
            Section.INDEX -> 4L shl slotBits
            Section.LEFT_OUT_STARTS -> 4L * (leftOut + 1L)
            Section.LEFT_OUT_CHARS -> 2L * leftOutChars
        }
    }

    private fun align(n: Long): Long = (n + ALIGN - 1) / ALIGN * ALIGN

    /**
     * The compiled file of [lexicon], a word list built from its text ([Lexicon.load]) with
     * [exclude] left out: the bytes to write as assets/dict/<lang>.lex.
     */
    fun write(lexicon: Lexicon, exclude: Set<String>): ByteArray {
        val s = lexicon.store as? HeapLexiconStore
            ?: throw IllegalArgumentException("only a word list built from its text is compiled")
        val index = s.index
        val leftOut = s.leftOut.sorted()
        val counts = Counts(
            s.size, checkedSize(s.wordArray.sumOf { it.length.toLong() }), s.nodeCount, index.bits,
            leftOut.size, checkedSize(leftOut.sumOf { it.length.toLong() }),
        )
        val offsets = LongArray(Section.entries.size)
        var end = HEADER_SIZE.toLong()
        for (section in Section.entries) {
            offsets[section.ordinal] = align(end)
            end = offsets[section.ordinal] + counts.bytes(section)
        }
        val b = ByteBuffer.allocate(checkedSize(end)).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(MAGIC_AT, MAGIC)
        b.putInt(VERSION_AT, VERSION)
        b.putInt(HEADER_SIZE_AT, HEADER_SIZE)
        b.putInt(FILE_SIZE_AT, b.capacity())
        b.putInt(WORDS_AT, counts.words)
        b.putInt(WORD_CHARS_AT, counts.wordChars)
        b.putInt(NODES_AT, counts.nodes)
        b.putInt(SLOT_BITS_AT, index.bits)
        b.putInt(ID_BITS_AT, index.idBits)
        b.putInt(TOP_AT, Lexicon.TOP_PER_NODE)
        b.putInt(LEFT_OUT_AT, counts.leftOut)
        b.putInt(LEFT_OUT_CHARS_AT, counts.leftOutChars)
        b.putInt(EXCLUDED_AT, excludedHash(exclude))
        b.putDouble(FLOOR_AT, s.floorLogProb)
        b.putInt(SECTIONS_AT, Section.entries.size)
        for (section in Section.entries) {
            b.putInt(TABLE_AT + 8 * section.ordinal, offsets[section.ordinal].toInt())
            b.putInt(TABLE_AT + 8 * section.ordinal + 4, counts.bytes(section).toInt())
        }
        fun at(section: Section) = offsets[section.ordinal].toInt()
        putStrings(b, at(Section.WORD_STARTS), at(Section.WORD_CHARS), s.wordArray.asList())
        for (id in 0 until counts.words) b.putDouble(at(Section.LOG_PROBS) + 8 * id, s.logProbs[id])
        val generated = s.generated.toLongArray()
        for (k in generated.indices) b.putLong(at(Section.GENERATED) + 8 * k, generated[k])
        for (node in 0 until counts.nodes) {
            b.putChar(at(Section.NODE_CHARS) + 2 * node, s.nodeChars[node])
            b.putInt(at(Section.FIRST_CHILD) + 4 * node, s.firstChildren[node])
            b.putInt(at(Section.NEXT_SIBLING) + 4 * node, s.nextSiblings[node])
            b.putInt(at(Section.WORD_AT) + 4 * node, s.wordsAt[node])
        }
        for (k in s.tops.indices) b.putInt(at(Section.TOP) + 4 * k, s.tops[k])
        for (k in index.table.indices) b.putInt(at(Section.INDEX) + 4 * k, index.table[k])
        putStrings(b, at(Section.LEFT_OUT_STARTS), at(Section.LEFT_OUT_CHARS), leftOut)
        b.putInt(CRC_AT, bodyCrc(b, b.capacity()))
        return b.array()
    }

    private fun checkedSize(n: Long): Int {
        require(n <= Int.MAX_VALUE) { "a compiled word list holds at most ${Int.MAX_VALUE} bytes, not $n" }
        return n.toInt()
    }

    private fun putStrings(b: ByteBuffer, startsAt: Int, charsAt: Int, strings: List<String>) {
        var pos = 0
        for ((k, w) in strings.withIndex()) {
            b.putInt(startsAt + 4 * k, pos)
            for (c in w) b.putChar(charsAt + 2 * pos++, c)
        }
        b.putInt(startsAt + 4 * strings.size, pos)
    }

    /** CRC-32 of bytes [HEADER_SIZE] up to [size] of [buffer], read through a copy of its position. */
    private fun bodyCrc(buffer: ByteBuffer, size: Int): Int {
        val crc = CRC32()
        val view = buffer.duplicate()
        bounds(view, HEADER_SIZE, size)
        val chunk = ByteArray(CRC_CHUNK)
        while (view.hasRemaining()) {
            val n = minOf(chunk.size, view.remaining())
            view.get(chunk, 0, n)
            crc.update(chunk, 0, n)
        }
        return crc.value.toInt()
    }

    private const val CRC_CHUNK = 1 shl 16

    /**
     * Sets [buffer]'s limit and position through [Buffer]: ByteBuffer's own overloads of these are
     * newer than the app's oldest Android.
     */
    private fun bounds(buffer: Buffer, from: Int, to: Int) {
        buffer.limit(to)
        buffer.position(from)
    }

    /** Maps [file] read-only. */
    fun map(file: File): ByteBuffer = RandomAccessFile(file, "r").use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length()) }

    /**
     * A compiled file mapped into memory, and whether the CRC of its body was already checked
     * through a stream ([check]) since it was last written. Then [open] need not read the whole map
     * once more: a bad block met through a map stops the app (SIGBUS) where a stream only throws.
     */
    class Mapped(val buffer: ByteBuffer, val bodyChecked: Boolean)

    /** The file size a [HEADER_SIZE]-byte header gives, or -1 when [header] is too short to say. */
    fun fileSize(header: ByteArray): Long =
        if (header.size < FILE_SIZE_AT + Int.SIZE_BYTES) -1L
        else ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(FILE_SIZE_AT).toLong() and 0xFFFFFFFFL

    /**
     * Reads a compiled file whole through [input] and checks what a stream can: the magic, the
     * version, the header size, the length its header gives and the CRC of its body. A bad block of
     * the storage shows here as an [IOException] (where a read through a map would stop the app).
     *
     * @throws LexiconFormatException when it is not a whole, undamaged file of this version.
     */
    fun check(input: InputStream) {
        val header = ByteArray(HEADER_SIZE)
        var got = 0
        while (got < header.size) {
            val n = input.read(header, got, header.size - got)
            if (n < 0) break
            got += n
        }
        val h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        fun expect(ok: Boolean, problem: () -> String) {
            if (!ok) throw LexiconFormatException("compiled word list: ${problem()}")
        }
        expect(got == header.size) { "$got bytes, too short for its header" }
        expect(h.getInt(MAGIC_AT) == MAGIC) { "not a compiled word list (magic 0x${Integer.toHexString(h.getInt(MAGIC_AT))})" }
        expect(h.getInt(VERSION_AT) == VERSION) { "format version ${h.getInt(VERSION_AT)}, this app reads version $VERSION" }
        expect(h.getInt(HEADER_SIZE_AT) == HEADER_SIZE) { "header of ${h.getInt(HEADER_SIZE_AT)} bytes, not $HEADER_SIZE" }
        val crc = CRC32()
        val chunk = ByteArray(CRC_CHUNK)
        var size = HEADER_SIZE.toLong()
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            crc.update(chunk, 0, n)
            size += n
        }
        expect(size == fileSize(header)) { "${fileSize(header)} bytes written, $size read: cut off or grown" }
        expect(crc.value.toInt() == h.getInt(CRC_AT)) { "damaged: CRC 0x${Integer.toHexString(crc.value.toInt())}, not 0x${Integer.toHexString(h.getInt(CRC_AT))}" }
    }

    /**
     * The word list of the compiled file in [buffer] (all of it, from index 0 to its limit), which
     * must have left out [exclude] as the app leaves them out. The buffer is only read, through
     * absolute reads, so the list may be used from several threads at once. [checkBody] false skips
     * the CRC of the body, for a file [check]ed through a stream already ([Mapped.bodyChecked]); every
     * count and section bound is checked in any case.
     *
     * @throws LexiconFormatException when the file is not one this version reads, is damaged, or
     *   left out other words.
     */
    fun open(buffer: ByteBuffer, exclude: Set<String>, checkBody: Boolean = true): Lexicon {
        val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val size = b.limit()
        fun expect(ok: Boolean, problem: () -> String) {
            if (!ok) throw LexiconFormatException("compiled word list: ${problem()}")
        }
        expect(size >= TABLE_AT) { "$size bytes, too short for its header" }
        val magic = b.getInt(MAGIC_AT)
        expect(magic == MAGIC) { "not a compiled word list (magic 0x${Integer.toHexString(magic)})" }
        val version = b.getInt(VERSION_AT)
        expect(version == VERSION) { "format version $version, this app reads version $VERSION" }
        expect(b.getInt(HEADER_SIZE_AT) == HEADER_SIZE && size >= HEADER_SIZE) { "header of ${b.getInt(HEADER_SIZE_AT)} bytes, not $HEADER_SIZE" }
        expect(b.getInt(FILE_SIZE_AT) == size) { "${b.getInt(FILE_SIZE_AT)} bytes written, $size read: cut off or grown" }
        expect(b.getInt(SECTIONS_AT) == Section.entries.size) { "${b.getInt(SECTIONS_AT)} sections, not ${Section.entries.size}" }
        val counts = Counts(
            b.getInt(WORDS_AT), b.getInt(WORD_CHARS_AT), b.getInt(NODES_AT), b.getInt(SLOT_BITS_AT),
            b.getInt(LEFT_OUT_AT), b.getInt(LEFT_OUT_CHARS_AT),
        )
        expect(counts.words in 0..CompactWordIndex.MAX_WORDS && counts.wordChars >= 0 && counts.nodes >= 1 &&
            counts.leftOut >= 0 && counts.leftOutChars >= 0) { "a negative or too large count" }
        expect(counts.slotBits == CompactWordIndex.slotBits(counts.words)) { "${counts.slotBits} slot bits for ${counts.words} words" }
        val idBits = b.getInt(ID_BITS_AT)
        expect(idBits == CompactWordIndex.idBitsFor(counts.words)) { "$idBits id bits for ${counts.words} words" }
        expect(b.getInt(TOP_AT) == Lexicon.TOP_PER_NODE) { "${b.getInt(TOP_AT)} top words per node, not ${Lexicon.TOP_PER_NODE}" }
        val sections = ArrayList<ByteBuffer>()
        var end = HEADER_SIZE.toLong()
        for (section in Section.entries) {
            val offset = b.getInt(TABLE_AT + 8 * section.ordinal)
            val bytes = b.getInt(TABLE_AT + 8 * section.ordinal + 4)
            expect(offset % ALIGN == 0 && offset >= end) { "section $section at $offset, not aligned after the one before" }
            expect(bytes.toLong() == counts.bytes(section)) { "section $section of $bytes bytes, not ${counts.bytes(section)}" }
            expect(offset.toLong() + bytes <= size) { "section $section ends past the end of the file" }
            end = offset.toLong() + bytes
            sections += b.duplicate().also { bounds(it, offset, offset + bytes) }.slice().order(ByteOrder.LITTLE_ENDIAN)
        }
        if (checkBody) {
            val crc = bodyCrc(b, size)
            expect(crc == b.getInt(CRC_AT)) { "damaged: CRC 0x${Integer.toHexString(crc)}, not 0x${Integer.toHexString(b.getInt(CRC_AT))}" }
        }
        expect(b.getInt(EXCLUDED_AT) == excludedHash(exclude)) { "compiled with other misspellings left out than this app's ${exclude.size}" }
        val store = MappedLexiconStore(sections, counts.words, counts.nodes, counts.slotBits, idBits, b.getDouble(FLOOR_AT), counts.leftOut)
        expect(store.stringsEndAt(Section.WORD_STARTS, counts.words, counts.wordChars) &&
            store.stringsEndAt(Section.LEFT_OUT_STARTS, counts.leftOut, counts.leftOutChars)) { "word offsets do not match the letters" }
        return Lexicon(store)
    }

    /** [open] on [file], mapped ([map]). */
    fun open(file: File, exclude: Set<String>): Lexicon = open(map(file), exclude)
}

/**
 * A [LexiconStore] read from a compiled file ([LexiconFile]), each section a little-endian view of
 * the mapped file. Only absolute reads, so no read changes any state and threads share it freely.
 * A word is made into a String when asked for ([word]); the index compares the letters in place.
 */
internal class MappedLexiconStore(
    /** Per [LexiconFile.Section], its bytes. */
    private val sections: List<ByteBuffer>,
    override val size: Int,
    override val nodeCount: Int,
    private val slotBits: Int,
    private val idBits: Int,
    override val floorLogProb: Double,
    leftOutCount: Int,
) : LexiconStore {
    private fun view(section: LexiconFile.Section): ByteBuffer = sections[section.ordinal]

    private val wordStarts: IntBuffer = view(LexiconFile.Section.WORD_STARTS).asIntBuffer()
    private val wordChars: CharBuffer = view(LexiconFile.Section.WORD_CHARS).asCharBuffer()
    private val logProbs: DoubleBuffer = view(LexiconFile.Section.LOG_PROBS).asDoubleBuffer()
    private val generated: LongBuffer = view(LexiconFile.Section.GENERATED).asLongBuffer()
    private val nodeChars: CharBuffer = view(LexiconFile.Section.NODE_CHARS).asCharBuffer()
    private val firstChildren: IntBuffer = view(LexiconFile.Section.FIRST_CHILD).asIntBuffer()
    private val nextSiblings: IntBuffer = view(LexiconFile.Section.NEXT_SIBLING).asIntBuffer()
    private val wordsAt: IntBuffer = view(LexiconFile.Section.WORD_AT).asIntBuffer()
    private val tops: IntBuffer = view(LexiconFile.Section.TOP).asIntBuffer()
    private val table: IntBuffer = view(LexiconFile.Section.INDEX).asIntBuffer()

    override val leftOut: Set<String> = run {
        val starts = view(LexiconFile.Section.LEFT_OUT_STARTS).asIntBuffer()
        val chars = view(LexiconFile.Section.LEFT_OUT_CHARS).asCharBuffer()
        (0 until leftOutCount).mapTo(HashSet()) { k ->
            val start = starts.get(k)
            val end = starts.get(k + 1)
            // Read while the file is opened: a damaged offset is a format error of the file, not an
            // exception of the reader (#667 review), so the copy is checked again and made anew.
            if (!fits(start, end, chars)) throw LexiconFormatException("compiled word list: left-out word $k at $start..$end")
            string(chars, start, end)
        }
    }

    override val hasGenerated: Boolean = (0 until generated.limit()).any { generated.get(it) != 0L }

    override val index: WordIndex = object : WordIndex {
        override fun idOf(word: String): Int =
            CompactWordIndex.probe(word, slotBits, idBits, { table.get(it) }, { id -> wordIs(id, word) })
    }

    /** Whether the offsets of [section] (a list of [count] strings) start at 0 and end at [chars]. */
    fun stringsEndAt(section: LexiconFile.Section, count: Int, chars: Int): Boolean {
        val starts = view(section).asIntBuffer()
        return starts.get(0) == 0 && starts.get(count) == chars
    }

    private fun string(chars: CharBuffer, start: Int, end: Int): String = String(CharArray(end - start) { chars.get(start + it) })

    /** Whether [start] to [end] is a run of [chars]: what a damaged offset is not. */
    private fun fits(start: Int, end: Int, chars: CharBuffer): Boolean = start in 0..end && end <= chars.limit()

    /**
     * Whether the word [id] (from the index table) is [word]. An id or offsets the file could not
     * hold read as another word, so a damaged copy cannot throw while the user types (#667 review).
     */
    private fun wordIs(id: Int, word: String): Boolean {
        if (id !in 0 until size) return false
        val start = wordStarts.get(id)
        val end = wordStarts.get(id + 1)
        if (end - start != word.length || !fits(start, end, wordChars)) return false
        for (i in word.indices) if (wordChars.get(start + i) != word[i]) return false
        return true
    }

    /**
     * The word [id] (0 until [size]). Damaged offsets read as an empty word rather than throwing
     * while the user types (#667 review); the copy is read whole again after each update.
     */
    override fun word(id: Int): String {
        val start = wordStarts.get(id)
        val end = wordStarts.get(id + 1)
        return if (fits(start, end, wordChars)) string(wordChars, start, end) else ""
    }

    override fun words(): List<String> = object : AbstractList<String>() {
        override val size: Int get() = this@MappedLexiconStore.size
        override fun get(index: Int): String {
            if (index !in 0 until size) throw IndexOutOfBoundsException("word $index of $size")
            return word(index)
        }
    }

    override fun logProb(id: Int): Double = logProbs.get(id)
    override fun isGenerated(id: Int): Boolean = (generated.get(id ushr 6) ushr (id and 63)) and 1L != 0L
    override fun nodeChar(node: Int): Char = nodeChars.get(node)
    override fun firstChild(node: Int): Int = later(node, firstChildren.get(node))
    override fun nextSibling(node: Int): Int = later(node, nextSiblings.get(node))

    /**
     * [next] when it comes after [node] in the file, else -1 (none). The trie is written so that a
     * child and the next sibling always come after their node (Lexicon's TrieBuilder), so every walk
     * moves forward: a damaged link ends the walk instead of looping or reading past the nodes.
     */
    private fun later(node: Int, next: Int): Int = if (next > node && next < nodeCount) next else -1
    override fun wordAt(node: Int): Int = wordId(wordsAt.get(node))
    override fun top(node: Int, k: Int): Int = wordId(tops.get(node * Lexicon.TOP_PER_NODE + k))

    /**
     * [id] when it is a word of this list, else -1 (none), as [later] does for the links: a damaged
     * copy then loses a word instead of throwing while the user types.
     */
    private fun wordId(id: Int): Int = if (id in 0 until size) id else -1
}
