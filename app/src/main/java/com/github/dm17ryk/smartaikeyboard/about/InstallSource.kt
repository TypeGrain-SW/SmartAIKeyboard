package com.github.dm17ryk.smartaikeyboard.about

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.VisibleForTesting

/** The package that installed this app and, on Android 11+, the one that started the install (#223). */
data class Installers(val installing: String?, val initiating: String?)

/**
 * Where this build was installed from (#223), for About and the release updater (#457): the package
 * that installed it, and on Android 11+ the one that started the install. [label] and [byObtainium]
 * are pure, so they can be tested; [read] asks the system.
 */
object InstallSource {
    const val PLAY_STORE = "com.android.vending"
    /** adb (`adb install`, Android Studio) installs as the shell. */
    val SHELL = setOf("com.android.shell", "shell")
    /** The system installers that open an APK file (from a file manager, browser or chat). */
    val PACKAGE_INSTALLERS = setOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller",
    )

    /**
     * Obtainium (#457), which installs and updates apps from their GitHub releases: its own build, its
     * F-Droid build and its debug build. The same three ids Obtainium itself counts as its variants
     * (isObtainiumVariant in its lib/utils/string_utils.dart; the suffixes come from its
     * android/app/build.gradle.kts).
     */
    val OBTAINIUM = setOf("dev.imranr.obtainium", "dev.imranr.obtainium.fdroid", "dev.imranr.obtainium.debug")

    /**
     * Obtainium installed this build: as the installer (its own session install), or as the app that
     * handed the APK to the system installer.
     */
    fun byObtainium(installing: String?, initiating: String?): Boolean = installing in OBTAINIUM || initiating in OBTAINIUM

    /**
     * A short label: "adb", "Play Store", "Typegrain updater" (the app installed the update itself:
     * Debug mode's dev builds, or a release build's update from the Releases, #335), "Obtainium",
     * "APK file", "APK file, opened from <app>", or the installer's package name.
     */
    fun label(installing: String?, initiating: String?, ownPackage: String): String {
        val by = installing ?: initiating
        return when {
            by == ownPackage || initiating == ownPackage -> "Typegrain updater"
            byObtainium(installing, initiating) -> "Obtainium"
            by == null || by in SHELL -> "adb"
            by == PLAY_STORE -> "Play Store"
            by in PACKAGE_INSTALLERS ->
                if (initiating == null || initiating == by || initiating in PACKAGE_INSTALLERS || initiating in SHELL) "APK file"
                else "APK file, opened from $initiating"
            else -> by
        }
    }

    /** In place of what Android recorded, for tests only (the screenshots show an install by Obtainium). */
    @VisibleForTesting
    @Volatile
    var forTests: Installers? = null

    /** Read once per process: a new installer means a new install or an update, which restarts the app. */
    @Volatile
    private var known: Installers? = null

    /** This app's installers as Android recorded them; null when Android does not tell. */
    fun read(context: Context): Installers? = forTests ?: known ?: query(context)?.also { known = it }

    /** What Android recorded, asked each time (no cache, so tests reach both Android paths). */
    @VisibleForTesting
    @Suppress("DEPRECATION")
    internal fun query(context: Context): Installers? = try {
        val pm = context.packageManager
        val pkg = context.packageName
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pm.getInstallSourceInfo(pkg).let { Installers(it.installingPackageName, it.initiatingPackageName) }
        } else {
            Installers(pm.getInstallerPackageName(pkg), null)
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        // getInstallerPackageName throws it for a package it does not know.
        null
    }
}
