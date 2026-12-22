package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.content.Context
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins611
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

/**
 * The gem skins (#611) as the skins' sheet does not show them: with the corner hints on, as the keyboard comes.
 * Each hint lies on a small plate set in the stone, as the facets under it run from near black to light; the
 * sparkle keeps to the top left corner, away from the hint. The keys are laid out left to right in every locale,
 * so the hints stay top right on the Hebrew keyboard too. GemCaps' other branch, the sparkle at the top right
 * when a hint lies on the key's left half, never happens with the real layout and no test covers it.
 * In `keyboard/skins/<device>_<skin>_hints_<language>.png`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GemSkinScreenshotTest(private val skinId: String, private val keyboard: LetterLayout) {
    private val skin: Skin = Skins611.ALL.single { it.id == skinId }

    @get:Rule
    val relay = RelayShown()

    @Test
    fun keyboard() {
        val device = Device.PHONE
        applyScreen(device, if (keyboard == LetterLayout.HE) Look.RTL else Look.DARK)
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            putFontOnPhone(activity)
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                style = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
                    .withSkin(skin).shown(systemNight = true)
                buildInto(keys, KeyboardLoader.load(activity, keyboard.xml))
                pauseLights()
            }
            idle()
            keys.captureRoboImage("keyboard/skins/${device.id}_${skin.id}_hints_${keyboard.id}.png", screenshotOptions)
        }
        idle()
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
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun cases(): List<Array<Any>> = listOf(
            // A black crystal (light hints on dark plates) and the clear diamond (dark hints on white plates).
            arrayOf(Skins611.CRYSTAL_ROSE.id, LetterLayout.EN),
            arrayOf(Skins611.DIAMOND_PLATINUM.id, LetterLayout.EN),
            // A right-to-left language: the hints still top right, the sparkle top left, as on every keyboard.
            arrayOf(Skins611.CRYSTAL_GOLD.id, LetterLayout.HE),
        )
    }
}
