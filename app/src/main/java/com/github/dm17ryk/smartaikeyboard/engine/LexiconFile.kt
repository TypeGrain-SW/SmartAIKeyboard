package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader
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
 * word index and the words left out, its letter model (stage 3), and its word pairs with their endings (stage 2), in one file
 * that is mapped into memory, so none of it takes Java heap. The text dictionary
 * (assets/dict/<lang>.txt) and pair list (<lang>.bigrams.txt) stay the source: the Gradle task
 * buildLexicons runs [Lexicon.load] on the one, with the language's misspellings left out as the
 * app leaves them out, and [BigramModel.load] on the other, and writes the result with [write]. The
 * app maps the file ([open]) and reads the very words, ids, trie, pair counts and endings that the
 * text would have given ([BigramModel.compiled], [CharModel.compiled]).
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
 * | 68 | flags: bit 0, the file has word pairs |
 * | 72 | contexts of the word pairs: the word count and one more (the sentence start), or 0 |
 * | 76 | endings ([Endings.followerKey]) |
 * | 80 | UTF-16 code units of the endings |
 * | 84 | context classes ([Endings.contextKey]) |
 * | 88 | different letters of the letter model ([CharModel.alphabetSize]) |
 * | 92 | per [Table], the slots of its map (a power of two, or 0) |
 * | 152 | per [Table], the longest probe of its map ([LongIntMap.longestProbe]: 0 to its slots) |
 * | 212 | the section table: per [Section], its offset and its size in bytes |
 *
 * Every section starts at a multiple of [ALIGN] bytes, in [Section] order, after the header. Ids are
 * frequency ranks (0 = most frequent); a node or word id of -1 means none; the sentence start is
 * context id = the word count. The reader checks the magic, the version, every count and section
 * bound, the CRC, and that the file left out the same words as the app ([excludedHash]); any
 * mismatch is a [LexiconFormatException].
 *
 * The word pairs and their endings are the tables [BigramModel.load] and [Endings.build] make from
 * the text, copied as they are: each [LongIntMap] slot by slot ([MappedLongIntMap]: keys, values
 * and a bit per slot for whether it holds an entry), each array whole. A pair is looked up as the
 * map looks it up and the pairs are walked in the map's order, so every count, total and frequent
 * pair (BigramModel.frequentPairs, which the corrector's glued pairs are made from) is the text's,
 * ties and their order included. The maps of the letter model ([CharModel.of] the words) are copied the
 * same way. Each language's file stands alone: its own version, counts,
 * sizes and checks, nothing shared with another language's.
 */
object LexiconFile {
    /** "TGLX" read as a little-endian int. */
    const val MAGIC = 0x584C4754

    /**
     * The format version this code writes and reads. A change to the layout or to [CompactWordIndex]'s rules needs
     * a new one, and so does one to what the same text is read as ([Lexicon.load], [BigramModel.load], [Endings], [CharModel.of]):
     * the files compiled on the phone from the packs' text (#993) are made again only then.
     */
    const val VERSION = 3

    /** The file extension of a compiled word list: assets/dict/<lang>.lex. */
    const val EXTENSION = "lex"

    /** Sections start at multiples of this many bytes. */
    const val ALIGN = 8

    /** The maps of the word pairs and of the letter model ([MappedLongIntMap]); each has its slot count in the header. */
    internal enum class Table {
        /** Pair counts by (context, second word): BigramModel's map. */
        PAIRS,
        /** Pair counts by (context class, ending of the second word): [Endings.HeapEndings.byClass]. */
        BY_CLASS,
        /** Pair counts by (context word, ending of the second word): [Endings.HeapEndings.byWord]. */
        BY_WORD,

        // The letter model, by the length of the n-gram: how often each n-gram was counted, how often its history (the
        // letters before its last) was, and how many different letters came after that history.
        LETTERS_1_NGRAMS,
        LETTERS_1_HISTORY,
        LETTERS_1_TYPES,
        LETTERS_2_NGRAMS,
        LETTERS_2_HISTORY,
        LETTERS_2_TYPES,
        LETTERS_3_NGRAMS,
        LETTERS_3_HISTORY,
        LETTERS_3_TYPES,
        LETTERS_4_NGRAMS,
        LETTERS_4_HISTORY,
        LETTERS_4_TYPES,
    }

    /** The maps of the letter model, in the order of [CharModel.tables]. */
    internal val LETTER_TABLES: List<Table> = Table.entries.filter { it >= Table.LETTERS_1_NGRAMS }

    /** The parts of a [Table]'s map: each a section of its own. */
    internal enum class Part {
        /** long per slot: its key. */
        KEYS,
        /** int per slot: its value. */
        COUNTS,
        /** bit per slot (64 to a long, slot % 64 the bit): whether it holds an entry. */
        USED,
    }

    /** The sections, in file order. */
    internal enum class Section(val table: Table? = null, val part: Part? = null) {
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
        LETTERS_1_NGRAMS_KEYS(Table.LETTERS_1_NGRAMS, Part.KEYS),
        LETTERS_1_NGRAMS_COUNTS(Table.LETTERS_1_NGRAMS, Part.COUNTS),
        LETTERS_1_NGRAMS_USED(Table.LETTERS_1_NGRAMS, Part.USED),
        LETTERS_1_HISTORY_KEYS(Table.LETTERS_1_HISTORY, Part.KEYS),
        LETTERS_1_HISTORY_COUNTS(Table.LETTERS_1_HISTORY, Part.COUNTS),
        LETTERS_1_HISTORY_USED(Table.LETTERS_1_HISTORY, Part.USED),
        LETTERS_1_TYPES_KEYS(Table.LETTERS_1_TYPES, Part.KEYS),
        LETTERS_1_TYPES_COUNTS(Table.LETTERS_1_TYPES, Part.COUNTS),
        LETTERS_1_TYPES_USED(Table.LETTERS_1_TYPES, Part.USED),
        LETTERS_2_NGRAMS_KEYS(Table.LETTERS_2_NGRAMS, Part.KEYS),
        LETTERS_2_NGRAMS_COUNTS(Table.LETTERS_2_NGRAMS, Part.COUNTS),
        LETTERS_2_NGRAMS_USED(Table.LETTERS_2_NGRAMS, Part.USED),
        LETTERS_2_HISTORY_KEYS(Table.LETTERS_2_HISTORY, Part.KEYS),
        LETTERS_2_HISTORY_COUNTS(Table.LETTERS_2_HISTORY, Part.COUNTS),
        LETTERS_2_HISTORY_USED(Table.LETTERS_2_HISTORY, Part.USED),
        LETTERS_2_TYPES_KEYS(Table.LETTERS_2_TYPES, Part.KEYS),
        LETTERS_2_TYPES_COUNTS(Table.LETTERS_2_TYPES, Part.COUNTS),
        LETTERS_2_TYPES_USED(Table.LETTERS_2_TYPES, Part.USED),
        LETTERS_3_NGRAMS_KEYS(Table.LETTERS_3_NGRAMS, Part.KEYS),
        LETTERS_3_NGRAMS_COUNTS(Table.LETTERS_3_NGRAMS, Part.COUNTS),
        LETTERS_3_NGRAMS_USED(Table.LETTERS_3_NGRAMS, Part.USED),
        LETTERS_3_HISTORY_KEYS(Table.LETTERS_3_HISTORY, Part.KEYS),
        LETTERS_3_HISTORY_COUNTS(Table.LETTERS_3_HISTORY, Part.COUNTS),
        LETTERS_3_HISTORY_USED(Table.LETTERS_3_HISTORY, Part.USED),
        LETTERS_3_TYPES_KEYS(Table.LETTERS_3_TYPES, Part.KEYS),
        LETTERS_3_TYPES_COUNTS(Table.LETTERS_3_TYPES, Part.COUNTS),
        LETTERS_3_TYPES_USED(Table.LETTERS_3_TYPES, Part.USED),
        LETTERS_4_NGRAMS_KEYS(Table.LETTERS_4_NGRAMS, Part.KEYS),
        LETTERS_4_NGRAMS_COUNTS(Table.LETTERS_4_NGRAMS, Part.COUNTS),
        LETTERS_4_NGRAMS_USED(Table.LETTERS_4_NGRAMS, Part.USED),
        LETTERS_4_HISTORY_KEYS(Table.LETTERS_4_HISTORY, Part.KEYS),
        LETTERS_4_HISTORY_COUNTS(Table.LETTERS_4_HISTORY, Part.COUNTS),
        LETTERS_4_HISTORY_USED(Table.LETTERS_4_HISTORY, Part.USED),
        LETTERS_4_TYPES_KEYS(Table.LETTERS_4_TYPES, Part.KEYS),
        LETTERS_4_TYPES_COUNTS(Table.LETTERS_4_TYPES, Part.COUNTS),
        LETTERS_4_TYPES_USED(Table.LETTERS_4_TYPES, Part.USED),
        /** int per context: all the pairs counted after it. */
        PAIR_TOTALS,
        /** int per context: how many different words came after it. */
        PAIR_TYPES,
        PAIR_KEYS(Table.PAIRS, Part.KEYS),
        PAIR_COUNTS(Table.PAIRS, Part.COUNTS),
        PAIR_USED(Table.PAIRS, Part.USED),
        /** int per word: its ending id. */
        ENDING_OF_WORD,
        /** int per ending, and one more: where its letters start in [ENDING_KEY_CHARS]; by ending id. */
        ENDING_KEY_STARTS,
        ENDING_KEY_CHARS,
        /** double per ending: its share of the second words of all pairs. */
        ENDING_SHARES,
        /** int per context: its class id. */
        CLASS_OF_CONTEXT,
        /** int per class: the pairs counted after its contexts. */
        CLASS_TOTALS,
        BY_CLASS_KEYS(Table.BY_CLASS, Part.KEYS),
        BY_CLASS_COUNTS(Table.BY_CLASS, Part.COUNTS),
        BY_CLASS_USED(Table.BY_CLASS, Part.USED),
        /** int per context: its pairs when it has enough to judge it by its own, else 0. */
        WORD_TOTALS,
        BY_WORD_KEYS(Table.BY_WORD, Part.KEYS),
        BY_WORD_COUNTS(Table.BY_WORD, Part.COUNTS),
        BY_WORD_USED(Table.BY_WORD, Part.USED),
    }

    /** The section of [part] of [table]. */
    internal fun sectionOf(table: Table, part: Part): Section = Section.entries.first { it.table == table && it.part == part }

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
    private const val FLAGS_AT = 68
    private const val CONTEXTS_AT = 72
    private const val ENDINGS_AT = 76
    private const val ENDING_CHARS_AT = 80
    private const val CLASSES_AT = 84
    private const val ALPHABET_AT = 88
    private const val CAPACITIES_AT = 92
    private const val PROBES_AT = 152 // after an int for each of the 15 tables

    /** Where the section table starts: per [Section], its offset and its size in bytes. */
    internal const val TABLE_AT = 212

    /** The most slots a map of the file may have. */
    private const val MAX_CAPACITY = 1 shl 28

    /** [FLAGS_AT]: the file has word pairs. */
    private const val HAS_PAIRS = 1

    /** The header, the section table included. */
    val HEADER_SIZE: Int = TABLE_AT + Section.entries.size * 2 * Int.SIZE_BYTES

    /** CRC-32 of [exclude] (the words left out), sorted, each in UTF-8 and ended by '\n'. */
    fun excludedHash(exclude: Set<String>): Int {
        val crc = CRC32()
        // One text, not a piece per word: a table can hold a thousand words (#1052), and this runs at every start.
        crc.update(buildString { for (w in exclude.sorted()) append(w).append('\n') }.toByteArray(Charsets.UTF_8))
        return crc.value.toInt()
    }

    /** The counts of the word pairs' sections ([Section.PAIR_TOTALS] on), all 0 in a file without pairs; and of every map. */
    internal class PairCounts(
        val hasPairs: Boolean, val contexts: Int, val endings: Int, val endingChars: Int, val classes: Int,
        /** Slots of the map of each [Table]. */
        val capacities: List<Int>,
        /** The longest probe of the map of each [Table] ([LongIntMap.longestProbe]). */
        val probes: List<Int>,
    ) {
        fun capacity(table: Table): Int = capacities[table.ordinal]
        fun probe(table: Table): Int = probes[table.ordinal]

        /** These, which have the maps of the pairs only, with those of the letter model after them. */
        fun with(letters: Letters) =
            PairCounts(hasPairs, contexts, endings, endingChars, classes, capacities + letters.capacities, probes + letters.probes)

        companion object {
            private val NO_MAPS = Table.entries.filter { it < Table.LETTERS_1_NGRAMS }.map { 0 }
            val NONE = PairCounts(false, 0, 0, 0, 0, NO_MAPS, NO_MAPS)
        }
    }

    /** The sizes of the letter model: its letters, and the slots and longest probe of each of [LETTER_TABLES]. */
    internal class Letters(val alphabet: Int, val capacities: List<Int>, val probes: List<Int>)

    /** The pairs of [model] read from their text, with their endings: what [write] copies. */
    private class HeapPairTables(model: BigramModel, lexicon: Lexicon) {
        val pairs: BigramModel.HeapPairs = model.pairs as? BigramModel.HeapPairs
            ?: throw IllegalArgumentException("only word pairs read from their text are compiled")
        val endings = model.endings as Endings.HeapEndings

        /** Ending letters by ending id. */
        val endingKeys: List<String> =
            arrayOfNulls<String>(endings.shares.size).also { keys -> for ((key, id) in endings.endingIds) keys[id] = key }.map { it!! }

        init {
            require(model.isOver(lexicon)) { "the word pairs are of another word list" }
            require(pairs.totals.size == lexicon.size + 1 && endings.classOfContext.size == lexicon.size + 1)
        }

        fun maps(): List<LongIntMap> = listOf(pairs.map, endings.byClass, endings.byWord)

        fun counts(): PairCounts = PairCounts(
            true, pairs.totals.size, endingKeys.size, checkedSize(endingKeys.sumOf { it.length.toLong() }),
            endings.classTotals.size, maps().map { it.capacity }, maps().map { it.longestProbe() },
        )
    }

    /** The counts a file's sizes follow from. */
    private class Counts(
        val words: Int, val wordChars: Int, val nodes: Int, val slotBits: Int,
        val leftOut: Int, val leftOutChars: Int, val alphabet: Int, val pairs: PairCounts,
    ) {
        /** The size in bytes of each [Section]; a Long, so that a damaged count cannot overflow. */
        fun bytes(section: Section): Long {
            val table = section.table
            if (table != null) {
                val slots = pairs.capacity(table).toLong()
                return when (section.part!!) {
                    Part.KEYS -> 8L * slots
                    Part.COUNTS -> 4L * slots
                    Part.USED -> 8L * ((slots + 63) / 64)
                }
            }
            return when (section) {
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
                Section.PAIR_TOTALS, Section.PAIR_TYPES, Section.CLASS_OF_CONTEXT, Section.WORD_TOTALS -> 4L * pairs.contexts
                // Every word but the sentence start.
                Section.ENDING_OF_WORD -> 4L * maxOf(0, pairs.contexts - 1)
                Section.ENDING_KEY_STARTS -> 4L * (pairs.endings + 1L)
                Section.ENDING_KEY_CHARS -> 2L * pairs.endingChars
                Section.ENDING_SHARES -> 8L * pairs.endings
                Section.CLASS_TOTALS -> 4L * pairs.classes
                else -> throw IllegalStateException("section $section belongs to a table")
            }
        }
    }

    private fun align(n: Long): Long = (n + ALIGN - 1) / ALIGN * ALIGN

    /** The words and trie of a file and their letter model: what goes into the sections before [Section.PAIR_TOTALS]. */
    private abstract class WordPart(
        val words: Int, val wordChars: Int, val nodes: Int, val leftOut: Int, val leftOutChars: Int, val floor: Double,
        val letters: Letters,
    ) {
        abstract fun write(section: Section, out: Body)
    }

    /** A word list built from its text ([Lexicon.load]); [maps]: its letter model. */
    private class HeapWords(
        private val s: HeapLexiconStore, model: CharModel,
        private val left: List<String> = s.leftOut.sorted(), private val maps: List<LongIntMap> = model.tables().map { it as LongIntMap },
    ) : WordPart(
        s.size, checkedSize(s.wordArray.sumOf { it.length.toLong() }), s.nodeCount,
        left.size, checkedSize(left.sumOf { it.length.toLong() }), s.floorLogProb,
        Letters(model.alphabetSize, maps.map { it.capacity }, maps.map { it.longestProbe() }),
    ) {
        override fun write(section: Section, out: Body) = when (section) {
            Section.WORD_STARTS -> out.starts(s.wordArray.asList())
            Section.WORD_CHARS -> out.chars(s.wordArray.asList())
            Section.LOG_PROBS -> s.logProbs.forEach(out::double)
            Section.GENERATED -> {
                val generated = s.generated.toLongArray() // up to its last bit set only
                for (k in 0 until (words + 63) / 64) out.long(if (k < generated.size) generated[k] else 0L)
            }
            Section.NODE_CHARS -> s.nodeChars.forEach(out::char)
            Section.FIRST_CHILD -> out.ints(s.firstChildren)
            Section.NEXT_SIBLING -> out.ints(s.nextSiblings)
            Section.WORD_AT -> out.ints(s.wordsAt)
            Section.TOP -> out.ints(s.tops)
            Section.INDEX -> out.ints(s.index.table)
            Section.LEFT_OUT_STARTS -> out.starts(left)
            Section.LEFT_OUT_CHARS -> out.chars(left)
            else -> MappedLongIntMap.write(maps[LETTER_TABLES.indexOf(section.table!!)], section.part!!, out::long, out::int)
        }
    }

    /** A word list of another compiled file, taken over byte by byte. */
    private class CompiledWords(private val s: MappedLexiconStore) : WordPart(
        s.size, s.bytes(Section.WORD_CHARS).limit() / 2, s.nodeCount,
        s.leftOut.size, s.bytes(Section.LEFT_OUT_CHARS).limit() / 2, s.floorLogProb, s.letters,
    ) {
        override fun write(section: Section, out: Body) = out.bytes(s.bytes(section))
    }

    /** Takes the bytes after the header one after the other, a chunk at a time, and their CRC. */
    private class Body(private val sink: (chunk: ByteArray, size: Int) -> Unit) {
        private val chunk = ByteArray(CRC_CHUNK)
        private val b = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN)
        private val crc = CRC32()
        private var passed = HEADER_SIZE.toLong()

        private fun room(bytes: Int): ByteBuffer {
            if (b.remaining() < bytes) flush()
            return b
        }

        private fun flush() {
            crc.update(chunk, 0, b.position())
            sink(chunk, b.position())
            passed += b.position()
            bounds(b, 0, chunk.size)
        }

        fun char(v: Char) { room(2).putChar(v) }
        fun int(v: Int) { room(4).putInt(v) }
        fun long(v: Long) { room(8).putLong(v) }
        fun double(v: Double) { room(8).putDouble(v) }
        fun ints(values: IntArray) = values.forEach(::int)

        /** Where each of [strings] starts, and where the last one ends. */
        fun starts(strings: List<String>) {
            var pos = 0
            for (w in strings) { int(pos); pos += w.length }
            int(pos)
        }

        fun chars(strings: List<String>) { for (w in strings) for (c in w) char(c) }

        fun bytes(from: ByteBuffer) {
            val view = from.duplicate()
            bounds(view, 0, view.limit())
            while (view.hasRemaining()) {
                val n = minOf(room(1).remaining(), view.remaining())
                view.get(chunk, b.position(), n)
                bounds(b, b.position() + n, chunk.size)
            }
        }

        /** Zeros up to [offset] of the file. */
        fun padTo(offset: Long) { while (passed + b.position() < offset) room(1).put(0) }

        /** The CRC of everything, all of it given to [sink]. */
        fun finish(): Int {
            flush()
            return crc.value.toInt()
        }
    }

    /** A compiled file about to be written: its [size] is known before a byte of it is. */
    private class Plan(lexicon: Lexicon, private val exclude: Set<String>, pairs: BigramModel?) {
        private val words: WordPart = when (val s = lexicon.store) {
            is HeapLexiconStore -> HeapWords(s, CharModel.of(lexicon))
            is MappedLexiconStore -> CompiledWords(s)
            else -> throw IllegalArgumentException("not a word list that can be compiled")
        }
        private val tables = pairs?.let { HeapPairTables(it, lexicon) }
        private val counts = Counts(
            words.words, words.wordChars, words.nodes, CompactWordIndex.slotBits(words.words),
            words.leftOut, words.leftOutChars, words.letters.alphabet, (tables?.counts() ?: PairCounts.NONE).with(words.letters),
        )
        private val offsets = LongArray(Section.entries.size)
        val size: Int

        init {
            var end = HEADER_SIZE.toLong()
            for (section in Section.entries) {
                offsets[section.ordinal] = align(end)
                end = offsets[section.ordinal] + counts.bytes(section)
            }
            size = checkedSize(end)
        }

        /** Gives every byte after the header to [sink], in order; the header that goes before them. */
        fun write(sink: (chunk: ByteArray, size: Int) -> Unit): ByteArray {
            val body = Body(sink)
            for (section in Section.entries) {
                body.padTo(offsets[section.ordinal])
                // Without pairs every count is 0 and every pair section empty but the ending offsets' single 0.
                when {
                    section < Section.PAIR_TOTALS -> words.write(section, body)
                    tables != null -> writePairs(section, tables, body)
                }
            }
            body.padTo(size.toLong())
            return header(body.finish())
        }

        private fun header(crc: Int): ByteArray {
            val b = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            b.putInt(MAGIC_AT, MAGIC)
            b.putInt(VERSION_AT, VERSION)
            b.putInt(HEADER_SIZE_AT, HEADER_SIZE)
            b.putInt(FILE_SIZE_AT, size)
            b.putInt(CRC_AT, crc)
            b.putInt(WORDS_AT, counts.words)
            b.putInt(WORD_CHARS_AT, counts.wordChars)
            b.putInt(NODES_AT, counts.nodes)
            b.putInt(SLOT_BITS_AT, counts.slotBits)
            b.putInt(ID_BITS_AT, CompactWordIndex.idBitsFor(counts.words))
            b.putInt(TOP_AT, Lexicon.TOP_PER_NODE)
            b.putInt(LEFT_OUT_AT, counts.leftOut)
            b.putInt(LEFT_OUT_CHARS_AT, counts.leftOutChars)
            b.putInt(EXCLUDED_AT, excludedHash(exclude))
            b.putDouble(FLOOR_AT, words.floor)
            b.putInt(SECTIONS_AT, Section.entries.size)
            b.putInt(ALPHABET_AT, counts.alphabet)
            putPairCounts(b, counts.pairs)
            for (section in Section.entries) {
                b.putInt(TABLE_AT + 8 * section.ordinal, offsets[section.ordinal].toInt())
                b.putInt(TABLE_AT + 8 * section.ordinal + 4, counts.bytes(section).toInt())
            }
            return b.array()
        }
    }

    /**
     * The compiled file of [lexicon], a word list built from its text ([Lexicon.load]) with
     * [exclude] left out, or one of a compiled file without pairs, and of [pairs], its word pairs read
     * from their text ([BigramModel.load]) when the language has them: the bytes to write as
     * assets/dict/<lang>.lex.
     */
    fun write(lexicon: Lexicon, exclude: Set<String>, pairs: BigramModel? = null): ByteArray {
        val plan = Plan(lexicon, exclude, pairs)
        val bytes = ByteArray(plan.size)
        var at = HEADER_SIZE
        plan.write { chunk, n ->
            chunk.copyInto(bytes, at, 0, n)
            at += n
        }.copyInto(bytes)
        return bytes
    }

    /**
     * [write] into [file], a chunk at a time, so that it takes no memory of the file's size. [begin] is
     * told the size before a byte is written, and may throw when there is no room for it. The header goes
     * in last, once the rest is on the disk: a file cut off is not one [open] or [check] takes. [access] opens
     * the file; the tests give one that fails half way.
     */
    fun write(
        file: File, lexicon: Lexicon, exclude: Set<String>, pairs: BigramModel? = null, begin: (bytes: Long) -> Unit = {},
        access: (File) -> RandomAccessFile = { RandomAccessFile(it, "rw") },
    ) {
        val plan = Plan(lexicon, exclude, pairs)
        begin(plan.size.toLong())
        access(file).use { out ->
            out.setLength(0)
            out.seek(HEADER_SIZE.toLong())
            val header = plan.write { chunk, n -> out.write(chunk, 0, n) }
            out.fd.sync()
            out.seek(0)
            out.write(header)
            out.fd.sync()
        }
    }

    /**
     * Compiles a word list on the phone (#993) from the text of its [words] and of its word [pairs] (null
     * without any) into [target], the same bytes as [write] gives. In two steps, as the words and the pairs
     * on the heap together, with the file, take twice the memory: the words go into [part] first, and
     * the pairs are read over that file, mapped. [begin] is told the size of each file before it is written.
     * The caller deletes [part]. [casing]: that of the list's language.
     */
    fun compile(
        words: () -> BufferedReader, pairs: (() -> BufferedReader)?, exclude: Set<String>,
        part: File, target: File, casing: Casing = Casing.PLAIN, begin: (bytes: Long) -> Unit = {},
    ) {
        // The list on the heap is let go when this call ends.
        write(if (pairs == null) target else part, words().use { Lexicon.load(it, exclude, casing) }, exclude, begin = begin)
        if (pairs == null) return
        val lexicon = open(map(part), exclude, checkBody = false)
        write(target, lexicon, exclude, pairs().use { BigramModel.load(it, lexicon) }, begin)
    }
    private fun putPairCounts(b: ByteBuffer, p: PairCounts) {
        b.putInt(FLAGS_AT, if (p.hasPairs) HAS_PAIRS else 0)
        b.putInt(CONTEXTS_AT, p.contexts)
        b.putInt(ENDINGS_AT, p.endings)
        b.putInt(ENDING_CHARS_AT, p.endingChars)
        b.putInt(CLASSES_AT, p.classes)
        for (table in Table.entries) b.putInt(CAPACITIES_AT + 4 * table.ordinal, p.capacity(table))
        for (table in Table.entries) b.putInt(PROBES_AT + 4 * table.ordinal, p.probe(table))
    }

    private fun readPairCounts(b: ByteBuffer): PairCounts = PairCounts(
        b.getInt(FLAGS_AT) and HAS_PAIRS != 0, b.getInt(CONTEXTS_AT),
        b.getInt(ENDINGS_AT), b.getInt(ENDING_CHARS_AT), b.getInt(CLASSES_AT),
        Table.entries.map { b.getInt(CAPACITIES_AT + 4 * it.ordinal) },
        Table.entries.map { b.getInt(PROBES_AT + 4 * it.ordinal) },
    )

    /** Writes the word pairs and endings of [t] that belong into [section], each map slot by slot. */
    private fun writePairs(section: Section, t: HeapPairTables, out: Body) {
        val table = section.table
        if (table != null) return MappedLongIntMap.write(t.maps()[table.ordinal], section.part!!, out::long, out::int)
        when (section) {
            Section.PAIR_TOTALS -> out.ints(t.pairs.totals)
            Section.PAIR_TYPES -> out.ints(t.pairs.typeCounts)
            Section.ENDING_OF_WORD -> out.ints(t.endings.endingOfWord)
            Section.ENDING_KEY_STARTS -> out.starts(t.endingKeys)
            Section.ENDING_KEY_CHARS -> out.chars(t.endingKeys)
            Section.ENDING_SHARES -> t.endings.shares.forEach(out::double)
            Section.CLASS_OF_CONTEXT -> out.ints(t.endings.classOfContext)
            Section.CLASS_TOTALS -> out.ints(t.endings.classTotals)
            Section.WORD_TOTALS -> out.ints(t.endings.wordTotals)
            else -> throw IllegalStateException("section $section is no part of the pairs")
        }
    }
    private fun checkedSize(n: Long): Int {
        require(n <= Int.MAX_VALUE) { "a compiled word list holds at most ${Int.MAX_VALUE} bytes, not $n" }
        return n.toInt()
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

    /** The largest file [read] takes into one array: 1 GB, far above any word list. */
    private const val MAX_READ_SIZE = 1L shl 30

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
     * Reads the compiled file in [input] whole into a buffer on the heap, for [open] (#698): what the
     * app does when it cannot map a copy of the file. The array is the length the header gives, so a
     * file of N bytes takes N bytes of heap, with no larger buffer on the way. Nothing is allocated
     * before the header is checked (its magic, version and size), and the length it gives may not
     * be more than the file's own [length], where the caller knows it (the asset's length in the
     * APK): a damaged header asks for no array larger than the file. [open] then checks the rest,
     * the CRC of the body too.
     *
     * @param length the file's length, or -1 when it is not known; only a cap.
     * @throws LexiconFormatException when the header is not one of this version, gives no length
     *   this app could hold or more than [length], or the file ends before it or goes on after it.
     */
    fun read(input: InputStream, length: Long = -1L): ByteBuffer {
        val header = ByteArray(HEADER_SIZE)
        val got = readFully(input, header, 0)
        checkHeader(header, got)
        val size = fileSize(header)
        // The asset's length only caps the array: a length that is off cannot refuse a good file, and
        // the end of the stream and the CRC catch the rest.
        if (size < HEADER_SIZE || size > MAX_READ_SIZE || (length >= 0 && size > length)) {
            val known = if (length >= 0) " in a file of $length bytes" else ""
            throw LexiconFormatException("compiled word list: a header that gives a file of $size bytes$known")
        }
        val bytes = ByteArray(size.toInt())
        header.copyInto(bytes)
        val read = HEADER_SIZE + readFully(input, bytes, HEADER_SIZE)
        if (read < size || input.read() >= 0) {
            throw LexiconFormatException("compiled word list: $size bytes written, ${if (read < size) "$read" else "more"} read: cut off or grown")
        }
        return ByteBuffer.wrap(bytes)
    }

    /**
     * Checks a [header] of which [got] bytes were read: whole, with the magic, the version and the
     * header size of this format.
     *
     * @throws LexiconFormatException when it is not.
     */
    private fun checkHeader(header: ByteArray, got: Int) {
        fun expect(ok: Boolean, problem: () -> String) {
            if (!ok) throw LexiconFormatException("compiled word list: ${problem()}")
        }
        expect(got == HEADER_SIZE) { "$got bytes, too short for its header" }
        val h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        expect(h.getInt(MAGIC_AT) == MAGIC) { "not a compiled word list (magic 0x${Integer.toHexString(h.getInt(MAGIC_AT))})" }
        expect(h.getInt(VERSION_AT) == VERSION) { "format version ${h.getInt(VERSION_AT)}, this app reads version $VERSION" }
        expect(h.getInt(HEADER_SIZE_AT) == HEADER_SIZE) { "header of ${h.getInt(HEADER_SIZE_AT)} bytes, not $HEADER_SIZE" }
    }

    /** Reads [input] into [into] from [from] until it is full or [input] ends: the number of bytes read. */
    private fun readFully(input: InputStream, into: ByteArray, from: Int): Int {
        var at = from
        while (at < into.size) {
            val n = input.read(into, at, into.size - at)
            if (n < 0) break
            at += n
        }
        return at - from
    }

    /**
     * Reads a compiled file whole through [input] and checks what a stream can: the magic, the
     * version, the header size and its last entry, the length its header gives and the CRC of its body. A bad block of
     * the storage shows here as an [IOException] (where a read through a map would stop the app).
     *
     * With [exclude], it must have left out these words too, as [open] asks.
     *
     * @throws LexiconFormatException when it is not a whole, undamaged file of this version.
     */
    fun check(input: InputStream, exclude: Set<String>? = null) {
        val header = ByteArray(HEADER_SIZE)
        val got = readFully(input, header, 0)
        checkHeader(header, got)
        val h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        fun expect(ok: Boolean, problem: () -> String) {
            if (!ok) throw LexiconFormatException("compiled word list: ${problem()}")
        }
        expect(exclude == null || h.getInt(EXCLUDED_AT) == excludedHash(exclude)) { "compiled with other misspellings left out" }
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
        // The CRC is of the body only. The table's last entry is the end of the header: one written half way lacks it.
        val last = TABLE_AT + 8 * Section.entries.lastIndex
        expect(h.getInt(last).toLong() + h.getInt(last + 4) == size) { "the header is not whole" }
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
            b.getInt(LEFT_OUT_AT), b.getInt(LEFT_OUT_CHARS_AT), b.getInt(ALPHABET_AT), readPairCounts(b),
        )
        expect(counts.words in 0..CompactWordIndex.MAX_WORDS && counts.wordChars >= 0 && counts.nodes >= 1 &&
            counts.leftOut >= 0 && counts.leftOutChars >= 0 && counts.alphabet >= 0) { "a negative or too large count" }
        val p = counts.pairs
        expect(p.endings >= 0 && p.endingChars >= 0 && p.classes >= 0 &&
            p.contexts == (if (p.hasPairs) counts.words + 1 else 0) &&
            p.capacities.all { it in 0..MAX_CAPACITY && it and (it - 1) == 0 } &&
            Table.entries.all { p.probe(it) in 0..p.capacity(it) }) {
            "a negative or impossible count of the word pairs or letters"
        }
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
        val store = MappedLexiconStore(sections, counts.words, counts.nodes, counts.slotBits, idBits, b.getDouble(FLOOR_AT), counts.leftOut, counts.alphabet, p)
        expect(store.stringsEndAt(Section.WORD_STARTS, counts.words, counts.wordChars) &&
            store.stringsEndAt(Section.LEFT_OUT_STARTS, counts.leftOut, counts.leftOutChars)) { "word offsets do not match the letters" }
        expect(store.stringsEndAt(Section.ENDING_KEY_STARTS, p.endings, p.endingChars)) { "ending offsets do not match the letters" }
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
    /** [CharModel.alphabetSize] of the letter model. */
    private val alphabet: Int,
    /** The counts of the word pairs' sections and of every map. */
    private val pairCounts: LexiconFile.PairCounts,
) : LexiconStore {
    /**
     * Whether the file was read into the Java heap ([LexiconFile.read], #698) rather than mapped: a
     * mapped file is a direct buffer, an array read in is not.
     */
    val onHeap: Boolean get() = sections.firstOrNull()?.isDirect == false

    private fun view(section: LexiconFile.Section): ByteBuffer = sections[section.ordinal]

    /** The bytes of [section], as the file has them. */
    fun bytes(section: LexiconFile.Section): ByteBuffer = view(section)

    private fun ints(section: LexiconFile.Section): IntBuffer = view(section).asIntBuffer()

    private fun map(table: LexiconFile.Table): MappedLongIntMap {
        fun part(part: LexiconFile.Part) = view(LexiconFile.sectionOf(table, part))
        return MappedLongIntMap(
            part(LexiconFile.Part.KEYS).asLongBuffer(), part(LexiconFile.Part.COUNTS).asIntBuffer(),
            part(LexiconFile.Part.USED).asLongBuffer(), pairCounts.capacity(table), pairCounts.probe(table),
        )
    }

    /** The sizes of the letter model, for a file made from this one. */
    val letters: LexiconFile.Letters
        get() = LexiconFile.Letters(alphabet, LexiconFile.LETTER_TABLES.map(pairCounts::capacity), LexiconFile.LETTER_TABLES.map(pairCounts::probe))

    /** The letter model of the file (#644 stage 3): views only. */
    fun letterModel(): CharModel = CharModel.ofTables(LexiconFile.LETTER_TABLES.map(::map), alphabet)

    /**
     * The word pairs and endings of the file (#644 stage 2), or null for a file without pairs. Views
     * only, but the ending letters, a few thousand short strings read into a map.
     */
    fun compiledPairs(): CompiledPairs? {
        if (!pairCounts.hasPairs) return null
        val contexts = pairCounts.contexts
        return CompiledPairs(
            MappedPairs(map(LexiconFile.Table.PAIRS), ints(LexiconFile.Section.PAIR_TOTALS), ints(LexiconFile.Section.PAIR_TYPES), contexts),
            MappedEndings(
                ints(LexiconFile.Section.ENDING_OF_WORD),
                ints(LexiconFile.Section.ENDING_KEY_STARTS), view(LexiconFile.Section.ENDING_KEY_CHARS).asCharBuffer(),
                view(LexiconFile.Section.ENDING_SHARES).asDoubleBuffer(),
                ints(LexiconFile.Section.CLASS_OF_CONTEXT), map(LexiconFile.Table.BY_CLASS), ints(LexiconFile.Section.CLASS_TOTALS),
                map(LexiconFile.Table.BY_WORD), ints(LexiconFile.Section.WORD_TOTALS),
                contexts, pairCounts.endings, pairCounts.classes,
            ),
        )
    }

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
