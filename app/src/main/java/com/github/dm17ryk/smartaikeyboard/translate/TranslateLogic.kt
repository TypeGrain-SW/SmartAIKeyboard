package com.github.dm17ryk.smartaikeyboard.translate

import com.github.dm17ryk.smartaikeyboard.ime.RewriteEdit
import java.util.Locale

/**
 * The pure parts of the Translate panel (#149): the language pair and its memory, the menus, which engine
 * translates a pair, and how the answer goes back into the field. Languages are lower-case codes ("en",
 * "ru", "he"); [DETECT] stands for "find the language of the text" and is only ever a From language.
 */
object TranslateLogic {
    const val DETECT = "auto"
    const val MAX_RECENT = 4
    /** ML Kit's guide: "Language models are around 30MB". */
    const val PACK_MB = 30

    /**
     * Languages offered only through the on-device AI model: ML Kit has no pack for them. The model's
     * quality in each was not measured; the panel says which engine answered. Yiddish ("yi") is written in
     * Hebrew letters, right to left like Hebrew.
     */
    val AI_ONLY = listOf("hy", "az", "kk", "uz", "ne", "si", "pa", "km", "my", "am", "ps", "so", "eu", "la", "yi")

    /** Own names the phone's locale data may lack, by code. */
    private val NATIVE_NAMES = mapOf("yi" to "ייִדיש")

    /** More names the search finds a real language by: here Yiddish's names in Russian and in Hebrew. */
    private val ALIASES = mapOf("yi" to listOf("идиш", "אידיש"))

    /** What the AI model is asked to write, where the English name alone is not enough. */
    private val PROMPT_NAMES = mapOf("yi" to "Yiddish, in Hebrew letters (YIVO spelling)")

    data class LangPair(val from: String, val to: String)

    /** Which engine the user prefers: ML Kit's language packs ([FAST]) or the on-device AI model ([AI]). */
    enum class Engine { FAST, AI }

    /** What will translate the text, or why nothing can. */
    sealed interface Route {
        data object Fast : Route
        data object Ai : Route
        /** An exact encoder (#150): no engine, no model, no language packs. */
        data class Encode(val encoder: Encoder) : Route
        data class Missing(val why: Why) : Route
    }

    enum class Why {
        /** The pair needs the AI model (ML Kit has no pack for a language), and it is not downloaded. */
        AI_MODEL_FOR_LANGUAGE,
        /** The user chose the AI model, and it is not downloaded. */
        AI_MODEL_CHOSEN,
        /** Detect found no language, and only the AI model can translate without one. */
        UNKNOWN_SOURCE,
        /** From and To are the same language. */
        SAME_LANGUAGE,
    }

    /** One line of a language menu: a recent pair (sets both sides), Detect, or one language. */
    sealed interface MenuItem {
        data class Recent(val pair: LangPair) : MenuItem
        data object Detect : MenuItem
        data class Language(val code: String) : MenuItem
    }

    // ------------------------------------------------------------------ pair memory

    fun format(pair: LangPair) = "${pair.from}>${pair.to}"

    /** "en>ru" back to a pair; null for anything else, and for Detect as the target. */
    fun parse(saved: String?): LangPair? {
        val parts = saved?.split('>') ?: return null
        if (parts.size != 2) return null
        val (from, to) = parts.map { it.trim() }
        if (from.isEmpty() || to.isEmpty() || to == DETECT) return null
        return LangPair(from, to)
    }

    fun formatRecent(recent: List<LangPair>) = recent.joinToString(",") { format(it) }

    fun parseRecent(saved: String?): List<LangPair> =
        saved?.split(',')?.mapNotNull { parse(it) }?.distinct()?.take(MAX_RECENT) ?: emptyList()

    /** [pair] goes first; each pair once, at most [MAX_RECENT]. */
    fun remember(recent: List<LangPair>, pair: LangPair): List<LangPair> =
        (listOf(pair) + recent.filter { it != pair }).take(MAX_RECENT)

