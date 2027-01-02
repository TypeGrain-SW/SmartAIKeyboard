package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.util.Log
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.pack.BundledPacks
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.layout.CurrencyKey
import com.github.dm17ryk.smartaikeyboard.layout.KeySpec
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
import com.github.dm17ryk.smartaikeyboard.layout.ScriptMarks
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs

/**
 * A language on the keyboard with the layout it is typed on: the language's [id], the sign on its key
 * ([label], "En"), its name and its letter page.
 */
data class KeyboardLanguage(
    val label: String,
    val name: String,
    /** The compiled layout (res/xml); 0 for a layout read from a file. [spec] is the page either way. */
    val resId: Int,
    /**
     * The language's id ("en"; BCP 47, so later "pt-BR" and "sr-Latn"), as the dictionaries, the
     * learned words (files/userdict/<id>.txt) and the settings key it (#476): never derived from the [label].
     */
    val id: String,
    /** The layout's id ("qwerty", "azerty"), as the settings and the packs' manifests name it. */
    val layout: String,
    /** The letter page, read once: a pack that goes away meanwhile takes no keys from a keyboard in use. */
    val spec: KeyboardSpec,
    /** The layout's own name ("QWERTY"), for the settings; null when it has none but the language's. */
    val layoutName: String? = null,
    /** The other languages typed on this page, in the user's order (#981): [KeyboardLanguages.pages]. The page goes by this one. */
    val shares: List<KeyboardLanguage> = emptyList(),
) {
    fun nameOrLabel(): String = name.ifBlank { label }

    /** This language and those that share its page. */
    val all: List<KeyboardLanguage> get() = listOf(this) + shares

    /** The letters typed on this page, on a key or its long press: lower-case code points. */
    fun letters(): Set<Int> = spec.rows.flatMap { it.keys }.flatMap { listOf(it.label) + it.options }
        .filter { it.isNotEmpty() && it.codePointCount(0, it.length) == 1 }
        .map { it.lowercase().codePointAt(0) }.filterTo(HashSet(), Character::isLetter)

    /** Whether the language [id] is typed on this page. */
    fun types(id: String?): Boolean = this.id == id || shares.any { it.id == id }

    companion object {
        /**
         * The languages of [pages] in the order they are kept ready in (#976), the page at [current] first: with it those
         * that share it, as each word is read in them too (#980), then the own language of each other page, for the next
         * switch, then those that share one of these (#979).
         */
        fun readyOrder(pages: List<KeyboardLanguage>, current: Int): List<String> {
            val order = pages.drop(current) + pages.take(current)
            return (order.take(1).flatMap { it.all } + order + order.flatMap { it.shares }).map { it.id }.distinct()
        }

        /** The languages bundled with the app, each with its own compiled layout and that layout's id. */
        private val BUNDLED = listOf(
            Bundled("en", "qwerty", "QWERTY", R.xml.layout_en_qwerty),
            Bundled("he", "hebrew", null, R.xml.layout_he_hebrew),
            Bundled("ru", "jcuken-ru", "ЙЦУКЕН", R.xml.layout_ru_jcuken),
        )

        private class Bundled(val id: String, val layout: String, val layoutName: String?, val resId: Int)

        /** The ids of the bundled languages, in the order the language key goes through them until the user sets one. */
        val BUNDLED_IDS: List<String> = BUNDLED.map { it.id }

        /** Every bundled language on its own layout, whatever the user turned on ([KeyboardLanguages.enabled]). */
        fun all(context: Context): List<KeyboardLanguage> = BUNDLED.map {
            val spec = KeyboardLoader.load(context, it.resId)
            KeyboardLanguage(spec.label, spec.name, it.resId, it.id, it.layout, spec, it.layoutName)
        }
    }
}

/** A language this phone can type, as the settings list it. */
data class LanguageChoice(
    val id: String,
    /** Its name in itself, and in English. */
    val name: String,
    val englishName: String,
    val on: Boolean,
    /** The layout it is typed on: its id and its own name ([KeyboardLanguage.layoutName]). */
    val layout: String,
    val layoutName: String?,
    /** Whether it has words, for correction and suggestions; false: only its keys. */
    val dictionary: Boolean,
)

