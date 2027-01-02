package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.update.ReleaseUpdates
import com.github.dm17ryk.smartaikeyboard.update.UpdateRoute

/** What the settings search (#60) finds in these builds only: the Debug page, in its own English, and About's Updates. */
internal val fullSearchEntries: List<SearchEntry> = listOf(
    "Debug mode", "Share logs", "New install id", "Send logs now", "GitHub token", "Save token", "Delete token", "Check for update",
    "Test crash", "Vibration test",
).map { SearchEntry(SettingsPage.DEBUG, plain = it) } + listOf(
    // OwnSpeechTry's row (#998), which only the debug build has.
    SearchEntry(SettingsPage.DEBUG, plain = "Our own recognition (test)", shown = { BuildConfig.DEBUG }),
    SearchEntry(
        SettingsPage.ABOUT, R.string.updates_check, R.string.updates_note, listOf(R.string.search_words_about),
        shown = { ReleaseUpdates.route(it) == UpdateRoute.SELF },
    ),
    SearchEntry(
        SettingsPage.ABOUT, R.string.updates_betas, R.string.updates_betas_note, listOf(R.string.search_words_about),
        shown = { ReleaseUpdates.route(it) == UpdateRoute.SELF },
    ),
)
