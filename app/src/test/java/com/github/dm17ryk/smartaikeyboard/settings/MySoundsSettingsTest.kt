package com.github.dm17ryk.smartaikeyboard.settings

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.sound.KeySound
import com.github.dm17ryk.smartaikeyboard.sound.KeySoundPlayer
import com.github.dm17ryk.smartaikeyboard.sound.MemorySource
import com.github.dm17ryk.smartaikeyboard.sound.NoSoundTrackException
import com.github.dm17ryk.smartaikeyboard.sound.OwnSoundSignals
import com.github.dm17ryk.smartaikeyboard.sound.Pcm
import com.github.dm17ryk.smartaikeyboard.sound.PieceGroup
import com.github.dm17ryk.smartaikeyboard.sound.Recording
import com.github.dm17ryk.smartaikeyboard.sound.RecordingCleanup
import com.github.dm17ryk.smartaikeyboard.sound.SoundChoice
import com.github.dm17ryk.smartaikeyboard.sound.SoundDraft
import com.github.dm17ryk.smartaikeyboard.sound.SoundPack
import com.github.dm17ryk.smartaikeyboard.sound.SoundProfile
import com.github.dm17ryk.smartaikeyboard.sound.SoundSource
import com.github.dm17ryk.smartaikeyboard.sound.UserPacks
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

/**
 * My sounds (#542) in Settings: an own pack is a card among the sounds; a file is cleaned and cut into
 * sounds shown one by one, saved as a pack that the keys then play; a pack can be deleted.
 */
