package com.github.dm17ryk.smartaikeyboard.sound

import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins

/**
 * The user's sound setting (#529): "Follow the skin" ([FOLLOW_SKIN], the default), where each skin brings
 * its own pack, or one pack by its id for every skin. Stored as that string (see SoundPrefs).
 */
object SoundChoice {
    const val FOLLOW_SKIN = "follow_skin"
    const val DEFAULT = FOLLOW_SKIN

    /**
     * The pack each skin brings with Follow the skin, by [com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin.id].
     * Until the skins' own packs of #529 are made, each has the closest built-in one.
     */
    val SKIN_PACKS: Map<String, SoundProfile> = mapOf(
        // Mechanical keycaps (#480): a smooth switch, a loud clicky one, a heavy deep board.
        "space_mission" to SoundProfile.LINEAR,
        "hazard_lab" to SoundProfile.CLICKY,
        "industrial" to SoundProfile.THOCK,
        // Typewriters (#112): type bars, the bell and the carriage on Enter.
        "tw_mint_chrome" to SoundProfile.TYPEWRITER,
        "tw_vintage" to SoundProfile.TYPEWRITER,
        "tw_black_chrome" to SoundProfile.TYPEWRITER,
        // Bubbles (#122); the sculpted rows are keycaps with a bump.
        "bubble_pastel" to SoundProfile.BUBBLE,
        "bubble_soap" to SoundProfile.BUBBLE,
        "bubble_sculpted" to SoundProfile.TACTILE,
        // Sweet pink (#124): bubble pops.
        "sweet_candy" to SoundProfile.BUBBLE,
        "sweet_mix" to SoundProfile.BUBBLE,
        "sweet_glow" to SoundProfile.BUBBLE,
        // Sci-fi (#478): a gliding tone is the nearest to a chirp, the laser blips; an old terminal clicks.
        "holo_hud" to SoundProfile.BUBBLE,
        "laser" to SoundProfile.PIXEL,
        "phosphor" to SoundProfile.CLICKY,
        // See-through caps over the switches (#479); jelly is soft.
        "smoked_amber" to SoundProfile.TACTILE,
        "pink_crystal" to SoundProfile.LINEAR,
        "teal_jelly" to SoundProfile.BUBBLE,
        // Hexagons (#482): warm honeycomb, a paper blueprint.
        "honey_light" to SoundProfile.WOOD,
        "honey_dark" to SoundProfile.WOOD,
        "blueprint" to SoundProfile.SOFT_TAP,
        // Alien (#483): a crystal knock, deep glyphs, a soft membrane.
        "alien_crystal" to SoundProfile.WOOD,
        "alien_glyphs" to SoundProfile.THOCK,
        "alien_membrane" to SoundProfile.BUBBLE,
        // Fantasy (#484): paper and quill; a knock is the nearest to stone.
        "calligraphy" to SoundProfile.SOFT_TAP,
        "parchment" to SoundProfile.SOFT_TAP,
        "carved_stone" to SoundProfile.STONE,
        // New Year (#535): glass ornaments ring, warm gold or bright silver; snow muffles the snowy keys.
        "newyear_red_gold" to SoundProfile.GOLD,
        "newyear_silver_blue" to SoundProfile.STEEL,
        "newyear_night" to SoundProfile.GOLD,
        "newyear_red_gold_snow" to SoundProfile.SOFT_TAP,
        "newyear_silver_blue_snow" to SoundProfile.SOFT_TAP,
        "newyear_night_snow" to SoundProfile.SOFT_TAP,
        // Beauty (#613): a soft pressed powder, water, smooth pearls clicking, a warm glass-and-gold chime.
        "eyeshadow_palette" to SoundProfile.SOFT_TAP,
        "aqua_gel" to SoundProfile.BUBBLE,
        "pearl_caramel" to SoundProfile.STONE,
        "perfume_glass" to SoundProfile.GOLD,
        // New Year (#535): glass ornaments ring, warm gold or bright silver; snow muffles the snowy keys.
        "newyear_red_gold" to SoundProfile.GOLD,
        "newyear_silver_blue" to SoundProfile.STEEL,
        "newyear_night" to SoundProfile.GOLD,
        "newyear_red_gold_snow" to SoundProfile.SOFT_TAP,
        "newyear_silver_blue_snow" to SoundProfile.SOFT_TAP,
        "newyear_night_snow" to SoundProfile.SOFT_TAP,
        // The cute animal keys (#528, PR #553; ids as that PR names them): the owner's decision is that
        // Piggy grunts with his recorded piggy pack, and the paw prints and backsides toot.
        "piggy" to SoundProfile.PIGGY,
        "cute_paws" to SoundProfile.REAL_TOOTS,
        // Atelier (#612): soft leather, gilt, ivory tiles, pearls, a steel watch case.
        "quilted_red" to SoundProfile.SOFT_TAP,
        "navy_baroque" to SoundProfile.GOLD,
        "ivory_emerald" to SoundProfile.MAHJONG,
        "pearl_rose" to SoundProfile.STONE,
        "watch_dial" to SoundProfile.STEEL,
        // Gems (#611): a crystal knock in each metal, a clear diamond.
        "crystal_rose" to SoundProfile.STONE,
        "crystal_gold" to SoundProfile.GOLD,
        "crystal_silver" to SoundProfile.STEEL,
        "diamond_platinum" to SoundProfile.LINEAR,
        "glow_red" to SoundProfile.CLICKY,
        "glow_yellow" to SoundProfile.TACTILE,
        "glow_orange" to SoundProfile.THOCK,
        "pop_art" to SoundProfile.PIXEL,
        "velvet" to SoundProfile.SOFT_TAP,
        "satin" to SoundProfile.CARDS,
        "ice" to SoundProfile.STEEL,
        // Cockpits (#607): panel switches, a gilt cabin, burl and teak, a steel station.
        "gunmetal_cockpit" to SoundProfile.CLICKY,
        "navy_gold" to SoundProfile.GOLD,
        "burl_wood" to SoundProfile.WOOD,
        "yacht_teak" to SoundProfile.WOOD,
        "space_station" to SoundProfile.STEEL,
        // Field kit (#609): rubbery keys in a moss-grown case, a carrier's webbing, wet keys at night, a dusty case.
        "field_moss" to SoundProfile.THOCK,
        "plate_carrier" to SoundProfile.TACTILE,
        "night_rain" to SoundProfile.LINEAR,
        "desert_case" to SoundProfile.STONE,
        "carbon_wheel" to SoundProfile.LINEAR,
        "blue_carbon" to SoundProfile.STEEL,
        "red_supercar" to SoundProfile.CLICKY,
        "grand_tourer" to SoundProfile.THOCK,
        // Stone and metal (#516): brick and stone knock; forged steel rings bright, the warm metals ring gold.
        "red_brick" to SoundProfile.STONE,
        "jerusalem_stone" to SoundProfile.STONE,
        "megalith" to SoundProfile.STONE,
        "forged_steel" to SoundProfile.STEEL,
        "forged_copper" to SoundProfile.GOLD,
        "verdigris" to SoundProfile.GOLD,
        "bronze" to SoundProfile.GOLD,
        "brass" to SoundProfile.GOLD,
        // Steampunk typewriters (#522): type bars on a steam typewriter.
        "steam_walnut" to SoundProfile.STEAM_TYPEWRITER,
        "steam_black_gold" to SoundProfile.STEAM_TYPEWRITER,
        "steam_rose_copper" to SoundProfile.STEAM_TYPEWRITER,
    )

