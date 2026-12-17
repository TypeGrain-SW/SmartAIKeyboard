package com.github.dm17ryk.smartaikeyboard.ui

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.sound.KeySoundPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/**
 * The keyboard's entrance (#49) always ends, exactly once, with every key whole, whatever happens while
 * it plays (#331): a field restart that plays it again, a cancel, the keys leaving their window, a first
 * frame that comes late, animations off. Only an entrance that truly stops is logged, and the log says why.
 */
@RunWith(RobolectricTestRunner::class)
class EntranceAnimatorTest {
    private lateinit var window: Activity
    private lateinit var screen: FrameLayout
    private lateinit var keys: LinearLayout
    private lateinit var entrance: EntranceAnimator
    private val stalls = mutableListOf<EntranceAnimator.Stall>()

    @Before
    fun setUp() {
        // Frames come only as the test moves the clock, so the entrance plays at its own pace.
        ShadowChoreographer.setPaused(true)
        window =Robolectric.buildActivity(Activity::class.java).setup().get()
        screen = FrameLayout(window)
        keys = keyRows()
        screen.addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, ROWS * KEY_PX))
        window.setContentView(screen)
        idleFor(FIRST_FRAMES_MS) // the window's first pass puts the keys in it and lays them out
        check(keys.isAttachedToWindow && keys.height > 0) { "the keys are not laid out in their window" }
        entrance = EntranceAnimator(KeySoundPlayer.get(window)).also { it.onStalled = { s -> stalls += s } }
    }

    @Test
    fun `an entrance plays and ends by itself, once`() {
        entrance.play(keys, Color.GRAY)
        idleFor(FIRST_FRAMES_MS)
        assertTrue("the entrance did not start: ${state()}",entrance.playing && keyViews().any { it.alpha < 1f })

        idleFor(SETTLE_MS)
        assertEnded(ends = 1)
    }

    /** A field restart asks for the entrance again while it plays: the first ends at once, the new one by itself. */
    @Test
    fun `a field restart during an entrance ends it once and the new one by itself`() {
        entrance.play(keys, Color.GRAY)
        idleFor(FIRST_FRAMES_MS)
        assertTrue(entrance.playing)

        entrance.play(keys, Color.GRAY)
        assertEquals("the first entrance did not end at the restart", 1, entrance.ends)
        assertTrue("the new entrance is not under way", entrance.playing)

        idleFor(SETTLE_MS)
        assertEnded(ends = 2)
    }

    @Test
    fun `a cancelled animator ends the entrance once`() {
        entrance.play(keys, Color.GRAY)
        idleFor(FIRST_FRAMES_MS)
        animator().cancel()

        assertEnded(ends = 1)
        idleFor(SETTLE_MS)
        assertEnded(ends = 1)
    }

    /** The keyboard's view leaves its window mid-entrance: its keys are whole at once, and nothing is logged. */
    @Test
    fun `keys leaving their window end the entrance once`() {
        entrance.play(keys, Color.GRAY)
        idleFor(FIRST_FRAMES_MS)
        screen.removeView(keys)

        assertEnded(ends = 1)
        idleFor(SETTLE_MS)
        assertEnded(ends = 1)
    }

    /**
     * The keys leave their window before the entrance's first frame (#286): the pre-draw listener that
     * would start it is gone with them. It used to wait for its limit and log a `noFrame` stall (#331).
     */
    @Test
    fun `keys leaving their window before the first frame end it quietly`() {
        entrance.play(keys, Color.GRAY)
        screen.removeView(keys)
        screen.addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, ROWS * KEY_PX))

        assertEnded(ends = 1)
        idleFor(SETTLE_MS)
        assertEnded(ends = 1)
    }

    /**
     * The first frame comes later than the time the limit allows for it, but the animation then plays
     * at its own pace: it is not cut short as `noEnd` (#331). The keys are put in their window 1.2 s
     * after the entrance was asked for; it used to be ended 1.5 s after the request, mid-animation.
     */
    @Test
    fun `a first frame that comes late is not cut short`() {
        screen.removeView(keys)
        idleFor(0)
        entrance.play(keys, Color.GRAY)
        idleFor(LATE_FIRST_FRAME_MS)
        screen.addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, ROWS * KEY_PX))
        idleFor(FIRST_FRAMES_MS)
        assertTrue("the entrance did not start: ${state()}", entrance.playing && keyViews().any { it.alpha < 1f })

        idleFor(SETTLE_MS)
        assertEnded(ends = 1)
    }

    /** No frame ever comes while the keys are out of any window: nothing was hidden, so nothing is logged (#331). */
    @Test
    fun `an entrance whose keys are never seen ends quietly`() {
        screen.removeView(keys)
        idleFor(0)
        entrance.play(keys, Color.GRAY)

        idleFor(SETTLE_MS)
        assertEnded(ends = 1)
    }

    /** #394: start() delivers one update in pre-draw, then no more arrive while the keys are hidden. */
    @Test
    fun `a missing second frame restores the keys within 100 ms and logs just once`() {
        val background = keys.background
        entrance.play(keys, Color.GRAY)
        keys.viewTreeObserver.dispatchOnPreDraw()
        animator().pause()
        assertTrue(keyViews().any { it.alpha < 1f })

        idleFor(100)
        assertFalse("still waiting for a second frame: ${state()}", entrance.playing)
        assertKeysWhole()
        assertTrue("the switch plate is left behind", keys.background === background)
        val stall = stalls.single()
        assertEquals("noSecondFrame", stall.phase)
        assertEquals(1, stall.frames)
        assertEquals(0L, stall.lateMs)

        idleFor(SETTLE_MS)
        assertEquals(1, entrance.ends)
        assertEquals(1, stalls.size)
    }

    /** #394: a traversal barrier stays in the queue if the next vsync never comes. */
    @Test
    fun `a sync barrier after the first update still lets the watchdog restore keys within 100 ms`() {
        entrance.play(keys, Color.GRAY)
        keys.viewTreeObserver.dispatchOnPreDraw()
        animator().pause()
        assertTrue(keyViews().any { it.alpha < 1f })

        withSyncBarrierFor(100) {
            assertFalse("watchdog blocked by the barrier: ${state()}", entrance.playing)
            assertKeysWhole()
            assertEquals("noSecondFrame", stalls.single().phase)
            assertEquals(1, stalls.single().frames)
        }
        idleFor(SETTLE_MS)
        assertEquals(1, entrance.ends)
        assertEquals(1, stalls.size)
    }

    /**
     * #544: the first update hides the keys, then no frame comes for a while: the keyboard's window is
     * not on screen yet, so nothing is drawn and the animator is not pulsed. That is not a stall: once
     * frames come, the entrance plays from its start and ends by itself. It used to be cut at 100 ms
     * and logged as `noSecondFrame` on almost every show.
     */
    @Test
    fun `frames that come late after the first update still play the entrance`() {
        val usual = ShadowChoreographer.getFrameDelay()
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(VSYNC_GAP_MS))
        try {
            entrance.play(keys, Color.GRAY) // asks for a frame: the next vsync is a gap away
            keys.viewTreeObserver.dispatchOnPreDraw()
        } finally {
            ShadowChoreographer.setFrameDelay(usual) // once frames come, they come at the usual pace
        }
        assertTrue(keyViews().any { it.alpha < 1f })

        idleFor(VSYNC_GAP_MS - FRAME_MS)
        assertTrue("ended before any frame came: ${state()}", entrance.playing)
        assertTrue("stall logged with no frame drawn: $stalls", stalls.isEmpty())

        idleFor(FIRST_FRAMES_MS)
        assertTrue("the entrance did not play once frames came: ${state()}", entrance.playing && keyViews().any { it.alpha < 1f })

        idleFor(SETTLE_MS)
        assertEnded(ends = 1)
    }

    /** #544: frames come but the animator stays silent: that is a stall, ended within a few frames. */
    @Test
    fun `an animator silent while frames come is ended within a few frames`() {
        entrance.play(keys, Color.GRAY)
        keys.viewTreeObserver.dispatchOnPreDraw()
        animator().pause()

        idleFor(4 * FRAME_MS)
        assertFalse("still waiting for a second frame: ${state()}", entrance.playing)
        assertKeysWhole()
        val stall = stalls.single()
        assertEquals("noSecondFrame", stall.phase)
        assertTrue("no frames counted: $stall", stall.vsyncs > 0)
        assertEquals(1, stall.played)
    }

    /** #544: no frame at all for longer than the limit: ended there, and the log says no frame came. */
    @Test
    fun `no frame at all after the first update is ended by the limit`() {
        val usual = ShadowChoreographer.getFrameDelay()
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(SETTLE_MS))
        try {
            entrance.play(keys, Color.GRAY)
            keys.viewTreeObserver.dispatchOnPreDraw()
            idleFor(EntranceAnimator.limitMs(EntranceTiming.totalMs(ROWS), 1f))
        } finally {
            ShadowChoreographer.setFrameDelay(usual)
        }
        assertFalse("still waiting: ${state()}", entrance.playing)
        assertKeysWhole()
        val stall = stalls.single()
        assertEquals("noSecondFrame", stall.phase)
        assertEquals(0, stall.vsyncs)
    }

    @Test
    fun `a sync barrier before pre-draw still lets the hard limit end the entrance`() {
        screen.removeView(keys)
        idleFor(0)
        entrance.play(keys, Color.GRAY)
        assertTrue(entrance.playing)

        withSyncBarrierFor(EntranceAnimator.limitMs(EntranceTiming.totalMs(ROWS), 1f)) {
            assertEnded(ends = 1)
        }
    }

    /** An entrance that truly stops is ended by its limit, and the log says what it saw (#331). */
    @Test
    fun `an entrance that stops is ended and logged with its state`() {
        entrance.play(keys, Color.GRAY)
        idleFor(FIRST_FRAMES_MS)
        animator().pause() // frames stop: it would never end by itself

        idleFor(SETTLE_MS)
        assertFalse(entrance.playing)
        assertEquals(1, entrance.ends)
        assertKeysWhole()
        val stall = stalls.single()
        assertEquals("noEnd", stall.phase)
        assertEquals(ROWS * KEYS_PER_ROW, stall.keys)
        assertTrue(stall.started)
        assertTrue(stall.attached)
        assertTrue(stall.shown)
        // windowVisible is not checked: Robolectric's window never reports itself visible to its views.
        assertEquals(1f, stall.scale)
        assertNotNull(stall.firstFrameMs)
        assertTrue("no frame counted", stall.frames > 0)
    }

    /** "Remove animations" (duration scale 0): no entrance at all, the keys untouched. */
    @Test
    fun `no entrance with the duration scale at 0`() {
        Settings.Global.putFloat(window.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        entrance.play(keys, Color.GRAY)
        assertFalse(entrance.playing)

        idleFor(SETTLE_MS)
        assertEnded(ends = 0)
    }

    /** The keyboard hidden mid-entrance (onWindowHidden calls finish): every key whole at once. */
    @Test
    fun `finish during an entrance ends it once`() {
        entrance.play(keys, Color.GRAY)
        idleFor(FIRST_FRAMES_MS)
        entrance.finish()
        entrance.finish()

        assertEnded(ends = 1)
        idleFor(SETTLE_MS)
        assertEnded(ends = 1)
    }

    private fun assertEnded(ends: Int) {
        assertFalse("the entrance is still under way", entrance.playing)
        assertEquals("entrances ended", ends, entrance.ends)
        assertTrue("stall logged: $stalls", stalls.isEmpty())
        assertKeysWhole()
        assertTrue("the switch plate is left behind", keys.background !is LayerDrawable)
    }

    private fun assertKeysWhole() {
        val views = keyViews()
        assertEquals(ROWS * KEYS_PER_ROW, views.size)
        views.forEach {
            assertEquals(1f, it.alpha, 0f)
            assertEquals(1f, it.scaleX, 0f)
            assertEquals(1f, it.scaleY, 0f)
            assertEquals(0f, it.translationY, 0f)
        }
    }

    /** What a failed check saw. */
    private fun state(): String = "playing ${entrance.playing}, ends ${entrance.ends}, stalls $stalls, " +
        "alpha ${keyViews().map { it.alpha }.distinct()}, attached ${keys.isAttachedToWindow}"

    private fun keyViews(): List<View> =EntranceAnimator.keyRows(keys).flatten()

    /** The entrance's animator, once its first frame started it. */
    private fun animator(): ValueAnimator =
        EntranceAnimator::class.java.getDeclaredField("animator").apply { isAccessible = true }.get(entrance) as? ValueAnimator
            ?: error("the entrance has not started")

    /** Rows of keys as the keyboard builds them: each key inside its [GapFrame]. */
    private fun keyRows(): LinearLayout = LinearLayout(window).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.BLACK)
        repeat(ROWS) {
            val row = LinearLayout(window)
            repeat(KEYS_PER_ROW) {
                val key = View(window).apply { setBackgroundColor(Color.WHITE) }
                val frame = GapFrame(window, key, 2, 2, 2, 2)
                frame.addView(key, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                row.addView(frame, LinearLayout.LayoutParams(0, KEY_PX, 1f))
            }
            addView(row, LinearLayout.LayoutParams(MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Check the deadline while a real queue barrier still holds back an ordinary callback. */
    private fun withSyncBarrierFor(ms: Long, checkDeadline: () -> Unit) {
        val main = Looper.getMainLooper()
        val queue = main.queue
        val token = queue.javaClass.getMethod("postSyncBarrier").invoke(queue) as Int
        var synchronousRan = false
        try {
            Handler(main).post { synchronousRan = true }
            idleFor(ms)
            assertFalse("the barrier let synchronous work through", synchronousRan)
            checkDeadline()
        } finally {
            queue.javaClass.getMethod("removeSyncBarrier", Int::class.javaPrimitiveType).invoke(queue, token)
        }
        idleFor(0)
        assertTrue("the synchronous callback never ran", synchronousRan)
    }

    /** Moves the clock [ms] on, a frame at a time: with the frames paused, each step brings the frame then due. */
    private fun idleFor(ms: Long) {
        val looper = shadowOf(Looper.getMainLooper())
        looper.idle()
        var left = ms
        while (left > 0) {
            val step = minOf(FRAME_MS, left)
            looper.idleFor(Duration.ofMillis(step))
            left -= step
        }
    }

    private companion object {
        const val ROWS = 4
        const val KEYS_PER_ROW = 5
        const val KEY_PX = 100
        /** About one frame at 60 Hz. */
        const val FRAME_MS = 16L
        /** Enough for the entrance's first frames, well before its end. */
        const val FIRST_FRAMES_MS = 50L
        /** Past the limit of an entrance whose first frame came late ([LATE_FIRST_FRAME_MS]). */
        const val SETTLE_MS = 5_000L
        /** Later than the 1 s the limit allows a first frame, and long enough to be cut short by the old limit. */
        const val LATE_FIRST_FRAME_MS = 1_200L
        /** No frame after the first update: longer than the old 100 ms check, shorter than the 1 s margin. */
        const val VSYNC_GAP_MS = 400L
    }
}
