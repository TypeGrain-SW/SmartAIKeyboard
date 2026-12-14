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
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimColor
import com.github.dm17ryk.smartaikeyboard.ui.theme.RimFinish
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeMode
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode

/** A round-key look in an image: its key shape, the shape controls and the rim (#434, #435). */
enum class RoundKeysLook(val id: String, val style: KeyboardStyle) {
    /** Antique rounded to a soft square (30%) on a taller wall (90%), the controls the other shapes have (#434). */
    ANTIQUE_TUNED("antique_tuned", KeyboardStyle(shape = KeyShape.ANTIQUE, cornerPct = 30, depthPct = 90)),
    /** Typewriter fully square on the tallest wall: the far ends of both sliders (#434). */
    TYPEWRITER_SQUARE("typewriter_square", KeyboardStyle(shape = KeyShape.TYPEWRITER, cornerPct = 0, depthPct = 100)),
    /** The rim's metals and finishes (#435). */
    RIM_GOLD_GLOSSY("rim_gold_glossy", KeyboardStyle(shape = KeyShape.TYPEWRITER, rimColor = RimColor.GOLD, rimFinish = RimFinish.GLOSSY)),
    RIM_SILVER_MATTE("rim_silver_matte", KeyboardStyle(shape = KeyShape.TYPEWRITER, rimColor = RimColor.SILVER, rimFinish = RimFinish.MATTE)),
    RIM_COPPER_WORN("rim_copper_worn", KeyboardStyle(shape = KeyShape.TYPEWRITER, rimColor = RimColor.COPPER, rimFinish = RimFinish.WORN)),
    RIM_BLACK_CHROME_GLOSSY("rim_black_chrome_glossy", KeyboardStyle(shape = KeyShape.ANTIQUE, rimColor = RimColor.BLACK_CHROME, rimFinish = RimFinish.GLOSSY)),
}

/**
 * Round keys tuned on Keys & look: the English letters in the keyboard's dark side, on a phone, one
 * image per look in `keyboard/round_keys/phone_<look>.png`. The shapes' own look is in the theme_sides images.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RoundKeysScreenshotTest(private val look: RoundKeysLook) {

    @get:Rule
    val relay = RelayShown()

    @Test
    fun keys() {
        applyScreen(Device.PHONE, Look.DARK)
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val sheet = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(sheet, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            val style = look.style.copy(entrance = false, themeMode = ThemeMode.DARK).shown(systemNight = true)
            sheet.addView(TextView(activity).apply {
                text = "${style.shape.title} · ${look.id}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(16, 8, 16, 8)
            })
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            sheet.addView(keys)
            DynamicKeyboardView(activity) { }.apply {
                this.style = style
                buildInto(keys, KeyboardLoader.load(activity, R.xml.layout_en_qwerty))
                pauseLights()
            }
            idle()
            assertEquals(look.id, true, style.theme.dark)
            sheet.captureRoboImage("keyboard/round_keys/phone_${look.id}.png", screenshotOptions)
            // Corner symbols on a rounded-square cap sit on its face, clear of the letter.
            assertEquals("layout problems in ${look.id}", emptyList<String>(), LayoutChecks.cornerHints(keys))
        }
        idle()
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<RoundKeysLook> = RoundKeysLook.entries
    }
}
