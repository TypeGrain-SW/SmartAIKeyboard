package com.github.dm17ryk.smartaikeyboard

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.debug.DebugSync
import com.github.dm17ryk.smartaikeyboard.settings.PageContent
import com.github.dm17ryk.smartaikeyboard.settings.SettingsHost
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.UpdatesSection
import com.github.dm17ryk.smartaikeyboard.settings.debugPage
import com.github.dm17ryk.smartaikeyboard.settings.tokenGuidePage
import com.github.dm17ryk.smartaikeyboard.update.ReleaseUpdates

/**
 * What a build for testers and GitHub has on top of the shared code (#180): Debug mode with its page
 * and token guide, the dev self-update (#338) and the release updater (#335). The dev (debug) and
 * GitHub release (release) builds compile this file, from src/full; the Play build (play) compiles
 * src/play's stand-in, which has none of them. The shared code reaches them only through here.
 */
object Distribution {
    /** Debug mode is in this build (its page, its full log, its install id on crash reports). */
    const val DEBUG_MODE = true

    /** The keyboard hid: the dev builds' check (Debug mode or a token), and the release builds' daily check. */
    fun onKeyboardHidden(context: Context) {
        DebugSync.onKeyboardHidden(context)
        ReleaseUpdates.onKeyboardHidden(context) // release builds: at most once a day (#335)
    }

    /** The Debug page or its token guide ([page] is one of the two). */
    fun debugModePage(page: SettingsPage, host: SettingsHost): PageContent =
        if (page == SettingsPage.TOKEN_GUIDE) tokenGuidePage(host) else debugPage(host)

    /** About's Updates (#335), in a build that updates itself from the releases; null otherwise. */
    fun updatesSection(host: SettingsHost): PageContent? {
        if (!ReleaseUpdates.enabled) return null
        val section = UpdatesSection(host.activity)
        return PageContent(section.view, onStart = section::refresh)
    }
}