@RunWith(RobolectricTestRunner::class)
class MySoundsSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val root get() = UserPacks.root(app)

    @Before
    fun setUp() {
        FirstRunHelp.step(app).markShown()
        MySounds.reset()
        MySounds.worker = Executor { it.run() }
        MySounds.reader = Executor { it.run() }
    }

    @After
    fun tearDown() {
        MySounds.reset()
        root.deleteRecursively()
    }

    private fun open(page: SettingsPage, test: (Activity) -> Unit) {
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            test(activity)
        }
    }

    private fun views(activity: Activity) = descendants(activity.window.decorView)

    private fun button(activity: Activity, text: Int): View =
        views(activity).filterIsInstance<TextView>().first { it.text == activity.getString(text) && it.isShown }

    /** Four sounds with pauses, over a quiet hiss: a recording of four key presses. */
    private fun recording(): Pcm {
        val x = OwnSoundSignals.noise(1.5, rms = 0.002f)
        listOf(150, 450, 750, 1050).forEach { OwnSoundSignals.click(x, it, 0.6f, seed = it.toLong()) }
        return Pcm(x, OwnSoundSignals.RATE)
    }

    /** Picks a file holding [recording], and cuts all of it on the page that opens (#702). */
    private fun importAndCut(activity: Activity) {
        MySounds.importFile(activity, Uri.parse("content://test/taps.m4a")) { _, _ -> MemorySource(recording().samples, OwnSoundSignals.RATE) }
        idle()
        button(activity, R.string.part_auto).performClick()
        idle()
    }

    /** A file that cannot be read, or that has no sound. */
    private fun badFile(failure: () -> Int?) = object : SoundSource {
        override fun rate(): Int? = failure()
        override fun lengthHint(): Int = 0
        override fun read(from: Int, onSamples: (FloatArray, Int) -> Boolean): Boolean = false
    }

    private fun savedPack(name: String): SoundPack {
        root.mkdirs()
        val pieces = SoundDraft.of(recording()).pieces.map { it.samples to it.group }
        return UserPacks.write(root, UserPacks.newId(root), name, OwnSoundSignals.RATE, pieces)!!
    }

    @Test
    fun `an own pack is a card among the sounds, and picking it plays it on the keys`() {
        val pack = savedPack("Desk")
        open(SettingsPage.VIBRATION) { activity ->
            val player = KeySoundPlayer.get(app)
            val card = views(activity).first { it.hasOnClickListeners() && it.contentDescription?.startsWith("Desk.") == true }
            card.performClick()
            idle()
            assertEquals(pack.id, SoundPrefs(app).choice)
            assertEquals(pack.id, player.mine)
            assertEquals(SoundProfile.NONE, player.profile)
            assertNull("a chosen own pack is never quiet for want of a sound", player.quietReason())
            // My sounds opens from here.
            assertNotNull(views(activity).filterIsInstance<TextView>().firstOrNull { it.text == activity.getString(R.string.my_sounds_title) })
        }
    }

    @Test
    fun `a sound file is cut into sounds, shown one by one, and saved as the sound the keys play`() {
        open(SettingsPage.MY_SOUNDS) { activity ->
            importAndCut(activity)
            val draft = checkNotNull(MySounds.draft)
            assertEquals(4, draft.pieces.size)
            assertTrue(draft.pieces.all { it.group == PieceGroup.LETTERS })
            assertEquals(1, views(activity).count { it is BandsView })

            // The last sound goes to Space; another is left out.
            MySounds.update(draft.withGroup(3, PieceGroup.SPACE).without(0))
            button(activity, R.string.my_sounds_save).performClick()
            idle()
            assertNull("the sounds being made, and the recording with them, are gone", MySounds.draft)
            val saved = UserPacks.list(root).single()
            assertEquals(activity.getString(R.string.my_sounds_default_name), saved.name)
            assertEquals(2, saved.sounds.getValue(KeySound.LETTER).files.size)
            assertEquals(1, saved.sounds.getValue(KeySound.SPACE).files.size)
            assertEquals(saved.id, SoundPrefs(app).choice)
            assertEquals(saved.id, KeySoundPlayer.get(app).mine)
            assertEquals(R.string.my_sounds_saved, MySounds.message)
            // Only the cut sounds are kept: the pack's manifest and its WAV files, nothing else.
            assertEquals(listOf(saved.id), root.list()!!.toList())
            assertTrue(UserPacks.dir(root, saved.id).list()!!.all { it == SoundPack.MANIFEST || it.endsWith(".wav") })
            // The page is back to the list, with the new pack in use.
            assertNotNull(views(activity).filterIsInstance<TextView>().firstOrNull { it.text.contains(activity.getString(R.string.my_sounds_in_use)) })
        }
    }

    @Test
    fun `the page opens again on the sounds just cut, after a turn of the phone or a way back`() {
        open(SettingsPage.MY_SOUNDS) { activity ->
            importAndCut(activity)
        }
        open(SettingsPage.MY_SOUNDS) { activity ->
            assertEquals(4, checkNotNull(MySounds.draft).pieces.size)
            // They wait on My sounds, and go on from there.
            button(activity, R.string.cut_continue).performClick()
            idle()
            assertEquals(1, views(activity).count { it is BandsView })
        }
    }

    @Test
    fun `a file that cannot be read, or no microphone, says so`() {
        open(SettingsPage.MY_SOUNDS) { activity ->
            MySounds.importFile(activity, Uri.parse("content://test/broken")) { _, _ -> badFile { null } }
            idle()
            assertNull(MySounds.draft)
            assertNotNull(views(activity).firstOrNull { (it as? TextView)?.text == activity.getString(R.string.my_sounds_file_failed) })
            MySounds.noMicrophone()
            assertNotNull(views(activity).firstOrNull { (it as? TextView)?.text == activity.getString(R.string.my_sounds_no_mic) })
        }
    }

    @Test
    fun `a video without sound has its own message (#701)`() {
        open(SettingsPage.MY_SOUNDS) { activity ->
            MySounds.importFile(activity, Uri.parse("content://test/silent.mp4")) { _, _ -> badFile { throw NoSoundTrackException() } }
            idle()
            assertNull(MySounds.draft)
            assertEquals(R.string.my_sounds_no_track, MySounds.message)
            assertNotNull(views(activity).firstOrNull { (it as? TextView)?.text == activity.getString(R.string.my_sounds_no_track) })
        }
    }

    @Test
    fun `the picker offers sound and video files (#701)`() {
        open(SettingsPage.MY_SOUNDS) { activity ->
            button(activity, R.string.my_sounds_pick_file).performClick()
            val asked = shadowOf(activity).nextStartedActivityForResult.intent
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, asked.action)
            assertEquals(listOf("audio/*", "video/*"), asked.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)!!.toList())
        }
    }

    /** The microphone gives [x], then stays quiet until the recording is ended. */
    private fun microphone(x: FloatArray) {
        val at = AtomicInteger()
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowAudioRecord.setSource(object : ShadowAudioRecord.AudioRecordSource {
            override fun readInShortArray(audioData: ShortArray, offsetInShorts: Int, sizeInShorts: Int, isBlocking: Boolean): Int {
                val n = minOf(sizeInShorts, x.size - at.get())
                if (n == 0) Thread.sleep(2)
                for (i in 0 until n) audioData[offsetInShorts + i] = (x[at.get() + i] * 32767).toInt().toShort()
                at.addAndGet(n)
                return n
            }
        })
        heard = { at.get() == x.size }
    }

    private var heard: () -> Boolean = { true }

    /** Runs the main thread until [done], as the recording ends on its own thread. */
    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.nanoTime() + 20_000_000_000
        while (!done()) {
            check(System.nanoTime() < until) { "never: $what" }
            Thread.sleep(5)
            idle()
        }
    }

    private fun touch(view: View, action: Int) {
        val now = SystemClock.uptimeMillis()
        MotionEvent.obtain(now, now, action, view.width / 2f, view.height / 2f, 0).also { view.dispatchTouchEvent(it); it.recycle() }
    }

    @Test
    fun `the tap on Stop ends the recording and is not one of its sounds`() {
        // The microphone's click, three sounds, and the finger's tap as the screen reports it, at the end.
        val x = OwnSoundSignals.noise(2.0, rms = 0.002f)
        listOf(10, 500, 900, 1300, 1980).forEach { OwnSoundSignals.click(x, it, 0.6f, seed = it.toLong()) }
        microphone(x)
        open(SettingsPage.MY_SOUNDS) { activity ->
            MySounds.record(activity)
            assertTrue(MySounds.recording)
            waitFor("all of it recorded") { heard() }
            idle()
            val stop = button(activity, R.string.my_sounds_stop)
            touch(stop, MotionEvent.ACTION_DOWN)
            // The seconds change while the finger is down: the button must stay under it.
            MySounds.tickForTests(2)
            assertSame(stop, button(activity, R.string.my_sounds_stop))
            val time = activity.getString(R.string.my_sounds_recording, 2, RecordingCleanup.MAX_SECONDS)
            assertNotNull(views(activity).firstOrNull { (it as? TextView)?.text == time })
            touch(stop, MotionEvent.ACTION_UP)
            idle()
            waitFor("the sounds") { MySounds.draft != null }
            assertEquals(3, MySounds.draft!!.pieces.size)
        }
    }

    @Test
    fun `a recording with nothing played says that no sounds were found`() {
        val x = OwnSoundSignals.noise(2.0, rms = 0.002f)
        listOf(10, 1980).forEach { OwnSoundSignals.click(x, it, 0.6f, seed = it.toLong()) }
        open(SettingsPage.MY_SOUNDS) { activity ->
            MySounds.recorded(Recording(Pcm(x, OwnSoundSignals.RATE), stopAt = x.size))
            idle()
            assertNull(MySounds.draft)
            assertNotNull(views(activity).firstOrNull { (it as? TextView)?.text == activity.getString(R.string.my_sounds_none_found) })
        }
    }

    /** The line with [text], checked to be whole in the visible part of the page, above the keyboard. */
    private fun assertInView(activity: Activity, text: String, on: String, keyboard: Boolean = true) {
        val line = views(activity).filterIsInstance<TextView>().first { it.text.toString() == text }
        val page = generateSequence(line.parent) { it.parent }.filterIsInstance<PageScrollView>().first()
        val seen = Rect()
        val part = Rect()
        assertTrue("$on: \"$text\" is out of view", line.getGlobalVisibleRect(seen))
        assertTrue(page.getGlobalVisibleRect(part))
        assertEquals("$on: \"$text\" is cut off, $seen in $part", line.height, seen.height())
        assertTrue("$on: $seen in $part", part.contains(seen))
        if (keyboard) assertTrue("$on: the keyboard is under the page", part.bottom < activity.window.decorView.height - 100)
    }

    /** How many times TalkBack was told that a line of text changed by itself (a live region), since the last call. */
    private fun announced(): Int {
        val events = shadowOf(app.getSystemService(AccessibilityManager::class.java)).sentAccessibilityEvents
        val new = events.drop(eventsSeen)
        eventsSeen = events.size
        // Any other view's change is reported by the page around it, not by the view.
        return new.count { it.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && it.className == TextView::class.java.name }
    }

    private var eventsSeen = 0

    @Test
    fun `each message comes into view above the keyboard, on a small phone too, and TalkBack reads it (#691)`() {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setEnabled(true)
        for (phone in listOf("w411dp-h891dp-420dpi", SMALL_PHONE)) {
            RuntimeEnvironment.setQualifiers(phone)
            MySounds.reset()
            root.deleteRecursively()
            savedPack("Desk")
            open(SettingsPage.MY_SOUNDS) { activity ->
                // After work, "Working..." was told first.
                fun check(text: String, afterWork: Boolean = false, keyboard: Boolean = true) {
                    idle()
                    assertInView(activity, text, phone, keyboard)
                    assertEquals("$phone: \"$text\" is read out once", if (afterWork) 2 else 1, announced())
                    // The next message is brought back into view from the top.
                    views(activity).filterIsInstance<PageScrollView>().first().scrollTo(0, 0)
                }
                val quiet = OwnSoundSignals.noise(2.0, rms = 0.002f)
                announced()
                MySounds.recorded(Recording(Pcm(quiet, OwnSoundSignals.RATE), stopAt = quiet.size))
                check(activity.getString(R.string.my_sounds_none_found), afterWork = true)
                MySounds.recorded(null)
                check(activity.getString(R.string.my_sounds_mic_failed))
                MySounds.noMicrophone()
                check(activity.getString(R.string.my_sounds_no_mic))
                MySounds.importFile(activity, Uri.parse("content://test/broken")) { _, _ -> badFile { null } }
                check(activity.getString(R.string.my_sounds_file_failed), afterWork = true)
                MySounds.importFile(activity, Uri.parse("content://test/taps.m4a")) { _, _ -> MemorySource(recording().samples, OwnSoundSignals.RATE) }
                idle()
                announced()
                button(activity, R.string.part_auto).performClick()
                check(activity.resources.getQuantityString(R.plurals.cut_found, 4, 4), keyboard = false)
                // Every sound goes to Space, by the page's buttons.
                repeat(4) { i ->
                    if (i > 0) views(activity).first { it.contentDescription?.toString() == activity.getString(R.string.cut_next) }.performClick()
                    button(activity, R.string.my_sounds_group_space).performClick()
                    idle()
                }
                announced()
                MySounds.save(activity, "Pen")
                check(activity.getString(R.string.my_sounds_need_letter), keyboard = false)
                button(activity, R.string.my_sounds_group_letters).performClick()
                idle()
                announced()
                MySounds.save(activity, "Pen")
                idle()
                // "Working..." was told on the page left behind.
                assertInView(activity, activity.getString(R.string.my_sounds_saved, "Pen"), phone)
                assertTrue(announced() >= 1)
            }
        }
    }

    @Test
    fun `new sounds are shown from the top of the page, wherever it was scrolled (#691)`() {
        RuntimeEnvironment.setQualifiers(SMALL_PHONE)
        savedPack("Desk")
        open(SettingsPage.MY_SOUNDS) { activity ->
            val page = views(activity).filterIsInstance<PageScrollView>().first()
            page.scrollTo(0, 10_000)
            assertTrue(page.scrollY > 0)
            importAndCut(activity)
            assertInView(activity, activity.resources.getQuantityString(R.plurals.cut_found, 4, 4), "small phone", keyboard = false)
        }
    }

    @Test
    fun `the time of a recording comes into view, and is not read out into it (#691)`() {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setEnabled(true)
        RuntimeEnvironment.setQualifiers(SMALL_PHONE)
        microphone(OwnSoundSignals.noise(1.0, rms = 0.002f))
        savedPack("Desk")
        open(SettingsPage.MY_SOUNDS) { activity ->
            announced()
            MySounds.record(activity)
            waitFor("all of it recorded") { heard() }
            idle()
            MySounds.tickForTests(5)
            idle()
            assertInView(activity, activity.getString(R.string.my_sounds_recording, 5, RecordingCleanup.MAX_SECONDS), "small phone")
            assertEquals("nothing said into the recording", 0, announced())
        }
    }

    @Test
    fun `a page drawn again with an old message stays where the user scrolled it (#691)`() {
        RuntimeEnvironment.setQualifiers(SMALL_PHONE)
        savedPack("Desk")
        open(SettingsPage.MY_SOUNDS) { activity ->
            MySounds.noMicrophone()
            idle()
            val page = views(activity).filterIsInstance<PageScrollView>().first()
            assertTrue(page.scrollY > 0)
            page.scrollTo(0, 0)
            button(activity, R.string.my_sounds_use).performClick()
            idle()
            assertEquals(0, page.scrollY)
        }
    }

    @Test
    fun `deleting the pack in use takes the keys back to Follow the skin`() {
        val pack = savedPack("Desk")
        SoundPrefs(app).choice = pack.id
        open(SettingsPage.MY_SOUNDS) { activity ->
            assertEquals(pack.id, KeySoundPlayer.get(app).mine)
            button(activity, R.string.my_sounds_delete).performClick()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            idle()
            assertTrue(UserPacks.list(root).isEmpty())
            assertEquals(SoundChoice.FOLLOW_SKIN, SoundPrefs(app).choice)
            assertNull(KeySoundPlayer.get(app).mine)
        }
    }

    private companion object {
        /** The smallest screen the settings show the keyboard on (a shorter one leaves it out), and a narrow one. */
        const val SMALL_PHONE = "w320dp-h640dp-mdpi"
    }
}
