package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.os.Looper
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.SuggestionStripView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.BalanceWheel
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.BrushedFace
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CompassRose
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.HourMarks
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Knurl
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Pave
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Quilt
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Stitch
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Sunburst
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTexture
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckFrame
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckGlow
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLayer
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DecorArea
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Dome
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Drops
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Dust
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.FaceScanlines
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Facets
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.FrameStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.GlassBlock
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.ShellFan
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Shimmer
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyBed
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyDecor
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyEffects
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.MarkKind
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.MarkPlace
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.PressHatch
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins112
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.SparkEdge
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Webbing
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.haloBed
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.withBed
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * The skins engine (#494) on its own, for the skins still to come: every key outline, each cap effect and
 * decoration, and every deck texture, so a change to any of them shows here even before a skin uses it.
 * In `keyboard/skins/engine_outlines.png`, `engine_effects.png`, `engine_bed.png`, `engine_decks.png`,
 * `engine_deck_frames.png`, for #478 and #483 `engine_scifi.png`, for #482 and #484 `engine_craft.png`, for
 * #613 `engine_beauty.png`, for #612 `engine_atelier.png`, for #607 `engine_cockpit.png`, and for #609 `engine_field.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinEngineScreenshotTest {

    @get:Rule
    val relay = RelayShown()

    private val base = KeyboardStyle(theme = Themes.GRAPHITE, shape = KeyShape.CYLINDRICAL, entrance = false)

    /** Each outline of #494 on plain keys (the later ones are in [craft]). */
    @Test
    fun outlines() = sheet("keyboard/skins/engine_outlines.png") { sheet ->
        // The outlines of #494 and #122; those of #478 and #483 are on engine_scifi.png and those of #482 and
        // #484 on engine_craft.png, so this image stays as it was. The New Year ornaments' BAUBLE (#535) is a
        // CIRCLE on these keys: it is on the New Year skins' images.
        val elsewhere = setOf(KeyOutline.ORB, KeyOutline.CUT, KeyOutline.NOTCHES) +
            setOf(KeyOutline.HEX_KEY, KeyOutline.HONEYCOMB, KeyOutline.ROUGH, KeyOutline.CHIPPED, KeyOutline.FITTED, KeyOutline.PLATE, KeyOutline.BAUBLE)
        for (o in KeyOutline.entries - elsewhere) row(sheet, o.name, base.copy(outline = o))
    }

    /**
     * What the hexagon and fantasy skins (#482, #484) added: their outlines, the stone texture, the new marks
     * and the beaded deck line, in `keyboard/skins/engine_craft.png`.
     */
    @Test
    fun craft() = sheet("keyboard/skins/engine_craft.png") { sheet ->
        val ink = 0xFFE6D2A0.toInt()
        row(sheet, "HEX_KEY + GLOW", base.copy(outline = KeyOutline.HEX_KEY,
            effects = KeyEffects(caps = listOf(CapEffect.GlowOutline(0xFFFF8A24.toInt())))))
        row(sheet, "HONEYCOMB", base.copy(outline = KeyOutline.HONEYCOMB))
        row(sheet, "ROUGH + TICK + RUNE", base.copy(outline = KeyOutline.ROUGH, shape = KeyShape.FLAT, effects = KeyEffects(
            caps = listOf(CapEffect.Rim(ink, ink, ink, widthDp = 0.8f), CapEffect.InnerLine(0x80E6D2A0.toInt(), insetDp = 1.7f)),
            decor = listOf(
                KeyDecor.Marks(KeyRole.ALL, listOf(MarkKind.TICK), ink = ink, sizeDp = 3.2f, place = MarkPlace.FOUR_CORNERS),
                KeyDecor.Marks(setOf(KeyRole.SPACE, KeyRole.ENTER), listOf(MarkKind.RUNE), ink = ink, sizeDp = 5f, place = MarkPlace.ENDS),
            ),
        )))
        row(sheet, "CHIPPED + TEXTURE + BEVEL + CRACK", base.copy(outline = KeyOutline.CHIPPED, effects = KeyEffects(
            caps = listOf(CapEffect.Texture(0xFF000000.toInt(), amount = 0.5f), CapEffect.Bevel(0x50FFFFFF, 0x80000000.toInt(), widthDp = 1.3f)),
            decor = listOf(KeyDecor.Marks(KeyRole.ALL, listOf(MarkKind.CRACK), ink = ink, sizeDp = 7f, place = MarkPlace.CORNER)),
        )))
        row(sheet, "SEAL + RING + SWASH", base.copy(effects = KeyEffects(decor = listOf(
            KeyDecor.Marks(setOf(KeyRole.ENTER), listOf(MarkKind.SEAL), ink = 0xFF961E1A.toInt(), sizeDp = 25f, place = MarkPlace.CENTER),
            KeyDecor.Marks(setOf(KeyRole.ENTER), listOf(MarkKind.RING), ink = 0xFF6E1210.toInt(), sizeDp = 20f, place = MarkPlace.CENTER),
            KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.SWASH), ink = ink, sizeDp = 27f, place = MarkPlace.FLANKS),
        ))))
        val density = sheet.resources.displayMetrics.density
        val beaded = DeckLook(0xFFFAF5E8.toInt(), 0xFFECE2CC.toInt(), DeckTexture.GRADIENT,
            frame = DeckFrame(FrameStyle.BEADED, 0xFFB08840.toInt(), widthDp = 0.6f, insetDp = 1f))
        sheet.addView(TextView(sheet.context).apply {
            text = FrameStyle.BEADED.name
            setTextColor(0xFF342216.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(32, 24, 32, 8)
            background = DeckDrawable(beaded, density)
        }, LinearLayout.LayoutParams(MATCH_PARENT, (64 * density).toInt()))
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
            KeyDecor.Marks(setOf(KeyRole.LETTER), MarkKind.entries.filter { it <= MarkKind.PLUS } - MarkKind.CHEVRONS - MarkKind.CHEVRON,
                ink = 0xFF8CB4FF.toInt(), sizeDp = 10f, place = MarkPlace.BOTTOM_END),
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

    /**
     * A spot in the face's middle (#598): a dark shade under the legend that dims a bright film and gloss
     * there, kept to the face. In `keyboard/skins/engine_legend_shade.png`.
     */
    @Test
    fun legendShade() = sheet("keyboard/skins/engine_legend_shade.png") { sheet ->
        val film = listOf(CapEffect.Iridescent(edgeAlpha = 0.85f, midAlpha = 0.14f, perKey = true, edgeDp = 9f, fade = true),
            CapEffect.Gloss(alpha = 0.22f, share = 0.5f, insetDp = 3f))
        row(sheet, "OVAL_PILL + FILM + GLOSS", base.copy(outline = KeyOutline.OVAL_PILL, effects = KeyEffects(caps = film)))
        row(sheet, "+ SPOT MIDDLE", base.copy(outline = KeyOutline.OVAL_PILL, effects = KeyEffects(caps = film +
            CapEffect.Spot(0x8C141032.toInt(), widthDp = 26f, heightDp = 26f, softDp = 3f, middle = true))))
    }

    /** Deck layers, a glow and every frame style. */
    @Test
    fun deckFrames() = sheet("keyboard/skins/engine_deck_frames.png") { sheet ->
        val density = sheet.resources.displayMetrics.density
        // The frames of #494; the HUD line (#478) is in [sciFi] and the beaded one (#484) in [craft].
        for (f in FrameStyle.entries.filter { it <= FrameStyle.WAVY }) {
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
        for (t in DeckTexture.entries.filter { it <= DeckTexture.HEART_GRID }) {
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

    /**
     * The sci-fi and alien pieces (#478, #483): the orb, cut and notched outlines, sparks, a halo drawn under
     * all the keys (over the gaps), facets, ring marks, scanlines and a pressed key's hatching, the HUD frame
     * round the suggestion strip and the bubbles deck.
     */
    @Test
    fun sciFi() = sheet("keyboard/skins/engine_scifi.png", settleMs = PRESS_SETTLE_MS) { sheet ->
        val flat = base.copy(shape = KeyShape.FLAT)
        val red = 0xFFFF2E24.toInt()
        val density = sheet.resources.displayMetrics.density
        // The halo drawn by the deck under all the keys, past each key's cell onto the gaps and its neighbours.
        val orb = flat.copy(outline = KeyOutline.ORB, effects = KeyEffects(caps = listOf(
            CapEffect.Halo(0xDCFF2E24.toInt(), spreadDp = 6f, under = true), CapEffect.GlowOutline(red, widthDp = 1.3f, glowDp = 2f),
            SparkEdge(0xC8FFBEAA.toInt()),
        )))
        val orbBox = LinearLayout(sheet.context).apply { orientation = LinearLayout.VERTICAL }
        sheet.addView(orbBox)
        row(orbBox, "ORB + SPARKS + HALO UNDER", orb)
        orbBox.background = DeckDrawable(DeckLook(base.theme.deck), density).withBed(haloBed(orb.effects), orbBox, density, orb.cornerRatio)
        row(sheet, "CUT + FACETS", flat.copy(outline = KeyOutline.CUT, effects = KeyEffects(caps = listOf(
            Facets(0xF03C60A0.toInt(), line = 0x2DC8EBFF), CapEffect.Rim(0xFFD7F0FF.toInt(), 0xFFD7F0FF.toInt(), 0xFFB4D2F0.toInt(), widthDp = 0.75f),
        ))))
        row(sheet, "NOTCHES + RING MARKS", flat.copy(outline = KeyOutline.NOTCHES, effects = KeyEffects(
            caps = listOf(CapEffect.GlowOutline(0xFFFFC446.toInt(), widthDp = 0.8f, glowDp = 1.1f)),
            decor = listOf(KeyDecor.Marks(KeyRole.ALL, listOf(MarkKind.THIN_RING), ink = 0xC878FFAA.toInt(), sizeDp = 4f, place = MarkPlace.CORNERS)),
        )))
        // The first key held down: its face lights up under the hatching.
        val pressed = row(sheet, "SCANLINES + PRESSED HATCH", flat.copy(effects = KeyEffects(caps = listOf(
            CapEffect.GlowOutline(0xFF46FF82.toInt(), widthDp = 1.1f, glowDp = 1.3f),
            PressHatch(ground = 0xFF14643A.toInt(), ink = 0xC846FF82.toInt()),
            FaceScanlines(0x46000000),
        ))))
        pressed.getChildAt(0).isPressed = true
        sheet.addView(SuggestionStripView(sheet.context).apply {
            applyTheme(Themes.GRAPHITE, DeckFrame(FrameStyle.HUD, 0xE63CE1FF.toInt(), widthDp = 0.75f, insetDp = 3f, glowDp = 2f))
            show(listOf(SuggestionStripView.Item("hello"), SuggestionStripView.Item("help", highlighted = true), SuggestionStripView.Item("helmet")))
        }, LinearLayout.LayoutParams(MATCH_PARENT, (44 * density).toInt()))
        val bubbles = DeckLook(0xFF12061C.toInt(), 0xFF040C12.toInt(), DeckTexture.BUBBLES, ink = 0xFF78FFC8.toInt(), scaleDp = 15f, amount = 0.4f, seed = 3,
            frame = DeckFrame(FrameStyle.HUD, 0xFF39E6FF.toInt(), widthDp = 1f, insetDp = 4f, glowDp = 2f))
        sheet.addView(TextView(sheet.context).apply {
            text = "BUBBLES + HUD"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(32, 24, 32, 8)
            background = DeckDrawable(bubbles, density)
        }, LinearLayout.LayoutParams(MATCH_PARENT, (120 * density).toInt()))
    }

    /**
     * The beauty pieces (#613): a powder pan's shell ridges and shimmer, a pearl's dome, water drops, a glass
     * block of liquid standing on gold stems, and the caustics, silk, sheen, drops and vignette decks, in
     * `keyboard/skins/engine_beauty.png`.
     */
    @Test
    fun beauty() = sheet("keyboard/skins/engine_beauty.png") { sheet ->
        val flat = base.copy(shape = KeyShape.FLAT)
        val density = sheet.resources.displayMetrics.density
        row(sheet, "SHELL FAN + SHIMMER", flat.copy(effects = KeyEffects(caps = listOf(
            ShellFan(0x40FFFFFF, 0x40000000), Shimmer(0xC8FFFFFF.toInt()),
        ))))
        row(sheet, "DOME + DROPS", flat.copy(effects = KeyEffects(caps = listOf(
            Dome(0xFFFFFEFA.toInt(), 0xFF8C7A64.toInt(), x = 0.36f, y = 0.26f, radius = 0.9f, power = 1.1f),
            Drops(count = 4, chance = 1f, body = 0x40FFFFFF),
        ))))
        val glass = flat.copy(effects = KeyEffects(caps = listOf(GlassBlock(
            top = 0xFFFFFEF8.toInt(), left = 0xFFFAF4E2.toInt(), right = 0xFFE8D6B0.toInt(), bottom = 0xFFD6B880.toInt(),
            clearTop = 0xFFFDF8EA.toInt(), clearBottom = 0xFFFAF0D6.toInt(), liquidTop = 0xFFF6DEA0.toInt(), liquidBottom = 0xFFE0B05C.toInt(),
            edge = 0xFFAA7832.toInt(), line = 0xFFD6A856.toInt(), caustic = 0xFFFFECAA.toInt(),
        ))))
        val box = LinearLayout(sheet.context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, (8 * density).toInt()) }
        sheet.addView(box)
        row(box, "GLASS BLOCK + STEMS", glass)
        box.background = DeckDrawable(DeckLook(0xFFF1DCB7.toInt()), density)
            .withBed(KeyBed(light = 0x3C784C14, blurDp = 2f, top = 0.1f, belowDp = 4f, stem = 0xFFE6B456.toInt(), stemDp = 8.7f), box, density, glass.cornerRatio)
        val decks = listOf(
            "CAUSTICS" to DeckLook(0xFFD4F0F6.toInt(), 0xFF80C6D6.toInt(), DeckTexture.CAUSTICS, ink = 0xFFFFFFFF.toInt(), scaleDp = 23f, amount = 0.6f, seed = 31),
            "SILK" to DeckLook(0xFF200E06.toInt(), 0xFF200E06.toInt(), DeckTexture.SILK, ink = 0xFFFAD29C.toInt(), scaleDp = 40f, amount = 1f, seed = 61),
            "SHEEN" to DeckLook(0xFFF6DAD6.toInt(), 0xFFE2B8B4.toInt(), DeckTexture.SHEEN, ink = 0xFFFFFFFF.toInt(), scaleDp = 8f, amount = 0.5f, seed = 613),
            "DROPS" to DeckLook(0xFF80C6D6.toInt(), 0xFF80C6D6.toInt(), DeckTexture.DROPS, ink = 0xFFFFFFFF.toInt(), scaleDp = 4f, amount = 1f, seed = 17),
            "VIGNETTE" to DeckLook(0xFFF6DAD6.toInt(), 0xFFF6DAD6.toInt(), DeckTexture.VIGNETTE, ink = 0xFF000000.toInt(), amount = 0.6f),
        )
        for ((name, look) in decks) {
            sheet.addView(TextView(sheet.context).apply {
                text = name
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(16, 8, 16, 8)
                background = DeckDrawable(look, density)
            }, LinearLayout.LayoutParams(MATCH_PARENT, (56 * density).toInt()))
        }
    }

    /**
     * The atelier pieces (#612): quilting under a stitched seam, a watch dial's sunburst with its hour marks and
     * knurled bezel, a halo of set stones, the balance wheel beside the Enter's legend, and the baroque scroll and
     * the ruled line marks, in `keyboard/skins/engine_atelier.png`.
     */
    @Test
    fun atelier() = sheet("keyboard/skins/engine_atelier.png") { sheet ->
        val flat = base.copy(shape = KeyShape.FLAT)
        val gold = 0xFFE2B662.toInt()
        row(sheet, "QUILT + STITCH", flat.copy(effects = KeyEffects(caps = listOf(
            Quilt(crease = 0xE6000000.toInt(), light = 0x1EFFFFFF, stitch = 0xBE808086.toInt()),
            Stitch(0xE696969C.toInt(), shadow = 0x96000000.toInt()),
        ))))
        row(sheet, "CIRCLE + SUNBURST + HOUR MARKS + KNURL", flat.copy(outline = KeyOutline.CIRCLE, effects = KeyEffects(caps = listOf(
            Sunburst(0xFF081032.toInt(), 0xFF16286A.toInt(), 0xFF3656AC.toInt()),
            HourMarks(0xD2D6DCE8.toInt()),
            Knurl(0x96282C36.toInt()),
        ))))
        row(sheet, "PILL + PAVE + BALANCE WHEEL", flat.copy(outline = KeyOutline.PILL, effects = KeyEffects(caps = listOf(
            Pave(0xFFE6EAF2.toInt(), setting = 0xC86E3C32.toInt(), light = 0xE6FFFFFF.toInt(), roles = KeyRole.ALL - KeyRole.ENTER),
            BalanceWheel(roles = setOf(KeyRole.ENTER)),
        ))))
        row(sheet, "SCROLL MARKS", flat.copy(effects = KeyEffects(decor = listOf(
            KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.SCROLL), ink = gold, sizeDp = 19f, place = MarkPlace.FLANKS),
        ))))
        row(sheet, "RULE MARKS", flat.copy(effects = KeyEffects(decor = listOf(
            KeyDecor.Marks(setOf(KeyRole.SPACE), listOf(MarkKind.RULE), ink = gold, sizeDp = 40f, place = MarkPlace.FLANKS),
        ))))
    }

    /**
     * The cockpit pieces (#607): brushed metal on the face, a compass rose under the Enter's legend, and the
     * burl and teak decks, in `keyboard/skins/engine_cockpit.png`.
     */
    @Test
    fun cockpit() = sheet("keyboard/skins/engine_cockpit.png") { sheet ->
        val flat = base.copy(shape = KeyShape.FLAT)
        val density = sheet.resources.displayMetrics.density
        row(sheet, "BRUSHED FACE + COMPASS ROSE", flat.copy(effects = KeyEffects(caps = listOf(
            BrushedFace(0x46FFFFFF, 0x40000000, roles = KeyRole.ALL - KeyRole.ENTER),
            CompassRose(light = 0x60FFFFFF, dark = 0x50000000, ring = 0x60000000, roles = setOf(KeyRole.ENTER)),
        ))))
        val decks = listOf(
            "BURL" to DeckLook(0xFF46200C.toInt(), 0xFF2C1206.toInt(), DeckTexture.BURL, ink = 0xFFB0703C.toInt(), scaleDp = 9f, amount = 1f, seed = 607),
            "TEAK" to DeckLook(0xFF96603A.toInt(), 0xFF8A5832.toInt(), DeckTexture.TEAK, ink = 0xFF22140A.toInt(), scaleDp = 14.5f, amount = 1f, seed = 607),
        )
        for ((name, look) in decks) {
            sheet.addView(TextView(sheet.context).apply {
                text = name
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(16, 8, 16, 8)
                background = DeckDrawable(look, density)
            }, LinearLayout.LayoutParams(MATCH_PARENT, (96 * density).toInt()))
        }
    }

    /**
     * The field pieces (#609): sand settled on the face, webbing straps under a row of keys, and the woven,
     * scuffed and mossy decks, in `keyboard/skins/engine_field.png`.
     */
    @Test
    fun field() = sheet("keyboard/skins/engine_field.png") { sheet ->
        val density = sheet.resources.displayMetrics.density
        row(sheet, "DUST", base.copy(effects = KeyEffects(caps = listOf(
            Dust(0xC8D2B888.toInt(), 0xE6E2CCA0.toInt(), from = 0.3f, grains = 60, roles = KeyRole.ALL - KeyRole.ENTER),
        ))))
        val straps = row(sheet, "WEBBING STRAPS", base)
        straps.setPadding(8, (10 * density).toInt(), 8, (10 * density).toInt())
        straps.background = DeckDrawable(DeckLook(0xFF222614.toInt()), density).withBed(
            KeyBed(light = 0xBE000000.toInt(), blurDp = 1.9f, top = 0.1f, belowDp = 1.9f,
                straps = Webbing(light = 0xFF9C9A68.toInt(), dark = 0xFF545632.toInt(), thread = 0xFF3A3A20.toInt())),
            straps, density, base.cornerRatio,
        )
        val decks = listOf(
            "WEAVE" to DeckLook(0xFF222614.toInt(), texture = DeckTexture.WEAVE, ink = 0xFF424628.toInt(), scaleDp = 19f, amount = 1f, seed = 609),
            "SCUFFS" to DeckLook(0xFFAA9064.toInt(), texture = DeckTexture.SCUFFS, ink = 0xFFD6C092.toInt(), scaleDp = 19f, amount = 1f, seed = 609),
            "MOSS" to DeckLook(0xFF383E20.toInt(), texture = DeckTexture.MOSS, ink = 0xFF543C1E.toInt(), scaleDp = 1f, amount = 1f, seed = 609),
        )
        for ((name, look) in decks) {
            sheet.addView(TextView(sheet.context).apply {
                text = name
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(16, 8, 16, 8)
                background = DeckDrawable(look, density)
            }, LinearLayout.LayoutParams(MATCH_PARENT, (96 * density).toInt()))
        }
    }

    private fun sheet(image: String, settleMs: Long = 0L, fill: (LinearLayout) -> Unit) {
        applyScreen(Device.PHONE, Look.DARK)
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            val sheet = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(base.theme.deck) }
            activity.setContentView(FrameLayout(activity).apply { addView(sheet, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            fill(sheet)
            idle()
            // A pressed key's animation, run to its end.
            if (settleMs > 0L) Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(settleMs))
            sheet.captureRoboImage(image, screenshotOptions)
        }
        idle()
    }

    /** A labelled row: three letters, a wide space bar and Enter, as [style] draws them. */
    private fun row(sheet: LinearLayout, label: String, style: KeyboardStyle): LinearLayout {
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
        return keys
    }

    private companion object {
        /** Longer than a key's press animation. */
        const val PRESS_SETTLE_MS = 300L
    }
}
