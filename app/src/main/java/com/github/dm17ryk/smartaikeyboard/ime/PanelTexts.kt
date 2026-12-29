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
    logForPanel(detail.ifEmpty { english })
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

/**
 * The same for Draw me, which always runs the keyboard's own model: another one chosen in Settings would
 * not help there, but an emoji typed in its place draws without a model.
 */
internal fun LlmFailure.drawMeText(context: Context): String {
    val own = when (kind) {
        LlmFailure.Kind.NOT_LOADED -> R.string.panel_draw_not_loaded
        LlmFailure.Kind.FAILED, LlmFailure.Kind.OTHER -> R.string.panel_draw_failed
        else -> return panelText(context)
    }
    logForPanel(detail.ifEmpty { english })
    return context.getString(own)
}

/** "Download Russian (about 30 MB)": the button for the language packs [codes], still needed. */
internal fun packsLabel(context: Context, codes: List<String>): String {
    val names = codes.map { languageName(context, it) }
        .reduceOrNull { all, name -> context.getString(R.string.panel_two_languages, all, name) }.orEmpty()
    return context.getString(R.string.panel_download_packs, names, TranslateLogic.PACK_MB * codes.size)
}

/** [failed] could not run and the keyboard is back on the default model (#327). */
internal fun fallbackText(context: Context, failed: ModelEntry, why: LlmFailure): String {
    why.logForPanel(why.detail.ifEmpty { why.english })
    return context.getString(R.string.panel_fallback, shortName(failed.displayName), ModelEntry.DEFAULT.name)
}

/** A model's name in a message: a very long one is cut, so what follows it stays in sight. */
private fun shortName(name: String): String = if (name.length <= MAX_NAME) name else name.take(MAX_NAME - 1).trimEnd() + "…"

private const val MAX_NAME = 30

private fun LlmFailure.logForPanel(words: String) =
    DebugLog.event("llm_error", "kind" to kind.code, "message" to withoutAddresses(words))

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
