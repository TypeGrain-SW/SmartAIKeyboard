package com.github.dm17ryk.smartaikeyboard.store

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import com.github.dm17ryk.smartaikeyboard.engine.ForgottenWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.RemovedWord
import com.github.dm17ryk.smartaikeyboard.engine.WordSource

/**
 * The tables of the personal store ([PersonalStore], #719) and how rows map to the learned words
 * ([LearnedWords]) and the personal model ([PersonalModel.Entry]). Every table is WITHOUT ROWID with
 * its language first in the key; [CHANGED_AT] is when a row was last written. A word is kept as the
 * text holds it: [LearnedWords.normalize] for the learned and removed words, as typed for the model.
 */
internal object StoreRows {
    const val SCHEMA_VERSION = 1

    private const val CHANGED_AT = "changed_at INTEGER NOT NULL"

    /** The tables in the order they are made. Codes ([WordSource.code], [RemovedReason.code]) never change. */
    val SCHEMA = listOf(
        // The learned words, in the order they were learned ([seq]).
        "CREATE TABLE learned_word(lang TEXT NOT NULL, word TEXT NOT NULL, seq INTEGER NOT NULL, " +
            "source TEXT NOT NULL, count INTEGER NOT NULL, added INTEGER NOT NULL, last_used INTEGER NOT NULL, " +
            "kept INTEGER NOT NULL, $CHANGED_AT, PRIMARY KEY(lang, word)) WITHOUT ROWID",
        // The Removed list the user sees on the dictionary page, the oldest removal first: the one
        // table that still holds a deleted word, so it can be restored and is not learned back.
        "CREATE TABLE removed_word(lang TEXT NOT NULL, word TEXT NOT NULL, seq INTEGER NOT NULL, " +
            "source TEXT NOT NULL, count INTEGER NOT NULL, added INTEGER NOT NULL, last_used INTEGER NOT NULL, " +
            "kept INTEGER NOT NULL, removed_at INTEGER NOT NULL, reason TEXT NOT NULL, note TEXT, $CHANGED_AT, " +
            "PRIMARY KEY(lang, word)) WITHOUT ROWID",
        // The model's counts, by the tag of its saved line: word, pair, fix, kept over a correction,
        // confusion, phrase.
        "CREATE TABLE personal_count(lang TEXT NOT NULL, kind TEXT NOT NULL " +
            "CHECK(kind IN ('w', 'p', 'f', 'r', 'c', 's')), key TEXT NOT NULL, value REAL NOT NULL, " +
            "$CHANGED_AT, PRIMARY KEY(lang, kind, key)) WITHOUT ROWID",
        // Where the finger lands on each key: count, sum dx, sum dy; [large] for the large keys layout.
        "CREATE TABLE touch(lang TEXT NOT NULL, large INTEGER NOT NULL, letter TEXT NOT NULL, " +
            "count REAL NOT NULL, dx REAL NOT NULL, dy REAL NOT NULL, $CHANGED_AT, " +
            "PRIMARY KEY(lang, large, letter)) WITHOUT ROWID",
        // Single values of the model: the boldness.
        "CREATE TABLE personal_value(lang TEXT NOT NULL, name TEXT NOT NULL, value REAL NOT NULL, " +
            "$CHANGED_AT, PRIMARY KEY(lang, name)) WITHOUT ROWID",
        // The capital letters the user keeps on a word (#679): nothing writes it yet.
        "CREATE TABLE learned_capital(lang TEXT NOT NULL, word TEXT NOT NULL, form TEXT NOT NULL, " +
            "capital_uses INTEGER NOT NULL, lower_uses INTEGER NOT NULL, undone INTEGER NOT NULL, " +
            "undone_at INTEGER NOT NULL, last_used INTEGER NOT NULL, $CHANGED_AT, " +
            "PRIMARY KEY(lang, word, form)) WITHOUT ROWID",
        // Which text files were moved in ([PersonalStore.WORDS], [PersonalStore.MODEL]), with how many rows.
        "CREATE TABLE migration(lang TEXT NOT NULL, file TEXT NOT NULL, rows INTEGER NOT NULL, " +
            "done_at INTEGER NOT NULL, PRIMARY KEY(lang, file)) WITHOUT ROWID",
    )

