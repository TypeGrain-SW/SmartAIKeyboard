package com.github.dm17ryk.smartaikeyboard.sound

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cutting the user's own sounds by hand (#702): moving an edge, splitting, joining, adding; and what is saved in the end. */
class SoundDraftTest {
    private val rate = OwnSoundSignals.RATE
    private fun ms(v: Int) = OwnSoundSignals.ms(v)

    /** Six sounds, 200 ms long, half a second apart from 0.2 s on. */
    private fun recording(): FloatArray {
        val x = OwnSoundSignals.noise(3.5, rms = 0.001f)
        for (i in 0 until 6) OwnSoundSignals.burst(x, 200 + 500 * i, 200, 0.5f, 400.0 + 100 * i)
        return x
    }

    private val draft = SoundDraft.ofFiltered(Pcm(recording(), rate))
    private fun near(expected: Int, got: Int) = assertTrue("$got, not $expected", kotlin.math.abs(expected - got) <= ms(2))

    @Test
    fun `a band is just what is saved`() {
        assertEquals(6, draft.pieces.size)
        val e = draft.cuts[1]
        near(ms(695), e.start)
        near(ms(920), e.end)
        val p = draft.pieces[1]
        assertEquals(e.length, p.samples.size)
        assertArrayEquals(RecordingCleanup.taken(draft.audio!!, rate, e), p.samples, 0f)
    }

    @Test
    fun `an edge moves as far as the next sound and the shortest length let it`() {
        val longer = draft.moved(1, end = ms(1000))
        assertEquals(ms(1000), longer.cuts[1].end)
        assertEquals("the start stays", draft.cuts[1].start, longer.cuts[1].start)
        assertEquals(ms(1000) - draft.cuts[1].start, longer.pieces[1].samples.size)
        assertEquals("up to the next sound", draft.cuts[2].start, draft.moved(1, end = ms(3000)).cuts[1].end)
        assertEquals("down to the one before", draft.cuts[0].end, draft.moved(1, start = 0).cuts[1].start)
        assertEquals("never crossing", draft.minLength, draft.moved(1, start = ms(5000)).cuts[1].length)
        assertEquals(draft.minLength, draft.moved(1, end = 0).cuts[1].length)
        assertSame("nothing moved, nothing changed", draft, draft.moved(1))
    }

    @Test
    fun `a sound cut by hand is as long as its edges are apart, whatever the length chosen for the others`() {
        val d = draft.moved(1, end = ms(1150)).withLimit(LengthLimit.SHORT)
        assertEquals(ms(1150), d.cuts[1].end)
        assertTrue(d.pieces.indices.filter { it != 1 }.all { d.ms(it) <= 300 })
        val long = SoundDraft.uncut(Pcm(FloatArray(20 * rate) { 0.1f }, rate), filtered = true).added(Cut(0, rate), PieceGroup.LETTERS)
        assertEquals("the longest a phone plays", RecordingCleanup.MAX_PIECE_SAMPLES, long.moved(0, end = 20 * rate).cuts[0].length)
        val late = SoundDraft.uncut(Pcm(FloatArray(20 * rate) { 0.1f }, rate), filtered = true).added(Cut(19 * rate, 20 * rate), PieceGroup.LETTERS)
        assertEquals(RecordingCleanup.MAX_PIECE_SAMPLES, late.moved(0, start = 0).cuts[0].length)
        assertEquals(20 * rate, late.moved(0, start = 0).cuts[0].end)
    }

    @Test
    fun `split makes two on the same keys, join makes them one again`() {
        val at = ms(3 * 500 + 300)
        val two = draft.split(3, at)
        assertEquals(7, two.pieces.size)
        assertEquals(draft.cuts[3], Cut(two.cuts[3].start, two.cuts[4].end))
        assertEquals(at, two.cuts[3].end)
        assertEquals(at, two.cuts[4].start)
        assertEquals(listOf(draft.pieces[3].group, draft.pieces[3].group), two.pieces.subList(3, 5).map { it.group })
        val one = two.joined(3)
        assertEquals(draft.cuts, one.cuts)
        assertArrayEquals(draft.pieces[3].samples, one.pieces[3].samples, 0f)
        assertFalse("too near an edge", draft.canSplit(3, draft.cuts[3].start + 5))
        assertSame(draft, draft.split(3, draft.cuts[3].start + 5))
        assertFalse("the last has no next one", draft.canJoin(5))
        assertSame(draft, draft.joined(5))
        assertEquals("with the pause between them", draft.cuts[2].end - draft.cuts[1].start, draft.joined(1).cuts[1].length)
    }

