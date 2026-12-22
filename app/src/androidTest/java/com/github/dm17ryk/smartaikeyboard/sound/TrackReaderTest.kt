package com.github.dm17ryk.smartaikeyboard.sound

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * A part of a file is the same samples whether the file is read from its start or from the part on (#702), with the
 * phone's own decoders. The files hold 6 s of a sound that never repeats, so a part taken one sample off is seen.
 */
@RunWith(AndroidJUnit4::class)
class TrackReaderTest {
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val test: Context = InstrumentationRegistry.getInstrumentation().context

    @Test fun m4a() = check("jump.m4a")
    @Test fun mp3() = check("jump.mp3")
    @Test fun mp3WithoutItsTable() = check("jump_no_table.mp3")
    @Test fun ogg() = check("jump.ogg")
    @Test fun opus() = check("jump_opus.ogg")
    @Test fun wav() = check("jump.wav")
    @Test fun mp4() = check("jump.mp4")
    @Test fun webm() = check("jump.webm")
    @Test fun twoChannelsAt96kHz() = check("jump_96k.flac")

    private fun check(name: String) {
        val file = File(app.cacheDir, name)
        test.assets.open(name).use { i -> file.outputStream().use(i::copyTo) }
        try {
            val whole = MediaDecoder.decode(app, Uri.fromFile(file), 60)!!
            assertTrue("$name: ${whole.samples.size}", whole.samples.size > 5.9 * whole.rate)
            val reader = TrackReader(app, Uri.fromFile(file))
            assertEquals(whole.rate, reader.rate())
            for (from in listOf(0, 1, 1151, whole.rate, 2 * whole.rate + 77, (3.3337 * whole.rate).toInt(), 5 * whole.rate + 1)) {
                val part = FloatArray(whole.rate / 2)
                var n = 0
                assertTrue(reader.read(from) { x, k ->
                    val m = minOf(k, part.size - n)
                    x.copyInto(part, n, 0, m)
                    n += m
                    n < part.size
                })
                assertEquals("$name from $from", part.size, n)
                val off = part.indices.maxOf { abs(part[it] - whole.samples[from + it]) }
                Log.i("JUMP", "$name from $from: off by ${off * 32768} steps")
                assertTrue("$name from $from: off by ${off * 32768} steps of 16 bits", off <= 2f / 32768)
            }
        } finally {
            file.delete()
        }
    }
}
