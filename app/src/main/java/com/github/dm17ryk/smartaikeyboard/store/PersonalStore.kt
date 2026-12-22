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
import java.io.Closeable
import java.io.File

/**
 * The personal store (#644 stage 4, #719): what the keyboard learned from the user, per language, as
 * one SQLite database ([NAME] in the app's databases folder) instead of the text files of
 * `files/userdict/` and `files/personal/`. It is the durable copy only: a language is read once into
 * [LearnedWords] and [PersonalModel], which answer every lookup; nothing is queried on a key press.
 * Nothing in the app uses it yet: the learned words and the model move in by the next steps of #644.
 *
 * Privacy:
 * - A word the user deletes ([deleteWord]) is deleted from every table in one transaction (Dmitry on
 *   #644), but from the Removed list ([StoreRows], `removed_word`): that list is the one the user sees
 *   on the dictionary page, to restore a word and to keep the keyboard from learning it back.
 *   Taking a word off that list ([dropRemoved], [clearRemoved]) leaves no trace of it.
 * - `secure_delete` is on, so deleted rows are overwritten with zeros, and the write-ahead log is
 *   checkpointed and truncated after every delete, so the deleted text stays neither in free pages
 *   nor in the `-wal` file.
 * - [deleteAll] deletes the database files and the copies set aside.
 * - Android backup and device transfer leave the files out (both backup rule files).
 *
 * A database this version cannot read (damaged, or made by a newer version) is never deleted: it is
 * moved aside to `no_backup/` ([ASIDE_DIR]) with one log line that holds no words, and the store does
 * nothing for the rest of the run ([broken]), so the keyboard types without personal data until the
 * next start makes a new database.
 *
 * Every method does disk work: call it on a worker thread, never on the main thread or on a key press.
 * One connection serves the store, so a setting made on it holds for every statement.
 */
