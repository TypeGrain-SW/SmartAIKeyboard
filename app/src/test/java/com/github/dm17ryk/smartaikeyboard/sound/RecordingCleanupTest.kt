package com.github.dm17ryk.smartaikeyboard.sound

import com.github.dm17ryk.smartaikeyboard.sound.OwnSoundSignals.RATE
import com.github.dm17ryk.smartaikeyboard.sound.OwnSoundSignals.burst
import com.github.dm17ryk.smartaikeyboard.sound.OwnSoundSignals.click
import com.github.dm17ryk.smartaikeyboard.sound.OwnSoundSignals.ms
import com.github.dm17ryk.smartaikeyboard.sound.OwnSoundSignals.noise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

/**
 * The cleaning and cutting of the user's own sounds (#542), on made-up recordings whose sounds are known
 * to the sample: the cuts, the noise gate, the loudness, the length limit and the fallback when no pause
 * is found.
 */
class RecordingCleanupTest {

    /** Six sounds of different pitch, length and loudness, with pauses, over a quiet hiss. */
    private val sounds = listOf(
        Triple(150, 40, 0.5f), Triple(420, 90, 0.2f), Triple(700, 25, 0.6f),
        Triple(980, 120, 0.3f), Triple(1300, 60, 0.15f), Triple(1600, 70, 0.4f),
    )
    private val pitches = listOf(1000.0, 500.0, 2000.0, 750.0, 3000.0, 1200.0)

    private fun recording(): Pcm {
        val x = noise(2.0, rms = 0.003f)
        sounds.forEachIndexed { i, (start, len, amp) -> burst(x, start, len, amp, pitches[i]) }
        return Pcm(x, RATE)
    }

    @Test
    fun `cutting finds each sound, its start and end within 5 ms`() {
        val cuts = RecordingCleanup.findCuts(RecordingCleanup.highPassed(recording()), RATE)
        assertEquals(cuts.toString(), sounds.size, cuts.size)
        sounds.forEachIndexed { i, (start, len, _) ->
            val c = cuts[i]
            assertTrue("sound $i starts at ${c.start}, not ${ms(start)}", abs(c.start - ms(start)) <= ms(5))
            assertTrue("sound $i ends at ${c.end}, not ${ms(start + len)}", abs(c.end - ms(start + len)) <= ms(5))
        }
    }

    @Test
    fun `a recording is cut and handed out in order, letters first, then Space, Enter and Delete`() {
        val draft = SoundDraft.of(recording())
        assertEquals(false, draft.noPause)
        assertEquals(
            listOf(PieceGroup.LETTERS, PieceGroup.LETTERS, PieceGroup.LETTERS, PieceGroup.SPACE, PieceGroup.ENTER, PieceGroup.DELETE),
            draft.pieces.map { it.group },
        )
        // Few sounds are all letters: the other keys play a letter's.
        assertEquals(List(4) { PieceGroup.LETTERS }, PieceGroup.handOut(4))
    }

    @Test
    fun `each sound keeps a few ms before it and fades out at its end`() {
        val draft = SoundDraft.of(recording())
        val first = draft.pieces[0].samples
        val pre = ms(RecordingCleanup.PRE_ROLL_MS)
        // The pre-roll is quiet; the sound comes right after it.
        assertTrue(RecordingCleanup.rms(first, 0, pre - ms(1)) < 0.05f * RecordingCleanup.rms(first, pre + ms(2), pre + ms(30)))
        assertEquals(0f, first.last(), 1e-3f)
        assertEquals(0f, first.first(), 1e-3f)
        // 40 ms of sound, plus its pre-roll and tail.
        val expected = ms(40 + RecordingCleanup.PRE_ROLL_MS + RecordingCleanup.TAIL_MS)
        assertTrue("${first.size} samples", abs(first.size - expected) <= ms(5))
    }

