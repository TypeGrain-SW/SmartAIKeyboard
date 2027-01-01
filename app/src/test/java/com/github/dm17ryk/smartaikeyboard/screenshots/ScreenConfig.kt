package com.github.dm17ryk.smartaikeyboard.screenshots

import org.robolectric.RuntimeEnvironment
import java.util.Locale
import java.util.TimeZone

/**
 * A screen the images are drawn on (#261): its size in dp, orientation and density, as Robolectric
 * qualifiers. The keyboard spans the screen's width, like the real input method window.
 */
enum class Device(val id: String, private val widthDp: Int, private val heightDp: Int, private val density: String) {
    /** A typical phone (about 6.5 inch). */
    PHONE("phone", 411, 891, "xxhdpi"),
    PHONE_LAND("phone_land", 891, 411, "xxhdpi"),
    /** A small tablet (about 7 inch, sw600dp). */
    TABLET7("tablet7", 600, 960, "xhdpi"),
    TABLET7_LAND("tablet7_land", 960, 600, "xhdpi"),
    /** A tablet of 8.7 inches, 800x1340 px (#1124): sw600dp too, but longer and with wider dp. */
    TABLET8("tablet8", 601, 1007, "tvdpi"),
    TABLET8_LAND("tablet8_land", 1007, 601, "tvdpi"),
    /** A large tablet (about 10 inch, sw800dp). */
    TABLET10("tablet10", 800, 1280, "xhdpi"),
    TABLET10_LAND("tablet10_land", 1280, 800, "xhdpi"),
    /**
     * A short screen as wide as a phone. The keyboard's window spans the display, not the app's half of
     * a split screen, so this stands for a short display (#263), not for an app in a phone's split screen.
     */
    SPLIT("split", 411, 400, "xxhdpi");

    val landscape: Boolean get() = widthDp > heightDp

    /** A tablet, either way up: its smallest width is 600dp or more (values-sw600dp). */
    val tablet: Boolean get() = minOf(widthDp, heightDp) >= 600

    /** Qualifiers in Android's order: [locale] [ldrtl] width height orientation night density. */
    fun qualifiers(look: Look): String = listOfNotNull(
        look.locale,
        "ldrtl".takeIf { look.rtl },
        "w${widthDp}dp",
        "h${heightDp}dp",
        if (landscape) "land" else "port",
        if (look.dark) "night" else "notnight",
        density,
    ).joinToString("-")

    companion object {
        /** Every device: the full matrix for the main screens. The 8.7-inch tablet is only for the tablet's own keys (#1124). */
        val ALL = entries - setOf(TABLET8, TABLET8_LAND)

        /** Phone both ways and one tablet in landscape: the smaller set for the other screens. */
        val FEW = listOf(PHONE, PHONE_LAND, TABLET10_LAND)
    }
}

/** How the screen is set up besides its size: light or dark, a right-to-left language, a large font. */
enum class Look(val id: String, val dark: Boolean = false, val rtl: Boolean = false, val fontScale: Float = 1f) {
    LIGHT("light"),
    DARK("dark", dark = true),
    /** Hebrew, right to left. */
    RTL("rtl_he", rtl = true),
    /** Hebrew, right to left, dark. */
    RTL_DARK("rtl_he_dark", dark = true, rtl = true),
    /** The largest common accessibility font size. */
    LARGE_FONT("font130", fontScale = 1.3f),
    /** The largest font size Android offers (200% since Android 14): the keys' labels stop growing (#266). */
    LARGEST_FONT("font200", fontScale = 2f),
    /** Hebrew with a large font and with the largest: its letters and the corner hints (#266). */
    RTL_LARGE_FONT("rtl_he_font130", rtl = true, fontScale = 1.3f),
    RTL_LARGEST_FONT("rtl_he_font200", rtl = true, fontScale = 2f);

    /** The phone's language for the qualifiers; null keeps Robolectric's default (en-rUS). */
    val locale: String? get() = if (rtl) "iw-rIL" else null

    companion object {
        /** The looks every main screen is drawn in; the other font sizes are for the keys' labels only (#266). */
        val ALL = listOf(LIGHT, DARK, RTL, LARGE_FONT)
        val LIGHT_DARK = listOf(LIGHT, DARK)
    }
}

/** Puts the test's device and look in place; call before any view is built. */
fun applyScreen(device: Device, look: Look) {
    RuntimeEnvironment.setQualifiers(device.qualifiers(look))
    RuntimeEnvironment.setFontScale(look.fontScale)
    // Dates and times shown on a page (the crash card) must not depend on the machine running the test.
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    Locale.setDefault(if (look.rtl) Locale.forLanguageTag("he-IL") else Locale.US)
}