    /** Every table: [deleteLanguage] empties them all of one language. */
    val TABLES = listOf(
        "learned_word", "removed_word", "personal_count", "touch", "personal_value", "learned_capital", "migration",
    )

    private const val BOLDNESS = "boldness"

    /** The kinds of [PersonalModel.Entry] that hold a word or words, and go when one of them is deleted. */
    private val WORD_KINDS = listOf(PersonalModel.WORD, PersonalModel.PAIR, PersonalModel.FIX, PersonalModel.KEPT, PersonalModel.PHRASE)

    // ------------------------------------------------------------ reading

    fun readWords(db: SQLiteDatabase, lang: String): LearnedWords {
        val learned = ArrayList<LearnedWord>()
        db.rawQuery(
            "SELECT word, source, count, added, last_used, kept FROM learned_word WHERE lang = ? ORDER BY seq",
            arrayOf(lang),
        ).use { c -> while (c.moveToNext()) learned += c.learnedWord() }
        val removed = ArrayList<RemovedWord>()
        db.rawQuery(
            "SELECT word, source, count, added, last_used, kept, removed_at, reason, note FROM removed_word " +
                "WHERE lang = ? ORDER BY seq",
            arrayOf(lang),
        ).use { c ->
            while (c.moveToNext()) {
                val note = if (c.isNull(8)) null else c.getString(8)
                removed += RemovedWord(c.learnedWord(), c.getLong(6), RemovedReason.byCode(c.getString(7)), note)
            }
        }
        return LearnedWords.of(learned, removed)
    }

    private fun android.database.Cursor.learnedWord() = LearnedWord(
        word = getString(0),
        source = WordSource.byCode(getString(1)),
        count = getInt(2),
        added = getLong(3),
        lastUsed = getLong(4),
        kept = getInt(5) != 0,
    )

    fun readModel(db: SQLiteDatabase, lang: String): PersonalModel {
        val entries = ArrayList<PersonalModel.Entry>()
        db.rawQuery("SELECT name, value FROM personal_value WHERE lang = ?", arrayOf(lang)).use { c ->
            while (c.moveToNext()) {
                if (c.getString(0) == BOLDNESS) entries += PersonalModel.Entry(PersonalModel.BOLDNESS, "", doubleArrayOf(c.getDouble(1)))
            }
        }
        db.rawQuery("SELECT kind, key, value FROM personal_count WHERE lang = ?", arrayOf(lang)).use { c ->
            while (c.moveToNext()) {
                val tag = c.getString(0).singleOrNull() ?: continue
                entries += PersonalModel.Entry(tag, c.getString(1), doubleArrayOf(c.getDouble(2)))
            }
        }
        db.rawQuery("SELECT large, letter, count, dx, dy FROM touch WHERE lang = ?", arrayOf(lang)).use { c ->
            while (c.moveToNext()) {
                val tag = if (c.getInt(0) != 0) PersonalModel.LARGE_TOUCH else PersonalModel.TOUCH
                entries += PersonalModel.Entry(tag, c.getString(1), doubleArrayOf(c.getDouble(2), c.getDouble(3), c.getDouble(4)))
            }
        }
        return PersonalModel.fromEntries(lang, entries.asSequence())
    }

    fun isMoved(db: SQLiteDatabase, lang: String, file: String): Boolean =
        db.rawQuery("SELECT 1 FROM migration WHERE lang = ? AND file = ?", arrayOf(lang, file)).use { it.moveToFirst() }

    // ------------------------------------------------------------ writing

