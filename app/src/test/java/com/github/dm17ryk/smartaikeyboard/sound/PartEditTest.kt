package com.github.dm17ryk.smartaikeyboard.sound

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Choosing the part of a sound (#702): its edges, the places cut out, undo, and what of it reaches the cutter. */
class PartEditTest {
    private val rate = 1000
    private fun s(v: Double) = (v * rate).toInt()
    private fun cut(a: Double, b: Double) = Cut(s(a), s(b))
    private val long = PartEdit.of(rate, s(272.0))

    @Test
    fun `a sound just opened is used whole, or its first minute`() {
        assertEquals(listOf(cut(0.0, 12.0)), PartEdit.of(rate, s(12.0)).parts)
        assertEquals(listOf(cut(0.0, 60.0)), long.parts)
        assertTrue(long.fits)
    }

    @Test
    fun `the edges stay in the sound and never cross`() {
        val part = long.withStart(s(12.4)).withEnd(s(47.9))
        assertEquals(cut(12.4, 47.9), part.parts.single())
        assertEquals(s(47.8), part.withStart(s(100.0)).start)
        assertEquals(s(12.5), part.withEnd(0).end)
        assertEquals(0, part.withStart(-5).start)
        assertEquals(s(272.0), part.withEnd(s(999.0)).end)
    }

    @Test
    fun `a part longer than a minute does not fit until it is shortened`() {
        val part = long.withEnd(s(72.0))
        assertFalse(part.fits)
        assertTrue(part.withStart(s(12.0)).fits)
    }

    @Test
    fun `cutting out takes the middle away, and the edges go back to the part kept`() {
        val kept = long.withStart(s(12.4)).withEnd(s(47.9)).keep()
        val one = kept.withStart(s(19.5)).withEnd(s(24.6)).cutOut()!!
        assertEquals(listOf(cut(12.4, 19.5), cut(24.6, 47.9)), one.parts)
        assertEquals(cut(12.4, 47.9), Cut(one.start, one.end))
        val two = one.withStart(s(36.2)).withEnd(s(41.0)).cutOut()!!
        assertEquals(listOf(cut(12.4, 19.5), cut(24.6, 36.2), cut(41.0, 47.9)), two.parts)
        assertEquals(s(25.6), two.length)
        assertEquals(one.parts, two.putBack(two.cutAt(s(40.0))!!).parts)
        assertNull(two.cutAt(s(30.0)))
    }

    @Test
    fun `cut-outs that touch become one, and one at an edge moves the edge`() {
        val a = long.withStart(s(10.0)).withEnd(s(20.0)).cutOut()!!
        val b = a.withStart(s(15.0)).withEnd(s(30.0)).cutOut()!!
        assertEquals(listOf(cut(10.0, 30.0)), b.cuts)
        val start = long.withEnd(s(12.0)).cutOut()!!
        assertEquals(cut(12.0, 60.0), Cut(start.start, start.end))
        assertEquals("what is cut out is not used when the edge is moved over it", listOf(cut(12.0, 60.0)), start.withStart(0).parts)
    }

    @Test
    fun `the part moves to another place of a long sound, as long as it was or as fits what is shown`() {
        val part = long.withStart(s(10.0)).withEnd(s(30.0))
        assertEquals(cut(190.0, 210.0), part.movedTo(s(200.0), s(49.5)).parts.single())
        assertEquals(cut(195.0, 205.0), part.movedTo(s(200.0), s(10.0)).parts.single())
        assertEquals("no further than the end", cut(252.0, 272.0), part.movedTo(s(271.0), s(49.5)).parts.single())
    }

    @Test
    fun `everything cannot be cut out`() = assertNull(long.cutOut())

    @Test
    fun `a file that is longer or shorter than it says`() {
        assertEquals("untouched: its first minute", listOf(cut(0.0, 60.0)), PartEdit.of(rate, s(3.5)).resized(s(272.0)).parts)
        val part = long.withStart(s(40.0)).withEnd(s(55.0))
        assertEquals(cut(40.0, 50.0), part.resized(s(50.0)).parts.single())
        assertEquals("the part began after the end", 100, part.resized(s(30.0)).length)
        assertEquals(part.parts, part.resized(s(300.0)).parts)
    }

    @Test
    fun `undo and redo go step by step, a drag being one`() {
        val h = EditHistory(long)
        for (at in listOf(5.0, 9.0, 12.4)) h.during(h.now.withStart(s(at)))
        h.done()
        h.step(h.now.withEnd(s(47.9)))
        h.step(h.now) // nothing changed: no step
        h.undo()
        assertEquals(s(60.0), h.now.end)
        assertEquals(s(12.4), h.now.start)
        h.undo()
        assertEquals(long, h.now)
        assertFalse(h.canUndo)
        h.redo()
        h.redo()
        assertEquals(cut(12.4, 47.9), h.now.parts.single())
        assertFalse(h.canRedo)
        h.undo()
        h.step(h.now.withStart(0))
        assertFalse("a new step forgets the undone ones", h.canRedo)
        h.onAll { it.resized(s(300.0)) }
        h.undo()
        assertEquals(s(300.0), h.now.total)
    }

    @Test
    fun `the used parts reach the cutter to the sample`() {
        val x = FloatArray(50_000) { (it % 9973) / 9973f }
        val source = MemorySource(x, rate)
        val edit = PartEdit.of(rate, x.size).withStart(1234).withEnd(5678).cutOut()!!
        val expected = x.copyOfRange(0, 1234) + x.copyOfRange(5678, x.size)
        assertArrayEquals(expected, source.gather(edit.parts)!!, 0f)
        assertArrayEquals("a part past the end is as long as the sound", x.copyOfRange(49_000, 50_000), source.gather(listOf(Cut(49_000, 60_000)))!!, 0f)
    }

    @Test
    fun `the pieces equal those of the same part as its own file`() {
        val x = OwnSoundSignals.noise(4.0, rms = 0.002f)
        listOf(300, 900, 1500, 2100, 2700, 3300).forEach { OwnSoundSignals.click(x, it, 0.6f, seed = it.toLong()) }
        val from = OwnSoundSignals.ms(600) + 7
        val to = OwnSoundSignals.ms(2400) + 3
        val part = PartEdit.of(OwnSoundSignals.RATE, x.size).withStart(from).withEnd(to)
        val chosen = SoundDraft.of(Pcm(MemorySource(x, OwnSoundSignals.RATE).gather(part.parts)!!, OwnSoundSignals.RATE))
        val own = SoundDraft.of(Pcm(x.copyOfRange(from, to), OwnSoundSignals.RATE))
        assertEquals(3, chosen.pieces.size)
        own.pieces.zip(chosen.pieces).forEach { (a, b) -> assertArrayEquals(a.samples, b.samples, 0f) }
    }
}
