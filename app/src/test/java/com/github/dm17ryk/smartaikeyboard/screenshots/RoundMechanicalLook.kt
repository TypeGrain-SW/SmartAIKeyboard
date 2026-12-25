package com.github.dm17ryk.smartaikeyboard.screenshots

import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle

/**
 * A real user's look (#825), as the app loads it from settings ([KeyboardStyle.fromMap]): space mission, round keys
 * with a rounded outline, mechanical, depth 60, bold MONO BLOCK letters with glow, gap 2, the number row and hints on.
 * `round_mechanical_look.xml` holds only the look's own settings without Large keys, the measure for the large one;
 * `round_mechanical_look_large.xml` holds them as the app writes them once Large keys are turned on, and [style] with
 * `large` builds that from the first through [KeyboardStyle.withLargeKeys], as Settings does. No entrance animation
 * and no reflections: neither changes a letter's size or place.
 */
internal object RoundMechanicalLook {
    fun settings(large: Boolean): Map<String, String?> {
        val name = if (large) "round_mechanical_look_large.xml" else "round_mechanical_look.xml"
        val xml = RoundMechanicalLook::class.java.classLoader!!.getResource(name)!!.readText()
        return Regex("""<string name="([^"]+)">([^<]*)</string>""").findAll(xml)
            .associate { it.groupValues[1] to it.groupValues[2] }
    }

    fun style(large: Boolean, hints: Boolean = true): KeyboardStyle {
        val normal = still(KeyboardStyle.fromMap(settings(large = false)), hints)
        return if (large) normal.withLargeKeys() else normal
    }

    fun still(style: KeyboardStyle, hints: Boolean = true): KeyboardStyle =
        style.copy(entrance = false, showHints = hints, lighting = style.lighting.copy(reflections = false))
}
