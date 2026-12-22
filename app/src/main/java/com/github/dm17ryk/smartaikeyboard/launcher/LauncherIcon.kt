package com.github.dm17ryk.smartaikeyboard.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.github.dm17ryk.smartaikeyboard.ui.theme.DynamicTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs

/**
 * One launcher icon per Enter key color (#183): the same drawing in Sky, Mint, Ember, Cobalt, Sage or
 * Brick. [face] is the color of the Enter key in that icon; [alias] is the `activity-alias` of the
 * manifest that shows it, all pointing at SettingsActivity.
 */
enum class IconVariant(val face: Int, val alias: String) {
    SKY(0x23CAFC, "Sky"),
    MINT(0xAAF0C4, "Mint"),
    EMBER(0xDA4E16, "Ember"),
    COBALT(0x2B5CE4, "Cobalt"),
    SAGE(0x408052, "Sage"),
    BRICK(0xC2493D, "Brick");

    /** The class name of this variant's alias in the manifest. */
    val className: String get() = "${LauncherIcon.PACKAGE}.launcher.$alias"
}

/**
 * "Icon follows the Enter color" (#183, [KeyboardStyle.iconFollowsEnter], off by default).
 *
 * The launcher icon is chosen by which alias is enabled. Exactly one is enabled at any time: [apply]
 * enables the wanted one first and disables the others after, so the app is never without an icon. The
 * default, [IconVariant.SKY], is also the only one enabled in the manifest, and what the setting off
 * restores. With a Material You theme nothing switches: the icon stays as it is (every variant has
 * the monochrome layer, so a phone's themed icons keep working).
 *
 * Some launchers hide the icon for a moment or move it when an alias changes, which is why the
 * setting says so and why a switch is made only when the wanted variant really changes.
 */
object LauncherIcon {
    /** The namespace of the manifest's class names (not the application id, which differs per build). */
    const val PACKAGE = "com.github.dm17ryk.smartaikeyboard"

    val DEFAULT = IconVariant.SKY

    /** The variant whose Enter key is nearest to [enterColor] (ARGB or RGB; the alpha is ignored). */
    fun nearest(enterColor: Int): IconVariant = IconVariant.entries.minBy { distance(it.face, enterColor) }

    /**
     * The variant [style] asks for: [DEFAULT] when the setting is off, the one nearest the theme's Enter
     * key when on, and null for Material You, which leaves the icon as it is.
     */
    fun wanted(style: KeyboardStyle, systemNight: Boolean = false): IconVariant? = when {
        !style.iconFollowsEnter -> DEFAULT
        style.theme.id == DynamicTheme.ID -> null
        // The Enter key as the keyboard shows it: the side of the theme the mode picks (#311).
        else -> nearest(style.shown(systemNight).theme.accent.top)
    }

    /**
     * Makes the icon match [style] as the keyboard shows it with the phone's dark mode [systemNight] (the
     * phone's own by default); true when the wanted alias is enabled afterwards. Never throws.
     */
    fun sync(context: Context, style: KeyboardStyle, systemNight: Boolean = StylePrefs.systemNight(context)): Boolean {
        val target = wanted(style, systemNight) ?: current(context) ?: DEFAULT
        return apply(context, target)
    }

    /**
     * The phone's dark mode changed to [systemNight] while the app runs: a theme whose mode follows the
     * phone shows its other side, so the icon follows its Enter key there too (#183 review).
     */
    fun onSystemNight(context: Context, systemNight: Boolean): Boolean =
        sync(context, StylePrefs.load(context), systemNight)

    /** The variant that is enabled now, or null when none or more than one is (a state [apply] repairs). */
    fun current(context: Context): IconVariant? =
        IconVariant.entries.singleOrNull { isEnabled(context.packageManager, context, it) }

    /** Enables [variant]'s alias and disables the others. Does nothing when that is already so. */
    fun apply(context: Context, variant: IconVariant): Boolean {
        val pm = context.packageManager
        return try {
            val enabled = IconVariant.entries.filter { isEnabled(pm, context, it) }
            if (enabled != listOf(variant)) {
                set(pm, context, variant, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
                IconVariant.entries.filter { it != variant }
                    .forEach { set(pm, context, it, PackageManager.COMPONENT_ENABLED_STATE_DISABLED) }
            }
            true
        } catch (e: RuntimeException) {
            // A phone that refuses (a restricted profile, a launcher bug): the icon stays as it is.
            false
        }
    }

    private fun isEnabled(pm: PackageManager, context: Context, variant: IconVariant): Boolean =
        when (pm.getComponentEnabledSetting(ComponentName(context.packageName, variant.className))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
            // Not set yet: the manifest decides, and only the default alias is enabled there.
            else -> variant == DEFAULT
        }

    private fun set(pm: PackageManager, context: Context, variant: IconVariant, state: Int) {
        pm.setComponentEnabledSetting(ComponentName(context.packageName, variant.className), state, PackageManager.DONT_KILL_APP)
    }

    /** Squared distance between two colors, weighted by the red level ("redmean"), close to how they look. */
    private fun distance(a: Int, b: Int): Int {
        val ra = (a shr 16) and 0xFF
        val rb = (b shr 16) and 0xFF
        val dr = ra - rb
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        val meanRed = (ra + rb) / 2
        return (((512 + meanRed) * dr * dr) shr 8) + 4 * dg * dg + (((767 - meanRed) * db * db) shr 8)
    }
}
