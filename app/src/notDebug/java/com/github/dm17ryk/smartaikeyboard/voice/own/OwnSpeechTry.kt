package com.github.dm17ryk.smartaikeyboard.voice.own

import android.content.Context
import android.view.View
import com.github.dm17ryk.smartaikeyboard.settings.SettingsHost
import com.github.dm17ryk.smartaikeyboard.voice.SpeechService

/**
 * The release and Play builds' stand-in for src/debug's OwnSpeechTry (#998): only what the user chose in Settings >
 * Voice typing counts ([OwnVoice]), nothing is measured, and the Debug page has no row for it.
 */
@Suppress("UNUSED_PARAMETER")
object OwnSpeechTry {
    fun service(
        context: Context,
        phone: SpeechService,
        hints: (language: String) -> Hints,
        log: (List<Pair<String, Any?>>) -> Unit,
    ): SpeechService = OwnVoice.service(context, phone, hints)

    fun listensTo(context: Context, language: String): Boolean = OwnVoice.listensTo(context, language)

    fun onDestroy() = Unit

    fun section(host: SettingsHost): View? = null
}
