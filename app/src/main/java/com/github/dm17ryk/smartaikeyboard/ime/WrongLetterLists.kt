package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.LetterPlaces
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import com.github.dm17ryk.smartaikeyboard.engine.WrongLetters
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * The word lists of the languages that are on but not on the screen, for the offer of a word typed on the
 * wrong letters ([WrongLetters], #908). Only the keyboard's own checked copy of a list is mapped, off the
 * heap: a language not used yet in this install, or whose list had to be read into memory, takes no part,
 * so nothing is copied or loaded for an offer. All calls but [asked] are blocking: off the main thread.
 */
internal class WrongLetterLists(private val context: Context) {
    private val pages = ConcurrentHashMap<String, WrongLetters.Page>()
    /** When a language without a list was last looked for: its copy is made once the user switches to it. */
    private val missed = ConcurrentHashMap<String, Long>()

    /** What an offer for a word typed in [here] needs of the [languages] that are on, read on the main thread. */
    class Asked(val here: LetterPlaces, val others: List<Pair<String, LetterPlaces>>)

    fun asked(here: KeyboardLanguage, languages: List<KeyboardLanguage>): Asked? {
        val others = languages.filter { it.id != here.id }.map { it.id to places(it) }
        return if (others.isEmpty()) null else Asked(places(here), others)
    }

    /** The pages of [asked] whose word lists can be looked in now. */
    fun pages(asked: Asked): List<WrongLetters.Page> = asked.others.mapNotNull { (lang, places) ->
        val known = pages[lang]
        when {
            known != null && known.places === places -> known
            known != null -> WrongLetters.Page(lang, places, known.lexicon, known.rude).also { pages[lang] = it }
            else -> open(lang, places)
        }
    }

    private fun open(lang: String, places: LetterPlaces): WrongLetters.Page? {
        val now = SystemClock.elapsedRealtime()
        missed[lang]?.let { if (now - it < RETRY_MS) return null }
        val page = try {
            LexiconCopies(File(context.noBackupFilesDir, "lexicons"), installStamp(context)).checkedCopy(lang)?.let { file ->
                val source = BuiltInLanguages.source(context.assets, lang)
                // Checked whole by the keyboard before it was marked so ([LexiconCopies.checkedCopy]).
                val lexicon = LexiconFile.open(LexiconFile.map(file), Languages.misspellings(source).words, checkBody = false)
                WrongLetters.Page(lang, places, lexicon, Languages.rudeWords(source))
            }
        } catch (e: IOException) {
            Log.w(TAG, "no word list of $lang for words on the wrong letters", e)
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "no word list of $lang for words on the wrong letters", e)
            null
        }
        if (page == null) missed[lang] = now else pages[lang] = page
        return page
    }

    private val places = HashMap<String, Pair<KeyboardLanguage, LetterPlaces>>()

    private fun places(language: KeyboardLanguage): LetterPlaces {
        places[language.id]?.let { (of, places) -> if (of === language) return places }
        val made = LetterPlaces.of(language.id, language.spec.letterRows.map { row -> row.keys.map { it.label } })
        places[language.id] = language to made
        return made
    }

    private companion object {
        const val TAG = "WrongLetterLists"
        const val RETRY_MS = 5_000L
    }
}