    /**
     * Puts [words] in place of the learned and removed words of [lang]. [midway] runs between the two
     * (a test makes it fail there). Returns the number of rows written.
     */
    fun writeWords(db: SQLiteDatabase, lang: String, words: LearnedWords, now: Long, midway: () -> Unit = {}): Int {
        db.delete("learned_word", "lang = ?", arrayOf(lang))
        val learned = words.entries()
        db.compileStatement(
            "INSERT INTO learned_word(lang, word, seq, source, count, added, last_used, kept, changed_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
        ).use { ins ->
            learned.forEachIndexed { seq, e -> ins.bindWord(lang, e, seq); ins.bindLong(9, now); ins.executeInsert() }
        }
        midway()
        return learned.size + writeRemoved(db, lang, words, now)
    }

    /** Puts the Removed list of [words] in place of the one of [lang]. Returns the number of rows written. */
    fun writeRemoved(db: SQLiteDatabase, lang: String, words: LearnedWords, now: Long): Int {
        db.delete("removed_word", "lang = ?", arrayOf(lang))
        val removed = words.removedEntries()
        db.compileStatement(
            "INSERT INTO removed_word(lang, word, seq, source, count, added, last_used, kept, removed_at, reason, " +
                "note, changed_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        ).use { ins ->
            removed.forEachIndexed { seq, r ->
                ins.bindWord(lang, r.entry, seq)
                ins.bindLong(9, r.removedAt)
                ins.bindString(10, r.reason.code)
                r.note?.let { ins.bindString(11, it) } ?: ins.bindNull(11)
                ins.bindLong(12, now)
                ins.executeInsert()
            }
        }
        return removed.size
    }

    /** Binds lang, word, seq, source, count, added, last_used and kept: the first 8 columns. */
    private fun SQLiteStatement.bindWord(lang: String, e: LearnedWord, seq: Int) {
        clearBindings()
        bindString(1, lang)
        bindString(2, e.word)
        bindLong(3, seq.toLong())
        bindString(4, e.source.code)
        bindLong(5, e.count.toLong())
        bindLong(6, e.added)
        bindLong(7, e.lastUsed)
        bindLong(8, if (e.kept) 1 else 0)
    }

    /**
     * Puts [model] in place of the model of [lang]. An entry with a NaN value is left out: SQLite cannot
     * keep one, and no count of the model is meant to be one. [midway] runs between the counts and the
     * touches. Returns the number of rows written.
     */
    fun writeModel(db: SQLiteDatabase, lang: String, model: PersonalModel, now: Long, midway: () -> Unit = {}): Int {
        for (table in listOf("personal_value", "personal_count", "touch")) db.delete(table, "lang = ?", arrayOf(lang))
        var rows = 0
        var halfway = false
        val value = db.compileStatement("INSERT INTO personal_value(lang, name, value, changed_at) VALUES (?, ?, ?, ?)")
        val count = db.compileStatement("INSERT INTO personal_count(lang, kind, key, value, changed_at) VALUES (?, ?, ?, ?, ?)")
        val touch = db.compileStatement("INSERT INTO touch(lang, large, letter, count, dx, dy, changed_at) VALUES (?, ?, ?, ?, ?, ?, ?)")
        try {
            for (e in model.entries()) {
                if (e.values.any { it.isNaN() }) continue
                when (e.tag) {
                    PersonalModel.BOLDNESS -> value.insert(lang, BOLDNESS, e.value, now)
                    PersonalModel.TOUCH, PersonalModel.LARGE_TOUCH -> {
                        if (!halfway) { halfway = true; midway() }
                        touch.insertTouch(lang, e, now)
                    }
                    else -> count.insert(lang, e.tag.toString(), e.key, e.value, now)
                }
                rows++
            }
        } finally {
            value.close(); count.close(); touch.close()
        }
        if (!halfway) midway()
        return rows
    }

