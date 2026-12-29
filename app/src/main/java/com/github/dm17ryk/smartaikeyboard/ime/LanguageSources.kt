package com.github.dm17ryk.smartaikeyboard.ime

import android.content.res.AssetManager
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageSource
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import java.util.concurrent.ConcurrentHashMap

/** Where the words and the other files of a language are read from (#965): its installed pack, else the app's assets. */
internal object LanguageSources {
    /**
     * The pack of [packs] that [lang] is read from; null when it is read from the app's assets. A pack of a
     * language bundled with the app takes the place of the app's files only when it brings words itself.
     */
    fun pack(packs: List<PackSource>, lang: String): PackSource? =
        packs.firstOrNull { it.id == lang }?.takeIf { hasWords(it) || lang !in KeyboardLanguage.BUNDLED_IDS }

    /** Whether [pack] lists a word list; one that does not is typed as a layout that learns the user's words. */
    fun hasWords(pack: PackSource): Boolean = LanguageManifest.fileOf(LanguageEntry.WORDS) in pack.manifest.files

    fun source(assets: AssetManager, packs: List<PackSource>, lang: String): LanguageSource =
        pack(packs, lang) ?: BuiltInLanguages.source(assets, lang)
}

/**
 * What was read from a small file of each language, kept while the language is read from the same files (#965).
 * Any thread may ask. A read that began before a pack changed may end after it: its result carries the
 * [PackSource.stamp] of the old files, so the next one to ask reads the new ones.
 */
internal class LanguageCache<T : Any>(
    private val packs: () -> List<PackSource>,
    private val bundled: (lang: String) -> LanguageSource,
    private val read: (lang: String, source: LanguageSource) -> T,
) {
    private class Kept<T>(val stamp: String, val value: T)

    private val kept = ConcurrentHashMap<String, Kept<T>>()

    operator fun get(lang: String): T {
        val pack = LanguageSources.pack(packs(), lang)
        val stamp = pack?.stamp.orEmpty()
        kept[lang]?.takeIf { it.stamp == stamp }?.let { return it.value }
        return read(lang, pack ?: bundled(lang)).also { kept[lang] = Kept(stamp, it) }
    }

    fun clear() = kept.clear()
}
