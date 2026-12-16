package com.github.dm17ryk.smartaikeyboard.ui.theme

/**
 * The metal of the rim and wall of a rimmed keycap (see [KeyShape.rimmed]): a highlight, the body
 * color and the shadow side, as ARGB.
 */
enum class Metal(val light: Int, val mid: Int, val dark: Int) {
    CHROME(0xFFF5F7F9.toInt(), 0xFFB4BAC1.toInt(), 0xFF555B62.toInt()),
    GOLD(0xFFFFF0B5.toInt(), 0xFFCFA63A.toInt(), 0xFF6E5210.toInt()),
    ROSE_GOLD(0xFFFBE1D8.toInt(), 0xFFCF9580.toInt(), 0xFF74433A.toInt()),
    COPPER(0xFFF7CBA6.toInt(), 0xFFB5683A.toInt(), 0xFF582C13.toInt()),
    BRASS(0xFFF2E2A6.toInt(), 0xFFB0903C.toInt(), 0xFF5A4616.toInt()),
    /** Smoked chrome (#435): a cool grey highlight on a near-black body. */
    BLACK_CHROME(0xFFC4CAD2.toInt(), 0xFF3C4148.toInt(), 0xFF111317.toInt()),
    BRONZE(0xFFEBC48E.toInt(), 0xFF8E5C2C.toInt(), 0xFF3F2511.toInt()),
    /** Soft, slightly warm grey tin. */
    PEWTER(0xFFE4E3DC.toInt(), 0xFF9C9B93.toInt(), 0xFF4B4A45.toInt()),
}

/**
 * The key shape, legend font and case a theme is designed for. Choosing the theme in the gallery
 * picks them too (see [KeyboardStyle.withTheme]); each can still be changed on its own afterwards.
 * Not to be mixed up with a [com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin] (#494), which
 * sets a whole look, theme included, from the Skins gallery.
 */
data class ThemeSkin(val shape: KeyShape, val font: LegendFont, val case: KeyboardCase)
