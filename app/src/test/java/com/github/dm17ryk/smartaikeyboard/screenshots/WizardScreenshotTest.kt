package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunPrefs
import com.github.dm17ryk.smartaikeyboard.settings.HelpKind
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.WizardConsents
import com.github.dm17ryk.smartaikeyboard.settings.WizardPage
import com.github.dm17ryk.smartaikeyboard.settings.WizardUi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/** What an image shows: a page of the wizard, page 1 after Android's list with the keyboard still off (#1243), or page 4 after Choose. */
enum class WizardShot(val id: String, val page: WizardPage) {
    KEYBOARD("1_keyboard", WizardPage.KEYBOARD),
    KEYBOARD_STILL_OFF("1_keyboard_still_off", WizardPage.KEYBOARD),
    LANGUAGES("2_languages", WizardPage.LANGUAGES),
    FEEL("3_feel", WizardPage.FEEL),
    HELP("4_help", WizardPage.HELP),
    CHOOSE("4_help_choose", WizardPage.HELP),
    READY("5_ready", WizardPage.READY),
}

data class WizardCase(val shot: WizardShot, val device: Device, val look: Look, val russian: Boolean = false) {
    val image get() = "settings/wizard/${shot.id}/${device.id}_${if (russian) "ru_" else ""}${look.id}"
    override fun toString() = image.removePrefix("settings/wizard/")
}

/**
 * The first start's wizard (#1180): each page on a phone in light, dark, Hebrew, Russian and a large font, on a phone
 * on its side and on tablets. On every page nothing is cut short, and its buttons are on the screen without scrolling;
 * only the consent's come after its text where that does not fit the window, never beside a text not seen yet.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WizardScreenshotTest(private val case: WizardCase) {

    @get:Rule
    val relay = RelayShown()

    @get:Rule
    val decks = DecksAtOnce()

    @After
    fun clear() {
        FirstRunHelp.keyboardReadyForTests = null
        WizardUi.open(WizardPage.KEYBOARD)
        WizardUi.listOpened = false
    }

    @Test
    fun page() {
        applyScreen(case.device, case.look)
        if (case.russian) {
            RuntimeEnvironment.setQualifiers("+ru")
            Locale.setDefault(Locale.forLanguageTag("ru-RU"))
        }
        val app = ApplicationProvider.getApplicationContext<Context>()
        FirstRunHelp.wizard(app).finish() // opened below on the page wanted, not by itself
        FirstRunHelp.keyboardReadyForTests = case.shot.page != WizardPage.KEYBOARD
        if (case.shot == WizardShot.READY) assertTrue(WizardConsents.agree(app, HelpKind.entries.toSet()))
        Robolectric.buildActivity(SettingsActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            idle()
            // As on a new phone: its own languages and English are on.
            FirstRunPrefs(app).languagesDue = true
            WizardUi.open(WizardPage.LANGUAGES)
            activity.open(SettingsPage.WIZARD)
            idle()
            WizardUi.open(case.shot.page)
            WizardUi.listOpened = case.shot == WizardShot.KEYBOARD_STILL_OFF
            if (case.shot == WizardShot.CHOOSE) WizardUi.choosing = true
            activity.open(SettingsPage.WIZARD)
            idle()
            capture(activity, case.image)

            val root = activity.window.decorView
            val scroll = descendants(root).filterIsInstance<ScrollView>().first()
            val density = activity.resources.displayMetrics.density
            val footer = descendants(root).filterIsInstance<android.widget.Button>().last { it.isShown }
            val at = IntArray(2).also(footer::getLocationInWindow)
            val fits = scroll.getChildAt(0).height <= scroll.height
            if (case.shot.page == WizardPage.HELP) {
                val pinned = descendants(scroll).none { it === footer }
                assertEquals("the answers stand before the whole text", fits || !pinned, true)
                if (case.shot == WizardShot.HELP && case.device != Device.PHONE_LAND && case.look.fontScale == 1f) {
                    // What is built from the logs is long (#1179): the page may scroll, the answers then end it.
                    assertEquals("the answers stand under a whole page, or after the text", fits, pinned)
                }
            } else {
                assertTrue("the last button is off the screen", at[1] + footer.height <= root.height)
            }
            assertFalse("the page has no room", scroll.height < 100 * density)
            val rtl = if (case.look.rtl) LayoutChecks.rightToLeft(scroll) else emptyList()
            val problems = LayoutChecks.page(scroll, density) + LayoutChecks.ellipsized(scroll) + rtl
            assertEquals("layout problems in ${case.image}", emptyList<String>(), problems)
        }
        idle()
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<WizardCase> = WizardShot.entries.flatMap { shot ->
            listOf(Look.LIGHT, Look.DARK, Look.RTL, Look.LARGE_FONT, Look.RTL_LARGE_FONT).map { WizardCase(shot, Device.PHONE, it) } +
                listOf(Look.LIGHT, Look.DARK, Look.LARGE_FONT).map { WizardCase(shot, Device.PHONE, it, russian = true) } +
                listOf(Device.PHONE_LAND, Device.TABLET7, Device.TABLET10_LAND).map { WizardCase(shot, it, Look.LIGHT) }
        }
    }
}
