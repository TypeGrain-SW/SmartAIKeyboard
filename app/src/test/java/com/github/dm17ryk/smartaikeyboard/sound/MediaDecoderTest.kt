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

/** Which track of a picked file is read (#701): the first with sound, never a video's picture. */
@RunWith(RobolectricTestRunner::class)
class MediaDecoderTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the first sound track is taken, also after the picture and with several of them`() {
        assertEquals(0, MediaDecoder.soundTrack(listOf("audio/mpeg")))
        assertEquals(1, MediaDecoder.soundTrack(listOf("video/avc", "audio/mp4a-latm")))
        assertEquals(2, MediaDecoder.soundTrack(listOf("video/x-vnd.on2.vp9", null, "audio/opus", "audio/vorbis", "text/vtt")))
        assertNull(MediaDecoder.soundTrack(listOf("video/avc", "application/meta")))
        assertNull(MediaDecoder.soundTrack(emptyList()))
    }

    @Test
    fun `a video without a sound track is told from a file that cannot be read`() {
        val silent = Uri.parse("content://test/silent.mp4")
        ShadowMediaExtractor.addTrack(
            DataSource.toDataSource(app, silent, null), MediaFormat.createVideoFormat("video/avc", 320, 240), ByteArray(16),
        )
        assertThrows(NoSoundTrackException::class.java) { MediaDecoder.decode(app, silent, 60) }
    }

    @Test
    fun `a damaged video, opened but with no track at all, cannot be read`() {
        // As Android opens an mp4 cut off before its index: no error, and no tracks.
        assertNull(MediaDecoder.decode(app, Uri.parse("content://test/cut_off.mp4"), 60))
    }
}
