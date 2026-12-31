package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Messenger
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardMode
import com.github.dm17ryk.smartaikeyboard.ime.ScreenTurn
import com.github.dm17ryk.smartaikeyboard.llm.LlmService
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * The settings home's cards (#181): one announcement and one tip, a closed card stays closed when
 * Settings opens again, and Show me opens the tip's page with its setting pointed out. Every tip and
 * announcement points at a setting its page really has.
 */
@RunWith(RobolectricTestRunner::class)
class HomeCardsSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        FirstRunHelp.step(app).markShown()
        // Other tests in this JVM record feature uses too: this phone has used nothing yet.
        Usage.usesForTests = emptySet()
    }

    @After
    fun tearDown() {
        Usage.usesForTests = null
    }

    @Test
    fun `home shows one announcement and one tip, the first unused`() {
        home { activity ->
            assertEquals(listOf(activity.getString(R.string.tip_one_handed)), shownTips(activity))
            assertEquals(1, shown(activity, activity.getString(R.string.home_tip_heading).uppercase()))
            assertEquals(1, shown(activity, activity.getString(R.string.home_news_heading).uppercase()))
            assertEquals(1, shown(activity, activity.getString(R.string.news_sounds_title)))
        }
    }

    @Test
    fun `a closed tip and a closed announcement stay closed when Settings opens again`() {
        home { activity ->
            closeButtons(activity).forEach { it.performClick() }
            idle()
            assertEquals(emptyList<String>(), shownTips(activity))
            assertEquals(0, shown(activity, activity.getString(R.string.news_sounds_title)))
        }
        assertEquals(setOf(Tip.ONE_HANDED.id), HomeCardPrefs(app).closedTips)
        assertEquals(setOf(News.SOUND_PACKS.id), HomeCardPrefs(app).closedNews)
        home { activity ->
            // The next tip, never the closed one; no announcement is left.
            assertEquals(listOf(activity.getString(R.string.tip_clipboard)), shownTips(activity))
            assertEquals(0, shown(activity, activity.getString(R.string.news_sounds_title)))
        }
    }

    @Test
    fun `a feature used meanwhile takes its tip away`() {
        TypingPrefs(app).setKeyboardMode(ScreenTurn.UPRIGHT, KeyboardMode.ONE_HANDED_LEFT)
        home { activity -> assertEquals(listOf(activity.getString(R.string.tip_clipboard)), shownTips(activity)) }
    }

    @Test
    fun `Show me opens the tip's page with its setting pointed out, and the tip is done`() {
        home { activity ->
            val showMe = descendants(activity.window.decorView).filterIsInstance<Button>()
                .first { it.text.toString() == activity.getString(R.string.home_tip_show_me) }
            showMe.performClick()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(SPOTLIGHT_SETTLE_S))
            val heading = descendants(activity.window.decorView).filterIsInstance<TextView>()
                .first { it.text.toString() == "KEYBOARD MODE" }
            assertNotNull("the Keyboard mode heading is not pointed out", heading.foreground)
            assertEquals(setOf(Tip.ONE_HANDED.id), HomeCardPrefs(app).closedTips)
        }
    }

    @Test
    fun `the announcement's button opens its page at its setting, and it is done`() {
        home { activity ->
            descendants(activity.window.decorView).filterIsInstance<Button>()
                .first { it.text.toString() == activity.getString(R.string.news_sounds_action) }
                .performClick()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(SPOTLIGHT_SETTLE_S))
            val heading = activity.getString(R.string.sound_heading).uppercase()
            val target = descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.text.toString() == heading }
            assertNotNull("the Sound heading is not pointed out", target.foreground)
            assertEquals(setOf(News.SOUND_PACKS.id), HomeCardPrefs(app).closedNews)
        }
    }

    @Test
    fun `every tip and announcement points at a setting its page has`() = everyTargetIsOnItsPage()

    /** The settings' labels are translated (#604): a tip finds its setting by the label in that language too. */
    @Test
    @Config(qualifiers = "ru")
    fun `every tip and announcement finds its setting in Russian`() = everyTargetIsOnItsPage()

    @Test
    @Config(qualifiers = "iw")
    fun `every tip and announcement finds its setting in Hebrew`() = everyTargetIsOnItsPage()

    private fun everyTargetIsOnItsPage() {
        val targets = Tip.entries.map { Triple(it.name, it.page, it.targetLabel(app)) } +
            News.entries.map { Triple(it.name, it.page, it.targetLabel(app)) }
        // On-device AI asks the model process for its status: one that never answers.
        val silent = Messenger(Handler(Looper.getMainLooper()) { true })
        shadowOf(app as Application).setComponentNameAndServiceForBindService(ComponentName(app, LlmService::class.java), silent.binder)
        for ((name, page, label) in targets) {
            if (label == null) continue
            val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, page.name)
            Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
                val activity = controller.setup().get()
                idle()
                assertNotNull("$name: \"$label\" is not on $page", activity.window.decorView.findSetting(label))
            }
        }
    }

    private fun home(check: (SettingsActivity) -> Unit) {
        Robolectric.buildActivity(SettingsActivity::class.java, Intent(app, SettingsActivity::class.java)).use { controller ->
            val activity = controller.setup().get()
            idle()
            check(activity)
        }
    }

    private fun texts(activity: SettingsActivity) =
        descendants(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()

    private fun shown(activity: SettingsActivity, text: String) = texts(activity).count { it == text }

    /** The tips' lines on screen. */
    private fun shownTips(activity: SettingsActivity): List<String> {
        val lines = Tip.entries.map { activity.getString(it.text) }.toSet()
        return texts(activity).filter { it in lines }
    }

    private fun closeButtons(activity: SettingsActivity): List<View> {
        val close = activity.getString(R.string.home_card_close)
        return descendants(activity.window.decorView).filter { it.isShown && it.contentDescription == close }.toList()
    }

    private companion object {
        /** The scroll to the setting and the ring's pulses end within a few seconds. */
        const val SPOTLIGHT_SETTLE_S = 6L
    }
}