    @Test
    fun `the noise gate lowers the noise floor and keeps the clicks' peaks`() {
        val x = noise(2.0, rms = 0.01f)
        val clicks = listOf(300, 900, 1500)
        clicks.forEachIndexed { i, at -> click(x, at, 0.8f, seed = i.toLong()) }
        val gated = RecordingCleanup.noiseGate(x, RATE)
        // Noise alone, well away from the clicks.
        val quiet = ms(1100) until ms(1400)
        val before = RecordingCleanup.rms(x, quiet.first, quiet.last)
        val after = RecordingCleanup.rms(gated, quiet.first, quiet.last)
        assertTrue("noise from $before to $after", db(after / before) < -12)
        for (at in clicks) {
            val range = ms(at) until ms(at + 15)
            val peakBefore = range.maxOf { abs(x[it]) }
            val peakAfter = range.maxOf { abs(gated[it]) }
            assertTrue("click at $at ms: peak $peakBefore became $peakAfter", peakAfter > 0.85f * peakBefore)
        }
    }

    @Test
    fun `a sound over silence, with no noise to lower, passes the gate unchanged`() {
        val x = FloatArray(RATE)
        burst(x, 400, 200, 0.3f, 440.0)
        val gated = RecordingCleanup.noiseGate(x, RATE)
        val worst = (ms(300) until ms(700)).maxOf { abs(gated[it] - x[it]) }
        assertTrue("off by $worst", worst < 3e-3f)
    }

    @Test
    fun `levelling brings soft and hard sounds to the same loudness`() {
        val x = noise(1.5, rms = 0.001f)
        val amps = listOf(0.05f, 0.2f, 0.6f)
        amps.forEachIndexed { i, a -> burst(x, 200 + 400 * i, 80, a) }
        val draft = SoundDraft.of(Pcm(x, RATE))
        assertEquals(3, draft.pieces.size)
        val loud = draft.pieces.map { RecordingCleanup.loudness(it.samples, RATE) }
        loud.forEach { assertEquals("loudness $loud", 0.0, db(it / RecordingCleanup.TARGET_LOUDNESS), 0.5) }
        // The input was 21 dB apart.
        assertTrue(db(amps.last() / amps.first()) > 20)
    }

    @Test
    fun `a loud sound is turned down to keep its peak, a silent one is not raised`() {
        val p = FloatArray(ms(50)) { if (it == 100) 1f else 0.001f }
        RecordingCleanup.level(p, RATE)
        assertTrue(p.maxOf { abs(it) } <= RecordingCleanup.MAX_PEAK + 1e-6f)
        val silent = FloatArray(ms(50))
        RecordingCleanup.level(silent, RATE)
        assertTrue(silent.all { it == 0f })
    }

    @Test
    fun `a long sound is cut to the length chosen, with a fade at the end`() {
        val x = noise(2.0, rms = 0.001f)
        burst(x, 300, 900, 0.4f)
        val whole = SoundDraft.of(Pcm(x, RATE), LengthLimit.WHOLE)
        assertEquals(1, whole.pieces.size)
        assertTrue(whole.ms(0) in 900..960)
        val short = whole.withLimit(LengthLimit.SHORT)
        assertEquals(300, short.ms(0))
        assertEquals(0f, short.pieces[0].samples.last(), 1e-3f)
        assertEquals(600, short.withLimit(LengthLimit.MEDIUM).ms(0))
        assertEquals(whole.pieces[0].group, short.pieces[0].group)
    }

    @Test
    fun `a long isolated sound is capped under SoundPool's decoded size limit, whole included`() {
        val x = noise(30.0, rms = 0.001f)
        burst(x, 2000, 20_000, 0.4f)
        val draft = SoundDraft.of(Pcm(x, RATE), LengthLimit.WHOLE)
        assertEquals(1, draft.pieces.size)
        val samples = draft.pieces[0].samples
        assertEquals(RecordingCleanup.MAX_PIECE_SAMPLES, samples.size)
        // The preview plays these samples; the saved file holds the same ones, and is under SoundPool's 1 MB.
        val wav = Wav.encode(samples, RATE)
        assertTrue("${wav.size} bytes", wav.size - 44 <= 900_000)
        val back = Wav.decode(wav)!!
        assertEquals(RATE, back.rate)
        assertEquals(samples.size, back.samples.size)
        assertEquals(0f, back.samples.last(), 1e-3f)
        // Every limit stays under the cap.
        LengthLimit.entries.forEach { assertTrue(draft.withLimit(it).pieces[0].samples.size <= RecordingCleanup.MAX_PIECE_SAMPLES) }
    }

