package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.widget.Button
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunPrefs
import com.github.dm17ryk.smartaikeyboard.settings.HelpStep
import com.github.dm17ryk.smartaikeyboard.settings.LogsOffer
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.TutorialStep
import com.google.android.material.checkbox.MaterialCheckBox
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode

/**
 * The typing logs' first-run step (#455) on a phone, light, dark and Hebrew, reached as on a fresh
 * install: the help step opens by itself and Skip leads to it. It fits the screen without scrolling,
 * every text reads in full, and in Hebrew it runs right to left.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LogsStepScreenshotTest(private val look: Look) {

    @get:Rule
    val relay = RelayShown()

    @After
    fun clear() {
        FirstRunHelp.keyboardReadyForTests = null
    }

    @Test
    fun step() {
        applyScreen(Device.PHONE, look)
        val app = ApplicationProvider.getApplicationContext<Context>()
        FirstRunHelp.keyboardReadyForTests = true
        FirstRunPrefs(app).apply {
            state = HelpStep.State.PENDING
            logsOffer = LogsOffer.State.PENDING
            tutorial = TutorialStep.State.DONE // seen before the keyboard was turned on (#114)
        }
        Robolectric.buildActivity(SettingsActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            idle()
            activity.onWindowFocusChanged(true)
            idle()
            val skip = activity.getString(R.string.help_us_skip)
            descendants(activity.window.decorView).filterIsInstance<Button>().first { it.text.toString() == skip }.performClick()
            idle()
            assertTrue("not on the logs step", descendants(activity.window.decorView).any { it is MaterialCheckBox && it.isShown })
            capture(activity, "settings/logs_step/${Device.PHONE.id}_${look.id}")

            val scroll = descendants(activity.window.decorView).filterIsInstance<ScrollView>().first()
            val density = activity.resources.displayMetrics.density
            val fits = if (scroll.getChildAt(0).height > scroll.height) listOf("the step does not fit the screen: it scrolls") else emptyList()
            val problems = fits + LayoutChecks.page(scroll, density) + LayoutChecks.ellipsized(scroll) + LayoutChecks.rightToLeft(scroll)
            assertEquals("layout problems in the step", emptyList<String>(), problems)
        }
        idle()
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks(): List<Look> = listOf(Look.LIGHT, Look.DARK, Look.RTL)
    }
}
