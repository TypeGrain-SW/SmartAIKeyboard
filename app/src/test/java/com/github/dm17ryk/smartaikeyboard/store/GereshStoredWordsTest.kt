package com.github.dm17ryk.smartaikeyboard.store

import android.database.sqlite.SQLiteDatabase
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * A word stored under both spellings of its geresh (#761: "צ'יפס" and "צ׳יפס") is two rows, read as one word. What
 * the user then does to the word (removes it, renames it, drops it off the Removed list) must reach both rows, on the
 * real database: a row left behind would bring the word back at the next start.
 */
@RunWith(RobolectricTestRunner::class)
class GereshStoredWordsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dbFile by lazy { File(tmp.root, "databases/${PersonalStore.NAME}") }
    private val asideDir by lazy { File(tmp.root, "no_backup/${PersonalStore.ASIDE_DIR}") }
    private val pendingFile by lazy { File(tmp.root, "no_backup/${PersonalStore.PENDING_NAME}") }
    private val opened = ArrayList<PersonalStore>()

    private val apostrophe = "צ'יפס"
    private val sign = "צ׳יפס"

    private fun store(): PersonalStore =
        PersonalStore(dbFile, asideDir, { 1_000L }, pendingFile = pendingFile).also { opened += it }

    @After
    fun closeAll() = opened.forEach(PersonalStore::close)

    /** A store whose learned_word table has [apostrophe] and [sign] as two rows, and that was closed since. */
    private fun withBothRows(removedToo: Boolean = false): PersonalStore {
        store().also { assertTrue(it.replaceWords("he", LearnedWords())); it.close() }
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            listOf(apostrophe to 3, sign to 2).forEachIndexed { seq, (word, count) ->
                db.execSQL(
                    "INSERT INTO learned_word(lang, word, seq, source, count, added, last_used, kept, changed_at) " +
                        "VALUES ('he', ?, ?, 'typed', ?, 1, 1, 0, 1)",
                    arrayOf<Any>(word, seq, count),
                )
            }
            if (removedToo) {
                db.execSQL(
                    "INSERT INTO removed_word(lang, word, seq, source, count, added, last_used, kept, removed_at, reason, note, changed_at) " +
                        "VALUES ('he', ?, 0, 'typed', 1, 1, 1, 0, 5, 'deleted', NULL, 1)",
                    arrayOf<Any>(sign),
                )
            }
        }
        return store()
    }

    private fun rows(table: String): List<String> =
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT word FROM $table WHERE lang = 'he' ORDER BY seq", null).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0)) }
            }
        }

    private fun saveAndReload(store: PersonalStore, words: LearnedWords): LearnedWords {
        assertTrue(store.save("he", words, PersonalModel("he")))
        store.close()
        return store().loadWords("he")!!
    }

    @Test
    fun `two rows are read as one word with the counts of both`() {
        val words = withBothRows().loadWords("he")!!
        assertEquals(1, words.size)
        assertEquals(5, words.get(sign)!!.count)
        assertTrue(words.hasChanges)
    }

    @Test
    fun `a removed word does not come back at the next start, whatever removed it`() {
        for (reason in listOf(RemovedReason.DELETED, RemovedReason.FIXED, RemovedReason.CLEANUP, RemovedReason.REVIEW)) {
            tmp.root.deleteRecursively()
            val store = withBothRows()
            val words = store.loadWords("he")!!
            assertTrue(words.remove(sign, reason, 10L))
            val back = saveAndReload(store, words)
            assertNull("removed as $reason: still learned", back.get(apostrophe))
            assertNull("removed as $reason: still learned in the other spelling", back.get(sign))
            assertEquals("removed as $reason", 1, back.removedSize)
            assertEquals("removed as $reason", emptyList<String>(), rows("learned_word"))
        }
    }

    @Test
    fun `a renamed word leaves no row of its old spelling`() {
        val store = withBothRows()
        val words = store.loadWords("he")!!
        assertTrue(words.rename(sign, "צ'יפסים", 10L))
        val back = saveAndReload(store, words)
        assertNull(back.get(apostrophe))
        assertNull(back.get(sign))
        assertNotNull(back.get("צ'יפסים"))
        assertEquals(listOf("צ'יפסים"), rows("learned_word"))
    }

    @Test
    fun `a word dropped off the Removed list is gone for good`() {
        val store = withBothRows()
        val words = store.loadWords("he")!!
        assertTrue(words.remove(apostrophe, RemovedReason.DELETED, 10L))
        assertTrue(words.dropRemoved(sign))
        val back = saveAndReload(store, words)
        assertEquals(0, back.size)
        assertEquals(0, back.removedSize)
        assertEquals(emptyList<String>(), rows("learned_word"))
        assertEquals(emptyList<String>(), rows("removed_word"))
    }

    @Test
    fun `a removed row of a word that is also learned goes at the next save`() {
        val store = withBothRows(removedToo = true)
        val words = store.loadWords("he")!!
        assertEquals(1, words.size)
        assertEquals(0, words.removedSize)
        assertTrue(words.hasChanges)
        val back = saveAndReload(store, words)
        assertEquals(0, back.removedSize)
        assertEquals(emptyList<String>(), rows("removed_word"))
        assertFalse(back.hasChanges)
    }

    private class Row(val word: String, val source: String, val count: Int, val added: Long, val lastUsed: Long, val kept: Int)

    /** A store whose learned_word table has [rows] (in this order) and whose removed_word table has [removedRows], closed since. */
    private fun withRows(rows: List<Row>, removedRows: List<Row> = emptyList()): PersonalStore {
        store().also { assertTrue(it.replaceWords("he", LearnedWords())); it.close() }
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            rows.forEachIndexed { seq, r ->
                db.execSQL(
                    "INSERT INTO learned_word(lang, word, seq, source, count, added, last_used, kept, changed_at) " +
                        "VALUES ('he', ?, ?, ?, ?, ?, ?, ?, 1)",
                    arrayOf<Any>(r.word, seq, r.source, r.count, r.added, r.lastUsed, r.kept),
                )
            }
            removedRows.forEachIndexed { seq, r ->
                db.execSQL(
                    "INSERT INTO removed_word(lang, word, seq, source, count, added, last_used, kept, removed_at, reason, note, changed_at) " +
                        "VALUES ('he', ?, ?, ?, ?, ?, ?, ?, 5, 'deleted', NULL, 1)",
                    arrayOf<Any>(r.word, seq, r.source, r.count, r.added, r.lastUsed, r.kept),
                )
            }
        }
        return store()
    }

    @Test
    fun `the row kept of two spellings holds what both had, and the uses are added once, higher count first or last`() {
        val high = Row(sign, "edited", 9, 100L, 900L, 1)
        val low = Row(apostrophe, "typed", 2, 50L, 60L, 0)
        for (order in listOf(listOf(high, low), listOf(low, high))) {
            tmp.root.deleteRecursively()
            val store = withRows(order)
            assertEquals("read twice before a save: added once", 11, store.loadWords("he")!!.get(sign)!!.count)
            val words = store.loadWords("he")!!
            val back = saveAndReload(store, words)
            // One row, under the spelling that came first: the counts added, the source insisted on, the first and last use, the mark.
            val kept = order.first().word
            assertEquals(listOf(kept), rows("learned_word"))
            for (spelling in listOf(apostrophe, sign)) {
                val e = back.get(spelling)!!
                assertEquals(kept, e.word)
                assertEquals(11, e.count)
                assertEquals("edited", e.source.code)
                assertEquals(50L, e.added)
                assertEquals(900L, e.lastUsed)
                assertTrue(e.kept)
            }
            assertFalse(back.hasChanges)
        }
    }

    @Test
    fun `the removed row kept of two spellings is written whole, the other deleted`() {
        val a = Row(apostrophe, "typed", 2, 50L, 60L, 0)
        val b = Row(sign, "edited", 9, 100L, 900L, 1)
        for (order in listOf(listOf(a, b), listOf(b, a))) {
            tmp.root.deleteRecursively()
            val store = withRows(emptyList(), order)
            val words = store.loadWords("he")!!
            assertEquals(1, words.removedSize)
            val back = saveAndReload(store, words)
            assertEquals(1, back.removedSize)
            assertEquals(1, rows("removed_word").size)
            val written = back.removedList().single()
            // Whatever the loader kept, what is saved is what is read back, field for field.
            val before = words.removedList().single()
            assertEquals(before.word, written.word)
            assertEquals(before.entry.count, written.entry.count)
            assertEquals(before.entry.source, written.entry.source)
            assertEquals(before.entry.added, written.entry.added)
            assertEquals(before.entry.lastUsed, written.entry.lastUsed)
            assertEquals(before.entry.kept, written.entry.kept)
        }
    }
}
