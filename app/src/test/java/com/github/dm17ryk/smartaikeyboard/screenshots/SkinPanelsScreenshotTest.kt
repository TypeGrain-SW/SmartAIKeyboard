package com.github.dm17ryk.smartaikeyboard.screenshots

import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The panels that replace the keys, under a skin's deck, colors and font (#520). */
enum class SkinPanel(val id: String) { EMOJI("emoji"), CLIPBOARD("clipboard") }

/**
 * Each skin on the emoji panel and the clipboard panel (#520): they are the real keyboard service's panels, so
 * they show how a skin's deck, bar and colors carry over to them. English, on a phone, dark, one image per skin
 * and panel, in `keyboard/skins/phone_<skin>_<panel>.png`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinPanelsScreenshotTest(private val skinId: String, private val panel: SkinPanel) {

    @get:Rule
    val relay = RelayShown()

    @Test
    fun panel() {
        applyScreen(Device.PHONE, Look.DARK)
        val style = KeyboardStyle(entrance = false, showHints = false, lighting = LightingStyle(reflections = false))
            .withSkin(Skins.byId(skinId)!!)
        StylePrefs.save(ApplicationProvider.getApplicationContext(), style)
        KeyboardHarness(Look.DARK).use { keyboard ->
            keyboard.start(language = "en")
            when (panel) {
                SkinPanel.EMOJI -> keyboard.openEmoji()
                SkinPanel.CLIPBOARD -> keyboard.openClipboard(CLIPS, pinned = 1)
            }
            capture(keyboard.window, "keyboard/skins/phone_${skinId}_${panel.id}")
        }
    }

    companion object {
        private val CLIPS = listOf("See you at 6", "https://example.com/menu", "Thanks, that works for me")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun cases(): List<Array<Any>> = Skins.ALL.flatMap { s -> SkinPanel.entries.map { arrayOf<Any>(s.id, it) } }
    }
}
