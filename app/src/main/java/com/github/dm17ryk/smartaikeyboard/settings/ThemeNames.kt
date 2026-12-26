package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

// The built-in themes' names and collection titles as Themes shows them (#775). Only what is shown changes:
// the theme's id stays its key in the saved style, backups, logs and reports, and KeyboardTheme.name stays
// English for them. A theme this build does not name here (Material You, a user's own) keeps its text.

/** A built-in theme's name by its id. */
private val THEME_NAMES: Map<String, Int> = mapOf(
    "paper" to R.string.theme_paper,
    "graphite" to R.string.theme_graphite,
    "carbon" to R.string.theme_carbon,
    "sage" to R.string.theme_sage,
    "ocean" to R.string.theme_ocean,
    "retro" to R.string.theme_retro,
    "ivory_brass" to R.string.theme_ivory_brass,
    "slate_bronze" to R.string.theme_slate_bronze,
    "jet_steel" to R.string.theme_jet_steel,
    "porcelain_cobalt" to R.string.theme_porcelain_cobalt,
    "ember" to R.string.theme_ember,
    "rosewood" to R.string.theme_rosewood,
    "moss" to R.string.theme_moss,
    "tide" to R.string.theme_tide,
    "ruby" to R.string.theme_ruby,
    "coral" to R.string.theme_coral,
    "tangerine" to R.string.theme_tangerine,
    "honey" to R.string.theme_honey,
    "lime" to R.string.theme_lime,
    "fern" to R.string.theme_fern,
    "jade" to R.string.theme_jade,
    "lagoon" to R.string.theme_lagoon,
    "azure" to R.string.theme_azure,
    "cobalt" to R.string.theme_cobalt,
    "iris" to R.string.theme_iris,
    "grape" to R.string.theme_grape,
    "orchid" to R.string.theme_orchid,
    "flamingo" to R.string.theme_flamingo,
    "bubblegum" to R.string.theme_bubblegum,
    "lavender" to R.string.theme_lavender,
    "peach" to R.string.theme_peach,
    "mint" to R.string.theme_mint,
    "sky" to R.string.theme_sky,
    "butter" to R.string.theme_butter,
    "candy" to R.string.theme_candy,
    "fiesta" to R.string.theme_fiesta,
    "dusk" to R.string.theme_dusk,
    "reef" to R.string.theme_reef,
    "grove" to R.string.theme_grove,
    "neon" to R.string.theme_neon,
    "daybreak" to R.string.theme_daybreak,
    "polar" to R.string.theme_polar,
    "citrus" to R.string.theme_citrus,
    "abyss" to R.string.theme_abyss,
    "berry" to R.string.theme_berry,
    "meadow" to R.string.theme_meadow,
    "rainbow" to R.string.theme_rainbow,
    "trans" to R.string.theme_trans,
    "bi" to R.string.theme_bi,
    "pan" to R.string.theme_pan,
    "lesbian" to R.string.theme_lesbian,
    "cloud" to R.string.theme_cloud,
    "clay" to R.string.theme_clay,
    "midnight" to R.string.theme_midnight,
    "blush" to R.string.theme_blush,
    "typewriter" to R.string.theme_typewriter,
    "terminal" to R.string.theme_terminal,
    "navy" to R.string.theme_navy,
    "steel" to R.string.theme_steel,
    "bauhaus" to R.string.theme_bauhaus,
    "mint_rose_gold" to R.string.theme_mint_rose_gold,
    "blush_silver" to R.string.theme_blush_silver,
    "lavender_copper" to R.string.theme_lavender_copper,
    "peach_gold" to R.string.theme_peach_gold,
    "olive_copper" to R.string.theme_olive_copper,
    "noir_chrome" to R.string.theme_noir_chrome,
    "walnut_brass" to R.string.theme_walnut_brass,
    "ink_nickel" to R.string.theme_ink_nickel,
    "snow" to R.string.theme_snow,
    "ink" to R.string.theme_ink,
    "fog" to R.string.theme_fog,
    "stone" to R.string.theme_stone,
    "desert" to R.string.theme_desert,
    "autumn" to R.string.theme_autumn,
    "tundra" to R.string.theme_tundra,
    "avocado" to R.string.theme_avocado,
    "watermelon" to R.string.theme_watermelon,
    "lemon" to R.string.theme_lemon,
    "blueberry" to R.string.theme_blueberry,
    "rgb" to R.string.theme_rgb,
    "stealth" to R.string.theme_stealth,
)

/** A collection's title by its English name ([KeyboardTheme.collection]). */
private val COLLECTION_NAMES: Map<String, Int> = mapOf(
    "Essentials" to R.string.theme_collection_essentials,
    "Signature" to R.string.theme_collection_signature,
    "Monocolor" to R.string.theme_collection_monocolor,
    "Pastel" to R.string.theme_collection_pastel,
    "Multicolor" to R.string.theme_collection_multicolor,
    "Gradient" to R.string.theme_collection_gradient,
    "Pride" to R.string.theme_collection_pride,
    "Morph" to R.string.theme_collection_morph,
    "Classics" to R.string.theme_collection_classics,
    "Vintage" to R.string.theme_collection_vintage,
    "Minimalist" to R.string.theme_collection_minimalist,
    "Nature" to R.string.theme_collection_nature,
    "Fruits" to R.string.theme_collection_fruits,
    "Gamer" to R.string.theme_collection_gamer,
)

/** This theme's name in the page's language. */
internal fun KeyboardTheme.label(ctx: Context): String = THEME_NAMES[id]?.let(ctx::getString) ?: name

/** A collection's title in the page's language; one this build does not know as it is. */
internal fun collectionLabel(ctx: Context, collection: String): String = COLLECTION_NAMES[collection]?.let(ctx::getString) ?: collection

/** The ids of the themes named here, for the test that every built-in theme has a name. */
internal val NAMED_THEME_IDS: Set<String> get() = THEME_NAMES.keys

/** The collections titled here, for the same test. */
internal val TITLED_COLLECTIONS: Set<String> get() = COLLECTION_NAMES.keys
