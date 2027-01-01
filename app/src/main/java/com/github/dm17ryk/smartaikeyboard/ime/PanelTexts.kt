package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.content.res.Resources
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.ModelEntry
import com.github.dm17ryk.smartaikeyboard.translate.FunTargets
import com.github.dm17ryk.smartaikeyboard.translate.PictureArt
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
            LlmFailure.Kind.UNSUPPORTED -> R.string.ai_cannot_run
            LlmFailure.Kind.OLD_ANDROID -> R.string.ai_needs_android
            LlmFailure.Kind.NOT_ARM64 -> R.string.ai_needs_arm64
            LlmFailure.Kind.OLD_CPU -> R.string.ai_cpu_too_old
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
    extraName(context, code)?.let { return it }
    val english = TranslateLogic.englishName(code)
    val ui = context.resources.configuration.locales[0]
    if (ui.language == Locale.ENGLISH.language) return english
    val named = Locale.forLanguageTag(code).getDisplayName(ui)
    return if (named.isEmpty() || named.equals(code, ignoreCase = true)) english else named
}

/** The menu name of a language for fun or an exact encoder (#150) in the phone's language; null for a real language. */
internal fun extraName(context: Context, code: String): String? = EXTRA_NAMES[code]?.let(context::getString)

/** [code] as a menu starts with it: an encoder's translated name, else the language's name in itself ("Русский"). */
internal fun ownName(context: Context, code: String): String =
    if (FunTargets.isEncoder(code)) extraName(context, code) ?: TranslateLogic.nativeName(code) else TranslateLogic.nativeName(code)

/** What Picture to art draws with, on its button, in its list and in the size line. */
internal fun PictureArt.Mode.label(words: Resources): String = words.getString(
    when (this) {
        PictureArt.Mode.BRAILLE -> R.string.art_mode_braille
        PictureArt.Mode.CLASSIC -> R.string.art_mode_classic
        PictureArt.Mode.BLOCKS -> R.string.art_mode_blocks
    },
)

private val EXTRA_NAMES = mapOf(
    "x-klingon" to R.string.extra_klingon,
    "x-quenya" to R.string.extra_quenya,
    "x-sindarin" to R.string.extra_sindarin,
    "x-dothraki" to R.string.extra_dothraki,
    "x-valyrian" to R.string.extra_valyrian,
    "x-navi" to R.string.extra_navi,
    "x-tokipona" to R.string.extra_tokipona,
    "x-runes" to R.string.extra_runes,
    "x-morse" to R.string.extra_morse,
    "x-braille" to R.string.extra_braille,
    "x-leet" to R.string.extra_leet,
    "x-upside" to R.string.extra_upside_down,
    "x-ascii" to R.string.extra_ascii,
    "x-binary" to R.string.extra_binary,
    "x-hex" to R.string.extra_hex,
    "x-figlet-standard" to R.string.extra_banner_standard,
    "x-figlet-small" to R.string.extra_banner_small,
    "x-figlet-big" to R.string.extra_banner_big,
    "x-figlet-slant" to R.string.extra_banner_slant,
    "x-figlet-block" to R.string.extra_banner_block,
    "x-figlet-shadow" to R.string.extra_banner_shadow,
)
