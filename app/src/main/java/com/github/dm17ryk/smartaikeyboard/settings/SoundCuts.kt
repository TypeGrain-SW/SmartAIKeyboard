package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.sound.Cut
import com.github.dm17ryk.smartaikeyboard.sound.EditHistory
import com.github.dm17ryk.smartaikeyboard.sound.MemorySource
import com.github.dm17ryk.smartaikeyboard.sound.Outline
import com.github.dm17ryk.smartaikeyboard.sound.OutlineMaker
import com.github.dm17ryk.smartaikeyboard.sound.PieceGroup
import com.github.dm17ryk.smartaikeyboard.sound.RecordingCleanup
import com.github.dm17ryk.smartaikeyboard.sound.SoundDraft
import kotlin.math.abs

/**
 * The sounds being cut by hand (#702): the draft with its steps, the sound picked, and what the page looks at. Held by
 * [MySounds], so turning the phone keeps it. Either a sound is picked ([picked]), or a stretch without one ([range]),
 * which can be added as a sound, or neither, when no sound more fits.
 */
internal class SoundCuts(private val first: SoundDraft) {
    /** Equal when its sounds are: what is only looked at is no step. */
    private class Step(val draft: SoundDraft, val picked: Int, val range: Cut?) {
        override fun equals(other: Any?): Boolean = other is Step && draft.sameAs(other.draft)
        override fun hashCode(): Int = draft.cuts.hashCode()
    }

    private val history = EditHistory(Step(first, if (first.pieces.isEmpty()) -1 else 0, null))
    val draft: SoundDraft get() = history.now.draft
    /** The sound picked, or -1. */
    val picked: Int get() = history.now.picked.coerceAtMost(draft.pieces.size - 1)
    /** The stretch that would be added as a sound. */
    val range: Cut? get() = history.now.range
    /** The keys a sound added next plays on. */
    var addTo = PieceGroup.LETTERS

    val audio: FloatArray = checkNotNull(first.audio)
    val rate: Int = first.rate
    val source = MemorySource(audio, rate)
    /** Finer than a file's: a sound is looked at closely here. */
    val outline: Outline = OutlineMaker(rate, blocksPerSecond = 1000).apply { add(audio, audio.size) }.outline()
    private val loudest = audio.maxOf { abs(it) }
    /** As loud as a sound cut from it plays, about: a faint recording is heard too. */
    val gain: Float = (RecordingCleanup.MAX_PEAK / loudest.coerceAtLeast(1e-6f)).coerceIn(1f, RecordingCleanup.MAX_BOOST)
    val track = TrackWindow(audio.size, rate / 5, rate * FIRST_WINDOW_S)
    /** Where playing starts, and where a sound is split. */
    var marker = 0

    val canUndo: Boolean get() = history.canUndo
    val canRedo: Boolean get() = history.canRedo
    /** Something was changed by hand: cutting again would lose it. Not whether it can be undone: only so many steps are kept. */
    val edited: Boolean get() = !draft.sameAs(first)

    init {
        marker = first.cuts.firstOrNull()?.start ?: 0
        if (first.pieces.isEmpty()) pickFree(marker)
    }

    fun undo() = history.undo()
    fun redo() = history.redo()

    /** The sound [i] is picked: not a step of its own. */
    fun pick(i: Int) = look(i, null)

    /** A stretch without a sound around [at] is picked, or nothing when there is none. */
    fun pickFree(at: Int) = look(-1, if (draft.hasRoom) stretch(at) else null)

    private fun look(i: Int, range: Cut?) = history.replace(Step(draft, i, range))

    /** With no sound picked, the stretch [r] is the one that would be added again, as it was; another there if it no longer fits. */
    fun keepFree(r: Cut) {
        if (picked >= 0) return
        val fits = draft.hasRoom && draft.freeAt(r.start)?.let { r.end <= it.end } == true
        if (fits) look(-1, r) else pickFree(r.start)
    }

    /** What would be added around [at]: a third of a second of what is free there. */
    private fun stretch(at: Int): Cut? {
        val free = draft.freeAt(at) ?: return null
        val n = minOf(free.length, RecordingCleanup.ms(NEW_MS, rate))
        val s = (at - n / 2).coerceIn(free.start, free.end - n)
        return Cut(s, s + n)
    }

    /** One step to [next], with the sound [i] picked. */
    fun step(next: SoundDraft, i: Int = picked) {
        if (next !== draft) history.step(Step(next, i, null))
    }

    /** The edges under a finger moved: of the sound picked, or of the stretch to be added. */
    fun during(start: Int? = null, end: Int? = null) {
        val i = picked
        if (i >= 0) {
            val e = draft.pieces[i].extent ?: return
            history.during(Step(draft.moved(i, start ?: e.start, end ?: e.end), i, null))
        } else {
            val r = range ?: return
            val free = draft.freeAt(r.start) ?: return
            look(-1, draft.fitted(r, start ?: r.start, end ?: r.end, free))
        }
    }

    fun done() = history.done()

    /** The edges to move now. */
    val edges: Cut? get() = if (picked >= 0) draft.pieces[picked].extent else range

    /** The stretch becomes a sound, and is picked; false when it does not fit. */
    fun add(): Boolean {
        val r = range ?: return false
        val next = draft.added(r, addTo)
        if (next === draft) return false
        step(next, next.indexAt(r.start))
        return true
    }

    /** A quiet spot near [at], no further than [reach], or null. */
    fun quietSpot(at: Int, reach: Int): Int? = if (at !in audio.indices) null else RecordingCleanup.quietSpot(audio, rate, at, minOf(reach, RecordingCleanup.ms(SNAP_MS, rate)), hush = loudest * HUSH)

    private companion object {
        /** A longer recording is first shown this far: its sounds are then wide enough to touch. */
        const val FIRST_WINDOW_S = 8
        const val NEW_MS = 300
        /** An edge is never drawn to a quiet spot further than this, however far the view is zoomed out. */
        const val SNAP_MS = 60
        /** The hiss between sounds, against the loudest of them (-40 dB): as good as silence to cut at. */
        const val HUSH = 0.01f
    }
}
