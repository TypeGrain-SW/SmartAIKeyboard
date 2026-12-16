package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTexture
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DecorArea
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyDecor
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyEffects
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.MarkKind
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.MarkPlace
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode

/**
 * The skins engine (#494) on its own, for the skins still to come: every key outline, each cap effect and
 * decoration, and every deck texture, so a change to any of them shows here even before a skin uses it.
 * In `keyboard/skins/engine_outlines.png`, `engine_effects.png` and `engine_decks.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinEngineScreenshotTest {

    @get:Rule
    val relay = RelayShown()

    private val base = KeyboardStyle(theme = Themes.GRAPHITE, shape = KeyShape.CYLINDRICAL, entrance = false)

    /** Each outline on plain keys. */
    @Test
    fun outlines() = sheet("keyboard/skins/engine_outlines.png") { sheet ->
        for (o in KeyOutline.entries) row(sheet, o.name, base.copy(outline = o))
    }

    /** The cap effects and decorations, on a few outlines. */
    @Test
    fun effects() = sheet("keyboard/skins/engine_effects.png") { sheet ->
        val neon = 0xFF39E6FF.toInt()
        row(sheet, "GLOW + PILL", base.copy(outline = KeyOutline.PILL, effects = KeyEffects(caps = listOf(CapEffect.GlowOutline(neon)))))
        row(sheet, "CLEAR + BUBBLE", base.copy(outline = KeyOutline.BUBBLE,
            effects = KeyEffects(caps = listOf(CapEffect.Translucent(alpha = 0.55f, underLight = 0xCCFF7AD9.toInt())))))
        row(sheet, "RIM + CIRCLE", base.copy(outline = KeyOutline.CIRCLE,
            effects = KeyEffects(caps = listOf(CapEffect.Rim(0xFFFFFFFF.toInt(), 0xFFB8BCC4.toInt(), 0xFF5A5E66.toInt(), widthDp = 2.5f)))))
        row(sheet, "STRIPES + MARKS", base.copy(effects = KeyEffects(decor = listOf(
            KeyDecor.Stripes(setOf(KeyRole.SPACE), DecorArea.ENDS, 0.2f, ink = 0xFF111111.toInt(), ground = 0xFFFAC814.toInt()),
            KeyDecor.Stripes(setOf(KeyRole.ENTER), DecorArea.BOTTOM_BAND, 0.25f, ink = 0xFF111111.toInt(), ground = 0xFFFAC814.toInt()),
            KeyDecor.Marks(setOf(KeyRole.LETTER), MarkKind.entries - MarkKind.CHEVRONS, ink = 0xFF8CB4FF.toInt(), sizeDp = 10f, place = MarkPlace.BOTTOM_END),
            KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.CHEVRONS), ink = 0xFFFF8C28.toInt(), sizeDp = 12f, place = MarkPlace.FLANKS),
        ))))
    }

    /** Every deck texture in a strip. */
    @Test
    fun decks() = sheet("keyboard/skins/engine_decks.png") { sheet ->
        val density = sheet.resources.displayMetrics.density
        for (t in DeckTexture.entries) {
            val look = DeckLook(0xFF20304A.toInt(), 0xFF101826.toInt(), t, ink = 0xFFB4C8F0.toInt(), scaleDp = 8f, amount = 0.6f, seed = 7)
            sheet.addView(TextView(sheet.context).apply {
                text = t.name
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(16, 8, 16, 8)
                background = DeckDrawable(look, density)
            }, LinearLayout.LayoutParams(MATCH_PARENT, (56 * density).toInt()))
        }
    }

    private fun sheet(image: String, fill: (LinearLayout) -> Unit) {
        applyScreen(Device.PHONE, Look.DARK)
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val sheet = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(base.theme.deck) }
            activity.setContentView(FrameLayout(activity).apply { addView(sheet, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            fill(sheet)
            idle()
            sheet.captureRoboImage(image, screenshotOptions)
        }
        idle()
    }

    /** A labelled row: three letters, a wide space bar and Enter, as [style] draws them. */
    private fun row(sheet: LinearLayout, label: String, style: KeyboardStyle) {
        val ctx = sheet.context
        val density = ctx.resources.displayMetrics.density
        val t = style.theme
        sheet.addView(TextView(ctx).apply {
            text = label
            setTextColor(t.stripText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(16, 6, 16, 0)
        })
        val keys = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(8, 4, 8, 8) }
        fun key(text: String, role: KeyRole, weight: Float) = keys.addView(TextView(ctx).apply {
            this.text = text
            gravity = Gravity.CENTER
            val p = if (role == KeyRole.ENTER) t.accent else t.letter
            setTextColor(p.legend)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            background = style.keycap(p, density, role, text.hashCode())
        }, LinearLayout.LayoutParams(0, (52 * density).toInt(), weight).apply { setMargins(4, 0, 4, 0) })
        key("a", KeyRole.LETTER, 1f)
        key("ж", KeyRole.LETTER, 1f)
        key("א", KeyRole.LETTER, 1f)
        key("space", KeyRole.SPACE, 3f)
        key("↵", KeyRole.ENTER, 1.4f)
        sheet.addView(keys)
    }
}
