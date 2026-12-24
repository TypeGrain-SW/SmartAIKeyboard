package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.sound.Cut
import com.github.dm17ryk.smartaikeyboard.sound.MemorySource
import com.github.dm17ryk.smartaikeyboard.sound.OwnSoundSignals
import com.github.dm17ryk.smartaikeyboard.sound.Pcm
import com.github.dm17ryk.smartaikeyboard.sound.Recording
import com.github.dm17ryk.smartaikeyboard.sound.SoundDraft
import com.github.dm17ryk.smartaikeyboard.sound.SoundSource
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.Executor

/** Choosing the part of a file or a recording (#702): its page, the waveform's gestures, and what is cut in the end. */
@RunWith(RobolectricTestRunner::class)
class SoundPartPageTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val rate = OwnSoundSignals.RATE

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("w411dp-h891dp-mdpi")
        FirstRunHelp.step(app).markShown()
        MySounds.reset()
        MySounds.worker = Executor { it.run() }
        MySounds.reader = Executor { it.run() }
    }

    @After
    fun tearDown() = MySounds.reset()

    /** Ten taps, one a second from 0.5 s on, in 10 s of quiet hiss. */
    private fun taps(): FloatArray {
        val x = OwnSoundSignals.noise(10.0, rms = 0.002f)
        for (i in 0 until 10) OwnSoundSignals.click(x, 500 + 1000 * i, 0.6f, seed = i.toLong())
        return x
    }

    private fun open(test: (Activity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.MY_SOUNDS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            test(activity)
        }
    }

    private fun pick(activity: Activity, x: FloatArray, hint: Int = x.size) {
        MySounds.importFile(activity, Uri.parse("content://test/taps.mp3")) { _, _ ->
            object : SoundSource by MemorySource(x, rate) {
                override fun lengthHint(): Int = hint
            }
        }
        idle()
    }

    /** A file whose reading goes as [read] says, from its start: the samples to give, then true to fail there. */
    private fun pickOdd(activity: Activity, x: FloatArray, uri: String = "content://test/odd.mp3", end: () -> Boolean) {
        val whole = MemorySource(x, rate)
        MySounds.importFile(activity, Uri.parse(uri)) { _, _ ->
            object : SoundSource {
                override fun rate(): Int = whole.rate()
                override fun lengthHint(): Int = s(10.0)
                override fun read(from: Int, onSamples: (FloatArray, Int) -> Boolean): Boolean {
                    var asked = true
                    whole.read(from) { p, n -> onSamples(p, n).also { asked = it } }
                    return !asked || end()
                }
            }
        }
        idle()
    }

    private fun says(activity: Activity, text: String) = views(activity).filterIsInstance<TextView>().any { text in it.text }

    private fun views(activity: Activity) = descendants(activity.window.decorView).filter { it.isShown }
    private fun button(activity: Activity, text: Int): View = views(activity).filterIsInstance<TextView>().first { it.text.toString().equals(activity.getString(text), ignoreCase = true) }
    private fun described(activity: Activity, text: String): View = views(activity).first { it.contentDescription?.toString() == text }
    private fun wave(activity: Activity) = views(activity).filterIsInstance<PartView>().single()
    private val edit get() = MySounds.part!!.edit
    private fun s(v: Double) = (v * rate).toInt()

    private fun touch(v: View, action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        MotionEvent.obtain(now, now, action, x, y, 0).also { v.dispatchTouchEvent(it); it.recycle() }
        idle()
    }

    /** Where [sample] is in the waveform, as it is drawn: 30 dp in from each side. */
    private fun xOf(v: PartView, sample: Int): Float {
        val w = MySounds.part!!.window
        return 30f + (sample - w.start).toFloat() / w.length * (v.width - 60f)
    }

    private fun drag(v: PartView, from: Float, to: Float, y: Float) {
        touch(v, MotionEvent.ACTION_DOWN, from, y)
        for (k in 1..5) touch(v, MotionEvent.ACTION_MOVE, from + (to - from) * k / 5, y)
        touch(v, MotionEvent.ACTION_UP, to, y)
    }

    @Test
    fun `a file opens on choosing its part, without the live keyboard, and all of it is cut`() = open { activity ->
        pick(activity, taps())
        assertNotNull(button(activity, R.string.part_title))
        assertEquals(1, views(activity).count { it is PartView })
        assertTrue("no live keyboard", views(activity).filterIsInstance<TextView>().none { it.text.toString() == "q" })
        assertEquals(listOf(Cut(0, s(10.0))), edit.parts)
        button(activity, R.string.part_auto).performClick()
        idle()
        assertEquals(10, MySounds.draft!!.pieces.size)
        assertNotNull(button(activity, R.string.my_sounds_new))
    }

    @Test
    fun `dragging an edge's flag moves it, only what is between is cut, and one undo takes the drag back`() = open { activity ->
        pick(activity, taps())
        val v = wave(activity)
        val low = v.height - 10f
        drag(v, xOf(v, 0) - 14f, xOf(v, s(3.0)) - 14f, low)
        assertEquals(3.0, edit.start / rate.toDouble(), 0.05)
        drag(v, xOf(v, s(10.0)) + 14f, xOf(v, s(7.0)) + 14f, low)
        assertEquals(7.0, edit.end / rate.toDouble(), 0.05)
        // The edges never cross.
        drag(v, xOf(v, edit.start) - 14f, xOf(v, s(9.5)), low)
        assertEquals(edit.end - edit.minLength, edit.start)
        described(activity, activity.getString(R.string.part_undo)).performClick()
        assertEquals(3.0, edit.start / rate.toDouble(), 0.05)
        button(activity, R.string.part_auto).performClick()
        idle()
        assertEquals(4, MySounds.draft!!.pieces.size)
    }

    @Test
    fun `a place cut out is left out, and a tap or TalkBack puts it back`() = open { activity ->
        pick(activity, taps())
        MySounds.part!!.history.step(edit.withStart(s(4.0)).withEnd(s(6.0)))
        button(activity, R.string.part_cut_out).performClick()
        idle()
        assertEquals(listOf(Cut(0, s(4.0)), Cut(s(6.0), s(10.0))), edit.parts)
        val v = wave(activity)
        touch(v, MotionEvent.ACTION_DOWN, xOf(v, s(5.0)), 60f)
        touch(v, MotionEvent.ACTION_UP, xOf(v, s(5.0)), 60f)
        assertEquals(listOf(Cut(0, s(10.0))), edit.parts)
        described(activity, activity.getString(R.string.part_undo)).performClick()
        val info = AccessibilityNodeInfo.obtain().also { v.onInitializeAccessibilityNodeInfo(it); v.accessibilityDelegate?.onInitializeAccessibilityNodeInfo(v, it) }
        val back = info.actionList.first { it.label?.toString() == activity.getString(R.string.part_put_back, "0:04.0", "0:06.0") }
        v.performAccessibilityAction(back.id, null)
        assertTrue(edit.cuts.isEmpty())
        described(activity, activity.getString(R.string.part_undo)).performClick()
        button(activity, R.string.part_auto).performClick()
        idle()
        assertEquals(8, MySounds.draft!!.pieces.size)
    }

    @Test
    fun `with both edges in a place cut out nothing is used, and no button fails on it`() = open { activity ->
        pick(activity, FloatArray(s(60.0)))
        MySounds.part!!.history.step(edit.withStart(s(10.0)).withEnd(s(20.0)).cutOut()!!)
        MySounds.part!!.history.step(edit.withStart(s(12.0)).withEnd(s(18.0)))
        MySounds.part!!.onChange!!.invoke()
        assertTrue(edit.parts.isEmpty())
        for (at in listOf(R.string.part_to_start, R.string.part_play, R.string.part_to_end, R.string.part_play, R.string.part_zoom_in)) {
            views(activity).first { it.contentDescription?.toString() == activity.getString(at) }.performClick()
            idle()
        }
        button(activity, R.string.part_keep).performClick()
        idle()
        assertFalse(button(activity, R.string.part_auto).isEnabled)
        assertFalse(MySounds.cutPart())
        assertTrue("says why", says(activity, activity.getString(R.string.part_nothing)))
    }

    @Test
    fun `a file that fails on the way is used up to there, and the page says so`() {
        for (end in listOf({ false }, { throw IllegalStateException("the codec gave up") })) {
            open { activity ->
                pickOdd(activity, taps().copyOf(s(3.0)), end = end)
                assertEquals(s(3.0), edit.total)
                assertFalse(MySounds.part!!.reading)
                assertTrue(says(activity, activity.getString(R.string.part_broken, "0:03")))
                button(activity, R.string.part_auto).performClick()
                idle()
                assertEquals(3, MySounds.draft!!.pieces.size)
            }
        }
    }

    @Test
    fun `a file with no samples in it gives no sounds, and says so`() = open { activity ->
        pickOdd(activity, FloatArray(0)) { true }
        assertTrue(MySounds.cutPart())
        idle()
        assertNull(MySounds.draft)
        assertEquals(R.string.my_sounds_file_failed, MySounds.message)
    }

    @Test
    fun `playing a file that can no longer be read says so`() = open { activity ->
        var gone = false
        var asked = 0
        pickOdd(activity, taps()) { asked++; !gone }
        gone = true
        // A part with nothing to read, as when the file is gone: the reading fails at once.
        MySounds.part!!.history.onAll { it.resized(s(11.0)).withEnd(s(11.0)).withStart(s(10.0)) }
        described(activity, activity.getString(R.string.part_play)).performClick()
        var tries = 0
        while (!says(activity, activity.getString(R.string.part_unreadable)) && tries++ < 200) {
            Thread.sleep(25)
            idle()
        }
        assertEquals("read to draw it and to play it", 2, asked)
        assertTrue(says(activity, activity.getString(R.string.part_unreadable)))
        assertNotNull("can be tried again", described(activity, activity.getString(R.string.part_play)))
    }

    @Test
    fun `during a call nothing is played, and the page says so`() = open { activity ->
        pick(activity, taps())
        shadowOf(app.getSystemService(AudioManager::class.java)).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        described(activity, activity.getString(R.string.part_play)).performClick()
        idle()
        assertTrue(says(activity, activity.getString(R.string.part_busy)))
        assertNotNull("not playing", described(activity, activity.getString(R.string.part_play)))
    }

    @Test
    fun `access left over from a stopped process is given back as My sounds opens`() {
        app.contentResolver.takePersistableUriPermission(Uri.parse("content://test/left_over.mp3"), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        open { assertTrue(app.contentResolver.persistedUriPermissions.isEmpty()) }
    }

    @Test
    fun `whatever goes wrong as a file is opened, the page says so and its buttons work again`() = open { activity ->
        MySounds.importFile(activity, Uri.parse("content://test/odd")) { _, _ -> throw NullPointerException("an odd provider") }
        idle()
        assertFalse(MySounds.working)
        assertNull(MySounds.part)
        assertEquals(R.string.my_sounds_file_failed, MySounds.message)
        assertTrue(app.contentResolver.persistedUriPermissions.isEmpty())
        pick(activity, taps())
        assertNotNull(MySounds.part)
    }

    @Test
    fun `whatever goes wrong as a part is cut, the page says so and its buttons work again`() = open { activity ->
        var odd = false
        pickOdd(activity, taps().copyOf(s(3.0))) { if (odd) throw IllegalArgumentException("odd") else true }
        odd = true
        MySounds.part!!.history.onAll { it.resized(s(4.0)).withEnd(s(4.0)) }
        assertTrue(MySounds.cutPart())
        idle()
        assertFalse(MySounds.working)
        assertEquals(R.string.my_sounds_file_failed, MySounds.message)
    }

    @Test
    fun `the access to a file is kept while its part is open, and given back after`() = open { activity ->
        fun kept() = app.contentResolver.persistedUriPermissions.map { it.uri.toString() }
        app.contentResolver.takePersistableUriPermission(Uri.parse("content://test/left_over.mp3"), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        pick(activity, taps())
        assertEquals("a stopped process's is given back", listOf("content://test/taps.mp3"), kept())
        pick(activity, taps())
        assertEquals("the same file again", listOf("content://test/taps.mp3"), kept())
        pickOdd(activity, taps()) { true }
        assertEquals("another file", listOf("content://test/odd.mp3"), kept())
        button(activity, R.string.part_auto).performClick()
        idle()
        assertEquals("another part of it may be chosen", 1, kept().size)
        MySounds.discard()
        assertTrue(kept().isEmpty())
    }

    @Test
    fun `leaving My sounds while a file is opened does not call the user back there`() {
        val later = mutableListOf<Runnable>()
        MySounds.worker = Executor { later += it }
        open { activity ->
            pick(activity, taps())
            (activity as SettingsActivity).open(SettingsPage.VIBRATION)
            idle()
            later.forEach(Runnable::run)
            idle()
            assertFalse(MySounds.working)
            assertNull(MySounds.part)
            assertTrue(app.contentResolver.persistedUriPermissions.isEmpty())
            activity.open(SettingsPage.MY_SOUNDS)
            idle()
            assertNotNull(button(activity, R.string.my_sounds_record))
            assertTrue(views(activity).none { it is PartView })
        }
    }

    @Test
    fun `turning the phone while a file is opened still opens its part`() {
        val later = mutableListOf<Runnable>()
        MySounds.worker = Executor { later += it }
        open { activity ->
            pick(activity, taps())
            activity.recreate()
            idle()
            later.forEach(Runnable::run)
            idle()
            assertNotNull(MySounds.part)
        }
    }

    @Test
    fun `the buttons move an edge by a tenth of a second and say its time, a hold is one step`() = open { activity ->
        pick(activity, taps())
        val later = described(activity, activity.getString(R.string.part_later, activity.getString(R.string.part_start)))
        later.performClick()
        assertEquals(rate / 10, edit.start)
        val start = activity.getString(R.string.part_start)
        assertEquals("$start 0:00.1", described(activity, "$start 0:00.1").contentDescription)
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, described(activity, "$start 0:00.1").accessibilityLiveRegion)
        touch(later, MotionEvent.ACTION_DOWN, 5f, 5f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1000))
        touch(later, MotionEvent.ACTION_UP, 5f, 5f)
        assertTrue("held, it goes on: ${edit.start}", edit.start >= rate / 2)
        val held = edit.start
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertEquals("and stops when let go", held, edit.start)
        described(activity, activity.getString(R.string.part_undo)).performClick()
        assertEquals(rate / 10, edit.start)
    }

    @Test
    fun `a part not read yet can be chosen and cut`() {
        val later = mutableListOf<Runnable>()
        MySounds.reader = Executor { later += it } // the reading has not come to anything yet
        open { activity ->
            pick(activity, taps())
            assertEquals(0, MySounds.part!!.outline.size)
            assertTrue(views(activity).filterIsInstance<TextView>().any { it.text.contains(activity.getString(R.string.part_reading)) })
            MySounds.part!!.history.step(edit.withStart(s(6.0)))
            button(activity, R.string.part_auto).performClick()
            idle()
            assertEquals(4, MySounds.draft!!.pieces.size)
            later.forEach(Runnable::run)
            idle()
            assertFalse(MySounds.part!!.reading)
        }
    }

    @Test
    fun `the part is moved to what is shown when it is out of view`() = open { activity ->
        pick(activity, FloatArray(s(300.0)))
        val name = activity.getString(R.string.part_here)
        fun offered() = views(activity).filterIsInstance<TextView>().firstOrNull { it.text.toString() == name }
        assertNull("the part is in view", offered())
        val strip = views(activity).filterIsInstance<PartStrip>().single()
        touch(strip, MotionEvent.ACTION_DOWN, strip.width * 0.8f, 10f)
        touch(strip, MotionEvent.ACTION_UP, strip.width * 0.8f, 10f)
        val shown = MySounds.part!!.window
        assertTrue("${shown.start}", shown.start > s(180.0))
        offered()!!.performClick()
        idle()
        assertNull(offered())
        assertTrue(edit.start > shown.start && edit.end < shown.end)
        assertTrue("half a window at least", edit.length >= shown.length / 2)
        described(activity, activity.getString(R.string.part_undo)).performClick()
        assertEquals("one step", Cut(0, s(60.0)), edit.parts.single())
    }

    @Test
    fun `a file wrong about its length is as long as what is read of it`() = open { activity ->
        pick(activity, taps(), hint = s(2.0))
        assertEquals(s(10.0), edit.total)
        assertEquals(listOf(Cut(0, s(10.0))), edit.parts)
    }

    @Test
    fun `more than a minute cannot be cut until it is shortened`() = open { activity ->
        pick(activity, FloatArray(s(80.0)))
        assertEquals("its first minute", s(60.0), edit.length)
        assertTrue(button(activity, R.string.part_auto).isEnabled)
        MySounds.part!!.history.step(edit.withEnd(s(72.0)))
        MySounds.part!!.onChange!!.invoke()
        assertFalse(button(activity, R.string.part_auto).isEnabled)
        assertTrue(views(activity).filterIsInstance<TextView>().any { it.text.toString() == activity.getString(R.string.part_too_long, "72.0", 60) })
        assertFalse(MySounds.cutPart())
    }

    @Test
    fun `a recording is cut at once, and its part can still be chosen`() = open { activity ->
        val x = taps()
        MySounds.recorded(Recording(Pcm(x, rate), stopAt = null))
        idle()
        val first = MySounds.draft!!
        assertEquals(10, first.pieces.size)
        button(activity, R.string.part_choose).performClick()
        idle()
        // All of it gives the same sounds again.
        button(activity, R.string.part_auto).performClick()
        idle()
        first.pieces.zip(MySounds.draft!!.pieces).forEach { (a, b) -> assertArrayEquals(a.samples, b.samples, 0f) }
        button(activity, R.string.part_choose).performClick()
        idle()
        MySounds.part!!.history.step(edit.withEnd(s(3.0)))
        button(activity, R.string.part_auto).performClick()
        idle()
        assertEquals(3, MySounds.draft!!.pieces.size)
    }

    @Test
    fun `Back lets a file go, and keeps the sounds already cut`() = open { activity ->
        pick(activity, taps())
        activity.onBackPressed()
        idle()
        assertNull(MySounds.part)
        assertNotNull(button(activity, R.string.my_sounds_record))
        pick(activity, taps())
        button(activity, R.string.part_auto).performClick()
        idle()
        button(activity, R.string.part_choose).performClick()
        idle()
        activity.onBackPressed()
        idle()
        assertEquals(10, MySounds.draft!!.pieces.size)
        assertNotNull(MySounds.part)
        MySounds.discard()
        assertNull("dropped with the sounds", MySounds.part)
    }

    @Test
    fun `without a sound the page goes back to My sounds, and no link opens it`() {
        assertFalse(SettingsPage.SOUND_PART.linkable)
        assertFalse(SettingsPage.SOUND_CUT.linkable)
        open { activity ->
            for (page in listOf(SettingsPage.SOUND_PART, SettingsPage.SOUND_CUT)) {
                (activity as SettingsActivity).open(page)
                idle()
                assertNotNull(button(activity, R.string.my_sounds_record))
            }
        }
    }

    @Test
    fun `every length reads in full in Russian, on a small phone too (#711)`() {
        for (phone in listOf("ru-w320dp-h640dp-mdpi", "ru-w411dp-h891dp-420dpi")) {
            RuntimeEnvironment.setQualifiers(phone)
            open { activity ->
                for (id in listOf(R.string.my_sounds_length_short, R.string.my_sounds_length_medium, R.string.my_sounds_length_long, R.string.my_sounds_length_whole)) {
                    val choice = button(activity, id) as TextView
                    val layout = choice.layout
                    assertEquals("$phone: ${choice.text}", 0, layout.getEllipsisCount(0))
                    assertEquals("$phone: ${choice.text}", 1, layout.lineCount)
                }
            }
        }
    }
}
