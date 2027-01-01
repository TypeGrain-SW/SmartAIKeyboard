package com.github.dm17ryk.smartaikeyboard.store

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.os.UserManagerCompat
import com.github.dm17ryk.smartaikeyboard.engine.ForgottenWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.ime.LongPressPicks
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.settings.UserWords
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService

/**
 * The one owner of what the keyboard learned, for the whole process (#736): the learned words and the
 * personal model of each language loaded so far ([PersonalStore.Loaded]), which the keyboard and the
 * settings pages change, the [store] that keeps them, and the one thread ([executor]) that runs every
 * open, move, merge, load, save and delete, and the [saver]'s timer. Nothing waits for it on the main
 * thread: [get] answers on the [executor]'s thread. Every task answers, with its error when it has one
 * (a [Result]): nobody waits for ever, and the keyboard's retries (#625, #698) run.
 *
 * Loading order, so the move from the text files never delays corrections ([get]):
 * 1. the store opens (finishing a checkpoint a run that died owed);
 * 2. the language asked for takes its text files in: the model first (the old word-list format takes
 *    its counts from it), then the words ([PersonalStore.moveWordsIn]);
 * 3. it is loaded, its pending deletions made, in memory and in the store ([PersonalStore.load]);
 * 4. it is handed over;
 * 5. only then the other languages with text files are taken in, one per task, so a save or a delete
 *    can run between two of them.
 *
 * A language the store fails to read ([Unreadable]: an error that does not make the store unusable) is
 * never handed over as empty data, nor kept: the one who asked hears the error, and the next ask reads
 * it again. So nothing empty is ever saved over the rows the store has, by any path (the timer, a hide,
 * a page, a deletion, a pass at a cap): only languages loaded whole are saved. The keyboard types on
 * meanwhile, without corrections for that language until its next try ([CorrectorRepository][com.github.dm17ryk.smartaikeyboard.ime.CorrectorRepository]):
 * nothing is learned in that time.
 *
 * Before the first unlock the storage is closed: nothing is opened ([unlocked]); what is asked for
 * waits for [onUnlocked], and a closed storage is never taken for a broken database. A store that
 * cannot be used this run ([PersonalStore.broken]) gives empty data: the keyboard learns in memory for
 * that run and nothing is saved; a backup or a move refuses then ([exportTexts]).
 */