    @Test
    fun `no pause means no sounds, and the even cut is offered instead`() {
        // A sound all the way through: a hum that swells a little but never stops.
        val x = FloatArray(2 * RATE) { (0.3 * (1 + 0.3 * sin(2 * PI * 3 * it / RATE)) * sin(2 * PI * 600 * it / RATE)).toFloat() }
        assertEquals(emptyList<Cut>(), RecordingCleanup.findCuts(x, RATE))
        val draft = SoundDraft.of(Pcm(x, RATE))
        assertTrue(draft.noPause)
        assertTrue(draft.pieces.isEmpty())
        val even = draft.cutEvenly()
        assertEquals(false, even.noPause)
        assertEquals(RecordingCleanup.evenCount(x.size, RATE), even.pieces.size)
        assertEquals(6, even.pieces.size) // 2 s at one sound per 300 ms
        val lengths = even.cuts.map { it.length }
        assertTrue(lengths.toString(), lengths.max() - lengths.min() <= 1)
        assertEquals(PieceGroup.handOut(6), even.pieces.map { it.group })
    }

    @Test
    fun `steady noise alone, or silence, has no sounds`() {
        assertEquals(emptyList<Cut>(), RecordingCleanup.findCuts(noise(1.0, 0.05f), RATE))
        assertEquals(emptyList<Cut>(), RecordingCleanup.findCuts(FloatArray(RATE), RATE))
        assertTrue(RecordingCleanup.evenCuts(FloatArray(RATE), RATE).isEmpty())
    }

    @Test
    fun `sounds closer than a pause are one, and at most 24 are kept`() {
        val x = noise(1.0, rms = 0.002f)
        // Two clacks 40 ms apart: one key.
        burst(x, 200, 20, 0.5f)
        burst(x, 260, 20, 0.5f)
        assertEquals(1, RecordingCleanup.findCuts(x, RATE).size)
        val many = noise(8.0, rms = 0.002f)
        for (i in 0 until 30) burst(many, 100 + i * 250, 30, 0.4f)
        assertEquals(RecordingCleanup.MAX_PIECES, RecordingCleanup.findCuts(many, RATE).size)
    }

    @Test
    fun `at most 60 s of a recording is used`() {
        val long = Pcm(FloatArray(RATE * 61), RATE)
        assertEquals(RATE * RecordingCleanup.MAX_SECONDS, RecordingCleanup.highPassed(long).size)
    }

    @Test
    fun `the high-pass takes out rumble below 80 Hz and keeps a click's body`() {
        val rumble = FloatArray(RATE) { (0.5 * sin(2 * PI * 20 * it / RATE)).toFloat() }
        val out = RecordingCleanup.highPassed(Pcm(rumble, RATE))
        assertTrue(db(RecordingCleanup.rms(out, ms(200), ms(900)) / RecordingCleanup.rms(rumble, ms(200), ms(900))) < -20)
        val tone = FloatArray(RATE) { (0.5 * sin(2 * PI * 1000 * it / RATE)).toFloat() }
        val kept = RecordingCleanup.highPassed(Pcm(tone, RATE))
        assertEquals(0.0, db(RecordingCleanup.rms(kept, ms(200), ms(900)) / RecordingCleanup.rms(tone, ms(200), ms(900))), 0.2)
    }

    @Test
    fun `the FFT goes there and back`() {
        val r = java.util.Random(1)
        val re = DoubleArray(256) { r.nextGaussian() }
        val im = DoubleArray(256)
        val copy = re.copyOf()
        Fft.transform(re, im)
        Fft.transform(re, im, inverse = true)
        re.indices.forEach { assertEquals(copy[it], re[it], 1e-9) }
        // A sine of 8 cycles has its energy in bin 8.
        val sine = DoubleArray(64) { sin(2 * PI * 8 * it / 64) }
        val zero = DoubleArray(64)
        Fft.transform(sine, zero)
        assertEquals(32.0, kotlin.math.hypot(sine[8], zero[8]), 1e-9)
        assertEquals(0.0, kotlin.math.hypot(sine[5], zero[5]), 1e-9)
    }

