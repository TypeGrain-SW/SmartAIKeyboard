package com.github.dm17ryk.smartaikeyboard.sound

import android.content.Context
import android.media.MediaFormat
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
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