    @Test
    fun `sounds too far apart are not joined into one no phone plays`() {
        val x = FloatArray(15 * rate) { 0.1f }
        val d = SoundDraft.uncut(Pcm(x, rate), filtered = true).added(Cut(0, rate), PieceGroup.LETTERS).added(Cut(14 * rate, 15 * rate), PieceGroup.LETTERS)
        assertEquals(2, d.pieces.size)
        assertFalse(d.canJoin(0))
    }

    @Test
    fun `starting from nothing, sounds are added where none is`() {
        val empty = SoundDraft.uncut(Pcm(recording(), rate), filtered = true)
        assertTrue(empty.pieces.isEmpty())
        assertEquals(Cut(0, empty.audio!!.size), empty.freeAt(ms(100)))
        val late = empty.added(Cut(ms(700), ms(900)), PieceGroup.SPACE)
        val both = late.added(Cut(ms(200), ms(400)), PieceGroup.LETTERS)
        assertEquals("in order", listOf(PieceGroup.LETTERS, PieceGroup.SPACE), both.pieces.map { it.group })
        assertEquals(Cut(ms(400), ms(700)), both.freeAt(ms(500)))
        assertNull("a sound is there", both.freeAt(ms(800)))
        assertSame("nor over one", both, both.added(Cut(ms(600), ms(800)), PieceGroup.LETTERS))
        assertEquals(1, both.indexAt(ms(800)))
        assertEquals(-1, both.indexAt(ms(500)))
    }

    @Test
    fun `no more sounds than a pack holds`() {
        var d = SoundDraft.uncut(Pcm(FloatArray(30 * rate) { 0.1f }, rate), filtered = true)
        for (i in 0 until 40) d = d.added(Cut(i * rate / 2, i * rate / 2 + rate / 4), PieceGroup.LETTERS)
        assertEquals(RecordingCleanup.MAX_PIECES, d.pieces.size)
        assertFalse(d.hasRoom)
        assertFalse(d.canSplit(0, rate / 8))
    }

    /** A draft a drag went through, and the one it ended at. */
    private fun afterDrag(): Pair<java.lang.ref.WeakReference<SoundDraft>, SoundDraft> {
        val x = FloatArray(rate) { if (it in ms(200) until ms(400)) 0.5f else 0f }
        val first = SoundDraft.uncut(Pcm(x, rate), filtered = true).added(Cut(ms(200), ms(400)), PieceGroup.LETTERS)
        val way = first.moved(0, end = ms(401))
        var last = way
        for (k in 2..20) last = last.moved(0, end = ms(400 + k))
        return java.lang.ref.WeakReference(way) to last
    }

    @Test
    fun `the drafts a drag went through are let go`() {
        val (way, last) = afterDrag()
        repeat(50) {
            if (way.get() == null) return@repeat
            System.gc()
            Thread.sleep(20)
        }
        assertNull("still held by the last one", way.get())
        assertEquals(ms(420) - ms(200), last.pieces[0].samples.size)
    }

    @Test
    fun `an edge finds the quiet place near it, and stays where there is none`() {
        val x = FloatArray(rate) { (0.5 * kotlin.math.sin(2 * Math.PI * 500 * it / rate)).toFloat() }
        for (i in ms(500) until ms(506)) x[i] = x[i] * 0.02f
        val spot = RecordingCleanup.quietSpot(x, rate, ms(495), ms(15))
        assertNotNull(spot)
        assertTrue("$spot", spot!! in ms(500)..ms(506))
        assertTrue("the sample nearest to nothing: ${x[spot]}", kotlin.math.abs(x[spot]) < 0.001f)
        assertNull("too far", RecordingCleanup.quietSpot(x, rate, ms(300), ms(15)))
        assertEquals("silent already", ms(300), RecordingCleanup.quietSpot(FloatArray(rate), rate, ms(300), ms(15)))
    }
}
