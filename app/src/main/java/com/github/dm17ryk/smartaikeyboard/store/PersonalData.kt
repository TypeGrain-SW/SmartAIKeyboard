package com.github.dm17ryk.smartaikeyboard.store

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import androidx.core.os.UserManagerCompat
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.ime.LongPressPicks
import com.github.dm17ryk.smartaikeyboard.settings.UserWords
import java.io.BufferedReader
import java.io.File
import java.io.StringReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService

/**
 * The one owner of what the keyboard learned, for the whole process (#736): the learned words and the
 * personal model of each language loaded so far ([PersonalStore.Loaded]), which the keyboard and the
 * settings pages change, the [store] that keeps them, and the one thread ([executor]) that runs every
 * open, move, merge, load, save and delete, and the [saver]'s timer. Nothing waits for it on the main
 * thread: [get] answers on the [executor]'s thread.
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
 * Before the first unlock the storage is closed: nothing is opened ([unlocked]); what is asked for
 * waits for [onUnlocked], and a closed storage is never taken for a broken database. A store that
 * cannot be used this run ([PersonalStore.broken]) gives empty data: the keyboard learns in memory for
 * that run and nothing is saved.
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
    /** What Forget all also clears outside the store (the long-press picks, #120). */
    private val alsoForget: () -> Unit = {},
) {
    private val loaded = ConcurrentHashMap<String, PersonalStore.Loaded>()

    /** Saves what changed, on [executor]: [changed] after each change, [PersonalSaver.saveNow] when the keyboard hides. */
    val saver = PersonalSaver(executor, clock) { saveAll() }

    /** Asked for before the unlock: run by [onUnlocked]. Read and written on [executor]. */
    private val waiting = ArrayList<() -> Unit>()

    /** Whether the other languages' text files were taken in, or are queued to be. On [executor] only. */
    private var restQueued = false

    /** The data of [lang], when it is loaded. */
    fun loadedOrNull(lang: String): PersonalStore.Loaded? = loaded[lang]

    /** Whether what is learned is saved this run: false while the store cannot be used. */
    val saving: Boolean get() = !store.broken

    /**
     * The data of [lang], loaded on [executor] in the order above, handed to [ready] there. Always the
     * same objects for a language, for the life of the process.
     */
    fun get(lang: String, ready: (PersonalStore.Loaded) -> Unit) {
        executor.execute { whenUnlocked { ready(load(lang)) } }
    }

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

    /** Steps 2 to 5 for [lang]; on [executor]. */
    private fun load(lang: String): PersonalStore.Loaded {
        loaded[lang]?.let { return it }
        finishForgetAll()
        takeIn(lang)
        val data = store.load(lang) ?: PersonalStore.Loaded(LearnedWords(), PersonalModel(lang))
        // A table past its cap is pruned here, not in the learn call on the typing thread (#733).
        data.model.pruneLater = { pruneOnOwner(data.model) }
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
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            Log.i(TAG, "owner stopped: the pass at the cap is dropped")
        }
    }

    /**
     * Logs how many text files the start left (one that cannot be read, or a store that failed): never
     * which words, nor which files. Such a file blocks nothing (deletions and saves go on, a note keeps
     * what it must not bring back) and is never deleted: the next start tries it again.
     */
    private fun logLeft() {
        val left = textLanguages().sumOf { lang -> listOf(PersonalStore.WORDS, PersonalStore.MODEL).count { textFile(lang, it).isFile } }
        if (left > 0) Log.w(TAG, "$left text files not taken in: kept, tried again at the next start")
    }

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
     * answer to [done] there. The store is never called while [work] runs: a lock [work] takes on the
     * words is let go before anything is written.
     */
    fun <T> with(lang: String, work: (PersonalStore.Loaded) -> T, done: (T) -> Unit) {
        executor.execute { whenUnlocked { done(work(load(lang))) } }
    }

    /**
     * A page's change to the learned words of [lang] ([change] true when it changed them): written at
     * once, not by the timer. [done] hears whether it changed anything.
     */
    fun editWords(lang: String, change: (LearnedWords) -> Boolean, done: (Boolean) -> Unit) =
        with(lang, { data ->
            val changed = change(data.words)
            if (changed && !store.broken) store.save(lang, data.words, data.model)
            changed
        }, done)

    /**
     * The user deleted [word] of [lang] on a page: forgotten in the words (into the Removed list, as the
     * form typed) and in the model, and deleted in the store, also when the words did not hold it (the
     * model or a stored row may). [done] hears what the deletion came to. One that is neither made nor
     * kept ([PersonalStore.Deleted.FAILED]) puts the word back in the words, where the page shows it
     * still; its counts in the model stay forgotten for this run.
     */
    fun deleteWord(lang: String, word: String, now: Long, done: (PersonalStore.Deleted) -> Unit) =
        with(lang, { data ->
            val forms = data.words.forget(word, now)
            data.model.forgetWord(word)
            store.deleteWord(lang, word, data.words, data.model).also { deleted ->
                if (deleted == PersonalStore.Deleted.FAILED) forms.forEach { data.words.restore(it) }
            }
        }, done)

    /**
     * The learned words of every language a page lists: [known] first, then any other with data in
     * the store or a text file left. [done] hears them, by language, in that order.
     */
    fun allWords(known: List<String>, done: (Map<String, LearnedWords>) -> Unit) {
        executor.execute {
            whenUnlocked {
                finishForgetAll()
                val others = (store.languages().orEmpty() + textLanguages() + loaded.keys).sorted()
                done((known + others).distinct().associateWith { load(it).words })
            }
        }
    }

    /**
     * Forget everything learned (#736): the forget-all line goes into the pending list first; then every
     * language loaded is let go (the keyboard asks again after the stamp), the database, the copy set aside
     * and the pending list are deleted, any text file left too, and [alsoForget] runs (the long-press
     * picks). [done] hears whether all of it was deleted. A kill on the way leaves the line: the next
     * start makes the forget all again before anything is loaded.
     */
    fun forgetAll(done: (Boolean) -> Unit) {
        executor.execute { done(forgetAllNow()) }
    }

    private fun forgetAllNow(): Boolean {
        store.markForgetAll()
        loaded.clear()
        restQueued = false
        var all = store.deleteAll()
        for (lang in textLanguages()) {
            for (what in listOf(PersonalStore.WORDS, PersonalStore.MODEL)) {
                val file = textFile(lang, what)
                all = (file.delete() || !file.exists()) && all
            }
        }
        alsoForget()
        return all
    }

    /** A forget all a run left unfinished is made first, once per process, before anything is loaded. */
    private var forgetChecked = false

    private fun finishForgetAll() {
        if (forgetChecked) return
        forgetChecked = true
        if (store.forgetAllPending()) {
            Log.i(TAG, "a forget all left unfinished: made again")
            forgetAllNow()
        }
    }

    /**
     * The words and models of every language, as a backup takes them ([BackupContents][com.github.dm17ryk.smartaikeyboard.backup.BackupContents]):
     * saved first, then written in the text formats of the files, by language. Blocks the calling
     * thread, never the main one, until [executor] answers.
     */
    fun exportTexts(): Pair<Map<String, String>, Map<String, String>> = onExecutor {
        val langs = (store.languages().orEmpty() + textLanguages() + loaded.keys).sorted()
        val data = langs.associateWith { load(it) }
        saveAll()
        val words = data.filterValues { it.words.size + it.words.removedSize > 0 }.mapValues { it.value.words.toText() }
        val models = data.filterValues { it.model.entries().count() > 1 }.mapValues { (_, d) -> StringBuilder().also(d.model::save).toString() }
        words to models
    }

    /**
     * A backup import (#736): [words] and [models] in place of everything learned, in one store
     * transaction ([PersonalStore.replaceAll]); a language missing in [words] loses its words, one missing
     * in [models] its model. The languages loaded are let go: the keyboard reads the new data after the
     * stamp. Blocks the calling thread, never the main one. False when the store did not take it.
     */
    fun importAll(words: Map<String, LearnedWords>, models: Map<String, PersonalModel>): Boolean = onExecutor {
        // Text files a build without the store left: taken in first, so a failed import loses none of
        // them; once the backup is in, one still there (unreadable) goes, never to be taken in over it.
        for (lang in textLanguages()) if (!loaded.containsKey(lang)) takeIn(lang)
        val done = store.replaceAll(words, models)
        if (done) for (lang in textLanguages()) listOf(PersonalStore.WORDS, PersonalStore.MODEL).forEach { textFile(lang, it).delete() }
        loaded.clear()
        restQueued = false
        done
    }

    /**
     * Runs [work] on the owner's thread and waits for it: no load, save or deletion runs in between, and
     * the calls of this class that wait for the owner ([exportTexts], [importAll]) run inside it at once.
     * A move checks that this app has no words of its own and restores in one step with it (#456).
     * Never on the main thread.
     */
    fun <T> exclusive(work: () -> T): T = onExecutor(work)

    /** The thread an [onExecutor] task runs on, while it runs: a call from inside it runs at once. */
    @Volatile private var runningOn: Thread? = null

    /** Runs [work] on [executor] and waits for it. Never on the main thread; inside an [onExecutor] task, at once. */
    private fun <T> onExecutor(work: () -> T): T {
        if (Thread.currentThread() === runningOn) return work()
        val answer = java.util.concurrent.CompletableFuture<T>()
        executor.execute {
            runningOn = Thread.currentThread()
            try {
                if (!unlocked()) throw IllegalStateException("storage locked")
                finishForgetAll()
                answer.complete(work())
            } catch (e: Throwable) {
                answer.completeExceptionally(e)
            } finally {
                runningOn = null
            }
        }
        return try {
            answer.get()
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        }
    }

    /** The data of [lang] for a thread that may wait (the keyboard's loader): never the main thread. */
    fun getBlocking(lang: String): PersonalStore.Loaded {
        val answer = java.util.concurrent.CompletableFuture<PersonalStore.Loaded>()
        get(lang) { answer.complete(it) }
        return answer.get()
    }

    /** Saves every language loaded; true when all of it is written, or the store is not used this run. */
    private fun saveAll(): Boolean {
        if (store.broken) return true
        var all = true
        for ((lang, data) in loaded) all = store.save(lang, data.words, data.model) && all
        return all
    }

    /** Waits until everything queued so far has run. */
    @VisibleForTesting
    internal fun await() {
        executor.submit {}.get()
    }

    companion object {
        private const val TAG = "PersonalData"

        @Volatile private var instance: PersonalData? = null

        /** The process's one owner. Throws in any process but the app's main one ([MainProcess]). */
        fun of(context: Context): PersonalData = instance ?: synchronized(this) {
            instance ?: run {
                MainProcess.require(context, "The personal data")
                val app = context.applicationContext ?: context
                val executor = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "personal-data") }
                val data = PersonalData(
                    PersonalStore.of(app),
                    textFile = { lang, what -> textFileOf(app.filesDir, lang, what) },
                    textLanguages = { textLanguagesIn(app.filesDir) },
                    executor = executor,
                    unlocked = { UserManagerCompat.isUserUnlocked(app) },
                    alsoForget = { LongPressPicks.of(app).clear() },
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
                data.also { instance = it }
            }
        }

        /**
         * Lets the process's owner and its store go (a test's new app): the next [of] makes new ones,
         * after what was queued on the old one has run (a save still on the timer is dropped).
         */
        @VisibleForTesting
        internal fun resetForTest() = synchronized(this) {
            instance?.let { old ->
                old.saver.stop() // a save left on the timer is dropped, not waited for
                old.executor.shutdown()
                old.executor.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)
            }
            instance = null
            PersonalStore.resetForTest()
        }

        /** Everything personal of [context]'s app gone (a test's clean phone): the owner and its store let go first. */
        @VisibleForTesting
        internal fun wipeForTest(context: Context) {
            resetForTest()
            val app = context.applicationContext ?: context
            app.deleteDatabase(PersonalStore.NAME)
            listOf(PersonalStore.ASIDE_DIR, PersonalStore.TEXT_COPY_DIR, PersonalStore.PENDING_NAME).forEach { File(app.noBackupFilesDir, it).deleteRecursively() }
            listOf(UserWords.DICT_DIR, UserWords.PERSONAL_DIR).forEach { File(app.filesDir, it).deleteRecursively() }
        }

        /** `files/userdict/<lang>.txt` for the words, `files/personal/<lang>.txt` for the model. */
        internal fun textFileOf(filesDir: File, lang: String, what: String): File =
            File(File(filesDir, if (what == PersonalStore.WORDS) UserWords.DICT_DIR else UserWords.PERSONAL_DIR), "$lang.txt")

        /** The languages with a text file in either folder. */
        internal fun textLanguagesIn(filesDir: File): Set<String> =
            listOf(UserWords.DICT_DIR, UserWords.PERSONAL_DIR).flatMap { dir ->
                File(filesDir, dir).listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".txt") }.map { it.name.removeSuffix(".txt") }
            }.toSet()
    }
}
