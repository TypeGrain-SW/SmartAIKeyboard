package com.github.dm17ryk.smartaikeyboard.ime

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.github.dm17ryk.smartaikeyboard.engine.Abbreviations
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.KeyGeometry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageSource
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFormatException
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.SpellingSlips
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import com.github.dm17ryk.smartaikeyboard.packs.PackLexicons
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Loads the corrector of the active language in the background (dictionary, word pairs and the other
 * files from the app's assets or its installed pack, [LanguageSources]; letter model trained on the
 * dictionary). The language in use is kept in memory, and, when the heap has room for it, the one used just before it ([spare]) too, so
 * switching back is instant (#625).
 * What the keyboard learned about the user (a [LearnedWords] list and a [PersonalModel] per language)
 * comes from the one owner of it ([PersonalData], #736), which keeps it in the personal store and saves
 * what changed on its own thread; the settings pages change the same objects.
 */
class CorrectorRepository(
    private val context: Context,
    /** How many bytes the heap can still grow by now ([heapHeadroom]); tests pass their own. */
    private val freeHeap: () -> Long = ::heapHeadroom,
    /** The one owner of what was learned (#736), which loads, saves and deletes it on its own thread. */
    private val personalData: () -> PersonalData = { PersonalData.of(context) },
    /** The installed language packs (#965). */
    private val packs: () -> List<PackSource> = { LanguagePacks.store(context).installed() },
) {

    /** Loads and saves, in order. Saves queued before [shutdown] are still written. */
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "corrector-loader") }
    private val main = Handler(Looper.getMainLooper())
    /** Set by [shutdown]: loads still queued return at once, and nothing more is reported. */
    @Volatile private var closed = false
    private val clock: () -> Long = System::currentTimeMillis

    @Volatile private var loadedLang: String? = null
    @Volatile private var corrector: Corrector? = null
    @Volatile private var requestedLang: String? = null
    /**
     * The corrector of the language used before the one in use ([spareLang]), kept loaded so switching
     * back (ru -> en -> ru) needs no reload of several seconds, in which words went in unchecked (#625).
     * At most one: a switch to a third language lets the older one go, and so does [dropSpare]. Kept only
     * when it is safe ([maySpare]); otherwise the language left goes before the next one is built.
     * Read and written under [cacheLock].
     */
    private var spare: Corrector? = null
    private var spareLang: String? = null
    /**
     * The language of a word still open after a language switch (#964), null without one: while it is the spare, a
     * language only passed on the way (en -> he -> ru) does not take its place. Set before [request].
     */
    @Volatile var wordLanguage: String? = null
    /** A phone Android calls low-RAM keeps no spare (#625). */
    private val lowRamDevice: Boolean by lazy {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
    }
    /**
     * The copies of the compiled word lists that are mapped (#644, [BuiltInLanguages.source]): made
     * again from the APK at any time, so kept out of backups. Checked again after each update of the
     * app ([installStamp]). Made on the worker only.
     */
    private val lexiconCopies by lazy {
        LexiconCopies(File(context.noBackupFilesDir, "lexicons"), installStamp(context), onCopied = { name, bytes, ms ->
            Log.i(TAG, "copied the compiled word list ${name.substringBefore('.')}: $bytes bytes in $ms ms")
        })
    }
    /** The compiled word lists of the packs (#993). */
    private val packLexicons by lazy { LanguagePacks.lexicons(context, freeHeap) }
    /** Whether [load] cleared the copies' folder of leftovers yet: once per keyboard. */
    private var copiesCleaned = false
    /**
     * The languages whose compiled file is read into the heap (#698): those whose last load had no
     * mapped copy, and, from the first load on, those whose copy is marked failed in this install
     * ([LexiconCopies.notMapped]). Their corrector takes the file's heap ([CORRECTOR_IN_HEAP_MB]), so
     * [maySpare] counts that. Written on the worker, read on the main thread.
     */
    private val inHeap: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Called on the main thread when a language finished loading (or failed: corrector null); [ms]:
     * how long since it was requested, the time the keyboard typed without it (#285).
     */
    var onLoaded: (lang: String, corrector: Corrector?, ms: Long) -> Unit = { _, _, _ -> }

    /** Shifts every correction decision: negative = gentler, positive = bolder (the user's setting). */
    @Volatile private var strength = 0.0
    /** False: suggest from the built-in dictionary only, ignoring what was learned about the user. */
    @Volatile private var usePersonal = true
    /** False: proper nouns stay in the case typed (the user's "Capitalize names" setting, #370). */
    @Volatile private var capitalizeNames = true
    /** True: rude words are offered like any other (the user's setting for adults, #907). */
    @Volatile private var offerRude = false
    /** The stamp of the last change to the saved words seen by this keyboard; null before the first look. */
    @Volatile private var dictionaryStamp: Long? = null
    /** The user's Never suggest words (#45), for every language. */
    @Volatile var blocked: BlockedWords = BlockedWords.EMPTY
        private set

    /** The corrector for [lang] if it is ready, otherwise null (the keyboard then types plainly). */
    fun get(lang: String): Corrector? {
        // Read together: a switch (switchTo) changes both.
        synchronized(cacheLock) { return if (loadedLang == lang) corrector else null }
    }

    /**
     * The corrector of [lang] as [get] gives it, or while it is the one kept for a switch back (#625): a word
     * typed before a language switch is checked with it (#964). Null once it was let go. Not to be kept.
     */
    fun loaded(lang: String): Corrector? {
        synchronized(cacheLock) { return if (loadedLang == lang) corrector else spare?.takeIf { spareLang == lang } }
    }

    /** Applies the user's typing settings to the loaded corrector and to every one loaded later. */
    fun configure(strength: Double, usePersonal: Boolean, capitalizeNames: Boolean = true, offerRude: Boolean = false) {
        this.strength = strength
        this.usePersonal = usePersonal
        this.capitalizeNames = capitalizeNames
        this.offerRude = offerRude
        corrector?.let(::applySettings)
    }

    private fun applySettings(c: Corrector) {
        c.strength = strength
        c.usePersonal = usePersonal
        c.capitalizeNames = capitalizeNames
        c.offerRude = offerRude
        // Set after the learned words were added: a learned word the user blocked stays a word, typed as it is.
        c.blocked = blocked
    }

    /**
     * The user's Never suggest words changed (#45): the loaded corrector and every model learned so far
     * (a word typed before a language switch may still be learned into its model) follow at once.
     */
    fun block(words: BlockedWords) {
        blocked = words
        personalModels.values.forEach { it.blocked = words }
        corrector?.blocked = words
    }

    /**
     * The settings removed saved words or forgot everything ([stamp] changed): drops the loaded
     * corrector and the models learned so far, so the next [request] reads the files again.
     * Returns true when something was dropped.
     */
    fun reloadIfChanged(stamp: Long): Boolean {
        val seen = dictionaryStamp
        dictionaryStamp = stamp
        if (seen == null || seen == stamp) return false
        synchronized(cacheLock) {
            // A load reading the files now read them before this change: it must not fill the caches.
            generation++
            personalModels.clear()
            learnedWords.clear()
            learnedCapitals.clear()
            listOfNotNull(corrector, spare).forEach { old ->
                // Words still on their way to it must not bring the removed ones back.
                old.onWordLearned = { _, _, _ -> }
                old.onWordUsed = {}
                old.onWordForgotten = {}
                old.personal = null
            }
            requestedLang = null
            loadedLang = null
            corrector = null
            spare = null
            spareLang = null
        }
        return true
    }

    /** The [PackSource.stamp] of the pack each language was last built from ([packOf]); "" for the app's own files. Under [cacheLock]. */
    private val builtFrom = HashMap<String, String>()

    /** Which files [lang] is read from now. */
    private fun packOf(lang: String): String = LanguageSources.pack(packs(), lang)?.stamp.orEmpty()

    /**
     * A pack was installed, updated or removed (#965): lets go of the correctors built from files that are no
     * longer the language's. True when the language in use was one of them, or was loading: it must be asked for
     * again ([request]). What was learned about the user stays.
     */
    fun packsChanged(): Boolean = synchronized(cacheLock) {
        fun stale(lang: String?) = lang != null && builtFrom[lang].let { it != null && it != packOf(lang) }
        if (stale(spareLang)) {
            spare = null
            spareLang = null
        }
        if (!stale(requestedLang)) return false
        // A load reading the old files now is not published.
        generation++
        requestedLang = null
        loadedLang = null
        corrector = null
        true
    }

    /** Lets the language kept for a switch back go (#625): memory runs low. The one in use stays. */
    fun dropSpare() {
        synchronized(cacheLock) {
            spare = null
            spareLang = null
        }
    }

    /** The languages held in memory: the one in use (when loaded), then the one kept for a switch back. */
    @androidx.annotation.VisibleForTesting
    internal fun kept(): List<String> =
        synchronized(cacheLock) { listOfNotNull(loadedLang?.takeIf { corrector != null }, spareLang?.takeIf { spare != null }) }

    /** Waits until every load and save queued so far has run. */
    @androidx.annotation.VisibleForTesting
    internal fun awaitWorker() {
        worker.submit {}.get()
    }

    fun isLoading(lang: String): Boolean = requestedLang == lang && loadedLang != lang

    /** Why a language's last load gave no corrector (#698). */
    enum class Failure {
        /** Its word list could not be read: the APK's own file is damaged, which an update or a reinstall fixes. */
        UNREADABLE,

        /**
         * The heap ran out while it was built: built again at a later request, 30 s, 2 min and 10 min
         * after each failure ([OUT_OF_MEMORY_RETRIES_MS]), then only at a switch to it.
         */
        OUT_OF_MEMORY,

        /**
         * Something else failed while it was built (an error reading its file that is no damage): built once more at a request 30 s on ([ERROR_RETRIES_MS]), then only at a
         * switch to it.
         */
        ERROR,

        /**
         * The personal store could not read its learned words this time (PersonalData.Unreadable, #751):
         * an I/O error that passes, as a full disk freed. Built again at every later request at least
         * [PERSONAL_RETRY_MS] after the last try, with no limit: the language types without corrections
         * until then, and the store's words are never replaced by empty ones.
         */
        PERSONAL_UNREADABLE;

        /** How long after the first, second, ... failure in a row a request of the same language builds it again; null: no more. */
        internal fun waitMs(inRow: Int): Long? = when (this) {
            UNREADABLE -> null
            OUT_OF_MEMORY -> OUT_OF_MEMORY_RETRIES_MS.getOrNull(inRow - 1)
            ERROR -> ERROR_RETRIES_MS.getOrNull(inRow - 1)
            PERSONAL_UNREADABLE -> PERSONAL_RETRY_MS
        }
    }

    /** A language's last failure, when it came ([clockMs]), and how many of that kind came in a row. */
    private class Failed(val failure: Failure, val at: Long, val inRow: Int)

    /** Each language's last failure; none once it loaded. Kept as long as the keyboard: a new start tries again. */
    private val failures = ConcurrentHashMap<String, Failed>()

    /** Why the last load of [lang] gave no corrector; null when it gave one, or none finished. */
    fun failure(lang: String): Failure? = failures[lang]?.failure

    /** The time in ms that the retries count from; a test moves its own. */
    @androidx.annotation.VisibleForTesting
    internal var clockMs: () -> Long = { System.nanoTime() / NANOS_PER_MS }

    private fun failed(lang: String, failure: Failure) {
        val inRow = failures[lang]?.takeIf { it.failure == failure }?.inRow ?: 0
        failures[lang] = Failed(failure, clockMs(), inRow + 1)
    }

    /**
     * Whether a request of [lang], the language asked for already, builds it again (#698): the page is
     * built for every field and more, and a build takes a second or more, so only once the wait its
     * last failure gives ([Failure.waitMs]) is over. Under [cacheLock].
     */
    private fun retryDue(lang: String): Boolean {
        if (loadedLang != lang || corrector != null) return false
        val last = failures[lang] ?: return false
        val wait = last.failure.waitMs(last.inRow) ?: return false
        return clockMs() - last.at >= wait
    }

    /**
     * Where the letter page's keys are: its [letterRows] (labels, without the digit row) and whether it
     * shows Shift ([shiftKey], [KeyboardSpec.cased][com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec.cased]).
     * On the large keys layout (#387) [standardKeysAcross] is the number of keys in the widest letter row of
     * the standard layout, which its wider keys are measured against; null on the standard layout.
     * [rowStretch]: how much farther apart than usual the rows are drawn (a page without its digit row
     * shares that row's room among its letter rows; DynamicKeyboardView.rowStretch).
     */
    data class Keys(
        val letterRows: List<List<String>>,
        val shiftKey: Boolean,
        val standardKeysAcross: Int? = null,
        val rowStretch: Double = 1.0,
    ) {
        val large: Boolean get() = standardKeysAcross != null

        fun geometry(): KeyGeometry = standardKeysAcross?.let { KeyGeometry.large(letterRows, shiftKey, it, rowStretch) }
            ?: KeyGeometry.standard(letterRows, shiftKey, rowStretch)
    }

    /** The keys asked for last and their geometry, built once for each change. */
    @Volatile private var keys: Pair<Keys, KeyGeometry>? = null

    private fun keysFor(wanted: Keys): Pair<Keys, KeyGeometry> =
        keys?.takeIf { it.first == wanted } ?: (wanted to wanted.geometry()).also { keys = it }

    /**
     * Loads the corrector of [lang] for the letter page's [wanted] keys. When it is loaded already, only
     * moves its keys there (the large keys layout turned on or off, #387): the language is not read again.
     */
    fun request(lang: String, wanted: Keys) {
        val swappedIn: Corrector?
        synchronized(cacheLock) {
            val (_, geometry) = keysFor(wanted)
            val switching = requestedLang != lang
            if (switching) switchTo(lang)
            val ready = get(lang)
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Log.d(TAG, "request $lang ready=${ready != null} loading=${isLoading(lang)} " +
                    "large=${wanted.large} rows=${wanted.letterRows.size} stretchPct=${(100 * wanted.rowStretch).roundToInt()}")
            }
            ready?.let { useKeys(it, geometry, wanted.large) }
            if (!switching) {
                if (!retryDue(lang)) return
                loadedLang = null // built again: loading meanwhile
            }
            swappedIn = ready
        }
        if (swappedIn != null) {
            // Back to the language kept loaded: ready at once, which the log shows as no wait (#625).
            main.post { if (!closed) onLoaded(lang, swappedIn, 0L) }
            return
        }
        val requestedAt = System.nanoTime()
        worker.executeOrDrop {
            // A newer request superseded this one, or the keyboard is gone: only its saves still run.
            // Ready already: an earlier load of it, queued before a switch away and back, built it (#625).
            if (closed || requestedLang != lang || get(lang) != null) return@executeOrDrop
            val gen = generation
            fun build() = runCatching { builder(lang, wanted, gen) }
                .onFailure { if (it !is PackLexicons.Stopped) Log.e(TAG, "cannot load corrector for $lang", it) }
            var attempt = build()
            // Out of memory with a spare held (a 256 MB heap, #625): let the spare go and build once more.
            if (attempt.exceptionOrNull() is OutOfMemoryError && dropSpareToRetry(lang)) attempt = build()
            // Another language was asked for while the words of this one were compiled (#993): whoever comes back to
            // it asked again, and that load is in the queue.
            if (attempt.exceptionOrNull() is PackLexicons.Stopped) return@executeOrDrop
            val result = attempt.getOrNull()
            val failure = when {
                result != null -> null
                attempt.exceptionOrNull() == null -> Failure.UNREADABLE // no word list it could read
                attempt.exceptionOrNull() is OutOfMemoryError -> Failure.OUT_OF_MEMORY
                attempt.exceptionOrNull() is PersonalData.Unreadable -> Failure.PERSONAL_UNREADABLE
                else -> Failure.ERROR
            }
            // A layout change either reaches this load here or moves the published corrector in request().
            synchronized(cacheLock) {
                if (closed || requestedLang != lang || generation != gen) {
                    if (Log.isLoggable(TAG, Log.DEBUG)) {
                        Log.d(TAG, "discard load $lang closed=$closed superseded=${requestedLang != lang} gen=$gen/$generation")
                    }
                    return@executeOrDrop
                }
                // Swapped in or built by another load meanwhile (#625): that one stays, reported once.
                if (loadedLang == lang && corrector != null) return@executeOrDrop
                keys?.let { (now, geometry) -> result?.let { useKeys(it, geometry, now.large) } }
                if (failure == null) failures.remove(lang) else failed(lang, failure)
                corrector = result
                // A concurrent block() reaches the published corrector here or in block() itself.
                result?.let { if (it.blocked != blocked) it.blocked = blocked }
                loadedLang = lang
            }
            val ms = (System.nanoTime() - requestedAt) / NANOS_PER_MS
            main.post { if (!closed) onLoaded(lang, result, ms) }
        }
    }

    /**
     * [lang] becomes the language asked for (#625; under [cacheLock]). When [lang] is the spare, the two
     * change places and [lang] is ready at once, with the settings changed while it waited. The corrector
     * in use becomes the spare, letting the older spare go, so at most two languages are held; when that
     * is not safe ([maySpare]) both go here, before the next language is built, as when only one was kept.
     * A switch back builds nothing, so the heap is not asked then: the language left stays the spare.
     */
    private fun switchTo(lang: String) {
        requestedLang = lang
        if (loadedLang == lang && corrector != null) return // still the one in use
        val left = corrector
        val leftLang = loadedLang
        val back = spare?.takeIf { spareLang == lang }
        loadedLang = null // get() never pairs a language with the other one's corrector
        // The one to keep: the language left, or, when it was still loading, the spare kept before it.
        // Or the spare that still has a word to check ([wordLanguage]): then the language left goes.
        val waiting = spare?.takeIf { back == null && left != null && spareLang == wordLanguage }
        val candidate = when {
            waiting != null -> spareLang?.let { waiting to it }
            left != null && leftLang != null -> left to leftLang
            back == null -> spare?.let { s -> spareLang?.let { s to it } }
            else -> null
        }
        // The spare held now goes anyway when another one takes its place or none is kept, and the language left
        // when the spare stays instead: the room it frees counts towards the build.
        val goes = if (waiting != null) leftLang else spareLang?.takeIf { spare != null && spare !== candidate?.first }
        // One without a word list (a pack with only a layout) gives next to nothing back.
        val words = (if (waiting != null) left else spare)?.hasDictionary == true
        val freed = goes?.takeIf { words }?.let { size(it, it in inHeap) } ?: 0L
        val keep = candidate?.takeIf { maySpare(building = if (back == null) lang else null, freed = freed) }
        spare = keep?.first
        spareLang = keep?.second
        corrector = back
        if (back != null) {
            applySettings(back)
            loadedLang = lang
        }
    }

    /**
     * Whether a spare may be kept (#625): never on a low-RAM phone. When the language [building] is built
     * next, only while the heap can still grow by what that build needs ([need]) with the spare held; on a
     * switch back ([building] null) nothing is built, so always (onTrimMemory still lets it go). [freed]:
     * the bytes of a spare let go by this switch, still counted as used by the heap. A language whose
     * file is read into the heap ([inHeap]) needs that file's room too.
     */
    private fun maySpare(building: String?, freed: Long = 0L): Boolean =
        // need - freed, not free + freed: a free heap near Long.MAX_VALUE must not overflow.
        !lowRamDevice && (building == null || freeHeap() >= need(building, building in inHeap) - freed)

    /**
     * Builds a language's corrector: [load], or a test's own (to make a build run out of memory). Called
     * on the worker only.
     */
    @androidx.annotation.VisibleForTesting
    internal var builder: (lang: String, wanted: Keys, gen: Long) -> Corrector? = ::load

    /**
     * A build of [lang] ran out of memory: lets the spare go so the build can be tried once more (#625).
     * False when there is no spare (nothing to free: no retry), or [lang] is no longer the one asked for.
     */
    private fun dropSpareToRetry(lang: String): Boolean {
        synchronized(cacheLock) {
            if (closed || requestedLang != lang || spare == null) return false
            spare = null
            spareLang = null
            return true
        }
    }

    /** Whether a language is kept loaded for a switch back now: the debug log's `spare` (#625). */
    val hasSpare: Boolean get() = synchronized(cacheLock) { spare != null }

    /** How large this app's heap may grow, in MB: the debug log's `heapMb`, which phones get a spare (#625). */
    val heapLimitMb: Long get() = Runtime.getRuntime().maxMemory() / MB

    /** Puts [c]'s letters at [geometry], and reads and learns the touches of that layout ([PersonalModel.largeKeys]). */
    private fun useKeys(c: Corrector, geometry: KeyGeometry, large: Boolean) {
        c.useGeometry(geometry)
        c.personal?.largeKeys = large
    }

    private fun load(lang: String, wanted: Keys, gen: Long): Corrector? {
        val started = System.currentTimeMillis()
        if (!copiesCleaned) {
            copiesCleaned = true
            // Copies cut off, and those of languages an update took out of the app (#644).
            runCatching { lexiconCopies.clean(BuiltInLanguages.compiledLists(context.assets)) }
                .onFailure { Log.w(TAG, "cannot clear the copied word lists", it) }
            inHeap += lexiconCopies.notMapped()
        }
        val pack = synchronized(cacheLock) { LanguageSources.pack(packs(), lang).also { builtFrom[lang] = it?.stamp.orEmpty() } }
        if (pack != null) {
            // A bundled language whose pack cannot be read has the app's own words to go back to; any other
            // types without corrections (#965).
            val bundled = lang in KeyboardLanguage.BUNDLED_IDS
            val built = try {
                build(pack, lang, wanted, gen, started)
            } catch (e: PersonalData.Unreadable) {
                throw e // not the pack's fault
            } catch (e: PackLexicons.Stopped) {
                throw e // nobody waits for this language: not for the app's own words of it either
            } catch (e: Exception) {
                if (!bundled) throw e
                Log.w(TAG, "cannot read the language pack of $lang", e)
                null
            } catch (e: OutOfMemoryError) {
                // With a spare held the build is tried once more without it ([dropSpareToRetry]).
                if (!bundled || hasSpare) throw e
                Log.w(TAG, "cannot read the language pack of $lang", e)
                null
            }
            if (!bundled || built?.hasDictionary == true) return built
        }
        return build(BuiltInLanguages.source(context.assets, lang, lexiconCopies), lang, wanted, gen, started)
    }

    /** The corrector of [lang] from the files of [language] (#476); null when its word list cannot be read. */
    private fun build(language: LanguageSource, lang: String, wanted: Keys, gen: Long, started: Long): Corrector? {
        // The language left is the spare only when the heap has room for both; otherwise switchTo already
        // let it go, so it can be collected before this one is built (#625).
        val misspellings = Languages.misspellings(language)
        // The misspellings are left out of the dictionary: never suggested, always put right. The
        // words come from the file compiled at build time, mapped off the heap (#644); read into the
        // heap whole only when no copy of it can be mapped (#698). The APK has no text of them.
        val lexicon = if (language is PackSource) packLexicon(language, misspellings.words, lang, gen) else Languages.lexicon(
            language, misspellings,
            fallBack = { _, error ->
                // Fixed texts with the language only, so crash dumps keep them (DumpScrubber.TEMPLATES);
                // the error, when there is one, says what was wrong with the file.
                if (error == null) {
                    Log.w(TAG, "no compiled word list to map for $lang")
                } else {
                    Log.w(TAG, "cannot map the compiled word list of $lang; reading it into memory", error)
                }
                if (checksCopy(error)) lexiconCopies.openFailed(lang, formatError = marksFailed(error))
            },
            // The APK's own file is damaged: the language types without corrections (onLoaded: null).
            // Remembered for the life of the process, so it is not inflated whole again at each switch.
            readFailed = { _, error ->
                if (error == null) {
                    Log.w(TAG, "the compiled word list of $lang was found damaged before; not read again")
                } else {
                    Log.e(TAG, "cannot read the compiled word list of $lang into memory", error)
                }
            },
            damaged = damagedLexicons,
        )
        if (lexicon == null) return null
        if (lexicon.isMapped && !lexicon.inHeap) inHeap -= lang else inHeap += lang
        // From the same compiled file, mapped or read into the heap with the words (#644 stage 2).
        val bigrams = Languages.bigrams(language, lexicon)
        val abbreviations = language.open(LanguageEntry.ABBREVIATIONS)?.use { Abbreviations.load(it) } ?: Abbreviations.EMPTY
        val properNouns = Languages.properNouns(language)
        val spellingSlips = language.open(LanguageEntry.SPELLING)?.use { SpellingSlips.load(it) } ?: SpellingSlips.EMPTY
        val built = Languages.buildCorrector(
            language.rules, lexicon, wanted.letterRows, wanted.shiftKey, bigrams = bigrams, abbreviations = abbreviations,
            misspellings = misspellings, properNouns = properNouns, spellingSlips = spellingSlips,
            geometry = keys?.takeIf { it.first == wanted }?.second ?: wanted.geometry(),
        )
        // The owner's objects, shared with the settings pages (#736): loaded on its thread, this one waits.
        // A store that could not read them throws (PersonalData.Unreadable): the build fails as
        // PERSONAL_UNREADABLE, the language types without corrections and nothing is learned until it is
        // built again, at a later request (#698, #751).
        val data = personalData().getBlocking(lang)
        val personal = cached(personalModels, lang, gen) { data.model }.also { it.blocked = blocked }
        personal.largeKeys = wanted.large
        val learned = cached(learnedWords, lang, gen) { data.words }
        // The names the user writes with a capital (#679): the owner's object, shared with the learner and the
        // settings pages; a language that takes no part (Hebrew) has none.
        if (LearnedCapitals.takesPart(lang)) built.learnedCapitals = cached(learnedCapitals, lang, gen) { data.capitals }
        learned.list().forEach { built.addUserWord(it.word, restoredSource(it)) }
        // Set after loading: only what changes from now on is saved.
        built.onWordLearned = { word, source, inUse ->
            // Its uses so far (a word typed often was counted before it joined), plus the one being
            // put in now when it was learned before the message was finished (a pick, an undo).
            val uses = personal.wordCount(word).roundToInt() + if (inUse) 1 else 0
            if (learned.add(word, source, clock(), count = uses) || learned.insist(word, source, clock(), inUse)) saveLearned(lang, learned)
        }
        built.onWordUsed = { word -> if (learned.bump(word, clock())) saveLearned(lang, learned) }
        built.onWordForgotten = { word -> if (learned.remove(word, RemovedReason.FIXED, clock())) saveLearned(lang, learned) }
        built.mayLearn = { word -> !learned.isRemoved(word) }
        built.mayForget = { word -> learned.get(word)?.kept != true }
        built.personal = personal
        built.rude = Languages.rudeWords(language)
        applySettings(built)
        Log.i(
            TAG,
            "corrector $lang: ${lexicon.size} words, ${learned.size} learned, ${learned.removedSize} removed, " +
                "context ${bigrams != null}, mapped ${lexicon.isMapped}, in heap ${lexicon.inHeap}, in ${System.currentTimeMillis() - started} ms",
        )
        return built
    }

    /**
     * The words of [pack], mapped from the file compiled on this phone (#993), made now when it is missing, old or
     * damaged; given up when another language is asked for meanwhile. A pack without a word list gives an empty
     * one: the keyboard then knows the user's own words (#965). Null when the list is not there.
     */
    private fun packLexicon(pack: PackSource, exclude: Set<String>, lang: String, gen: Long): Lexicon? =
        if (!LanguageSources.hasWords(pack)) Lexicon.build(emptyMap())
        else packLexicons.open(pack, exclude, stopped = { closed || requestedLang != lang || generation != gen })

    /**
     * One list of learned words per language for the life of the keyboard, like [personalModels];
     * dropped by [reloadIfChanged] when the settings change the files.
     */
    private val learnedWords = ConcurrentHashMap<String, LearnedWords>()

    /**
     * The words learned in [lang], also when its corrector was not built yet (#982); null when they cannot be
     * read. Blocking: they may have to be read from the store first.
     */
    fun learnedWordsOf(lang: String): LearnedWords? = learnedWords[lang] ?: try {
        personalData().getBlocking(lang).words
    } catch (_: java.io.IOException) {
        null
    }

    /** One set of learned capitals per language, like [learnedWords] (#679). */
    private val learnedCapitals = ConcurrentHashMap<String, LearnedCapitals>()

    /** The learned capitals of [lang], when it takes part and its corrector was built (#679); the learner counts into them. */
    fun capitalsOf(lang: String): LearnedCapitals? = learnedCapitals[lang]

    /** A learned capital changed: the owner saves what changed soon (#679). */
    fun saveCapitals() = personalData().changed()

    /** Guards the caches against [reloadIfChanged] clearing them while a load fills them. */
    private val cacheLock = Any()
    /** Goes up with every change the settings made to the files: a load of an older one is not cached. */
    @Volatile private var generation = 0L

    /**
     * The cached value of [cache] for [lang], or [read] put in it, unless the files changed since the
     * load began ([gen]): then the read is used once and never cached.
     */
    private fun <T : Any> cached(cache: ConcurrentHashMap<String, T>, lang: String, gen: Long, read: () -> T): T {
        cache[lang]?.let { return it }
        val value = read()
        synchronized(cacheLock) {
            if (generation != gen) return value
            return cache.putIfAbsent(lang, value) ?: value
        }
    }


    /**
     * A use of a learned [word] of [lang] typed before a switch to another language: counted in that
     * language's list, when it is loaded.
     */
    fun noteUsed(lang: String, word: String) {
        if (word in blocked) return
        val learned = learnedWords[lang] ?: return
        if (learned.bump(word, clock())) saveLearned(lang, learned)
    }

    /**
     * [learned] changed: the owner saves what changed soon ([PersonalSaver][com.github.dm17ryk.smartaikeyboard.store.PersonalSaver]).
     * A list the owner let go (Forget all, an import) is not saved: its changes go with it.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun saveLearned(lang: String, learned: LearnedWords) = personalData().changed()

    /**
     * One model per language for the life of the keyboard: words typed before a language switch
     * may still be learned into it after switching back, so it must not be replaced by a new copy.
     */
    private val personalModels = java.util.concurrent.ConcurrentHashMap<String, PersonalModel>()

    /** [model] learned something: the owner saves what changed soon. */
    @Suppress("UNUSED_PARAMETER")
    fun savePersonal(model: PersonalModel) = personalData().changed()

    /**
     * Saves what was learned now, on the owner's thread (#736): the keyboard hid, or the service ends
     * or is asked to free memory. Never waits.
     */
    fun saveNow() = personalData().saver.saveNow()

    /**
     * Stops the worker once the saves queued so far are written (#400); dictionary loads still queued
     * return at once. Never waits: it is called on the main thread. Saves queued after it are dropped.
     */
    fun shutdown() {
        closed = true
        worker.shutdown()
    }

    internal companion object {
        private const val TAG = "CorrectorRepository"
        private const val NANOS_PER_MS = 1_000_000L
        /** Sources of words the user has not insisted on (#753). */
        private val UNCLAIMED = setOf(WordSource.TYPED, WordSource.UNKNOWN)

        /**
         * The source a saved word is learned back with: one learned only by use, or before its source was
         * saved, as such (a known misspelling among them is put right, #753); any other, or one the user
         * marked to keep, as the user's own.
         */
        internal fun restoredSource(word: LearnedWord): WordSource =
            if (!word.kept && word.source in UNCLAIMED) word.source else WordSource.HAND

        /**
         * The waits after a build that ran out of memory, the first, second and third time in a row:
         * half a minute, 2 and 10 minutes, so a heap that stays full is not hammered by builds. After
         * the third, only a switch to the language or a new start of the keyboard builds it again.
         */
        val OUT_OF_MEMORY_RETRIES_MS = listOf(30_000L, 120_000L, 600_000L)

        /** The wait after a build that failed otherwise: one more try, half a minute on. */
        val ERROR_RETRIES_MS = listOf(30_000L)

        /** The least wait between two builds of a language whose learned words the store could not read (#751). */
        const val PERSONAL_RETRY_MS = 30_000L
        private const val MB = 1024L * 1024L

        /**
         * The languages whose compiled word list in the APK failed to read into the heap (damaged,
         * cut off, a bad block): [Languages.lexicon] does not read such a file again. Kept for the
         * life of the process, across keyboard restarts: the APK does not change while it runs, and
         * an update starts a new process.
         */
        private val damagedLexicons: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /**
         * The heap one corrector of each language takes, in MB, rounded up: the "whole corrector, word
         * list mapped" of CorrectorFootprintTest (`FOOTPRINT=1`), which CorrectorSwitchBackTest's print
         * agrees with (used heap after a collection, before and after one load). A JVM measurement, not
         * an ART one: the phone's numbers may differ, so they are only a guide. Measured 2026-12-22 with
         * the word lists mapped off the heap (#644), after the names of #653: ru 50.4, en 49.0, he 28.3;
         * with the helpers keeping ids instead of words (#667): ru 48.9, en 47.3, he 25.8; with the word
         * pairs mapped from the same file as well (#687, CorrectorFootprintTest `FOOTPRINT=pairs`, "pairs
         * and corrector, compiled"): ru 12.3, en 11.9, he 11.1. Measure again when a language's files grow.
         */
        private val CORRECTOR_MB = mapOf("ru" to 13L, "en" to 12L, "he" to 12L)

        /**
         * The same with the compiled file read whole into the heap, as a language takes whose copy
         * cannot be mapped ([inHeap], #698): CorrectorFootprintTest's "read into the heap"
         * (`FOOTPRINT=inheap`), measured 2026-12-22: ru 59.3, en 51.0, he 31.1, rounded up (en to 52,
         * as 51.0 is rounded). It was ru 88, en 72, he 46 when such a language read its text, which
         * the APK no longer carries. The words of a language pack are never read into the heap (#993).
         */
        private val CORRECTOR_IN_HEAP_MB = mapOf("ru" to 60L, "en" to 52L, "he" to 32L)

        /** The same for a language only a pack has, its words mapped (#993): a list as large as the Russian one, and some more. */
        private const val PACK_MB = 16L

        /**
         * How much more live heap building a corrector needs than the corrector keeps once built: the
         * largest of CorrectorFootprintTest's "build" margins (the live heap sampled after a full
         * collection every 10 ms while one corrector is built, less what it keeps), rounded up.
         * Measured 2026-12-22: ru 0.2, en under 0, he 1.4 MB. The build's garbage is collected as it
         * goes, so little of it is alive at once; the sampling can miss a short peak, so it is a lower
         * bound.
         */
        private const val BUILD_MARGIN_MB = 2L

        /**
         * Room for the rest of the keyboard while a corrector is built (key drawing, suggestions, the
         * garbage not yet collected). An estimate, not a measurement: a photo backdrop drawn again can
         * take about 12 MB of Java arrays, and below Android 8 a bitmap's pixels are on the Java heap too.
         */
        private const val KEYBOARD_ROOM_MB = 24L

        /**
         * The heap left over that a spare needs while [lang] is built (#625): its corrector ([size])
         * plus [BUILD_MARGIN_MB] and [KEYBOARD_ROOM_MB]: ru 39 MB, en 38 MB, he 38 MB with the word list
         * and its pairs mapped; ru 86, en 78, he 58 MB when its file is read into the heap ([inHeap]).
         * A language not measured counts as [PACK_MB].
         */
        fun need(lang: String, inHeap: Boolean = false): Long = size(lang, inHeap) + (BUILD_MARGIN_MB + KEYBOARD_ROOM_MB) * MB

        /**
         * The heap one corrector of [lang] takes, in bytes: [CORRECTOR_MB], or [CORRECTOR_IN_HEAP_MB] when
         * its file is read into the heap ([inHeap]). One not measured, which a pack brought, counts as [PACK_MB].
         */
        fun size(lang: String, inHeap: Boolean = false): Long {
            val table = if (inHeap) CORRECTOR_IN_HEAP_MB else CORRECTOR_MB
            return (table[lang] ?: PACK_MB) * MB
        }

        /**
         * Whether the [error] of a compiled word list that could not be used sends its copy to
         * [LexiconCopies.openFailed]: any error of the open. A copy that no longer passes its stream
         * check is then copied again, whatever the error was: a damaged copy can break the reader with
         * a RuntimeException as well. Not when there was no copy to map (Unavailable: a full disk, or
         * marked already) or no error at all (no compiled word list).
         */
        internal fun checksCopy(error: Exception?): Boolean = error != null && error !is LexiconCopies.Unavailable

        /**
         * Whether the [error] marks the language failed until the app changes, when its copy still
         * passes its check ([LexiconCopies.openFailed]): only a format error of the open
         * (LexiconFormatException), as the file itself is then wrong for this app. Anything else (an
         * error reading the assets' list, a reader that broke on a file) is no reason to read the file
         * into the heap until the next update.
         */
        internal fun marksFailed(error: Exception?): Boolean = error is LexiconFormatException
    }
}

/**
 * Tells one install of the app from the next: its last update time. The copied word lists are
 * checked again after each update (#644, [LexiconCopies]); "0" when the package manager cannot say.
 */
internal fun installStamp(context: Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
} catch (e: android.content.pm.PackageManager.NameNotFoundException) {
    "0"
}

/** How many bytes the heap can still grow by: its limit less what is in use, garbage included. */
internal fun heapHeadroom(): Long = Runtime.getRuntime().let { it.maxMemory() - (it.totalMemory() - it.freeMemory()) }
