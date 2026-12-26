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
    fun `two rows are read as one word with the count of the one used more`() {
        val words = withBothRows().loadWords("he")!!
        assertEquals(1, words.size)
        assertEquals(3, words.get(sign)!!.count)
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
}
