package com.github.dm17ryk.smartaikeyboard.store

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import com.github.dm17ryk.smartaikeyboard.engine.ForgottenWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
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
 *
 * A save writes only the keys that changed ([writeWordChanges], [writeModelChanges], #727), reading no
 * other row. A whole write ([writeWords], [writeModel]: a move-in, a table pruned at its cap) puts only what
 * differs: the rows of the language are read, and only the rows that are new or differ are written
 * and only the rows no longer there deleted (each one overwritten with zeros on disk, `secure_delete`).
 */
internal object StoreRows {
    /** 1: #726's tables; 2: [MADE_DELETION] (#727); 3: [MOVED_FILE] (#736); 4: [ASKED] (#750). */
    const val SCHEMA_VERSION = 4

    private const val CHANGED_AT = "changed_at INTEGER NOT NULL"

    /** When the user last asked for a learned word by hand ([LearnedWord.asked]); 0 in the rows from before version 4. */
    private const val ASKED = "asked INTEGER NOT NULL DEFAULT 0"

    /** The tables in the order they are made. Codes ([WordSource.code], [RemovedReason.code]) never change. */
    val SCHEMA = listOf(
        // The learned words, in the order they were learned ([seq], rising, not dense).
        "CREATE TABLE learned_word(lang TEXT NOT NULL, word TEXT NOT NULL, seq INTEGER NOT NULL, " +
            "source TEXT NOT NULL, count INTEGER NOT NULL, added INTEGER NOT NULL, last_used INTEGER NOT NULL, " +
            "kept INTEGER NOT NULL, $CHANGED_AT, $ASKED, PRIMARY KEY(lang, word)) WITHOUT ROWID",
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
        MOVED_FILE,
        MADE_DELETION,
    )

    /**
     * Every text file moved or merged in (#736): its length and SHA-256, never its words. A text file of
     * a language moved in is a left-over to delete when its hash is here, else one a build without the
     * store wrote, to merge ([TextMerge]). Every hash is kept: a file merged and then left over by a
     * kill is deleted, never merged twice. One that could not be read and is to be thrown away has its time
     * and length in place of the hash ([PersonalStore.knowFiles], #750). Version 3.
     */
    private const val MOVED_FILE =
        "CREATE TABLE IF NOT EXISTS moved_file(lang TEXT NOT NULL, file TEXT NOT NULL, sha256 TEXT NOT NULL, " +
            "length INTEGER NOT NULL, done_at INTEGER NOT NULL, PRIMARY KEY(lang, file, sha256)) WITHOUT ROWID"

    /**
     * The pending deletions ([PendingDeletions]) the store made, by their random id (never a word):
     * written in the deletion's own transaction, so the store knows what it did; dropped when the line
     * is taken off the list. Version 2.
     */
    private const val MADE_DELETION = "CREATE TABLE IF NOT EXISTS made_deletion(id TEXT NOT NULL PRIMARY KEY) WITHOUT ROWID"

    /** What makes a database of version [from] (1 and on) the one of [SCHEMA_VERSION]; the caller's transaction. */
    fun upgrade(db: SQLiteDatabase, from: Int) {
        if (from < 2) db.execSQL(MADE_DELETION)
        if (from < 3) db.execSQL(MOVED_FILE)
        if (from < 4) db.execSQL("ALTER TABLE learned_word ADD COLUMN $ASKED")
    }

    /** Every table that holds data of a language: [PersonalStore.deleteLanguage] empties them. */
    val DATA_TABLES = listOf("learned_word", "removed_word", "personal_count", "touch", "personal_value", "learned_capital")

    /** The tables of a language's learned words ([writeWords]). */
    val WORD_TABLES = listOf("learned_word", "removed_word", "learned_capital")

    /** The tables of a language's personal model ([writeModel]). */
    val MODEL_TABLES = listOf("personal_count", "touch", "personal_value")

    /** Every table. */
    val TABLES = DATA_TABLES + "migration" + "moved_file" + "made_deletion"

    /** Whether [lang] has a row in any of [tables]. */
    fun hasRows(db: SQLiteDatabase, lang: String, tables: List<String>): Boolean = tables.any { table ->
        db.rawQuery("SELECT 1 FROM $table WHERE lang = ? LIMIT 1", arrayOf(lang)).use { it.moveToFirst() }
    }

    /** The languages with data in any of [tables]. */
    fun languages(db: SQLiteDatabase, tables: List<String> = DATA_TABLES): Set<String> {
        val out = HashSet<String>()
        db.rawQuery(tables.joinToString(" UNION ") { "SELECT DISTINCT lang FROM $it" }, null).use { c ->
            while (c.moveToNext()) out += c.getString(0)
        }
        return out
    }

    private const val BOLDNESS = "boldness"

    /** The kinds of [PersonalModel.Entry] that hold a word or words, and go when one of them is deleted. */
    private val WORD_KINDS = listOf(PersonalModel.WORD, PersonalModel.PAIR, PersonalModel.FIX, PersonalModel.KEPT, PersonalModel.PHRASE)

    // ------------------------------------------------------------ reading

    fun readWords(db: SQLiteDatabase, lang: String): LearnedWords {
        val learned = ArrayList<LearnedWord>()
        db.rawQuery(
            "SELECT word, source, count, added, last_used, kept, asked FROM learned_word WHERE lang = ? ORDER BY seq",
            arrayOf(lang),
        ).use { c -> while (c.moveToNext()) learned += c.learnedWord().copy(asked = c.getLong(6)) }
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

    private fun Cursor.learnedWord() = LearnedWord(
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

    /** Whether a text file [file] of [lang] with this SHA-256 (hex) was moved or merged in ([MOVED_FILE]). */
    fun knownFile(db: SQLiteDatabase, lang: String, file: String, sha256: String): Boolean =
        db.rawQuery("SELECT 1 FROM moved_file WHERE lang = ? AND file = ? AND sha256 = ?", arrayOf(lang, file, sha256))
            .use { it.moveToFirst() }

    /** Records a text file [file] of [lang] moved or merged in, by its SHA-256 (hex) and [length]. */
    fun recordFile(db: SQLiteDatabase, lang: String, file: String, sha256: String, length: Long, now: Long) {
        db.compileStatement("INSERT OR REPLACE INTO moved_file(lang, file, sha256, length, done_at) VALUES (?, ?, ?, ?, ?)").use {
            it.bindAll(listOf(lang, file, sha256, length, now))
            it.executeInsert()
        }
    }

    /** Whether the store made the pending deletion [id] ([markMade]). */
    fun isMade(db: SQLiteDatabase, id: String): Boolean =
        db.rawQuery("SELECT 1 FROM made_deletion WHERE id = ?", arrayOf(id)).use { it.moveToFirst() }

    // ------------------------------------------------------------ writing

    /** Notes the pending deletion [id] made, inside its transaction. */
    fun markMade(db: SQLiteDatabase, id: String) {
        db.compileStatement("INSERT OR IGNORE INTO made_deletion(id) VALUES (?)").use {
            it.bindString(1, id)
            it.executeInsert()
        }
    }

    /** Drops the note of the pending deletion [id]: its line is off the list. */
    fun forgetMade(db: SQLiteDatabase, id: String) {
        db.delete("made_deletion", "id = ?", arrayOf(id))
    }

    /**
     * Puts [words] in place of the learned and removed words of [lang], writing only what changed.
     * Both lists are taken at one moment ([LearnedWords.snapshot]): a word the user restores or removes
     * meanwhile is stored in exactly one table. [midway] runs between the two (a test makes it fail, or
     * change [words], there). Returns the number of rows the words have (all of them, not only those
     * written).
     */
    fun writeWords(db: SQLiteDatabase, lang: String, words: LearnedWords, now: Long, midway: () -> Unit = {}): Int {
        val both = words.snapshot()
        val learned = both.learned
        val seqs = sequenced(db, "learned_word", lang, learned.map { it.word })
        val wanted = LinkedHashMap<List<Any>, List<Any?>>()
        learned.forEachIndexed { i, e -> wanted[listOf(e.word)] = listOf(seqs[i]) + e.columns() + e.asked }
        sync(db, Table.LEARNED, lang, wanted, now)
        midway()
        return learned.size + putRemoved(db, lang, both.removed, now)
    }

    /** Puts the Removed list of [words] in place of the one of [lang], writing only what changed. Returns its size. */
    fun writeRemoved(db: SQLiteDatabase, lang: String, words: LearnedWords, now: Long): Int =
        putRemoved(db, lang, words.removedEntries(), now)

    private fun putRemoved(db: SQLiteDatabase, lang: String, removed: List<RemovedWord>, now: Long): Int {
        val seqs = sequenced(db, "removed_word", lang, removed.map { it.word })
        val wanted = LinkedHashMap<List<Any>, List<Any?>>()
        removed.forEachIndexed { i, r ->
            wanted[listOf(r.word)] = listOf(seqs[i]) + r.entry.columns() + listOf(r.removedAt, r.reason.code, r.note)
        }
        sync(db, Table.REMOVED, lang, wanted, now)
        return removed.size
    }

    /** source, count, added, last_used and kept, as stored: what a learned and a removed word have both. */
    private fun LearnedWord.columns(): List<Any?> = listOf(source.code, count.toLong(), added, lastUsed, if (kept) 1L else 0L)

    /**
     * The `seq` of each of [words] (in their order) in [table]: the stored one while the order holds,
     * else one past the largest so far, so a word that keeps its place keeps its row as it is.
     */
    private fun sequenced(db: SQLiteDatabase, table: String, lang: String, words: List<String>): List<Long> {
        val stored = HashMap<String, Long>()
        var next = 0L
        db.rawQuery("SELECT word, seq FROM $table WHERE lang = ?", arrayOf(lang)).use { c ->
            while (c.moveToNext()) {
                stored[c.getString(0)] = c.getLong(1)
                next = maxOf(next, c.getLong(1) + 1)
            }
        }
        var last = -1L
        return words.map { w ->
            val seq = stored[w]?.takeIf { it > last } ?: next++
            last = seq
            seq
        }
    }

    /**
     * Puts [model] in place of the model of [lang], writing only what changed. An entry with a NaN
     * value is left out: SQLite cannot keep one, and no count of the model is meant to be one.
     * [midway] runs between the counts and the touches. Returns the number of rows the model has.
     */
    fun writeModel(db: SQLiteDatabase, lang: String, model: PersonalModel, now: Long, midway: () -> Unit = {}): Int {
        val values = LinkedHashMap<List<Any>, List<Any?>>()
        val counts = LinkedHashMap<List<Any>, List<Any?>>()
        val touches = LinkedHashMap<List<Any>, List<Any?>>()
        for (e in model.entries()) {
            if (e.values.any { it.isNaN() }) continue
            when (e.tag) {
                PersonalModel.BOLDNESS -> values[listOf(BOLDNESS)] = listOf(e.value)
                PersonalModel.TOUCH, PersonalModel.LARGE_TOUCH ->
                    touches[listOf(if (e.tag == PersonalModel.LARGE_TOUCH) 1L else 0L, e.key)] = e.values.toList()
                else -> counts[listOf(e.tag.toString(), e.key)] = listOf(e.value)
            }
        }
        sync(db, Table.VALUE, lang, values, now)
        sync(db, Table.COUNT, lang, counts, now)
        midway()
        sync(db, Table.TOUCH, lang, touches, now)
        return values.size + counts.size + touches.size
    }

    // ------------------------------------------------------------ the capitals the user keeps on words (#679)

    /** The capitals of [lang], as stored: one table row per form of a word, put together by [LearnedCapitals.fromForms]. */
    fun readCapitals(db: SQLiteDatabase, lang: String): LearnedCapitals {
        val forms = ArrayList<LearnedCapitals.FormRow>()
        db.rawQuery(
            "SELECT word, form, capital_uses, lower_uses, undone, undone_at, last_used FROM learned_capital WHERE lang = ?",
            arrayOf(lang),
        ).use { c ->
            while (c.moveToNext()) {
                forms += LearnedCapitals.FormRow(c.getString(0), c.getString(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getLong(5), c.getLong(6))
            }
        }
        return LearnedCapitals().load(LearnedCapitals.fromForms(forms))
    }

    /** The table's row (key, values) of every form of [rows], by word. */
    private fun capitalRows(rows: Map<String, LearnedCapitals.Row>): LinkedHashMap<List<Any>, List<Any?>> {
        val wanted = LinkedHashMap<List<Any>, List<Any?>>()
        for ((word, row) in rows) for (f in LearnedCapitals.formRowsOf(word, row)) {
            wanted[listOf(f.word, f.form)] = listOf(f.uses.toLong(), f.lowerUses.toLong(), f.sinceUndo.toLong(), f.undoneAt, f.lastUsed)
        }
        return wanted
    }

    /** Puts [capitals] in place of the capitals of [lang], writing only what changed. Returns the number of rows they have. */
    fun writeCapitals(db: SQLiteDatabase, lang: String, capitals: LearnedCapitals, now: Long): Int {
        val wanted = capitalRows(capitals.snapshot())
        sync(db, Table.CAPITAL, lang, wanted, now)
        return wanted.size
    }

    /**
     * Writes the capitals of [changes], as [capitals] holds them now ([LearnedCapitals.rowsOf]): of each word
     * the stored forms are made the forms it has, none when it is gone. Returns the rows written or deleted.
     */
    fun writeCapitalChanges(db: SQLiteDatabase, lang: String, capitals: LearnedCapitals, changes: LearnedCapitals.Changes, now: Long): Int {
        if (changes.whole) return writeCapitals(db, lang, capitals, now)
        var written = 0
        for ((word, row) in capitals.rowsOf(changes)) {
            val wanted = capitalRows(if (row == null) emptyMap() else mapOf(word to row))
            written += sync(db, Table.CAPITAL, lang, wanted, now, " AND word = ?", listOf(word))
        }
        return written
    }

    // ------------------------------------------------------------ writing what changed (#727)

    /**
     * Writes the learned and removed words of [changes], as [words] holds them now ([LearnedWords.rowsOf],
     * read here, so a word removed after the changes were taken is deleted, not written back): a word
     * still there is updated in place, or put after the others ([LearnedWords.Row.moved], or not stored
     * yet); a word gone is deleted. Reads no other row. Returns the number of rows written or deleted.
     */
    fun writeWordChanges(db: SQLiteDatabase, lang: String, words: LearnedWords, changes: LearnedWords.Changes, now: Long): Int {
        if (changes.whole) return writeWords(db, lang, words, now) // the notes outgrew the lists
        val rows = words.rowsOf(changes)
        var written = deleteKeys(db, Table.LEARNED, lang, rows.goneWords.map { listOf(it) })
        written += putInOrder(db, Table.LEARNED, lang, rows.words.map { Triple(it.value.word, it.value.columns() + it.value.asked, it.moved) }, now)
        written += deleteKeys(db, Table.REMOVED, lang, rows.goneRemoved.map { listOf(it) })
        val removed = rows.removed.map { r ->
            Triple(r.value.word, r.value.entry.columns() + listOf(r.value.removedAt, r.value.reason.code, r.value.note), r.moved)
        }
        written += putInOrder(db, Table.REMOVED, lang, removed, now)
        return written
    }

    /**
     * Writes the entries of [changes], as [model] holds them now ([PersonalModel.rowsOf], read here): a
     * table changed as a whole (pruned at its cap) is put in place of the stored one; an entry still there is
     * written, one gone (or NaN, which SQLite cannot keep) deleted. Returns the rows written or deleted.
     */
    fun writeModelChanges(db: SQLiteDatabase, lang: String, model: PersonalModel, changes: PersonalModel.Changes, now: Long): Int {
        val rows = model.rowsOf(changes)
        var written = 0
        for ((tag, entries) in rows.tables) {
            val (t, where, args) = tableOf(tag)
            val wanted = LinkedHashMap<List<Any>, List<Any?>>()
            for (e in entries) if (e.values.none { it.isNaN() }) rowOf(e).let { (_, key, values) -> wanted[key] = values }
            written += sync(db, t, lang, wanted, now, where, args)
        }
        val gone = rows.gone.map { tableOf(it.tag).first to keyOf(it.tag, it.key) } +
            rows.entries.filter { e -> e.values.any { it.isNaN() } }.map { tableOf(it.tag).first to keyOf(it.tag, it.key) }
        for ((t, keys) in gone.groupBy({ it.first }, { it.second })) written += deleteKeys(db, t, lang, keys)
        val put = rows.entries.filter { e -> e.values.none { it.isNaN() } }.map(::rowOf)
        for ((t, list) in put.groupBy { it.first }) written += putRows(db, t, lang, list.map { it.second to it.third }, now)
        return written
    }

    /** The table of an entry of [tag], and the condition that picks that tag's rows in it. */
    private fun tableOf(tag: Char): Triple<Table, String, List<String>> = when (tag) {
        PersonalModel.BOLDNESS -> Triple(Table.VALUE, " AND name = ?", listOf(BOLDNESS))
        PersonalModel.TOUCH, PersonalModel.LARGE_TOUCH ->
            Triple(Table.TOUCH, " AND large = ?", listOf(if (tag == PersonalModel.LARGE_TOUCH) "1" else "0"))
        else -> Triple(Table.COUNT, " AND kind = ?", listOf(tag.toString()))
    }

    /** The key columns (after `lang`) of the row of entry [tag] [key]. */
    private fun keyOf(tag: Char, key: String): List<Any> = when (tag) {
        PersonalModel.BOLDNESS -> listOf(BOLDNESS)
        PersonalModel.TOUCH, PersonalModel.LARGE_TOUCH -> listOf(if (tag == PersonalModel.LARGE_TOUCH) 1L else 0L, key)
        else -> listOf(tag.toString(), key)
    }

    /** The table, key and value columns of the row of [e]. */
    private fun rowOf(e: PersonalModel.Entry): Triple<Table, List<Any>, List<Any?>> {
        val t = tableOf(e.tag).first
        val values: List<Any?> = if (t == Table.COUNT || t == Table.VALUE) listOf(e.value) else e.values.toList()
        return Triple(t, keyOf(e.tag, e.key), values)
    }

    /** Deletes the rows of [lang] in [t] with these [keys]. Returns how many were there. */
    private fun deleteKeys(db: SQLiteDatabase, t: Table, lang: String, keys: List<List<Any>>): Int {
        if (keys.isEmpty()) return 0
        var deleted = 0
        db.compileStatement("DELETE FROM ${t.table} WHERE lang = ? AND ${t.keys.joinToString(" AND ") { "$it = ?" }}").use { del ->
            for (key in keys) {
                del.bindAll(listOf(lang) + key)
                deleted += del.executeUpdateDelete()
            }
        }
        return deleted
    }

    /** Writes (INSERT OR REPLACE) the [rows] (key, values) of [lang] in [t]. Returns how many. */
    private fun putRows(db: SQLiteDatabase, t: Table, lang: String, rows: List<Pair<List<Any>, List<Any?>>>, now: Long): Int {
        if (rows.isEmpty()) return 0
        val columns = (t.keys + t.values).joinToString(", ")
        val marks = List(1 + t.keys.size + t.values.size + 1) { "?" }.joinToString(", ")
        db.compileStatement("INSERT OR REPLACE INTO ${t.table}(lang, $columns, changed_at) VALUES ($marks)").use { put ->
            for ((key, values) in rows) {
                put.bindAll(listOf(lang) + key + values + now)
                put.executeInsert()
            }
        }
        return rows.size
    }

    /**
     * Writes the [rows] (word, values after `seq`, moved) of [lang] in [t], a table kept in order by
     * `seq`: a row not moved is updated in place, keeping its `seq`; a moved row, or one not stored, is
     * put after every stored one, in the order of [rows]. Returns how many were written.
     */
    private fun putInOrder(db: SQLiteDatabase, t: Table, lang: String, rows: List<Triple<String, List<Any?>, Boolean>>, now: Long): Int {
        if (rows.isEmpty()) return 0
        val rest = t.values.drop(1) // after seq
        var next: Long? = null
        fun nextSeq(): Long {
            val seq = next ?: db.rawQuery("SELECT COALESCE(MAX(seq), -1) + 1 FROM ${t.table} WHERE lang = ?", arrayOf(lang)).use {
                it.moveToFirst()
                it.getLong(0)
            }
            next = seq + 1
            return seq
        }
        val update = db.compileStatement("UPDATE ${t.table} SET ${rest.joinToString(", ") { "$it = ?" }}, changed_at = ? WHERE lang = ? AND word = ?")
        val insert = db.compileStatement(
            "INSERT OR REPLACE INTO ${t.table}(lang, word, ${t.values.joinToString(", ")}, changed_at) " +
                "VALUES (${List(2 + t.values.size + 1) { "?" }.joinToString(", ")})",
        )
        try {
            for ((word, values, moved) in rows) {
                if (!moved) {
                    update.bindAll(values + now + lang + word)
                    if (update.executeUpdateDelete() > 0) continue
                }
                insert.bindAll(listOf(lang, word, nextSeq()) + values + now)
                insert.executeInsert()
            }
        } finally {
            update.close()
            insert.close()
        }
        return rows.size
    }

    fun markMoved(db: SQLiteDatabase, lang: String, file: String, rows: Int, now: Long) {
        db.compileStatement("INSERT OR REPLACE INTO migration(lang, file, rows, done_at) VALUES (?, ?, ?, ?)").use {
            it.bindAll(listOf(lang, file, rows.toLong(), now))
            it.executeInsert()
        }
    }

    // ------------------------------------------------------------ rows that changed

    /** A table as [sync] writes it: its key columns after `lang`, then its value columns. */
    private enum class Table(val table: String, val keys: List<String>, val values: List<String>) {
        LEARNED("learned_word", listOf("word"), listOf("seq", "source", "count", "added", "last_used", "kept", "asked")),
        REMOVED(
            "removed_word", listOf("word"),
            listOf("seq", "source", "count", "added", "last_used", "kept", "removed_at", "reason", "note"),
        ),
        COUNT("personal_count", listOf("kind", "key"), listOf("value")),
        TOUCH("touch", listOf("large", "letter"), listOf("count", "dx", "dy")),
        VALUE("personal_value", listOf("name"), listOf("value")),
        CAPITAL("learned_capital", listOf("word", "form"), listOf("capital_uses", "lower_uses", "undone", "undone_at", "last_used")),
    }

    /**
     * Makes the rows of [lang] in [t] (those [where] picks, with [whereArgs]) the [wanted] ones, by key:
     * deletes the rows not wanted and writes those that are new or differ, with [now] as their
     * [CHANGED_AT]. Integers are Long, reals Double, text String, as SQLite gives them back. Returns the
     * number of rows written or deleted.
     */
    private fun sync(
        db: SQLiteDatabase,
        t: Table,
        lang: String,
        wanted: Map<List<Any>, List<Any?>>,
        now: Long,
        where: String = "",
        whereArgs: List<String> = emptyList(),
    ): Int {
        var written = 0
        val stored = HashMap<List<Any>, List<Any?>>()
        val columns = (t.keys + t.values).joinToString(", ")
        db.rawQuery("SELECT $columns FROM ${t.table} WHERE lang = ?$where", (listOf(lang) + whereArgs).toTypedArray()).use { c ->
            while (c.moveToNext()) {
                val key = t.keys.indices.map { c.value(it) ?: "" }
                stored[key] = t.values.indices.map { c.value(t.keys.size + it) }
            }
        }
        val keyMatch = t.keys.joinToString(" AND ") { "$it = ?" }
        db.compileStatement("DELETE FROM ${t.table} WHERE lang = ? AND $keyMatch").use { del ->
            for (key in stored.keys) {
                if (key in wanted) continue
                del.bindAll(listOf(lang) + key)
                written += del.executeUpdateDelete()
            }
        }
        val marks = List(1 + t.keys.size + t.values.size + 1) { "?" }.joinToString(", ")
        db.compileStatement("INSERT OR REPLACE INTO ${t.table}(lang, $columns, changed_at) VALUES ($marks)").use { put ->
            for ((key, values) in wanted) {
                if (stored[key] == values) continue
                put.bindAll(listOf(lang) + key + values + now)
                put.executeInsert()
                written++
            }
        }
        return written
    }

    private fun Cursor.value(i: Int): Any? = when (getType(i)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> getLong(i)
        Cursor.FIELD_TYPE_FLOAT -> getDouble(i)
        else -> getString(i)
    }

    private fun SQLiteStatement.bindAll(args: List<Any?>) {
        clearBindings()
        args.forEachIndexed { i, a ->
            when (a) {
                null -> bindNull(i + 1)
                is String -> bindString(i + 1, a)
                is Long -> bindLong(i + 1, a)
                is Double -> bindDouble(i + 1, a)
                else -> error("unexpected ${a.javaClass}")
            }
        }
    }

    // ------------------------------------------------------------ forgetting

    /**
     * Deletes [word] from every table of [lang] but the Removed list (Dmitry on #644), as the store has
     * it, not as memory has it: every learned word that is the word as [ForgottenWord] compares words
     * (any case, "ё" as "е"), the counts, pairs, fixes, kept marks and phrases that hold it, every note
     * of the Removed list that names it, and its capitals. The confusions are put as [model] has them,
     * which forgot the ones the word's fixes added; the Removed list as [words] has it, the word now in it.
     */
    fun deleteWord(db: SQLiteDatabase, lang: String, word: String, words: LearnedWords, model: PersonalModel, now: Long) {
        val gone = ForgottenWord(word)
        deleteWhere(db, "learned_word", lang, listOf("word")) { gone.isWord(it[0]) }
        writeRemoved(db, lang, words, now)
        clearNotes(db, lang, gone)
        val kinds = WORD_KINDS.joinToString(", ") { "'$it'" }
        deleteWhere(db, "personal_count", lang, listOf("kind", "key"), " AND kind IN ($kinds)") { (kind, key) ->
            when (kind.singleOrNull()) {
                PersonalModel.PAIR, PersonalModel.FIX -> gone.inKey(key)
                PersonalModel.PHRASE -> gone.inPhrase(key)
                else -> gone.isWord(key)
            }
        }
        val confusions = LinkedHashMap<List<Any>, List<Any?>>()
        model.entries().filter { it.tag == PersonalModel.CONFUSION && !it.value.isNaN() }
            .forEach { confusions[listOf(it.tag.toString(), it.key)] = listOf(it.value) }
        sync(db, Table.COUNT, lang, confusions, now, " AND kind = ?", listOf(PersonalModel.CONFUSION.toString()))
        deleteWhere(db, "learned_capital", lang, listOf("word", "form")) { (w, form) -> gone.isWord(w) || gone.isWord(form) }
    }

    /**
     * When a row of [lang] that holds [word] (any spelling [ForgottenWord] reads as it) was last written: its
     * capital rows and, with [learned], its row as a learned word; 0 with none (#841). Any write counts: the
     * word added, used, edited or brought back.
     */
    fun lastWritten(db: SQLiteDatabase, lang: String, word: String, learned: Boolean): Long {
        val gone = ForgottenWord(word)
        var last = 0L
        if (learned) {
            db.rawQuery("SELECT word, changed_at FROM learned_word WHERE lang = ?", arrayOf(lang)).use { c ->
                while (c.moveToNext()) if (gone.isWord(c.getString(0))) last = maxOf(last, c.getLong(1))
            }
        }
        db.rawQuery("SELECT word, form, changed_at FROM learned_capital WHERE lang = ?", arrayOf(lang)).use { c ->
            while (c.moveToNext()) if (gone.isWord(c.getString(0)) || gone.isWord(c.getString(1))) last = maxOf(last, c.getLong(2))
        }
        return last
    }

    /** The words the stored capital rows of [lang] keep under, that [word] stands for ("ё" as "е", #811). */
    fun capitalSpellings(db: SQLiteDatabase, lang: String, word: String): List<String> {
        val gone = ForgottenWord(word)
        return readCapitals(db, lang).snapshot().keys.filter(gone::isWord)
    }

    /**
     * Deletes the capital rows of [word] (any spelling [ForgottenWord] reads as it) of [lang] and stores the
     * Removed list as [words] has it, the name now in it; the counts, pairs and phrases stay (#811).
     */
    fun deleteCapitals(db: SQLiteDatabase, lang: String, word: String, words: LearnedWords, now: Long) {
        val gone = ForgottenWord(word)
        writeRemoved(db, lang, words, now)
        deleteWhere(db, "learned_capital", lang, listOf("word", "form")) { (w, form) -> gone.isWord(w) || gone.isWord(form) }
    }

    /** Takes [word] off the Removed list of [lang] (its own row only), and the word out of every note there. */
    fun dropRemoved(db: SQLiteDatabase, lang: String, word: String) {
        db.delete("removed_word", "lang = ? AND word = ?", arrayOf(lang, LearnedWords.normalize(word)))
        clearNotes(db, lang, ForgottenWord(word))
    }

    /** Sets to null every note of the Removed list of [lang] that is [gone] (the new spelling of an edit). */
    private fun clearNotes(db: SQLiteDatabase, lang: String, gone: ForgottenWord) {
        val words = ArrayList<String>()
        db.rawQuery("SELECT word, note FROM removed_word WHERE lang = ? AND note IS NOT NULL", arrayOf(lang)).use { c ->
            while (c.moveToNext()) if (gone.isWord(c.getString(1))) words += c.getString(0)
        }
        for (w in words) db.execSQL("UPDATE removed_word SET note = NULL WHERE lang = ? AND word = ?", arrayOf(lang, w))
    }

    /** Deletes the rows of [lang] in [table] whose [keys] (text columns) [match]. */
    private fun deleteWhere(
        db: SQLiteDatabase,
        table: String,
        lang: String,
        keys: List<String>,
        where: String = "",
        match: (List<String>) -> Boolean,
    ) {
        val found = ArrayList<List<String>>()
        db.rawQuery("SELECT ${keys.joinToString(", ")} FROM $table WHERE lang = ?$where", arrayOf(lang)).use { c ->
            while (c.moveToNext()) {
                val key = keys.indices.map { c.getString(it) }
                if (match(key)) found += key
            }
        }
        val keyMatch = keys.joinToString(" AND ") { "$it = ?" }
        for (key in found) db.delete(table, "lang = ? AND $keyMatch", (listOf(lang) + key).toTypedArray())
    }
}
