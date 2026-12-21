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
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins535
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
 * The New Year skins (#535) as the skins' sheet does not show them: with the corner hints on, as the keyboard
 * comes (the snow keeps off them, the lights and gloss leave them readable), and on a phone turned sideways,
 * where the letters' cells are wide and the ornaments must stay round. English keyboard, in
 * `keyboard/skins/<device>_<skin>_hints_en.png`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NewYearScreenshotTest(private val device: Device, private val skinId: String) {
    private val skin: Skin = Skins535.ALL.single { it.id == skinId }

    @get:Rule
    val relay = RelayShown()

    @Test
    fun keyboard() {
        applyScreen(device, Look.DARK)
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            putFontOnPhone(activity)
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                style = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
                    .withSkin(skin).shown(systemNight = true)
                buildInto(keys, KeyboardLoader.load(activity, LetterLayout.EN.xml))
                pauseLights()
            }
            idle()
            keys.captureRoboImage("keyboard/skins/${device.id}_${skin.id}_hints_en.png", screenshotOptions)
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
            // Hints on: snow under the hints (snowy skins), the bulbs' glow by them (Night).
            arrayOf(Device.PHONE, Skins535.RED_GOLD_SNOW.id),
            arrayOf(Device.PHONE, Skins535.NIGHT_SNOW.id),
            arrayOf(Device.PHONE, Skins535.NIGHT.id),
            // Sideways: round ornaments on wide letter cells; snow on wide keys.
            arrayOf(Device.PHONE_LAND, Skins535.RED_GOLD.id),
            arrayOf(Device.PHONE_LAND, Skins535.SILVER_BLUE_SNOW.id),
        )
    }
}
