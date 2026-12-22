package com.github.dm17ryk.smartaikeyboard.sound

import android.content.Context
import android.media.MediaFormat
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowMediaExtractor
import org.robolectric.shadows.util.DataSource

/**
 * Which track of a picked file is read (#701), and at which rate. The samples themselves need a phone's decoders: the
 * test of the same name under androidTest reads parts of every format on a device.
 */
@RunWith(RobolectricTestRunner::class)
class TrackReaderTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the first sound track is taken, also after the picture and with several of them`() {
        assertEquals(0, TrackReader.soundTrack(listOf("audio/mpeg")))
        assertEquals(1, TrackReader.soundTrack(listOf("video/avc", "audio/mp4a-latm")))
        assertEquals(2, TrackReader.soundTrack(listOf("video/x-vnd.on2.vp9", null, "audio/opus", "audio/vorbis", "text/vtt")))
        assertNull(TrackReader.soundTrack(listOf("video/avc", "application/meta")))
        assertNull(TrackReader.soundTrack(emptyList()))
    }

    @Test
    fun `a video without a sound track is told from a file that cannot be read`() {
        val silent = Uri.parse("content://test/silent.mp4")
        ShadowMediaExtractor.addTrack(
            DataSource.toDataSource(app, silent, null), MediaFormat.createVideoFormat("video/avc", 320, 240), ByteArray(16),
        )
        assertThrows(NoSoundTrackException::class.java) { TrackReader(app, silent).rate() }
    }

    @Test
    fun `a damaged video, opened but with no track at all, cannot be read`() {
        // As Android opens an mp4 cut off before its index: no error, and no tracks.
        val reader = TrackReader(app, Uri.parse("content://test/cut_off.mp4"))
        assertNull(reader.rate())
        assertEquals(false, reader.read(0) { _, _ -> true })
    }

    @Test
    fun `a sound track that does not say its rate cannot be read, and nothing fails on it`() {
        val odd = Uri.parse("content://test/odd.mp3")
        val format = MediaFormat().apply { setString(MediaFormat.KEY_MIME, "audio/mpeg") }
        ShadowMediaExtractor.addTrack(DataSource.toDataSource(app, odd, null), format, ByteArray(16))
        assertNull(TrackReader(app, odd).rate())
        assertEquals(false, TrackReader(app, odd).read(0) { _, _ -> true })
    }

    @Test
    fun `a rate that changes on the way ends the reading`() {
        TrackReader.sameRate(44_100, 44_100)
        assertThrows(IllegalStateException::class.java) { TrackReader.sameRate(44_100, 48_000) }
    }

    @Test
    fun `channels are mixed to their mean, at full loudness too`() {
        val out = FloatArray(4)
        TrackReader.mono(shortArrayOf(16384, 0, -32768, -32768, 32767, -32767, 32767, 32767), 4, 2, out)
        assertArrayEquals(floatArrayOf(0.25f, -1f, 0f, 32767 / 32768f), out, 1e-6f)
        TrackReader.mono(shortArrayOf(8192, -16384), 2, 1, out)
        assertArrayEquals(floatArrayOf(0.25f, -0.5f), out.copyOf(2), 0f)
        TrackReader.mono(floatArrayOf(0.5f, 0f, 0.25f, 1.5f, 1.5f, 1.5f), 2, 3, out)
        assertArrayEquals(floatArrayOf(0.25f, 1.5f), out.copyOf(2), 1e-6f)
    }

    @Test
    fun `parts are taken out of a sound to the sample, however its pieces fall`() {
        val x = FloatArray(100) { it.toFloat() }
        val parts = listOf(Cut(3, 5), Cut(6, 7), Cut(20, 45), Cut(90, 100))
        val expected = parts.flatMap { it.start until it.end }.map { it.toFloat() }
        for (size in listOf(1, 7, 10, 64, 100)) {
            val got = mutableListOf<Float>()
            val taker = PartTaker(parts) { p, n -> got.addAll(p.take(n)) }
            var at = 0
            while (at < 100) {
                val n = minOf(size, 100 - at)
                if (!taker.take(x.copyOfRange(at, at + n), n, at)) break
                at += n
            }
            assertEquals("pieces of $size", expected, got)
            assertArrayEquals(expected.toFloatArray(), MemorySource(x, 1000).gather(parts), 0f)
        }
    }

    @Test
    fun `what is left to take begins with the next sample to come, and a stop is heeded`() {
        val x = FloatArray(30)
        val taker = PartTaker(listOf(Cut(5, 25), Cut(40, 50))) { _, _ -> true }
        assertEquals(true, taker.take(x, 10, 0))
        assertEquals(listOf(Cut(10, 25), Cut(40, 50)), taker.left())
        assertEquals(true, taker.take(x, 30, 10))
        assertEquals(1 to 40, taker.part to taker.next)
        assertEquals(false, PartTaker(listOf(Cut(0, 25))) { _, _ -> false }.take(x, 10, 0))
    }

    @Test
    fun `a sound louder than full is played at full, not turned over`() {
        assertEquals(listOf(32767, 32767, -32767, 0), listOf(1f, 1.5f, -3f, 0f).map { PartPlayer.pcm16(it).toInt() })
    }

    @Test
    fun `at 48 kHz or less every sample is kept`() {
        val x = FloatArray(10) { it / 10f }
        val means = TrackReader.Means(TrackReader.factor(44_100))
        assertEquals(10, means.take(x, 10))
        assertArrayEquals(x, means.samples, 0f)
    }

    @Test
    fun `a high rate is taken down by a whole factor to 48 kHz at most`() {
        val kept = listOf(44_100, 48_000, 192_000, 96_000, 88_200, 64_000, 8_000).associateWith { it / TrackReader.factor(it) }
        assertEquals(mapOf(44_100 to 44_100, 48_000 to 48_000, 192_000 to 48_000, 96_000 to 48_000, 88_200 to 44_100, 64_000 to 32_000, 8_000 to 8_000), kept)
    }

    @Test
    fun `each sample at the lower rate is the mean of its own, however the pieces fall`() {
        val x = FloatArray(40) { it.toFloat() }
        for (pieces in listOf(listOf(40), listOf(3, 1, 7, 29), List(40) { 1 })) {
            val means = TrackReader.Means(4)
            val got = mutableListOf<Float>()
            var at = 0
            for (n in pieces) {
                val m = means.take(x.copyOfRange(at, at + n), n)
                at += n
                for (i in 0 until m) got += means.samples[i]
            }
            assertEquals(List(10) { 4f * it + 1.5f }, got)
        }
    }
}
