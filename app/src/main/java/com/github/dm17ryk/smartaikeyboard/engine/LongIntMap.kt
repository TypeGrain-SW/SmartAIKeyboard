package com.github.dm17ryk.smartaikeyboard.engine

// Compiled into buildSrc as well (the dictionary compiler, #644): the word pairs it compiles are
// read through this map, and its table is written into the compiled file slot by slot, so the
// mapped copy (MappedLongIntMap) finds and lists the very same entries in the same order.
// Kotlin and Java libraries only.

/** Long -> Int lookups and a walk over every entry in table order: a [LongIntMap] or its mapped copy. */
internal interface LongIntTable {
    /** The value of [key]; 0 when missing. */
    operator fun get(key: Long): Int

    /** Every entry, in the order of the table's slots. */
    fun forEach(action: (Long, Int) -> Unit)

    /** The least value above 0, 0 when there is none; no key is read or boxed, and the walk ends at the first 1. */
    fun leastValue(): Int
}

/** Minimal open-addressing Long -> Int map (no boxing). Missing keys read as 0. */
internal class LongIntMap(initialCapacity: Int = 1 shl 12) : LongIntTable {
    private var keys = LongArray(initialCapacity)
    private var values = IntArray(initialCapacity)
    private var used = BooleanArray(initialCapacity)
    private var size = 0

    /** Slots of the table: a power of two. */
    val capacity: Int get() = keys.size

    override operator fun get(key: Long): Int {
        var i = slot(key, keys.size)
        while (used[i]) {
            if (keys[i] == key) return values[i]
            i = (i + 1) and (keys.size - 1)
        }
        return 0
    }

    fun increment(key: Long) = add(key, 1)

    fun add(key: Long, delta: Int) {
        if ((size + 1) * 2 > keys.size) grow()
        var i = slot(key, keys.size)
        while (used[i]) {
            if (keys[i] == key) { values[i] += delta; return }
            i = (i + 1) and (keys.size - 1)
        }
        used[i] = true; keys[i] = key; values[i] = delta; size++
    }

    override fun forEach(action: (Long, Int) -> Unit) {
        for (i in keys.indices) if (used[i]) action(keys[i], values[i])
    }

    override fun leastValue(): Int {
        var least = Int.MAX_VALUE
        for (i in values.indices) if (used[i]) {
            if (values[i] in 1 until least) least = values[i]
            if (least == 1) break
        }
        return if (least == Int.MAX_VALUE) 0 else least
    }

    /** Slot [i]: whether it holds an entry, its key and its value (what the compiled file copies). */
    fun isUsed(i: Int): Boolean = used[i]
    fun keyAt(i: Int): Long = keys[i]
    fun valueAt(i: Int): Int = values[i]

    /**
     * The most slots a lookup of a key in the map visits to find it: one more than the farthest any
     * entry sits from its first slot ([slot]), 0 when the map is empty. A key not found within that
     * many slots is not in the map, so its compiled copy stops there (MappedLongIntMap).
     */
    fun longestProbe(): Int {
        var longest = 0
        for (i in keys.indices) {
            if (used[i]) longest = maxOf(longest, ((i - slot(keys[i], keys.size)) and (keys.size - 1)) + 1)
        }
        return longest
    }

    private fun grow() {
        val oldKeys = keys; val oldValues = values; val oldUsed = used
        keys = LongArray(oldKeys.size * 2); values = IntArray(oldKeys.size * 2); used = BooleanArray(oldKeys.size * 2)
        size = 0
        for (i in oldKeys.indices) if (oldUsed[i]) add(oldKeys[i], oldValues[i])
    }

    companion object {
        /** The first slot [key] is looked for in, of a table of [capacity] slots (a power of two). */
        fun slot(key: Long, capacity: Int): Int {
            var h = key * -0x61c8864680b583ebL
            h = h xor (h ushr 29)
            return (h.toInt() and Int.MAX_VALUE) and (capacity - 1)
        }
    }
}
