package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.sound.KeySound
import com.github.dm17ryk.smartaikeyboard.sound.LengthLimit
import com.github.dm17ryk.smartaikeyboard.sound.MemorySource
import com.github.dm17ryk.smartaikeyboard.sound.OwnSoundSignals
import com.github.dm17ryk.smartaikeyboard.sound.PartPlayer
import com.github.dm17ryk.smartaikeyboard.sound.Pcm
import com.github.dm17ryk.smartaikeyboard.sound.PieceGroup
import com.github.dm17ryk.smartaikeyboard.sound.PiecePlayer
import com.github.dm17ryk.smartaikeyboard.sound.Recording
import com.github.dm17ryk.smartaikeyboard.sound.UserPacks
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
        assertTrue(says(activity, activity.getString(R.string.cut_on_key, activity.getString(R.string.my_sounds_group_space), "4")))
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
    fun `the picked sound is heard as it will be saved after a change too, and the big player stops`() = open { activity ->
        tapAt(activity, mid(1))
        icon(activity, activity.getString(R.string.cut_later, activity.getString(R.string.part_end)))
        val marker = cuts.marker
        views(activity).first { it.contentDescription?.toString() == activity.getString(R.string.part_play) }.performClick()
        assertTrue("the recording plays", PartPlayer.playing)
        views(activity).first { it.contentDescription?.toString() == activity.getString(R.string.cut_hear) }.performClick()
        assertFalse(PartPlayer.playing)
        assertArrayEquals("to the sample", draft.pieces[1].samples, PiecePlayer.last, 0f)
        idle()
        assertEquals("still picked", 1, cuts.picked)
        PiecePlayer.stop()
        assertNull("not kept", PiecePlayer.last)
        assertEquals("the marker stays", marker, cuts.marker)
        // No sound picked: nothing to hear.
        tapAt(activity, draft.cuts[5].end + rate / 2)
        assertTrue(views(activity).none { it.contentDescription?.toString() == activity.getString(R.string.cut_hear) })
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
        MySounds.cuts!!.step(draft.withLimit(LengthLimit.SHORT))
        assertEquals(own, cuts.draft.cuts[0])
    }

    /** My sounds, opened with [before] done on the page; the worker's tasks wait in [later] when it is given. */
    private fun mySounds(later: MutableList<Runnable>? = null, test: (SettingsActivity) -> Unit) {
        if (later != null) MySounds.worker = Executor { later += it }
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.MY_SOUNDS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            controller.setup()
            idle()
            test(controller.get())
        }
    }

    @Test
    fun `a saved pack cannot be edited over sounds that wait, and what waits is what is saved`() {
        val old = UserPacks.write(UserPacks.root(app), "mine_1", "Desk", rate, listOf(FloatArray(rate / 10) { 0.1f } to PieceGroup.LETTERS))!!
        mySounds { activity ->
            MySounds.recorded(Recording(Pcm(recording(), rate), stopAt = null))
            idle()
            tap(activity, R.string.cut_delete) // work by hand
            activity.onBackPressed()
            idle()
            assertFalse("Edit is off", shown(activity, R.string.my_sounds_edit)!!.isEnabled)
            MySounds.edit(activity, old.id) // as a tap that came just before
            idle()
            assertEquals(5, draft.pieces.size)
            // Another name for the pack, or its end, is nothing to what waits.
            tap(activity, R.string.my_sounds_delete)
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            idle()
            tap(activity, R.string.cut_continue)
            assertEquals(5, draft.pieces.size)
            tap(activity, R.string.my_sounds_save)
            val saved = UserPacks.list(UserPacks.root(app)).single()
            assertEquals(5, saved.sounds.filterKeys { PieceGroup.of(it) != null }.values.sumOf { it.files.size })
        }
    }

    private fun act(v: View, says: String) {
        val info = AccessibilityNodeInfo.obtain().also { v.onInitializeAccessibilityNodeInfo(it); v.accessibilityDelegate?.onInitializeAccessibilityNodeInfo(v, it) }
        val action = checkNotNull(info.actionList.firstOrNull { it.label?.toString()?.contains(says) == true }) { info.actionList.toString() }
        assertTrue(v.performAccessibilityAction(action.id, null))
        idle()
    }

    @Test
    fun `without touch the marker is moved, a sound split there, and one added there`() = open { activity ->
        tapAt(activity, mid(1))
        val v = wave(activity)
        val from = cuts.marker
        assertTrue(v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null))
        assertEquals("a tenth of a second on", from + rate / 10, cuts.marker)
        assertTrue(v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null))
        act(v, "hundredth of a second later")
        assertEquals(from + rate / 100, cuts.marker)
        act(v, "hundredth of a second earlier")
        assertEquals(from, cuts.marker)
        tap(activity, R.string.cut_split)
        assertEquals(listOf(from, from), listOf(draft.cuts[1].end, draft.cuts[2].start))
        // On to where there is no sound: one can be added there.
        repeat(4) { if (cuts.picked >= 0) v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null) }
        idle()
        assertEquals(-1, cuts.picked)
        tap(activity, R.string.cut_add)
        assertEquals(8, draft.pieces.size)
    }

    @Test
    fun `a drag that ends where it began is no step, and what was undone can still be done again`() = open { activity ->
        tap(activity, R.string.cut_delete)
        icon(activity, activity.getString(R.string.part_undo))
        val before = draft
        val e = cuts.edges!!
        cuts.during(end = e.end + rate / 50)
        cuts.during(end = e.end)
        cuts.done()
        assertFalse("no step", cuts.canUndo)
        assertTrue("redo stays", cuts.canRedo)
        assertFalse("nor cut by hand now", cuts.draft.pieces[0].byHand)
        assertEquals(before.cuts, cuts.draft.cuts)
    }

    @Test
    fun `undo of another length brings the row and the next cut back too`() = open { activity ->
        val was = MySounds.limit
        tap(activity, R.string.my_sounds_length_short)
        assertEquals(LengthLimit.SHORT, MySounds.limit)
        icon(activity, activity.getString(R.string.part_undo))
        assertEquals(was, draft.limit)
        assertEquals(was, MySounds.limit)
        val chosen = views(activity).filterIsInstance<com.google.android.material.button.MaterialButton>().filter { it.isChecked }.map { it.text.toString() }
        assertFalse("$chosen", activity.getString(R.string.my_sounds_length_short) in chosen)
        assertTrue("$chosen", activity.getString(R.string.my_sounds_length_medium) in chosen)
    }

    @Test
    fun `sounds changed by hand are not dropped without a question, on either page`() = open { activity ->
        tap(activity, R.string.cut_delete)
        tap(activity, R.string.cut_drop)
        assertNotNull("kept until the answer", MySounds.draft)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        idle()
        assertEquals(5, draft.pieces.size)
        (activity as SettingsActivity).open(SettingsPage.MY_SOUNDS)
        idle()
        tap(activity, R.string.cut_drop)
        assertNotNull(MySounds.draft)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        assertNull(MySounds.draft)
    }

    @Test
    fun `changes older than the steps kept are asked about too, and with none left it does not ask`() = open { activity ->
        assertFalse(cuts.edited)
        tap(activity, R.string.cut_delete)
        // More steps than are kept: the first one, the sound removed, can no longer be undone.
        repeat(201) { cuts.step(draft.withGroup(0, if (it % 2 == 0) PieceGroup.SPACE else PieceGroup.LETTERS)) }
        while (cuts.canUndo) cuts.undo()
        assertEquals(5, draft.pieces.size)
        icon(activity, activity.getString(R.string.cut_next))
        tap(activity, R.string.cut_drop)
        assertNotNull("asked first", MySounds.draft)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        assertNull(MySounds.draft)
        MySounds.showForTests(com.github.dm17ryk.smartaikeyboard.sound.SoundDraft.ofFiltered(Pcm(recording(), rate)))
        cuts.step(draft.without(0))
        assertTrue(cuts.edited)
        cuts.undo()
        assertFalse("as it was cut", cuts.edited)
    }

    @Test
    fun `turned while it asks whether to drop them, the sounds stay and it asks again`() {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.MY_SOUNDS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            var activity: Activity = controller.setup().get()
            idle()
            MySounds.importFile(activity, Uri.parse("content://test/taps.mp3")) { _, _ -> MemorySource(recording(), rate) }
            idle()
            tap(activity, R.string.part_auto)
            tap(activity, R.string.cut_delete)
            tap(activity, R.string.cut_drop)
            val first = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(first.isShowing)
            RuntimeEnvironment.setQualifiers("w891dp-h411dp-land-mdpi")
            controller.configurationChange()
            controller.recreate()
            idle()
            activity = controller.get()
            assertEquals("kept: nobody answered", 5, draft.pieces.size)
            assertEquals(1, views(activity).count { it is BandsView })
            tap(activity, R.string.cut_drop)
            val second = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue("asks again", second !== first && second.isShowing)
            second.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            idle()
            assertNull(MySounds.draft)
        }
    }

    @Test
    fun `sounds found after My sounds was left wait there, and do not open by themselves`() {
        val later = mutableListOf<Runnable>()
        mySounds(later) { activity ->
            MySounds.recorded(Recording(Pcm(recording(), rate), stopAt = null))
            activity.open(SettingsPage.VIBRATION)
            idle()
            MySounds.listen { } // the page left is held weakly: on a phone it is gone by now
            later.forEach(Runnable::run)
            idle()
            activity.open(SettingsPage.MY_SOUNDS)
            idle()
            assertTrue("not the cutting page", views(activity).none { it is BandsView })
            assertNotNull(shown(activity, R.string.cut_waiting))
        }
    }

    @Test
    fun `sounds found on My sounds open by themselves, also after a turn of the phone meanwhile`() {
        val later = mutableListOf<Runnable>()
        mySounds(later) { activity ->
            MySounds.recorded(Recording(Pcm(recording(), rate), stopAt = null))
            activity.open(SettingsPage.VIBRATION)
            activity.open(SettingsPage.MY_SOUNDS)
            idle()
            later.forEach(Runnable::run)
            idle()
            assertEquals(1, views(activity).count { it is BandsView })
        }
    }

    @Test
    fun `TalkBack says the times as a drag ends, not on its way`() {
        val manager = shadowOf(app.getSystemService(AccessibilityManager::class.java)).also { it.setEnabled(true) }
        fun said() = manager.sentAccessibilityEvents.count { it.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && it.className == TextView::class.java.name }
        open { activity ->
            tapAt(activity, mid(1))
            val v = wave(activity)
            val e = draft.cuts[1]
            val low = v.height - 10f
            cuts.track.show(0, 2 * rate)
            touch(v, MotionEvent.ACTION_DOWN, xOf(v, e.end) + 14f, low)
            val before = said()
            for (k in 1..5) touch(v, MotionEvent.ACTION_MOVE, xOf(v, e.end + rate / 25 * k) + 14f, low)
            assertTrue("it moved", draft.cuts[1].end > e.end)
            assertEquals("silent on the way", before, said())
            touch(v, MotionEvent.ACTION_UP, xOf(v, e.end + rate / 5) + 14f, low)
            assertTrue("said at the end", said() > before)
        }
    }

    @Test
    fun `21 sounds read right in Russian`() {
        RuntimeEnvironment.setQualifiers("ru-w411dp-h891dp-mdpi")
        val x = OwnSoundSignals.noise(12.0, rms = 0.001f)
        for (i in 0 until 21) OwnSoundSignals.burst(x, 300 + 500 * i, 200, 0.5f, 400.0)
        open(x = x) { activity ->
            assertEquals(21, draft.pieces.size)
            assertTrue(says(activity, "21 звук."))
            assertFalse("not of one sound only", says(activity, "Коснитесь его"))
            while (draft.pieces.any { it.group != PieceGroup.LETTERS }) {
                cuts.step(draft.withGroup(draft.pieces.indexOfFirst { it.group != PieceGroup.LETTERS }, PieceGroup.LETTERS))
            }
            MySounds.update(cuts.draft)
            icon(activity, activity.getString(R.string.cut_next))
            assertTrue(says(activity, "На буквах 21 звук: 1, 2"))
            assertTrue("they take turns", says(activity, "по очереди"))
        }
    }

    /** Six sounds; the second is two, 30 ms apart; with a stray click before them all when [click]. */
    private fun quick(click: Boolean = false): FloatArray {
        val x = OwnSoundSignals.noise(4.5, rms = 0.0005f)
        for (t in listOf(800, 1300, 1480, 2000, 2500, 3000, 3500)) OwnSoundSignals.burst(x, t, 150, 0.4f, 500.0)
        if (click) OwnSoundSignals.burst(x, 300, 9, 0.02f, 900.0)
        return x
    }

    @Test
    fun `cut finer parts all the sounds or the one picked, as one step, and says when nothing came of it`() = open(x = quick()) { activity ->
        assertEquals(6, draft.pieces.size)
        val before = draft.cuts
        tap(activity, R.string.cut_finer_one)
        assertEquals("the first one is whole", before, draft.cuts)
        assertTrue(says(activity, activity.getString(R.string.cut_finer_none)))
        assertFalse("no step", cuts.canUndo)
        tapAt(activity, mid(1))
        assertFalse("said until something else is done", says(activity, activity.getString(R.string.cut_finer_none)))
        tap(activity, R.string.cut_finer_one)
        assertEquals(7, draft.pieces.size)
        assertEquals("its first part is picked", 1, cuts.picked)
        icon(activity, activity.getString(R.string.part_undo))
        assertEquals("one step", before, draft.cuts)
        assertFalse(cuts.canUndo)
        tap(activity, R.string.cut_finer_all)
        assertEquals(7, draft.pieces.size)
        tap(activity, R.string.cut_finer_all)
        assertTrue(says(activity, activity.getString(R.string.cut_finer_none)))
    }

    @Test
    fun `cut all finer with a free place picked keeps it picked`() = open(x = quick()) { activity ->
        tapAt(activity, draft.cuts[5].end + rate / 2)
        cuts.during(start = cuts.range!!.start + rate / 50)
        val at = checkNotNull(cuts.range)
        tap(activity, R.string.cut_finer_all)
        assertEquals(7, draft.pieces.size)
        assertEquals(-1, cuts.picked)
        assertEquals("the same stretch, as long as it was dragged", at, cuts.range)
        repeat(2) { tap(activity, R.string.cut_finer_all) }
        assertTrue(says(activity, activity.getString(R.string.cut_finer_none)))
        assertEquals("nothing split, nothing moved", at, cuts.range)
        assertTrue(shown(activity, R.string.cut_add)!!.isEnabled)
        assertFalse(says(activity, activity.getString(R.string.cut_full)))
    }

    @Test
    fun `a click left out is said, seen, heard and taken back, by touch and by its own line`() = open(x = quick(click = true)) { activity ->
        assertEquals(6, draft.pieces.size)
        assertTrue(says(activity, activity.resources.getQuantityString(R.plurals.cut_left_count, 1, 1)))
        val click = draft.leftOut.single()
        val at = activity.getString(R.string.cut_left_out, PartTime.hundredths(click.extent!!.start, rate))
        assertTrue(says(activity, at))
        // Touched a little beside its narrow band, it is heard: the marker goes there, no sound is picked instead.
        tapAt(activity, click.extent!!.start - rate / 25)
        assertEquals(click.extent!!.start, cuts.marker)
        assertEquals("nothing changed", 0, cuts.picked)
        icon(activity, activity.getString(R.string.part_play) + ". " + at)
        assertFalse(cuts.canUndo)
        tap(activity, R.string.cut_take_back)
        assertEquals(7, draft.pieces.size)
        assertEquals("it is picked now", 0, cuts.picked)
        assertEquals(click.extent, draft.cuts[0])
        assertFalse(says(activity, at))
        icon(activity, activity.getString(R.string.part_undo))
        assertEquals(6, draft.pieces.size)
        assertTrue("left out again", says(activity, at))
    }

    @Test
    fun `an edge dragged over a click says so once it is there, and there and back is no step`() = open(x = quick(click = true)) { activity ->
        val click = draft.leftOut.single()
        val start = draft.cuts[0].start
        cuts.during(start = click.extent!!.start)
        cuts.during(start = start)
        cuts.done()
        assertFalse("there and back", cuts.canUndo)
        assertEquals(1, draft.leftOut.size)

        val left = activity.resources.getQuantityString(R.plurals.cut_left_count, 1, 1)
        val covered = activity.resources.getQuantityString(R.plurals.cut_covered_count, 1, 1)
        val v = wave(activity)
        val low = v.height - 10f
        cuts.track.show(0, 2 * rate)
        touch(v, MotionEvent.ACTION_DOWN, xOf(v, start) - 14f, low)
        for (k in 1..6) touch(v, MotionEvent.ACTION_MOVE, xOf(v, start - rate / 10 * k) - 14f, low)
        assertTrue("over it", draft.leftOut.isEmpty())
        assertTrue("the page stays still under the finger", says(activity, left))
        touch(v, MotionEvent.ACTION_UP, xOf(v, start - rate / 10 * 6) - 14f, low)
        assertTrue(says(activity, covered))
        assertFalse(says(activity, left))
        icon(activity, activity.getString(R.string.part_undo))
        assertTrue(says(activity, left))
        assertFalse(says(activity, covered))
    }

    @Test
    fun `a second finger on Take it back while an edge covers another click brings back its own`() =
        open(x = quick(click = true).also { OwnSoundSignals.burst(it, 4100, 9, 0.02f, 900.0) }) { activity ->
            val (first, second) = draft.leftOut
            val button = views(activity).filterIsInstance<TextView>().last { it.text.toString() == activity.getString(R.string.cut_take_back) }
            val v = wave(activity)
            val start = draft.cuts[0].start
            cuts.track.show(0, 2 * rate)
            touch(v, MotionEvent.ACTION_DOWN, xOf(v, start) - 14f, v.height - 10f)
            for (k in 1..6) touch(v, MotionEvent.ACTION_MOVE, xOf(v, start - rate / 10 * k) - 14f, v.height - 10f)
            assertEquals("the first is under the sound", listOf(second.extent), draft.leftOut.map { it.extent })
            button.performClick()
            idle()
            assertEquals(second.extent, draft.cuts.last())
            assertTrue(first.extent!!.start < draft.cuts[1].start)
            assertTrue(draft.leftOut.isEmpty())
        }

    @Test
    fun `each Take it back says which sound it is of`() = open(x = quick(click = true)) { activity ->
        val at = activity.getString(R.string.cut_left_out, PartTime.hundredths(draft.leftOut.single().extent!!.start, rate))
        assertEquals(activity.getString(R.string.cut_take_back) + ". " + at, shown(activity, R.string.cut_take_back)!!.contentDescription)
    }

    @Test
    fun `with large letters Take it back stands under its line`() {
        for ((scale, under) in listOf(1f to false, 2f to true)) {
            MySounds.reset()
            RuntimeEnvironment.setFontScale(scale)
            open(x = quick(click = true)) { activity ->
                val at = activity.getString(R.string.cut_left_out, PartTime.hundredths(draft.leftOut.single().extent!!.start, rate))
                fun top(v: View) = IntArray(2).also(v::getLocationInWindow)[1]
                val line = views(activity).filterIsInstance<TextView>().first { it.text.toString() == at }
                assertEquals("at $scale", under, top(shown(activity, R.string.cut_take_back)!!) >= top(line) + line.height)
            }
        }
    }

    @Test
    fun `the two buttons that split say what they do`() = open(x = quick()) { activity ->
        val hint = activity.getString(R.string.cut_finer_hint)
        assertTrue(says(activity, hint))
        for (name in listOf(R.string.cut_finer_one, R.string.cut_finer_all)) {
            assertEquals(activity.getString(name) + ". " + hint, shown(activity, name)!!.contentDescription)
        }
    }

    @Test
    fun `with a whole minute shown, a tap a second from a click is not on it`() {
        val x = OwnSoundSignals.noise(60.0, rms = 0.0005f)
        for (i in 0 until 6) OwnSoundSignals.burst(x, 1000 + 700 * i, 150, 0.4f, 500.0)
        OwnSoundSignals.burst(x, 10_000, 9, 0.02f, 900.0)
        open(x = x) { activity ->
            assertEquals(1, draft.leftOut.size)
            cuts.track.show(0, x.size)
            tapAt(activity, 11 * rate)
            assertEquals("a free place, to add a sound at", -1, cuts.picked)
            assertEquals(11.0, cuts.marker / rate.toDouble(), 0.2)
        }
    }

    @Test
    fun `more sounds than a pack takes are told`() {
        val x = OwnSoundSignals.noise(16.0, rms = 0.001f)
        for (i in 0 until 30) OwnSoundSignals.burst(x, 300 + 500 * i, 150, 0.5f, 400.0)
        open(x = x) { activity ->
            assertEquals(24, draft.pieces.size)
            assertTrue(says(activity, activity.getString(R.string.cut_limit, 24)))
        }
    }

    @Test
    fun `where no sound can be added the page says why - the gap is too narrow, or the pack is full`() {
        open { activity ->
            val next = draft.cuts[1].start
            cuts.during(end = next - rate / 100)
            cuts.done()
            cuts.track.show(next - rate / 10, rate / 5)
            tapAt(activity, next - rate / 200)
            assertEquals(-1, cuts.picked)
            assertNull(cuts.range)
            assertTrue(says(activity, "No room for another sound here"))
            assertFalse(shown(activity, R.string.cut_add)!!.isEnabled)
        }
        MySounds.reset()
        val x = OwnSoundSignals.noise(14.0, rms = 0.001f)
        for (i in 0 until 24) OwnSoundSignals.burst(x, 300 + 500 * i, 200, 0.5f, 400.0)
        open(x = x) { activity ->
            assertEquals(24, draft.pieces.size)
            tapAt(activity, draft.cuts[0].end + rate / 10)
            assertEquals(-1, cuts.picked)
            assertTrue(says(activity, activity.getString(R.string.cut_most, 24)))
            assertTrue("it names the number", says(activity, "24 sounds is the most"))
            assertFalse(shown(activity, R.string.cut_add)!!.isEnabled)
        }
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
