package com.github.dm17ryk.smartaikeyboard.store

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.annotation.WorkerThread
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.settings.UserWords
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * The personal store (#644 stage 4, #719): what the keyboard learned from the user, per language, as
 * one SQLite database ([NAME] in the app's databases folder) instead of the text files of
 * `files/userdict/` and `files/personal/`. It is the durable copy only: a language is read once into
 * [LearnedWords] and [PersonalModel], which answer every lookup; nothing is queried on a key press.
 * Nothing in the app uses it yet: the learned words and the model move in by the next steps of #644.
 * The app has one store per process ([of]).
 *
 * Privacy:
 * - A word the user deletes ([deleteWord]) is deleted from every table in one transaction (Dmitry on
 *   #644), but from the Removed list ([StoreRows], `removed_word`): that list is the one the user sees
 *   on the dictionary page, to restore a word and to keep the keyboard from learning it back.
 *   Taking a word off that list ([dropRemoved], [clearRemoved]) leaves no trace of it.
 * - `secure_delete` is on, so deleted rows are overwritten with zeros (where SQLite does not turn it
 *   on, a VACUUM after each delete rewrites the file), and the write-ahead log is checkpointed and
 *   truncated after every delete, so the deleted text stays neither in free pages nor in the `-wal`
 *   file. A checkpoint a reader kept from finishing is reported (false) and finished at the next use,
 *   and every open checkpoints too, for a run that died owing one.
 * - A text file already moved in that is still there (a kill before its delete) is deleted with any
 *   delete of a word of its language: it is a plain copy of the words.
 * - [deleteAll] deletes the database files and the copy set aside; any delete of a word deletes that copy.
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
) : Closeable {
    private var db: SQLiteDatabase? = null

    /** SQLite reported the open database damaged ([DatabaseErrorHandler]). */
    @Volatile private var damaged = false

    /** Whether SQLite turned `secure_delete` on for the connection; when not, deletes are followed by a VACUUM. */
    private var secureDeleteOn = false

    /** A checkpoint after a delete could not finish (a reader held the log): it is tried again at the next use. */
    private var checkpointOwed = false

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

    // ------------------------------------------------------------ reading

    /** The learned words of [lang]: empty when none are stored; null when the store cannot be used this run. */
    @Synchronized
    fun loadWords(lang: String): LearnedWords? = using(null) { StoreRows.readWords(it, lang) }

    /** The personal model of [lang]: empty when none is stored; null when the store cannot be used this run. */
    @Synchronized
    fun loadModel(lang: String): PersonalModel? = using(null) { StoreRows.readModel(it, lang) }

    /** Whether the text file [what] ([WORDS], [MODEL]) of [lang] was moved in; null when the store cannot be used. */
    @Synchronized
    fun isMoved(lang: String, what: String): Boolean? = using(null) { StoreRows.isMoved(it, lang, what) }

    // ------------------------------------------------------------ writing

    /** Stores [words] in place of the learned and removed words of [lang]. False when nothing was written. */
    @Synchronized
    fun replaceWords(lang: String, words: LearnedWords): Boolean = using(false) { db ->
        db.inTransaction { StoreRows.writeWords(db, lang, words, clock()) }
        true
    }

    /** Stores [model] in place of the personal model of [lang]. False when nothing was written. */
    @Synchronized
    fun replaceModel(lang: String, model: PersonalModel): Boolean = using(false) { db ->
        db.inTransaction { StoreRows.writeModel(db, lang, model, clock()) }
        true
    }

    /**
     * Moves the learned words of [lang], read from the text [file], into the store, then deletes [file].
     * True once the words are stored for good and the file is gone. See [moveIn].
     */
    @Synchronized
    fun moveWordsIn(lang: String, file: File, words: LearnedWords): Boolean =
        moveIn(lang, WORDS, file) { db -> StoreRows.writeWords(db, lang, words, clock()) { step(Step.ROWS) } }

    /** As [moveWordsIn], for the personal model of [lang] read from [file]. */
    @Synchronized
    fun moveModelIn(lang: String, file: File, model: PersonalModel): Boolean =
        moveIn(lang, MODEL, file) { db -> StoreRows.writeModel(db, lang, model, clock()) { step(Step.ROWS) } }

    /**
     * Writes the rows of [what] with [write] and marks it moved, in one transaction, made durable
     * (synchronous FULL, then a checkpoint) before [file] is deleted. A kill at any point leaves either
     * the text file with nothing of it marked moved (the rows, if any, roll back), or the rows complete
     * and marked moved, with the file maybe still there. When it was moved before, the store is trusted
     * and the file, a left-over copy, is only deleted.
     */
    private fun moveIn(lang: String, what: String, file: File, write: (SQLiteDatabase) -> Int): Boolean = using(false) { db ->
        if (!StoreRows.isMoved(db, lang, what)) {
            db.execSQL("PRAGMA synchronous = FULL")
            try {
                db.inTransaction {
                    val rows = write(db)
                    StoreRows.markMoved(db, lang, what, rows, clock())
                    step(Step.BEFORE_COMMIT)
                }
                step(Step.AFTER_COMMIT)
                checkpoint(db)
            } finally {
                db.execSQL("PRAGMA synchronous = NORMAL")
            }
            step(Step.AFTER_CHECKPOINT)
        }
        file.delete() || !file.exists()
    }

    // ------------------------------------------------------------ forgetting

    /**
     * The user deleted [word] in [lang]: the caller already took it out of [words] (into the Removed
     * list, [LearnedWords.forget]) and out of [model] ([PersonalModel.forgetWord]). Deletes every row
     * that holds it, as the store finds them, but its row in the Removed list, which is stored as
     * [words] has it, in one transaction, then scrubs the file. Deletes the copy set aside and a
     * left-over text file of [lang] already moved in. False when the word may still be on disk
     * (not written, or the checkpoint not finished yet).
     */
    @Synchronized
    fun deleteWord(lang: String, word: String, words: LearnedWords, model: PersonalModel): Boolean {
        val asideGone = deleteAside()
        return using(false) { db ->
            db.inTransaction { StoreRows.deleteWord(db, lang, word, words, model, clock()) }
            val scrubbed = scrub(db)
            deleteLeftOvers(db, lang) && scrubbed
        } && asideGone
    }

    /** Takes [word] off the Removed list of [lang], and out of every note there, leaving no trace of it. */
    @Synchronized
    fun dropRemoved(lang: String, word: String): Boolean {
        val asideGone = deleteAside()
        return using(false) { db ->
            db.inTransaction { StoreRows.dropRemoved(db, lang, word) }
            val scrubbed = scrub(db)
            deleteLeftOvers(db, lang) && scrubbed
        } && asideGone
    }

    /** Empties the Removed list of [lang], leaving no trace of its words. */
    @Synchronized
    fun clearRemoved(lang: String): Boolean {
        val asideGone = deleteAside()
        return using(false) { db ->
            db.delete("removed_word", "lang = ?", arrayOf(lang))
            val scrubbed = scrub(db)
            deleteLeftOvers(db, lang) && scrubbed
        } && asideGone
    }

    /**
     * Deletes everything stored for [lang] but which of its text files were moved in: those are not
     * moved in again.
     */
    @Synchronized
    fun deleteLanguage(lang: String): Boolean {
        val asideGone = deleteAside()
        return using(false) { db ->
            db.inTransaction { StoreRows.DATA_TABLES.forEach { db.delete(it, "lang = ?", arrayOf(lang)) } }
            val scrubbed = scrub(db)
            deleteLeftOvers(db, lang) && scrubbed
        } && asideGone
    }

    /**
     * Deletes the database files and the copy set aside ([ASIDE_DIR]). The store makes a new database
     * when it is used again, also after a run it was [broken] in.
     */
    @Synchronized
    fun deleteAll(): Boolean {
        close()
        val deleted = SQLiteDatabase.deleteDatabase(file) || FILE_SUFFIXES.none { File(file.path + it).exists() }
        val asideGone = deleteAside()
        broken = false
        return deleted && asideGone
    }

    @Synchronized
    override fun close() {
        val open = db ?: return
        db = null
        runCatching { open.close() }
    }

    /** Deletes the text files of [lang] already moved in (left over by a kill before their delete). */
    private fun deleteLeftOvers(db: SQLiteDatabase, lang: String): Boolean =
        listOf(WORDS, MODEL).all { what ->
            val text = textFile(lang, what)
            text == null || !text.exists() || !StoreRows.isMoved(db, lang, what) || text.delete()
        }

    // ------------------------------------------------------------ the database

    /**
     * Runs [block] on the database; [fallback] when the store cannot be used or the work fails. A
     * damaged database is set aside on the spot.
     */
    private inline fun <T> using(fallback: T, block: (SQLiteDatabase) -> T): T {
        val db = database() ?: return fallback
        return try {
            if (checkpointOwed) checkpoint(db)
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
     * the tables of a new database.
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
        checkpoint(db)
        if (version == 0) {
            db.inTransaction {
                StoreRows.SCHEMA.forEach(db::execSQL)
                db.version = StoreRows.SCHEMA_VERSION
            }
        }
        // Older versions upgrade here.
    }

    /**
     * After a delete: rewrites the file when `secure_delete` is off (VACUUM), then checkpoints the log
     * into it. False when the checkpoint could not finish; it is finished at the next use.
     */
    private fun scrub(db: SQLiteDatabase): Boolean {
        if (!secureDeleteOn) db.execSQL("VACUUM")
        return checkpoint(db)
    }

    /**
     * Moves the write-ahead log into the database and truncates it, so none of its old pages stay on
     * disk. A reader in the way makes SQLite report busy (the first column): tried a few times, then
     * owed ([checkpointOwed]) and false.
     */
    private fun checkpoint(db: SQLiteDatabase): Boolean {
        repeat(CHECKPOINT_TRIES) { attempt ->
            // The test hook stands in for a reader: the checkpoint does not run, the log stays as it is.
            val busy = if (busyCheckpoints > 0) {
                busyCheckpoints--
                true
            } else {
                db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() && it.getInt(0) != 0 }
            }
            if (!busy) {
                checkpointOwed = false
                return true
            }
            if (attempt < CHECKPOINT_TRIES - 1) Thread.sleep(CHECKPOINT_PAUSE_MS)
        }
        checkpointOwed = true
        return false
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

        /** The app's one store: one connection, one owed checkpoint, for the whole process. */
        fun of(context: Context): PersonalStore = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext ?: context
                PersonalStore(
                    app.getDatabasePath(NAME), File(app.noBackupFilesDir, ASIDE_DIR),
                    textFile = { lang, what ->
                        val dir = if (what == WORDS) UserWords.DICT_DIR else UserWords.PERSONAL_DIR
                        File(File(app.filesDir, dir), "$lang.txt")
                    },
                ).also { instance = it }
            }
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
