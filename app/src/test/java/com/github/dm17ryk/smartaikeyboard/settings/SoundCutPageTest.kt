package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.sound.KeySound
import com.github.dm17ryk.smartaikeyboard.sound.MemorySource
import com.github.dm17ryk.smartaikeyboard.sound.OwnSoundSignals
import com.github.dm17ryk.smartaikeyboard.sound.Pcm
import com.github.dm17ryk.smartaikeyboard.sound.PieceGroup
import com.github.dm17ryk.smartaikeyboard.sound.Recording
import com.github.dm17ryk.smartaikeyboard.sound.UserPacks
import org.junit.After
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
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.Executor

/** Cutting the own key sounds by hand (#702): the bands on the waveform, their buttons, and what is saved. */
@RunWith(RobolectricTestRunner::class)
class SoundCutPageTest {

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
    fun tearDown() {
        MySounds.reset()
        UserPacks.root(app).deleteRecursively()
    }

    /** Six sounds of 200 ms, half a second apart from 0.5 s on; the last three go to Space, Enter and Delete. */
    private fun recording(): FloatArray {
        val x = OwnSoundSignals.noise(4.0, rms = 0.001f)
        for (i in 0 until 6) OwnSoundSignals.burst(x, 500 + 500 * i, 200, 0.5f, 400.0 + 100 * i)
        return x
    }

    private fun open(byHand: Boolean = false, x: FloatArray = recording(), test: (Activity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.MY_SOUNDS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            MySounds.importFile(activity, Uri.parse("content://test/taps.mp3")) { _, _ -> MemorySource(x, rate) }
            idle()
            tap(activity, if (byHand) R.string.part_by_hand else R.string.part_auto)
            test(activity)
        }
    }

    private val cuts get() = MySounds.cuts!!
    private val draft get() = MySounds.draft!!
    private fun views(activity: Activity) = descendants(activity.window.decorView).filter { it.isShown }
    private fun shown(activity: Activity, text: Int) = views(activity).filterIsInstance<TextView>().firstOrNull { it.text.toString().equals(activity.getString(text), ignoreCase = true) }
    private fun tap(activity: Activity, text: Int) {
        val b = checkNotNull(shown(activity, text)) { activity.getString(text) }
        assertTrue("${b.text} is off", b.isEnabled)
        b.performClick()
        idle()
    }
    private fun icon(activity: Activity, text: String) {
        views(activity).first { it.contentDescription?.toString() == text }.performClick()
        idle()
    }
    private fun says(activity: Activity, part: String) = views(activity).filterIsInstance<TextView>().any { it.text.contains(part) }

    private fun wave(activity: Activity) = views(activity).filterIsInstance<BandsView>().single()
    private fun xOf(v: View, sample: Int): Float = cuts.track.shown.let { 30f + (sample - it.start).toFloat() / it.length * (v.width - 60f) }

    private fun touch(v: View, action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        MotionEvent.obtain(now, now, action, x, y, 0).also { v.dispatchTouchEvent(it); it.recycle() }
        idle()
    }

    private fun tapAt(activity: Activity, sample: Int) {
        val v = wave(activity)
        touch(v, MotionEvent.ACTION_DOWN, xOf(v, sample), 80f)
        touch(v, MotionEvent.ACTION_UP, xOf(v, sample), 80f)
    }

    private fun mid(i: Int) = draft.cuts[i].let { (it.start + it.end) / 2 }

    @Test
    fun `the sounds found are bands without the live keyboard, the first one picked`() = open { activity ->
        assertEquals(6, draft.pieces.size)
        assertEquals(0, cuts.picked)
        assertTrue(says(activity, activity.resources.getQuantityString(R.plurals.cut_found, 6, 6)))
        assertTrue(views(activity).filterIsInstance<TextView>().none { it.text.toString() == "q" })
        // Which sounds take turns on the letters, and what the other keys play.
        assertTrue(says(activity, "Letters have 3 sounds: 1, 2, 3. They take turns"))
        assertTrue(says(activity, activity.resources.getQuantityString(R.plurals.cut_on_keys, 1, activity.getString(R.string.my_sounds_group_space), "4")))
    }

    @Test
    fun `a tap picks a sound, its keys are changed, and the page says what plays where`() = open { activity ->
        tapAt(activity, mid(3))
        assertEquals(3, cuts.picked)
        tap(activity, R.string.my_sounds_group_letters)
        assertEquals(PieceGroup.LETTERS, draft.pieces[3].group)
        assertTrue(says(activity, "Letters have 4 sounds: 1, 2, 3, 4"))
        assertTrue(says(activity, activity.getString(R.string.cut_as_letters, activity.getString(R.string.my_sounds_group_space))))
        icon(activity, activity.getString(R.string.part_undo))
        assertEquals(PieceGroup.SPACE, draft.pieces[3].group)
    }