@WorkerThread
class PersonalStore(
    private val file: File,
    private val asideDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) : Closeable {
    private var db: SQLiteDatabase? = null

    /** SQLite reported the open database damaged ([DatabaseErrorHandler]). */
    @Volatile private var damaged = false

    /** The database could not be used this run: every read gives null and every write false. */
    @get:Synchronized
    var broken: Boolean = false
        private set

    /** The steps of [moveIn] a test can make fail, as if the app were killed right there. */
    @VisibleForTesting
    internal enum class Step { ROWS, COMMIT, CHECKPOINT, DELETE }

    @VisibleForTesting
    internal var failAt: Step? = null

    @VisibleForTesting
    internal class InjectedFailure(step: Step) : RuntimeException("failed at $step")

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
     * and marked moved, with the file maybe still there: the next start then trusts the store and
     * deletes the file.
     */
    private fun moveIn(lang: String, what: String, file: File, write: (SQLiteDatabase) -> Int): Boolean = using(false) { db ->
        db.execSQL("PRAGMA synchronous = FULL")
        try {
            db.inTransaction {
                val rows = write(db)
                StoreRows.markMoved(db, lang, what, rows, clock())
                step(Step.COMMIT)
            }
            step(Step.CHECKPOINT)
            checkpoint(db)
        } finally {
            db.execSQL("PRAGMA synchronous = NORMAL")
        }
        step(Step.DELETE)
        file.delete() || !file.exists()
    }

    // ------------------------------------------------------------ forgetting

    /**
     * The user deleted [word] in [lang]: the caller already took it out of [words] (into the Removed
     * list) and out of [model] ([PersonalModel.forgetWord]). Deletes every row that holds it but its
     * row in the Removed list, which is stored as [words] has it, in one transaction, then checkpoints.
     */
    @Synchronized
    fun deleteWord(lang: String, word: String, words: LearnedWords, model: PersonalModel): Boolean = using(false) { db ->
        db.inTransaction { StoreRows.deleteWord(db, lang, word, words, model, clock()) }
        checkpoint(db)
        true
    }

    /** Takes [word] off the Removed list of [lang], leaving no trace of it. */
    @Synchronized
    fun dropRemoved(lang: String, word: String): Boolean = using(false) { db ->
        db.delete("removed_word", "lang = ? AND word = ?", arrayOf(lang, LearnedWords.normalize(word)))
        checkpoint(db)
        true
    }

    /** Empties the Removed list of [lang], leaving no trace of its words. */
    @Synchronized
    fun clearRemoved(lang: String): Boolean = using(false) { db ->
        db.delete("removed_word", "lang = ?", arrayOf(lang))
        checkpoint(db)
        true
    }

    /** Deletes everything stored for [lang]. */
    @Synchronized
    fun deleteLanguage(lang: String): Boolean = using(false) { db ->
        db.inTransaction { StoreRows.TABLES.forEach { db.delete(it, "lang = ?", arrayOf(lang)) } }
        checkpoint(db)
        true
    }

    /**
     * Deletes the database files and every copy set aside ([ASIDE_DIR]). The store makes a new database
     * when it is used again, also after a run it was [broken] in.
     */
    @Synchronized
    fun deleteAll(): Boolean {
        close()
        val deleted = SQLiteDatabase.deleteDatabase(file) || FILE_SUFFIXES.none { File(file.path + it).exists() }
        val asideGone = asideDir.deleteRecursively()
        broken = false
        return deleted && asideGone
    }

    @Synchronized
    override fun close() {
        val open = db ?: return
        db = null
        runCatching { open.close() }
    }

    // ------------------------------------------------------------ the database

    /**
     * Runs [block] on the database; [fallback] when the store cannot be used or the work fails. A
     * damaged database is set aside on the spot.
     */
    private inline fun <T> using(fallback: T, block: (SQLiteDatabase) -> T): T {
        val db = database() ?: return fallback
        return try {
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
            setAside(e)
            null
        }
    }

    /** The settings of the connection, then the tables of a new database; a newer one is not read. */
    private fun prepare(db: SQLiteDatabase) {
        query(db, "PRAGMA secure_delete = ON")
        query(db, "PRAGMA journal_mode = WAL")
        db.execSQL("PRAGMA synchronous = NORMAL")
        when (val version = db.version) {
            0 -> db.inTransaction {
                StoreRows.SCHEMA.forEach(db::execSQL)
                db.version = StoreRows.SCHEMA_VERSION
            }
            StoreRows.SCHEMA_VERSION -> Unit
            else -> if (version > StoreRows.SCHEMA_VERSION) throw NewerStore() // older versions upgrade here
        }
    }

    /**
     * Closes the database and moves its files to [asideDir], each under the time it was moved; never
     * deletes them. The store is [broken] for the rest of the run.
     */
    private fun setAside(reason: SQLiteException) {
        close()
        broken = true
        val stamp = clock()
        asideDir.mkdirs()
        val moved = FILE_SUFFIXES.map { File(file.path + it) }.filter { it.exists() }
            .all { it.renameTo(File(asideDir, "${file.name}.$stamp${it.name.removePrefix(file.name)}")) }
        // One line, without the message: SQLite's may quote the data.
        Log.w(TAG, "${reason.javaClass.simpleName}: personal data not used this run, database ${if (moved) "set aside" else "left in place"}")
    }

    private fun step(at: Step) {
        if (failAt == at) throw InjectedFailure(at)
    }

    /** A database a newer version of the app made: this one does not read or change it. */
    private class NewerStore : SQLiteException("newer database")

    companion object {
        private const val TAG = "PersonalStore"

        /** The database file, in the app's databases folder. */
        const val NAME = "personal.db"

        /** Where a database that could not be used is kept, in `no_backup/`. */
        const val ASIDE_DIR = "personal-aside"

        /** The files SQLite keeps beside the database. */
        val FILE_SUFFIXES = listOf("", "-wal", "-shm", "-journal")

        /** [isMoved]: the learned words' text file (`files/userdict/<lang>.txt`). */
        const val WORDS = "learned-words"

        /** [isMoved]: the personal model's text file (`files/personal/<lang>.txt`). */
        const val MODEL = "personal-model"

        fun of(context: Context): PersonalStore =
            PersonalStore(context.getDatabasePath(NAME), File(context.noBackupFilesDir, ASIDE_DIR))

        private fun query(db: SQLiteDatabase, sql: String) {
            db.rawQuery(sql, null).use { it.moveToFirst() }
        }

        /** Truncates the write-ahead log once its pages are in the database: none of its old pages stay on disk. */
        private fun checkpoint(db: SQLiteDatabase) = query(db, "PRAGMA wal_checkpoint(TRUNCATE)")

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
