package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.engine.pack.BundledPacks

/**
 * A language the app knows (#476). [id] is its BCP 47 tag ("en", later "pt-BR", "sr-Latn"), never
 * a layout's label: it names the language's dictionaries, its learned words
 * (files/userdict/<id>.txt), its personal model and its settings, so it never changes.
 */
data class KnownLanguage(
    val id: String,
    /** Its name in itself ("Русский"). */
    val nativeName: String,
    /** Its name in English ("Russian"), as the settings show it. */
    val englishName: String,
    val rules: LanguageRules = LanguageRules.DEFAULT,
)

/**
 * The one list of the languages the app knows (#476), for the dictionaries, the settings and the
 * rules of text, instead of a list of its own in each.
 */
object KnownLanguages {
    /** The ids of the languages bundled with the app, each with its manifest and dictionary, in the order the settings list them. */
    private val BUNDLED_IDS = listOf("en", "ru", "he")

    /** The languages bundled with the app: names and rules from their manifests ([BundledPacks]), read once. */
    val bundled: List<KnownLanguage> = BUNDLED_IDS.map { id ->
        val manifest = BundledPacks.manifest(id)
        KnownLanguage(manifest.id, manifest.name, manifest.englishName, manifest.rules)
    }

    /** The [KnownLanguage.id]s of [bundled], in order. */
    val ids: List<String> = bundled.map { it.id }

    fun byId(id: String): KnownLanguage? = bundled.firstOrNull { it.id == id }

    /**
     * The marks written inside a word in any known language ([LanguageRules.wordMarks]). Text in a
     * field may be in any of them whatever layout is on, so words are read with all of them.
     */
    val wordMarks: String = bundled.flatMap { it.rules.wordMarks.asIterable() }.distinct().joinToString("")
}
