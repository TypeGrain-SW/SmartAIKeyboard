package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.column
import com.github.dm17ryk.smartaikeyboard.settings.dp
import com.github.dm17ryk.smartaikeyboard.settings.navRow
import com.github.dm17ryk.smartaikeyboard.settings.navRowParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode

/**
 * Rows that lead somewhere (navRow) with descriptions as long as they get (#271): one that fills its
 * two lines, one cut short with an ellipsis, and a long title. The description stops a clear gap
 * before the chevron, in English and Hebrew and with a large font. Drawn in Settings' own window and
 * theme, the rows in place of its page.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavRowScreenshotTest(private val look: Look) {

    @Test
    fun descriptionsStopBeforeTheChevron() {
        applyScreen(Device.PHONE, look)
        val app = ApplicationProvider.getApplicationContext<Context>()
        FirstRunHelp.step(app).markShown()
        Robolectric.buildActivity(SettingsActivity::class.java).use { controller ->
            val activity = controller.setup().get()
            val longest = activity.getString(R.string.help_us_row_desc) + " · " + activity.getString(R.string.feedback_form_open_github_desc)
            val rows = activity.column {
                // As Settings' screen: every text runs the way the phone's language does (#269).
                textDirection = View.TEXT_DIRECTION_LOCALE
                val side = activity.dp(16)
                setPadding(side, side, side, side)
                addView(activity.navRow("🌱", activity.getString(R.string.help_us_title), activity.getString(R.string.help_us_row_desc)) {}, navRowParams(activity))
                addView(activity.navRow("🐙", activity.getString(R.string.feedback_form_open_github), activity.getString(R.string.feedback_form_open_github_desc)) {}, navRowParams(activity))
                addView(activity.navRow("📚", activity.getString(R.string.help_us_privacy), longest) {}, navRowParams(activity))
                addView(activity.navRow("🧩", activity.getString(R.string.help_us_title) + " · " + activity.getString(R.string.help_us_privacy), longest) {}, navRowParams(activity))
            }
            activity.setContentView(rows, LinearLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            idle()
            capture(activity, "settings/nav_row/${Device.PHONE.id}_${look.id}")

            val density = activity.resources.displayMetrics.density
            val problems = LayoutChecks.chevronGaps(rows, density) + LayoutChecks.texts(rows) + LayoutChecks.clipped(rows)
            assertEquals("layout problems in the rows", emptyList<String>(), problems)
            // The longest description is cut short at the end of its second line, not under the chevron.
            val cut = descendants(rows).filterIsInstance<android.widget.TextView>().filter { it.text.toString() == longest }.toList()
            assertTrue("no long description drawn", cut.isNotEmpty())
            cut.forEach { assertEquals("lines of \"${it.text}\"", 2, it.layout.lineCount) }
        }
        idle()
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<Look> = listOf(Look.LIGHT, Look.DARK, Look.RTL, Look.LARGE_FONT)
    }
}
