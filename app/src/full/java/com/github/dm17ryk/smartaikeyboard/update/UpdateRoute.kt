package com.github.dm17ryk.smartaikeyboard.update

import com.github.dm17ryk.smartaikeyboard.about.InstallSource
import com.github.dm17ryk.smartaikeyboard.about.Installers

/**
 * Who brings this install its new versions (#457). Pure, so it is tested on the JVM.
 *
 * Obtainium installs from the same GitHub releases as the release updater (#335) and checks for new
 * ones itself. When it installed the keyboard, the updater stays out: no daily check, no notification,
 * no Download and install. About says once that updates come through Obtainium. Opening the release
 * page instead would only repeat what Obtainium already shows, and a second installer would take the
 * app over from it.
 */
enum class UpdateRoute {
    /** The release updater (#335): it checks, announces and installs. */
    SELF,

    /** Obtainium installed it and keeps it up to date: About only says so. */
    OBTAINIUM,

    /** A build without the release updater: development builds, a release built without it, the bridge. */
    NONE;

    companion object {
        /** [updater]: this build has the release updater ([ReleaseUpdates.enabled]); [installers] as Android recorded them. */
        fun of(updater: Boolean, installers: Installers?): UpdateRoute = when {
            !updater -> NONE
            installers != null && InstallSource.byObtainium(installers.installing, installers.initiating) -> OBTAINIUM
            else -> SELF
        }
    }
}
