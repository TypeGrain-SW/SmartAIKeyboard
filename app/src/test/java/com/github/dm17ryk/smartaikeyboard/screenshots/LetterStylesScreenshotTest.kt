package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.util.TypedValue
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeMode
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode

/** A keyboard whose letters are seen in each letter style (#487). */
enum class LetterLayout(val id: String, val xml: Int) {
    EN("en", R.xml.layout_en_qwerty),
    RU("ru", R.xml.layout_ru_jcuken),
    HE("he", R.xml.layout_he_hebrew),
}

/**
 * Key letters (#487): each style on the English, Russian and Hebrew keyboards, on a phone, the light
 * side with small letters above the dark side with capitals (Hebrew has no capitals), so both cases
 * and both legend colors are seen. One image per style and keyboard, in
 * `keyboard/letter_styles/phone_<style>_<language>.png`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LetterStylesScreenshotTest(private val letters: LetterStyle, private val keyboard: LetterLayout) {

    @get:Rule
    val relay = RelayShown()

    @Test
    fun keys() {
        applyScreen(Device.PHONE, Look.LIGHT)
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val sheet = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(sheet, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            for ((mode, capitals) in listOf(ThemeMode.LIGHT to false, ThemeMode.DARK to true)) {
                val style = KeyboardStyle(entrance = false, letterStyle = letters, uppercaseLegends = capitals, themeMode = mode)
                    .shown(systemNight = false)
                sheet.addView(TextView(activity).apply {
                    text = "${activity.getString(letters.label)} · ${keyboard.id} · ${mode.title}"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(16, 8, 16, 8)
                })
                val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                sheet.addView(keys)
                DynamicKeyboardView(activity) { }.apply {
                    this.style = style
                    buildInto(keys, KeyboardLoader.load(activity, keyboard.xml))
                    pauseLights()
                }
            }
            idle()
            sheet.captureRoboImage("keyboard/letter_styles/phone_${letters.name.lowercase()}_${keyboard.id}.png", screenshotOptions)
        }
        idle()
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun cases(): List<Array<Any>> =
            (LetterStyle.entries - LetterStyle.NORMAL).flatMap { s -> LetterLayout.entries.map { arrayOf<Any>(s, it) } }
    }
}
