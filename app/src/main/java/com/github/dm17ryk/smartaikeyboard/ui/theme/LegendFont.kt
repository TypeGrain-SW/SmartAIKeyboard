package com.github.dm17ryk.smartaikeyboard.ui.theme

import kotlin.math.abs

/**
 * Writing systems a legend font is checked against (#162). Typegrain is a keyboard for every
 * language; English, Russian and Hebrew are the first, so Latin, Cyrillic and Hebrew must never
 * show a missing-letter box, nor Arabic, which no legend font has: the system draws it (#1291). Greek is listed because several fonts carry it.
 */
enum class Script {
    LATIN, CYRILLIC, GREEK, HEBREW, ARABIC;

    companion object {
        /** The script of a letter, or null for digits, punctuation and symbols (every font's fallback draws those). */
        fun of(codePoint: Int): Script? = when (Character.UnicodeScript.of(codePoint)) {
            Character.UnicodeScript.LATIN -> LATIN
            Character.UnicodeScript.CYRILLIC -> CYRILLIC
            Character.UnicodeScript.GREEK -> GREEK
            Character.UnicodeScript.HEBREW -> HEBREW
            Character.UnicodeScript.ARABIC -> ARABIC
            else -> null
        }

        /** The scripts the keyboard must draw in every font. */
        val REQUIRED = setOf(LATIN, CYRILLIC, HEBREW, ARABIC)
    }
}

/** The thickness of the key legends; a font that lacks one draws the nearest it has (see [LegendFont.nearest]). */
enum class LegendWeight(val title: String, val value: Int) {
    REGULAR("Regular", 400),
    MEDIUM("Medium", 500),
    BOLD("Bold", 700);

    companion object {
        fun byName(name: String?): LegendWeight? = entries.firstOrNull { it.name == name }
    }
}

/** What kind of font it is, shown under its name in the gallery. */
enum class FontCategory(val title: String) {
    SANS("Clean sans"),
    ROUNDED("Rounded"),
    GEOMETRIC("Geometric"),
    CONDENSED("Condensed"),
    SERIF("Serif"),
    SLAB("Slab serif"),
    MONO("Monospace"),
    TYPEWRITER("Typewriter"),
    HANDWRITING("Handwriting"),
    PIXEL("Pixel"),
    DISPLAY("Bold display"),
}

enum class FontLicense(val title: String) {
    APACHE_2("Apache License 2.0"),
    OFL("SIL Open Font License 1.1"),
}

/**
 * The Android system family that draws the letters a font does not have. Its fallback chain is the
 * system's: Roboto, Noto Serif or Droid Sans Mono for Latin, Cyrillic and Greek, and Noto Sans Hebrew
 * for Hebrew and Noto Naskh Arabic for Arabic, on every Android version the app runs on (7.0 and newer).
 */
enum class FallbackFamily(val family: String, val scripts: Set<Script>) {
    SANS("sans-serif", SYSTEM_SCRIPTS),
    SERIF("serif", SYSTEM_SCRIPTS),
    MONO("monospace", SYSTEM_SCRIPTS);

    /** Whether this family's fallback chain draws letters of [script]. */
    fun covers(script: Script): Boolean = script in scripts
}

/**
 * The scripts the system fallback chains draw, letter by letter: the same for the sans, serif and
 * monospace families, since Android falls back to one shared set of script fonts from each of them.
 */
private val SYSTEM_SCRIPTS = setOf(Script.LATIN, Script.CYRILLIC, Script.GREEK, Script.HEBREW, Script.ARABIC)

private val LAT = setOf(Script.LATIN)
private val LAT_CYR = setOf(Script.LATIN, Script.CYRILLIC)
private val LAT_HEB = setOf(Script.LATIN, Script.HEBREW)
private val LAT_CYR_HEB = setOf(Script.LATIN, Script.CYRILLIC, Script.HEBREW)
private val LAT_CYR_GRE = setOf(Script.LATIN, Script.CYRILLIC, Script.GREEK)
private val ALL4 = setOf(Script.LATIN, Script.CYRILLIC, Script.GREEK, Script.HEBREW)
private val RMB = listOf(LegendWeight.REGULAR, LegendWeight.MEDIUM, LegendWeight.BOLD)
private val RB = listOf(LegendWeight.REGULAR, LegendWeight.BOLD)
private val R = listOf(LegendWeight.REGULAR)

