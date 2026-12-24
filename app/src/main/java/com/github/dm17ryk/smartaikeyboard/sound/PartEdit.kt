package com.github.dm17ryk.smartaikeyboard.sound

/**
 * Which part of a sound the user's own key sounds are cut from (#702): what lies between the two edges [start] and
 * [end], without the places cut out ([cuts], in order, apart from each other). Positions are samples of a sound
 * [total] long at [rate]. [frame] is where the edges go back to after a place is cut out: the part kept last.
 * The edges never cross: [minLength] at least stays between them. Never changed: each step gives a new one.
 */
data class PartEdit(
    val rate: Int,
    val total: Int,
    val start: Int,
    val end: Int,
    val frame: Cut,
    val cuts: List<Cut> = emptyList(),
) {
    /** The shortest part, a tenth of a second (less only when the sound is shorter). */
    val minLength: Int get() = minOf(rate / 10, total).coerceAtLeast(1)

    /** What is used, in order. */
    val parts: List<Cut> get() = without(Cut(start, end), cuts)

    /** How many samples are used. */
    val length: Int get() = parts.sumOf { it.length }

    /** Whether all of it can be cut into sounds: not empty, and no longer than [RecordingCleanup.MAX_SECONDS]. */
    val fits: Boolean get() = length in 1..rate * RecordingCleanup.MAX_SECONDS

    fun withStart(at: Int): PartEdit = copy(start = at.coerceIn(0, (end - minLength).coerceAtLeast(0)))
    fun withEnd(at: Int): PartEdit = copy(end = at.coerceIn((start + minLength).coerceAtMost(total), total))

    /** The part taken from around [middle] instead, [span] long at most; what is cut out stays so. */
    fun movedTo(middle: Int, span: Int): PartEdit {
        val n = minOf(end - start, span, rate * RecordingCleanup.MAX_SECONDS).coerceIn(minLength, total)
        val s = (middle - n / 2).coerceIn(0, total - n)
        val next = copy(start = s, end = s + n, frame = Cut(s, s + n))
        return if (next.length > 0) next else next.copy(cuts = emptyList())
    }

    /** Only what is between the edges stays; places cut out inside it stay cut out. */
    fun keep(): PartEdit = copy(frame = Cut(start, end))

    /** What lies between the edges is cut out, and the edges go back to the rest; null when nothing would be left. */
    fun cutOut(): PartEdit? {
        val whole = Cut(minOf(frame.start, start), maxOf(frame.end, end))
        val all = joined(cuts + Cut(start, end))
        val left = without(whole, all)
        if (left.sumOf { it.length } < minLength) return null
        val rest = Cut(left.first().start, left.last().end)
        return copy(start = rest.start, end = rest.end, frame = rest, cuts = all)
    }

    /** The place [cut] that was cut out is used again. */
    fun putBack(cut: Cut): PartEdit = copy(cuts = cuts - cut)

    /** The place cut out at [at], or null. */
    fun cutAt(at: Int): Cut? = cuts.firstOrNull { at >= it.start && at < it.end }

    /** The sound turned out to be [newTotal] long, as it is read. */
    fun resized(newTotal: Int): PartEdit {
        if (newTotal == total || newTotal <= 0) return this
        // Untouched, the part is the sound's first minute, however long it turns out.
        if (this == of(rate, total)) return of(rate, newTotal)
        val e = end.coerceIn(minOf(minLength, newTotal), newTotal)
        val s = start.coerceIn(0, (e - minLength).coerceAtLeast(0))
        val kept = cuts.mapNotNull { c -> Cut(minOf(c.start, newTotal), minOf(c.end, newTotal)).takeIf { it.length > 0 } }
        val next = copy(total = newTotal, start = s, end = e, frame = Cut(minOf(frame.start, s), minOf(frame.end, newTotal).coerceAtLeast(e)), cuts = kept)
        return if (next.length > 0) next else next.copy(cuts = emptyList())
    }

    companion object {
        /** A sound just opened: its first minute, or all of it. */
        fun of(rate: Int, total: Int): PartEdit {
            val end = minOf(total, rate * RecordingCleanup.MAX_SECONDS)
            return PartEdit(rate, total, 0, end, Cut(0, end))
        }

        /** [cuts] in order, those that touch made one. */
        private fun joined(cuts: List<Cut>): List<Cut> = cuts.sortedBy { it.start }.fold(emptyList()) { done, c ->
            val last = done.lastOrNull()
            if (last != null && c.start <= last.end) done.dropLast(1) + Cut(last.start, maxOf(last.end, c.end)) else done + c
        }

        /** What is left of [whole] without [cuts] (in order, apart). */
        private fun without(whole: Cut, cuts: List<Cut>): List<Cut> {
            val left = mutableListOf<Cut>()
            var at = whole.start
            for (c in cuts) {
                if (c.end <= at) continue
                if (c.start >= whole.end) break
                if (c.start > at) left += Cut(at, c.start)
                at = c.end
            }
            if (at < whole.end) left += Cut(at, whole.end)
            return left
        }
    }
}

/** The steps of an edit, to undo and redo (#702). A drag is one step however far it goes ([during], then [done]). */
class EditHistory<T>(first: T) {
    var now: T = first
        private set
    private val before = ArrayDeque<T>()
    private val after = ArrayDeque<T>()
    /** What the drag under way began from. */
    private var base: T? = null

    val canUndo: Boolean get() = before.isNotEmpty()
    val canRedo: Boolean get() = after.isNotEmpty()

    /** One step to [next]. */
    fun step(next: T) {
        done()
        during(next)
        done()
    }

    /** The drag under way is at [next]. */
    fun during(next: T) {
        if (base == null) base = now
        now = next
    }

    /** The drag ended: one step, if it changed anything; else all is as it was before it. */
    fun done() {
        val from = base ?: return
        base = null
        if (from == now) {
            now = from
            return
        }
        before.addLast(from)
        if (before.size > MAX_STEPS) before.removeFirst()
        after.clear()
    }

    /** [next] in place of what is now: not a step (a look elsewhere, not a change). */
    fun replace(next: T) {
        done()
        now = next
    }

    fun undo() {
        done()
        val back = before.removeLastOrNull() ?: return
        after.addLast(now)
        now = back
    }

    fun redo() {
        done()
        val next = after.removeLastOrNull() ?: return
        before.addLast(now)
        now = next
    }

    /** Every step, past and undone, changed by [change] (the sound's length became known): not a step of its own. */
    fun onAll(change: (T) -> T) {
        now = change(now)
        base = base?.let(change)
        for (l in listOf(before, after)) for (i in l.indices) l[i] = change(l[i])
    }

    private companion object {
        const val MAX_STEPS = 200
    }
}
