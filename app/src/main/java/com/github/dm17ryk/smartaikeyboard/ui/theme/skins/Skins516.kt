package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight

/** Surfaces of #516. The finish determines how a key catches light, the palette supplies its colours. */
enum class Finish { BRICK, LIMESTONE, ANDESITE, STEEL, COPPER, VERDIGRIS, BRONZE, BRASS }

internal object Skins516 {
    private val enter = setOf(KeyRole.ENTER)
    private val space = setOf(KeyRole.SPACE)

    private fun skin(
        id: String,
        @StringRes name: Int,
        @StringRes description: Int,
        title: String,
        finish: Finish,
        key: KeyPalette,
        deck: Int,
        cloud: Int,
        strip: Int,
        accent: KeyPalette = key,
        legendShade: Int = 0,
    ): Skin {
        val masonry = finish == Finish.BRICK || finish == Finish.LIMESTONE
        val sans = finish == Finish.STEEL || finish == Finish.BRASS
        val outline = when (finish) {
            Finish.BRICK, Finish.LIMESTONE -> KeyOutline.ROUNDED
            Finish.ANDESITE -> KeyOutline.FITTED
            Finish.STEEL, Finish.VERDIGRIS, Finish.BRONZE -> KeyOutline.PLATE
            else -> KeyOutline.ROUNDED
        }
        val caps = buildList<CapEffect> {
            add(CapEffect.Material(finish, key.top, roles = KeyRole.ALL - enter))
            add(CapEffect.Material(finish, accent.top, enter = true, roles = enter))
            add(CapEffect.Bevel(
                light = if (finish == Finish.STEEL) 0x908FAAC8.toInt() else 0x70FFF0CA,
                dark = 0x80200E05.toInt(), widthDp = if (masonry) 0.7f else 0.95f,
            ))
            when (finish) {
                Finish.BRONZE -> add(CapEffect.InnerLine(0xCC210F04.toInt(), insetDp = 1.9f, widthDp = 0.65f))
                Finish.BRASS -> add(CapEffect.InnerLine(0xA0794C04.toInt(), insetDp = 1.25f, widthDp = 0.45f))
                else -> Unit
            }
            // A soft light under the legends of a mottled face, so the dark letters keep 4.5:1 on its dark patches (#598).
            // The space bar's is as wide as its language name and a little stronger: the name's strokes are thin.
            if (legendShade != 0) {
                add(CapEffect.Spot(legendShade, widthDp = SHADE_DP, heightDp = SHADE_DP, softDp = SHADE_SOFT_DP,
                    roles = KeyRole.ALL - enter - space, middle = true, legendReach = Skins122.LEGEND_SHADE_REACH,
                    largeReach = LARGE_SHADE_REACH))
                add(CapEffect.Spot(ColorUtils.setAlphaComponent(legendShade, minOf(255, (legendShade ushr 24) * SPACE_SHADE_GAIN / 100)),
                    widthDp = SHADE_DP, heightDp = SPACE_SHADE_DP, softDp = SHADE_SOFT_DP,
                    roles = space, middle = true, labelReach = SHADE_LABEL_REACH))
            }
        }
        return Skin(
            id = id, name = name, descriptionRes = description,
            theme = KeyboardTheme(
                id = "${Skins.THEME_PREFIX}$id", name = title, dark = !masonry,
                deck = deck, letter = key, function = key, accent = accent,
                hint = key.legend, stripText = strip, stripDivider = DeckTextures.mix(deck, strip, 0.4f),
                popup = key.top, popupText = key.legend, collection = "Skins",
            ),
            shape = if (finish == Finish.ANDESITE) KeyShape.FLAT else KeyShape.CHICLET,
            outline = outline, corner = if (finish == Finish.COPPER) 0.11f else 0.08f,
            effects = KeyEffects(caps = caps, legendGlow = LegendGlow(
                color = if (masonry || finish == Finish.COPPER || finish == Finish.VERDIGRIS || finish == Finish.BRASS)
                    0xB0FFE5AA.toInt() else 0xEB160A03.toInt(),
                radiusDp = 0.55f, dyDp = 0.55f,
            )),
            deck = DeckLook(deck, texture = DeckTexture.NOISE, ink = cloud, scaleDp = 11.3f, amount = 1f, seed = 516,
                layers = listOf(DeckLayer(DeckTexture.GRAIN, 0x25000000, amount = 0.65f, seed = 517))),
            font = SkinFont(if (sans) LegendFont.SANS else LegendFont.EB_GARAMOND, LegendWeight.BOLD),
        )
    }