    @Test
    fun `an edge is dragged, up to the next sound, and one undo takes it back`() = open { activity ->
        tapAt(activity, mid(1))
        val v = wave(activity)
        val before = draft.cuts[1]
        val low = v.height - 10f
        cuts.track.show(0, 2 * rate) // closer: a fifth of a second is more than a finger's tremble
        touch(v, MotionEvent.ACTION_DOWN, xOf(v, before.end) + 14f, low)
        for (k in 1..5) touch(v, MotionEvent.ACTION_MOVE, xOf(v, before.end + rate / 25 * k) + 14f, low)
        touch(v, MotionEvent.ACTION_UP, xOf(v, before.end + rate / 5) + 14f, low)
        assertEquals(before.start, draft.cuts[1].start)
        assertEquals((before.end + rate / 5) / rate.toDouble(), draft.cuts[1].end / rate.toDouble(), 0.03)
        touch(v, MotionEvent.ACTION_DOWN, xOf(v, draft.cuts[1].end) + 14f, low)
        for (k in 1..5) touch(v, MotionEvent.ACTION_MOVE, xOf(v, draft.cuts[1].end + rate * k) + 14f, low)
        touch(v, MotionEvent.ACTION_UP, xOf(v, draft.cuts[2].start) + 200f, low)
        assertEquals("not over the next one", draft.cuts[2].start, draft.cuts[1].end)
        icon(activity, activity.getString(R.string.part_undo))
        icon(activity, activity.getString(R.string.part_undo))
        assertEquals(before, draft.cuts[1])
    }

    @Test
    fun `a tap on an edge's flag changes nothing`() = open { activity ->
        tapAt(activity, draft.cuts[5].end + rate / 2) // a free place: what would be added has the edges
        val before = checkNotNull(cuts.range)
        val v = wave(activity)
        for (x in listOf(xOf(v, before.start) - 14f, xOf(v, before.end) + 14f)) {
            touch(v, MotionEvent.ACTION_DOWN, x, v.height - 10f)
            touch(v, MotionEvent.ACTION_UP, x, v.height - 10f)
            assertEquals(before, cuts.range)
        }
        assertEquals(-1, cuts.picked)
    }

