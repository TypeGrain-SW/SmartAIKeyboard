package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.content.Context
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins522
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
 * The steampunk typewriter skins (#522) on the pages [SkinsScreenshotTest] does not draw: the digits and
 * symbols pages, whose keys take the same round caps and plates as the letters (#520), and the Hebrew
 * keyboard on a phone set to Hebrew, right to left, whose rows keep their physical order. The English,
 * Russian and Hebrew letters are in [SkinsScreenshotTest]. One image per skin and page, in
 * `keyboard/skins/phone_<skin>_<page>.png`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SteampunkSkinsScreenshotTest(private val skinId: String, private val page: String) {
    private val skin: Skin = Skins.byId(skinId)!!

    @get:Rule
    val relay = RelayShown()

    @Test
    fun keyboard() {
        applyScreen(Device.PHONE, if (page == "he_rtl") Look.RTL else Look.DARK)
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            putFontOnPhone(activity)
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                style = KeyboardStyle(entrance = false, showHints = false, lighting = LightingStyle(reflections = false))
                    .withSkin(skin).shown(systemNight = true)
                val xml = when (page) {
                    "symbols" -> R.xml.symbols
                    "digits" -> R.xml.digits
                    else -> LetterLayout.HE.xml
                }
                if (page == "symbols" || page == "digits") {
                    symbolPage = true
                    bottomModeLabel = "ABC"
                    bottomModeToggle = DynamicKeyboardView.SpecialKey.MODE_ALPHA
                    leftEdgeLabel = if (page == "symbols") "123" else "{&="
                    leftEdgeToggle = if (page == "symbols") DynamicKeyboardView.SpecialKey.MODE_NUM else DynamicKeyboardView.SpecialKey.MODE_SYM
                }
                buildInto(keys, KeyboardLoader.load(activity, xml))
                pauseLights()
            }
            idle()
            keys.captureRoboImage("keyboard/skins/phone_${skin.id}_$page.png", screenshotOptions)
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
        fun cases(): List<Array<Any>> = Skins522.ALL.flatMap { s ->
            listOf("digits", "symbols", "he_rtl").map { arrayOf<Any>(s.id, it) }
        }
    }
}