    val ALL = listOf(
        skin("red_brick", R.string.skin_red_brick, R.string.skin_red_brick_description,
            "Red brick", Finish.BRICK, KeyPalette(0xFFD46B4B.toInt(), 0xFF702416.toInt(), 0xFF230B05.toInt()),
            0xFFE6E3D8.toInt(), 0xFF9E9B92.toInt(), 0xFF3D1D15.toInt(),
            accent = KeyPalette(0xFF342B29.toInt(), 0xFF160F10.toInt(), 0xFFFFE2C8.toInt()), legendShade = 0x78FFE6D2),
        skin("jerusalem_stone", R.string.skin_jerusalem_stone, R.string.skin_jerusalem_stone_description,
            "Jerusalem stone", Finish.LIMESTONE, KeyPalette(0xFFE5C999.toInt(), 0xFFA67D50.toInt(), 0xFF422A16.toInt()),
            0xFFD1B58D.toInt(), 0xFF876848.toInt(), 0xFF301B0D.toInt(),
            accent = KeyPalette(0xFFE2A98A.toInt(), 0xFFAB6545.toInt(), 0xFF40200D.toInt())),
        skin("megalith", R.string.skin_megalith, R.string.skin_megalith_description,
            "Megalith", Finish.ANDESITE, KeyPalette(0xFF615B51.toInt(), 0xFF231F19.toInt(), 0xFFFFFAE7.toInt()),
            0xFF171513.toInt(), 0xFF34302B.toInt(), 0xFFEDE1CC.toInt()),
        skin("forged_steel", R.string.skin_forged_steel, R.string.skin_forged_steel_description,
            "Forged steel", Finish.STEEL, KeyPalette(0xFF394554.toInt(), 0xFF101823.toInt(), 0xFFF1F7FF.toInt()),
            0xFF0C0F14.toInt(), 0xFF272C32.toInt(), 0xFFC9DDEF.toInt(),
            accent = KeyPalette(0xFF2B465A.toInt(), 0xFF142130.toInt(), 0xFFF1F7FF.toInt())),
        skin("forged_copper", R.string.skin_forged_copper, R.string.skin_forged_copper_description,
            "Forged copper", Finish.COPPER, KeyPalette(0xFFDF8750.toInt(), 0xFF873619.toInt(), 0xFF110402.toInt()),
            0xFF251411.toInt(), 0xFF4F2B1E.toInt(), 0xFFFFC598.toInt(),
            accent = KeyPalette(0xFFF4AB6C.toInt(), 0xFF91451B.toInt(), 0xFF230B03.toInt())),
        skin("verdigris", R.string.skin_verdigris, R.string.skin_verdigris_description,
            "Verdigris", Finish.VERDIGRIS, KeyPalette(0xFFD67D49.toInt(), 0xFF8F461C.toInt(), 0xFF170902.toInt()),
            0xFF112320.toInt(), 0xFF314538.toInt(), 0xFFFFD1A7.toInt(),
            accent = KeyPalette(0xFF31998B.toInt(), 0xFF10443F.toInt(), 0xFF080E09.toInt())),
        skin("bronze", R.string.skin_bronze, R.string.skin_bronze_description,
            "Bronze", Finish.BRONZE, KeyPalette(0xFF5D3D22.toInt(), 0xFF241207.toInt(), 0xFFFFDE98.toInt()),
            0xFF17110D.toInt(), 0xFF352618.toInt(), 0xFFFFCB7D.toInt(),
            accent = KeyPalette(0xFF644021.toInt(), 0xFF321905.toInt(), 0xFFFFE1AA.toInt())),
        skin("brass", R.string.skin_brass, R.string.skin_brass_description,
            "Brass", Finish.BRASS, KeyPalette(0xFFD7AE4C.toInt(), 0xFF946018.toInt(), 0xFF130F07.toInt()),
            0xFF201C16.toInt(), 0xFF443925.toInt(), 0xFFFFDC85.toInt()),
    )

    /** A legend's soft light: its size before it grows to the letters, and its soft edge, dp. */
    private const val SHADE_DP = 20f
    private const val SHADE_SOFT_DP = 5f
    /**
     * How far a legend's light reaches round a Large keys letter's box ([CapEffect.Spot.largeReach], #669): a wide
     * letter's top corners (Ы, Л) on its light, where the face's dark patches came through its soft edge.
     */
    private const val LARGE_SHADE_REACH = 2.3f
    /** The space bar's light: its height, dp, how far it reaches past the language name (in half the name's widths), and its strength (percent of the others'). */
    private const val SPACE_SHADE_DP = 22f
    private const val SHADE_LABEL_REACH = 1.3f
    private const val SPACE_SHADE_GAIN = 130
}
