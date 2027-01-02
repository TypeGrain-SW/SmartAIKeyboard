package com.github.dm17ryk.smartaikeyboard.engine

import java.nio.CharBuffer
import java.nio.DoubleBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer

// Compiled into buildSrc as well (the dictionary compiler, #644 stage 2): it writes the tables read
// here ([MappedLongIntMap.write]). Kotlin and Java libraries only.

/**
 * A [LongIntMap] copied into the compiled file slot by slot (#644 stage 2): its keys, its values
 * and a bit per slot for whether it holds an entry. A key is looked for as the map looks for it
 * ([LongIntMap.slot], then the next slots), and [forEach] walks the slots in the same order, so
 * everything that depends on that order (the frequent pairs, BigramModel.frequentPairs) comes out
 * as from the map. Only absolute reads. A probe stops after [longestProbe] slots, the most the map
 * needed for any of its keys ([LongIntMap.longestProbe]): a key not found by then is not there, so a
 * damaged copy (every slot marked used) costs no more per lookup than the map itself did.
 */
internal class MappedLongIntMap(
    private val keys: LongBuffer,
    private val values: IntBuffer,
    private val used: LongBuffer,
    /** Slots: a power of two, or 0 for an empty map. */
    private val capacity: Int,
    /** [LongIntMap.longestProbe] of the map copied: 0..[capacity]. */
    private val longestProbe: Int,
) : LongIntTable {
    private fun isUsed(i: Int): Boolean = (used.get(i ushr 6) ushr (i and 63)) and 1L != 0L

    override operator fun get(key: Long): Int {
        val i = find(key)
        return if (i >= 0) values.get(i) else 0
    }

    /** The slot of [key], or -1 when it is not in the map. */
    private fun find(key: Long): Int {
        if (capacity == 0) return -1
        var i = LongIntMap.slot(key, capacity)
        repeat(longestProbe) {
            if (!isUsed(i)) return -1
            if (keys.get(i) == key) return i
            i = (i + 1) and (capacity - 1)
        }
        return -1
    }

    /** How many slots a lookup of [key] visits: what a test of a damaged copy counts. */
    internal fun probes(key: Long): Int {
        if (capacity == 0) return 0
        var i = LongIntMap.slot(key, capacity)
        var visited = 0
        while (visited < longestProbe) {
            visited++
            if (!isUsed(i) || keys.get(i) == key) break
            i = (i + 1) and (capacity - 1)
        }
        return visited
    }

    override fun forEach(action: (Long, Int) -> Unit) {
        for (i in 0 until capacity) if (isUsed(i)) action(keys.get(i), values.get(i))
    }

    override fun leastValue(): Int {
        var least = Int.MAX_VALUE
        for (i in 0 until capacity) if (isUsed(i)) {
            val value = values.get(i)
            if (value in 1 until least) least = value
            if (least == 1) break
        }
        return if (least == Int.MAX_VALUE) 0 else least
    }

    companion object {
        /** Longs of the bit per slot of a map of [capacity] slots. */
        fun usedLongs(capacity: Int): Int = (capacity + 63) / 64

        /** Gives [part] of [map], slot by slot: a slot without an entry is 0 (a bit per slot, 64 to a long, for [LexiconFile.Part.USED]). */
        fun write(map: LongIntMap, part: LexiconFile.Part, long: (Long) -> Unit, int: (Int) -> Unit) {
            when (part) {
                LexiconFile.Part.KEYS -> for (i in 0 until map.capacity) long(if (map.isUsed(i)) map.keyAt(i) else 0L)
                LexiconFile.Part.COUNTS -> for (i in 0 until map.capacity) int(if (map.isUsed(i)) map.valueAt(i) else 0)
                LexiconFile.Part.USED -> for (k in 0 until usedLongs(map.capacity)) {
                    var bits = 0L
                    for (i in 64 * k until minOf(64 * (k + 1), map.capacity)) if (map.isUsed(i)) bits = bits or (1L shl (i and 63))
                    long(bits)
                }
            }
        }
    }
}

/** The word pairs in the compiled file: the pair map of [BigramModel.load] and each context's total and number of words. */
internal class MappedPairs(
    override val map: MappedLongIntMap,
    private val totals: IntBuffer,
    private val typeCounts: IntBuffer,
    override val contexts: Int,
) : BigramModel.PairTable() {
    override fun total(contextId: Int): Int = if (contextId in 0 until contexts) totals.get(contextId) else 0
    override fun types(contextId: Int): Int = if (contextId in 0 until contexts) typeCounts.get(contextId) else 0
}

/**
 * The [Endings.HeapEndings] tables in the compiled file, as [Endings.build] made them. A class or
 * ending id a damaged file gives out of its table reads as none.
 */
internal class MappedEndings(
    private val endingOfWord: IntBuffer,
    endingStarts: IntBuffer,
    endingChars: CharBuffer,
    private val shares: DoubleBuffer,
    private val classOfContext: IntBuffer,
    private val byClass: MappedLongIntMap,
    private val classTotals: IntBuffer,
    private val byWord: MappedLongIntMap,
    private val wordTotals: IntBuffer,
    /** The contexts: the dictionary's words and the sentence start after them. */
    private val contexts: Int,
    private val endings: Int,
    private val classes: Int,
) : Endings() {
    /** Ending id of each ending's letters; a few thousand at most, made when the file is opened. */
    private val endingIds: Map<String, Int> = HashMap<String, Int>().also { ids ->
        for (e in 0 until endings) {
            val start = endingStarts.get(e)
            val end = endingStarts.get(e + 1)
            if (start in 0..end && end <= endingChars.limit()) ids[String(CharArray(end - start) { endingChars.get(start + it) })] = e
        }
    }

    override fun endingOfWord(id: Int): Int =
        if (id in 0 until contexts - 1) endingOfWord.get(id).takeIf { it in 0 until endings } ?: NONE else NONE
    override fun endingId(key: String): Int = endingIds[key] ?: NONE
    override fun share(ending: Int): Double = shares.get(ending)
    override fun classOf(contextId: Int): Int =
        if (contextId in 0 until contexts) classOfContext.get(contextId).takeIf { it in 0 until classes } ?: NONE else NONE
    override fun classCount(cls: Int, ending: Int): Int = if (cls == NONE) 0 else byClass[key(cls, ending)]
    override fun classTotal(cls: Int): Int = if (cls == NONE) 0 else classTotals.get(cls)
    override fun wordSlot(contextId: Int): Int =
        if (contextId in 0 until contexts && wordTotals.get(contextId) != 0) contextId else NONE
    override fun wordTotal(slot: Int): Int = wordTotals.get(slot)
    override fun wordCount(slot: Int, ending: Int): Int = byWord[key(slot, ending)]
}

/** The pairs and endings of one compiled file, read through its map. */
internal class CompiledPairs(val pairs: MappedPairs, val endings: MappedEndings)
