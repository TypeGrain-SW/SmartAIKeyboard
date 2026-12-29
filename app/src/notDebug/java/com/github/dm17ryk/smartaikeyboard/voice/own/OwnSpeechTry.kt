package com.github.dm17ryk.smartaikeyboard.voice.own

import android.content.Context
import android.view.View
import com.github.dm17ryk.smartaikeyboard.settings.SettingsHost
import com.github.dm17ryk.smartaikeyboard.voice.SpeechService

/**
 * The release and Play builds' stand-in for src/debug's OwnSpeechTry (#998): own speech recognition can only be
 * tried in a debug build. Here the phone's recognizers are all there is, and the Debug page has no row for it.
 */
@Suppress("UNUSED_PARAMETER")
object OwnSpeechTry {
    fun service(
        context: Context,
        phone: SpeechService,
        hints: (language: String) -> Hints,
        log: (List<Pair<String, Any?>>) -> Unit,
    ): SpeechService = phone

    fun onTrimMemory(level: Int) = Unit

    fun onDestroy() = Unit

    fun section(host: SettingsHost): View? = null
}
