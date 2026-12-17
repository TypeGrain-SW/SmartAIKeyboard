package com.github.dm17ryk.smartaikeyboard.sticker

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Which pixels of a picture the sticker keeps (#541). Every pixel is either kept or cut away;
 * a pixel is tested at its centre, so a shape drawn from (2,2) to (8,8) keeps pixels 2..7.
 */
class CutMask internal constructor(val width: Int, val height: Int, internal val bits: ByteArray) {

    /** How many pixels are kept. */
    val kept: Int get() = bits.count { it != CUT }

    /** 255 for a kept pixel, 0 for a cut one. */
    fun at(x: Int, y: Int): Int = bits[y * width + x].toInt() and 0xFF

    /** The kept pixels' box as [left, top, right, bottom], all inclusive, or null when nothing is kept. */
    fun bounds(): IntArray? {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if (bits[row + x] == CUT) continue
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                bottom = y
            }
        }
        return if (right < 0) null else intArrayOf(left, top, right, bottom)
    }

    internal companion object {
        const val CUT: Byte = 0
        const val KEEP: Byte = -1 // 0xFF
    }
}

/**
 * The cut editor's state for one picture: the mask and its undo history (#541). Pure Kotlin on a
 * pixel array, so the whole editor logic runs in plain unit tests.
 *
 * Every edit that changes the mask is one undo step. A finger stroke of many brush dabs is
 * wrapped in [beginStroke]/[endStroke] so it also undoes in one go. The history keeps the last
 * [MAX_STEPS] steps, each stored run-length encoded (a mask is long runs of kept and cut).
 */
class CutSession(private val pixels: IntArray, val width: Int, val height: Int) {

    init {
        require(width > 0 && height > 0 && pixels.size == width * height) { "pixels must be width x height" }
    }

    val mask = CutMask(width, height, ByteArray(width * height) { CutMask.KEEP })

    /** Goes up on every change of the mask, so a view knows when to redraw. */
    var version = 0
        private set

    private val undoStack = ArrayDeque<IntArray>()
    private val redoStack = ArrayDeque<IntArray>()
    private var strokeStart: IntArray? = null

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    /**
     * Keeps only what lies inside the closed shape [points] (x0, y0, x1, y1, ...). Never brings
     * back a pixel that was cut before. Fewer than three points do nothing.
     */
    fun lasso(points: FloatArray) {
        val n = points.size / 2
        if (n < 3) return
        edit {
            val crossings = FloatArray(n)
            for (y in 0 until height) {
                val cy = y + 0.5f
                var count = 0
                for (i in 0 until n) {
                    val x1 = points[2 * i]
                    val y1 = points[2 * i + 1]
                    val j = (i + 1) % n
                    val x2 = points[2 * j]
                    val y2 = points[2 * j + 1]
                    if ((y1 <= cy) != (y2 <= cy)) crossings[count++] = x1 + (cy - y1) / (y2 - y1) * (x2 - x1)
                }
                crossings.sort(0, count)
                val row = y * width
                var x = 0
                var k = 0
                while (k + 1 < count) {
                    // Pixels whose centre lies between this pair of crossings are inside.
                    val from = max(0, ceil(crossings[k] - 0.5f).toInt())
                    val to = min(width - 1, ceil(crossings[k + 1] - 0.5f).toInt() - 1)
                    while (x < from && x < width) mask.bits[row + x++] = CutMask.CUT
                    x = max(x, to + 1)
                    k += 2
                }
                while (x < width) mask.bits[row + x++] = CutMask.CUT
            }
        }
    }

    /** Cuts ([keep] false) or brings back ([keep] true) the pixels within [radius] of ([cx], [cy]). */
    fun brush(cx: Float, cy: Float, radius: Float, keep: Boolean) {
        val value = if (keep) CutMask.KEEP else CutMask.CUT
        edit {
            val r2 = radius * radius
            val top = max(0, floor(cy - radius).toInt())
            val bottom = min(height - 1, ceil(cy + radius).toInt())
            val left = max(0, floor(cx - radius).toInt())
            val right = min(width - 1, ceil(cx + radius).toInt())
            for (y in top..bottom) {
                val dy = y + 0.5f - cy
                for (x in left..right) {
                    val dx = x + 0.5f - cx
                    if (dx * dx + dy * dy <= r2) mask.bits[y * width + x] = value
                }
            }
        }
    }

