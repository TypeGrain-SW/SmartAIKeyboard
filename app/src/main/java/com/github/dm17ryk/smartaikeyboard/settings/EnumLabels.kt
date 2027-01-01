package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.about.InstallSource
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.feedback.CrashKind
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.llm.catalog.FilterDimension
import com.github.dm17ryk.smartaikeyboard.llm.catalog.ModelKind
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Pick
import com.github.dm17ryk.smartaikeyboard.llm.catalog.SortBy
import com.github.dm17ryk.smartaikeyboard.llm.catalog.Source
import com.github.dm17ryk.smartaikeyboard.ime.ClipKeep
import com.github.dm17ryk.smartaikeyboard.ime.ClipPastes
import com.github.dm17ryk.smartaikeyboard.ime.ClipTime
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardMode
import com.github.dm17ryk.smartaikeyboard.ime.StartLanguage
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.FontCategory
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.SuggestionSize
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeMode

// What a Settings page shows for each theme enum (#604). The enums keep their English `title`: it is a
// name in logs and tests, never stored. The saved value is the enum name, so these only change what is shown.

internal fun SuggestionSize.label(ctx: Context): String = ctx.getString(
    when (this) {
        SuggestionSize.DEFAULT -> R.string.label_suggestions_default
        SuggestionSize.LARGE -> R.string.label_suggestions_large
        SuggestionSize.LARGER -> R.string.label_suggestions_larger
        SuggestionSize.LARGEST -> R.string.label_suggestions_largest
    },
)

internal fun ThemeMode.label(ctx: Context): String = when (this) {
    ThemeMode.SYSTEM -> ctx.getString(R.string.label_theme_system)
    ThemeMode.LIGHT -> ctx.getString(R.string.label_theme_light)
    ThemeMode.DARK -> ctx.getString(R.string.label_theme_dark)
    ThemeMode.AMOLED -> ctx.getString(R.string.label_theme_amoled)
}

internal fun KeyboardCase.label(ctx: Context): String = when (this) {
    KeyboardCase.NONE -> ctx.getString(R.string.label_case_none)
    KeyboardCase.PLATE -> ctx.getString(R.string.label_case_plate)
    KeyboardCase.ALUMINIUM -> ctx.getString(R.string.label_case_aluminium)
    KeyboardCase.PLASTIC -> ctx.getString(R.string.label_case_plastic)
    KeyboardCase.WOOD -> ctx.getString(R.string.label_case_wood)
}

internal fun KeyShape.label(ctx: Context): String = when (this) {
    KeyShape.FLAT -> ctx.getString(R.string.label_shape_flat)
    KeyShape.CHICLET -> ctx.getString(R.string.label_shape_chiclet)
    KeyShape.CYLINDRICAL -> ctx.getString(R.string.label_shape_cylindrical)
    KeyShape.PILL -> ctx.getString(R.string.label_shape_pill)
    KeyShape.GLOSS -> ctx.getString(R.string.label_shape_gloss)
    KeyShape.RETRO -> ctx.getString(R.string.label_shape_retro)
    KeyShape.ROUND -> ctx.getString(R.string.label_shape_round)
    KeyShape.LOW -> ctx.getString(R.string.label_shape_low)
    KeyShape.STUDIO -> ctx.getString(R.string.label_shape_studio)
    KeyShape.TYPEWRITER -> ctx.getString(R.string.label_shape_typewriter)
    KeyShape.ANTIQUE -> ctx.getString(R.string.label_shape_antique)
    // Keycap profile names, the same in every language.
    KeyShape.SA, KeyShape.DSA, KeyShape.XDA, KeyShape.MT3, KeyShape.OEM, KeyShape.KAT -> title
}

internal fun LightEffect.label(ctx: Context): String = when (this) {
    LightEffect.NONE -> ctx.getString(R.string.label_light_none)
    LightEffect.STATIC -> ctx.getString(R.string.label_light_static)
    LightEffect.WHITE -> ctx.getString(R.string.label_light_white)
    LightEffect.BREATHING -> ctx.getString(R.string.label_light_breathing)
    LightEffect.WAVE -> ctx.getString(R.string.label_light_wave)
    LightEffect.WATERFALL -> ctx.getString(R.string.label_light_waterfall)
    LightEffect.SPECTRUM -> ctx.getString(R.string.label_light_spectrum)
    LightEffect.REACTIVE -> ctx.getString(R.string.label_light_reactive)
    LightEffect.RIPPLE -> ctx.getString(R.string.label_light_ripple)
    LightEffect.STARLIGHT -> ctx.getString(R.string.label_light_starlight)
    LightEffect.SPIRAL -> ctx.getString(R.string.label_light_spiral)
    LightEffect.RAIN -> ctx.getString(R.string.label_light_rain)
    LightEffect.VISOR -> ctx.getString(R.string.label_light_visor)
    LightEffect.FIRE -> ctx.getString(R.string.label_light_fire)
}

