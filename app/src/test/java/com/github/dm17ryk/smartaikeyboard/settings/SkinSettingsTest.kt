package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.awaitSkinCards
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.SpaceBarView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import java.net.URL
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Skins section of Keys & look (#494, #496 review): the switches for a skin's decorations and background
 * stay after another theme is picked, the background switch replaces a case, and the capitals switch and the
 * case row follow what a skin set. A pick only moves the cards' outline (#622); the cards' keys are drawn again
 * in place for the mechanical switch and for a font that came.
 */
@RunWith(RobolectricTestRunner::class)
class SkinSettingsTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    /** A skin with decorations, a background and capital letters (Hazard lab or Industrial). */
    private val skin: Skin = Skins.ALL.first { it.font.uppercase && it.deck != null && !it.effects.isEmpty }

    @Test
    fun `the decoration and background switches stay after another theme is picked`() {
        val style = KeyboardStyle().withSkin(skin).withTheme(Themes.GRAPHITE)
        assertTrue("the theme replaced the skin's own", !style.wears(skin))
        onKeysPage(style) { root ->
            assertTrue("decorations switch", switchOrNull(root, app.getString(R.string.skins_decor)) != null)
            assertTrue("background switch", switchOrNull(root, app.getString(R.string.skins_deck)) != null)
        }
    }

    @Test
    fun `turning the skin background on replaces a case`() {
        val style = KeyboardStyle().withSkin(skin).withCase(KeyboardCase.PLATE)
        assertEquals(null, style.deck)
        onKeysPage(style) { root ->
            switchOrNull(root, app.getString(R.string.skins_deck))!!.performClick()
            idle()
            val saved = StylePrefs.load(app)
            assertEquals(skin.deck, saved.deck)
            assertEquals(KeyboardCase.NONE, saved.case)
        }
    }

    @Test
    fun `the capitals switch and the case row follow a picked skin`() {
        onKeysPage(KeyboardStyle(uppercaseLegends = false).withCase(KeyboardCase.PLATE)) { root ->
            val label = app.getString(skin.name)
            descendants(root).first { it.contentDescription == label && it.hasOnClickListeners() }.performClick()
            idle()
            assertTrue("saved", StylePrefs.load(app).uppercaseLegends)
            assertTrue("the switch shows capitals on", switchOrNull(root, "Capital letters on keys")!!.isChecked)
            val cases = descendants(root).filterIsInstance<MaterialButtonToggleGroup>()
                .single { it.childCount == KeyboardCase.entries.size }
            assertEquals(cases.getChildAt(KeyboardCase.NONE.ordinal).id, cases.checkedButtonId)
            assertEquals(KeyboardCase.NONE, StylePrefs.load(app).case)
        }
    }

    @Test
    fun `picking a skin moves the outline and builds no card again`() {
        val a = Skins.ALL.first()
        val b = Skins.ALL.first { it.id != a.id && it.theme.id != a.theme.id }
        onKeysPage(KeyboardStyle().withSkin(a)) { root ->
            val before = cards(root)
            assertEquals(listOf(a.id), outlined(root))

            before.getValue(b.id).performClick()
            idle()
            val after = cards(root)
            // #622: every card, the tapped one too, is the view drawn with the page.
            Skins.ALL.forEach { assertSame(it.id, before.getValue(it.id), after.getValue(it.id)) }
            assertEquals(listOf(b.id), outlined(root))
            assertTrue(StylePrefs.load(app).wears(b))

            // Back to the first: the outline follows the latest pick, never an earlier one.
            after.getValue(a.id).performClick()
            idle()
            assertEquals(listOf(a.id), outlined(root))
            assertTrue(StylePrefs.load(app).wears(a))
        }
    }

    @Test
    fun `the cards' keys follow the mechanical switch in place, and nothing else draws them again`() {
        val a = Skins.ALL.first()
        onKeysPage(KeyboardStyle(mechanical = false).withSkin(a)) { root ->
            awaitSkinCards(root) // a card's keycaps are made when it is shown (#632)
            val before = cards(root)
            val caps = sampleKeys(before.getValue(a.id)).map { it.background }

            // A change the cards do not show (a skin sets its own capitals) leaves their keys as they are.
            switchOrNull(root, "Capital letters on keys")!!.performClick()
            idle()
            sampleKeys(before.getValue(a.id)).zip(caps).forEach { (key, cap) -> assertSame(cap, key.background) }

            switchOrNull(root, "Realistic mechanical keycaps")!!.performClick()
            idle()
            assertTrue(StylePrefs.load(app).mechanical)
            val after = cards(root)
            Skins.ALL.forEach { assertSame(it.id, before.getValue(it.id), after.getValue(it.id)) }
            sampleKeys(after.getValue(a.id)).zip(caps).forEach { (key, cap) -> assertNotSame(cap, key.background) }
            assertEquals(listOf(a.id), outlined(root))
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a skin's font that comes while its card shows the fallback is drawn on the card, in place`() {
        LegendTypefaces.forget()
        val x = Skins.ALL.first { it.font.font.downloadable && fontCopy(it) != null }
        val font = x.font.font
        assertFalse("the font is on the phone already", LegendTypefaces.isOnPhone(app, font, x.font.weight))
        onKeysPage(KeyboardStyle().withSkin(x)) { root ->
            val card = cards(root).getValue(x.id)
            val fallback = sampleKeys(card).first().typeface

            putFontOnPhone(x)
            // Any change on the page looks for fonts that came (a download's end does too).
            switchOrNull(root, "Capital letters on keys")!!.performClick()
            idle()

            assertSame("the card was built again", card, cards(root).getValue(x.id))
            val face = LegendTypefaces.get(app, font, x.font.weight, x.font.italic)
            assertNotSame(fallback, face)
            sampleKeys(card).forEach { assertSame(face, it.typeface) }
            assertEquals(listOf(x.id), outlined(root))
        }
    }

    @After
    fun forgetFont() = LegendTypefaces.forget()

    /** Each skin's card on the page. */
    private fun cards(root: View): Map<String, View> = Skins.ALL.associate { skin ->
        // A card reads out its name, then its description when it has one.
        val label = app.getString(skin.name).let { name -> skin.descriptionRes?.let { "$name. ${app.getString(it)}" } ?: name }
        skin.id to descendants(root).first { it.contentDescription == label && it.hasOnClickListeners() }
    }

    private fun outlined(root: View): List<String> = cards(root).filterValues { it.isSelected }.keys.toList()

    /** A card's sample keys: three letters and Enter. */
    private fun sampleKeys(card: View): List<TextView> {
        val row = (card as ViewGroup).getChildAt(0) as ViewGroup
        return (0 until row.childCount).map { row.getChildAt(it) as TextView }
    }

    /** The test resources' copy of [skin]'s font, when they have one. */
    private fun fontCopy(skin: Skin): URL? =
        javaClass.classLoader?.getResource("skin_fonts/${skin.font.font.name.lowercase(Locale.ROOT)}.ttf")

    /** [skin]'s font where its download puts it, as if it had just come. */
    private fun putFontOnPhone(skin: Skin) {
        val target = LegendTypefaces.file(app, skin.font.font, skin.font.font.nearest(skin.font.weight))
        target.parentFile?.mkdirs()
        fontCopy(skin)!!.openStream().use { input -> target.outputStream().use { input.copyTo(it) } }
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-port")
    fun `choosing a skin preserves the low vision preview, number row and saved sizes`() {
        val before = KeyboardStyle(heightPct = 90, responsiveKeys = false, legendPct = 105)
        onKeysPage(before) { root ->
            fun previewRows(): List<Int> {
                val space = descendants(root).filterIsInstance<SpaceBarView>().single()
                val bottom = generateSequence(space.parent) { it.parent }.filterIsInstance<LinearLayout>().first()
                val keyboard = bottom.parent as LinearLayout
                return (0 until keyboard.indexOfChild(bottom)).map { (keyboard.getChildAt(it) as LinearLayout).childCount }
            }
            val lowVision = switchOrNull(root, app.getString(R.string.low_vision_switch))!!
            val numbers = switchOrNull(root, app.getString(R.string.number_row_switch))!!
            lowVision.performClick()
            idle()
            val label = app.getString(skin.name)
            descendants(root).first { it.contentDescription == label && it.hasOnClickListeners() }.performClick()
            idle()
            assertTrue(lowVision.isChecked && !numbers.isChecked)
            assertEquals(listOf(7, 7, 7, 7), previewRows())
            numbers.performClick()
            idle()
            assertEquals(listOf(10, 7, 7, 7, 7), previewRows())
            lowVision.performClick()
            idle()
            assertEquals(listOf(10, 10, 9, 9), previewRows())
            val restored = StylePrefs.load(app)
            assertTrue(restored.wears(skin))
            assertEquals(before.heightPct, restored.heightPct)
            assertEquals(before.responsiveKeys, restored.responsiveKeys)
            assertEquals(before.legendPct, restored.legendPct)
        }
    }

    private fun onKeysPage(style: KeyboardStyle, check: (View) -> Unit) {
        FirstRunHelp.step(app).markShown()
        StylePrefs.save(app, style)
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.KEYS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            val activity = controller.setup().get()
            idle()
            check(activity.window.decorView)
        }
        idle()
    }

    /** The switch labelled [label], looked up again since the page redraws its parts. */
    private fun switchOrNull(root: View, label: String): MaterialSwitch? =
        descendants(root).filterIsInstance<MaterialSwitch>().firstOrNull { it.text == label }
}
