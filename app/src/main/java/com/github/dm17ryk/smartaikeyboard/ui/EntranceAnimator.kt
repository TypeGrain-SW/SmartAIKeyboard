package com.github.dm17ryk.smartaikeyboard.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.provider.Settings
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import androidx.core.view.doOnPreDraw
import com.github.dm17ryk.smartaikeyboard.sound.KeySound
import com.github.dm17ryk.smartaikeyboard.sound.KeySoundPlayer

/**
 * The keyboard's entrance (#49): the plate rises with bare switches on it, and the keycaps snap onto
 * them row by row with a small bounce and a snap sound per row (see [EntranceTiming]).
 *
 * Only the keys' drawing moves: their frames ([GapFrame]) stay in place, and a touch on any key calls
 * [finish] before it is handled, so the keyboard is whole at once and the touched key types as usual.
 * Nothing plays when the system's animations are off.
 */
class EntranceAnimator(private val sounds: KeySoundPlayer) {

    private class Key(val view: View, val row: Int)

    private var host: LinearLayout? = null
    private var keys: List<Key> = emptyList()
    private var plate: SwitchPlate? = null
    private var savedBackground: Drawable? = null
    private var animator: ValueAnimator? = null
    /** Bumped by every play and finish, so a late start of an older entrance does nothing. */
    private var generation = 0
    /** Set while [finish] jumps to the end: the rows not yet landed make no snap. */
    private var quiet = false

    /** The animator duration scale the entrance plays at (read when asked to play). */
    private var scale = 1f
    /** When the entrance was asked to play, and when its first frame came (0: not yet). */
    private var playAt = 0L
    private var startAt = 0L
    /** Animator updates, including the initial value delivered by start() before another draw. */
    private var frames = 0
    /** Choreographer frames since the first update, and how many came in a row with no animator update. */
    private var vsyncs = 0
    private var silentVsyncs = 0
    private var framesAtLastVsync = 0
    /** Entrances this keyboard has played: a stall line tells how many shows it came in (#544). */
    private var played = 0
    /** When the safety net is due, to tell how late it ran. */
    private var dueAt = 0L

    /** How many entrances have ended, by any path (for tests: each must end exactly once). */
    internal var ends = 0
        private set

    /**
     * What an entrance that did not end by itself in time looked like
     * (#286, #331): numbers and switches only, never any text.
     */
    data class Stall(
        /** `noFrame` before pre-draw, `noSecondFrame` after just the initial update, `noEnd` otherwise. */
        val phase: String,
        val keys: Int,
        /** The animator's own state when it was ended. */
        val started: Boolean,
        val running: Boolean,
        /** Whether the keys were in a window, shown (they and every parent visible), and their window visible. */
        val attached: Boolean,
        val shown: Boolean,
        val windowVisible: Boolean,
        /** The system's animator duration scale it played at. */
        val scale: Float,
        /** Milliseconds from the request to play to the first frame; null when no frame came. */
        val firstFrameMs: Long?,
        /** Animator updates before the safety net ended it. */
        val frames: Int,
        /**
         * Frames the main thread's Choreographer ran after the first update (#544). 0: no frame came at
         * all, so nothing could be drawn; more: frames came and the animator did not move.
         */
        val vsyncs: Int,
        /** How long after its due time the safety net ran: the main thread was held up that long. */
        val lateMs: Long,
        /** Entrances this keyboard has played, this one included: stalls per show (#544). */
        val played: Int,
    ) {
        /** The fields of the `entrance_stall` debug event; every name is allowed by DumpScrubber. */
        fun fields(): List<Pair<String, Any>> = listOfNotNull(
            "phase" to phase, "keys" to keys, "started" to started, "running" to running,
            "attached" to attached, "shown" to shown, "windowVisible" to windowVisible,
            "scale" to scale.toDouble(), firstFrameMs?.let { "firstFrameMs" to it }, "frames" to frames,
            "vsyncs" to vsyncs, "lateMs" to lateMs, "played" to played,
        )
    }

