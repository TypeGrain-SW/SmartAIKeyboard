package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.content.Context
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView.SpecialKey
import com.github.dm17ryk.smartaikeyboard.layout.CurrencyKey
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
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
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

/** The pages of keys a skin is seen on besides the letters. */
enum class SkinPage(val id: String, val xml: Int) {
    DIGITS("digits", R.xml.digits),
    SYMBOLS("symbols", R.xml.symbols),
}

/**
 * Skins on the digits ("123") and symbols ("{&=") pages (#520): the same keyboard view draws every page, so
 * a skin's caps, deck, colors and marks apply to all of them; marks are placed by which letter of its row
 * a key is (-1 for the other keys), so these pages show where they land. English, on a phone, one image
 * per skin and page, in `keyboard/skins/phone_<skin>_<page>.png` (the skins are one side each, see
 * [SkinsScreenshotTest]).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinPagesScreenshotTest(private val skinId: String, private val page: SkinPage) {
    private val skin: Skin = Skins.byId(skinId)!!

    @get:Rule
    val relay = RelayShown()

    @Test
    fun page() {
        applyScreen(Device.PHONE, Look.DARK)
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            putFontOnPhone(activity)
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            DynamicKeyboardView(activity) { }.apply {
                style = KeyboardStyle(entrance = false, showHints = false, lighting = LightingStyle(reflections = false))
                    .withSkin(skin).shown(systemNight = true)
                // As the keyboard service sets these pages up.
                bottomModeLabel = "ABC"
                bottomModeToggle = SpecialKey.MODE_ALPHA
                leftEdgeLabel = if (page == SkinPage.DIGITS) "{&=" else "123"
                leftEdgeToggle = if (page == SkinPage.DIGITS) SpecialKey.MODE_SYM else SpecialKey.MODE_NUM
                symbolPage = true
                val spec: KeyboardSpec = KeyboardLoader.load(activity, page.xml)
                buildInto(keys, if (page == SkinPage.DIGITS) CurrencyKey.applyTo(spec, "$") else spec)
                pauseLights()
            }
            idle()
            keys.captureRoboImage("keyboard/skins/phone_${skin.id}_${page.id}.png", screenshotOptions)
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
        fun cases(): List<Array<Any>> = Skins.ALL.flatMap { s -> SkinPage.entries.map { arrayOf<Any>(s.id, it) } }
    }
}
