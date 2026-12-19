package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins535
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

/** A panel shown in the keys' place. */
enum class SkinPanel(val id: String) { EMOJI("emoji"), CLIPBOARD("clipboard") }

/**
 * The New Year skins (#535) with the emoji and clipboard panels open in the keys' place: the deck's snowflakes
 * and fir branch stay under a panel, the garland only follows keys. English, on a phone, one image per skin and
 * panel, in `keyboard/skins/phone_<skin>_<panel>.png` (the letters, digits and symbols pages are in
 * [SkinsScreenshotTest] and [SkinPagesScreenshotTest]).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NewYearPanelsScreenshotTest(private val skinId: String, private val panel: SkinPanel) {
    private val skin: Skin = Skins.byId(skinId)!!

    @get:Rule
    val relay = RelayShown()

    @Test
    fun panel() {
        applyScreen(Device.PHONE, Look.DARK)
        val context = ApplicationProvider.getApplicationContext<Context>()
        putFontOnPhone(context)
        StylePrefs.save(context, KeyboardStyle(entrance = false, showHints = false, lighting = LightingStyle(reflections = false)).withSkin(skin))
        KeyboardHarness(Look.DARK).use { keyboard ->
            keyboard.start(language = "en")
            when (panel) {
                SkinPanel.EMOJI -> keyboard.openEmoji()
                SkinPanel.CLIPBOARD -> keyboard.openClipboard(CLIPS, pinned = 1)
            }
            keyboard.keysContainer.captureRoboImage("keyboard/skins/phone_${skin.id}_${panel.id}.png", screenshotOptions)
        }
    }

    /** No other test may draw with the font put on the phone here. */
    @After
    fun forgetFont() = LegendTypefaces.forget()

    /** The skin's downloadable font, where a download would have put it, when the test resources have a copy. */
    private fun putFontOnPhone(context: Context) {
        val font = skin.font.font
        if (!font.downloadable) return
        val copy = javaClass.classLoader?.getResourceAsStream("skin_fonts/${font.name.lowercase(Locale.ROOT)}.ttf") ?: return
        val target: File = LegendTypefaces.file(context, font, font.nearest(skin.font.weight))
        target.parentFile?.mkdirs()
        copy.use { input -> target.outputStream().use { input.copyTo(it) } }
        LegendTypefaces.forget()
    }

    companion object {
        /** The clipboard panel's cards, newest first, as in KeyboardScreenshotTest. */
        private val CLIPS = listOf("Meet at the north entrance at 7", "https://example.com/tickets/4821", "Thanks, see you tomorrow!")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun cases(): List<Array<Any>> = Skins535.ALL.flatMap { s -> SkinPanel.entries.map { arrayOf<Any>(s.id, it) } }
    }
}
