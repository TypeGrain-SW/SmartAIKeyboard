package com.github.dm17ryk.smartaikeyboard.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.AppSources
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.TypegrainApp
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.settings.FirstRunHelp
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropPhoto
import com.github.dm17ryk.smartaikeyboard.ui.theme.DynamicTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeMode
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeModes
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * "Icon follows the Enter color" (#183): a theme's Enter color picks the nearest of six icon variants,
 * exactly one launcher alias is enabled at any time, off restores the default, and the app's own
 * entry points keep working whichever alias is enabled.
 */
@RunWith(RobolectricTestRunner::class)
class LauncherIconTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val pm: PackageManager get() = app.packageManager

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }

    private fun enabled(): List<IconVariant> = IconVariant.entries.filter {
        when (pm.getComponentEnabledSetting(ComponentName(app.packageName, it.className))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
            else -> it == LauncherIcon.DEFAULT
        }
    }

    private fun styleOf(theme: com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme, follows: Boolean = true) =
        // The mode that shows the theme as it is stored, so its own Enter color counts.
        KeyboardStyle(theme = theme, iconFollowsEnter = follows, themeMode = ThemeModes.keepingLook(theme.id))

    @Test
    fun `an Enter color that is a variant's own color picks that variant`() {
        IconVariant.entries.forEach { assertEquals(it, LauncherIcon.nearest(it.face)) }
        assertEquals("the alpha is ignored", IconVariant.EMBER, LauncherIcon.nearest(0xFF000000.toInt() or IconVariant.EMBER.face))
    }

    @Test
    fun `the Enter color of each essential theme picks its own variant`() {
        assertEquals(IconVariant.SKY, LauncherIcon.nearest(Themes.OCEAN.accent.top))
        assertEquals(IconVariant.COBALT, LauncherIcon.nearest(Themes.CARBON.accent.top))
        assertEquals(IconVariant.SAGE, LauncherIcon.nearest(Themes.SAGE.accent.top))
        assertEquals(IconVariant.BRICK, LauncherIcon.nearest(Themes.RETRO.accent.top))
        assertEquals(IconVariant.EMBER, LauncherIcon.nearest(Themes.PAPER.accent.top))
        assertEquals(IconVariant.EMBER, LauncherIcon.nearest(Themes.GRAPHITE.accent.top))
    }

    @Test
    fun `a pale green Enter key picks Mint and a dark one Sage`() {
        assertEquals(IconVariant.MINT, LauncherIcon.nearest(0xFF86EFAC.toInt()))
        assertEquals(IconVariant.SAGE, LauncherIcon.nearest(0xFF2F6B3A.toInt()))
    }

    @Test
    fun `every theme of the gallery has a variant`() {
        Themes.ALL.forEach { assertNotNull(it.id, LauncherIcon.wanted(styleOf(it))) }
    }

    @Test
    fun `with the setting off the wanted icon is the default whatever the theme`() {
        Themes.ALL.forEach { assertEquals(it.id, LauncherIcon.DEFAULT, LauncherIcon.wanted(styleOf(it, follows = false))) }
    }

    @Test
    fun `a Material You theme wants no switch`() {
        assertNull(LauncherIcon.wanted(styleOf(Themes.OCEAN.copy(id = DynamicTheme.ID))))
    }

    @Test
    fun `a fresh install has the default icon enabled and no other`() {
        assertEquals(listOf(LauncherIcon.DEFAULT), enabled())
        assertEquals(LauncherIcon.DEFAULT, LauncherIcon.current(app))
    }

    @Test
    fun `applying a variant enables that one alias and no other, for each variant in turn`() {
        IconVariant.entries.plus(IconVariant.entries.reversed()).forEach { variant ->
            assertTrue(LauncherIcon.apply(app, variant))
            assertEquals(variant.name, listOf(variant), enabled())
            assertEquals(variant, LauncherIcon.current(app))
        }
    }

    @Test
    fun `a state with two aliases enabled is repaired to one`() {
        pm.setComponentEnabledSetting(
            ComponentName(app.packageName, IconVariant.BRICK.className), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP,
        )
        assertEquals(listOf(IconVariant.SKY, IconVariant.BRICK), enabled())
        assertNull(LauncherIcon.current(app))

        LauncherIcon.apply(app, IconVariant.BRICK)
        assertEquals(listOf(IconVariant.BRICK), enabled())
    }

    @Test
    fun `the setting on follows the theme, and off puts the default back`() {
        assertTrue(LauncherIcon.sync(app, styleOf(Themes.PAPER)))
        assertEquals(listOf(IconVariant.EMBER), enabled())

        LauncherIcon.sync(app, styleOf(Themes.OCEAN))
        assertEquals(listOf(IconVariant.SKY), enabled())

        LauncherIcon.sync(app, styleOf(Themes.RETRO))
        assertEquals(listOf(IconVariant.BRICK), enabled())

        LauncherIcon.sync(app, styleOf(Themes.RETRO, follows = false))
        assertEquals("off restores the default", listOf(LauncherIcon.DEFAULT), enabled())
    }

    @Test
    fun `the icon follows the side of the theme the mode shows`() {
        val dark = styleOf(Themes.OCEAN).copy(themeMode = ThemeMode.DARK)
        val light = dark.copy(themeMode = ThemeMode.LIGHT)
        assertEquals(IconVariant.SKY, LauncherIcon.wanted(dark))
        assertEquals(LauncherIcon.nearest(Themes.OCEAN.accent.top), LauncherIcon.wanted(dark))
        val lightWanted = LauncherIcon.wanted(light)
        assertEquals(LauncherIcon.nearest(light.shown(false).theme.accent.top), lightWanted)
        assertEquals("Ocean's light side has a darker Enter key", IconVariant.COBALT, lightWanted)

        LauncherIcon.sync(app, dark)
        assertEquals(listOf(IconVariant.SKY), enabled())
        LauncherIcon.sync(app, light)
        assertEquals(listOf(IconVariant.COBALT), enabled())
    }

    @Test
    fun `with the System mode the icon follows the phone's dark mode turning on and off`() {
        StylePrefs.save(app, styleOf(Themes.OCEAN).copy(themeMode = ThemeMode.SYSTEM))
        val running = app as TypegrainApp
        fun phone(night: Boolean) = running.onConfigurationChanged(Configuration(app.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        })
        phone(night = true)
        assertEquals("Ocean's dark side", listOf(IconVariant.SKY), enabled())
        phone(night = false)
        assertEquals("Ocean's light side", listOf(IconVariant.COBALT), enabled())
        phone(night = true)
        assertEquals(listOf(IconVariant.SKY), enabled())
        // The model's process has an old copy of the settings: it leaves the icon alone.
        val own = running.ownsSettings
        running.ownsSettings = { false }
        try {
            phone(night = false)
            assertEquals("another process changed the icon", listOf(IconVariant.SKY), enabled())
        } finally {
            running.ownsSettings = own
        }
    }

    @Test
    fun `a background photo imported with the setting on moves the icon to the photo's Enter color`() {
        StylePrefs.save(app, styleOf(Themes.RETRO))
        LauncherIcon.sync(app, StylePrefs.load(app))
        assertEquals(listOf(IconVariant.BRICK), enabled())

        SettingsActivity.photoImported(app, BackdropPhoto.Saved(0x336699, 5L))

        val saved = StylePrefs.load(app)
        assertEquals(listOf(LauncherIcon.wanted(saved, StylePrefs.systemNight(app))), enabled())
        assertNotEquals(IconVariant.BRICK, enabled().single())
    }

    @Test
    fun `a Material You theme leaves the icon as it is`() {
        LauncherIcon.sync(app, styleOf(Themes.PAPER))
        assertEquals(listOf(IconVariant.EMBER), enabled())

        LauncherIcon.sync(app, styleOf(Themes.OCEAN.copy(id = DynamicTheme.ID)))
        assertEquals(listOf(IconVariant.EMBER), enabled())
    }

    @Test
    fun `syncing the state that is already there changes nothing`() {
        LauncherIcon.sync(app, styleOf(Themes.CARBON))
        val before = enabled()
        LauncherIcon.sync(app, styleOf(Themes.CARBON))
        assertEquals(before, enabled())
        assertEquals(listOf(IconVariant.COBALT), before)
    }

    @Test
    fun `the setting is stored in the style, off by default`() {
        assertFalse(KeyboardStyle().iconFollowsEnter)
        assertTrue(KeyboardStyle.fromMap(KeyboardStyle(iconFollowsEnter = true).toMap()).iconFollowsEnter)
        assertFalse("a style saved before #183 has it off", KeyboardStyle.fromMap(KeyboardStyle().toMap() - KeyboardStyle.ICON_FOLLOWS_ENTER).iconFollowsEnter)
    }

    @Test
    fun `the app's own entry points resolve whichever alias is enabled`() {
        IconVariant.entries.forEach { variant ->
            LauncherIcon.apply(app, variant)
            val intent = Intent(app, SettingsActivity::class.java)
            assertNotNull(variant.name, pm.resolveActivity(intent, 0))
            val page = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.ABOUT.name)
            assertNotNull(variant.name, pm.resolveActivity(page, 0))
        }
    }

    @Test
    fun `the manifest has one launcher alias per variant, only the default enabled, and no launcher entry on the activity`() {
        val manifest = File(AppSources.roots.first().parentFile, "AndroidManifest.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(manifest)
        fun Element.attr(name: String): String = getAttributeNS(ANDROID, name)
        fun NodeList.elements() = (0 until length).map { item(it) as Element }
        fun Element.launcher() = getElementsByTagName("category").elements().any { it.attr("name") == "android.intent.category.LAUNCHER" }

        val aliases = doc.getElementsByTagName("activity-alias").elements()
        assertEquals(IconVariant.entries.map { it.className }.toSet(), aliases.map { it.attr("name") }.toSet())
        aliases.forEach { alias ->
            val variant = IconVariant.entries.single { it.className == alias.attr("name") }
            assertEquals(variant.name, SettingsActivity::class.java.name, alias.attr("targetActivity"))
            assertEquals(variant.name, variant == LauncherIcon.DEFAULT, alias.attr("enabled") == "true")
            assertTrue("${variant.name} is a launcher entry", alias.launcher())
            assertEquals(variant.name, "true", alias.attr("exported"))
            val suffix = if (variant == LauncherIcon.DEFAULT) "" else "_${variant.name.lowercase()}"
            assertEquals("@mipmap/ic_launcher$suffix", alias.attr("icon"))
            assertEquals("@mipmap/ic_launcher${suffix}_round", alias.attr("roundIcon"))
            listOf("ic_launcher$suffix", "ic_launcher${suffix}_round").forEach {
                assertNotEquals("$it exists", 0, app.resources.getIdentifier(it, "mipmap", app.packageName))
            }
        }
        val activity = doc.getElementsByTagName("activity").elements().single { it.attr("name") == SettingsActivity::class.java.name }
        assertFalse("the activity itself is not a launcher entry, the aliases are", activity.launcher())
    }

    @Test
    fun `the switch on the Themes page turns the icon on and off`() {
        FirstRunHelp.step(app).markShown()
        StylePrefs.save(app, KeyboardStyle(theme = Themes.RETRO))
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.THEMES.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            val views = descendants(activity.window.decorView).toList()
            val switch = views.filterIsInstance<MaterialSwitch>().single { it.text == activity.getString(R.string.icon_follows_enter_switch) }
            assertFalse("off by default", switch.isChecked)
            assertEquals(listOf(LauncherIcon.DEFAULT), enabled())

            switch.performClick()
            idle()
            assertTrue(StylePrefs.load(app).iconFollowsEnter)
            assertEquals("Retro's Enter key is a brick red", listOf(IconVariant.BRICK), enabled())

            switch.performClick()
            idle()
            assertFalse(StylePrefs.load(app).iconFollowsEnter)
            assertEquals(listOf(LauncherIcon.DEFAULT), enabled())
        }
        idle()
    }
}
