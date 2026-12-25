package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.ime.ClipKeep
import com.github.dm17ryk.smartaikeyboard.ime.ClipPastes
import com.github.dm17ryk.smartaikeyboard.ime.ClipTime
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.ime.StartLanguage
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.FontCategory
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeMode

// What a Settings page shows for each theme enum (#604). The enums keep their English `title`: it is a
// name in logs and tests, never stored. The saved value is the enum name, so these only change what is shown.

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

internal fun OneHandedMode.label(ctx: Context): String = when (this) {
    OneHandedMode.OFF -> ctx.getString(R.string.label_onehanded_off)
    OneHandedMode.LEFT -> ctx.getString(R.string.label_onehanded_left)
    OneHandedMode.RIGHT -> ctx.getString(R.string.label_onehanded_right)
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
