package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode

/**
 * Skins (#494): each skin's whole keyboard (its colors per kind of key, decorations, deck and font) on the
 * English, Russian and Hebrew keyboards, on a phone. The skins of #480 are dark only, so one side each.
 * One image per skin and keyboard, in `keyboard/skins/phone_<skin>_<language>.png`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinsScreenshotTest(private val skinId: String, private val keyboard: LetterLayout) {
    private val skin: Skin = Skins.byId(skinId)!!

    @get:Rule
    val relay = RelayShown()

    @Test
    fun keyboard() {
        applyScreen(Device.PHONE, Look.DARK)
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                style = KeyboardStyle(entrance = false).withSkin(skin).shown(systemNight = true)
                buildInto(keys, KeyboardLoader.load(activity, keyboard.xml))
                pauseLights()
            }
            idle()
            keys.captureRoboImage("keyboard/skins/phone_${skin.id}_${keyboard.id}.png", screenshotOptions)
        }
        idle()
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}_{1}")
        fun cases(): List<Array<Any>> = Skins.ALL.flatMap { s -> LetterLayout.entries.map { arrayOf<Any>(s.id, it) } }
    }
}
