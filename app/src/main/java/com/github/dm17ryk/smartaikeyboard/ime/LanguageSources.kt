package com.github.dm17ryk.smartaikeyboard.ime

import android.content.res.AssetManager
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageSource
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource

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