/**
 * Font of the key legends (#162). [systemFamily] fonts come with Android; the others are open-licensed
 * Google Fonts families, downloaded on demand through the Google Fonts provider and kept on the phone
 * (see LegendTypefaces), so the APK does not grow. [face] is the font's real name, for the notices and
 * the download request. [scripts] are the scripts the font draws itself; any other letter is drawn by
 * [fallback], so a key never shows a box. [weights] are the weights the font offers. Stored by name:
 * never rename an entry.
 */
enum class LegendFont(
    val title: String,
    val face: String,
    val systemFamily: String?,
    val category: FontCategory,
    val license: FontLicense,
    val scripts: Set<Script>,
    val weights: List<LegendWeight>,
    val fallback: FallbackFamily,
    /** The weight a theme's skin or an old saved style without a weight gets. */
    val defaultWeight: LegendWeight,
) {
    // Fonts that come with Android.
    SANS("Sans", "Roboto", "sans-serif", FontCategory.SANS, FontLicense.APACHE_2, LAT_CYR_GRE, RMB, FallbackFamily.SANS, LegendWeight.MEDIUM),
    SERIF("Serif", "Noto Serif", "serif", FontCategory.SERIF, FontLicense.OFL, LAT_CYR_GRE, RB, FallbackFamily.SERIF, LegendWeight.BOLD),
    // Cutive Mono has one weight; bold is drawn thicker by Android, as the vintage themes always had it.
    TYPEWRITER("Typewriter", "Cutive Mono", "serif-monospace", FontCategory.TYPEWRITER, FontLicense.OFL, LAT, RB, FallbackFamily.MONO, LegendWeight.BOLD),
    CONDENSED("Condensed", "Roboto Condensed", "sans-serif-condensed", FontCategory.CONDENSED, FontLicense.APACHE_2, LAT_CYR_GRE, RB, FallbackFamily.SANS, LegendWeight.REGULAR),
    MONO("Mono", "Droid Sans Mono", "monospace", FontCategory.MONO, FontLicense.APACHE_2, LAT_CYR_GRE, RB, FallbackFamily.MONO, LegendWeight.REGULAR),

    // Downloaded on demand.
    RUBIK("Rubik", "Rubik", null, FontCategory.ROUNDED, FontLicense.OFL, LAT_CYR_HEB, RMB, FallbackFamily.SANS, LegendWeight.MEDIUM),
    NUNITO("Nunito", "Nunito", null, FontCategory.ROUNDED, FontLicense.OFL, LAT_CYR, RMB, FallbackFamily.SANS, LegendWeight.BOLD),
    VARELA_ROUND("Varela Round", "Varela Round", null, FontCategory.ROUNDED, FontLicense.OFL, LAT_HEB, R, FallbackFamily.SANS, LegendWeight.REGULAR),
    COMFORTAA("Comfortaa", "Comfortaa", null, FontCategory.GEOMETRIC, FontLicense.OFL, LAT_CYR_GRE, RMB, FallbackFamily.SANS, LegendWeight.BOLD),
    MONTSERRAT("Montserrat", "Montserrat", null, FontCategory.GEOMETRIC, FontLicense.OFL, LAT_CYR, RMB, FallbackFamily.SANS, LegendWeight.MEDIUM),
    ARIMO("Arimo", "Arimo", null, FontCategory.SANS, FontLicense.OFL, ALL4, RMB, FallbackFamily.SANS, LegendWeight.MEDIUM),
    HEEBO("Heebo", "Heebo", null, FontCategory.SANS, FontLicense.OFL, LAT_HEB, RMB, FallbackFamily.SANS, LegendWeight.MEDIUM),
    OSWALD("Oswald", "Oswald", null, FontCategory.CONDENSED, FontLicense.OFL, LAT_CYR, RMB, FallbackFamily.SANS, LegendWeight.REGULAR),
    PT_SERIF("PT Serif", "PT Serif", null, FontCategory.SERIF, FontLicense.OFL, LAT_CYR, RB, FallbackFamily.SERIF, LegendWeight.REGULAR),
    TINOS("Tinos", "Tinos", null, FontCategory.SERIF, FontLicense.OFL, ALL4, RB, FallbackFamily.SERIF, LegendWeight.BOLD),
    FRANK_RUHL("Frank Ruhl Libre", "Frank Ruhl Libre", null, FontCategory.SERIF, FontLicense.OFL, LAT_HEB, RMB, FallbackFamily.SERIF, LegendWeight.MEDIUM),
    ROBOTO_SLAB("Roboto Slab", "Roboto Slab", null, FontCategory.SLAB, FontLicense.APACHE_2, LAT_CYR_GRE, RMB, FallbackFamily.SERIF, LegendWeight.MEDIUM),
    COUSINE("Cousine", "Cousine", null, FontCategory.MONO, FontLicense.OFL, ALL4, RB, FallbackFamily.MONO, LegendWeight.REGULAR),
    JETBRAINS_MONO("JetBrains Mono", "JetBrains Mono", null, FontCategory.MONO, FontLicense.OFL, LAT_CYR_GRE, RMB, FallbackFamily.MONO, LegendWeight.MEDIUM),
    SPECIAL_ELITE("Special Elite", "Special Elite", null, FontCategory.TYPEWRITER, FontLicense.APACHE_2, LAT, R, FallbackFamily.MONO, LegendWeight.REGULAR),
    CAVEAT("Caveat", "Caveat", null, FontCategory.HANDWRITING, FontLicense.OFL, LAT_CYR, RMB, FallbackFamily.SANS, LegendWeight.MEDIUM),
    AMATIC_SC("Amatic SC", "Amatic SC", null, FontCategory.HANDWRITING, FontLicense.OFL, LAT_CYR_HEB, RB, FallbackFamily.SANS, LegendWeight.BOLD),
    PRESS_START("Press Start 2P", "Press Start 2P", null, FontCategory.PIXEL, FontLicense.OFL, LAT_CYR_GRE, R, FallbackFamily.MONO, LegendWeight.REGULAR),
    RUSSO_ONE("Russo One", "Russo One", null, FontCategory.DISPLAY, FontLicense.OFL, LAT_CYR, R, FallbackFamily.SANS, LegendWeight.REGULAR),
    SECULAR_ONE("Secular One", "Secular One", null, FontCategory.DISPLAY, FontLicense.OFL, LAT_HEB, R, FallbackFamily.SANS, LegendWeight.REGULAR),
    // An old-style book serif and a calligraphic script, for the fantasy skins (#484).
    EB_GARAMOND("EB Garamond", "EB Garamond", null, FontCategory.SERIF, FontLicense.OFL, LAT_CYR_GRE, RMB, FallbackFamily.SERIF, LegendWeight.MEDIUM),
    MARCK_SCRIPT("Marck Script", "Marck Script", null, FontCategory.HANDWRITING, FontLicense.OFL, LAT_CYR, R, FallbackFamily.SERIF, LegendWeight.REGULAR);

    /** A font that comes from Google Fonts on demand, not with Android. */
    val downloadable: Boolean get() = systemFamily == null

    /**
     * The weight that draws a [wanted] weight: itself when the font has it, else the closest one,
     * the lighter of two equally close.
     */
    fun nearest(wanted: LegendWeight): LegendWeight =
        weights.minWith(compareBy<LegendWeight> { abs(it.value - wanted.value) }.thenBy { it.value })

    /** Whether the font draws [script] itself, without the fallback. */
    fun drawsItself(script: Script): Boolean = script in scripts

    /** Whether letters of [script] show in this font or, letter by letter, in its [fallback]: never as a box. */
    fun covers(script: Script): Boolean = drawsItself(script) || fallback.covers(script)

    /**
     * The font of the keys that type neither a letter nor a digit, when this font's own symbols cannot be read
     * on a key (#593): Marck Script draws them as hairlines and its © and ® as swirls, so its symbols take the
     * serif it falls back to. Null for every other font, which draws its own.
     */
    val symbolFont: LegendFont? get() = if (this == MARCK_SCRIPT) SERIF else null

    companion object {
        fun byName(name: String?): LegendFont = entries.firstOrNull { it.name == name } ?: SANS

        /**
         * The legend fonts by license ("SIL Open Font License 1.1: Rubik, Heebo."), names only, for the
         * Open source page, which words the rest (#775).
         */
        fun noticeText(): String {
            val byLicense = entries.groupBy { it.license }
            return FontLicense.entries.mapNotNull { license ->
                byLicense[license]?.joinToString(", ") { it.face }?.let { "${license.title}: $it." }
            }.joinToString(" ")
        }
    }
}
