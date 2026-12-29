package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.LetterPlaces
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import com.github.dm17ryk.smartaikeyboard.engine.RudeWords
import com.github.dm17ryk.smartaikeyboard.engine.TouchedPage
import com.github.dm17ryk.smartaikeyboard.engine.WrongLetters
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * The word lists of the languages that are on but not on the screen, for the offer of a word typed on the
 * wrong letters ([WrongLetters], #908). Only the keyboard's own checked copy of a list is mapped, off the
 * heap: a language not used yet in this install, or whose list had to be read into memory, takes no part,
 * so no list is copied or loaded for an offer. The words the user taught the keyboard in that language count
 * too ([learned], #982). All calls but [asked] and [redrawn] are blocking: off the main thread.
 *
 * Words of downloaded languages take no part yet: a pack (#965) brings its list as text, which is read into the
 * heap whole, too much to hold for an offer. Once such a list can be mapped as well, [open] is the place for it.
 *
 * [keysOf]: a language's letter keys as drawn now, asked on the main thread.
 */
internal class WrongLetterLists(
    private val context: Context,
    private val keysOf: (KeyboardLanguage) -> CorrectorRepository.Keys,
    private val learned: (String) -> LearnedWords?,
) {
    private class Words(val lexicon: Lexicon, val rude: RudeWords)
    private val words = ConcurrentHashMap<String, Words>()
    /** When a language without a list was last looked for: its copy is made once the user switches to it. */
    private val missed = ConcurrentHashMap<String, Long>()

    /** What an offer for a word typed in [here] needs of the [languages] that are on, read on the main thread. */
    class Asked(val here: Letters, val others: List<Pair<String, Letters>>)

    /** Where a page's letters are: on a computer keyboard, and on the phone. */
    class Letters(val places: LetterPlaces, val touched: TouchedPage)

    fun asked(here: KeyboardLanguage, languages: List<KeyboardLanguage>): Asked? {
        val others = languages.filter { it.id != here.id }.map { it.id to letters(it) }
        return if (others.isEmpty()) null else Asked(letters(here), others)
    }

    /** The pages of [asked] whose word lists can be looked in now. */
    fun pages(asked: Asked): List<WrongLetters.Page> = asked.others.mapNotNull { (lang, letters) ->
        (words[lang] ?: open(lang))?.let { WrongLetters.Page(lang, letters.places, it.lexicon, it.rude, letters.touched, learned(lang)) }
    }

    private fun open(lang: String): Words? {
        val now = SystemClock.elapsedRealtime()
        missed[lang]?.let { if (now - it < RETRY_MS) return null }
        val found = try {
            LexiconCopies(File(context.noBackupFilesDir, "lexicons"), installStamp(context)).checkedCopy(lang)?.let { file ->
                val source = BuiltInLanguages.source(context.assets, lang)
                // Checked whole by the keyboard before it was marked so ([LexiconCopies.checkedCopy]).
                val lexicon = LexiconFile.open(LexiconFile.map(file), Languages.misspellings(source).words, checkBody = false)
                Words(lexicon, Languages.rudeWords(source))
            }
        } catch (e: IOException) {
            Log.w(TAG, "no word list of $lang for words on the wrong letters", e)
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "no word list of $lang for words on the wrong letters", e)
            null
        }
        if (found == null) missed[lang] = now else words[lang] = found
        return found
    }

    private val letters = HashMap<String, Pair<KeyboardLanguage, Letters>>()

    private fun letters(language: KeyboardLanguage): Letters {
        letters[language.id]?.let { (of, letters) -> if (of === language) return letters }
        val keys = keysOf(language)
        val made = Letters(
            LetterPlaces.of(language.id, language.spec.letterRows.map { row -> row.keys.map { it.label } }),
            TouchedPage(keys.letterRows, keys.shiftKey, keys.standardKeysAcross, keys.rowStretch),
        )
        letters[language.id] = language to made
        return made
    }

    /** The letter page was built again, maybe with other keys (large keys, no number row): they are asked for again. */
    fun redrawn() = letters.clear()

    private companion object {
        const val TAG = "WrongLetterLists"
        const val RETRY_MS = 5_000L
    }
}
