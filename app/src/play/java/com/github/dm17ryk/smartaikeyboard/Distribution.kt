package com.github.dm17ryk.smartaikeyboard

import android.app.Activity
import android.content.Context
import com.github.dm17ryk.smartaikeyboard.settings.PageContent
import com.github.dm17ryk.smartaikeyboard.settings.SearchEntry
import com.github.dm17ryk.smartaikeyboard.settings.SettingsHost
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.column

/**
 * The Google Play build's stand-in for src/full's Distribution (#180). Play gets no Debug mode (not
 * hidden, not opt-in: its page, its full log and its upload are not compiled in), no dev self-update
 * and no release updater: Play apps update only through Play. Their classes are not in this build at
 * all, and src/play/AndroidManifest.xml removes the install permissions. The typing logs a user turns
 * on in "Help make Typegrain better" (#336) are shared code and stay.
 */
object Distribution {
    /** No Debug mode in the Play build. */
    const val DEBUG_MODE = false

    /** No 18+ sound pack in the Play build (#695): its target age is 13+. The recordings are not in its assets. */
    const val ADULT_SOUND_PACKS = false

    /** Nothing to check: Play updates the app. */
    @Suppress("UNUSED_PARAMETER")
    fun onKeyboardHidden(context: Context) = Unit

    /**
     * Never opened: the Debug pages are left out of the home list and of [SettingsPage.byName]
     * ([SettingsPage.available]). An empty page if anything ever asked.
     */
    @Suppress("UNUSED_PARAMETER")
    fun debugModePage(page: SettingsPage, host: SettingsHost): PageContent = PageContent(host.activity.column {})

    /** No Updates on About: Play updates the app. */
    @Suppress("UNUSED_PARAMETER")
    fun updatesSection(host: SettingsHost): PageContent? = null

    /** No page of its own, so nothing more for the settings search (#60). */
    internal val searchEntries: List<SearchEntry> = emptyList()

    /** No move card: Play installs only the new application id, and nothing is moved to it (#456). */
    @Suppress("UNUSED_PARAMETER")
    fun moveCard(host: SettingsHost): PageContent? = null

    /** Nothing to hand over or to remove (#456). */
    @Suppress("UNUSED_PARAMETER")
    fun onSettingsResumed(activity: Activity) = Unit

    /** No move, so no round of consents after one (#474): the pages ask their own. */
    @Suppress("UNUSED_PARAMETER")
    fun moveAsksConsents(activity: Activity, after: () -> Unit = {}): Boolean = false

    /** No Debug mode to lead to (#1304). */
    val debugModeSwitch: String? = null

    /** No Debug mode, so no consent to its logs to ask for (#1304). */
    @Suppress("UNUSED_PARAMETER")
    fun askLogConsent(activity: Activity, asker: Any, agreed: () -> Unit, notNow: () -> Unit): Boolean = false

    /** No hand-over to hear back from (#456). */
    @Suppress("UNUSED_PARAMETER")
    fun onActivityResult(activity: Activity, requestCode: Int, resultCode: Int) = Unit
}
