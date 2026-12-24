package com.github.dm17ryk.smartaikeyboard.sound

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How loud a sound is along its length (#702): the loudest sample of each [block] samples, so a long file can be drawn
 * without being kept. [size] samples are read so far. Never changed once made.
 */
class Outline internal constructor(val block: Int, val size: Int, private val levels: ShortArray, private val loudest: Int) {
    /** The loudest sample from [from] until [to], against the loudest of all: 0 to 1. */
    fun level(from: Int, to: Int): Float {
        if (loudest == 0 || levels.isEmpty() || to <= 0 || from >= size) return 0f
        val first = (from / block).coerceIn(levels.indices)
        val last = ((to - 1) / block).coerceIn(first, levels.size - 1)
        var top = 0
        for (i in first..last) if (levels[i] > top) top = levels[i].toInt()
        return top.toFloat() / loudest
    }
}

/**
 * Makes an [Outline] as the sound is read (#702). A block is 10 ms, unless [blocksPerSecond] says otherwise; past [MAX_BLOCKS] of them (20 minutes) two become
 * one, again and again, so a file of any length takes no more than a few hundred kilobytes.
 */
class OutlineMaker(rate: Int, blocksPerSecond: Int = 100) {
    private var block = (rate / blocksPerSecond).coerceAtLeast(1)
    private var levels = ShortArray(1024)
    private var blocks = 0
    private var size = 0
    private var top = 0
    private var count = 0
    private var loudest = 0

    fun add(x: FloatArray, n: Int) {
        var i = 0
        while (i < n) {
            // To the end of the block, or of what there is.
            val end = minOf(n, i + block - count)
            var loud = 0f
            for (k in i until end) {
                val v = abs(x[k])
                if (v > loud) loud = v
            }
            top = maxOf(top, (loud.coerceAtMost(1f) * Short.MAX_VALUE).roundToInt())
            count += end - i
            i = end
            if (count == block) close()
        }
        size += n
    }

    private fun close() {
        if (blocks == MAX_BLOCKS) {
            for (i in 0 until MAX_BLOCKS / 2) levels[i] = maxOf(levels[2 * i], levels[2 * i + 1])
            blocks = MAX_BLOCKS / 2
            // This block becomes the first half of one twice as long.
            block *= 2
            return
        }
        if (blocks == levels.size) levels = levels.copyOf(minOf(MAX_BLOCKS, levels.size * 2))
        levels[blocks++] = top.toShort()
        if (top > loudest) loudest = top
        top = 0
        count = 0
    }

    /** What is read so far. */
    fun outline(): Outline {
        val more = count > 0
        val copy = levels.copyOf(blocks + if (more) 1 else 0)
        if (more) copy[blocks] = top.toShort()
        return Outline(block, size, copy, maxOf(loudest, top))
    }

    companion object {
        const val MAX_BLOCKS = 120_000
    }
}
