package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.LanguageSource
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import com.github.dm17ryk.smartaikeyboard.engine.NameRules
import java.io.File
import java.io.IOException

/**
 * The dictionary's say on names for the Learned words page (#811), without building a corrector: the keyboard's
 * own copy of the word list, mapped as it is, and the language's names. Blocking: read off the main thread.
 */
internal object NameDictionaries {

    /**
     * The rules of [lang], or null when the keyboard has made no checked copy of its word list in this install
     * (it has not been used yet, or reads the APK's file into the heap): the page then takes every name as no
     * ordinary word. Nothing is copied or built for the page.
     */
    fun open(context: Context, lang: String): NameRules? {
        val copies = LexiconCopies(File(context.noBackupFilesDir, "lexicons"), installStamp(context))
        val file = copies.checkedCopy(lang) ?: return null
        return open(file, BuiltInLanguages.source(context.assets, lang))
    }

    /** The rules from the copy [file] of [source]'s word list; null when it cannot be read. */
    fun open(file: File, source: LanguageSource): NameRules? = try {
        val misspellings = Languages.misspellings(source)
        // Checked whole by the keyboard before it was marked so ([LexiconCopies.checkedCopy]).
        val lexicon = LexiconFile.open(LexiconFile.map(file), misspellings.leftOut, checkBody = false)
        NameRules(lexicon, Languages.properNouns(source), Casing.of(source.id))
    } catch (e: IOException) {
        null
    } catch (e: RuntimeException) {
        null
    }
}
