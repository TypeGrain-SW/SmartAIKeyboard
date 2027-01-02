package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.widget.Button
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.util.Locale

/** Send logs on the home page without the consent (#1304): the question, and after Not now the line with its link. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SendLogsScreenshotTest(private val screen: ConsentScreen) {

    @get:Rule
    val relay = RelayShown()

    @get:Rule
    val decks = DecksAtOnce()

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val differing = ArrayList<Throwable>()

    @After
    fun clear() {
        DebugLog.setEnabled(app, false)
        differing.firstOrNull()?.let { throw it }
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun shoot(name: String) {
        runCatching { captureScreenRoboImage("settings/send_logs/$name/${screen.id}.png", screenshotOptions) }.onFailure { differing += it }
    }

    @Test
    fun `the question, then the line with its link`() {
        applyScreen(Device.PHONE, screen.look)
        if (screen.russian) {
            RuntimeEnvironment.setQualifiers("+ru")
            Locale.setDefault(Locale.forLanguageTag("ru-RU"))
        }
        FirstRunHelp.step(app).markShown()
        FirstRunHelp.wizard(app).finish()
        AgeGate.answer(app, oldEnough = true)
        DebugPrefs(app).enabled = true
        RelayPrefs(app).logsFullConsent = 0
        Robolectric.buildActivity(SettingsActivity::class.java, Intent(app, SettingsActivity::class.java)).use { controller ->
            val activity = controller.setup().get()
            idle()
            descendants(activity.window.decorView).filterIsInstance<Button>().first { it.text == activity.getString(R.string.try_send_logs) }.performClick()
            idle()
            shoot("question")
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
            idle()
            shoot("link")
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun screens(): List<ConsentScreen> = listOf(
            ConsentScreen("phone_ru", Look.LIGHT, russian = true, small = false),
            ConsentScreen("phone_he_200", Look.RTL_LARGEST_FONT, russian = false, small = false),
        )
    }
}
