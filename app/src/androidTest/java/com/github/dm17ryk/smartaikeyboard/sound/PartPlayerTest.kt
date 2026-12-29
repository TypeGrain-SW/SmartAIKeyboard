package com.github.dm17ryk.smartaikeyboard.sound

import android.content.Context
import android.media.AudioManager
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

    /** Four seconds are written ahead: a pause is silent at once all the same, also while the thread is busy reading. */
    @Test
    fun aPauseIsSilentAtOnce() {
        val quiet = MemorySource(FloatArray(20 * 48_000) { if (it % 100 < 50) 0.05f else -0.05f }, 48_000)
        val busy = object : SoundSource by quiet {
            override fun readParts(parts: List<Cut>, onSamples: (FloatArray, Int) -> Boolean): Boolean {
                val x = FloatArray(3 * 48_000) { if (it % 100 < 50) 0.05f else -0.05f }
                onSamples(x, x.size)
                Thread.sleep(5_000) // as stepping over the packets of a long place cut out
                return true
            }
        }
        pauses(busy, listOf(Cut(0, 10 * 48_000)), 48_000, afterMs = 1_000)
    }

    /** By hand, as [deepInALongFile]: a pause while three minutes cut out are stepped over, far into the file. */
    @Test
    fun aPauseDeepInALongFile() {
        val args = InstrumentationRegistry.getArguments()
        val path = args.getString("long")
        assumeTrue("no long file given", path != null)
        val source = TrackReader(app, Uri.fromFile(File(path!!)))
        val rate = source.rate()!!
        pauses(source, listOf(Cut(380 * rate, 382 * rate), Cut(570 * rate, 573 * rate)), rate, afterMs = 300)
    }

    private fun pauses(source: SoundSource, parts: List<Cut>, rate: Int, afterMs: Long) {
        val audio = app.getSystemService(AudioManager::class.java)
        fun position(): Int? {
            var at: Int? = null
            instrumentation.runOnMainSync { at = PartPlayer.position() }
            return at
        }
        fun begin(onEnd: (PartPlayer.End) -> Unit = {}) = instrumentation.runOnMainSync { PartPlayer.play(app, source, rate, parts, onEnd = onEnd) }
        fun waitHeard() {
            val until = System.nanoTime() + 30_000_000_000
            while ((position() ?: 0) <= parts[0].start) {
                assertTrue("heard", System.nanoTime() < until)
                Thread.sleep(20)
            }
        }
        begin()
        waitHeard()
        Thread.sleep(afterMs)
        assertTrue("sounds", audio.isMusicActive)
        val at = position()!!
        val began = System.nanoTime()
        instrumentation.runOnMainSync { PartPlayer.stop() }
        while (audio.isMusicActive && System.nanoTime() - began < 6_000_000_000) Thread.sleep(5)
        val silent = (System.nanoTime() - began) / 1_000_000
        Log.i("JUMP", "paused ${(at - parts[0].start) * 1000L / rate} ms in, silent after $silent ms")
        assertTrue("silent after $silent ms", silent < 700)
        // Play, Pause, Play quickly: the last one plays from the start of the part and is the only one heard.
        begin { throw AssertionError("stopped, yet it ended: $it") }
        Thread.sleep(80)
        instrumentation.runOnMainSync { PartPlayer.stop() }
        begin()
        waitHeard()
        assertTrue("from its start", position()!! - parts[0].start < rate / 2)
        instrumentation.runOnMainSync { PartPlayer.stop() }
        assertEquals(null, position())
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
        var how: PartPlayer.End? = null
        instrumentation.runOnMainSync {
            PartPlayer.play(app, source, rate, parts) {
                how = it
                ended.countDown()
            }
        }
        assertTrue("played to its end", ended.await(60, TimeUnit.SECONDS))
        Log.i("JUMP", "${file.name} at $fromS s: ${parts.size} parts: opened anew $again ms, going on $longest ms at most, ${PartPlayer.gaps} gaps")
        assertEquals(PartPlayer.End.PLAYED, how)
        assertEquals("gaps heard", 0, PartPlayer.gaps)
    }
}
