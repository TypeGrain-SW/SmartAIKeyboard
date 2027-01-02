package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Rect
import android.view.View
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.NestedScrollView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.LogChoice
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunPrefs
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.WizardPage
import com.github.dm17ryk.smartaikeyboard.settings.WizardUi
import com.github.dm17ryk.smartaikeyboard.settings.confirmDebugOn
import com.github.dm17ryk.smartaikeyboard.settings.confirmFullConsent
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.util.Locale

/** One screen size and language: a phone, and a small phone with the largest font. */
data class ConsentScreen(val id: String, val look: Look, val russian: Boolean, val small: Boolean) {
    override fun toString() = id
}

/**
 * Every place that says what is built from the logs (#1179): the consent dialogs, the first and the asked again,
 * the Typing logs page and the wizard's page. In each the text is whole and the answers can be reached.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConsentTextsScreenshotTest(private val screen: ConsentScreen) {

    @get:Rule
    val relay = RelayShown()

    @get:Rule
    val decks = DecksAtOnce()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    /** The images that differ, or have no golden one yet: all are taken before the test fails, so one run shows them all. */
    private val differing = ArrayList<Throwable>()

    @After
    fun clear() {
        WizardUi.open(WizardPage.KEYBOARD)
        differing.firstOrNull()?.let { throw it }
    }

    private fun onScreen(stats: Boolean, statsConsent: Int, words: Boolean = false, wordsConsent: Int = 0, page: SettingsPage? = SettingsPage.HELP, check: (SettingsActivity) -> Unit) {
        applyScreen(Device.PHONE, screen.look)
        if (screen.small) RuntimeEnvironment.setQualifiers("+w360dp-h640dp")
        if (screen.russian) {
            RuntimeEnvironment.setQualifiers("+ru")
            Locale.setDefault(Locale.forLanguageTag("ru-RU"))
        }
        FirstRunHelp.step(app).markShown()
        FirstRunHelp.wizard(app).finish()
        AgeGate.answer(app, oldEnough = true)
        RelayPrefs(app).apply {
            logsAutoSend = stats
            logsStatsConsent = statsConsent
            logsWords = words
            logsWordsConsent = wordsConsent
        }
        val intent = Intent(app, SettingsActivity::class.java)
        if (page != null) intent.putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            check(activity)
        }
        idle()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun shoot(name: String) {
        runCatching { captureScreenRoboImage("settings/consent_texts/$name/${screen.id}.png", screenshotOptions) }.onFailure { differing += it }
    }

    /** The dialog on top holds the whole text about the model, and both answers are on the screen. */
    private fun dialog(name: String) {
        idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(dialog.isShowing)
        val message = dialog.findViewById<TextView>(android.R.id.message)!!
        assertTrue(message.text.contains(message.context.getString(R.string.logs_model)))
        shoot(name)
        // Scrolled to what is built from the logs, where the text is longer than the dialog.
        val scroll = generateSequence(message.parent) { it.parent }.filterIsInstance<NestedScrollView>().first()
        val layout = message.layout
        val line = layout.getLineForOffset(message.text.indexOf(message.context.getString(R.string.logs_model)))
        scroll.scrollTo(0, message.top + layout.getLineTop(line))
        idle()
        shoot("${name}_model")
        // Each answer can be had whole: a small screen with a large font keeps them in a column that scrolls.
        for (which in listOf(DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE)) {
            val button = dialog.getButton(which)
            button.requestRectangleOnScreen(Rect(0, 0, button.width, button.height), true)
            idle()
            val seen = Rect()
            assertTrue("$name: an answer cannot be reached", button.isShown && button.getLocalVisibleRect(seen) && seen.height() == button.height)
        }
        if (screen.small) shoot("${name}_answers")
        dialog.dismiss()
        idle()
    }

    private fun switch(activity: SettingsActivity, text: Int) =
        descendants(activity.window.decorView).filterIsInstance<MaterialSwitch>().first { it.text == activity.getString(text) }

    /** Scrolls the page to the first text holding [text]. */
    private fun scrollTo(activity: SettingsActivity, text: String) {
        val scroll = descendants(activity.window.decorView).filterIsInstance<ScrollView>().first()
        val view = descendants(scroll).filterIsInstance<TextView>().first { it.text.contains(text) }
        var top = 0
        var at: View = view
        while (at !== scroll) {
            top += at.top
            at = at.parent as View
        }
        scroll.scrollTo(0, top)
        idle()
    }

    @Test
    fun `turning the stats on`() = onScreen(stats = false, statsConsent = 0) { activity ->
        switch(activity, R.string.logs_stats_switch).performClick()
        dialog("stats")
    }

    @Test
    fun `turning the words on`() = onScreen(stats = true, statsConsent = LogChoice.STATS_CONSENT_VERSION) { activity ->
        switch(activity, R.string.logs_words_switch).performClick()
        dialog("words")
    }

    @Test
    fun `agreed to under the older text, asked again`() = onScreen(stats = true, statsConsent = 1, words = true, wordsConsent = 1) {
        val first = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals(1, RelayPrefs(app).logsStatsConsent)
        dialog("stats_again")
        // Answered, the words' own question follows.
        first.show()
        first.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        dialog("words_again")
    }

    @Test
    fun `the Typing logs page`() = onScreen(stats = false, statsConsent = 0) { activity ->
        scrollTo(activity, activity.getString(R.string.logs_model))
        shoot("page")
    }

    @Test
    fun `the wizard's page`() = onScreen(stats = false, statsConsent = 0, page = null) { activity ->
        FirstRunPrefs(app).languagesDue = true
        WizardUi.open(WizardPage.LANGUAGES)
        activity.open(SettingsPage.WIZARD)
        idle()
        WizardUi.open(WizardPage.HELP)
        activity.open(SettingsPage.WIZARD)
        idle()
        scrollTo(activity, activity.getString(R.string.logs_model))
        shoot("wizard")
        val scroll = descendants(activity.window.decorView).filterIsInstance<ScrollView>().first()
        scroll.scrollTo(0, scroll.getChildAt(0).height)
        idle()
        shoot("wizard_answers")
    }

    @Test
    fun `turning Debug mode on`() = onScreen(stats = false, statsConsent = 0) { activity ->
        activity.confirmDebugOn {}
        dialog("debug")
    }

    @Test
    fun `Debug mode asked again`() = onScreen(stats = false, statsConsent = 0) { activity ->
        activity.confirmFullConsent {}
        dialog("debug_again")
    }

    @Test
    fun `the Debug page`() = onScreen(stats = false, statsConsent = 0, page = SettingsPage.DEBUG) { activity ->
        scrollTo(activity, activity.getString(R.string.logs_model))
        shoot("debug_page")
    }

    /** The wizard's All details: the full texts of the switches in one dialog. */
    @Test
    fun `the wizard's details`() = onScreen(stats = false, statsConsent = 0, page = null) { activity ->
        FirstRunPrefs(app).languagesDue = true
        WizardUi.open(WizardPage.LANGUAGES)
        activity.open(SettingsPage.WIZARD)
        idle()
        WizardUi.open(WizardPage.HELP)
        activity.open(SettingsPage.WIZARD)
        idle()
        descendants(activity.window.decorView).filterIsInstance<Button>().first { it.text == activity.getString(R.string.wizard_help_details) }.performClick()
        idle()
        val message = (ShadowDialog.getLatestDialog() as AlertDialog).findViewById<TextView>(android.R.id.message)!!
        val scroll = generateSequence(message.parent) { it.parent }.filterIsInstance<NestedScrollView>().first()
        val at = message.text.indexOf(message.context.getString(R.string.logs_model))
        assertTrue(at >= 0)
        scroll.scrollTo(0, message.top + message.layout.getLineTop(message.layout.getLineForOffset(at)))
        idle()
        shoot("details")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun screens(): List<ConsentScreen> = listOf(
            ConsentScreen("phone_ru", Look.LIGHT, russian = true, small = false),
            ConsentScreen("phone_en", Look.LIGHT, russian = false, small = false),
            ConsentScreen("phone_he", Look.RTL, russian = false, small = false),
            ConsentScreen("small200_ru", Look.LARGEST_FONT, russian = true, small = true),
            ConsentScreen("small200_he", Look.RTL_LARGEST_FONT, russian = false, small = true),
        )
    }
}