    private fun SQLiteStatement.insert(vararg args: Any) {
        clearBindings()
        args.forEachIndexed { i, a ->
            when (a) {
                is String -> bindString(i + 1, a)
                is Long -> bindLong(i + 1, a)
                is Double -> bindDouble(i + 1, a)
                else -> error("unexpected ${a.javaClass}")
            }
        }
        executeInsert()
    }

    private fun SQLiteStatement.insertTouch(lang: String, e: PersonalModel.Entry, now: Long) {
        clearBindings()
        bindString(1, lang)
        bindLong(2, if (e.tag == PersonalModel.LARGE_TOUCH) 1 else 0)
        bindString(3, e.key)
        bindDouble(4, e.values[0])
        bindDouble(5, e.values[1])
        bindDouble(6, e.values[2])
        bindLong(7, now)
        executeInsert()
    }

    fun markMoved(db: SQLiteDatabase, lang: String, file: String, rows: Int, now: Long) {
        db.compileStatement("INSERT OR REPLACE INTO migration(lang, file, rows, done_at) VALUES (?, ?, ?, ?)").use {
            it.insert(lang, file, rows.toLong(), now)
        }
    }

    // ------------------------------------------------------------ forgetting

    /**
     * Deletes [word] from every table of [lang] but the Removed list (Dmitry on #644): the learned word,
     * the counts, pairs, fixes, kept marks and phrases that hold it as [ForgottenWord] compares words,
     * and its capitals. The confusions are put back as [model] has them, which forgot the ones the
     * word's fixes added; the Removed list as [words] has it, the word now in it.
     */
    fun deleteWord(db: SQLiteDatabase, lang: String, word: String, words: LearnedWords, model: PersonalModel, now: Long) {
        val gone = ForgottenWord(word)
        db.delete("learned_word", "lang = ? AND word = ?", arrayOf(lang, LearnedWords.normalize(word)))
        writeRemoved(db, lang, words, now)
        val counts = ArrayList<Pair<String, String>>()
        val kinds = WORD_KINDS.joinToString(", ") { "'$it'" }
        db.rawQuery("SELECT kind, key FROM personal_count WHERE lang = ? AND kind IN ($kinds)", arrayOf(lang)).use { c ->
            while (c.moveToNext()) {
                val kind = c.getString(0)
                val key = c.getString(1)
                val holds = when (kind.singleOrNull()) {
                    PersonalModel.PAIR, PersonalModel.FIX -> gone.inKey(key)
                    PersonalModel.PHRASE -> gone.inPhrase(key)
                    else -> gone.isWord(key)
                }
                if (holds) counts += kind to key
            }
        }
        for ((kind, key) in counts) db.delete("personal_count", "lang = ? AND kind = ? AND key = ?", arrayOf(lang, kind, key))
        writeConfusions(db, lang, model, now)
        val capitals = ArrayList<Pair<String, String>>()
        db.rawQuery("SELECT word, form FROM learned_capital WHERE lang = ?", arrayOf(lang)).use { c ->
            while (c.moveToNext()) if (gone.isWord(c.getString(0)) || gone.isWord(c.getString(1))) capitals += c.getString(0) to c.getString(1)
        }
        for ((w, form) in capitals) db.delete("learned_capital", "lang = ? AND word = ? AND form = ?", arrayOf(lang, w, form))
    }

    private fun writeConfusions(db: SQLiteDatabase, lang: String, model: PersonalModel, now: Long) {
        val kind = PersonalModel.CONFUSION.toString()
        db.delete("personal_count", "lang = ? AND kind = ?", arrayOf(lang, kind))
        db.compileStatement("INSERT INTO personal_count(lang, kind, key, value, changed_at) VALUES (?, ?, ?, ?, ?)").use { ins ->
            model.entries().filter { it.tag == PersonalModel.CONFUSION && !it.value.isNaN() }
                .forEach { ins.insert(lang, kind, it.key, it.value, now) }
        }
    }
}