    /**
     * The pair before anything is saved: Detect into English, or into the keyboard's second language
     * when its first one is English.
     */
    fun defaultPair(keyboardCodes: List<String>): LangPair {
        val codes = keyboardCodes.map { it.lowercase() }
        val to = if (codes.firstOrNull() == "en") codes.firstOrNull { it != "en" } ?: "en" else "en"
        return LangPair(DETECT, to)
    }

    // ------------------------------------------------------------------ choosing

    /**
     * Swap: To becomes From and From becomes To. Detect cannot be a target, so it swaps with the language
     * it found ([detected]); with nothing found there is nothing to swap and the result is null.
     */
    fun swap(pair: LangPair, detected: String?): LangPair? {
        if (FunTargets.isExtra(pair.to)) return null
        val from = if (pair.from == DETECT) detected ?: return null else pair.from
        return LangPair(pair.to, from)
    }

    /** A new From. Picking the To language swaps the two (when From is a real language). */
    fun chooseFrom(pair: LangPair, code: String): LangPair =
        if (code == pair.to && pair.from != DETECT) LangPair(code, pair.from) else LangPair(code, pair.to)

    /**
     * A new To; Detect is never one. Picking the From language swaps the two, except when To is a fan
     * language or an encoder: those are To-only, so From becomes Detect instead.
     */
    fun chooseTo(pair: LangPair, code: String): LangPair = when {
        code == DETECT -> pair
        code == pair.from && FunTargets.isExtra(pair.to) -> LangPair(DETECT, code)
        code == pair.from -> LangPair(pair.to, code)
        else -> LangPair(pair.from, code)
    }

    /**
     * Every language the panel offers: the keyboard's, then ML Kit's ([fast]), then [AI_ONLY]; each once.
     * The caller sorts the rest by name for the menus.
     */
    fun languages(keyboardCodes: List<String>, fast: Collection<String>): List<String> =
        (keyboardCodes.map { it.lowercase() } + fast + AI_ONLY).distinct()

    /**
     * A menu: the recent pairs first, then Detect (From only), then the keyboard's languages, then the
     * rest of [all] in its order. Each language once. The To menu ends with the fan languages and the
     * encoders (#150, [FunTargets]); they are never a From language.
     */
    fun menu(forFrom: Boolean, keyboardCodes: List<String>, recent: List<LangPair>, all: List<String>): List<MenuItem> {
        val items = ArrayList<MenuItem>()
        recent.forEach { items += MenuItem.Recent(it) }
        if (forFrom) items += MenuItem.Detect
        val extras = if (forFrom) emptyList() else FunTargets.CODES
        (keyboardCodes.map { it.lowercase() } + all + extras).distinct()
            .filter { !forFrom || !FunTargets.isExtra(it) }
            .forEach { items += MenuItem.Language(it) }
        return items
    }

    // ------------------------------------------------------------------ engines

    /**
     * Which engine translates [from] (null: unknown, Detect found nothing) into [to]. ML Kit takes the
     * pairs it has packs for ([fast]) unless the user chose the AI model; the AI model takes the rest,
     * and only when it is downloaded ([aiReady]).
     */
    fun route(from: String?, to: String, choice: Engine, fast: Set<String>, aiReady: Boolean): Route {
        // An encoder needs neither the text's language nor any engine (#150).
        Encoder.of(to)?.let { return Route.Encode(it) }
        if (from != null && from == to) return Route.Missing(Why.SAME_LANGUAGE)
        val fastOk = from != null && from in fast && to in fast
        return when {
            choice == Engine.FAST && fastOk -> Route.Fast
            aiReady -> Route.Ai
            choice == Engine.AI -> Route.Missing(Why.AI_MODEL_CHOSEN)
            from == null -> Route.Missing(Why.UNKNOWN_SOURCE)
            else -> Route.Missing(Why.AI_MODEL_FOR_LANGUAGE)
        }
    }

    /**
     * Whether a text typed now goes to Google's packs, as far as is known before it is read: [route] gives
     * [Route.Fast]. With Detect the text's language comes later; the packs cover nearly all it finds.
     */
    fun byGoogle(pair: LangPair, choice: Engine, fast: Set<String>): Boolean {
        val from = if (pair.from == DETECT) fast.firstOrNull { it != pair.to } else pair.from
        return route(from, pair.to, choice, fast, aiReady = false) == Route.Fast
    }