    /** Ten key sounds, 400 ms apart from 400 ms on, between the microphone's click at 20 ms and a tap on Stop at [stopMs]. */
    private fun taken(stopMs: Int, vararg extra: Int): Recording {
        val x = noise((stopMs + 150) / 1000.0, rms = 0.002f)
        click(x, 20, 0.7f, seed = 1)
        for (i in 0 until 10) click(x, 400 + 400 * i, 0.5f, seed = 10L + i)
        extra.forEach { click(x, it, 0.5f, seed = it.toLong()) }
        // The finger is heard just before the screen reports it, and again as it lifts.
        click(x, stopMs - 15, 0.6f, seed = 2)
        click(x, stopMs + 100, 0.3f, seed = 3)
        return Recording(Pcm(x, RATE), stopAt = ms(stopMs))
    }

    @Test
    fun `the microphone's click and the tap on Stop are no sounds, the ten between them are`() {
        val recording = taken(stopMs = 4600)
        val draft = SoundDraft.ofRecording(recording)!!
        assertEquals(List(7) { PieceGroup.LETTERS } + listOf(PieceGroup.SPACE, PieceGroup.ENTER, PieceGroup.DELETE), draft.pieces.map { it.group })
        draft.cuts.forEachIndexed { i, c ->
            val at = 400 + 400 * i - RecordingCleanup.START_MS
            assertTrue("sound $i starts at ${c.start}, not ${ms(at)}", abs(c.start - ms(at)) <= ms(5))
        }
        // The same sound as a picked file is used whole: the microphone, the tap and the lift count.
        assertEquals(13, SoundDraft.of(recording.pcm).pieces.size)
    }

    @Test
    fun `a sound close to either end of a recording is kept`() {
        // 60 ms after the part left out at the start; 120 ms before the finger touched Stop.
        val draft = SoundDraft.ofRecording(taken(stopMs = 4600, 210, 4480))!!
        assertEquals(12, draft.pieces.size)
        assertTrue(abs(draft.cuts.first().start - ms(210 - RecordingCleanup.START_MS)) <= ms(5))
        assertTrue(abs(draft.cuts.last().start - ms(4480 - RecordingCleanup.START_MS)) <= ms(5))
        // One still sounding at the touch loses only its end.
        val x = noise(2.0, rms = 0.002f)
        burst(x, 1000, 600, 0.4f)
        val long = SoundDraft.ofRecording(Recording(Pcm(x, RATE), stopAt = ms(1400)))!!
        assertEquals(1, long.pieces.size)
        assertTrue("${long.cuts[0].length}", abs(long.cuts[0].length - ms(400 - RecordingCleanup.STOP_LEAD_MS)) <= ms(5))
    }

    @Test
    fun `a recording that no finger ended keeps its end`() {
        val x = noise(1.0, rms = 0.002f)
        click(x, 500, 0.5f)
        click(x, 960, 0.5f)
        assertEquals(2, SoundDraft.ofRecording(Recording(Pcm(x, RATE)))!!.pieces.size)
    }

    @Test
    fun `with nothing played, a recording has no sounds, not one to cut evenly`() {
        val x = noise(3.0, rms = 0.002f)
        click(x, 5, 0.7f)
        click(x, 2900, 0.6f)
        assertEquals(null, SoundDraft.ofRecording(Recording(Pcm(x, RATE), stopAt = ms(2910))))
        // Silence, and one shorter than what is left out.
        assertEquals(null, SoundDraft.ofRecording(Recording(Pcm(FloatArray(RATE), RATE), stopAt = RATE)))
        assertEquals(null, SoundDraft.ofRecording(Recording(Pcm(x.copyOf(ms(100)), RATE), stopAt = ms(60))))
        // A hum was played: it is there, only with no pause.
        val hum = FloatArray(2 * RATE) { (0.3 * sin(2 * PI * 600 * it / RATE)).toFloat() }
        assertTrue(SoundDraft.ofRecording(Recording(Pcm(hum, RATE), stopAt = 2 * RATE))!!.noPause)
    }

