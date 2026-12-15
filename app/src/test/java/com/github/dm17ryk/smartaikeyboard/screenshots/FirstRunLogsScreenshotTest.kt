package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunPrefs
import com.github.dm17ryk.smartaikeyboard.settings.HelpStep
import com.github.dm17ryk.smartaikeyboard.settings.LogsOffer
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode

/**
 * The typing logs' card at the end of the first-run step (#455), on a phone, light, dark and Hebrew:
 * scrolled to the card, with its heading at the top. Every text reads in full, nothing cut short, and
 * in Hebrew it runs right to left.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FirstRunLogsScreenshotTest(private val look: Look) {

    @get:Rule
    val relay = RelayShown()

    @Test
    fun card() {
        applyScreen(Device.PHONE, look)
        val app = ApplicationProvider.getApplicationContext<Context>()
        // A fresh install's first run: the step and its card wait.
        FirstRunPrefs(app).apply {
            state = HelpStep.State.PENDING
            logsOffer = LogsOffer.State.PENDING
        }
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.HELP_US.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val scroll = descendants(activity.window.decorView).filterIsInstance<ScrollView>().first()
            val heading = activity.getString(R.string.logs_section).uppercase()
            val title = descendants(scroll).filterIsInstance<TextView>().first { it.text.toString() == heading }
            // The card's part (its heading and the card) sits in the step's column: scroll to its top.
            val part = title.parent as ViewGroup
            scroll.scrollTo(0, part.top + (part.parent as ViewGroup).top)
            idle()
            capture(activity, "settings/first_run_logs/${Device.PHONE.id}_${look.id}")

            val density = activity.resources.displayMetrics.density
            val problems = LayoutChecks.page(scroll, density) + LayoutChecks.ellipsized(part) + LayoutChecks.rightToLeft(part)
            assertEquals("layout problems in the card", emptyList<String>(), problems)
        }
        idle()
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks(): List<Look> = listOf(Look.LIGHT, Look.DARK, Look.RTL)
    }
}
