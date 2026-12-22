package com.github.dm17ryk.smartaikeyboard.engine

// Compiled into buildSrc as well (the dictionary compiler, #644): see Lexicon.kt.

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
 * end at the first slot. The table is plain ints that point into [words]; the compiled word list
 * ([LexiconFile], #644 stage 1) stores the same table, read by [MappedLexiconStore] through [probe].
 *
 * When [words] has a word twice, the later id wins, as `HashMap.put` did.
 *
 * **Part of the [LexiconFile] format.** Changing any of these rules means a new format version:
 * - the slot count ([slotBits], from [MAX_LOAD]) and the id bits ([idBitsFor]: the bit length of the
 *   word count, at least 1); the file stores both, and its reader checks them;
 * - [SLOT_MIX] and [TAG_MIX];
 * - the hash is Java's [String.hashCode] over UTF-16 code units, the same on the JVM and on ART.
 */
internal class CompactWordIndex(private val words: Array<String>) : WordIndex {

    /** log2 of the number of slots. */
    internal val bits: Int = slotBits(words.size)

    private val mask: Int = (1 shl bits) - 1

    /** Low bits of a slot that hold the id + 1 (1..size). Part of the file format (class doc). */
    internal val idBits: Int = idBitsFor(words.size)

    private val idMask: Int = (1 shl idBits) - 1

    /** High bits of a slot that hold the tag. */
    private val tagMask: Int = idMask.inv()

    /** The slots; [LexiconFile] writes them as they are. */
    internal val table = IntArray(mask + 1)

    init {
        for (id in words.indices) put(words[id], id)
    }

    /** The number of slots. */
    internal val capacity: Int get() = mask + 1

    /** The slot where a probe for a word whose hash is [hash] starts. */
    internal fun homeSlot(hash: Int): Int = homeSlot(hash, bits)

    private fun put(word: String, id: Int) {
        val h = word.hashCode()
        val tag = tagOf(h, idBits)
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

    override fun idOf(word: String): Int = probe(word, bits, idBits, { table[it] }, { id -> words[id] == word })

    internal companion object {
        /** An empty slot. Part of the file format. */
        const val EMPTY = 0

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

        /** The low bits of a slot that hold the id + 1 of [n] words: the bit length of [n], at least 1. */
        fun idBitsFor(n: Int): Int = maxOf(1, Int.SIZE_BITS - Integer.numberOfLeadingZeros(n))

        fun homeSlot(hash: Int, bits: Int): Int = (hash * SLOT_MIX) ushr (Int.SIZE_BITS - bits)

        fun tagOf(hash: Int, idBits: Int): Int = (hash * TAG_MIX) and ((1 shl idBits) - 1).inv()

        /**
         * The id of [word] in a table of 2^[bits] slots whose slot s is [slot] (s), [wordIs] (id)
         * telling whether word id is [word]; [WordIndex.ABSENT] when it has none. A table always has
         * an empty slot; the probe still stops after every slot, so a damaged table cannot loop.
         */
        inline fun probe(word: String, bits: Int, idBits: Int, slot: (Int) -> Int, wordIs: (Int) -> Boolean): Int {
            val h = word.hashCode()
            val mask = (1 shl bits) - 1
            val idMask = (1 shl idBits) - 1
            val tag = tagOf(h, idBits)
            var s = homeSlot(h, bits)
            repeat(mask + 1) {
                val v = slot(s)
                if (v == EMPTY) return WordIndex.ABSENT
                if ((v and idMask.inv()) == tag) {
                    val id = (v and idMask) - 1
                    if (wordIs(id)) return id
                }
                s = (s + 1) and mask
            }
            return WordIndex.ABSENT
        }
    }
}