    @Test
    fun `turned on its side in the middle, the page keeps the sounds, the one picked and each step`() {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.MY_SOUNDS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            var activity: Activity = controller.setup().get()
            idle()
            MySounds.importFile(activity, Uri.parse("content://test/taps.mp3")) { _, _ -> MemorySource(recording(), rate) }
            idle()
            tap(activity, R.string.part_auto)
            tapAt(activity, mid(2))
            tap(activity, R.string.cut_delete)
            val left = draft.cuts
            val picked = cuts.picked
            RuntimeEnvironment.setQualifiers("w891dp-h411dp-land-mdpi")
            controller.configurationChange()
            controller.recreate()
            idle()
            activity = controller.get()
            assertTrue("wider now", wave(activity).width > 600)
            assertEquals(left, draft.cuts)
            assertEquals(picked, cuts.picked)
            icon(activity, activity.getString(R.string.part_undo))
            assertEquals(6, draft.pieces.size)
            icon(activity, activity.getString(R.string.part_redo))
            assertEquals(left, draft.cuts)
        }
    }

    @Test
    fun `the buttons move an edge by a hundredth of a second`() = open { activity ->
        val before = draft.cuts[0]
        icon(activity, activity.getString(R.string.cut_later, activity.getString(R.string.part_end)))
        assertEquals(before.end + rate / 100, draft.cuts[0].end)
        icon(activity, activity.getString(R.string.cut_earlier, activity.getString(R.string.part_start)))
        assertEquals(before.start - rate / 100, draft.cuts[0].start)
    }

    @Test
    fun `split at the marker, join again, delete`() = open { activity ->
        tapAt(activity, mid(1))
        tapAt(activity, mid(1) + rate / 50) // on the sound picked: only the marker moves
        assertEquals(1, cuts.picked)
        tap(activity, R.string.cut_split)
        assertEquals(7, draft.pieces.size)
        tap(activity, R.string.cut_join)
        assertEquals(6, draft.pieces.size)
        tap(activity, R.string.cut_delete)
        assertEquals(5, draft.pieces.size)
        assertEquals("the next one is picked", 1, cuts.picked)
        tapAt(activity, mid(4))
        assertFalse("the last one has no next", shown(activity, R.string.cut_join)!!.isEnabled)
    }

    @Test
    fun `by hand it starts from nothing, a sound is added where the edges are, and saved on its keys`() = open(byHand = true) { activity ->
        assertTrue(draft.pieces.isEmpty())
        assertNotNull(shown(activity, R.string.cut_none_yet))
        assertFalse("nothing to save", shown(activity, R.string.my_sounds_save)!!.isEnabled)
        tapAt(activity, rate / 2 + rate / 10)
        assertNotNull(cuts.range)
        tap(activity, R.string.cut_add)
        assertEquals(1, draft.pieces.size)
        assertEquals("the new one is picked", 0, cuts.picked)
        tapAt(activity, 2 * rate + rate / 10)
        assertEquals(-1, cuts.picked)
        tap(activity, R.string.my_sounds_group_enter)
        tap(activity, R.string.cut_add)
        assertEquals(listOf(PieceGroup.LETTERS, PieceGroup.ENTER), draft.pieces.map { it.group })
        val lengths = draft.pieces.map { it.length }
        tap(activity, R.string.my_sounds_save)
        assertNull(MySounds.draft)
        val saved = UserPacks.list(UserPacks.root(app)).single()
        val (_, pieces) = UserPacks.pieces(UserPacks.root(app), saved.id)!!
        assertEquals(lengths, pieces.map { it.first.size })
        assertEquals(1, saved.sounds.getValue(KeySound.ENTER).files.size)
        assertNotNull("back on My sounds, with the keyboard", shown(activity, R.string.my_sounds_record))
    }

    @Test
    fun `without a letter sound it says so and keeps the sounds`() = open(byHand = true) { activity ->
        tap(activity, R.string.my_sounds_group_space)
        tap(activity, R.string.cut_add)
        assertNotNull(shown(activity, R.string.cut_no_letters) ?: views(activity).filterIsInstance<TextView>().first { it.text.contains(activity.getString(R.string.cut_no_letters)) })
        tap(activity, R.string.my_sounds_save)
        assertNotNull(shown(activity, R.string.my_sounds_need_letter))
        assertEquals(1, draft.pieces.size)
    }

    @Test
    fun `a recording opens its sounds at once, they wait when the page is left, and are dropped on request`() {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.MY_SOUNDS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            MySounds.recorded(Recording(Pcm(recording(), rate), stopAt = null))
            idle()
            assertEquals(1, views(activity).count { it is BandsView })
            activity.onBackPressed()
            idle()
            assertNotNull(shown(activity, R.string.cut_waiting))
            assertEquals(6, draft.pieces.size)
            tap(activity, R.string.cut_continue)
            assertEquals(1, views(activity).count { it is BandsView })
            tap(activity, R.string.cut_drop)
            assertNull(MySounds.draft)
            assertNull(MySounds.part)
            assertNotNull(shown(activity, R.string.my_sounds_record))
        }
    }

    @Test
    fun `Back goes to the file's part, and sounds changed by hand are not replaced without a question`() = open { activity ->
        tap(activity, R.string.cut_delete)
        activity.onBackPressed()
        idle()
        assertEquals(1, views(activity).count { it is PartView })
        tap(activity, R.string.part_auto)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals("kept until the answer", 5, draft.pieces.size)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(6, draft.pieces.size)
        assertEquals(1, views(activity).count { it is BandsView })
    }

    @Test
    fun `the length is chosen for the sounds found, not for one cut by hand`() = open { activity ->
        icon(activity, activity.getString(R.string.cut_later, activity.getString(R.string.part_end)))
        val own = draft.cuts[0]
        MySounds.cuts!!.step(draft.withLimit(com.github.dm17ryk.smartaikeyboard.sound.LengthLimit.SHORT))
        assertEquals(own, cuts.draft.cuts[0])
    }

    @Test
    fun `without a pause it says so, and cuts evenly or by hand`() = open(x = FloatArray(3 * OwnSoundSignals.RATE) { (0.5 * kotlin.math.sin(it / 20.0)).toFloat() }) { activity ->
        assertTrue(draft.noPause)
        assertNotNull(shown(activity, R.string.my_sounds_no_pause))
        assertNotNull(cuts.range)
        tap(activity, R.string.my_sounds_even_cut)
        assertTrue(draft.pieces.size > 1)
        assertNull(shown(activity, R.string.my_sounds_no_pause))
    }
}
