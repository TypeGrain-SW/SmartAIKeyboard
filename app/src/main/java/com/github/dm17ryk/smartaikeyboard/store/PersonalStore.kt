package com.github.dm17ryk.smartaikeyboard.store

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.annotation.WorkerThread
import com.github.dm17ryk.smartaikeyboard.engine.ForgottenWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * The personal store (#644 stage 4, #719): what the keyboard learned from the user, per language, as
 * one SQLite database ([NAME] in the app's databases folder) instead of the text files of
 * `files/userdict/` and `files/personal/`. It is the durable copy only: a language is read once into
 * [LearnedWords] and [PersonalModel], which answer every lookup; nothing is queried on a key press.
 * The app reaches it only through the owner of the personal data ([PersonalData], #736), on its
 * thread; it has one store per process ([of]).
 *
 * Privacy:
 * - A word the user deletes ([deleteWord]) is deleted from every table in one transaction (Dmitry on
 *   #644), but from the Removed list ([StoreRows], `removed_word`): that list is the one the user sees
 *   on the dictionary page, to restore a word and to keep the keyboard from learning it back.
 *   Taking a word off that list ([dropRemoved], [clearRemoved]) leaves no trace of it.
 * - `secure_delete` is on, so deleted rows are overwritten with zeros (where SQLite does not turn it
 *   on, a VACUUM after each delete rewrites the file), and the write-ahead log is checkpointed and
 *   truncated after every delete, so the deleted text stays neither in free pages nor in the `-wal`
 *   file. A checkpoint a reader kept from finishing, or one an error stopped (a full disk), is owed
 *   and finished at the next use; every open checkpoints too, for a run that died owing one.
 * - Every deletion is first kept in a list outside the database ([PendingDeletions], #727), then made
 *   in the store, which notes its random id (never the word) in the same transaction, on disk at the
 *   commit (synchronous FULL), and taken off the list: one the store cannot make waits there, and is
 *   made before any [save] and at the next [load], on the data loaded, before the user types. One the
 *   store made whose line stays (its note for the text files, or the list, not written) is never
 *   made again, in this run or the next, so a word the user added again since stays.
 * - A text file already moved or merged in that is still there (a kill before its delete: its SHA-256
 *   is recorded) is deleted with any delete of a word of its language: it is a plain copy of the words.
 *   The store keeps only the length and the hash of each file it took in, never its words.
 * - [deleteAll] deletes the database files and the copy set aside; any delete of a word deletes that copy.
 * - The text files of a language are copied into `no_backup/` ([TEXT_COPY_DIR], [TextCopy]) before
 *   their first move or merge, a safety net kept for [TextCopy.DAYS] days: every deletion is made on that copy
 *   too, before it counts as made, and [deleteAll] and the deletion of its language delete it.
 * - Android backup and device transfer leave the files out (both backup rule files).
 *
 * A database this version cannot use is never deleted:
 * - Damaged (SQLite says it is corrupt): moved aside, as one set of files in a folder of its own in
 *   `no_backup/` ([ASIDE_DIR]), with one log line that holds no words. Only the newest set is kept,
 *   for [ASIDE_DAYS] days, and none once a word is deleted (a copy would still hold it). The next run
 *   makes a new database.
 * - Made by a newer version: left where it is, untouched; its version is read before SQLite opens it
 *   for writing, from the file's header, and through a read-only open when a log is beside it (the
 *   version may be only there; that open may touch the `-shm` index, never the database or the log).
 * - Any other error at open (a full disk, an I/O error, a locked file): left where it is; the next
 *   start tries again.
 * In each case the store does nothing for the rest of the run ([broken]): the keyboard types without
 * personal data until then.
 *
 * Every method does disk work: call it on a worker thread, never on the main thread or on a key press.
 * One connection serves the store, so a setting made on it holds for every statement.
 */
@WorkerThread
class PersonalStore(
    private val file: File,
    private val asideDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    /** The text file of [what] ([WORDS], [MODEL]) of a language, which a move-in deletes; null when none is known. */
    private val textFile: (lang: String, what: String) -> File? = { _, _ -> null },
    /** Where the deletions the store does not hold yet are kept ([PendingDeletions]); null keeps none. */
    pendingFile: File? = null,
    /** Where the text files are copied before their first move ([TextCopy]); null keeps no copy. */
    textCopyDir: File? = null,
) : Closeable {
    private var db: SQLiteDatabase? = null

    private val textCopy = textCopyDir?.let { TextCopy(it, clock) }

    private val pending = pendingFile?.let(::PendingDeletions)

    /**
     * The deletions made while a text file of their language was still to be moved in ([TEXT_NOTES_NAME],
     * beside the pending list), in the order of the pending list: made on what is read from that file,
     * and only on that, until every text file of the language is moved in or gone ([noteHeld], [finishNotes]).
     */
    private val textNotes = pendingFile?.let { PendingDeletions(File(it.parentFile, TEXT_NOTES_NAME)) }

    /** How many deletions in a row could not delete a left-over text file ([deleteLeftOvers]). */
    private var leftOversKeptInARow = 0

    /** SQLite reported the open database damaged ([DatabaseErrorHandler]). */
    @Volatile private var damaged = false

    /** Whether SQLite turned `secure_delete` on for the connection; when not, deletes are followed by a VACUUM. */
    private var secureDeleteOn = false

    /** A checkpoint after a delete could not finish (a reader held the log): it is tried again at the next use. */
    private var checkpointOwed = false

    /** How many times in a row the checkpoint was left owed ([owe]); 0 once one finishes. */
    @get:VisibleForTesting
    internal var owedInARow = 0
        private set

    /** The database could not be used this run: every read gives null and every write false. */
    @get:Synchronized
    var broken: Boolean = false
        private set

    /** The steps of [moveIn] a test can make fail, as if the app were killed right there. */
    @VisibleForTesting
    internal enum class Step {
        /** Between the learned and the removed words, or the counts and the touches: inside the transaction. */
        ROWS,

        /** After the rows are marked moved, before the transaction commits. */
        BEFORE_COMMIT,

        /** Committed (synchronous FULL: in the log for good), not checkpointed. */
        AFTER_COMMIT,

        /** Checkpointed, the text file not yet deleted. */
        AFTER_CHECKPOINT,
    }

    @VisibleForTesting
    internal var failAt: Step? = null

    @VisibleForTesting
    internal class InjectedFailure(step: Step) : RuntimeException("failed at $step")

    /** A test turns `secure_delete` off, to see the VACUUM take its place. */
    @VisibleForTesting
    internal var wantSecureDelete = true

    /** The next this many checkpoints do not run and report a reader in the way, as SQLite does then. */
    @VisibleForTesting
    internal var busyCheckpoints = 0

    /** The next checkpoint throws this, as SQLite does when the disk fills while it copies pages. */
    @VisibleForTesting
    internal var checkpointError: SQLiteException? = null

    /** The next this many saves fail in the database, as on a full disk. */
    @VisibleForTesting
    internal var failingSaves = 0

    /** The next this many deletions fail in the database, as on a full disk. */
    @VisibleForTesting
    internal var failingDeletions = 0

    /** Runs inside each deletion's transaction, on its connection: a test reads the settings there. */
    @VisibleForTesting
    internal var insideDeletion: ((SQLiteDatabase) -> Unit)? = null

    /** The connection's `PRAGMA synchronous` now (1 NORMAL, 2 FULL); -1 when the store cannot be used. */
    @VisibleForTesting
    @Synchronized
    internal fun synchronousNow(): Int = using(-1) { db ->
        db.rawQuery("PRAGMA synchronous", null).use { if (it.moveToFirst()) it.getInt(0) else -1 }
    }

    /** The rows the last [save] wrote or deleted. */
    @VisibleForTesting
    internal var lastSavedRows = 0

    /** For the bench: the bytes in the write-ahead log, which is then emptied (TRUNCATE); -1 when the store cannot be used. */
    @VisibleForTesting
    @Synchronized
    internal fun logBytesThenEmpty(): Long = using(-1L) { db ->
        val bytes = File(file.path + "-wal").length()
        query(db, "PRAGMA wal_checkpoint(TRUNCATE)")
        bytes
    }

    // ------------------------------------------------------------ reading

    /** The next this many reads (a language's words, or the languages stored) fail in the database, as on an I/O error. */
    @VisibleForTesting
    internal var failingReads = 0

    /** Every read of this language's words fails in the database while it is set, as on an I/O error. */
    @VisibleForTesting
    internal var failingLanguage: String? = null

    private fun failRead(lang: String? = null) {
        if (lang != null && lang == failingLanguage) throw android.database.sqlite.SQLiteDiskIOException("injected")
        if (failingReads > 0) {
            failingReads--
            throw android.database.sqlite.SQLiteDiskIOException("injected")
        }
    }

    /**
     * The learned words of [lang]: empty when none are stored; null when the store cannot be used this
     * run, or could not read them this time (then not [broken]).
     */
    @Synchronized
    fun loadWords(lang: String): LearnedWords? = using(null) {
        failRead(lang)
        StoreRows.readWords(it, lang)
    }

    /** The personal model of [lang]: empty when none is stored; null when the store cannot be used this run. */
    @Synchronized
    fun loadModel(lang: String): PersonalModel? = using(null) { StoreRows.readModel(it, lang) }

    /** Whether the text file [what] ([WORDS], [MODEL]) of [lang] was moved in; null when the store cannot be used. */
    @Synchronized
    fun isMoved(lang: String, what: String): Boolean? = using(null) { StoreRows.isMoved(it, lang, what) }

    /** The capitals the user keeps on words of [lang] (#679): empty when none are stored; null when the store cannot be used this run. */
    @Synchronized
    fun loadCapitals(lang: String): LearnedCapitals? = using(null) { StoreRows.readCapitals(it, lang) }

    /** The learned words, the personal model and the capitals of one language, as [load] gives them. */
    class Loaded(val words: LearnedWords, val model: PersonalModel, val capitals: LearnedCapitals = LearnedCapitals())

    /**
     * The learned words and the personal model of [lang], with every deletion still pending for it
     * ([PendingDeletions], from a run the store failed in) made on them first, then in the store: the
     * user never sees a word they deleted, whether the store holds the deletion yet or not. One the store
     * made already ([madeInStore]) is in what it loaded: it is not made again, over a word added since. Nor
     * is one an older build stored the word after ([overtaken], #841).
     * Null when the store cannot be used this run (the pending deletions wait for a run it can be).
     */
    @Synchronized
    fun load(lang: String): Loaded? {
        if (textCopy?.expire() == false) Log.w(TAG, "the copy of the text files is past its days and could not be deleted")
        val words = loadWords(lang) ?: return null
        val model = loadModel(lang) ?: return null
        val capitals = loadCapitals(lang) ?: return null
        var loaded = Loaded(words, model, capitals)
        for (d in pending?.of(lang).orEmpty()) if (!madeInStore(d) && !overtaken(d)) loaded = forgetLoaded(d, loaded, timeOf(d, clock()))
        runPending(lang, loaded.words, loaded.model)
        return loaded
    }

    /**
     * When the user made [d]: what a deletion made only now is kept with, in the Removed list too, so that it holds
     * against what came before it and not what came after (#750). [unknown] for a line without its time, or with one
     * still to come (a clock that was ahead).
     */
    private fun timeOf(d: PendingDeletions.Deletion, unknown: Long): Long = if (d.at in 1..clock()) d.at else unknown

    /** [d] made on what was just loaded, as the user made it then, [at] ([timeOf]). */
    private fun forgetLoaded(d: PendingDeletions.Deletion, loaded: Loaded, at: Long): Loaded {
        when (d.action) {
            PendingDeletions.Action.WORD -> {
                loaded.words.forget(d.word, at)
                loaded.model.forgetWord(d.word)
                loaded.capitals.forgetWord(ForgottenWord(d.word))
            }
            PendingDeletions.Action.NAME, PendingDeletions.Action.NAME_ROW -> {
                val gone = ForgottenWord(d.word)
                val spellings = loaded.capitals.forgetWord(gone).keys
                if (d.action == PendingDeletions.Action.NAME) {
                    loaded.words.forgetName(d.word, spellings, at)
                    loaded.model.forgetWord(d.word)
                } else {
                    // Without the counts: no learned word is forgotten either, the row and the mark are all.
                    (listOf(d.word) + spellings).forEach { loaded.words.removeName(it, at) }
                }
            }
            PendingDeletions.Action.REMOVED -> loaded.words.dropRemoved(d.word)
            PendingDeletions.Action.CLEAR_REMOVED -> loaded.words.clearRemoved()
            PendingDeletions.Action.LANGUAGE -> return Loaded(LearnedWords(), PersonalModel(d.lang))
            // Forget all ([markForgetAll]): nothing of any language is left.
            PendingDeletions.Action.ALL -> return Loaded(LearnedWords(), PersonalModel(loaded.model.lang))
        }
        return loaded
    }

    // ------------------------------------------------------------ writing

    /**
     * Writes what changed in [words] and [model] of [lang] since the last save ([LearnedWords.takeChanges],
     * [PersonalModel.takeChanges]), in one transaction, reading no other row; nothing when nothing changed.
     * The deletions still pending for [lang] are made first: a save never writes before them, so a word
     * deleted and then added again is stored as added again. False when it was not written: the changes
     * are kept for the next save.
     */
    @Synchronized
    fun save(lang: String, words: LearnedWords, model: PersonalModel, capitals: LearnedCapitals? = null): Boolean {
        if (!runPending(lang, words, model)) return false
        val wordChanges = words.takeChanges()
        val modelChanges = model.takeChanges()
        val capitalChanges = capitals?.takeChanges()
        if (wordChanges.isEmpty && modelChanges.isEmpty && capitalChanges?.isEmpty != false) {
            lastSavedRows = 0
            return true
        }
        var saved = false
        try {
            saved = using(false) { db ->
                if (failingSaves > 0) {
                    failingSaves--
                    throw SQLiteFullException("injected")
                }
                val now = clock()
                lastSavedRows = db.inTransaction {
                    StoreRows.writeWordChanges(db, lang, words, wordChanges, now) +
                        StoreRows.writeModelChanges(db, lang, model, modelChanges, now) +
                        (if (capitals != null && capitalChanges != null) StoreRows.writeCapitalChanges(db, lang, capitals, capitalChanges, now) else 0)
                }
                true
            }
        } finally {
            if (!saved) {
                words.giveBack(wordChanges)
                model.giveBack(modelChanges)
                if (capitals != null && capitalChanges != null) capitals.giveBack(capitalChanges)
            }
        }
        return saved
    }

    /**
     * Stores [words] in place of the learned and removed words of [lang]. The deletions still pending for
     * [lang] are made first, as in [save], so a word the user added again after one is stored as added
     * again; while one of them cannot be made, nothing is written. False when nothing was written.
     */
    @Synchronized
    fun replaceWords(lang: String, words: LearnedWords): Boolean {
        if (!runPending(lang, words, null)) return false
        val changes = words.takeChanges() // all of them written now
        val written = using(false) { db ->
            db.inTransaction { StoreRows.writeWords(db, lang, words, clock()) }
            true
        }
        if (!written) words.giveBack(changes)
        return written
    }

    /** Stores [model] in place of the personal model of [lang], the pending deletions first as in [replaceWords]. */
    @Synchronized
    fun replaceModel(lang: String, model: PersonalModel): Boolean {
        if (!runPending(lang, null, model)) return false
        val changes = model.takeChanges() // all of them written now
        val written = using(false) { db ->
            db.inTransaction { StoreRows.writeModel(db, lang, model, clock()) }
            true
        }
        if (!written) model.giveBack(changes)
        return written
    }

    /** Stores [capitals] in place of the capitals of [lang], the pending deletions first as in [replaceWords]. */
    @Synchronized
    fun replaceCapitals(lang: String, capitals: LearnedCapitals): Boolean {
        if (!runPending(lang, null, null)) return false
        val changes = capitals.takeChanges() // all of them written now
        val written = using(false) { db ->
            db.inTransaction { StoreRows.writeCapitals(db, lang, capitals, clock()) }
            true
        }
        if (!written) capitals.giveBack(changes)
        return written
    }

    /** What the last [moveWordsIn] or [moveModelIn] did with its text file. */
    @VisibleForTesting
    internal enum class Took {
        /** There was no file, or it could not be read, or the store could not be used. */
        NOTHING,

        /** The language's first: its rows put in place of the store's, the language marked moved. */
        MOVED,

        /** The store has rows of it (a build without the store wrote the file, or the store is newer): merged ([TextMerge]). */
        MERGED,

        /** Moved or merged before (its hash is known): only deleted. */
        LEFT_OVER,
    }

    @VisibleForTesting
    internal var lastTook = Took.NOTHING

    /**
     * The deletions of [lang] noted for its text files ([textNotes]) and still pending, in their order:
     * what a text file read now must not bring back ([textMadeOn]). Taken before [runPending], which may
     * end the pending lines.
     */
    private fun textDeletions(lang: String): List<PendingDeletions.Deletion> {
        // The notes in their order, repeats too; then the pending lines that are no note (the same
        // deletion has the same id in both lists). The notes are written in the order of the pending
        // list ([runPending]), and one written takes every one before it along: the lines without a
        // note come after every note, as they come in the list.
        val notes = textNotes?.of(lang).orEmpty()
        val waiting = pending?.of(lang).orEmpty()
        val unnoted = waiting.filter { it !in notes }
        // One an older build stored the word after is not made ([runPending]), on a text file neither (#841); nor
        // one made in the store already, on a text file that has the word from after it.
        return (notes + unnoted).filterNot { it in waiting && overtaken(it) || usedInText(it) }
    }

    /**
     * [made] ([textDeletions]) made on [words] and [model] just read from a text file: they are changed. One whose
     * time is not known is the oldest there is: the store made it already, so a word the user asked for by hand that
     * the store holds came after it (#750).
     */
    private fun textMadeOn(made: List<PendingDeletions.Deletion>, words: LearnedWords, model: PersonalModel): Loaded =
        made.fold(Loaded(words, model)) { loaded, d -> forgetLoaded(d, loaded, timeOf(d, 0L)) }

    /**
     * Whether a pending line [d] may end as far as the text files go: a note for them holds it on disk,
     * or no text file of its language is left ([textLeftNow]). Notes [d] when it is not noted yet (once,
     * a line without an id too): the moves make it on what is read from a text file, and only on that
     * ([textMadeOn]); the store makes it at once all the same, so a text file left never holds a
     * deletion back, nor any save.
     */
    private fun noteHeld(d: PendingDeletions.Deletion, textLeftNow: Boolean): Boolean {
        val notes = textNotes ?: return true
        if (!textLeftNow) return true
        return if (d in notes.of(d.lang)) notes.flush() else notes.add(d)
    }

    /** Whether the store made [d] already ([StoreRows.markMade]); never known for a line without an id. */
    private fun madeInStore(d: PendingDeletions.Deletion): Boolean =
        d.id.isNotEmpty() && using(false) { StoreRows.isMade(it, d.id) }

    /**
     * Whether the word of the pending line [d] was stored after the user deleted it, and [d] is not made yet
     * (#841): this build stores nothing over a pending line, so an older build, which does not read the line,
     * did: in the store, or in a words file still to be taken in ([usedInText]). The user added, used or brought
     * the word back there, and it stays. So it does where that cannot be told: the row was written for another
     * reason (an old text file merged in there), or the line's time is still to come, by a clock that was ahead.
     * Never for a deletion of this run ([deletedHere]), a line without its time, or a deletion of no word. A name
     * deleted without its counts takes only the capital rows, so of the store only those tell.
     */
    private fun overtaken(d: PendingDeletions.Deletion): Boolean {
        if (d.at <= 0 || d.id in deletedHere || madeInStore(d)) return false
        if (d.at > clock() || usedInText(d)) return true
        return using(false) { StoreRows.lastWritten(it, d.lang, d.word, learned = d.action != PendingDeletions.Action.NAME_ROW) > d.at }
    }

    /** Whether the words file of the deletion's language, still to be taken in, has its word added or used after it (#841). */
    private fun usedInText(d: PendingDeletions.Deletion): Boolean {
        if (d.at <= 0) return false
        val text = textFile(d.lang, WORDS)?.takeIf { it.isFile }?.let(TextFile::of) ?: return false
        val gone = ForgottenWord(d.word)
        return LearnedWords.parse(text.text).entries().any { gone.isWord(it.word) && maxOf(it.added, it.lastUsed) > d.at }
    }

    /** The ids of the deletions of this run: no older build ran since, so none is [overtaken], whatever the clock says. */
    private val deletedHere = HashSet<String>()

    /** Drops the notes of [lang] for its text files ([noteHeld]) once none is left to move in. */
    private fun finishNotes(lang: String) {
        val notes = textNotes ?: return
        val mine = notes.of(lang)
        if (mine.isEmpty() || textLeft(lang)) return
        for (d in mine) if (!notes.done(d)) return
    }

    /**
     * Whether a text file of [lang] is still to be taken in: a file (a folder of its name is not one)
     * whose hash the store does not know (neither moved nor merged), or that cannot be read. True when
     * the store cannot tell.
     */
    private fun textLeft(lang: String): Boolean = listOf(WORDS, MODEL).any { what -> textFile(lang, what)?.let { fileLeft(lang, what, it) } ?: false }

    /**
     * Whether the text [file] of [what] of [lang] is still to be taken in: there (a folder of its name is
     * not a file), and its hash unknown to the store (neither moved nor merged, nor one Forget all could
     * not delete, [knowFiles]), or it cannot be read. True when the store cannot tell.
     */
    @Synchronized
    internal fun fileLeft(lang: String, what: String, file: File): Boolean =
        file.isFile && using(true) { db ->
            !thrownAway(db, lang, what, file) && TextFile.of(file).let { it == null || !StoreRows.knownFile(db, lang, what, it.sha256) }
        }

    /**
     * Forget all could not delete these text files (#751): their hashes go into the store (new and empty
     * then), in one durable transaction, so a take-in only ever deletes them ([Took.LEFT_OVER]) and never
     * reads them in: the forget all can end, and is not made again at each start over what was learned
     * since. One that cannot be read has no hash: it is recorded by its time and length ([unreadMark]), so it is
     * thrown away unread as soon as it can be ([takeIn], #750), and a file written there later is not. False when
     * the store cannot write.
     */
    @Synchronized
    fun knowFiles(files: List<Triple<String, String, File>>): Boolean {
        if (files.isEmpty()) return true
        val marks = files.map { (_, _, file) -> TextFile.of(file)?.sha256 ?: unreadMark(file) }
        return using(false) { db ->
            durably(db) {
                files.forEachIndexed { i, (lang, what, file) -> StoreRows.recordFile(db, lang, what, marks[i], file.length(), clock()) }
            }
            true
        }
    }

    /**
     * What stands for the hash of a [file] that cannot be read ([knowFiles]): its time and length. Never a
     * SHA-256, and never the same for a file written there later.
     */
    private fun unreadMark(file: File): String = "unread:${file.lastModified()}:${file.length()}"

    /** Whether [file] is one to be thrown away unread ([knowFiles]). */
    private fun thrownAway(db: SQLiteDatabase, lang: String, what: String, file: File): Boolean =
        file.isFile && StoreRows.knownFile(db, lang, what, unreadMark(file))

    /**
     * Takes the learned words of [lang] in from the text [file] ([read] gives them from its text), then
     * deletes [file]: the language's first move, a merge of a file written since by a build without the
     * store, or the delete of a left-over. True once the file is gone (or was never there) and what it
     * held is stored for good. See [takeIn].
     */
    @Synchronized
    fun moveWordsIn(lang: String, file: File, read: (String) -> LearnedWords): Boolean =
        takeIn(
            lang, WORDS, file, { text, made -> textMadeOn(made, read(text), PersonalModel(lang)).words },
            move = { db, words -> StoreRows.writeWords(db, lang, words, clock()) { step(Step.ROWS) } },
        ) { db, later, text -> mergeWords(db, lang, later, text) }

    /** As [moveWordsIn], for the personal model of [lang] ([read] gives it from the text of [file]). */
    @Synchronized
    fun moveModelIn(lang: String, file: File, read: (String) -> PersonalModel): Boolean =
        takeIn(
            lang, MODEL, file, { text, made -> textMadeOn(made, LearnedWords(), read(text)).model },
            move = { db, model -> StoreRows.writeModel(db, lang, model, clock()) { step(Step.ROWS) } },
        ) { db, later, text -> mergeModel(db, lang, later, text) }

    /**
     * Takes the text [file] of [what] of [lang] in, by its SHA-256 (the clock never tells files apart):
     * - a hash moved or merged before: a left-over of a kill before its delete; only deleted;
     * - one Forget all or a restore could not read ([thrownAway]): only deleted too, never read (#750);
     * - else, the language's first, with nothing in the store it would replace ([firstMove]): [move]
     *   puts its rows in the store and it is marked moved;
     * - else (a file a build without the store wrote since, or one the store has newer rows than):
     *   [merge] merges it, the store's Removed list holding; a language's first file is copied first
     *   here too, and a copy that cannot be kept leaves it for the next try.
     * The rows and the file's hash are written in one transaction, made durable (synchronous FULL,
     * then a checkpoint) before [file] is deleted. A kill at any point leaves either the file with
     * nothing of it stored (the rows, if any, roll back), or all of it stored with its hash, the file
     * maybe still there, which the next call then only deletes: nothing is added twice.
     */
    private fun <T> takeIn(
        lang: String,
        what: String,
        file: File,
        read: (text: String, made: List<PendingDeletions.Deletion>) -> T,
        move: (SQLiteDatabase, T) -> Int,
        merge: (SQLiteDatabase, T, TextFile) -> Unit,
    ): Boolean {
        lastTook = Took.NOTHING
        if (using(false) { db -> thrownAway(db, lang, what, file) }) {
            lastTook = Took.LEFT_OVER
            if (file.delete()) finishNotes(lang)
            return !file.isFile
        }
        val text = TextFile.of(file) ?: return !file.isFile
        // What [read] gives has the deletions noted for the text files and still pending made on it
        // ([textMadeOn]), taken before the pending ones are made in the store (which may end their lines).
        val made = textDeletions(lang)
        if (!runPending(lang, null, null)) return false
        val taken = using(false) { db ->
            when {
                StoreRows.knownFile(db, lang, what, text.sha256) -> lastTook = Took.LEFT_OVER
                firstMove(db, lang, what) -> {
                    // The file as it was, kept before the first move, with what was deleted since made on it.
                    if (!keepCopy(lang, what, text, made)) return@using false
                    val data = read(text.text, made)
                    durably(db) {
                        StoreRows.markMoved(db, lang, what, move(db, data), clock())
                        StoreRows.recordFile(db, lang, what, text.sha256, text.length, clock())
                    }
                    lastTook = Took.MOVED
                }
                else -> {
                    // A language's first file of [what] is copied before a merge too (#751): merged because
                    // the store has rows already (a first move that failed, the run learned into the store),
                    // it is where the copy is worth most. Not a file a build without the store wrote after
                    // a move: the copy of the first one is kept.
                    if (!StoreRows.isMoved(db, lang, what) && !keepCopy(lang, what, text, made)) return@using false
                    merge(db, read(text.text, made), text)
                    lastTook = Took.MERGED
                }
            }
            file.delete() || !file.isFile
        }
        finishNotes(lang)
        return taken
    }

    /**
     * Whether a text file of [what] of [lang] may be moved in place of the store's rows: never moved
     * before, and the store holds nothing it would replace, neither rows of [what] nor, for the model, a
     * Removed list that must hold over the file's counts. Otherwise it is merged (#736): the store's
     * rows may be newer than the file (a language learned in the store before a build without it wrote
     * the file, an import, or a run after a first move that failed), and a file never replaces them.
     */
    private fun firstMove(db: SQLiteDatabase, lang: String, what: String): Boolean {
        if (StoreRows.isMoved(db, lang, what)) return false
        val tables = if (what == WORDS) StoreRows.WORD_TABLES else StoreRows.MODEL_TABLES + "removed_word"
        return !StoreRows.hasRows(db, lang, tables)
    }

    /**
     * Keeps the copy of [text] ([TextCopy]) with [made] made on it. False when it cannot be kept: the
     * file is not moved this time (it stays, the next start tries again).
     */
    private fun keepCopy(lang: String, what: String, text: TextFile, made: List<PendingDeletions.Deletion>): Boolean {
        val copy = textCopy ?: return true
        if (copy.keep(lang, what, text.bytes) && made.all(copy::scrub)) return true
        Log.w(TAG, "the copy of a text file of $lang could not be kept: not moved this time")
        return false
    }

    /** A text file as read once: its [text], and the [length] and [sha256] (hex) of its bytes. */
    internal class TextFile private constructor(val bytes: ByteArray) {
        val text = String(bytes, Charsets.UTF_8)
        val length = bytes.size.toLong()
        val sha256: String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        companion object {
            /** [file] read, null when it is not there or cannot be read. */
            fun of(file: File): TextFile? = try {
                if (file.isFile) TextFile(file.readBytes()) else null
            } catch (e: IOException) {
                null
            }
        }
    }

    /**
     * Writes in one transaction with synchronous FULL, then checkpoints: once this returns the
     * transaction is in the database file, or (a reader in the way) in the log for good, the checkpoint
     * owed. A test makes it fail at each [Step].
     */
    private fun durably(db: SQLiteDatabase, committed: () -> Unit = {}, write: () -> Unit) {
        db.execSQL("PRAGMA synchronous = FULL")
        try {
            db.inTransaction {
                write()
                step(Step.BEFORE_COMMIT)
            }
            committed()
            step(Step.AFTER_COMMIT)
            checkpoint(db)
        } finally {
            db.execSQL("PRAGMA synchronous = NORMAL")
        }
        step(Step.AFTER_CHECKPOINT)
    }

    /**
     * Merges the [later] words of [lang] ([TextMerge.words]) and records the file's hash, in one
     * transaction. Each word the file deletes ([TextMerge.MergedWords.deleted]) is deleted as the user deletes one: kept in the
     * pending list first (with an id, as every line), deleted from every table of the store with the
     * ids noted made in the same transaction ([StoreRows.markMade]), the file scrubbed, the copy set
     * aside deleted, and only then taken off the pending list. A word already pending gets no second
     * line: [takeIn] made every pending line before this. A line has the time of the deletion in the file, not of the merge (#750). A kill before the commit leaves the lines to
     * be made at the next load (the merge rolled back); one after it leaves them known as made, so
     * none is made again over a word added since.
     */
    private fun mergeWords(db: SQLiteDatabase, lang: String, later: LearnedWords, text: TextFile) {
        // Merged before any line is written: a word that stays (added by hand since, #750) must get none, or a
        // kill before the commit would delete it at the next load.
        val merged = TextMerge.words(StoreRows.readWords(db, lang), later)
        val removed = merged.deleted
        // No list: no lines, so no ids to mark made (none would ever be forgotten).
        val list = pending
        val already = list?.of(lang).orEmpty().filter { it.action == PendingDeletions.Action.WORD }.mapTo(HashSet()) { it.word }
        val deletions = if (list == null) emptyList() else merged.deletedAt.filterKeys { it !in already }.map { (word, at) -> deletion(PendingDeletions.Action.WORD, lang, word, at) }
        list?.addAll(deletions)
        if (removed.isNotEmpty()) deleteAside()
        durably(db) {
            val now = clock()
            val model = StoreRows.readModel(db, lang)
            for (word in removed) {
                model.forgetWord(word)
                StoreRows.deleteWord(db, lang, word, merged.words, model, now)
            }
            step(Step.ROWS)
            StoreRows.writeWords(db, lang, merged.words, now)
            StoreRows.recordFile(db, lang, WORDS, text.sha256, text.length, now)
            deletions.forEach { StoreRows.markMade(db, it.id) }
        }
        if (removed.isNotEmpty() && !secureDeleteOn) {
            db.execSQL("VACUUM")
            checkpointOrOwe(db)
        }
        // The lines end once their notes for the text files are on disk, as any ([runPending]).
        if (deletions.isNotEmpty()) runPending(lang, null, null)
    }

    /**
     * Merges the [later] model of [lang] ([TextMerge.model], the store's Removed list holding) and records
     * the file's hash, in one transaction.
     */
    private fun mergeModel(db: SQLiteDatabase, lang: String, later: PersonalModel, text: TextFile) {
        durably(db) {
            val now = clock()
            val removed = StoreRows.readWords(db, lang).removedEntries().map { it.word }
            val merged = TextMerge.model(lang, StoreRows.readModel(db, lang), later, removed)
            StoreRows.writeModel(db, lang, merged, now) { step(Step.ROWS) }
            StoreRows.recordFile(db, lang, MODEL, text.sha256, text.length, now)
        }
    }

    // ------------------------------------------------------------ forgetting

    /**
     * The user deleted [word] in [lang]: the caller already took it out of [words] (into the Removed
     * list, [LearnedWords.forget]) and out of [model] ([PersonalModel.forgetWord]). Deletes every row
     * that holds it, as the store finds them, but its row in the Removed list, which is stored as
     * [words] has it, in one transaction, then scrubs the file. Deletes the copy set aside and a
     * left-over text file of [lang] already moved in. See [deleting] for what it returns.
     */
    @Synchronized
    fun deleteWord(lang: String, word: String, words: LearnedWords, model: PersonalModel): Deleted =
        deleting(deletion(PendingDeletions.Action.WORD, lang, word, clock()), words, model)

    /**
     * The user deleted the name [word] in [lang] (#811), which is no learned word: the caller already put it on
     * the Removed list ([LearnedWords.forgetName]), and took its counts out of [model] when [withCounts]. As
     * [deleteWord]: the line is pending first, then the rows that hold the word are deleted and the Removed
     * list is stored as [words] has it. Without [withCounts] only the capital rows go: the counts, pairs and
     * phrases of the word stay.
     */
    @Synchronized
    fun deleteName(lang: String, word: String, words: LearnedWords, model: PersonalModel, withCounts: Boolean = true): Deleted =
        deleting(deletion(if (withCounts) PendingDeletions.Action.NAME else PendingDeletions.Action.NAME_ROW, lang, word, clock()), words, model)

    /** Takes [word] off the Removed list of [lang], and out of every note there, leaving no trace of it. */
    @Synchronized
    fun dropRemoved(lang: String, word: String): Deleted =
        deleting(deletion(PendingDeletions.Action.REMOVED, lang, word))

    /** Empties the Removed list of [lang], leaving no trace of its words. */
    @Synchronized
    fun clearRemoved(lang: String): Deleted =
        deleting(deletion(PendingDeletions.Action.CLEAR_REMOVED, lang))

    /**
     * Deletes everything stored for [lang] but which of its text files were moved in: those are not
     * moved in again.
     */
    @Synchronized
    fun deleteLanguage(lang: String): Deleted =
        deleting(deletion(PendingDeletions.Action.LANGUAGE, lang))

    private fun deletion(action: PendingDeletions.Action, lang: String, word: String = "", at: Long = 0L) =
        PendingDeletions.Deletion(action, lang, word, PendingDeletions.newId(), at).also { deletedHere += it.id }

    /**
     * Keeps [d] in the pending list ([PendingDeletions]), then makes it in the store ([runPending]) and
     * takes it off the list once it is held. A deletion the store could not make waits on the list for
     * the next [save] or [load], also across a restart. A list that cannot be written (a full disk)
     * does not stop the deletion itself. The deletions of [d]'s language still pending from before are
     * made first, in their order ([runPending]). The line is on the list before anything else is
     * written: a kill at any later point leaves it to be made again.
     */
    private fun deleting(d: PendingDeletions.Deletion, words: LearnedWords? = null, model: PersonalModel? = null): Deleted {
        // No list: no line, so no id to keep.
        val list = pending ?: return if (deleteNow(d.copy(id = ""), words, model)) Deleted.MADE else Deleted.FAILED
        val kept = list.add(d) // in memory always, on disk when [kept]
        return when {
            runPending(d.lang, words, model) -> Deleted.MADE
            kept -> Deleted.PENDING
            else -> Deleted.FAILED
        }
    }

    /** What a deletion came to (#736): the page says which, and shows success only for [MADE]. */
    enum class Deleted {
        /** Made in the store. */
        MADE,

        /** Not made yet, kept on the pending list: made before anything else is saved, and at the next start. */
        PENDING,

        /** Neither made nor kept: the list could not be written either. */
        FAILED,
    }

    /**
     * Makes the deletions still pending for [lang] in the store, the oldest first; they are made in
     * memory already. One the store made before ([madeInStore]) is not made again: its line stayed (see
     * below), and a word the user added since must stay. False when one cannot be made, which stops
     * there: nothing is saved over it, and the log says how many wait (never which words). A text file
     * left never holds them back: what is read from it is kept apart ([textMadeOn]). [words] or [model]
     * null: a deletion of a word takes them from the store ([deleteNow]). One an older build stored the word
     * after ([overtaken], #841) is not made: its line ends, and its note for the text files before it.
     *
     * A line ends once its deletion is made (on disk at its commit) and, while a text file of [lang] is
     * left, its note for the text files is on disk; then the store forgets its id. A line whose note or
     * whose ending cannot be written stays, the only record of what the text files must not bring back;
     * saves go on, and the next use tries again.
     */
    private fun runPending(lang: String, words: LearnedWords?, model: PersonalModel?): Boolean {
        if (checkpointOwed) using(Unit) { } // each use tries an owed checkpoint first
        finishNotes(lang)
        val list = pending?.of(lang).orEmpty()
        if (list.isEmpty()) return true
        val left = textNotes != null && textLeft(lang)
        for (d in list) {
            if (overtaken(d)) {
                Log.i(TAG, "a pending deletion of $lang is not made: an older version stored the word after it")
                val noteGone = textNotes?.let { d !in it.of(lang) || it.done(d) } ?: true
                if (!noteGone || pending?.done(d) != true) Log.w(TAG, "a pending deletion of $lang stays: a list could not be written")
                continue
            }
            // The notes are written in the list's order, and before the store makes the deletion.
            val noted = noteHeld(d, left)
            // One made before: only the copy set aside is deleted again, as at every deletion.
            val made = if (madeInStore(d)) deleteAside() && scrubCopy(d) else deleteNow(d, words, model)
            if (!made) {
                Log.w(TAG, "${list.size} pending deletions of $lang not made: nothing is saved over them")
                return false
            }
            if (!noted) {
                Log.w(TAG, "a pending deletion of $lang stays: its note for the text files is not on disk yet")
            } else if (pending?.done(d) == true) {
                forgetMade(d)
            } else {
                Log.w(TAG, "a pending deletion of $lang stays: the list could not be written")
            }
        }
        return true
    }

    /** The store forgets the id of [d], whose line is off the list. One left (a kill first) is harmless. */
    private fun forgetMade(d: PendingDeletions.Deletion) {
        if (d.id.isNotEmpty()) using(Unit) { StoreRows.forgetMade(it, d.id) }
    }

    /**
     * Makes [d] in the store: its rows deleted in one transaction, the file scrubbed, the copy set aside
     * and the left-over text files of its language deleted. True once all of that is done. The
     * transaction, with the id of [d] ([StoreRows.markMade]), is on disk at its commit (synchronous
     * FULL): a power cut takes both or neither, so the store never loses a deletion it says it made.
     * The checkpoint of the scrub may still be owed: it is made at the next use and at every open. A
     * [PendingDeletions.Action.WORD] without [words] or [model] (a whole write of the other, a move)
     * takes them as the store has them, with the word forgotten.
     */
    private fun deleteNow(d: PendingDeletions.Deletion, words: LearnedWords?, model: PersonalModel?): Boolean {
        val asideGone = deleteAside()
        return using(false) { db ->
            if (failingDeletions > 0) {
                failingDeletions--
                throw SQLiteFullException("injected")
            }
            db.execSQL("PRAGMA synchronous = FULL")
            try {
                db.inTransaction {
                    when (d.action) {
                        PendingDeletions.Action.WORD, PendingDeletions.Action.NAME -> {
                            val now = clock()
                            val at = timeOf(d, now)
                            val w = words ?: StoreRows.readWords(db, d.lang).also {
                                if (d.action == PendingDeletions.Action.NAME) it.forgetName(d.word, StoreRows.capitalSpellings(db, d.lang, d.word), at) else it.forget(d.word, at)
                            }
                            val m = model ?: StoreRows.readModel(db, d.lang).also { it.forgetWord(d.word) }
                            StoreRows.deleteWord(db, d.lang, d.word, w, m, now)
                        }
                        PendingDeletions.Action.NAME_ROW -> {
                            val now = clock()
                            val w = words ?: StoreRows.readWords(db, d.lang).also { loaded ->
                                (listOf(d.word) + StoreRows.capitalSpellings(db, d.lang, d.word)).forEach { loaded.removeName(it, timeOf(d, now)) }
                            }
                            StoreRows.deleteCapitals(db, d.lang, d.word, w, now)
                        }
                        PendingDeletions.Action.REMOVED -> StoreRows.dropRemoved(db, d.lang, d.word)
                        PendingDeletions.Action.CLEAR_REMOVED -> db.delete("removed_word", "lang = ?", arrayOf(d.lang))
                        PendingDeletions.Action.LANGUAGE -> StoreRows.DATA_TABLES.forEach { db.delete(it, "lang = ?", arrayOf(d.lang)) }
                        PendingDeletions.Action.ALL -> StoreRows.DATA_TABLES.forEach { db.delete(it, null, null) }
                    }
                    if (d.id.isNotEmpty()) StoreRows.markMade(db, d.id)
                    insideDeletion?.invoke(db)
                }
            } finally {
                db.execSQL("PRAGMA synchronous = NORMAL")
            }
            scrub(db)
            // A left-over that cannot be deleted does not fail the deletion: it is tried at every one.
            if (deleteLeftOvers(db, d.lang)) {
                leftOversKeptInARow = 0
            } else {
                leftOversKeptInARow++
                Log.w(TAG, "left-over text files not deleted, $leftOversKeptInARow deletions in a row")
            }
            true
        } && asideGone && scrubCopy(d)
    }

    /** [d] made on the copy of the text files ([TextCopy]): true once it holds no trace of it. */
    private fun scrubCopy(d: PendingDeletions.Deletion): Boolean = textCopy?.scrub(d) ?: true

    /**
     * Deletes the database files, the copy set aside ([ASIDE_DIR]), the copy of the text files and the
     * notes for them, and every pending line (they hold the words) but a forget all's ([markForgetAll]):
     * that one stays until the caller has deleted everything else too ([forgetAllDone]). The store makes
     * a new database when it is used again, also after a run it was [broken] in.
     */
    @Synchronized
    fun deleteAll(): Boolean {
        close()
        val deleted = SQLiteDatabase.deleteDatabase(file) || FILE_SUFFIXES.none { File(file.path + it).exists() }
        val asideGone = deleteAside() && textCopy?.deleteAll() != false
        val notesGone = textNotes?.clear() ?: true
        val pendingGone = pending?.clearBut { it.action == PendingDeletions.Action.ALL } ?: true
        broken = false
        return deleted && asideGone && pendingGone && notesGone
    }

    /**
     * Forget everything learned starts (#736): its line goes into the pending list first, synced, so a
     * kill before everything is deleted is followed by another forget all at the next start
     * ([forgetAllPending]). The line ends only with [forgetAllDone]. False when the list could not take
     * it; the forget all goes on all the same.
     */
    @Synchronized
    fun markForgetAll(): Boolean =
        pending?.add(deletion(PendingDeletions.Action.ALL, PendingDeletions.ALL_LANG)) ?: false

    /**
     * Whether a forget all a run began was left unfinished: it is made before anything is loaded. Not
     * one an import came after ([replaceAll] marks the lines it supersedes made): its line may have
     * stayed only because the list could not be written then.
     */
    @Synchronized
    fun forgetAllPending(): Boolean = pending?.all().orEmpty().any { it.action == PendingDeletions.Action.ALL && !madeInStore(it) }

    /**
     * A forget all deleted everything, the store ([deleteAll]) and what lies outside it: its line ends,
     * the last step, with every other line. False when the list could not be written: the next start
     * makes the forget all again.
     */
    @Synchronized
    fun forgetAllDone(): Boolean = pending?.clear() ?: true

    /** The languages with anything stored; null when the store cannot be used, or could not read them this time. */
    @Synchronized
    fun languages(): Set<String>? = using(null) {
        failRead()
        StoreRows.languages(it)
    }

    /**
     * A backup import (#736): [words] and [models] in place of everything stored, in one transaction;
     * the words of a language [words] does not have are deleted, and so is the model of one [models]
     * does not have. The pending deletions are dropped with it: none may delete a word the backup brings
     * back, and every row they named is replaced. A deletion made after the backup was made is undone by
     * it on purpose: the user asked for what the backup holds. The write is durable before this returns
     * (synchronous FULL, then a checkpoint, as a move); then the copy set aside and the copy of the text
     * files go (they may hold a word the dropped lines deleted), and the file is scrubbed. False when
     * nothing changed. True once the transaction is committed, whatever fails after it (#751): the
     * caller would roll back an import that is in. So no step after it can undo it:
     * - the pending lines are marked made in the same transaction, so one whose line stays (the list
     *   not written) never deletes a row the backup brought back, now or at a later start;
     * - a checkpoint that fails is owed, as after any write;
     * - a copy of the text files that cannot be deleted goes at the next start ([TextCopy.deleteAll]).
     */
    @Synchronized
    fun replaceAll(
        words: Map<String, LearnedWords>,
        models: Map<String, PersonalModel>,
        capitals: Map<String, LearnedCapitals>,
    ): Boolean {
        val lines = pending?.all().orEmpty()
        var committed = false
        val clean = try {
            using(false) { db ->
                durably(db, committed = { committed = true }) {
                    val now = clock()
                    val stored = StoreRows.languages(db)
                    for (lang in stored - words.keys) StoreRows.WORD_TABLES.forEach { db.delete(it, "lang = ?", arrayOf(lang)) }
                    for (lang in stored - models.keys) StoreRows.MODEL_TABLES.forEach { db.delete(it, "lang = ?", arrayOf(lang)) }
                    for (lang in stored - capitals.keys) db.delete("learned_capital", "lang = ?", arrayOf(lang))
                    words.forEach { (lang, w) -> StoreRows.writeWords(db, lang, w, now) }
                    models.forEach { (lang, m) -> StoreRows.writeModel(db, lang, m, now) }
                    capitals.forEach { (lang, c) -> StoreRows.writeCapitals(db, lang, c, now) }
                    lines.filter { it.id.isNotEmpty() }.forEach { StoreRows.markMade(db, it.id) }
                }
                true
            }
        } catch (e: RuntimeException) {
            if (!committed) throw e
            Log.w(TAG, "an import is in, a step after it failed: ${e.javaClass.simpleName}")
            false
        }
        if (!committed) return false
        if (!clean && !checkpointOwed) owe("a step after an import failed")
        words.values.forEach { it.takeChanges() }
        models.values.forEach { it.takeChanges() }
        capitals.values.forEach { it.takeChanges() }
        // A forget all left unfinished is made before any import ([PersonalData]): every line goes.
        if (pending?.clear() == false && lines.any { it.id.isEmpty() }) {
            Log.w(TAG, "pending deletions without an id stay after an import: the list could not be written")
        }
        textNotes?.clear()
        deleteAside()
        if (textCopy?.deleteAll() == false) Log.w(TAG, "the copy of the text files could not be deleted after an import: deleted at the next start")
        using(false) { db -> scrub(db) }
        return true
    }

    @Synchronized
    override fun close() {
        val open = db ?: return
        db = null
        runCatching { open.close() }
    }

    /**
     * Deletes the text files of [lang] already moved or merged in (left over by a kill before their
     * delete: their hash is known). Any other is one a build without the store wrote, left to be
     * merged: the store's Removed list keeps the merge from bringing a deleted word back.
     */
    private fun deleteLeftOvers(db: SQLiteDatabase, lang: String): Boolean =
        listOf(WORDS, MODEL).all { what ->
            val file = textFile(lang, what)?.takeIf { it.isFile } ?: return@all true
            val text = TextFile.of(file) ?: return@all true
            !StoreRows.knownFile(db, lang, what, text.sha256) || file.delete()
        }

    // ------------------------------------------------------------ the database

    /**
     * Runs [block] on the database; [fallback] when the store cannot be used or the work fails. A
     * damaged database is set aside on the spot.
     */
    private inline fun <T> using(fallback: T, block: (SQLiteDatabase) -> T): T {
        val db = database() ?: return fallback
        return try {
            if (checkpointOwed) checkpointOrOwe(db)
            block(db)
        } catch (e: SQLiteException) {
            if (damaged || e is SQLiteDatabaseCorruptException) setAside(e) else Log.w(TAG, "not written: ${e.javaClass.simpleName}")
            fallback
        }
    }

    private fun database(): SQLiteDatabase? {
        if (broken) return null
        db?.let { return it }
        damaged = false
        pruneAside()
        if (newerOnDisk()) {
            notUsed("a newer version's database", setAside = false)
            return null
        }
        var opened: SQLiteDatabase? = null
        return try {
            file.parentFile?.mkdirs()
            var flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            // An existing file is only opened: never made anew in place of one that will not open.
            if (!file.exists()) flags = flags or SQLiteDatabase.CREATE_IF_NECESSARY
            // Android's own handler deletes a damaged database; this one only notes it.
            opened = SQLiteDatabase.openDatabase(file.path, null, flags, DatabaseErrorHandler { damaged = true })
            prepare(opened)
            db = opened
            opened
        } catch (e: SQLiteException) {
            db = opened
            if (damaged || e is SQLiteDatabaseCorruptException) setAside(e) else notUsed(e.javaClass.simpleName, setAside = false)
            null
        }
    }

    /**
     * Whether the file is a database a newer version of the app made, found before it is opened for
     * writing (which may change its header): first the user version in the main file's header (big
     * endian at [USER_VERSION_AT]), then, as a newer one may be only in the write-ahead log, through a
     * read-only open, which reads the log but writes neither the database nor the log (SQLite may
     * make or update the `-shm` index beside them). A file that does not open read-only is left to
     * the writable open, and [prepare] checks the version again before anything is written.
     */
    private fun newerOnDisk(): Boolean {
        if (!file.isFile) return false
        val header = try {
            if (file.length() < HEADER_BYTES) return false
            ByteArray(HEADER_BYTES).also { h -> RandomAccessFile(file, "r").use { it.readFully(h) } }
        } catch (e: IOException) {
            return false
        }
        if (String(header, 0, SQLITE_MAGIC.length, Charsets.US_ASCII) != SQLITE_MAGIC) return false
        if (ByteBuffer.wrap(header, USER_VERSION_AT, Int.SIZE_BYTES).int > StoreRows.SCHEMA_VERSION) return true
        if (!File(file.path + "-wal").isFile) return false
        return try {
            val flags = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            SQLiteDatabase.openDatabase(file.path, null, flags, DatabaseErrorHandler { }).use {
                it.version > StoreRows.SCHEMA_VERSION
            }
        } catch (e: SQLiteException) {
            false
        }
    }

    /**
     * Reads the version first, so a newer database is left as it is, then sets the connection and makes
     * the tables of a new database, or adds those of the later versions to an older one ([StoreRows.upgrade]).
     */
    private fun prepare(db: SQLiteDatabase) {
        val version = db.version
        if (version > StoreRows.SCHEMA_VERSION) throw NewerStore()
        secureDeleteOn = db.rawQuery("PRAGMA secure_delete = ${if (wantSecureDelete) "ON" else "OFF"}", null).use {
            it.moveToFirst() && it.getInt(0) == 1
        }
        query(db, "PRAGMA journal_mode = WAL")
        db.execSQL("PRAGMA synchronous = NORMAL")
        // A checkpoint owed by a run that died (checkpointOwed lives in memory only): the log may
        // still hold the pages of a word deleted then. Finished here, or owed again.
        checkpointOrOwe(db)
        if (version == 0) {
            db.inTransaction {
                StoreRows.SCHEMA.forEach(db::execSQL)
                db.version = StoreRows.SCHEMA_VERSION
            }
        } else if (version < StoreRows.SCHEMA_VERSION) {
            // An older version's database: its rows kept, the tables added, the version set, together.
            db.inTransaction {
                StoreRows.upgrade(db, version)
                db.version = StoreRows.SCHEMA_VERSION
            }
        }
    }

    /**
     * After a delete: rewrites the file when `secure_delete` is off (VACUUM), then checkpoints the log
     * into it. False when the checkpoint could not finish; it is finished at the next use.
     */
    private fun scrub(db: SQLiteDatabase): Boolean {
        if (!secureDeleteOn) db.execSQL("VACUUM")
        return checkpointOrOwe(db)
    }

    /**
     * Moves the write-ahead log into the database and truncates it, so none of its old pages stay on
     * disk. A reader in the way makes SQLite report busy (the first column): tried a few times, then
     * owed ([checkpointOwed]) and false.
     */
    private fun checkpoint(db: SQLiteDatabase): Boolean {
        repeat(CHECKPOINT_TRIES) { attempt ->
            checkpointError?.let {
                checkpointError = null
                checkpointOwed = true
                throw it
            }
            // The test hook stands in for a reader: the checkpoint does not run, the log stays as it is.
            val busy = if (busyCheckpoints > 0) {
                busyCheckpoints--
                true
            } else {
                db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() && it.getInt(0) != 0 }
            }
            if (!busy) {
                if (owedInARow > 0) Log.i(TAG, "owed checkpoint finished after $owedInARow owed")
                checkpointOwed = false
                owedInARow = 0
                return true
            }
            if (attempt < CHECKPOINT_TRIES - 1) Thread.sleep(CHECKPOINT_PAUSE_MS)
        }
        owe("a reader in the way")
        return false
    }

    /**
     * Leaves the checkpoint owed, counting how many times in a row it was, in the log: one owed for
     * ever (a reader that never lets go) shows as a count that keeps growing.
     */
    private fun owe(why: String) {
        checkpointOwed = true
        owedInARow++
        Log.w(TAG, "checkpoint owed ($owedInARow in a row): $why")
    }

    /**
     * A [checkpoint] that is not needed for the work at hand (at open, or one owed before it): an error
     * that is not damage (a full disk while pages are copied) leaves it owed instead of failing the
     * open or the work; damage is passed on, to set the database aside.
     */
    private fun checkpointOrOwe(db: SQLiteDatabase): Boolean = try {
        checkpoint(db)
    } catch (e: SQLiteException) {
        if (damaged || e is SQLiteDatabaseCorruptException) throw e
        owe(e.javaClass.simpleName)
        false
    }

    /** The store is not used this run; the files are left as they are. One log line, without words. */
    private fun notUsed(why: String, setAside: Boolean) {
        close()
        broken = true
        Log.w(TAG, "$why: personal data not used this run, database ${if (setAside) "set aside" else "left in place"}")
    }

    /**
     * Closes a damaged database and moves its files, as one set, into a new folder of [asideDir] named
     * by the time: the side files first, the database last, so a set cut off still has its log. Never
     * deletes them; the older sets go ([pruneAside]). The store is [broken] for the rest of the run.
     */
    private fun setAside(reason: SQLiteException) {
        close()
        val stamp = clock()
        var folder = File(asideDir, stamp.toString())
        var n = 1
        while (folder.exists()) folder = File(asideDir, "$stamp-${n++}")
        folder.mkdirs()
        val moved = FILE_SUFFIXES.drop(1).plus("").map { File(file.path + it) }.filter { it.exists() }
            .all { it.renameTo(File(folder, it.name)) }
        pruneAside(keep = folder)
        // One line, without the message: SQLite's may quote the data.
        notUsed(reason.javaClass.simpleName, setAside = moved)
    }

    /**
     * Keeps only the newest set aside, and only for [ASIDE_DAYS] days: a copy holds words the user may
     * delete later, which it would keep.
     */
    private fun pruneAside(keep: File? = null) {
        val sets = asideDir.listFiles().orEmpty()
        val newest = keep ?: sets.maxByOrNull { stampOf(it) ?: Long.MIN_VALUE }
        for (set in sets) {
            val stamp = stampOf(set)
            val old = stamp == null || clock() - stamp > ASIDE_DAYS * DAY_MS
            if (set != newest || (set != keep && old)) set.deleteRecursively()
        }
    }

    private fun stampOf(set: File): Long? = set.name.substringBefore('-').toLongOrNull()

    /** Deletes every copy set aside: a word deleted now would stay in it. */
    private fun deleteAside(): Boolean = !asideDir.exists() || asideDir.deleteRecursively()

    private fun step(at: Step) {
        if (failAt == at) throw InjectedFailure(at)
    }

    /** A database a newer version of the app made: this one does not read or change it. */
    private class NewerStore : SQLiteException("newer database")

    companion object {
        private const val TAG = "PersonalStore"

        /** The database file, in the app's databases folder. */
        const val NAME = "personal.db"

        /** Where a damaged database is kept, in `no_backup/`: one folder per set, named by the time. */
        const val ASIDE_DIR = "personal-aside"

        /** The deletions the store does not hold yet ([PendingDeletions]), in `no_backup/`. */
        const val PENDING_NAME = "personal-pending.txt"

        /** The deletions noted for the text files still to be moved in, beside [PENDING_NAME]. */
        const val TEXT_NOTES_NAME = "personal-text-notes.txt"

        /** The text files as they were before their first move ([TextCopy]), in `no_backup/`. */
        const val TEXT_COPY_DIR = "personal-text-copy"

        /** How long the newest set aside is kept, at most. */
        const val ASIDE_DAYS = 7L

        /** The files SQLite keeps beside the database: the database first. */
        val FILE_SUFFIXES = listOf("", "-wal", "-shm", "-journal")

        /** [isMoved]: the learned words' text file (`files/userdict/<lang>.txt`). */
        const val WORDS = "learned-words"

        /** [isMoved]: the personal model's text file (`files/personal/<lang>.txt`). */
        const val MODEL = "personal-model"

        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val CHECKPOINT_TRIES = 3
        private const val CHECKPOINT_PAUSE_MS = 50L
        private const val HEADER_BYTES = 100
        private const val USER_VERSION_AT = 60
        private const val SQLITE_MAGIC = "SQLite format 3\u0000"

        @Volatile private var instance: PersonalStore? = null

        /** The app [instance] belongs to. */
        @Volatile private var instanceApp: Context? = null

        /**
         * The app's one store: one connection, one owed checkpoint, for the whole process. Throws in any
         * process but the app's main one ([MainProcess]). It belongs to the app it was opened for: a
         * test's new app closes the store of the app before and opens its own (#751).
         */
        fun of(context: Context): PersonalStore {
            val app = context.applicationContext ?: context
            instance?.takeIf { instanceApp === app }?.let { return it }
            return synchronized(this) {
                instance?.takeIf { instanceApp === app } ?: run {
                    instance?.close()
                    instance = null
                    instanceApp = null
                    MainProcess.require(context, "The personal store")
                    PersonalStore(
                        app.getDatabasePath(NAME), File(app.noBackupFilesDir, ASIDE_DIR),
                        textFile = { lang, what -> PersonalData.textFileOf(app.filesDir, lang, what) },
                        pendingFile = File(app.noBackupFilesDir, PENDING_NAME),
                        textCopyDir = File(app.noBackupFilesDir, TEXT_COPY_DIR),
                    ).also {
                        instance = it
                        instanceApp = app
                    }
                }
            }
        }

        /** Closes the app's one store and lets it go (a test's new app): the next [of] opens a new one. */
        @VisibleForTesting
        internal fun resetForTest() = synchronized(this) {
            instance?.close()
            instance = null
            instanceApp = null
        }

        private fun query(db: SQLiteDatabase, sql: String) {
            db.rawQuery(sql, null).use { it.moveToFirst() }
        }

        private inline fun <T> SQLiteDatabase.inTransaction(block: () -> T): T {
            beginTransaction()
            try {
                val result = block()
                setTransactionSuccessful()
                return result
            } finally {
                endTransaction()
            }
        }
    }
}
