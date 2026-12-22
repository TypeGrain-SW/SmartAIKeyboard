package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.sound.KeySound
import com.github.dm17ryk.smartaikeyboard.sound.KeySoundPlayer
import com.github.dm17ryk.smartaikeyboard.sound.OwnSoundSignals
import com.github.dm17ryk.smartaikeyboard.sound.Pcm
import com.github.dm17ryk.smartaikeyboard.sound.PieceGroup
import com.github.dm17ryk.smartaikeyboard.sound.SoundChoice
import com.github.dm17ryk.smartaikeyboard.sound.SoundDraft
import com.github.dm17ryk.smartaikeyboard.sound.SoundPack
import com.github.dm17ryk.smartaikeyboard.sound.SoundProfile
import com.github.dm17ryk.smartaikeyboard.sound.UserPacks
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.Executor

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
            MySounds.importFile(activity, Uri.parse("content://test/taps.m4a"), decoder = { _, _, _ -> recording() })
            idle()
            val draft = checkNotNull(MySounds.draft)
            assertEquals(4, draft.pieces.size)
            assertTrue(draft.pieces.all { it.group == PieceGroup.LETTERS })
            val play = activity.getString(R.string.my_sounds_play)
            assertEquals(4, views(activity).count { it.contentDescription?.startsWith("$play. ") == true })
            assertNotNull(views(activity).firstOrNull { it.contentDescription == activity.getString(R.string.my_sounds_waveform) })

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
            MySounds.importFile(activity, Uri.parse("content://test/taps.m4a"), decoder = { _, _, _ -> recording() })
            idle()
        }
        open(SettingsPage.MY_SOUNDS) { activity ->
            assertEquals(4, checkNotNull(MySounds.draft).pieces.size)
            val play = activity.getString(R.string.my_sounds_play)
            assertEquals(4, views(activity).count { it.contentDescription?.startsWith("$play. ") == true })
        }
    }

    @Test
    fun `a file that cannot be read, or no microphone, says so`() {
        open(SettingsPage.MY_SOUNDS) { activity ->
            MySounds.importFile(activity, Uri.parse("content://test/broken"), decoder = { _, _, _ -> null })
            idle()
            assertNull(MySounds.draft)
            assertNotNull(views(activity).firstOrNull { (it as? TextView)?.text == activity.getString(R.string.my_sounds_file_failed) })
            MySounds.noMicrophone()
            assertNotNull(views(activity).firstOrNull { (it as? TextView)?.text == activity.getString(R.string.my_sounds_no_mic) })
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
}