/**
 * Which languages are on, their order and the layout of each (#476, #56), kept in [TypingPrefs] by the
 * languages' ids. Nothing stored: the bundled languages, all on, on their own layouts.
 *
 * What is stored may name a language or a layout this phone does not have (a backup from another phone,
 * a pack removed or broken). Such a language is left out and such a layout gives way to the language's
 * usual one, without a change to what is stored, and the keyboard always has at least one language.
 */
class KeyboardLanguages(
    private val context: Context,
    /** The installed language packs (#945). */
    private val packs: () -> List<PackSource> = { LanguagePacks.store(context).installed() },
) {
    private val prefs = TypingPrefs(context)

    /** A language on this phone: its manifest, and where its layouts are: the app's own, a pack, or both. */
    private class Found(val manifest: LanguageManifest, val bundled: KeyboardLanguage?, val pack: PackSource?) {
        val usualLayout: String? =
            bundled?.layout ?: manifest.defaultLayout ?: manifest.layouts.firstOrNull() ?: LATIN_LAYOUTS.first().takeIf { latin }

        /** The ids of its layouts, the usual one first. */
        val layouts: List<String> =
            (listOfNotNull(usualLayout) + manifest.layouts + (if (latin) LATIN_LAYOUTS else emptyList())).distinct()

        private val latin: Boolean get() = manifest.script == "Latn"
    }

    private fun found(): List<Found> {
        val installed = packs().associateBy { it.id }
        val bundled = KeyboardLanguage.all(context)
        return bundled.map { Found(installed[it.id]?.manifest ?: bundledManifest(it.id), it, installed[it.id]) } +
            installed.values.filter { pack -> bundled.none { it.id == pack.id } }.map { Found(it.manifest, null, it) }
    }

    /** What is stored now, and the packs that are here: when it is equal to what it was, [enabled] and [pages] give the same. */
    fun stored(): List<Any?> = listOf(prefs.languages, prefs.languageLayouts, packs().map { it.id to it.stamp }, prefs.sharedPage) +
        listOfNotNull(phoneZero())

    /** The digits of the phone's own Arabic ([ScriptMarks.phoneZero]), for the Arabic page. */
    private fun phoneZero(): Char? = ScriptMarks.phoneZero(CurrencyKey.phoneLocales(context))

    /**
     * The letter pages of the keyboard, in the order of the language key (#981). Never empty. Each has on its long
     * presses the letters of every language that is on and written in the same script, its own first. Languages
     * with the same letters on the same keys are one page: it stands where the first of them does and goes by it.
     * With the setting off, each language has its own page and only its own letters.
     */
    fun pages(): List<KeyboardLanguage> {
        val found = found()
        val on = enabled(found)
        if (!prefs.sharedPage || on.size < 2) return on
        val manifests = found.associate { it.manifest.id to it.manifest }
        fun script(language: KeyboardLanguage) = manifests.getValue(language.id).script
        val pages = ArrayList<KeyboardLanguage>()
        for (language in on) {
            if (pages.any { it.types(language.id) }) continue
            val alike = on.filter { it.id != language.id && script(it) != null && script(it) == script(language) }
            val letters = alike.map { SharedPage.Letters(it.spec, manifests.getValue(it.id).longPress) }
            pages += language.copy(
                spec = SharedPage.withLettersOf(language.spec, letters),
                shares = alike.filter { SharedPage.sameKeys(it.spec, language.spec) },
            )
        }
        return pages
    }

    /** Whether two languages that are on have the same script, so that [sharedPage] makes a difference. */
    fun canShare(): Boolean {
        val scripts = found().associate { it.manifest.id to it.manifest.script }
        return enabled().mapNotNull { scripts[it.id] }.groupingBy { it }.eachCount().any { it.value > 1 }
    }

    /** One page for languages with the same letters (#981), on by default. */
    var sharedPage: Boolean by prefs::sharedPage

    /** The languages that are on, in the user's order. Never empty. The keyboard shows them on its [pages]. */
    fun enabled(): List<KeyboardLanguage> = enabled(found())

    private fun enabled(found: List<Found>): List<KeyboardLanguage> {
        val layouts = storedLayouts()
        val on = storedIds().mapNotNull { id -> found.firstOrNull { it.manifest.id == id }?.let { onLayout(it, layouts[id]) } }
        // None of the stored ones is here: the first bundled language, whose layout is compiled into the app.
        return on.ifEmpty { listOf(found.firstNotNullOf { onLayout(it, layouts[it.manifest.id]) }) }
    }

    /** Every language this phone can type: those on in their order, then the others. */
    fun available(): List<LanguageChoice> {
        val found = found()
        val layouts = storedLayouts()
        val on = enabled(found)
        val off = found.filter { f -> on.none { it.id == f.manifest.id } }.mapNotNull { onLayout(it, layouts[it.manifest.id]) }
        return (on + off).map { language ->
            val f = found.first { it.manifest.id == language.id }
            LanguageChoice(
                language.id, language.nameOrLabel(), f.manifest.englishName, language in on, language.layout, language.layoutName,
                dictionary = f.bundled != null || LanguageManifest.fileOf(LanguageEntry.WORDS) in f.manifest.files,
            )
        }
    }

    /** The language [id] on each layout it can take, its usual one first; empty for a language that is not on this phone. */
    fun layouts(id: String): List<KeyboardLanguage> {
        val language = found().firstOrNull { it.manifest.id == id } ?: return emptyList()
        return language.layouts.mapNotNull { page(language, it) }
    }

    /**
     * Turns the language [id] on (last in the order) or off. False when it cannot be: it is not on this
     * phone, or it is the only one on.
     */
    fun setOn(id: String, on: Boolean): Boolean {
        val found = found()
        val shown = enabled(found).map { it.id }
        if (on == (id in shown)) return true
        if (on) {
            if (found.none { it.manifest.id == id && onLayout(it, null) != null }) return false
            // Stored but not shown before (its pack was away): it keeps no old place.
            store(shown + id)
        } else {
            if (shown.size == 1) return false
            store(shown - id)
        }
        return true
    }

    /** Puts the languages that are on in the order of [ids]; one that [ids] leaves out goes after them, still on. */
    fun setOrder(ids: List<String>) {
        val shown = enabled().map { it.id }
        store(ids.filter { it in shown }.distinct() + shown.filter { it !in ids })
    }

    /** Types the language [id] on [layout], on or off. False when it does not have that layout on this phone. */
    fun setLayout(id: String, layout: String): Boolean {
        val language = found().firstOrNull { it.manifest.id == id } ?: return false
        if (layout !in language.layouts || page(language, layout) == null) return false
        prefs.languageLayouts = (storedLayouts() + (id to layout)).entries.joinToString(",") { "${it.key}=${it.value}" }
        return true
    }

    /** Whether the language of [pack] has keys: a layout of its own that can be read, or one of the app's. */
    fun canType(pack: PackSource): Boolean =
        pack.id in KeyboardLanguage.BUNDLED_IDS || onLayout(Found(pack.manifest, null, pack), null) != null

    /** Stores [shown] as the languages on, and after them those stored that this phone cannot show now: they may come back. */
    private fun store(shown: List<String>) {
        val here = found().filter { onLayout(it, null) != null }.map { it.manifest.id }
        prefs.languages = (shown + storedIds().filter { it !in here && it !in shown }).joinToString(",")
    }

    private fun storedIds(): List<String> =
        prefs.languages?.split(',')?.filter(LanguageManifest::isLanguageId)?.distinct() ?: KeyboardLanguage.BUNDLED_IDS

    /** The layouts picked, by language; a pair that is not one is skipped. */
    private fun storedLayouts(): Map<String, String> = prefs.languageLayouts.orEmpty().split(',').mapNotNull { pair ->
        val id = pair.substringBefore('=')
        val layout = pair.substringAfter('=', "")
        if (LanguageManifest.isLanguageId(id) && layout.isNotEmpty()) id to layout else null
    }.toMap()

    /** [language] on the layout [picked], else on its usual one, else on any it has; null when it has none that can be read. */
    private fun onLayout(language: Found, picked: String?): KeyboardLanguage? {
        val order = (listOfNotNull(picked?.takeIf { it in language.layouts }) + language.layouts).distinct()
        return order.firstNotNullOfOrNull { page(language, it) }
    }

    /** [language] on [layout]: the pack's own file first, then the app's compiled layout, then the Latin ones; null when none can be read. */
    private fun page(language: Found, layout: String): KeyboardLanguage? {
        language.pack?.let { pack -> read(language, layout) { pack.openLayout(layout) }?.let { return it } }
        language.bundled?.takeIf { it.layout == layout }?.let { return it }
        if (layout !in LATIN_LAYOUTS) return null
        return read(language, layout) { context.assets.open("$LAYOUTS_DIR/$layout.xml") }
    }

    private fun read(language: Found, layout: String, open: () -> java.io.InputStream?): KeyboardLanguage? {
        val manifest = language.manifest
        val page = try {
            open()?.use { KeyboardLoader.load(it) } ?: return null
        } catch (e: Exception) {
            // Whatever is wrong with a file from outside the app, the keyboard goes on without it.
            Log.w(TAG, "the layout $layout of ${manifest.id} is left out", e)
            return null
        }
        if (!isLetterPage(page)) {
            Log.w(TAG, "the layout $layout of ${manifest.id} is no letter page")
            return null
        }
        val label = manifest.id.substringBefore('-').replaceFirstChar(Char::uppercaseChar)
        val spec = withLongPress(page, manifest.longPress).copy(lang = manifest.id, label = label, name = manifest.name)
            .let { if (ScriptMarks.of(manifest.id) == null) it else ScriptMarks.withDigitsFrom(phoneZero(), it) }
        // A pack may name its layout file as the language: that says nothing about the layout.
        val layoutName = page.name.takeIf { it.isNotBlank() && it != manifest.name }
        return KeyboardLanguage(label, manifest.name, resId = 0, id = manifest.id, layout = layout, spec = spec, layoutName = layoutName)
    }

    companion object {
        private const val TAG = "KeyboardLanguages"

        /** The layouts any language in Latin letters can take (#56): assets/layouts/<id>.xml. */
        val LATIN_LAYOUTS: List<String> = listOf("qwerty", "qwertz", "azerty", "colemak", "dvorak")
        const val LAYOUTS_DIR = "layouts"

        /** The bundled manifests, each parsed once. */
        private val manifests = java.util.concurrent.ConcurrentHashMap<String, LanguageManifest>()
        private fun bundledManifest(id: String): LanguageManifest = manifests.getOrPut(id) { BundledPacks.manifest(id) }

        /** A digit row and then rows of letters, as the keyboard draws and measures a letter page ([KeyboardSpec.letterRows]). */
        internal fun isLetterPage(page: KeyboardSpec): Boolean {
            fun isLetter(key: KeySpec) = key.label.length == 1 && key.label[0].isLetter()
            return page.rows.size > 1 && page.rows.first().keys.none(::isLetter) &&
                page.letterRows.any { row -> row.keys.any(::isLetter) } &&
                page.rows.all { row -> row.keys.all { it.special == null } }
        }

        /**
         * [page] with the language's own letters ([LanguageManifest.longPress]) on the long presses, after
         * what the layout has there, so the corner of a key keeps its sign. A letter with a key of its own is left out.
         */
        internal fun withLongPress(page: KeyboardSpec, letters: Map<String, String>): KeyboardSpec {
            if (letters.isEmpty()) return page
            val keys = page.rows.flatMap { row -> row.keys.map { it.label } }.toSet()
            return page.copy(rows = page.rows.map { row ->
                row.copy(keys = row.keys.map { key ->
                    val more = KeySpec.parseOptions(letters[key.label]).filter { it !in keys }
                    // The space at the end keeps one option of two characters one option (KeySpec.parseOptions).
                    if (more.isEmpty()) key else key.copy(longPress = (key.options + more).distinct().joinToString(" ", postfix = " "))
                })
            })
        }
    }
}
