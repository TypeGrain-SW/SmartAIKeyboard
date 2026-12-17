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
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins528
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
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinsScreenshotTest(private val skinId: String, private val page: String, private val xml: Int) {
    private val skin: Skin = Skins.byId(skinId)!!

    @get:Rule
    val relay = RelayShown()

    @Test
    fun keyboard() {
        val rtl = page == "he" && skin in Skins528.ALL
        applyScreen(Device.PHONE, if (rtl) Look.RTL else Look.DARK)
        // The app in the keyboard's language, as its users have it: a caption is in the app's language.
        if (!rtl) RuntimeEnvironment.setQualifiers("+" + when (page) {
            "he" -> "iw"
            "ru" -> "ru"
            else -> "en"
        })
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            putFontOnPhone(activity)
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                style = KeyboardStyle(entrance = false, showHints = false, lighting = LightingStyle(reflections = false))
                    .withSkin(skin).shown(systemNight = true)
                if (page == "symbols" || page == "digits") {
                    symbolPage = true
                    bottomModeLabel = "ABC"
                    bottomModeToggle = DynamicKeyboardView.SpecialKey.MODE_ALPHA
                    leftEdgeLabel = if (page == "symbols") "123" else "{&="
                    leftEdgeToggle = if (page == "symbols") DynamicKeyboardView.SpecialKey.MODE_NUM else DynamicKeyboardView.SpecialKey.MODE_SYM
                }
                if (page == "large") style = style.copy(heightPct = 140, legendPct = 150)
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
        fun cases(): List<Array<Any>> = Skins.ALL.flatMap { s ->
            LetterLayout.entries.map { arrayOf<Any>(s.id, it.id, it.xml) }
        } + listOf(
            arrayOf<Any>(Skins528.PAWS.id, "symbols", R.xml.symbols),
            arrayOf<Any>(Skins528.PIGGY.id, "digits", R.xml.digits),
            arrayOf<Any>(Skins528.PAWS.id, "large", LetterLayout.RU.xml),
        )
    }
}
