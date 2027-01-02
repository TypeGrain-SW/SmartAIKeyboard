package com.github.dm17ryk.smartaikeyboard

import android.app.Activity
import android.content.Context
import com.github.dm17ryk.smartaikeyboard.debug.DebugSync
import com.github.dm17ryk.smartaikeyboard.move.AppMove
import com.github.dm17ryk.smartaikeyboard.move.moveCard as bridgeMoveCard
import com.github.dm17ryk.smartaikeyboard.settings.DEBUG_MODE_SWITCH
import com.github.dm17ryk.smartaikeyboard.settings.PageContent
import com.github.dm17ryk.smartaikeyboard.settings.SearchEntry
import com.github.dm17ryk.smartaikeyboard.settings.SettingsHost
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.UpdatesSection
import com.github.dm17ryk.smartaikeyboard.settings.askFullConsentIfPending
import com.github.dm17ryk.smartaikeyboard.settings.debugPage
import com.github.dm17ryk.smartaikeyboard.settings.fullSearchEntries
import com.github.dm17ryk.smartaikeyboard.settings.obtainiumUpdates
import com.github.dm17ryk.smartaikeyboard.settings.tokenGuidePage
import com.github.dm17ryk.smartaikeyboard.update.ReleaseUpdates
import com.github.dm17ryk.smartaikeyboard.update.UpdateRoute

/**
 * What a build for testers and GitHub has on top of the shared code (#180): Debug mode with its page
 * and token guide, the dev self-update (#338), the release updater (#335) and the move to the new
 * application id (#456). The dev (debug) and GitHub release (release) builds compile this file, from
 * src/full; the Play build (play) compiles src/play's stand-in, which has none of them. The shared
 * code reaches them only through here.
 */
object Distribution {
    /** Debug mode is in this build (its page, its full log, its install id on crash reports). */
    const val DEBUG_MODE = true

    /** The 18+ sound pack ("Rude jokes", #529) is in this build: its recordings are in src/full/assets (#695). */
    const val ADULT_SOUND_PACKS = true

    /**
     * The keyboard hid: the dev builds' check (Debug mode or a token), and the release builds' daily
     * check. The bridge (#456) updates neither way: it reminds of the move instead.
     */
    fun onKeyboardHidden(context: Context) {
        if (AppMove.isBridge) {
            AppMove.onKeyboardHidden(context)
            return
        }
        DebugSync.onKeyboardHidden(context)
        ReleaseUpdates.onKeyboardHidden(context) // release builds: at most once a day (#335)
    }

    /** The Debug page or its token guide ([page] is one of the two). */
    fun debugModePage(page: SettingsPage, host: SettingsHost): PageContent =
        if (page == SettingsPage.TOKEN_GUIDE) tokenGuidePage(host) else debugPage(host)

    /**
     * About's Updates (#335), in a build that updates itself from the releases; only a line saying
     * Obtainium updates it when Obtainium installed it (#457); null in a build without the updater.
     */
    fun updatesSection(host: SettingsHost): PageContent? = when (ReleaseUpdates.route(host.activity)) {
        UpdateRoute.NONE -> null
        UpdateRoute.OBTAINIUM -> PageContent(obtainiumUpdates(host.activity))
        UpdateRoute.SELF -> UpdatesSection(host.activity).let { PageContent(it.view, onStart = it::refresh) }
    }

    /** What the settings search (#60) finds in these builds only. */
    internal val searchEntries: List<SearchEntry> get() = fullSearchEntries

    /** The home page's "Move now" card, in the bridge only (#456); null in every other build. */
    fun moveCard(host: SettingsHost): PageContent? = if (AppMove.isBridge) bridgeMoveCard(host.activity) else null

    /**
     * Settings came to the screen: the bridge hands its backup to the new app once that is installed;
     * the new app, after a move, asks to remove the old one, once per start (#456).
     */
    fun onSettingsResumed(activity: Activity) = AppMove.onSettingsResumed(activity)

    /**
     * Whether the new app's round of log consents after the move (#474) is still to come or under way: a
     * page leaves its own consent prompt to it then, and [after] runs once the round ends.
     */
    fun moveAsksConsents(activity: Activity, after: () -> Unit = {}): Boolean = AppMove.asksConsents(activity, after)

    /** The Debug mode switch's label on the Debug page: where a refusal leads (#1304). Null in a build without it. */
    val debugModeSwitch: String? = DEBUG_MODE_SWITCH

    /**
     * Send logs (#1304): asks for Debug mode's consent when this version's was not given yet, then runs [agreed] or
     * [notNow]; once for [asker], however often it asks while the question is open. False when nothing has to be asked,
     * and neither runs.
     */
    fun askLogConsent(activity: Activity, asker: Any, agreed: () -> Unit, notNow: () -> Unit): Boolean {
        var yes = false
        return activity.askFullConsentIfPending(asker, accepted = { yes = true }, done = { if (yes) agreed() else notNow() })
    }

    /** Settings got an activity's answer: in the bridge, the new app's to the hand-over (#456). */
    fun onActivityResult(activity: Activity, requestCode: Int, resultCode: Int) {
        AppMove.onActivityResult(activity.applicationContext, requestCode, resultCode)
    }
}
