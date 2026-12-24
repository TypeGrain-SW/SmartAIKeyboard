package com.github.dm17ryk.smartaikeyboard.sound

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Cut finer, stray clicks left out and the most a pack takes (#696), on the sounds being made. */
@RunWith(RobolectricTestRunner::class) // a pack's manifest is JSON
class FinerDraftTest {
    @get:Rule val folder = TemporaryFolder()
    private val rate = OwnSoundSignals.RATE

    private fun ms(v: Int) = OwnSoundSignals.ms(v)

    /** Bursts of 150 ms, the k-th [at] ms; two of them 30 ms apart have no pause between them. */
    private fun recording(vararg at: Int, seconds: Double = at.max() / 1000.0 + 1): FloatArray =
        OwnSoundSignals.noise(seconds, rms = 0.0005f).also { x -> at.forEachIndexed { k, t -> OwnSoundSignals.burst(x, t, 150, 0.4f, 400.0 + 60 * k) } }

    private fun draft(x: FloatArray, limit: LengthLimit = LengthLimit.DEFAULT) = SoundDraft.of(Pcm(x, rate), limit)

    @Test
    fun `quick sounds are parted, and keys nobody chose are handed out again`() {
        val d = draft(recording(500, 680, 860, 1500, 1680, 2500))
        assertEquals(3, d.pieces.size)
        val finer = d.finer()
        assertFalse(finer.full)
        assertEquals(6, finer.draft.pieces.size)
        assertEquals(PieceGroup.handOut(6), finer.draft.pieces.map { it.group })
        assertEquals("the one that was whole is untouched", d.cuts.last(), finer.draft.cuts.last())
        finer.draft.cuts.zipWithNext { a, b -> assertTrue("$a $b", a.end <= b.start) }
        assertSame("a second time changes nothing", finer.draft, finer.draft.finer().draft)
    }

    @Test
    fun `one sound alone is parted, its parts on its keys`() {
        val d = draft(recording(500, 680, 1500, 1680, 2500)).withGroup(1, PieceGroup.ENTER)
        val finer = d.finer(only = 1).draft
        assertEquals(listOf(PieceGroup.LETTERS, PieceGroup.ENTER, PieceGroup.ENTER, PieceGroup.LETTERS), finer.pieces.map { it.group })
        assertEquals(d.cuts[0], finer.cuts[0])
        assertSame("nothing to part in the last", finer, finer.finer(only = 3).draft)
    }

    @Test
    fun `a sound longer than its limit is parted past it, one cut by hand only when it is the one asked for`() {
        val x = recording(500, 680, 860, 1040, 1220, 2500)
        val d = draft(x, LengthLimit.SHORT)
        assertTrue(d.cuts[0].length <= ms(300))
        assertEquals("all five, not only what the limit left", 6, d.finer().draft.pieces.size)
        val hand = draft(x).moved(0, end = d.cuts[0].start + ms(700))
        assertEquals(2, hand.finer().draft.pieces.size)
        val parts = hand.finer(only = 0).draft
        assertTrue("${parts.pieces.size}", parts.pieces.size > 3)
        assertTrue(parts.pieces.dropLast(1).all { it.byHand })
    }

    @Test
    fun `a recording without any pause is parted at its dips`() {
        val x = FloatArray(ms(180) * 8)
        for (k in 0 until 8) OwnSoundSignals.burst(x, 180 * k, 178, 0.4f, 500.0)
        val hiss = OwnSoundSignals.noise(x.size / rate.toDouble(), rms = 0.0002f)
        val d = SoundDraft.uncut(Pcm(FloatArray(x.size) { x[it] + hiss.getOrElse(it) { 0f } }, rate), filtered = true)
        assertSame("cut by hand from nothing: nothing to part", d, d.finer().draft)
        val whole = draft(FloatArray(3 * rate) { i ->
            val t = i % ms(200)
            val env = if (t < ms(170)) 1.0 else 0.08
            (0.4 * env * kotlin.math.sin(2 * Math.PI * 300 * i / rate)).toFloat()
        })
        assertTrue(whole.noPause)
        assertTrue("${whole.finer().draft.pieces.size}", whole.finer().draft.pieces.size >= 14)
    }

    @Test
    fun `without a pause too, the clearest dips are taken until a pack is full`() {
        // 28 sounds without a pause; the first six dips are shallower than all the others.
        val d = draft(FloatArray(28 * ms(200)) { i ->
            val env = if (i % ms(200) < ms(170)) 1.0 else if (i < 6 * ms(200)) 0.13 else 0.07
            (0.4 * env * kotlin.math.sin(2 * Math.PI * 300 * i / rate)).toFloat()
        })
        assertTrue(d.noPause)
        val finer = d.finer()
        assertTrue("not all was split, and that is told", finer.full)
        assertEquals(RecordingCleanup.MAX_PIECES, finer.draft.pieces.size)
        assertFalse("nothing of the recording is lost", finer.draft.limited)
        assertEquals("the last sound is there", 27 * 0.2, finer.draft.cuts.last().start / rate.toDouble(), 0.05)
    }

    @Test
    fun `no more is parted than a pack takes, and that is told`() {
        val at = (0 until 23).flatMap { listOf(500 + it * 600, 680 + it * 600) }.toIntArray()
        val d = draft(recording(*at))
        assertEquals(23, d.pieces.size)
        assertFalse(d.limited)
        val finer = d.finer()
        assertTrue(finer.full)
        assertEquals(RecordingCleanup.MAX_PIECES, finer.draft.pieces.size)
        assertEquals("none is lost", d.cuts.last(), finer.draft.cuts.last())
    }

    @Test
    fun `when not all can be parted, the clearest dips are taken until a pack is full`() {
        // Twenty sounds, the first of them seven in a row: six more would fit nowhere, four do.
        val at = (0 until 7).map { 500 + it * 180 } + (0 until 19).map { 2500 + it * 500 }
        val x = recording(*at.toIntArray())
        // One of the dips is not as deep as the others: it is the one to go without.
        OwnSoundSignals.burst(x, 500 + 2 * 180 + 145, 45, 0.035f, 900.0)
        val d = draft(x)
        assertEquals(20, d.pieces.size)
        val finer = d.finer()
        assertTrue(finer.full)
        assertEquals("every place is used", RecordingCleanup.MAX_PIECES, finer.draft.pieces.size)
        val ends = finer.draft.cuts.dropLast(19).dropLast(1).map { it.end / rate.toDouble() }
        assertTrue("not at the shallow one: $ends", ends.none { it in 0.99..1.05 })
        assertEquals("the others stay whole", d.cuts.drop(1), finer.draft.cuts.takeLast(19))
    }

    @Test
    fun `thirty sounds are too many, and that is told`() {
        val d = draft(recording(*IntArray(30) { 500 + 400 * it }))
        assertEquals(RecordingCleanup.MAX_PIECES, d.pieces.size)
        assertTrue(d.limited)
        assertFalse(draft(recording(*IntArray(24) { 500 + 400 * it })).limited)
        // A click after the last sound taken is in the part left out as a whole: only the one before is shown.
        val clicks = recording(*IntArray(30) { 700 + 400 * it }).also { x -> listOf(300, 700 + 400 * 26 + 270).forEach { OwnSoundSignals.burst(x, it, 9, 0.02f, 900.0) } }
        assertEquals(listOf(0.3), draft(clicks).leftOut.map { Math.round(it.cut!!.start * 10.0 / rate) / 10.0 })
    }

    /** Six sounds with a stray click of 9 ms before the first. */
    private fun withClick(): FloatArray = recording(800, 1300, 1800, 2300, 2800, 3300).also { OwnSoundSignals.burst(it, 300, 9, 0.02f, 900.0) }

    @Test
    fun `a stray click is left out, not among the sounds saved, and can be taken back`() {
        val d = draft(withClick())
        assertEquals(6, d.pieces.size)
        assertEquals(PieceGroup.handOut(6), d.pieces.map { it.group })
        val click = d.leftOut.single()
        assertTrue(click.samples.isNotEmpty())
        assertEquals(0.3, click.cut!!.start / rate.toDouble(), 0.01)
        val back = d.takenBack(click)
        assertEquals(7, back.pieces.size)
        assertEquals(click.extent, back.cuts[0])
        assertTrue(back.leftOut.isEmpty())
        assertFalse("a step of its own", back.sameAs(d))
        assertEquals("the limit chosen anew keeps it left out", 1, d.withLimit(LengthLimit.SHORT).leftOut.size)
        assertTrue("a sound made in its place takes it", d.added(Cut(ms(250), ms(400)), PieceGroup.LETTERS).leftOut.isEmpty())
    }

    @Test
    fun `an edge dragged over a click and back loses nothing`() {
        val d = draft(withClick())
        val over = d.moved(0, start = ms(200))
        assertTrue("it is within the sound", over.leftOut.isEmpty())
        val back = over.moved(0, start = d.cuts[0].start)
        assertEquals(d.leftOut.map { it.extent }, back.leftOut.map { it.extent })
        assertTrue("no step", back.sameAs(d))
        assertEquals("the sound over it gone, it is left out again", 1, over.without(0).leftOut.size)
        assertTrue("cut anew, it is still within the sound", over.withLimit(LengthLimit.SHORT).leftOut.isEmpty())
        assertEquals("taken back, it is a sound for good", 0, d.takenBack(d.leftOut[0]).without(0).leftOut.size)
    }

    @Test
    fun `a click under a sound follows the length chosen meanwhile`() {
        // Sounds of 1.5 s, and a click long enough for the shortest length to cut it.
        val x = OwnSoundSignals.noise(14.0, rms = 0.0005f)
        OwnSoundSignals.burst(x, 300, 400, 0.02f, 900.0)
        for (i in 0 until 6) OwnSoundSignals.burst(x, 1500 + 2000 * i, 1500, 0.4f, 400.0)
        val d = draft(x, LengthLimit.WHOLE)
        val short = d.withLimit(LengthLimit.SHORT).leftOut.single().extent!!
        assertTrue("$short", short.length < d.leftOut.single().extent!!.length)
        val over = d.moved(0, start = ms(350))
        assertTrue(over.leftOut.isEmpty())
        assertEquals(short, over.withLimit(LengthLimit.SHORT).without(0).leftOut.single().extent)
    }

    @Test
    fun `without a stray click the cut is what it always was`() {
        for (x in listOf(recording(500, 900, 1400, 2000, 2600), recording(500, 680, 1500), recording(*IntArray(30) { 500 + 400 * it }))) {
            val d = draft(x)
            val high = RecordingCleanup.highPassed(Pcm(x, rate))
            val before = RecordingCleanup.pieces(RecordingCleanup.noiseGate(high, rate), rate, RecordingCleanup.findCuts(high, rate), LengthLimit.DEFAULT)
            assertTrue(d.leftOut.isEmpty())
            assertEquals(before.size, d.pieces.size)
            before.zip(d.pieces) { a, b -> assertArrayEquals(a, b.samples, 0f) }
        }
    }

    @Test
    fun `packs saved earlier stay as they are, byte for byte, whatever is cut and saved after`() {
        val root = folder.root
        fun save(id: String, d: SoundDraft) = UserPacks.write(root, id, d.name, d.rate, d.pieces.map { it.samples to it.group })!!
        fun files(id: String) = File(root, id).listFiles()!!.associate { it.name to it.readBytes().toList() }
        save("mine_1", draft(withClick()))
        val first = files("mine_1")
        save("mine_2", draft(withClick()).finer().draft.let { it.takenBack(it.leftOut[0]) })
        assertEquals("another pack", first, files("mine_1"))
        // Opened to edit and saved again with nothing changed: the same sounds, to the byte.
        val (r, pieces) = UserPacks.pieces(root, "mine_1")!!
        val edited = SoundDraft.ofSaved("mine_1", null, r, pieces)
        assertSame("a saved pack has no recording to cut finer", edited, edited.finer().draft)
        save("mine_1", edited)
        assertEquals(first.filterKeys { it.endsWith(".wav") }, files("mine_1").filterKeys { it.endsWith(".wav") })
    }

    /**
     * By hand: counts how the WAV files (16-bit) in the folder named by the environment's CUT_FILES are cut. It prints
     * counts only, no names and no sound, and keeps nothing.
     */
    @Test
    fun `count the cuts of the files in a folder`() {
        val files = System.getenv("CUT_FILES")?.let(::File)?.listFiles { f -> f.name.endsWith(".wav", ignoreCase = true) }?.sortedBy { it.name }
        assumeTrue("no folder given", files != null)
        println("#696 file: seconds | cut at pauses, left out, too many | cut finer, not all split")
        files!!.forEachIndexed { i, f ->
            val pcm = Wav.decode(f.readBytes())!!
            val d = SoundDraft.of(pcm)
            val finer = d.finer()
            println("  %2d: %5.1f s | %2d, %d, %-5s | %2d, %s".format(i + 1, pcm.samples.size.toDouble() / pcm.rate, d.pieces.size, d.leftOut.size, d.limited, finer.draft.pieces.size, finer.full))
        }
    }
}