    @Test
    fun `quiet taps of a weak microphone are sounds, the room's noise alone is not`() {
        // Clicks far under the peak a recording with nothing in it may have, but clear of their noise.
        val x = noise(4.6, rms = 0.0002f)
        for (i in 0 until 10) click(x, 400 + 400 * i, 0.01f, seed = 10L + i)
        assertTrue(x.maxOf { abs(it) } < RecordingCleanup.NOTHING_PEAK)
        val draft = SoundDraft.ofRecording(Recording(Pcm(x, RATE)))!!
        assertEquals(10, draft.pieces.size)
        assertTrue("raised to be heard", draft.pieces.all { p -> RecordingCleanup.loudness(p.samples, RATE) > 0.05f })
        assertEquals(null, SoundDraft.ofRecording(Recording(Pcm(noise(4.6, rms = 0.0002f), RATE))))
        assertEquals(null, SoundDraft.ofRecording(Recording(Pcm(noise(4.6, rms = 0.003f), RATE))))
    }

    @Test
    fun `near-silence with stretches of exact zeros has no sounds, whatever their share (#683)`() {
        // As the emulator's microphone: a few steps of 16-bit audio (-77 dBFS), then exact zeros.
        for (zeros in listOf(0.1, 0.2, 0.5, 0.9)) {
            val x = nearSilence(15.0) { t -> t >= 1 - zeros }
            assertEquals("zeros in the last ${zeros * 100} %", null, SoundDraft.ofRecording(Recording(Pcm(x, RATE))))
        }
        // The same in turns, 300 ms each.
        val x = nearSilence(6.0) { t -> (t * 20).toInt() % 2 == 1 }
        assertEquals(null, SoundDraft.ofRecording(Recording(Pcm(x, RATE))))
        assertEquals(emptyList<Cut>(), RecordingCleanup.findCuts(x, RATE))
    }

    @Test
    fun `quiet taps over near-silence with stretches of exact zeros are found, and only they are (#683)`() {
        val x = nearSilence(6.0) { t -> (t * 20).toInt() % 2 == 1 }
        for (i in 0 until 10) click(x, 400 + 400 * i, 0.01f, seed = 10L + i)
        assertEquals(10, SoundDraft.ofRecording(Recording(Pcm(x, RATE)))!!.pieces.size)
    }

    /** [seconds] of noise a few steps of 16-bit audio high, as a microphone gives it, exact zeros where [zeroAt] (0 to 1 of its length). */
    private fun nearSilence(seconds: Double, zeroAt: (Double) -> Boolean): FloatArray {
        val x = noise(seconds, rms = 1.33e-4f)
        return FloatArray(x.size) { i -> if (zeroAt(i.toDouble() / x.size)) 0f else Math.round(x[i] * 32768f) / 32768f }
    }

    @Test
    fun `the microphone's constant offset makes no click where the start is left out`() {
        val x = noise(2.0, rms = 0.002f)
        for (i in x.indices) x[i] += 0.1f
        click(x, 1000, 0.5f)
        val draft = SoundDraft.ofRecording(Recording(Pcm(x, RATE)))!!
        assertEquals(1, draft.pieces.size)
        assertTrue(abs(draft.cuts[0].start - ms(1000 - RecordingCleanup.START_MS)) <= ms(5))
    }

    @Test
    fun `the touch on Stop is found in the recording by its time`() {
        assertEquals(RATE, SoundRecorder.sampleAt(time = 5_000, readAt = 5_000, size = RATE, rate = RATE))
        assertEquals(RATE - ms(120), SoundRecorder.sampleAt(time = 4_880, readAt = 5_000, size = RATE, rate = RATE))
        // Touched after the last read, or before the recording: at its ends.
        assertEquals(RATE, SoundRecorder.sampleAt(time = 5_040, readAt = 5_000, size = RATE, rate = RATE))
        assertEquals(0, SoundRecorder.sampleAt(time = 1_000, readAt = 5_000, size = RATE, rate = RATE))
    }

    private fun db(ratio: Float): Double = 20 * log10(ratio.toDouble())
}
