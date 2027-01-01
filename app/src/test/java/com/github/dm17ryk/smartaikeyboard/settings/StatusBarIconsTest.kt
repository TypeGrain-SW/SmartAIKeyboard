package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.Device
import com.github.dm17ryk.smartaikeyboard.screenshots.Look
import com.github.dm17ryk.smartaikeyboard.screenshots.applyScreen
import com.google.android.material.color.MaterialColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The status bar's clock and icons can be read on every settings page, light and dark (#1085). */
@RunWith(RobolectricTestRunner::class)
class StatusBarIconsTest {

    @Test
    fun `the bar's own color decides where it covers the page`() {
        assertTrue(StatusBarIcons.darkIcons(0, WHITE))
        assertFalse(StatusBarIcons.darkIcons(0, BLACK))
        assertFalse(StatusBarIcons.darkIcons(BLACK, WHITE))
        assertTrue(StatusBarIcons.darkIcons(WHITE, BLACK))
    }

    @Test
    fun `dark icons on the light pages, light ones on the dark pages`() {
        for (look in listOf(Look.LIGHT, Look.DARK)) {
            applyScreen(Device.PHONE, look)
            for (page in listOf(null, SettingsPage.THEMES, SettingsPage.TUTORIAL, SettingsPage.HELP_US)) {
                Robolectric.buildActivity(SettingsActivity::class.java, intent(page)).use { c ->
                    assertEquals("$look, $page", !look.dark, darkIcons(c.setup().get()))
                }
            }
        }
    }

    @Test
    fun `the icons follow a change of the phone's mode while a page is open`() {
        applyScreen(Device.PHONE, Look.LIGHT)
        Robolectric.buildActivity(SettingsActivity::class.java, intent(SettingsPage.ABOUT)).use { c ->
            assertTrue(darkIcons(c.setup().get()))
            applyScreen(Device.PHONE, Look.DARK)
            assertFalse(darkIcons(c.recreate().get()))
            applyScreen(Device.PHONE, Look.LIGHT)
            assertTrue(darkIcons(c.recreate().get()))
        }
    }

    @Test
    @Config(sdk = [24, 30, 34])
    fun `before Android 15 the bar has the color of the page, and icons that show on it`() {
        for (look in listOf(Look.LIGHT, Look.DARK)) {
            applyScreen(Device.PHONE, look)
            for (page in listOf(null, SettingsPage.THEMES, SettingsPage.TUTORIAL, SettingsPage.HELP_US)) {
                Robolectric.buildActivity(SettingsActivity::class.java, intent(page)).use { c ->
                    val activity = c.setup().get()
                    val under = MaterialColors.getColor(activity, android.R.attr.colorBackground, 0)
                    @Suppress("DEPRECATION")
                    assertEquals("$look, $page", "%08X".format(under), "%08X".format(activity.window.statusBarColor))
                    assertEquals("$look, $page", under, (activity.window.decorView.background as ColorDrawable).color)
                    assertEquals("$look, $page", !look.dark, darkIcons(activity))
                }
            }
        }
    }

    private fun intent(page: SettingsPage?) =
        Intent(ApplicationProvider.getApplicationContext(), SettingsActivity::class.java).apply {
            if (page != null) putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        }

    private fun darkIcons(activity: SettingsActivity): Boolean =
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLACK = 0xFF000000.toInt()
    }
}
