package com.github.dm17ryk.smartaikeyboard.settings

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.github.dm17ryk.smartaikeyboard.sound.Cut
import com.github.dm17ryk.smartaikeyboard.sound.EditHistory
import com.github.dm17ryk.smartaikeyboard.sound.NoSoundTrackException
import com.github.dm17ryk.smartaikeyboard.sound.Outline
import com.github.dm17ryk.smartaikeyboard.sound.OutlineMaker
import com.github.dm17ryk.smartaikeyboard.sound.PartEdit
import com.github.dm17ryk.smartaikeyboard.sound.SoundSource
import java.util.concurrent.Executor

/**
 * A sound whose part is being chosen (#702): the [source], the edit with its steps, what is read of it so far and what
 * the page looks at. Held by [MySounds], so turning the phone keeps it. All on the main thread but the reading, which
 * goes through the sound once to draw it: the part can be chosen, heard and used before it is done.
 */
internal class SoundPart(val source: SoundSource, val rate: Int, length: Int, val name: String?) {
    val history = EditHistory(PartEdit.of(rate, length.coerceAtLeast(1)))
    val edit: PartEdit get() = history.now
    var outline: Outline = OutlineMaker(rate).outline()
        private set
    /** The sound is still being read. */
    var reading = true
        private set
    /** Where the reading failed: the file is damaged from there on, and ends there. Null when it did not. */
    var brokenAt: Int? = null
        private set
    /** Where playing starts. */
    var marker = 0
    /** What the waveform shows. */
    val track = TrackWindow(edit.total, rate * CLOSEST_S, rate * FIRST_WINDOW_S)
    val window: Cut get() = track.shown
    /** Told of what the reading finds; the page on screen. */
    var onChange: (() -> Unit)? = null

    @Volatile private var closed = false
    private val main = Handler(Looper.getMainLooper())

    /** Reads the sound through on [reader]'s thread. */
    fun readOn(reader: Executor) = reader.execute {
        val maker = OutlineMaker(rate)
        var told = SystemClock.uptimeMillis()
        val whole = try {
            source.read(0) { x, n ->
                maker.add(x, n)
                val now = SystemClock.uptimeMillis()
                if (now - told >= TELL_MS) {
                    told = now
                    val so = maker.outline()
                    main.post { found(so, done = false) }
                }
                !closed
            }
        } catch (e: NoSoundTrackException) {
            false // the file changed since it was opened: what was read stays
        } catch (e: RuntimeException) {
            Log.w("SoundPart", "reading stopped", e)
            false
        }
        val all = maker.outline()
        main.post {
            if (!whole) brokenAt = all.size
            found(all, done = true)
        }
    }

    private fun found(so: Outline, done: Boolean) {
        if (closed) return
        outline = so
        reading = !done
        // A file may be wrong about its length: it is as long as what is read of it.
        val total = if (done && so.size > 0) so.size else maxOf(edit.total, so.size)
        if (total != edit.total) {
            val whole = window == Cut(0, minOf(edit.total, rate * FIRST_WINDOW_S))
            history.onAll { it.resized(total) }
            track.resize(total)
            if (whole) track.show(0, rate * FIRST_WINDOW_S)
            marker = marker.coerceIn(0, total)
        }
        onChange?.invoke()
    }

    fun close() {
        closed = true
        onChange = null
    }

    private companion object {
        /** A longer sound is first shown this far, so its first minute and a little more are in view. */
        const val FIRST_WINDOW_S = 66
        /** The closest zoom. The outline's 10 ms are then still finer than a finger. */
        const val CLOSEST_S = 2
        const val TELL_MS = 250L
    }
}