internal fun Backdrop.label(ctx: Context): String = when (this) {
    Backdrop.NONE -> ctx.getString(R.string.label_backdrop_none)
    Backdrop.LIGHT_OAK -> ctx.getString(R.string.label_backdrop_light_oak)
    Backdrop.WALNUT -> ctx.getString(R.string.label_backdrop_walnut)
    Backdrop.EBONY -> ctx.getString(R.string.label_backdrop_ebony)
    Backdrop.CARBON -> ctx.getString(R.string.label_backdrop_carbon)
    Backdrop.BRUSHED_STEEL -> ctx.getString(R.string.label_backdrop_brushed_steel)
    Backdrop.ANODIZED_BLUE -> ctx.getString(R.string.label_backdrop_anodized_blue)
    Backdrop.ANODIZED_ROSE -> ctx.getString(R.string.label_backdrop_anodized_rose)
    Backdrop.LEATHER -> ctx.getString(R.string.label_backdrop_leather)
    Backdrop.FELT -> ctx.getString(R.string.label_backdrop_felt)
    Backdrop.MARBLE -> ctx.getString(R.string.label_backdrop_marble)
    Backdrop.CONCRETE -> ctx.getString(R.string.label_backdrop_concrete)
    Backdrop.PAPER -> ctx.getString(R.string.label_backdrop_paper)
    Backdrop.DUSK -> ctx.getString(R.string.label_backdrop_dusk)
    Backdrop.LAGOON -> ctx.getString(R.string.label_backdrop_lagoon)
    Backdrop.EMBER -> ctx.getString(R.string.label_backdrop_ember)
    Backdrop.AURORA -> ctx.getString(R.string.label_backdrop_aurora)
    Backdrop.STARRY_NIGHT -> ctx.getString(R.string.label_backdrop_starry_night)
    Backdrop.SUNSET -> ctx.getString(R.string.label_backdrop_sunset)
    Backdrop.OCEAN -> ctx.getString(R.string.label_backdrop_ocean)
    Backdrop.BOKEH -> ctx.getString(R.string.label_backdrop_bokeh)
    Backdrop.NEON_GRID -> ctx.getString(R.string.label_backdrop_neon_grid)
    Backdrop.PASTEL -> ctx.getString(R.string.label_backdrop_pastel)
    Backdrop.PHOTO -> ctx.getString(R.string.label_backdrop_photo)
}

internal fun LegendWeight.label(ctx: Context): String = when (this) {
    LegendWeight.REGULAR -> ctx.getString(R.string.label_weight_regular)
    LegendWeight.MEDIUM -> ctx.getString(R.string.label_weight_medium)
    LegendWeight.BOLD -> ctx.getString(R.string.label_weight_bold)
}

internal fun FontCategory.label(ctx: Context): String = when (this) {
    FontCategory.SANS -> ctx.getString(R.string.label_fontcat_sans)
    FontCategory.ROUNDED -> ctx.getString(R.string.label_fontcat_rounded)
    FontCategory.GEOMETRIC -> ctx.getString(R.string.label_fontcat_geometric)
    FontCategory.CONDENSED -> ctx.getString(R.string.label_fontcat_condensed)
    FontCategory.SERIF -> ctx.getString(R.string.label_fontcat_serif)
    FontCategory.SLAB -> ctx.getString(R.string.label_fontcat_slab)
    FontCategory.MONO -> ctx.getString(R.string.label_fontcat_mono)
    FontCategory.TYPEWRITER -> ctx.getString(R.string.label_fontcat_typewriter)
    FontCategory.HANDWRITING -> ctx.getString(R.string.label_fontcat_handwriting)
    FontCategory.PIXEL -> ctx.getString(R.string.label_fontcat_pixel)
    FontCategory.DISPLAY -> ctx.getString(R.string.label_fontcat_display)
}