class PersonalData @VisibleForTesting internal constructor(
    private val store: PersonalStore,
    /** The text file of [PersonalStore.WORDS] or [PersonalStore.MODEL] of a language. */
    private val textFile: (lang: String, what: String) -> File,
    /** The languages with a text file left, in any order. */
    private val textLanguages: () -> Collection<String>,
    private val executor: ScheduledExecutorService,
    /** Whether the user's storage is open (the device was unlocked once since it started). */
    private val unlocked: () -> Boolean = { true },
    /** The [saver]'s clock: the time since boot, which never jumps with the wall clock. */
    clock: () -> Long = android.os.SystemClock::elapsedRealtime,
    /**
     * The folders of the text files, emptied whole by Forget all and after an import: a temporary file
     * a build without the store left there (`<lang>.txt.tmp`, `<lang>.tmp`, `<lang>.restore.tmp`) holds
     * words in plain text too.
     */
    private val textDirs: List<File> = emptyList(),
    /** What Forget all also clears outside the store (the long-press picks, #120). */
    private val alsoForget: () -> Boolean = { true },
    /**
     * Tells the keyboard to read its languages anew at its next input start (the dictionary stamp): a
     * language it holds was let go ([retakeLeft], #751).
     */
    private val letGoOf: () -> Unit = {},
) {
    private val loaded = ConcurrentHashMap<String, PersonalStore.Loaded>()

    /** Saves what changed, on [executor]: [changed] after each change, [PersonalSaver.saveNow] when the keyboard hides. */
    val saver = PersonalSaver(executor, clock) { saveAll() }

    /** Asked for before the unlock: run by [onUnlocked]. Read and written on [executor]. */
    private val waiting = ArrayList<() -> Unit>()

    /** Whether the other languages' text files were taken in, or are queued to be. On [executor] only. */
    private var restQueued = false

    /** The personal data of a language could not be read this time: nothing is kept, the next ask reads it again. */
    class Unreadable : IOException("the personal store could not be read")

    /** The data of [lang], when it is loaded. */
    fun loadedOrNull(lang: String): PersonalStore.Loaded? = loaded[lang]

    /** Whether what is learned is saved this run: false while the store cannot be used. */
    val saving: Boolean get() = !store.broken

    /**
     * The data of [lang], loaded on [executor] in the order above, handed to [ready] there: always the
     * same objects for a language, for the life of the process; or the error, [Unreadable] when the
     * store could not read it.
     */
    fun get(lang: String, ready: (Result<PersonalStore.Loaded>) -> Unit) = task(ready) { load(lang) }

    /** Something learned changed: it is saved soon ([PersonalSaver]). */
    fun changed() = saver.changed()

    /** The storage opened (the first unlock): runs what was asked for meanwhile. */
    fun onUnlocked() {
        executor.execute {
            if (!unlocked()) return@execute
            val queued = waiting.toList()
            waiting.clear()
            queued.forEach { it() }
        }
    }

    private fun whenUnlocked(work: () -> Unit) {
        if (unlocked()) work() else waiting += work
    }

    /**
     * Runs [work] on [executor] once the storage is open, and hands [done] its answer there, its error
     * too. The calls of this class that wait for the owner run inside either at once ([onExecutor]):
     * [done] too runs as the owner's task, so one it makes never waits for its own thread (#751).
     */
    private fun <T> task(done: (Result<T>) -> Unit, work: () -> T) {
        executor.execute { whenUnlocked { inside(work).let { answer -> inside { done(answer) } } } }
    }

    /** [work] run as the owner's task now running ([runningOn]); its error, if any, is its answer. */
    private fun <T> inside(work: () -> T): Result<T> {
        val outer = runningOn
        runningOn = Thread.currentThread()
        return try {
            runCatching(work).onFailure { Log.w(TAG, "a task failed: ${it.javaClass.simpleName}") }
        } finally {
            runningOn = outer
        }
    }

    /** Steps 2 to 5 for [lang]; on [executor]. Throws [Unreadable] when the store could not read it. */
    private fun load(lang: String): PersonalStore.Loaded {
        loaded[lang]?.let { return it }
        finishForgetAll()
        takeIn(lang)
        // A store that cannot be used this run gives empty data, never saved; one that failed to read
        // it this time gives nothing: empty data saved later would replace what it holds.
        val data = store.load(lang) ?: if (store.broken) PersonalStore.Loaded(LearnedWords(), PersonalModel(lang)) else throw Unreadable()
        // A table past its cap is pruned here, not in the learn call on the typing thread (#733).
        data.model.pruneLater = { pruneOnOwner(data.model) }
        // A name idle for 18 months with few uses goes (#679): the text of the data inventory says so. Saved with the rest.
        data.capitals.dropIdle()
        if (data.capitals.hasChanges) saver.changed()
        // A word stored under both spellings of its geresh was read as one: the row not kept is deleted at the next save (#761).
        if (data.words.hasChanges || data.model.hasChanges) saver.changed()
        loaded[lang] = data
        if (!restQueued) {
            restQueued = true
            // After the hand-over: each its own task, behind what is already queued.
            for (other in textLanguages().sorted()) {
                if (other != lang) executor.execute { whenUnlocked { if (!loaded.containsKey(other)) takeIn(other) } }
            }
            executor.execute { whenUnlocked { logLeft() } }
        }
        return data
    }

    /** Runs [model]'s pass at a table's cap on [executor]; dropped once the owner is let go (a test's). */
    private fun pruneOnOwner(model: PersonalModel) {
        try {
            executor.execute(model::pruneOverCaps)
        } catch (e: RejectedExecutionException) {
            Log.i(TAG, "owner stopped: the pass at the cap is dropped")
        }
    }

    /**
     * Logs how many text files the start left (one that cannot be read, or a store that failed): never
     * which words, nor which files. Such a file blocks nothing (deletions and saves go on, a note keeps
     * what it must not bring back) and is never deleted: the next start tries it again, and merges it
     * with what the store learned meanwhile ([PersonalStore.moveWordsIn]).
     */
    private fun logLeft() {
        val left = textFilesLeft()
        if (left > 0) Log.w(TAG, "$left text files not taken in: kept, tried again at the next start")
    }

    /**
     * How many text files are still there, not taken in: a file whose hash the store knows (taken in
     * before, or one Forget all could not delete) is only ever deleted, and does not count.
     */
    private fun textFilesLeft(): Int =
        textLanguages().sumOf { lang -> WHATS.count { store.fileLeft(lang, it, textFile(lang, it)) } }

    /**
     * Takes the text files of [lang] in, the model first; one that fails stays for the next start (the
     * store logs why, without words).
     */
    private fun takeIn(lang: String) {
        val model = textFile(lang, PersonalStore.MODEL)
        if (model.exists()) store.moveModelIn(lang, model) { text -> PersonalModel.load(lang, BufferedReader(StringReader(text))) }
        val words = textFile(lang, PersonalStore.WORDS)
        if (!words.exists()) return
        // Only the old one-word-per-line format asks for counts: the store's model, just taken in.
        val counts by lazy { store.loadModel(lang) }
        store.moveWordsIn(lang, words) { text -> LearnedWords.parse(text) { w -> counts?.wordCount(w)?.takeIf { it > 0.0 } } }
    }

    // ------------------------------------------------------------ the pages, backup and Forget all

    /**
     * Runs [work] on [executor] with the data of [lang], loaded as for the keyboard, and hands its
     * answer, or the error of the load or of [work], to [done] there. The store is never called while
     * [work] runs: a lock [work] takes on the words is let go before anything is written.
     */
    fun <T> with(lang: String, work: (PersonalStore.Loaded) -> T, done: (Result<T>) -> Unit) = task(done) { work(load(lang)) }

    /** What a page's change to the learned words came to ([editWords]). */
    enum class Edited {
        /** The change changed nothing. */
        UNCHANGED,

        /** Changed and written. */
        SAVED,

        /** Changed, the keyboard follows, but not written yet: the store failed, and the timer tries again. */
        NOT_SAVED,

        /**
         * Changed, the keyboard follows, but never written: the store cannot be used this run
         * ([PersonalStore.broken]), so nothing saves it, and the change lasts until the app stops (#751).
         */
        NOT_KEPT,
    }

    /**
     * A page's change to the learned words of [lang] ([change] true when it changed them): written at
     * once, not by the timer. [done] hears what it came to, or the error.
     */
    fun editWords(lang: String, change: (LearnedWords) -> Boolean, done: (Result<Edited>) -> Unit) =
        with(lang, { data ->
            when {
                !change(data.words) -> Edited.UNCHANGED
                store.broken -> Edited.NOT_KEPT
                store.save(lang, data.words, data.model) -> Edited.SAVED
                else -> {
                    saver.changed() // the changes were given back: the timer writes them
                    Edited.NOT_SAVED
                }
            }
        }, done)

    /**
     * [word] of [from], edited on a page to [to], whose letters are of the language [home] (#1086): it goes there with
     * its uses and marks, and on the Removed list of [from], which does not say what it became: deleting the word in
     * [home] clears such notes in its own language only (#750), and the spelling would stay here. The new list is written first: when that fails, the word
     * stays in the old one too, so a stop before the next save never loses it. [done] hears what it came to, or the error.
     */
    fun moveWord(from: String, word: String, home: String, to: String, now: Long, done: (Result<Edited>) -> Unit) =
        with(home, { target ->
            val source = load(from) // before any change: it may not be readable
            fun leave() = source.words.remove(word, RemovedReason.EDITED, now)
            val entry = source.words.get(word)
            when {
                entry == null || !target.words.takeIn(entry, to, now) -> Edited.UNCHANGED
                store.broken -> Edited.NOT_KEPT.also { leave() }
                store.save(home, target.words, target.model) && leave() && store.save(from, source.words, source.model) -> Edited.SAVED
                else -> {
                    saver.changed() // the changes were given back: the timer writes them
                    Edited.NOT_SAVED
                }
            }
        }, done)

    /**
     * A page's change to the capitals the user keeps on words of [lang] (#679; [change] true when it
     * changed them): written at once, as [editWords]. [done] hears what it came to, or the error.
     */
    fun editCapitals(lang: String, change: (LearnedCapitals) -> Boolean, done: (Result<Edited>) -> Unit) =
        with(lang, { data ->
            when {
                !change(data.capitals) -> Edited.UNCHANGED
                store.broken -> Edited.NOT_KEPT
                store.save(lang, data.words, data.model, data.capitals) -> Edited.SAVED
                else -> {
                    saver.changed() // the changes were given back: the timer writes them
                    Edited.NOT_SAVED
                }
            }
        }, done)

    /**
     * The user deleted [word] of [lang] on a page: forgotten in the words (into the Removed list, as the
     * form typed), in the model and in the capitals, and deleted in the store, also when the words did not
     * hold it (the model or a stored row may). [done] hears what the deletion came to. One that is neither
     * made nor kept ([PersonalStore.Deleted.FAILED]), or that threw, puts the word back as it was, in the
     * words (where the page shows it still), with its counts in the model, its capitals, and the notes of other
     * removed words that named it (#750).
     */
    fun deleteWord(lang: String, word: String, now: Long, done: (Result<PersonalStore.Deleted>) -> Unit) =
        with(lang, { data ->
            val notes = data.words.notesNaming(word)
            val asked = data.words.askedFor(word)
            val forms = data.words.forget(word, now)
            val counts = data.model.forgetWord(word)
            val capitals = data.capitals.forgetWord(ForgottenWord(word))
            var deleted = PersonalStore.Deleted.FAILED
            try {
                deleted = store.deleteWord(lang, word, data.words, data.model)
            } finally {
                if (deleted == PersonalStore.Deleted.FAILED) {
                    forms.forEach { data.words.restore(it, asked[it] ?: 0L) }
                    data.words.putBackNotes(notes)
                    data.model.putBack(counts)
                    capitals.forEach { (w, row) -> data.capitals.restore(w, row) }
                }
            }
            deleted
        }, done)

    /**
     * The learned words of every language a page lists: [known] first, then any other with data in
     * the store or a text file left. [done] hears them, by language, in that order, or the error when
     * the store, or one of them, could not be read.
     */
    fun allWords(known: List<String>, done: (Result<Map<String, LearnedWords>>) -> Unit) = task(done) {
        finishForgetAll()
        val others = (storedLanguages() + textLanguages() + loaded.keys).sorted()
        (known + others).distinct().associateWith { load(it).words }
    }

    /**
     * The form the user writes each name with, by language and lower-case word (#679), for the words page to
     * show: only rows whose form differs from the word itself. [done] hears them, or the error.
     */
    fun capitalForms(langs: List<String>, done: (Result<Map<String, Map<String, String>>>) -> Unit) = task(done) {
        langs.associateWith { lang ->
            load(lang).capitals.snapshot().mapNotNull { (word, row) -> row.form.takeIf { it != word }?.let { word to it } }.toMap()
        }
    }

    /**
     * The capitals of each of [langs] that has any row (#811): the owner's own objects, read without a lock
     * ([LearnedCapitals.listed]), so the page lists the names on its own thread, with the dictionary's say on
     * them, which the owner's thread never reads (a copy of a word list can hold it for long). [done] hears
     * them, or the error.
     */
    fun capitalRows(langs: List<String>, done: (Result<Map<String, LearnedCapitals>>) -> Unit) = task(done) {
        langs.filter { LearnedCapitals.takesPart(it) }.mapNotNull { lang ->
            load(lang).capitals.takeIf { it.size > 0 }?.let { lang to it }
        }.toMap()
    }

    /**
     * The user deleted the name [word] of [lang] on a page (#811), as [deleteWord] does a word, "deleted means
     * deleted everywhere": its capital row goes, the word goes on the Removed list (nothing counts its capital
     * again until it is added or restored there), its counts in the model go as a word's, and the line is
     * pending first. Every spelling the rows are kept under ("ё" as "е") goes on the Removed list, and the
     * word itself, learned meanwhile or not, is forgotten as [deleteWord] does it. [withCounts] false (no
     * dictionary was there to ask whether the word is an ordinary one): only the rows and the Removed mark go,
     * the counts, pairs and phrases stay, unless a learned word is forgotten. A name the dictionary has as an
     * ordinary word is not for this: only its row goes ([editCapitals]). One neither made nor kept
     * ([PersonalStore.Deleted.FAILED]), or that threw, puts everything back.
     */
    fun deleteName(lang: String, word: String, now: Long, withCounts: Boolean = true, done: (Result<PersonalStore.Deleted>) -> Unit) =
        with(lang, { data ->
            val capitals = data.capitals.forgetWord(ForgottenWord(word))
            val notes = data.words.notesNaming(word)
            val asked = data.words.askedFor(word)
            val learned = data.words.forget(word, now)
            // A word learned meanwhile is deleted as any word: its counts go whatever the dictionary said.
            val counts = if (withCounts || learned.isNotEmpty()) data.model.forgetWord(word) else emptyList()
            val marked = data.words.forgetName(word, capitals.keys, now) // the learned forms are gone already
            var deleted = PersonalStore.Deleted.FAILED
            try {
                deleted = store.deleteName(lang, word, data.words, data.model, withCounts || learned.isNotEmpty())
            } finally {
                if (deleted == PersonalStore.Deleted.FAILED) {
                    (learned + marked).forEach { data.words.restore(it, asked[it] ?: 0L) }
                    data.words.putBackNotes(notes)
                    data.model.putBack(counts)
                    capitals.forEach { (w, row) -> data.capitals.restore(w, row) }
                }
            }
            deleted
        }, done)

    /** The languages the store has data of: none while it cannot be used this run; [Unreadable] when it failed to say. */
    private fun storedLanguages(): Set<String> = store.languages() ?: if (store.broken) emptySet() else throw Unreadable()

    /**
     * Forget everything learned (#736). In this order, so a kill at any point leaves the forget all to
     * be made again at the next start, before anything is loaded:
     * 1. the forget-all line goes into the pending list ([PersonalStore.markForgetAll]);
     * 2. every language loaded is let go (the keyboard asks again after the stamp);
     * 3. the text files are deleted, with every other file of their folders ([textDirs]: temporary ones);
     * 4. the store: the database, the copy set aside, the copy of the text files, the other pending lines;
     * 5. what lies outside the store ([alsoForget]: the long-press picks, the counts of My typing, whose file left is never read
     *    again either and does not keep the line, #751); false when not all of it could be deleted;
     * 6. last, once everything is gone, the forget-all line ([PersonalStore.forgetAllDone]).
     * A text file that cannot be deleted does not keep the line (#751): made again at each start, the
     * forget all would delete what was learned since. Once the store is deleted, its hash goes into the
     * new store ([PersonalStore.knowFiles]): it is never read in, only deleted when its language is next
     * taken in, and the line ends. A temporary file left is deleted at the next start ([finishForgetAll]).
     * One that cannot be read either is known there by its time and length (#750), and the line ends too: it
     * stays only when the new store cannot be written.
     * [done] hears whether all of it was deleted.
     */
    fun forgetAll(done: (Boolean) -> Unit) = task({ r: Result<Boolean> -> done(r.getOrDefault(false)) }) { forgetAllNow() }

    /** The steps of [forgetAllNow] a test kills the app at. */
    @VisibleForTesting
    internal enum class ForgetStep { TEXTS, STORE, OUTSIDE, LINE }

    @VisibleForTesting
    internal var killForgetAt: ForgetStep? = null

    @VisibleForTesting
    internal class Killed(step: ForgetStep) : RuntimeException("killed at $step")

    private fun step(at: ForgetStep) {
        if (killForgetAt == at) throw Killed(at)
    }

    private fun forgetAllNow(): Boolean {
        store.markForgetAll()
        loaded.clear()
        restQueued = false
        tellLetGo() // the keyboard drops what it holds before any step can fail (#751)
        step(ForgetStep.TEXTS)
        val texts = deleteTexts()
        step(ForgetStep.STORE)
        val storeGone = store.deleteAll()
        step(ForgetStep.OUTSIDE)
        val outside = alsoForget()
        step(ForgetStep.LINE)
        val stuck = textFilesThere()
        if (!storeGone || !store.knowFiles(stuck)) {
            Log.w(TAG, "forget all not finished: made again at the next start")
            return false
        }
        if (!texts) Log.w(TAG, "forget all left ${stuck.size} text files it could not delete: never taken in, deleted later")
        return store.forgetAllDone() && texts && outside
    }

    /** Tells the keyboard ([letGoOf]). Its error never changes what the owner's work came to, nor hides another (#750). */
    private fun tellLetGo() {
        runCatching(letGoOf).onFailure { Log.w(TAG, "the keyboard could not be told: ${it.javaClass.simpleName}") }
    }

    /** The text files there now, by language and kind ([PersonalStore.knowFiles] takes them so). */
    private fun textFilesThere(): List<Triple<String, String, File>> =
        textLanguages().flatMap { lang -> WHATS.map { Triple(lang, it, textFile(lang, it)) } }.filter { it.third.isFile }

    /** Deletes every text file and everything else in their folders. True when nothing is left. */
    private fun deleteTexts(): Boolean {
        var all = true
        for (lang in textLanguages()) {
            for (what in WHATS) {
                val file = textFile(lang, what)
                all = (file.delete() || !file.exists()) && all
            }
        }
        for (dir in textDirs) {
            for (file in dir.listFiles().orEmpty()) all = (file.deleteRecursively() || !file.exists()) && all
        }
        return all
    }

    /**
     * A forget all a run left unfinished is made first, once per process, before anything is loaded;
     * else the temporary files beside the text files go ([deleteTemporaryTexts]).
     */
    private var forgetChecked = false

    private fun finishForgetAll() {
        if (forgetChecked) return
        forgetChecked = true
        if (store.forgetAllPending()) {
            Log.i(TAG, "a forget all left unfinished: made again")
            forgetAllNow()
        } else {
            deleteTemporaryTexts()
        }
    }

    /**
     * Deletes the temporary files a build without the store left beside the text files (`<lang>.txt.tmp`,
     * `<lang>.tmp`, `<lang>.restore.tmp`): plain words that no build reads. One Forget all or an import
     * could not delete goes at the next start (#751); this build writes none.
     */
    private fun deleteTemporaryTexts() {
        for (dir in textDirs) {
            for (file in dir.listFiles().orEmpty()) {
                if (file.isFile && !file.name.endsWith(".txt") && !file.delete()) Log.w(TAG, "a temporary file beside the text files could not be deleted")
            }
        }
    }

    /**
     * The words and models of every language, as a backup takes them ([BackupContents][com.github.dm17ryk.smartaikeyboard.backup.BackupContents]):
     * saved first, then written in the text formats of the files, by language. The text files left are
     * tried once more first ([retakeLeft]). Throws, so a backup or a move fails loudly, when the store
     * cannot be used this run (found out at whatever moment: never taken for a store with no language),
     * or cannot be read, when a language cannot be read or saved, and while a text file is left that was
     * not taken in (its words would be missing); with [keepLeft] (what a restore puts back if it fails),
     * such a file is left out instead and stays where it is. Left out, as harmless: a language with no
     * word and no removed word (its words restore as none either way), and a model that holds nothing
     * but the starting boldness (the same as none). Blocks the calling thread, never the main one, until
     * [executor] answers.
     */
    fun exportTexts(keepLeft: Boolean = false): Pair<Map<String, String>, Map<String, String>> = onExecutor {
        storedLanguages() // opens the store: a cold owner learns here whether it can be used (#751)
        if (store.broken) throw IOException("the personal store cannot be used this run")
        retakeLeft()
        val langs = (storedLanguages() + textLanguages() + loaded.keys).sorted()
        val data = langs.associateWith { load(it) }
        if (!saveAll() || store.broken) throw IOException("the personal data could not be saved")
        if (!keepLeft && textFilesLeft() > 0) throw IOException("a text file of the personal data was not taken in")
        val words = data.filterValues { it.words.size + it.words.removedSize > 0 }.mapValues { it.value.words.toText() }
        // The capitals ride in the model's text, as `k` lines (#679): a model reader of an older app skips them.
        val models = data.filterValues { d -> d.model.boldness != 0.0 || d.model.entries().any { it.tag != PersonalModel.BOLDNESS } || d.capitals.size > 0 }
            .mapValues { (_, d) -> StringBuilder().also(d.model::save).also(d.capitals::save).toString() }
        words to models
    }

    /**
     * Tries the text files left once more (#751): at the first start the store may have failed to take
     * one in (a full disk), the language loaded all the same. A language not loaded takes its files in
     * as at the start. A language the keyboard holds ([loaded]) is saved first; when that fails, nothing
     * is taken in nor let go, and this throws. Then its files are merged with what was saved
     * ([PersonalStore.moveWordsIn]), and only once the save and a merge are both committed is the
     * language let go and the keyboard told ([letGoOf]): the keyboard's listener on the stamp reads the
     * language anew at once, its learning and the file's in one, and no copy it still holds is ever
     * saved over the merge. Lost: what it learns into those objects in the moment between the let-go
     * and that reload. A language with no file left is never let go. The keyboard is told also when a
     * later language fails (#751): one let go before it must never be left unsaved for the rest of the run.
     */
    private fun retakeLeft() {
        var letGo = false
        try {
            for (lang in textLanguages().sorted()) {
                val left = WHATS.filter { store.fileLeft(lang, it, textFile(lang, it)) }
                if (left.isEmpty()) continue
                val held = loaded[lang]
                if (held == null) {
                    takeIn(lang)
                    continue
                }
                if (!store.save(lang, held.words, held.model, held.capitals)) throw IOException("the personal data could not be saved")
                takeIn(lang)
                // Committed once the store knows the file's hash (or the file is gone): the objects held go.
                if (left.any { !store.fileLeft(lang, it, textFile(lang, it)) }) {
                    loaded.remove(lang)
                    letGo = true
                }
            }
        } finally {
            if (letGo) tellLetGo()
        }
    }

    /**
     * A backup import (#736): [words] and [models] in place of everything learned, in one store
     * transaction ([PersonalStore.replaceAll]); a language missing in [words] loses its words, one missing
     * in [models] its model, one missing in [capitals] its capitals. The languages loaded are let go and the keyboard told ([letGoOf]): it reads
     * the new data at once. A text file left stays: the restore deletes it once it is written whole ([deleteTextsLeft]),
     * so a rollback finds it still there (#751). Blocks the calling thread, never the main one. False
     * when the store did not take it: then nothing is let go, and what was learned and not saved yet stays (#750).
     */
    fun importAll(
        words: Map<String, LearnedWords>,
        models: Map<String, PersonalModel>,
        capitals: Map<String, LearnedCapitals>,
    ): Boolean = onExecutor {
        val done = store.replaceAll(words, models, capitals)
        if (done) {
            loaded.clear()
            restQueued = false
            tellLetGo() // told here too, not only by the caller's stamp (#751)
        }
        done
    }

    /**
     * A restore is written whole: a text file still there (one that could not be taken in) goes, never
     * to be taken in over it, with any temporary file beside them (a restore of a build without the
     * store left those). Their hashes are recorded first ([PersonalStore.knowFiles]), so one that cannot
     * be deleted is never merged into the restored words later, only deleted. After the restore only:
     * a rollback needs the file unknown. Blocks the calling thread, never the main one.
     */
    fun deleteTextsLeft() = onExecutor {
        if (!store.knowFiles(textFilesThere())) Log.w(TAG, "a text file left after an import could not be recorded")
        if (!deleteTexts()) Log.w(TAG, "a text file left after an import could not be deleted")
    }

    /**
     * Runs [work] on the owner's thread and waits for it: no load, save or deletion runs in between, and
     * the calls of this class that wait for the owner ([exportTexts], [importAll]) run inside it at once.
     * A move checks that this app has no words of its own and restores in one step with it (#456); a
     * restore from a file reads what it may have to put back and writes in one step too. Never on the
     * main thread.
     */
    fun <T> exclusive(work: () -> T): T = onExecutor(work)

    /**
     * The thread a task of the owner runs on, while it runs ([inside]): a call that waits for the owner
     * made from inside one runs at once, never waiting for itself.
     */
    @Volatile private var runningOn: Thread? = null

    /** Runs [work] on [executor] and waits for it. Never on the main thread; inside a task of the owner, at once. */
    private fun <T> onExecutor(work: () -> T): T {
        if (Thread.currentThread() === runningOn) return work()
        val answer = CompletableFuture<T>()
        executor.execute {
            inside {
                if (!unlocked()) throw IllegalStateException("storage locked")
                finishForgetAll()
                work()
            }.fold(answer::complete, answer::completeExceptionally)
        }
        return answerOf(answer)
    }

    /** The data of [lang] for a thread that may wait (the keyboard's loader): never the main thread. Throws what [get] answers. */
    fun getBlocking(lang: String): PersonalStore.Loaded {
        val answer = CompletableFuture<PersonalStore.Loaded>()
        get(lang) { it.fold(answer::complete, answer::completeExceptionally) }
        return answerOf(answer)
    }

    private fun <T> answerOf(answer: CompletableFuture<T>): T = try {
        answer.get()
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    }

    /** Saves every language loaded; true when all of it is written, or the store is not used this run. */
    private fun saveAll(): Boolean {
        if (store.broken) return true
        var all = true
        for ((lang, data) in loaded) all = store.save(lang, data.words, data.model, data.capitals) && all
        return all
    }

    /** Waits until everything queued so far has run. */
    @VisibleForTesting
    internal fun await() {
        executor.submit {}.get()
    }

    companion object {
        private const val TAG = "PersonalData"

        private val WHATS = listOf(PersonalStore.WORDS, PersonalStore.MODEL)

        @Volatile private var instance: PersonalData? = null

        /** The app [instance] belongs to. */
        @Volatile private var instanceApp: Context? = null

        /**
         * The apps that ended ([appEnded]: tests only). Weak and without values: nothing here keeps an
         * ended app, or an owner, from being collected.
         */
        private val ended: MutableSet<Context> = java.util.Collections.newSetFromMap(java.util.WeakHashMap())

        /** The one stopped owner every ended app gets ([appEnded]); made when first needed. Holds no app. */
        private val stopped by lazy { neverRan() }

        /**
         * The process's one owner. Throws in any process but the app's main one ([MainProcess]).
         * The owner belongs to the app it was made for. A process has one app, so it is made once; a
         * test gets a new app each time, and the owner of the app before (its words, its files) is let
         * go here instead of answering the next test with what the last one learned (#751).
         * An app that ended ([appEnded]) never pushes out another app's owner (#780).
         */
        fun of(context: Context): PersonalData {
            val app = context.applicationContext ?: context
            instance?.takeIf { instanceApp === app }?.let { return it }
            return synchronized(this) {
                instance?.takeIf { instanceApp === app } ?: if (app in ended) stopped else make(context, app)
            }
        }

        /**
         * [app] ended: Robolectric calls [android.app.Application.onTerminate] at the end of each test,
         * Android never does on a device. A thread the test left (the corrector's loader, still
         * building) may ask [of] with this app while the next test's page holds that test's owner: it
         * gets the one stopped owner ([neverRan]), never a new one that would stop the present (#780).
         * That owner refuses every task at once (RejectedExecutionException), saves nothing and opens
         * no store: nothing is written, and nobody waits. While the app's own owner is still the
         * process's one, [of] answers with it, as before.
         */
        fun appEnded(app: Context) {
            synchronized(this) { ended.add(app) }
        }

        /** An owner whose thread is shut down before it ever starts: its store is never opened, and it holds no app. */
        private fun neverRan(): PersonalData {
            val executor = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "personal-data") }.apply { shutdown() }
            val store = PersonalStore(File(PersonalStore.NAME), File(PersonalStore.ASIDE_DIR))
            return PersonalData(store, { lang, what -> File("$lang.$what") }, { emptyList() }, executor).also { it.saver.stop() }
        }

        /** A new owner for [app], the one of another app let go first. Under the companion's lock. */
        private fun make(context: Context, app: Context): PersonalData {
            if (instance != null) {
                Log.i(TAG, "a new app: the owner of the one before is let go")
                letGo()
            }
            MainProcess.require(context, "The personal data")
            return run {
                val executor = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "personal-data") }
                val data = PersonalData(
                    PersonalStore.of(app),
                    textFile = { lang, what -> textFileOf(app.filesDir, lang, what) },
                    textLanguages = { textLanguagesIn(app.filesDir) },
                    executor = executor,
                    unlocked = { UserManagerCompat.isUserUnlocked(app) },
                    textDirs = textDirsIn(app.filesDir),
                    alsoForget = {
                        LongPressPicks.of(app).clear()
                        TypingCounts.of(app).forget() // the counts of My typing (#1179)
                    },
                    letGoOf = { TypingPrefs(app).markDictionaryChanged() },
                )
                if (!UserManagerCompat.isUserUnlocked(app)) {
                    Log.i(TAG, "storage locked: personal data waits for the unlock")
                    val receiver = object : BroadcastReceiver() {
                        override fun onReceive(c: Context, intent: Intent) {
                            app.unregisterReceiver(this)
                            data.onUnlocked()
                        }
                    }
                    ContextCompat.registerReceiver(app, receiver, IntentFilter(Intent.ACTION_USER_UNLOCKED), ContextCompat.RECEIVER_NOT_EXPORTED)
                }
                data.also {
                    instance = it
                    instanceApp = app
                }
            }
        }

        /**
         * Lets the process's owner and its store go (a test's new app): the next [of] makes new ones,
         * after what was queued on the old one has run (a save still on the timer is dropped).
         */
        @VisibleForTesting
        internal fun resetForTest() = synchronized(this) {
            letGo()
            PersonalStore.resetForTest()
        }

        /**
         * The owner stopped and let go; its store goes when [PersonalStore.of] is asked for another app.
         * What it holds is saved once more first, behind what is queued (#751), so nothing learned is lost.
         */
        private fun letGo() {
            instance?.let { old ->
                old.saver.stop() // the timer's save is not waited for: the one below writes the same
                try {
                    old.executor.execute { if (old.unlocked()) runCatching { old.saveAll() } }
                } catch (e: RejectedExecutionException) {
                    Log.i(TAG, "owner already stopped: nothing more saved")
                }
                old.executor.shutdown()
                old.executor.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)
            }
            instance = null
            instanceApp = null
        }

        /** Everything personal of [context]'s app gone (a test's clean phone): the owner and its store let go first. */
        @VisibleForTesting
        internal fun wipeForTest(context: Context) {
            resetForTest()
            val app = context.applicationContext ?: context
            app.deleteDatabase(PersonalStore.NAME)
            listOf(PersonalStore.ASIDE_DIR, PersonalStore.TEXT_COPY_DIR, PersonalStore.PENDING_NAME).forEach { File(app.noBackupFilesDir, it).deleteRecursively() }
            textDirsIn(app.filesDir).forEach(File::deleteRecursively)
        }

        /** `files/userdict/<lang>.txt` for the words, `files/personal/<lang>.txt` for the model. */
        internal fun textFileOf(filesDir: File, lang: String, what: String): File =
            File(File(filesDir, if (what == PersonalStore.WORDS) UserWords.DICT_DIR else UserWords.PERSONAL_DIR), "$lang.txt")

        /** The folders of the text files: `files/userdict/` and `files/personal/`. */
        internal fun textDirsIn(filesDir: File): List<File> = listOf(UserWords.DICT_DIR, UserWords.PERSONAL_DIR).map { File(filesDir, it) }

        /** The languages with a text file in either folder. */
        internal fun textLanguagesIn(filesDir: File): Set<String> =
            textDirsIn(filesDir).flatMap { dir ->
                dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".txt") }.map { it.name.removeSuffix(".txt") }
            }.toSet()
    }
}