    /** Whether the text's language must be found first: From is Detect, and To is not an encoder. */
    fun needsDetect(pair: LangPair) = pair.from == DETECT && !FunTargets.isEncoder(pair.to)

    /**
     * The translator that runs [route]: [fast] (ML Kit), [ai] (the AI model) or [encoders]; null when
     * nothing can. An encoder route never gets the AI model, whatever the engine choice.
     */
    fun <T> engineFor(route: Route, fast: T, ai: T, encoders: T): T? = when (route) {
        Route.Fast -> fast
        Route.Ai -> ai
        is Route.Encode -> encoders
        is Route.Missing -> null
    }

    /**
     * A language tag from language detection as the panel's code: "he" for the old "iw", the base
     * language for regional tags ("pt-BR" → "pt"); a romanized tag ("ru-Latn") stays whole, since no
     * pack covers it; "und" (not sure) is null.
     */
    fun normalize(tag: String?): String? {
        val t = tag?.trim()?.lowercase()?.replace('_', '-') ?: return null
        if (t.isEmpty() || t == "und") return null
        if (t.contains("-latn")) return t
        return when (val base = t.substringBefore('-')) {
            "iw" -> "he"
            "in" -> "id"
            "ji" -> "yi"
            "nb", "nn" -> "no"
            else -> base
        }
    }

    /** "Download Russian (about 30 MB)" for the packs still needed. */
    fun downloadLabel(names: List<String>) =
        "Download ${names.joinToString(" and ")} (about ${PACK_MB * names.size} MB)"

    // ------------------------------------------------------------------ ML Kit packs

    /**
     * English is built into ML Kit: it has no pack to check, download or delete, and ML Kit's reference
     * says not to make a TranslateRemoteModel for it.
     */
    const val BUILT_IN_PACK = "en"

    /** The packs [codes] need on the phone: each language once, without built-in English. */
    fun remotePacks(codes: List<String>): List<String> = codes.distinct().filter { it != BUILT_IN_PACK }

    /** What a pack download that ended does to the panel. */
    enum class AfterDownload {
        /** The packs are there: translate again. */
        TRANSLATE,
        /** Say what went wrong under the Download button. */
        SHOW_ERROR,
        /** The panel has moved on (another pair, engine, Stop, Type or close): leave it as it is. */
        IGNORE,
    }

    /**
     * A pack download ended ([error] null: it worked). It changes the panel only while the panel still
     * shows the request for packs: [askedIn] is the run that last asked for them, [now] the current run
     * (a new one starts with every translation, Stop, Type and close).
     */
    fun afterDownload(askedIn: Int, now: Int, error: String?): AfterDownload = when {
        askedIn != now -> AfterDownload.IGNORE
        error == null -> AfterDownload.TRANSLATE
        else -> AfterDownload.SHOW_ERROR
    }

    /**
     * A language's English name ("Russian"; "Russian (Latin)" for a tag with a script), a fan language's
     * or encoder's menu name ("High Valyrian", "Morse code"), or the code.
     */
    fun englishName(code: String): String {
        FunTargets.name(code)?.let { return it }
        val locale = Locale.forLanguageTag(code)
        val name = if ('-' in code) locale.getDisplayName(Locale.ENGLISH) else locale.getDisplayLanguage(Locale.ENGLISH)
        return name.ifEmpty { code }
    }

    /** A language's name in that language ("Русский", "tlhIngan Hol"), or the code. */
    fun nativeName(code: String): String {
        FunTargets.nativeName(code)?.let { return it }
        NATIVE_NAMES[code]?.let { return it }
        val locale = Locale.forLanguageTag(code)
        val name = if ('-' in code) locale.getDisplayName(locale) else locale.getDisplayLanguage(locale)
        return name.replaceFirstChar { it.titlecase(locale) }.ifEmpty { code }
    }

