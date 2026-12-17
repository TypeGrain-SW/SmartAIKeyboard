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
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTexture
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckFrame
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckGlow
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLayer
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DecorArea
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.FrameStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyBed
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyDecor
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyEffects
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.MarkKind
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.MarkPlace
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins112
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.withBed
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
 * In `keyboard/skins/engine_outlines.png`, `engine_effects.png`, `engine_bed.png`, `engine_decks.png` and
 * `engine_deck_frames.png`.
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
            KeyDecor.Marks(setOf(KeyRole.LETTER), MarkKind.entries - MarkKind.CHEVRONS - MarkKind.CHEVRON, ink = 0xFF8CB4FF.toInt(), sizeDp = 10f, place = MarkPlace.BOTTOM_END),
            KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.CHEVRONS), ink = 0xFFFF8C28.toInt(), sizeDp = 12f, place = MarkPlace.FLANKS),
        ))))
        row(sheet, "GLOSS + SHADE + INNER LINE", base.copy(effects = KeyEffects(caps = listOf(
            CapEffect.FaceShade(top = 0x30FFFFFF, bottom = 0x40000000),
            CapEffect.Gloss(),
            CapEffect.InnerLine(0x80FFFFFF.toInt()),
        ))))
        row(sheet, "BEVEL + HALO", base.copy(shape = KeyShape.FLAT, effects = KeyEffects(caps = listOf(
            CapEffect.Bevel(0x50FFFFFF, 0x80000000.toInt(), widthDp = 1.5f),
            CapEffect.Halo(0xFFFF4FD8.toInt(), spreadDp = 5f),
        ))))
        row(sheet, "IRIDESCENT + BLOB", base.copy(outline = KeyOutline.BLOB,
            effects = KeyEffects(caps = listOf(CapEffect.Iridescent(turn = 0.3f)))))
        row(sheet, "CORNERS + PAIRS + CHEVRON + CAPTION", base.copy(effects = KeyEffects(decor = listOf(
            KeyDecor.Marks(setOf(KeyRole.LETTER), listOf(MarkKind.HEART, MarkKind.SPARKLE, MarkKind.PLUS, MarkKind.DOT),
                ink = 0xFFFF8CC8.toInt(), sizeDp = 5f, place = MarkPlace.CORNERS),
            KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.STAR), ink = 0xFFE6F0FF.toInt(), sizeDp = 4f, place = MarkPlace.FLANK_PAIRS),
            KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.CHEVRON), ink = 0xFFFF8C28.toInt(), sizeDp = 8f, place = MarkPlace.ENDS),
            KeyDecor.Caption(setOf(KeyRole.ENTER), R.string.skin_caption_symbols, ink = 0xFF111111.toInt()),
        ))))
    }

    /**
     * The round skins' effects (#112, #122): bubbles' film and glints, a light bar, and round keys' light and
     * glint, with the light pooled under each round key by the deck's bed.
     */
    @Test
    fun roundEffects() = sheet("keyboard/skins/engine_round_effects.png") { sheet ->
        val density = sheet.resources.displayMetrics.density
        val bar = KeyDecor.LightBar(setOf(KeyRole.SPACE), ink = 0xFFFFFFFF.toInt())
        row(sheet, "OVAL_PILL + IRIDESCENT PER KEY + GLINT", base.copy(outline = KeyOutline.OVAL_PILL,
            effects = KeyEffects(caps = listOf(CapEffect.Iridescent(perKey = true), CapEffect.Glint()))))
        row(sheet, "IRIDESCENT FADE", base.copy(outline = KeyOutline.OVAL_PILL,
            effects = KeyEffects(caps = listOf(CapEffect.Iridescent(edgeDp = 7f, fade = true, perKey = true)))))
        row(sheet, "LIGHT BAR", base.copy(effects = KeyEffects(decor = listOf(bar))))
        val round = base.withShape(KeyShape.TYPEWRITER).copy(effects = KeyEffects(
            caps = listOf(CapEffect.Halo(0xCCFFFFFF.toInt()), CapEffect.Glint(arc = 0, dot = 0xE6FFFFFF.toInt(), dotX = 0.28f, dotY = 0.22f)),
            decor = listOf(bar),
        ))
        val box = LinearLayout(sheet.context).apply { orientation = LinearLayout.VERTICAL }
        sheet.addView(box)
        row(box, "TYPEWRITER + HALO + GLINT + LIGHT BAR + BED POOL", round)
        box.background = DeckDrawable(DeckLook(0xFF18181B.toInt()), density).withBed(Skins112.POOL_BED, box, density, round.cornerRatio)
    }

    /**
     * What a deck shows under its keys (#479): a light that spills onto the deck and the next keys and rises
     * through clear caps, the switches seen through them, a glow out from under flat keys; and a spot of light
     * on a clear cap and hearts round a label (#124). In `keyboard/skins/engine_bed.png`.
     */
    @Test
    fun bed() = sheet("keyboard/skins/engine_bed.png") { sheet ->
        val density = sheet.resources.displayMetrics.density
        fun bedded(label: String, style: KeyboardStyle, bed: KeyBed) {
            val box = LinearLayout(sheet.context).apply { orientation = LinearLayout.VERTICAL }
            sheet.addView(box)
            row(box, label, style)
            box.background = DeckDrawable(DeckLook(0xFF1A1616.toInt()), density).withBed(bed, box, density, style.cornerRatio)
        }
        val clear = KeyEffects(caps = listOf(CapEffect.Translucent(alpha = 0.45f, gloss = false)))
        bedded("LIGHT + SWITCH + CLEAR", base.copy(shape = KeyShape.CHICLET, effects = clear), KeyBed(light = 0xFFFF8C1E.toInt(),
            oval = true, top = 0.6f, belowDp = 8f, core = 0xFFFFDC96.toInt(), switchInk = 0x50FFBE78))
        bedded("GLOW UNDER", base.copy(shape = KeyShape.FLAT), KeyBed(light = 0xE6FF50AA.toInt(), sideDp = 1f, belowDp = 1f))
        row(sheet, "SPOT + PAIRS OUT", base.copy(effects = KeyEffects(
            caps = listOf(CapEffect.Spot(0xEBFFFFFF.toInt())),
            decor = listOf(KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.HEART), ink = 0xFFFF78BE.toInt(), sizeDp = 6f,
                place = MarkPlace.FLANK_PAIRS_OUT)),
        )))
    }

    /** Deck layers, a glow and every frame style. */
    @Test
    fun deckFrames() = sheet("keyboard/skins/engine_deck_frames.png") { sheet ->
        val density = sheet.resources.displayMetrics.density
        for (f in FrameStyle.entries) {
            val look = DeckLook(0xFF101826.toInt(), 0xFF080C14.toInt(), DeckTexture.NOISE, ink = 0xFF283C64.toInt(), scaleDp = 30f, amount = 0.8f,
                seed = 5, layers = listOf(DeckLayer(DeckTexture.STARS, 0xFFE6F0FF.toInt(), scaleDp = 8f, amount = 0.7f, seed = 9)),
                glow = DeckGlow(0x806E3CFF.toInt(),x = 0.7f, y = 0.3f, radius = 0.5f),
                frame = DeckFrame(f, 0xFF39E6FF.toInt(), widthDp = 1.5f, insetDp = 6f, glowDp = if (f == FrameStyle.LINE) 0f else 4f))
            sheet.addView(TextView(sheet.context).apply {
                text = f.name
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(32, 24, 32, 8)
                background = DeckDrawable(look, density)
            }, LinearLayout.LayoutParams(MATCH_PARENT, (120 * density).toInt()))
        }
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
            background = style.keycap(p, density, role, text.hashCode(), text = { ctx.getString(it) })
        }, LinearLayout.LayoutParams(0, (52 * density).toInt(), weight).apply { setMargins(4, 0, 4, 0) })
        key("a", KeyRole.LETTER, 1f)
        key("ж", KeyRole.LETTER, 1f)
        key("א", KeyRole.LETTER, 1f)
        key("space", KeyRole.SPACE, 3f)
        key("↵", KeyRole.ENTER, 1.4f)
        sheet.addView(keys)
    }
}
