package com.github.dm17ryk.smartaikeyboard.ime

import android.content.res.AssetManager
import com.github.dm17ryk.smartaikeyboard.engine.AssetSource
import com.github.dm17ryk.smartaikeyboard.engine.LanguageSource
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile

/** The languages bundled with the app (#476): each read from the app's assets through an [AssetSource]. */
object BuiltInLanguages {
    /**
     * The source of [lang]; a language without assets reads as one with no files. With [copies]
     * (noBackupFilesDir/lexicons in the app), its compiled word list is mapped from a copy there
     * ([LexiconCopies], #644); without them the file is read from the APK into the heap (#698).
     */
    internal fun source(assets: AssetManager, lang: String, copies: LexiconCopies? = null): LanguageSource =
        AssetSource(
            lang, list = { folder -> assets.list(folder) }, openAsset = { path -> assets.open(path) },
            mapAsset = copies?.let { c -> { path: String -> c.map(path) { assets.open(path) } } },
            // An asset's stream, before any read, gives its whole length (its size in the APK,
            // inflated): AssetManager.AssetInputStream.available(). Only a cap on the array
            // LexiconFile.read makes, so a length that is off cannot refuse a good file.
            assetLength = { stream -> stream.available().toLong() },
        )

    /** The compiled word lists the app bundles: their file names (`ru.lex`), each copied out when its language loads. */
    fun compiledLists(assets: AssetManager): List<String> =
        assets.list(DICT).orEmpty().filter { it.endsWith(".${LexiconFile.EXTENSION}") }

    private const val DICT = "dict"
}
