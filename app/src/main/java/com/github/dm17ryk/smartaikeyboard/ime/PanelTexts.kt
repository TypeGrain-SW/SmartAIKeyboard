package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import java.util.Locale

/**
 * What a keyboard panel says when a request gave no answer (#883): why, in plain words with what to do
 * next, in the phone's language. The engine's own words go to the log only.
 */
internal fun LlmFailure.panelText(context: Context): String {
    logForPanel("llm_error", detail.ifEmpty { english })
    return context.getString(
        when (kind) {
            LlmFailure.Kind.NOT_STARTED -> R.string.panel_error_not_started
            LlmFailure.Kind.STOPPED -> R.string.panel_error_stopped
            LlmFailure.Kind.PROCESS_STOPPED -> R.string.panel_error_process_stopped
            LlmFailure.Kind.UNSUPPORTED -> R.string.panel_error_unsupported
            LlmFailure.Kind.NOT_LOADED -> R.string.panel_error_not_loaded
            LlmFailure.Kind.FAILED, LlmFailure.Kind.OTHER -> R.string.panel_error_failed
        },
    )
}

/** [failed] could not run and the keyboard is back on the default model (#327). */
internal fun fallbackText(context: Context, failed: ModelEntry, why: LlmFailure): String {
    why.logForPanel("llm_error", why.detail.ifEmpty { why.english })
    return context.getString(R.string.panel_fallback, failed.displayName, ModelEntry.DEFAULT.name)
}

private fun LlmFailure.logForPanel(type: String, words: String) =
    DebugLog.event(type, "kind" to kind.code, "message" to withoutAddresses(words))

/** [words] without web addresses, which may carry a key. */
internal fun withoutAddresses(words: String): String = words.replace(Regex("""\b\w+://\S+"""), "<address>")

/** The language [code]'s name as the phone's language has it; the panel's English name where it has none. */
internal fun languageName(context: Context, code: String): String {
    val english = TranslateLogic.englishName(code)
    val ui = context.resources.configuration.locales[0]
    if (ui.language == Locale.ENGLISH.language) return english
    val named = Locale.forLanguageTag(code).getDisplayName(ui)
    return if (named.isEmpty() || named.equals(code, ignoreCase = true)) english else named
}