internal fun KeyboardMode.label(ctx: Context): String = when (this) {
    KeyboardMode.STANDARD -> ctx.getString(R.string.label_keyboardmode_standard)
    KeyboardMode.ONE_HANDED_LEFT -> ctx.getString(R.string.label_keyboardmode_left)
    KeyboardMode.ONE_HANDED_RIGHT -> ctx.getString(R.string.label_keyboardmode_right)
    KeyboardMode.SPLIT -> ctx.getString(R.string.label_keyboardmode_split)
    KeyboardMode.FLOATING -> ctx.getString(R.string.label_keyboardmode_floating)
}

internal fun ClipKeep.label(ctx: Context): String = when (this) {
    ClipKeep.MIN_15 -> ctx.getString(R.string.label_clipkeep_min_15)
    ClipKeep.HOUR_1 -> ctx.getString(R.string.label_clipkeep_hour_1)
    ClipKeep.HOURS_6 -> ctx.getString(R.string.label_clipkeep_hours_6)
}

internal fun StartLanguage.label(ctx: Context): String = when (this) {
    StartLanguage.PER_APP -> ctx.getString(R.string.label_startlang_per_app)
    StartLanguage.LAST -> ctx.getString(R.string.label_startlang_last)
    StartLanguage.FIXED -> ctx.getString(R.string.label_startlang_fixed)
}

internal fun StartLanguage.description(ctx: Context): String = when (this) {
    StartLanguage.PER_APP -> ctx.getString(R.string.desc_startlang_per_app)
    StartLanguage.LAST -> ctx.getString(R.string.desc_startlang_last)
    StartLanguage.FIXED -> ctx.getString(R.string.desc_startlang_fixed)
}

internal fun ClipPastes.label(ctx: Context): String = ctx.getString(when (this) {
    ClipPastes.ONE -> R.string.clip_pastes_one
    ClipPastes.TWO -> R.string.clip_pastes_two
    ClipPastes.THREE -> R.string.clip_pastes_three
    ClipPastes.FIVE -> R.string.clip_pastes_five
    ClipPastes.NEVER -> R.string.clip_pastes_never
})

internal fun ClipTime.label(ctx: Context): String = ctx.getString(when (this) {
    ClipTime.SEC_30 -> R.string.clip_time_sec_30
    ClipTime.MIN_1 -> R.string.clip_time_min_1
    ClipTime.MIN_5 -> R.string.clip_time_min_5
    ClipTime.MIN_15 -> R.string.clip_time_min_15
    ClipTime.HOUR_1 -> R.string.clip_time_hour_1
})

// Where a learned word came from and why one was removed (#759): the saved value is the enum's code.

internal fun WordSource.label(ctx: Context): String = ctx.getString(when (this) {
    WordSource.TYPED -> R.string.learned_source_typed
    WordSource.EDITED -> R.string.learned_source_edited
    WordSource.UNDO -> R.string.learned_source_undo
    WordSource.PICKED -> R.string.learned_source_picked
    WordSource.HAND -> R.string.learned_source_hand
    WordSource.AI -> R.string.learned_source_ai
    WordSource.UNKNOWN -> R.string.learned_source_unknown
    WordSource.NAME -> R.string.learned_source_name
})

internal fun RemovedReason.label(ctx: Context): String = ctx.getString(when (this) {
    RemovedReason.DELETED -> R.string.learned_removed_deleted
    RemovedReason.EDITED -> R.string.learned_removed_edited
    RemovedReason.FIXED -> R.string.learned_removed_fixed
    RemovedReason.CLEANUP -> R.string.learned_removed_cleanup
    RemovedReason.REVIEW -> R.string.learned_removed_review
})

// The catalogue's sort, filters, marks and picks (#775). Their English `label` stays for logs and tests.

internal fun SortBy.label(ctx: Context): String = ctx.getString(when (this) {
    SortBy.DOWNLOADS -> R.string.sort_downloads
    SortBy.LIKES -> R.string.sort_likes
    SortBy.NEWEST -> R.string.sort_newest
    SortBy.SIZE -> R.string.sort_size
    SortBy.NAME -> R.string.sort_name
})

internal fun FilterDimension.label(ctx: Context): String = ctx.getString(when (this) {
    FilterDimension.ORG -> R.string.filter_org
    FilterDimension.TYPE -> R.string.filter_type
    FilterDimension.SOURCE -> R.string.filter_source
    FilterDimension.SIZE -> R.string.filter_size
    FilterDimension.QUANT -> R.string.filter_quant
})

internal fun ModelKind.label(ctx: Context): String = ctx.getString(when (this) {
    ModelKind.TEXT -> R.string.kind_text
    ModelKind.VISION -> R.string.kind_vision
    ModelKind.CODE -> R.string.kind_code
})

