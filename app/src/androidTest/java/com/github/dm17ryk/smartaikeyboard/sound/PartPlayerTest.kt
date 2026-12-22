package com.github.dm17ryk.smartaikeyboard.sound

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Playing over places cut out does not run dry while the file is opened again (#702), with the phone's own sound. */
@RunWith(AndroidJUnit4::class)
class PartPlayerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app: Context = instrumentation.targetContext

    @Test
    fun shortFile() {
        val file = File(app.cacheDir, "jump.mp3")
        instrumentation.context.assets.open("jump.mp3").use { i -> file.outputStream().use(i::copyTo) }
        try {
            check(file, fromS = 0.0)
        } finally {
            file.delete()
        }
    }

    /** By hand: a long file put at this path; -e long PATH -e at SECONDS. */
    @Test
    fun deepInALongFile() {
        val args = InstrumentationRegistry.getArguments()
        val path = args.getString("long")
        assumeTrue("no long file given", path != null)
        check(File(path!!), fromS = args.getString("at")?.toDouble() ?: 580.0)
    }

    /** Plays four parts of 0.7 s with 0.3 s between them left out, then two with a minute between them. */
    private fun check(file: File, fromS: Double) {
        play(file, fromS, List(4) { fromS + it to fromS + it + 0.7 })
        if (fromS >= 70) play(file, fromS, listOf(fromS - 66 to fromS - 60, fromS to fromS + 1))
    }

    private fun play(file: File, fromS: Double, at: List<Pair<Double, Double>>) {
        val source = TrackReader(app, Uri.fromFile(file))
        val rate = source.rate()!!
        val parts = at.map { (a, b) -> Cut((a * rate).toInt(), (b * rate).toInt()) }
        val began = System.nanoTime()
        source.gather(listOf(parts.last()))
        val again = (System.nanoTime() - began) / 1_000_000
        // The longest wait for the next piece of sound once the first has come: what is read ahead must cover it.
        var last = 0L
        var longest = 0L
        source.readParts(parts) { _, _ ->
            val now = System.nanoTime()
            if (last != 0L) longest = maxOf(longest, (now - last) / 1_000_000)
            last = now
            true
        }
        val ended = CountDownLatch(1)
        var ok = false
        instrumentation.runOnMainSync {
            PartPlayer.play(app, source, rate, parts) {
                ok = it
                ended.countDown()
            }
        }
        assertTrue("played to its end", ended.await(60, TimeUnit.SECONDS))
        Log.i("JUMP", "${file.name} at $fromS s: ${parts.size} parts: opened anew $again ms, going on $longest ms at most, ${PartPlayer.gaps} gaps")
        assertTrue(ok)
        assertEquals("gaps heard", 0, PartPlayer.gaps)
    }
}
