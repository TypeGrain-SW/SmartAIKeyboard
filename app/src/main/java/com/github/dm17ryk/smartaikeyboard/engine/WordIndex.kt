package com.github.dm17ryk.smartaikeyboard.engine

/** Exact word -> id lookup of a [Lexicon]. */
internal interface WordIndex {
    /** The id of [word], or [ABSENT] when the list does not have it. */
    fun idOf(word: String): Int

    companion object {
        const val ABSENT = -1
    }
}

/**
 * The [WordIndex] of a word array in primitive ints (#644 stage 0): open addressing with linear
 * probing over one [IntArray], so no boxed Integer or map node per word. For ru it takes 4 MB where
 * the `HashMap<String, Int>` took 16.6 MB.
 *
 * A slot holds one int: the word's id + 1 in the low [idBits] bits, and above them a tag, some bits
 * of the word's hash; 0 is an empty slot. A probe reads the word only when the tags match, so a
 * word the list lacks usually ends without reading any word, and words whose hashes collide are told
 * apart by comparing the words themselves. At most [MAX_LOAD] of the slots are used, so most probes
 * end at the first slot. The table is plain ints that point into [words], so the same layout can
 * later be written to a mapped file next to the words.
 *
 * When [words] has a word twice, the later id wins, as `HashMap.put` did.
 *
 * **A file format from #644 stage 1.** Once the table is written to a mapped file, these rules are
 * part of that format, and changing any one of them means a new format version:
 * - the slot count ([slotBits], from [MAX_LOAD]) and the id bits ([idBits]: the bit length of the
 *   word count, at least 1);
 * - [SLOT_MIX] and [TAG_MIX];
 * - the hash is Java's [String.hashCode] over UTF-16 code units, the same on the JVM and on ART.
 *
 * The file must store the slot bits and the id bits (or a version that fixes them), and one byte
 * order for the ints: little-endian, read through an `IntBuffer`.
 */
internal class CompactWordIndex(private val words: Array<String>) : WordIndex {

    /** log2 of the number of slots. */
    private val bits: Int = slotBits(words.size)

    private val mask: Int = (1 shl bits) - 1

    /**
     * Low bits of a slot that hold the id + 1 (1..size): the bit length of the word count, at least 1.
     * Part of the file format (class doc).
     */
    private val idBits: Int = maxOf(1, Int.SIZE_BITS - Integer.numberOfLeadingZeros(words.size))

    private val idMask: Int = (1 shl idBits) - 1

    /** High bits of a slot that hold the tag. */
    private val tagMask: Int = idMask.inv()

    private val table = IntArray(mask + 1)

    init {
        for (id in words.indices) put(words[id], id)
    }

    /** The number of slots. */
    internal val capacity: Int get() = mask + 1

    /** The slot where a probe for a word whose hash is [hash] starts. */
    internal fun homeSlot(hash: Int): Int = (hash * SLOT_MIX) ushr (Int.SIZE_BITS - bits)

    private fun tagOf(hash: Int): Int = (hash * TAG_MIX) and tagMask

    private fun put(word: String, id: Int) {
        val h = word.hashCode()
        val tag = tagOf(h)
        var s = homeSlot(h)
        while (true) {
            val v = table[s]
            if (v == EMPTY || ((v and tagMask) == tag && words[(v and idMask) - 1] == word)) {
                table[s] = tag or (id + 1)
                return
            }
            s = (s + 1) and mask
        }
    }

    override fun idOf(word: String): Int {
        val h = word.hashCode()
        val tag = tagOf(h)
        var s = homeSlot(h)
        while (true) {
            val v = table[s]
            if (v == EMPTY) return WordIndex.ABSENT
            if ((v and tagMask) == tag) {
                val id = (v and idMask) - 1
                if (words[id] == word) return id
            }
            s = (s + 1) and mask
        }
    }

    internal companion object {
        private const val EMPTY = 0

        /**
         * At most this share of the slots is used, so a probe stays short; always one slot is free.
         * It sets the slot count ([slotBits]), which is part of the file format (class doc).
         */
        const val MAX_LOAD = 0.3

        /** The most slot bits: 2^30 slots, the largest power of two an [IntArray] can hold. */
        private const val MAX_SLOT_BITS = 30

        /** The most words a table holds: [MAX_LOAD] of 2^[MAX_SLOT_BITS] slots, about 322 million. */
        val MAX_WORDS: Int = ((1 shl MAX_SLOT_BITS) * MAX_LOAD).toInt()

        /**
         * 2^32 / golden ratio: spreads the hash's bits over the slot number (Fibonacci hashing).
         * Part of the file format.
         */
        private const val SLOT_MIX = -0x61c88647

        /**
         * Another odd multiplier (MurmurHash3's), for the tag, so it does not repeat the slot's bits.
         * Part of the file format.
         */
        private const val TAG_MIX = -0x7a143595

        /** The fewest slots (a power of two, at least 2) that keep [n] words within [MAX_LOAD]. */
        fun slotBits(n: Int): Int {
            // Past 2^30 slots, 1 shl bits would turn negative and the loop would never end.
            require(n in 0..MAX_WORDS) { "a word index holds 0..$MAX_WORDS words, not $n" }
            var bits = 1
            while ((1 shl bits) * MAX_LOAD < n) bits++
            return bits
        }
    }
}