internal fun Source.label(ctx: Context): String = when (this) {
    // LM Studio is a name, the same in every language.
    Source.LM_STUDIO -> label
    Source.OFFICIAL -> ctx.getString(R.string.source_official)
    Source.VERIFIED -> ctx.getString(R.string.source_verified)
    Source.COMMUNITY -> ctx.getString(R.string.source_community)
}

internal fun Pick.Tier.label(ctx: Context): String = ctx.getString(when (this) {
    Pick.Tier.FAST -> R.string.tier_fast
    Pick.Tier.BALANCED -> R.string.tier_balanced
    Pick.Tier.BEST -> R.string.tier_best
})

/** How the app stopped, on the crash card (#775). The report itself keeps the English `label` for GitHub. */
internal fun CrashKind.label(ctx: Context): String = ctx.getString(when (this) {
    CrashKind.JAVA -> R.string.crash_kind_java
    CrashKind.NATIVE -> R.string.crash_kind_native
    CrashKind.ANR -> R.string.crash_kind_anr
})

/**
 * A style of Try it on the On-device AI page (#775). The slangs and dialects keep their names in their
 * own base language (Феня, Cockney, סלנג צבאי), as the keyboard's panel shows them.
 */
internal fun Style.label(ctx: Context): String = when (this) {
    Style.FIX -> ctx.getString(R.string.style_fix)
    Style.PUNCTUATION -> ctx.getString(R.string.style_punctuation)
    Style.PLAIN -> ctx.getString(R.string.style_plain)
    Style.FORMAL -> ctx.getString(R.string.style_formal)
    Style.CASUAL -> ctx.getString(R.string.style_casual)
    Style.MODERN -> ctx.getString(R.string.style_modern)
    Style.CLASSIC -> ctx.getString(R.string.style_classic)
    Style.LITERARY -> ctx.getString(R.string.style_literary)
    Style.SLANG -> ctx.getString(R.string.style_slang)
    Style.GEN_Z -> ctx.getString(R.string.style_gen_z)
    Style.YODA -> ctx.getString(R.string.style_yoda)
    Style.PIRATE -> ctx.getString(R.string.style_pirate)
    Style.SHAKESPEARE -> ctx.getString(R.string.style_shakespeare)
    else -> label
}

/** Where this build came from, on About (#775): the app's own words translated, the names as they are. */
internal fun InstallSource.Origin.label(ctx: Context): String = when (this) {
    InstallSource.Origin.Updater -> ctx.getString(R.string.install_updater)
    InstallSource.Origin.ApkFile -> ctx.getString(R.string.install_apk)
    is InstallSource.Origin.ApkFileFrom -> ctx.getString(R.string.install_apk_from, isolated(app))
    is InstallSource.Origin.Named -> name
}

/**
 * A wiki page's title and line on Help & feedback (#775). The wiki is in English: in another language
 * its line says so. A page this build does not know keeps the English of [GithubLinks.WIKI_PAGES].
 */
internal fun GithubLinks.WikiPage.texts(ctx: Context): Pair<String, String> {
    val (t, a) = when (page) {
        "Home" -> R.string.wiki_home_title to R.string.wiki_home_about
        "Install-and-enable" -> R.string.wiki_install_title to R.string.wiki_install_about
        "Typing-and-autocorrect" -> R.string.wiki_typing_title to R.string.wiki_typing_about
        "Keys-and-long-press" -> R.string.wiki_keys_title to R.string.wiki_keys_about
        "Themes-and-look" -> R.string.wiki_themes_title to R.string.wiki_themes_about
        "Settings" -> R.string.wiki_settings_title to R.string.wiki_settings_about
        "Privacy" -> R.string.wiki_privacy_title to R.string.wiki_privacy_about
        "FAQ" -> R.string.wiki_faq_title to R.string.wiki_faq_about
        else -> return title to about
    }
    return ctx.getString(t) to ctx.getString(a)
}

/** A language's name in the language Settings shows, inside a sentence (#775): "албанский" in Russian, "Albanian" in English. */
internal fun Context.languageInText(code: String): String = TranslateLogic.localName(code, resources.configuration.locales[0])

/** A language's name as a row or a choice starts with it (#775): "Албанский" in Russian. */
internal fun Context.languageLabel(code: String): String {
    val locale = resources.configuration.locales[0]
    return TranslateLogic.localName(code, locale).replaceFirstChar { it.titlecase(locale) }
}
