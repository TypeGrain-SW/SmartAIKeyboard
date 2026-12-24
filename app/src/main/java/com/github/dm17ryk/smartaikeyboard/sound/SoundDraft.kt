package com.github.dm17ryk.smartaikeyboard.sound

/** Which keys one of the user's own sounds plays on (#542). */
enum class PieceGroup(val kind: KeySound) {
    LETTERS(KeySound.LETTER), SPACE(KeySound.SPACE), ENTER(KeySound.ENTER), DELETE(KeySound.DELETE);

    companion object {
        /** From this many sounds on, the last three go to Space, Enter and Delete. */
        const val HAND_OUT_FROM = 5

        /**
         * The groups of [count] sounds recorded in one take, in the order the screen asks for them: the
         * letters' sounds first, then one each for Space, Enter and Delete. Fewer than [HAND_OUT_FROM] are
         * all letters (the other keys then play a letter's).
         */
        fun handOut(count: Int): List<PieceGroup> =
            if (count < HAND_OUT_FROM) List(count) { LETTERS } else List(count - 3) { LETTERS } + listOf(SPACE, ENTER, DELETE)

        fun of(kind: KeySound): PieceGroup? = entries.firstOrNull { it.kind == kind }
    }
}

/**
 * One sound of a [SoundDraft], on the keys of [group]. Cut from a recording, it takes [extent] of it, from the sound
 * found at [cut]; the user may have moved its edges, and then it is as long as they are apart ([byHand]). A saved
 * pack's sound has neither. Its [samples] are made each time they are asked for, so many steps of an edit cost nothing.
 */
class DraftPiece internal constructor(
    val cut: Cut?,
    val group: PieceGroup,
    val extent: Cut?,
    val byHand: Boolean,
    /** How many samples it has. */
    val length: Int,
    private val make: () -> FloatArray,
) {
    /** The sound as it is saved. */
    val samples: FloatArray get() = make()

    internal fun on(group: PieceGroup) = DraftPiece(cut, group, extent, byHand, length, make)
}

/**
 * The user's own sounds being made (#542), before they are saved as a pack: the sounds cut from a
 * recording or a file, each with its group; or a saved pack's sounds, being edited ([editing]). Never changed: each
 * step (#702) gives a new one, or the same when there is nothing to change.
 *
 * [audio] is the cleaned recording, kept only in memory while the sounds are made (for the waveform, and to
 * cut again); it is never written anywhere, and is gone once the pack is saved or the draft is dropped. The sounds cut
 * from it are in order and never lie over each other. [noPause]: no pause was found, so there are no sounds until the
 * user asks for an even cut ([cutEvenly]) or adds one.
 */