    /**
     * A language's name in [inLocale], as a sentence holds it ("албанский" in Russian, "Albanian" in
     * English), for Settings (#775); an extra's menu name, or the English name when [inLocale] has none.
     */
    fun localName(code: String, inLocale: Locale): String {
        FunTargets.name(code)?.let { return it }
        val locale = Locale.forLanguageTag(code)
        val name = if ('-' in code) locale.getDisplayName(inLocale) else locale.getDisplayLanguage(inLocale)
        return if (name.isEmpty() || name.equals(code, ignoreCase = true)) englishName(code) else name
    }

    /** The name the AI model gets for a target: a fan language's fuller name, Yiddish's script, or the English name. */
    fun promptName(code: String): String = FunTargets.fan(code)?.prompt ?: PROMPT_NAMES[code] ?: englishName(code)

    /** More names the search finds a language by (see [LanguageSearch]): an extra's, or a real language's ("идиш"). */
    fun aliases(code: String): List<String> = FunTargets.aliases(code) + ALIASES[code].orEmpty()

    /** "EN" for the typing line; an extra by its name ("Morse code"). */
    fun shortName(code: String): String = FunTargets.name(code) ?: code.uppercase(Locale.ROOT)

    // ------------------------------------------------------------------ flags

    /** The country whose flag stands for a language; languages without one show a globe. */
    private val FLAG_COUNTRY = mapOf(
        "af" to "ZA", "am" to "ET", "ar" to "SA", "az" to "AZ", "be" to "BY", "bg" to "BG", "bn" to "BD",
        "ca" to "AD", "cs" to "CZ", "cy" to "GB", "da" to "DK", "de" to "DE", "el" to "GR", "en" to "GB",
        "es" to "ES", "et" to "EE", "eu" to "ES", "fa" to "IR", "fi" to "FI", "fr" to "FR", "ga" to "IE",
        "gl" to "ES", "gu" to "IN", "he" to "IL", "hi" to "IN", "hr" to "HR", "ht" to "HT", "hu" to "HU",
        "hy" to "AM", "id" to "ID", "is" to "IS", "it" to "IT", "ja" to "JP", "ka" to "GE", "kk" to "KZ",
        "km" to "KH", "kn" to "IN", "ko" to "KR", "la" to "VA", "lt" to "LT", "lv" to "LV", "mk" to "MK",
        "mr" to "IN", "ms" to "MY", "mt" to "MT", "my" to "MM", "ne" to "NP", "nl" to "NL", "no" to "NO",
        "pa" to "IN", "pl" to "PL", "ps" to "AF", "pt" to "PT", "ro" to "RO", "ru" to "RU", "si" to "LK",
        "sk" to "SK", "sl" to "SI", "so" to "SO", "sq" to "AL", "sv" to "SE", "sw" to "KE", "ta" to "IN",
        "te" to "IN", "th" to "TH", "tl" to "PH", "tr" to "TR", "uk" to "UA", "ur" to "PK", "uz" to "UZ",
        "vi" to "VN", "zh" to "CN",
    )

    const val GLOBE = "🌐"

    /** The flag emoji (two regional indicator letters) for a language, an extra's icon, or [GLOBE]. */
    fun flag(code: String): String {
        FunTargets.icon(code)?.let { return it }
        val country = FLAG_COUNTRY[code.lowercase()] ?: return GLOBE
        return country.map { String(Character.toChars(REGIONAL_A + (it - 'A'))) }.joinToString("")
    }

    private const val REGIONAL_A = 0x1F1E6

    // ------------------------------------------------------------------ typing into the panel

    /** The typed text without its last character (a whole emoji or surrogate pair at once). */
    fun backspace(text: String): String {
        if (text.isEmpty()) return text
        return text.substring(0, text.offsetByCodePoints(text.length, -1))
    }

    /** The typed text without its last word and the spaces after it. */
    fun deleteWord(text: String): String {
        val trimmed = text.trimEnd()
        return trimmed.substring(0, trimmed.indexOfLast { it.isWhitespace() } + 1)
    }

    /** What the panel does when Type ends. */
    enum class TypingEnd {
        /** Translate the typed text. */
        TRANSLATE_TYPED,
        /** Nothing typed, but Type stopped a detection or translation: run it again. */
        RESUME,
        /** Nothing typed, nothing stopped: the panel is as it was. */
        KEEP,
    }

