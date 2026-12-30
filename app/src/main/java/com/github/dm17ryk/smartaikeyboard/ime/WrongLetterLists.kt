package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.LetterPlaces
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import com.github.dm17ryk.smartaikeyboard.engine.RudeWords
import com.github.dm17ryk.smartaikeyboard.engine.SharedLetters
import com.github.dm17ryk.smartaikeyboard.engine.TouchedPage
import com.github.dm17ryk.smartaikeyboard.engine.WordLanguage
import com.github.dm17ryk.smartaikeyboard.engine.WrongLetters
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * The word lists of the languages that are on but not on the screen, for the offer of a word typed on the
 * wrong letters ([WrongLetters], #908). Only the keyboard's own checked copy of a list is mapped, off the
 * heap, or that of an installed pack once it is compiled (#993): a language not used yet in this install, or
 * whose list had to be read into memory, takes no part, so no list is copied, compiled or loaded for an offer.
 * The words the user taught the keyboard in that language count too ([learned], #982). All calls but [asked],
 * [languages] and [redrawn] are blocking: off the main thread.
 *
 * [keysOf]: a language's letter keys as drawn now, asked on the main thread.
 */
internal class WrongLetterLists(
    private val context: Context,
    private val keysOf: (KeyboardLanguage) -> CorrectorRepository.Keys,
    private val learned: (String) -> LearnedWords?,
    /** The installed language packs. */
    private val packs: () -> List<PackSource> = { LanguagePacks.store(context).installed() },
) {
    /** [stamp]: of the pack the words are from ([PackSource.stamp]), "" for the app's own. */
    private class Words(val stamp: String, val lexicon: Lexicon, val rude: RudeWords)
    private val words = ConcurrentHashMap<String, Words>()
    /** When a language without a list was last looked for: its copy is made once the user switches to it. */
    private val missed = ConcurrentHashMap<String, Long>()

    /** What an offer for a word typed on the page [here] needs of the languages of the other [pages], read on the main thread. */
    class Asked(val here: Letters, val others: List<Pair<String, Letters>>)

    /** Where a page's letters are: on a computer keyboard, and on the phone. */
    class Letters(val places: LetterPlaces, val touched: TouchedPage)

    fun asked(here: KeyboardLanguage, pages: List<KeyboardLanguage>): Asked? {
        val others = pages.filter { it.id != here.id }.flatMap { it.all }.map { it.id to letters(it) }
        return if (others.isEmpty()) null else Asked(letters(here), others)
    }

    /**
     * The languages that are on, seen from the page [here] with its [corrector], to tell the language of each word (#978).
     * On the main thread: nothing is read, a language whose list no offer asked for yet ([pages]) has its letters only.
     * [loaded]: the corrector of another language while it is kept ready: its words, and what the user taught it (#979).
     */
    fun languages(here: KeyboardLanguage, pages: List<KeyboardLanguage>, corrector: Corrector, loaded: (String) -> Corrector? = { null }): WordLanguage? {
        val others = here.shares + pages.filter { it.id != here.id }.flatMap { it.all }
        if (others.isEmpty()) return null
        fun page(language: KeyboardLanguage, c: Corrector?) = letters(language).let {
            WordLanguage.Page(
                language.id, it.places, it.touched, words[language.id]?.lexicon,
                holds = { word -> c != null && (c.logProbOf(word) != null || !c.mayLearn(word)) }, taught = { word -> c?.isOwnWord(word) == true },
            )
        }
        return WordLanguage(page(here, corrector), others.map { page(it, loaded(it.id)) }, corrector::logProbOf)
    }

    /**
     * The languages with the letters of the page [here] that are kept ready ([loaded]), after its own [corrector] (#980); null
     * when there are none. Those with a page of their own (Ukrainian beside Russian) take part too. On the main thread.
     */
    fun shared(here: KeyboardLanguage, pages: List<KeyboardLanguage>, corrector: Corrector, loaded: (String) -> Corrector?): SharedLetters? {
        val others = pages.filter { it.id != here.id }
        if (here.shares.isEmpty() && others.isEmpty()) return null
        val places = letters(here).places
        fun parts(of: List<KeyboardLanguage>, ownPage: Boolean) = of.mapNotNull { l ->
            loaded(l.id)?.takeIf { it.hasDictionary }?.let { SharedLetters.Part(l.id, it, ownPage, places::has) }
        }
        val parts = parts(here.shares, ownPage = false) + parts(others.filter { letters(it).places.hasLettersOf(places) }.flatMap { it.all }, ownPage = true)
        // The finger is on this page: a slip is judged by its keys, also when the language has them elsewhere (QWERTZ, AZERTY).
        // The page of that language puts its own back when the user switches to it ([CorrectorRepository.request]).
        parts.forEach { it.corrector.useGeometry(corrector.keyGeometry) }
        return if (parts.isEmpty()) null else SharedLetters(listOf(SharedLetters.Part(here.id, corrector)) + parts)
    }

    /** The pages of [asked] whose word lists can be looked in now. */
    fun pages(asked: Asked): List<WrongLetters.Page> = packs().let { packs ->
        asked.others.mapNotNull { (lang, letters) ->
            val pack = LanguageSources.pack(packs, lang)
            (words[lang]?.takeIf { it.stamp == pack?.stamp.orEmpty() } ?: open(lang, pack))
                ?.let { WrongLetters.Page(lang, letters.places, it.lexicon, it.rude, letters.touched, learned(lang)) }
        }
    }

    private val packLexicons by lazy { LanguagePacks.lexicons(context) }

    private fun open(lang: String, pack: PackSource?): Words? {
        val now = SystemClock.elapsedRealtime()
        missed[lang]?.let { if (now - it < RETRY_MS) return null }
        val found = try {
            if (pack != null) packLexicons.ready(pack)?.let { Words(pack.stamp, it, Languages.rudeWords(pack)) }
            else LexiconCopies(File(context.noBackupFilesDir, "lexicons"), installStamp(context)).checkedCopy(lang)?.let { file ->
                val source = BuiltInLanguages.source(context.assets, lang)
                // Checked whole by the keyboard before it was marked so ([LexiconCopies.checkedCopy]).
                val lexicon = LexiconFile.open(LexiconFile.map(file), Languages.misspellings(source).leftOut, checkBody = false)
                Words("", lexicon, Languages.rudeWords(source))
            }
        } catch (e: IOException) {
            Log.w(TAG, "no word list of $lang for words on the wrong letters", e)
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "no word list of $lang for words on the wrong letters", e)
            null
        }
        if (found == null) { missed[lang] = now; words.remove(lang) } else words[lang] = found
        return found
    }

    private val letters = HashMap<String, Pair<KeyboardLanguage, Letters>>()

    private fun letters(language: KeyboardLanguage): Letters {
        letters[language.id]?.let { (of, letters) -> if (of === language) return letters }
        val keys = keysOf(language)
        val made = Letters(
            LetterPlaces.of(language.id, language.spec.letterRows.map { row -> row.keys.map { it.label } }),
            TouchedPage(keys.letterRows, keys.shiftKey, keys.standardKeysAcross, keys.rowStretch, keys.tablet),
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