    /** Starts one finger stroke: the brush dabs until [endStroke] undo as one step. */
    fun beginStroke() {
        if (strokeStart == null) strokeStart = encode(mask.bits)
    }

    fun endStroke() {
        val start = strokeStart ?: return
        strokeStart = null
        if (!start.contentEquals(encode(mask.bits))) push(start)
    }

    /**
     * Removes the kept area around ([x], [y]) whose colour is within [tolerance] (per channel,
     * 0..255) of the tapped pixel: a plain background goes, but a part of the same colour that
     * does not touch it stays. Returns how many pixels were removed.
     */
    fun removeColor(x: Int, y: Int, tolerance: Int): Int {
        if (x !in 0 until width || y !in 0 until height) return 0
        val seed = y * width + x
        if (mask.bits[seed] == CutMask.CUT) return 0
        val color = pixels[seed]
        var removed = 0
        edit {
            val queue = IntArray(width * height)
            var head = 0
            var tail = 0
            mask.bits[seed] = CutMask.CUT
            queue[tail++] = seed
            while (head < tail) {
                val at = queue[head++]
                removed++
                val px = at % width
                val py = at / width
                if (px > 0) tail = visit(at - 1, color, tolerance, queue, tail)
                if (px < width - 1) tail = visit(at + 1, color, tolerance, queue, tail)
                if (py > 0) tail = visit(at - width, color, tolerance, queue, tail)
                if (py < height - 1) tail = visit(at + width, color, tolerance, queue, tail)
            }
        }
        return removed
    }

    private fun visit(at: Int, color: Int, tolerance: Int, queue: IntArray, tail: Int): Int {
        if (mask.bits[at] == CutMask.CUT || !close(pixels[at], color, tolerance)) return tail
        mask.bits[at] = CutMask.CUT
        queue[tail] = at
        return tail + 1
    }

    /** Brings the whole picture back, as one step. */
    fun keepAll() = edit { mask.bits.fill(CutMask.KEEP) }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(encode(mask.bits))
        decode(previous, mask.bits)
        version++
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(encode(mask.bits))
        decode(next, mask.bits)
        version++
    }

    /** Runs [change]; when it changed the mask, records the state before it as one undo step. */
    private inline fun edit(change: () -> Unit) {
        val old = mask.bits.copyOf()
        change()
        if (old.contentEquals(mask.bits)) return
        version++
        // Inside a stroke the step is recorded once, at endStroke.
        if (strokeStart == null) push(encode(old))
    }

    private fun push(state: IntArray) {
        undoStack.addLast(state)
        while (undoStack.size > MAX_STEPS) undoStack.removeFirst()
        redoStack.clear()
    }

    companion object {
        /** How many steps undo can go back. */
        const val MAX_STEPS = 30

        private fun close(a: Int, b: Int, tolerance: Int): Boolean =
            abs((a ushr 24) - (b ushr 24)) <= tolerance &&
                abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) <= tolerance &&
                abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) <= tolerance &&
                abs((a and 0xFF) - (b and 0xFF)) <= tolerance

        /** Run lengths, alternating cut and kept, starting with a (maybe empty) cut run. */
        internal fun encode(bits: ByteArray): IntArray {
            val runs = ArrayList<Int>()
            var current = CutMask.CUT
            var length = 0
            for (b in bits) {
                if (b == current) {
                    length++
                } else {
                    runs.add(length)
                    current = b
                    length = 1
                }
            }
            runs.add(length)
            return runs.toIntArray()
        }

        internal fun decode(runs: IntArray, into: ByteArray) {
            var at = 0
            var value = CutMask.CUT
            for (length in runs) {
                into.fill(value, at, at + length)
                at += length
                value = if (value == CutMask.CUT) CutMask.KEEP else CutMask.CUT
            }
        }
    }
}
