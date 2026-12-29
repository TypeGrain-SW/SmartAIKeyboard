package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.translate.LanguageSearch
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import java.util.Locale

/** The pure parts of the Translate & style panel (#133): its target languages, budgets and labels. */
object StylePanelLogic {
    /**
     * A language to translate into: [label] in that language for the menu, [language] in English for the
     * prompt (see TranslateLogic.promptName), [code] the language code ("ru"); [language] and [code] are
     * null for Same language.
     */
    data class Target(val label: String, val language: String?, val code: String? = null)

    val SAME_LANGUAGE = Target("Same language", null)

    /** Languages offered after the keyboard's own, the most used ones first. */
    val COMMON = listOf("en", "es", "fr", "de", "it", "pt", "ru", "uk", "he", "ar", "tr", "pl", "hi", "zh", "ja", "ko")

    /**
     * More languages the on-device model writes, offered after [COMMON] in the order of their English
     * names; the menu's search finds them (#207).
     */
    val MORE = listOf(
        "af", "be", "bg", "bn", "ca", "cs", "da", "el", "et", "fa", "fi", "hr", "hu", "hy", "id", "ka", "kk",
        "la", "lt", "lv", "ms", "nl", "no", "ro", "sk", "sl", "sr", "sv", "sw", "ta", "th", "tl", "ur", "uz",
        "vi", "yi",
    )

