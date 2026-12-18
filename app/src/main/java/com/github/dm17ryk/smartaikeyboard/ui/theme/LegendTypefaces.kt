package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * The typeface of a [LegendFont] in a [LegendWeight] (#162). A system font is made from its family;
 * a downloaded one is read from the file kept on the phone (see [file]), so the keyboard needs no
 * network and keeps the font offline. A font not downloaded yet, or a file that cannot be read,
 * shows in its [LegendFont.fallback] family instead. Letters the font lacks (Cyrillic or Hebrew in a
 * Latin-only font) are drawn letter by letter by the system fallback chain, so no key shows a box.
 */
object LegendTypefaces {
    private const val DIR = "fonts"
    private const val PREVIEW_DIR = "font-previews"
    /**
     * Made typefaces. No lock is held while a file is read: the gallery reads fonts on a worker thread,
     * and the keyboard and the gallery's cards must not wait on that read to look up a made one.
     */
    private val cache = ConcurrentHashMap<String, Typeface>()

    /**
     * Where a downloaded font's [weight] lives: in the no-backup folder, as it is a copy of a public
     * font that is downloaded again when needed, not the user's data.
     */
    fun file(context: Context, font: LegendFont, weight: LegendWeight): File =
        File(File(context.noBackupFilesDir, DIR), "${font.name.lowercase(Locale.ROOT)}-${weight.value}.ttf")

    /**
     * Where the font gallery keeps a preview of a font not on the phone (#324): the cache folder, apart
     * from [file], so the keyboard never draws with it and the font still downloads when picked.
     */
    fun previewFile(context: Context, font: LegendFont, weight: LegendWeight): File =
        File(File(context.cacheDir, PREVIEW_DIR), "${font.name.lowercase(Locale.ROOT)}-${weight.value}.ttf")

    /** Reads a preview kept at [previewFile]; null when it is missing or broken. Not kept in the cache. */
    fun preview(context: Context, font: LegendFont, weight: LegendWeight): Typeface? =
        fromFile(previewFile(context, font, weight), font, weight)

    /** Whether the drawn weight of [font] for [wanted] is on the phone (always for system fonts). */
    fun isOnPhone(context: Context, font: LegendFont, wanted: LegendWeight): Boolean =
        !font.downloadable || file(context, font, font.nearest(wanted)).exists()

    /** Forgets every typeface made: a test that put a font file on the phone takes it away again. */
    @VisibleForTesting
    internal fun forget() = cache.clear()

    /** The typeface if it was made already, so it can be drawn without reading a file. */
    fun cached(font: LegendFont, wanted: LegendWeight): Typeface? = cache["${font.name}-${font.nearest(wanted).name}"]

    /**
     * [font] in [wanted], slanted when [italic] (a skin's legends, #494): the font's own italic where it has
     * one, else the system slants it, the fallback letters (Cyrillic, Hebrew) too.
     */
    fun get(context: Context, font: LegendFont, wanted: LegendWeight, italic: Boolean): Typeface {
        val upright = get(context, font, wanted)
        if (!italic) return upright
        val weight = font.nearest(wanted)
        val key = "${font.name}-${weight.name}-italic"
        cache[key]?.let { return it }
        val slanted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Typeface.create(upright, weight.value, true)
        else Typeface.create(upright, if (weight == LegendWeight.BOLD) Typeface.BOLD_ITALIC else Typeface.ITALIC)
        // An upright fallback (the font is not downloaded yet) is not kept: the next call reads the file again.
        if (font.downloadable && cached(font, wanted) == null) return slanted
        return cache.putIfAbsent(key, slanted) ?: slanted
    }

    fun get(context: Context, font: LegendFont, wanted: LegendWeight): Typeface {
        val weight = font.nearest(wanted)
        val key = "${font.name}-${weight.name}"
        cache[key]?.let { return it }
        // Two threads may make the same typeface at once; the first one stored is the one kept.
        val family = font.systemFamily
        if (family != null) return system(family, weight).let { cache.putIfAbsent(key, it) ?: it }
        // Only a typeface read from its file is kept: until the file is there the fallback is used,
        // and the next call looks for the file again.
        val loaded = fromFile(file(context, font, weight), font, weight) ?: return system(font.fallback.family, weight)
        return cache.putIfAbsent(key, loaded) ?: loaded
    }

    /** A system [family] in [weight]; before Android 9 only bold or not (and Roboto's medium family). */
    private fun system(family: String, weight: LegendWeight): Typeface {
        val base = Typeface.create(family, Typeface.NORMAL)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) return Typeface.create(base, weight.value, false)
        return when {
            weight == LegendWeight.BOLD -> Typeface.create(family, Typeface.BOLD)
            weight == LegendWeight.MEDIUM && family == FallbackFamily.SANS.family -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> base
        }
    }

    /**
     * Reads a downloaded font. The weight is also set as the 'wght' axis, so a variable font file
     * draws the chosen weight; a fixed font ignores it.
     */
    private fun fromFile(file: File, font: LegendFont, weight: LegendWeight): Typeface? {
        if (!file.isFile) return null
        val axis = "'wght' ${weight.value}"
        return try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> TypefacesQ.withFallback(file, weight, axis, font.fallback.family)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ->
                    Typeface.Builder(file).setWeight(weight.value).setFontVariationSettings(axis).build()
                else -> Typeface.createFromFile(file)
            }
        } catch (e: Exception) {
            // A damaged download: draw the fallback and let the gallery download it again.
            DebugLog.event("font_read_failed", "font" to font.name, "error" to e.javaClass.simpleName)
            file.delete()
            null
        }
    }
}

/**
 * The Android 10+ way, with a fallback chain of its own: kept apart so that [LegendTypefaces] does not
 * refer to the android.graphics.fonts classes, which older Android versions do not have.
 */
@RequiresApi(Build.VERSION_CODES.Q)
private object TypefacesQ {
    fun withFallback(file: File, weight: LegendWeight, axis: String, fallbackFamily: String): Typeface {
        val face = Font.Builder(file).setWeight(weight.value).setFontVariationSettings(axis).build()
        return Typeface.CustomFallbackBuilder(FontFamily.Builder(face).build())
            .setSystemFallback(fallbackFamily)
            // Without a style the fallback letters (Hebrew under a Latin font) stay regular.
            .setStyle(FontStyle(weight.value, FontStyle.FONT_SLANT_UPRIGHT))
            .build()
    }
}
