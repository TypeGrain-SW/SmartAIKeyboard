package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.TestPacks
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView.Item
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * The pages of Arabic, Persian and Urdu (#1291), each with the small pack of the tests: on a phone both ways and on a tablet,
 * the 123 page, the strip with words whose letters join, and a skin whose own font has no Arabic.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArabicScreenshotTest(private val case: Case) {

    enum class Shows { LETTERS, DIGITS, STRIP, SKIN, TALL, NO_NUMBER_ROW }

    data class Case(val language: String, val shows: Shows, val device: Device) {
        override fun toString() = "keyboard/arabic/${language}_${shows.name.lowercase(Locale.ROOT)}_${device.id}"
    }

    @get:Rule
    val relay = RelayShown()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun clear() {
        TestPacks.clear(context)
        LegendTypefaces.forget()
    }

    @Test
    fun page() {
        applyScreen(case.device, Look.LIGHT)
        TestPacks.install(context, case.language)
        check(KeyboardLanguages(context).setOn(case.language, true))
        when (case.shows) {
            Shows.SKIN -> {
                val skin = Skins.byId(SKIN)!!
                putFontOnPhone(skin.font.font, skin.font.font.nearest(skin.font.weight))
                StylePrefs.save(context, KeyboardStyle(entrance = false).withSkin(skin))
            }
            Shows.TALL -> StylePrefs.save(context, KeyboardStyle(heightPct = 140))
            Shows.NO_NUMBER_ROW -> StylePrefs.save(context, KeyboardStyle(numberRow = false))
            else -> Unit
        }
        KeyboardHarness(Look.LIGHT).use { keyboard ->
            keyboard.start(language = case.language)
            if (case.shows == Shows.DIGITS) keyboard.showDigits()
            if (case.shows == Shows.STRIP) {
                val words = WORDS.getValue(case.language)
                (keyboard.strip as SuggestionStripView).show(words.mapIndexed { i, word -> Item(word, highlighted = i == 1) })
                keyboard.showTyping()
            }
            capture(keyboard.window, case.toString())
            val density = keyboard.input.resources.displayMetrics.density
            val aspect = if (case.device.tablet && case.device.landscape) LayoutChecks.MAX_TABLET_SIDEWAYS_ASPECT else LayoutChecks.MAX_LETTER_ASPECT
            val problems = LayoutChecks.fitsWindow(keyboard.input) + LayoutChecks.keys(keyboard.keysContainer, density, aspect) +
                LayoutChecks.cornerHints(keyboard.keysContainer)
            assertEquals("layout problems in $case", emptyList<String>(), problems)
        }
    }

    private fun putFontOnPhone(font: com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont, weight: com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight) {
        val copy = javaClass.classLoader!!.getResourceAsStream("skin_fonts/${font.name.lowercase(Locale.ROOT)}.ttf") ?: error("no copy of $font")
        val target = LegendTypefaces.file(context, font, weight)
        target.parentFile?.mkdirs()
        copy.use { input -> target.outputStream().use { input.copyTo(it) } }
        LegendTypefaces.forget()
    }

    companion object {
        private const val SKIN = "calligraphy"

        private val WORDS = mapOf(
            "ar" to listOf("كِتَابٌ", "المكتبة", "السلام عليكم"),
            "fa" to listOf("می\u200Cخواهم", "کتابخانه", "نمی\u200Cدانم"),
            "ur" to listOf("شکریہ", "خوبصورت", "ٹھیک ہے"),
        )

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<Case> = listOf("ar", "fa", "ur").flatMap { lang ->
            listOf(Device.PHONE, Device.PHONE_LAND, Device.TABLET8).map { Case(lang, Shows.LETTERS, it) } +
                listOf(Shows.DIGITS, Shows.STRIP, Shows.SKIN).map { Case(lang, it, Device.PHONE) }
        } + listOf(Case("fa", Shows.TALL, Device.PHONE), Case("ur", Shows.NO_NUMBER_ROW, Device.PHONE), Case("ar", Shows.LETTERS, Device.SPLIT))
    }
}