class SoundDraft private constructor(
    val rate: Int,
    val audio: FloatArray?,
    val pieces: List<DraftPiece>,
    val limit: LengthLimit,
    val noPause: Boolean,
    val editing: String?,
    val name: String?,
) {
    /** What each sound in the draft takes of the recording, in order. */
    val cuts: List<Cut> get() = pieces.mapNotNull { it.extent }

    /** The shortest a sound cut by hand may be. */
    val minLength: Int get() = RecordingCleanup.ms(RecordingCleanup.MIN_HAND_MS, rate)

    /** The sounds found cut again with [newLimit]; each keeps its group, and those cut by hand their edges. */
    fun withLimit(newLimit: LengthLimit): SoundDraft {
        val x = audio ?: return copy(limit = newLimit)
        val extents = RecordingCleanup.extents(x.size, rate, pieces.map { it.cut ?: return copy(limit = newLimit) }, newLimit)
        return copy(limit = newLimit, pieces = pieces.mapIndexed { i, p -> if (p.byHand) p else piece(x, p.cut!!, extents[i], p.group, byHand = false) })
    }

    /** The recording cut into even sounds (the fallback when no pause was found), handed out in order. */
    fun cutEvenly(): SoundDraft {
        val x = audio ?: return this
        return withCuts(RecordingCleanup.evenCuts(x, rate), noPause = false)
    }

    /** Sound [i] now plays on [group]'s keys. */
    fun withGroup(i: Int, group: PieceGroup): SoundDraft =
        if (pieces[i].group == group) this else copy(pieces = pieces.mapIndexed { j, p -> if (j == i) p.on(group) else p })

    /** Sound [i] left out. */
    fun without(i: Int): SoundDraft = copy(pieces = pieces.filterIndexed { j, _ -> j != i })

    // Cut by hand (#702).

    /** Sound [i] from [start] to [end], as far as its neighbours and its shortest and longest length let it. */
    fun moved(i: Int, start: Int = pieces[i].extent!!.start, end: Int = pieces[i].extent!!.end): SoundDraft {
        val x = audio ?: return this
        val old = pieces[i].extent ?: return this
        val room = Cut(if (i > 0) pieces[i - 1].extent!!.end else 0, if (i + 1 < pieces.size) pieces[i + 1].extent!!.start else x.size)
        val new = fitted(old, start, end, room)
        return if (new == old) this else copy(pieces = pieces.mapIndexed { j, p -> if (j == i) piece(x, new, new, p.group) else p })
    }

    /** [old] with one edge or both moved to [start] and [end], within [room]: the edge that did not move gives way to nothing. */
    fun fitted(old: Cut, start: Int, end: Int, room: Cut): Cut {
        val most = RecordingCleanup.MAX_PIECE_SAMPLES
        val least = minOf(minLength, room.length)
        return if (start != old.start) {
            val e = end.coerceIn(room.start + least, room.end)
            Cut(start.coerceIn(maxOf(room.start, e - most), e - least), e)
        } else {
            val s = start.coerceIn(room.start, room.end - least)
            Cut(s, end.coerceIn(s + least, minOf(room.end, s + most)))
        }
    }

    /** Whether sound [i] can be cut in two at [at]. */
    fun canSplit(i: Int, at: Int): Boolean =
        pieces.size < RecordingCleanup.MAX_PIECES && pieces.getOrNull(i)?.extent?.let { at - it.start >= minLength && it.end - at >= minLength } == true

    /** Sound [i] cut in two at [at], both on its keys. */
    fun split(i: Int, at: Int): SoundDraft {
        val x = audio ?: return this
        if (!canSplit(i, at)) return this
        val (from, to) = pieces[i].extent!!.let { Cut(it.start, at) to Cut(at, it.end) }
        return copy(pieces = pieces.flatMapIndexed { j, p -> if (j == i) listOf(piece(x, from, from, p.group), piece(x, to, to, p.group)) else listOf(p) })
    }

    /** Whether sound [i] can be made one with the next: there is one, and both fit in a sound. */
    fun canJoin(i: Int): Boolean {
        val a = pieces.getOrNull(i)?.extent ?: return false
        val b = pieces.getOrNull(i + 1)?.extent ?: return false
        return b.end - a.start <= RecordingCleanup.MAX_PIECE_SAMPLES
    }

    /** Sound [i] and the next made one, with what lies between them, on the first one's keys. */
    fun joined(i: Int): SoundDraft {
        val x = audio ?: return this
        if (!canJoin(i)) return this
        val all = Cut(pieces[i].extent!!.start, pieces[i + 1].extent!!.end)
        return copy(pieces = pieces.filterIndexed { j, _ -> j != i + 1 }.mapIndexed { j, p -> if (j == i) piece(x, all, all, p.group) else p })
    }

    /** The stretch around [at] that no sound takes, or null when one does or it is too short for a sound. */
    fun freeAt(at: Int): Cut? {
        val x = audio ?: return null
        if (pieces.any { at >= it.extent!!.start && at < it.extent.end }) return null
        val start = pieces.lastOrNull { it.extent!!.end <= at }?.extent?.end ?: 0
        val end = pieces.firstOrNull { it.extent!!.start > at }?.extent?.start ?: x.size
        return Cut(start, end).takeIf { it.length >= minLength }
    }

    /** Whether one more sound fits in a pack. */
    val hasRoom: Boolean get() = pieces.size < RecordingCleanup.MAX_PIECES

    /** [range], which no sound takes, added as a sound on [group]'s keys; [indexOf] tells where it is. */
    fun added(range: Cut, group: PieceGroup): SoundDraft {
        val x = audio ?: return this
        val free = freeAt(range.start) ?: return this
        if (!hasRoom || range.end > free.end || range.length < minLength || range.length > RecordingCleanup.MAX_PIECE_SAMPLES) return this
        return copy(noPause = false, pieces = (pieces + piece(x, range, range, group)).sortedBy { it.extent!!.start })
    }

    /** Whether the user would find [other] to be the same: the same stretches on the same keys, and the same length chosen. */
    fun sameAs(other: SoundDraft): Boolean = limit == other.limit && noPause == other.noPause &&
        cuts == other.cuts && pieces.map { it.group } == other.pieces.map { it.group }

    /** The sound taking the sample [at], or -1. */
    fun indexAt(at: Int): Int = pieces.indexOfFirst { p -> p.extent?.let { at >= it.start && at < it.end } == true }

    /** Whether the sounds can be saved: a pack needs a letter sound. */
    val hasLetter: Boolean get() = pieces.any { it.group == PieceGroup.LETTERS }

    /** The length of sound [i] in milliseconds. */
    fun ms(i: Int): Int = (pieces[i].length * 1000L / rate).toInt()

    private fun piece(x: FloatArray, cut: Cut, extent: Cut, group: PieceGroup, byHand: Boolean = true): DraftPiece {
        // Not this draft's own: the sound would hold it, and it the one before, for each step of a drag.
        val r = rate
        return DraftPiece(cut, group, extent, byHand, extent.length) { RecordingCleanup.taken(x, r, extent) }
    }

    private fun withCuts(cuts: List<Cut>, noPause: Boolean): SoundDraft {
        val x = audio ?: return this
        val extents = RecordingCleanup.extents(x.size, rate, cuts, limit)
        val groups = PieceGroup.handOut(cuts.size)
        return copy(noPause = noPause, pieces = cuts.indices.map { piece(x, cuts[it], extents[it], groups[it], byHand = false) })
    }

    private fun copy(
        limit: LengthLimit = this.limit,
        pieces: List<DraftPiece> = this.pieces,
        noPause: Boolean = this.noPause,
    ) = SoundDraft(rate, audio, pieces, limit, noPause, editing, name)

    companion object {
        /**
         * The sounds of a picked file ([pcm]), all of it: cleaned, cut at the pauses ([RecordingCleanup]) to
         * [limit], and handed out in order ([PieceGroup.handOut]). The raw recording is not kept.
         */
        fun of(pcm: Pcm, limit: LengthLimit = LengthLimit.DEFAULT): SoundDraft =
            RecordingCleanup.highPassed(pcm).let { x -> ofHighPassed(x, pcm.rate, RecordingCleanup.findCuts(x, pcm.rate), limit) }

        /**
         * The sounds of a [recording] made here, as [of] finds them, but for the taps on Record and Stop and the
         * microphone's own click ([RecordingCleanup.withoutEdges], #665). Null when nothing was played.
         */
        fun ofRecording(recording: Recording, limit: LengthLimit = LengthLimit.DEFAULT): SoundDraft? =
            played(recording)?.let { ofFiltered(it, limit) }

        /** What was played in a [recording], its rumble and the taps that started and ended it taken out; null for nothing. */
        fun played(recording: Recording): Pcm? {
            val rate = recording.pcm.rate
            val x = RecordingCleanup.withoutEdges(RecordingCleanup.highPassed(recording.pcm), rate, recording.stopAt)
            return if (RecordingCleanup.isEmpty(x, RecordingCleanup.findCuts(x, rate))) null else Pcm(x, rate)
        }

        /** The sounds of [pcm], whose rumble is taken out already ([played]). */
        fun ofFiltered(pcm: Pcm, limit: LengthLimit = LengthLimit.DEFAULT): SoundDraft =
            ofHighPassed(pcm.samples, pcm.rate, RecordingCleanup.findCuts(pcm.samples, pcm.rate), limit)

        /** [pcm] cleaned, with no sound cut from it yet: the user cuts them by hand (#702). [filtered]: as [ofFiltered]'s. */
        fun uncut(pcm: Pcm, filtered: Boolean, limit: LengthLimit = LengthLimit.DEFAULT): SoundDraft =
            SoundDraft(pcm.rate, RecordingCleanup.noiseGate(if (filtered) pcm.samples else RecordingCleanup.highPassed(pcm), pcm.rate), emptyList(), limit, false, null, null)

        private fun ofHighPassed(x: FloatArray, rate: Int, cuts: List<Cut>, limit: LengthLimit): SoundDraft =
            SoundDraft(rate, RecordingCleanup.noiseGate(x, rate), emptyList(), limit, false, null, null)
                .withCuts(cuts, noPause = cuts.isEmpty())

        /** A saved pack's sounds ([pieces], each with its group), to be edited and saved again as [id]. */
        fun ofSaved(id: String, name: String?, rate: Int, pieces: List<Pair<FloatArray, PieceGroup>>): SoundDraft =
            SoundDraft(rate, null, pieces.map { (s, g) -> DraftPiece(null, g, null, false, s.size) { s } }, LengthLimit.WHOLE, false, id, name)
    }
}
