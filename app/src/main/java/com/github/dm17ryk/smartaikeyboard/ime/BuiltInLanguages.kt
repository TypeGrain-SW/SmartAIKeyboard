package com.github.dm17ryk.smartaikeyboard.ime

import android.content.res.AssetManager
import com.github.dm17ryk.smartaikeyboard.engine.AssetSource
import com.github.dm17ryk.smartaikeyboard.engine.LanguageSource

/** The languages bundled with the app (#476): each read from the app's assets through an [AssetSource]. */
object BuiltInLanguages {
    /** The source of [lang]; a language without assets reads as one with no files. */
    fun source(assets: AssetManager, lang: String): LanguageSource =
        AssetSource(lang, list = { folder -> assets.list(folder) }, openAsset = { path -> assets.open(path) })
}
