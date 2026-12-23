package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.Distribution
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.sound.KeySoundPlayer
import com.github.dm17ryk.smartaikeyboard.sound.SoundChoice
import com.github.dm17ryk.smartaikeyboard.sound.SoundGroup
import com.github.dm17ryk.smartaikeyboard.sound.SoundProfile
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * Sound & vibration's sound (#529): Follow the skin first, saying what the skin worn plays, then every pack;
 * a tap keeps the choice and the keyboard's player follows it, and the skin.
 */
@RunWith(RobolectricTestRunner::class)
class SoundSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `Follow the skin plays the worn skin's pack, and a picked pack is kept`() {
        FirstRunHelp.step(app).markShown()
        StylePrefs.save(app, KeyboardStyle().withSkin(Skins.byId("tw_vintage")!!))
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.VIBRATION.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val player = KeySoundPlayer.get(app)
            assertEquals(SoundChoice.FOLLOW_SKIN, player.choice)
            assertEquals(SoundProfile.TYPEWRITER, player.profile)

            val cards = descendants(activity.window.decorView).filter { it.hasOnClickListeners() && it.contentDescription != null }.toList()
            fun card(title: Int): View = cards.first { it.contentDescription.startsWith(activity.getString(title) + ".") }
            val follow = card(R.string.sound_follow_skin)
            val line = activity.getString(R.string.sound_follow_skin_now, activity.getString(R.string.skin_tw_vintage), activity.getString(R.string.sound_typewriter))
            assertTrue(follow.contentDescription.toString(), follow.contentDescription.endsWith(line))
            assertTrue("Follow the skin comes first", cards.indexOf(follow) < cards.indexOf(card(R.string.sound_none)))
            // Every pack is listed, under its group's heading; the adult one is marked 18+.
            val texts = descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            for (heading in SoundGroup.entries.mapNotNull { it.heading }) {
                val h = activity.getString(heading)
                assertTrue("$h is a heading", texts.any { it.equals(h, ignoreCase = true) })
            }
            val adult = activity.getString(R.string.sound_adult_title, activity.getString(R.string.sound_humor))
            assertTrue(adult, adult.endsWith("(18+)"))
            // Only in a build that has the adult pack (the Play build leaves it out, #695).
            assertEquals(adult, Distribution.ADULT_SOUND_PACKS, cards.any { it.contentDescription.startsWith("$adult.") })
            for (p in SoundProfile.offered.filter { !it.adult }) card(p.title)

            card(R.string.sound_wood).performClick()
            idle()
            assertEquals("wood", SoundPrefs(app).choice)
            assertEquals(SoundProfile.WOOD, player.profile)

            // Another skin changes nothing while a pack is chosen; with Follow the skin it does.
            StylePrefs.save(app, KeyboardStyle().withSkin(Skins.byId("hazard_lab")!!))
            idle()
            assertEquals(SoundProfile.WOOD, player.profile)
            follow.performClick()
            idle()
            assertEquals(SoundChoice.FOLLOW_SKIN, SoundPrefs(app).choice)
            assertEquals(SoundProfile.CLICKY, player.profile)
            // A plain theme: no skin worn, so the keys are quiet and the page says why.
            StylePrefs.save(app, KeyboardStyle())
            idle()
            assertEquals(SoundProfile.NONE, player.profile)
            assertEquals(R.string.sound_quiet_no_skin, player.quietReason())
        }
    }
}
