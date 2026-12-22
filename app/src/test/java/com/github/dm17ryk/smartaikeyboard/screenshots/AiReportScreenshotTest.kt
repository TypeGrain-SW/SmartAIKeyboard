package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.content.Intent
import android.widget.CompoundButton
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.AiProblem
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.settings.FeedbackDraft
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/** Report on the Fix & style panel and the report on the feedback form (#676), in English, Russian and Hebrew. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AiReportScreenshotTest {
    @get:Rule
    val relay = RelayShown()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun clear() = FeedbackDraft.leaveReport(FeedbackDraft.report?.result)

    @Test fun panelEnglish() = panel("en", Look.LIGHT, "Arr, I can't be comin' to the meetin' tomorrow, matey!")
    @Test fun panelRussian() = panel("ru", Look.DARK, "Добрый день! К сожалению, завтра я не смогу прийти на встречу.")
    @Test fun panelHebrew() = panel("he", Look.RTL, "שלום רב, לצערי לא אוכל להגיע מחר לפגישה.")

    @Test fun formEnglish() = form("en", Look.LIGHT, addText = false)
    @Test fun formRussian() = form("ru", Look.LIGHT, addText = false)
    @Test fun formHebrew() = form("he", Look.RTL, addText = false)
    @Test fun formTextEnglish() = form("en", Look.LIGHT, addText = true)
    @Test fun formTextHebrew() = form("he", Look.RTL, addText = true)
    @Test fun formPrivate() = form("en", Look.DARK, addText = false, private = true)

    /** A build without the relay: what is wrong, then GitHub's form (RelayShown puts the address back). */
    @Test fun formGithubEnglish() = form("en", Look.LIGHT, addText = false, relay = false)
    @Test fun formGithubHebrew() = form("he", Look.RTL, addText = false, relay = false)

    private fun screen(language: String, look: Look) {
        applyScreen(Device.PHONE, look)
        if (language == "ru") {
            RuntimeEnvironment.setQualifiers("+ru")
            Locale.setDefault(Locale.forLanguageTag("ru-RU"))
        }
    }

    private fun panel(language: String, look: Look, answer: String) {
        screen(language, look)
        KeyboardHarness(look).use { keyboard ->
            keyboard.start(language)
            keyboard.openStyleAnswer(answer, "On this phone's GPU with Gemma 3 1B · 2.4 s")
            val problems = LayoutChecks.fitsWindow(keyboard.input) + LayoutChecks.clipped(keyboard.keysContainer)
            capture(keyboard.window, "keyboard/ai_report/panel_$language")
            assertEquals(emptyList<String>(), problems)
        }
    }

    private fun form(language: String, look: Look, addText: Boolean, private: Boolean = false, relay: Boolean = true) {
        screen(language, look)
        if (!relay) CrashRelay.urlForTests = ""
        FirstRunHelp.step(app).markShown()
        FeedbackDraft.clearMessage()
        val text = if (look.rtl) "שלום רב, לצערי לא אוכל להגיע מחר לפגישה." else "Arr, I can't be comin' to the meetin' tomorrow, matey!"
        FeedbackDraft.startReport(AiResult.of(if (look.rtl) "Fix & style (Formal)" else "Fix & style (Pirate)", text, mayShareText = !private))
        FeedbackDraft.editReport { it.copy(problem = AiProblem.OFFENSIVE) }
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.FEEDBACK.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            if (addText) {
                descendants(activity.window.decorView).filterIsInstance<CompoundButton>()
                    .first { it.text == activity.getString(R.string.ai_report_text_switch) }
                    .run { performClick(); jumpDrawablesToCurrentState() } // the switch drawn where it ends
                idle()
            }
            val what = listOfNotNull("form", "text".takeIf { addText }, "private".takeIf { private }, "github".takeIf { !relay }, language).joinToString("_")
            capture(activity, "settings/ai_report/$what")
            val scroll = descendants(activity.window.decorView).filterIsInstance<ScrollView>().first()
            assertEquals(emptyList<String>(), LayoutChecks.rightToLeft(scroll) + LayoutChecks.page(scroll, activity.resources.displayMetrics.density))
        }
    }
}