    /**
     * Whether Type, starting now, stops something the panel is waiting for and must run again if nothing
     * is typed: a detection or translation that has not ended ([busy]), or the panel's ask for packs
     * ([askingRun] is the current run [now]). Type starts a new run, and a download's end acts only for
     * the run that asked (see [afterDownload]), so the ask must be made again for Download to work.
     */
    fun interruptedByTyping(busy: Boolean, askingRun: Int, now: Int): Boolean = busy || askingRun == now

    /**
     * Type ended with [typed] (null: Cancel). [interrupted]: Type stopped a detection or translation that
     * had not finished, or the ask for packs ([interruptedByTyping]), so without a new text it must run
     * again, or the panel would wait forever for an answer or a download that no longer reaches it.
     */
    fun typingEnd(typed: String?, interrupted: Boolean): TypingEnd = when {
        !typed.isNullOrBlank() -> TypingEnd.TRANSLATE_TYPED
        interrupted -> TypingEnd.RESUME
        else -> TypingEnd.KEEP
    }

    /** Whether the next letter starts a sentence: at the start, or after . ! ? and a space or new line. */
    fun startsSentence(text: String, lowerAfterShortForm: ((String, Boolean) -> Boolean)? = null): Boolean {
        if (text.isBlank()) return true
        if (!text.last().isWhitespace()) return false
        val ended = text.trimEnd()
        if (ended.last() !in ".!?") return false
        // A short form a lower-case word follows ("тыс. ", "approx. ", #801) starts no sentence, as in the field,
        // unless a new line follows it: a line starts a sentence whatever stands before it ([capsModeBefore]).
        val newLine = '\n' in text.substring(ended.length)
        if (ended.last() == '.' && lowerAfterShortForm != null && !newLine) {
            val word = ended.dropLast(1).takeLastWhile { it.isLetter() }
            if (word.isNotEmpty() && word.length <= 12 && lowerAfterShortForm(word, word[0].isUpperCase())) return false
        }
        return true
    }

    // ------------------------------------------------------------------ Use

    /** The text being translated: the field's selection or text, or a text typed into the panel. */
    sealed interface Source {
        val text: String

        data class FromField(val scope: RewriteEdit.Scope) : Source {
            override val text get() = scope.text
        }

        data class Typed(override val text: String) : Source
    }

    /** What Use does. */
    sealed interface Use {
        /** Replace exactly the text the answer was made from. */
        data class Replace(val edit: RewriteEdit.Edit) : Use
        /** A typed text came from nowhere in the field: the answer goes in at the cursor, deleting nothing. */
        data class Insert(val text: String) : Use
        /** The field changed: its text is no longer where it was, so nothing is written. */
        data object Gone : Use
        /** The field already holds the answer there. */
        data object Unchanged : Use
        /** No answer yet. */
        data object Empty : Use
    }

    /**
     * Where Use writes: the field text the last Use wrote ([applied]), else the text [source] came from.
     * The translation input stays [source], so another pair or engine still translates the original text,
     * and its answer replaces the one put in before.
     */
    fun useTarget(source: Source, applied: RewriteEdit.Scope?): Source =
        if (applied != null) Source.FromField(applied) else source

    /** The field text a Use [edit] wrote: the next Use's target (see [useTarget]). */
    fun applied(edit: RewriteEdit.Edit) =
        RewriteEdit.Scope(edit.start, edit.start + edit.replacement.length, edit.replacement)

    /**
     * Use: put [answer] in place of the text it came from, and nothing else. [field] is the field as read
     * now (null when it cannot be read).
     */
    fun use(source: Source, field: RewriteEdit.Field?, answer: String): Use {
        // Not a plain trim: an ASCII-art banner's first row may start with spaces (#217).
        val text = RewriteEdit.tidy(answer)
        if (text.isEmpty()) return Use.Empty
        return when (source) {
            is Source.Typed -> Use.Insert(text)
            is Source.FromField -> {
                if (field == null || !RewriteEdit.stillHolds(field, source.scope)) return Use.Gone
                val edit = RewriteEdit.insert(source.scope, text)
                if (RewriteEdit.changesNothing(source.scope, edit)) Use.Unchanged else Use.Replace(edit)
            }
        }
    }
}