    /**
     * Told when the safety net ended an entrance (#286). A first
     * frame that never came while the keys could not be seen is ended quietly: it hid nothing (#331).
     */
    var onStalled: ((Stall) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val watchdog = Runnable { limitReached() }
    private val frameWatch = Choreographer.FrameCallback { frameCame() }

    /** The keys leaving their window (the keyboard's view replaced, or its window gone) end the entrance. */
    private val detachWatch = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) {
            if (v === host) finish()
        }
    }

    /** Whether an entrance is under way: asked to play and not yet ended. */
    val playing: Boolean get() = host != null

    /**
     * Plays the entrance on the keys in [container] (rows of [GapFrame]s), with stems in [stemColor].
     *
     * The keys stay as they are until the entrance's first frame: they are hidden only then, just before
     * it is drawn. A first frame that never comes (the keyboard's first show after its process started,
     * #286) must not leave them hidden, and an entrance that has not ended in time ([limitMs]) is ended there.
     * The keys leaving their window end it at once (#331).
     */
    fun play(container: LinearLayout, stemColor: Int) {
        finish()
        if (!animationsOn(container.context)) return
        val rows = keyRows(container)
        if (rows.isEmpty()) return
        val gen = ++generation
        host = container
        keys = rows.flatMapIndexed { r, row -> row.map { Key(it, r) } }
        scale = durationScale(container.context)
        playAt = SystemClock.uptimeMillis()
        startAt = 0L
        frames = 0
        vsyncs = 0
        silentVsyncs = 0
        framesAtLastVsync = 0
        played++
        container.addOnAttachStateChangeListener(detachWatch)
        arm(limitMs(EntranceTiming.totalMs(rows.size), scale))
        // The keys may not be laid out yet: measure them just before the first frame.
        container.doOnPreDraw { if (gen == generation) start(container, stemColor, rows.size) }
        // And ask for that frame now: the keys may be drawn already, and nothing else may draw them
        // again for seconds, so the entrance would start whenever something else did (#331). A layout
        // request always brings a pass with its pre-draw (an invalidate does not, on a view not yet drawn);
        // the keys keep their sizes, so only the views above them are measured again.
        container.requestLayout()
    }

    /** Ends the entrance at once, with every keycap in place; does nothing when none is playing. */
    fun finish() {
        generation++
        main.removeCallbacks(watchdog)
        val a = animator
        if (a != null) {
            quiet = true
            a.end() // the last frame puts every key in place; the end listener cleans up
            // An animator that did not call back still ends here: the keys are never left half drawn.
            if (animator === a) cleanUp()
        } else if (host != null) {
            cleanUp()
        }
    }

    /** The safety net: the entrance has not ended in time; it is ended now, and logged when it could be seen. */
    private fun limitReached() {
        if (host == null) return
        val now = SystemClock.uptimeMillis()
        // The first animation frame moves the deadline on without removing and posting the callback.
        if (now < dueAt) {
            postWatchdog()
            return
        }
        stalled(lateMs = now - dueAt)
    }

    /**
     * A frame of the main thread's Choreographer, the same pulse the animator runs on (#544). Frames that
     * come while the animator does not move mean it is stuck: it is ended within a few of them, the keys
     * whole on the next one. No frame at all means nothing is drawn (the keyboard's window is not on
     * screen yet): the keys hidden by the first update cannot be seen either, so the entrance waits and
     * then plays from its start; only the time limit ends it.
     */
    private fun frameCame() {
        if (animator == null) return
        vsyncs++
        if (frames != framesAtLastVsync) {
            framesAtLastVsync = frames
            silentVsyncs = 0
        } else if (++silentVsyncs >= SILENT_FRAMES) {
            stalled(lateMs = 0L)
            return
        }
        Choreographer.getInstance().postFrameCallback(frameWatch)
    }

    /** Ends an entrance that did not end by itself, and logs it when it could be seen. */
    private fun stalled(lateMs: Long) {
        val h = host ?: return
        val a = animator
        val attached = h.isAttachedToWindow
        val windowVisible = h.windowVisibility == View.VISIBLE
        val stall = Stall(
            phase = when {
                a == null -> "noFrame"
                frames == 1 -> "noSecondFrame"
                else -> "noEnd"
            },
            keys = keys.size,
            started = a?.isStarted == true,
            running = a?.isRunning == true,
            attached = attached,
            shown = h.isShown,
            windowVisible = windowVisible,
            scale = scale,
            firstFrameMs = if (startAt > 0L) startAt - playAt else null,
            frames = frames,
            vsyncs = vsyncs,
            lateMs = lateMs,
            played = played,
        )
        // Before its first frame the keys are not hidden yet: a first frame that never came while they
        // could not be seen (out of the window, or the keyboard hidden) hid nothing, and is not a stall.
        if (a != null || (attached && stall.shown && windowVisible)) onStalled?.invoke(stall)
        finish()
    }

    /** (Re)sets the safety net to [ms] from now. */
    private fun arm(ms: Long) {
        main.removeCallbacks(watchdog)
        dueAt = SystemClock.uptimeMillis() + ms
        postWatchdog()
    }

    /** A traversal barrier can outlive a missing vsync: the deadline must get past it (#394). */
    private fun postWatchdog() {
        val message = Message.obtain(main, watchdog)
        message.isAsynchronous = true
        main.sendMessageAtTime(message, dueAt)
    }

    private fun start(container: LinearLayout, stemColor: Int, rowCount: Int) {
        startAt = SystemClock.uptimeMillis().coerceAtLeast(1L)
        val limit = limitMs(EntranceTiming.totalMs(rowCount), scale)
        // start() delivers the initial value here, in the pre-draw; the animation's own time starts at its
        // first animation frame, which may come much later (#544). The limit counts until that frame, and
        // again from it: a first frame that came late is not a stall (#331).
        arm(limit)
        // Hidden only now, right before the first frame draws them: bare switches on a rising plate.
        keys.forEach { it.view.alpha = 0f }
        val p = SwitchPlate(stemColor)
        plate = p
        savedBackground = container.background
        container.background = LayerDrawable(arrayOf(savedBackground ?: ColorDrawable(0), p))
        val rect = Rect()
        val delays = LongArray(keys.size)
        p.keys = keys.mapIndexed { i, k ->
            rect.set(0, 0, k.view.width, k.view.height)
            container.offsetDescendantRectToMyCoords(k.view, rect)
            val rowView = rowOf(k.view, container)
            val x =if (rowView != null && rowView.width > 0) (rect.exactCenterX() - rowView.left) / rowView.width else 0.5f
            delays[i] = EntranceTiming.capDelayMs(k.row, x)
            RectF(rect)
        }
        val total = EntranceTiming.totalMs(rowCount)
        var seated = 0
        val a = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = total
            interpolator = LinearInterpolator()
            addUpdateListener {
                if (++frames == 2) dueAt = SystemClock.uptimeMillis() + limit
                val t = it.animatedFraction * total
                frame(t, p, delays)
                // One snap per frame at most, however many rows seated since the last one.
                val snap = EntranceTiming.snap(t, rowCount, seated)
                seated = snap.seated
                if (snap.plays && !quiet) sounds.play(KeySound.SNAP, SNAP_GAIN)
            }
            addListener(object : AnimatorListenerAdapter() {
                // Also after a cancel (onAnimationCancel comes first); an older animator's late call does nothing.
                override fun onAnimationEnd(animation: Animator) {
                    if (animation === animator) cleanUp()
                }
            })
        }
        // Known before it starts, so an end that comes at once is not taken for an older animator's.
        animator = a
        a.start()
        // start() can deliver the initial value and stay running without another update (#394): watch
        // the frames it should move on. Posted after the animator's own, so it runs after it in a frame.
        if (animator === a) Choreographer.getInstance().postFrameCallback(frameWatch)
    }

    private fun frame(t: Float, p: SwitchPlate, delays: LongArray) {
        p.rise = EntranceTiming.rise(t / EntranceTiming.RISE_MS)
        keys.forEachIndexed { i, k ->
            val c = EntranceTiming.cap((t - delays[i]) / EntranceTiming.CAP_MS)
            k.view.alpha = c.alpha
            k.view.scaleX = c.scale
            k.view.scaleY = c.scale
            k.view.translationY = -EntranceTiming.DROP * k.view.height * c.drop
        }
    }

    private fun cleanUp() {
        main.removeCallbacks(watchdog)
        Choreographer.getInstance().removeFrameCallback(frameWatch)
        keys.forEach { k ->
            k.view.alpha = 1f
            k.view.scaleX = 1f
            k.view.scaleY = 1f
            k.view.translationY = 0f
        }
        host?.let {
            it.removeOnAttachStateChangeListener(detachWatch)
            restoreBackground(it)
            // What is drawn over the keys waits for them to be in place (a New Year skin's lights, #535).
            it.invalidate()
            ends++
        }
        host = null
        keys = emptyList()
        plate = null
        animator = null
        quiet = false
    }

    /** Puts back the background the keys had, unless the keyboard has set a new one meanwhile. */
    private fun restoreBackground(h: LinearLayout) {
        val layers = h.background as? LayerDrawable
        if (layers != null && layers.numberOfLayers == 2 && layers.getDrawable(1) === plate) h.background = savedBackground
        savedBackground = null
    }

    /** The row [view] sits in: the direct child of [container] that holds it. */
    private fun rowOf(view: View, container: ViewGroup): View? {
        var v: View = view
        while (true) {
            val parent = v.parent as? View ?: return null
            if (parent === container) return v
            v = parent
        }
    }

    companion object {
        /**
         * The key views in [container], row by row: the views inside each row's [GapFrame]s. Anything else
         * (a panel shown in place of the keys) is not a key, so its views are never hidden (#200).
         */
        fun keyRows(container: ViewGroup): List<List<View>> =
            (0 until container.childCount).mapNotNull { r ->
                val row = container.getChildAt(r) as? ViewGroup ?: return@mapNotNull null
                (0 until row.childCount).mapNotNull { i -> (row.getChildAt(i) as? GapFrame)?.getChildAt(0) }
                    .takeIf { it.isNotEmpty() }
            }

        /** The snaps are softer than typing: one per row, and five rows in half a second. */
        const val SNAP_GAIN = 0.6f

        /**
         * Choreographer frames in a row with no animator update before the entrance is taken as stuck
         * (#394, #544): a few, since in one frame the watch may run before the animator does.
         */
        private const val SILENT_FRAMES = 3

        /**
         * How long past its own length an entrance may take before it is ended: counted once from the
         * request to play until the first frame, and again from the first frame (#331).
         */
        const val LIMIT_MARGIN_MS = 1000L

        /**
         * When an entrance [totalMs] long, played at the system's animator [scale], is ended if it has
         * not ended by itself: its length at that scale, and [LIMIT_MARGIN_MS] for a late first frame.
         */
        fun limitMs(totalMs: Long, scale: Float): Long = (totalMs * scale.coerceAtLeast(1f)).toLong() + LIMIT_MARGIN_MS

        private fun settingsScale(context: Context): Float =
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

        /**
         * The duration scale the entrance's animator plays at: on Android 13+ the animator's own, which the
         * system keeps in step with the setting ([ValueAnimator.getDurationScale] is public from API 33);
         * before that, the setting.
         */
        private fun durationScale(context: Context): Float =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ValueAnimator.getDurationScale() else settingsScale(context)

        /**
         * Whether the system plays animations. "Remove animations" turns the duration scale to 0. On
         * Android 8+ Battery Saver and some makers' power modes turn app animators off and leave the
         * scale alone; only [ValueAnimator.areAnimatorsEnabled] tells. An animator would then jump to its
         * end at once, so there is no entrance to play.
         */
        fun animationsOn(context: Context): Boolean =
            settingsScale(context) > 0f &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled())
    }
}