    /** Same language first, then the keyboard's languages, then [COMMON], then [MORE]; each language once. */
    fun targets(keyboardCodes: List<String>): List<Target> {
        val more = MORE.sortedBy { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) }
        val codes = (keyboardCodes.map { it.lowercase(Locale.ROOT) } + COMMON + more).distinct()
        return listOf(SAME_LANGUAGE) + codes.map { code ->
            Target(TranslateLogic.nativeName(code), TranslateLogic.promptName(code), code)
        }
    }

    /**
     * The language menu as its search field filters it (#207, the search of #198): a blank [query] keeps
     * every target, Same language first; otherwise only the languages that match by their own name, their
     * name in the phone's language ([localName]), their English name or their code are left, best first (see LanguageSearch).
     */
    fun searchTargets(targets: List<Target>, query: String, localName: (String) -> String = TranslateLogic::englishName): List<Target> {
        if (LanguageSearch.fold(query).isBlank()) return targets
        val byCode = targets.filter { it.code != null }.associateBy { it.code!! }
        return LanguageSearch.filter(query, byCode.keys.toList()) { code ->
            listOf(byCode.getValue(code).label, localName(code), TranslateLogic.englishName(code)).distinct() + TranslateLogic.aliases(code)
        }.map { byCode.getValue(it) }
    }

    /**
     * The language the prompt asks for, as its English name; null asks for a rewrite in the text's own
     * language. A slang's answer is in its base language (#207): on text already in it, that is a rewrite
     * (Феня on Russian text), else a translation into it (Cockney on Russian text). [textLanguage] is the
     * text's language as [guessLanguage] finds it.
     */
    fun promptTarget(style: Style, target: Target, textLanguage: String?): String? =
        if (style.base != null && target.code == style.base && textLanguage == style.base) null else target.language

    // ------------------------------------------------------------------ the style button (#150, #207)

    /** The mark of a playful style or slang on its button: a small model may get it wrong. */
    const val FUN_MARK = "✨"

    /**
     * What a report of a bad result calls the tool (#676), in English for the developer: "Fix & style (Pirate,
     * in German)". [style] null: the user's own instruction, whose words are never named.
     */
    fun reportName(style: Style?, into: String?): String =
        "${Tool.STYLE.label} (${style?.label ?: "Your own"}${into?.let { ", in $it" }.orEmpty()})"

    fun chipLabel(style: Style, name: String) = if (style.forFun) "$name $FUN_MARK" else name

    /**
     * The text's language, from its letters alone: whether a slang rewrites the text or translates it into
     * its base language ([promptTarget]). This panel does not use ML Kit's language identification: ML Kit
     * starts only from Translate (see MlKitStart and the privacy policy), and the three slang languages
     * have their own scripts or, for English, plain ASCII words.
     * - Mostly Hebrew letters: "he".
     * - Mostly Cyrillic letters: "ru", unless a letter only Ukrainian or Belarusian uses is there.
     * - Only plain Latin letters (no accents) with at least one common English word: "en".
     * - Anything else, or a text with no letters: null, and a slang translates.
     */
    fun guessLanguage(text: String?): String? {
        if (text.isNullOrBlank()) return null
        var latin = 0
        var cyrillic = 0
        var hebrew = 0
        var other = 0
        for (c in text) {
            if (!c.isLetter()) continue
            when (Character.UnicodeScript.of(c.code)) {
                Character.UnicodeScript.LATIN -> latin++
                Character.UnicodeScript.CYRILLIC -> cyrillic++
                Character.UnicodeScript.HEBREW -> hebrew++
                else -> other++
            }
        }
        val letters = latin + cyrillic + hebrew + other
        if (letters == 0) return null
        return when {
            hebrew * 2 > letters -> "he"
            cyrillic * 2 > letters -> if (text.lowercase(Locale.ROOT).any { it in NOT_RUSSIAN }) null else "ru"
            latin * 2 > letters && isEnglish(text) -> "en"
            else -> null
        }
    }

    /** No accented Latin letter (é, ñ, ü: French, Spanish, German…), and at least one common English word. */
    private fun isEnglish(text: String): Boolean {
        val accented = text.any { it.code > ASCII_END && Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN }
        if (accented) return false
        return text.lowercase(Locale.ROOT).split(NOT_LETTER).any { it in ENGLISH_WORDS }
    }

    private const val ASCII_END = 0x7F

    /** Letters of Ukrainian and Belarusian that Russian does not have. */
    private const val NOT_RUSSIAN = "іїєґў"

    private val NOT_LETTER = Regex("[^\\p{L}']+")

    /** Short words nearly every English sentence has; a text with none is not taken for English. */
    private val ENGLISH_WORDS = setOf(
        "the", "a", "an", "and", "or", "but", "i", "you", "he", "she", "it", "we", "they", "me", "my", "your",
        "is", "are", "was", "were", "be", "have", "has", "had", "do", "does", "did", "not", "no", "yes",
        "to", "of", "in", "on", "at", "for", "with", "this", "that", "what", "so", "just", "can", "will",
        "i'm", "it's", "don't", "can't", "let's", "hi", "hello", "thanks", "please", "ok", "okay",
    )

    // ------------------------------------------------------------------ the model

    /** The answer may run a little longer than the text (translation, a fuller style); the context caps it. */
    fun maxTokens(text: String) = (MIN_TOKENS + text.length * 2 / 3).coerceAtMost(MAX_TOKENS)

    /** "NPU", "GPU" or "CPU" from the backend the model loaded on ("HTP0", "GPUOpenCL", "CPU"). */
    fun engineName(device: String) = when {
        device.isEmpty() -> ""
        device.startsWith("HTP") || device.contains("NPU", ignoreCase = true) -> "NPU"
        device.contains("CPU", ignoreCase = true) -> "CPU"
        else -> "GPU"
    }

    /** "On this phone · NPU · Qwen2.5 1.5B": where the answer was made and by which model (#327). */
    fun onPhone(device: String, modelName: String, where: String = "On this phone"): String =
        (listOf(where, engineName(device), modelName)).filter { it.isNotBlank() }.joinToString(" · ")

    private const val MIN_TOKENS = 96
    /**
     * The most any answer asks for. The engine (native-llm 3) gives the answer only the room the prompt
     * leaves in the 2048-token context, so a token-dense script shortens the answer instead of failing.
     */
    private const val MAX_TOKENS = 1024
}