    /** The skins of [SKIN_PACKS] that are still to come (#528): listed so they bring their pack the day they ship. */
    val COMING_SKINS = setOf("piggy", "cute_paws")

    /**
     * A stored choice as this version plays it: an unknown pack (from a newer version) follows the skin. One
     * of the user's own packs (#542) is kept; SoundPrefs checks it is still on the phone.
     */
    fun parse(stored: String?): String = when {
        stored == FOLLOW_SKIN -> FOLLOW_SKIN
        BuiltInPacks.byId(stored) != null || UserPacks.isId(stored) -> stored!!
        else -> DEFAULT
    }

    /**
     * The pack [skinId] brings; None for no skin (the keys stay quiet, as before #529) or an unknown one. An
     * adult pack is never a skin's: only the user picks it.
     */
    fun forSkin(skinId: String?): SoundProfile =
        skinId?.let { SKIN_PACKS[it] }?.takeUnless { it.adult } ?: SoundProfile.NONE

    /**
     * What plays for [choice] while the skin [skinId] is worn ([skinId] null: no skin). For one of the user's
     * own packs (#542), which is not a profile, the player plays that pack instead (see [mine]).
     */
    fun resolve(choice: String, skinId: String?): SoundProfile =
        if (choice == FOLLOW_SKIN) forSkin(skinId) else BuiltInPacks.byId(choice) ?: forSkin(skinId)

    /** The user's own pack [choice] names (#542), or null for Follow the skin or a built-in pack. */
    fun mine(choice: String?): String? = choice?.takeIf(UserPacks::isId)

    /**
     * The skin worn by a keyboard style stored with [skinId] and [themeId]: the skin, while its theme is still
     * on (a theme picked after it means the skin is no longer worn, as in KeyboardStyle.wears); else null.
     */
    fun wornSkin(skinId: String?, themeId: String?): String? =
        Skins.byId(skinId)?.takeIf { it.theme.id == themeId }?.id
}
