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
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

/**
 * Skins (#494): each skin's whole keyboard (its colors per kind of key, sculpted caps, decorations, deck and
 * font) on the English, Russian and Hebrew keyboards, on a phone. The skins of #480 are dark only, so one
 * side each. One image per skin and keyboard, in `keyboard/skins/phone_<skin>_<language>.png`.
 *
 * Drawn as the skins' mockups are, so the two can be laid side by side: without the corner symbols and
 * the light the keys throw on their neighbours (both on by default, and kept by a skin), and in the skin's
 * own font, put on the phone from the test resources as if it had been downloaded.
 *
 * A few skins also with realistic mechanical keycaps, glowing spectrum letters and accent Shift and Delete
 * on (#623), in `keyboard/skins/key_options/`: the mechanical keycaps put the skin's whole face, scaled, on
 * the smaller top of a 3D body with walls in its side colours; the letters take the spectrum and
 * Shift and Delete take the skin's own accent.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinsScreenshotTest(private val skinId: String, private val keyboard: LetterLayout, private val keyOptions: Boolean) {
    private val skin: Skin = Skins.byId(skinId)!!

    @get:Rule
    val relay = RelayShown()

    @Test
    fun keyboard() {
        applyScreen(Device.PHONE, Look.DARK)
        // The app in the keyboard's language, as its users have it: a caption is in the app's language.
        RuntimeEnvironment.setQualifiers("+${if (keyboard.id == "he") "iw" else keyboard.id}")
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            putFontOnPhone(activity)
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                style = KeyboardStyle(entrance = false, showHints = false, lighting = LightingStyle(reflections = false))
                    .withSkin(skin)
                    .let { if (keyOptions) it.copy(mechanical = true, glowLegends = true, accentKeys = true) else it }
                    .shown(systemNight = true)
                buildInto(keys, KeyboardLoader.load(activity, keyboard.xml))
                pauseLights()
            }
            idle()
            val dir = if (keyOptions) "keyboard/skins/key_options" else "keyboard/skins"
            keys.captureRoboImage("$dir/phone_${skin.id}_${keyboard.id}.png", screenshotOptions)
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
        /** Skins drawn with the key options on too (#623): round, gel, glass, New Year, plain, rimmed, sculpted, crystal. */
        private val KEY_OPTION_SKINS = listOf(
            "watch_dial", "navy_baroque", "aqua_gel", "perfume_glass", "newyear_red_gold_snow",
            "space_mission", "tw_black_chrome", "bubble_sculpted", "pink_crystal",
            // A honeycomb (#482): staggered keys keep their whole contact shadow.
            "honey_dark",
            // Stone and metal (#516): uneven mid-tone faces, some stones fitted close.
            "red_brick", "jerusalem_stone", "megalith", "forged_steel", "forged_copper", "verdigris", "bronze", "brass",
        )

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}_{2}")
        fun cases(): List<Array<Any>> = Skins.ALL.flatMap { s -> LetterLayout.entries.map { arrayOf<Any>(s.id, it, false) } } +
            KEY_OPTION_SKINS.map { arrayOf<Any>(it, LetterLayout.EN, true) }
    }
}
