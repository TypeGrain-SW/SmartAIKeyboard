package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * A honeycomb with the Large keys (#778), as no other sheet shows it: Honeycomb dark's mechanical Russian page with its
 * hints, Shift off and on. Each hint sits at its hexagon's top point, the hints of a row on one line at one size, 2 dp
 * or more over the letters under them (the "1" over й's breve), and the letters grow to fill the hexagons as drawn.
 * In `keyboard/skins/<device>_honey_dark_large_mechanical_ru[_shift].png`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HoneycombLargeScreenshotTest(private val shift: Boolean) {

    @get:Rule
    val relay = RelayShown()

    @Test
    fun keyboard() {
        val device = Device.PHONE
        applyScreen(device, Look.DARK)
        RuntimeEnvironment.setQualifiers("+ru")
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                val base = KeyboardStyle(entrance = false, showHints = true, lighting = LightingStyle(reflections = false))
                style = base.withSkin(Skins.byId(SKIN)!!).copy(mechanical = true).withLargeKeys().shown(systemNight = true)
                langLabel = "Русский"
                buildInto(keys, letterPage(KeyboardLoader.load(activity, LegendPage.RU.xml)))
                if (shift) setAutoShift(true)
                pauseLights()
            }
            idle()
            keys.captureRoboImage("keyboard/skins/${device.id}_${SKIN}_large_mechanical_ru${if (shift) "_shift" else ""}.png", screenshotOptions)
        }
        idle()
    }

    companion object {
        private const val SKIN = "honey_dark"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "shift={0}")
        fun cases(): List<Array<Any>> = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }
}
