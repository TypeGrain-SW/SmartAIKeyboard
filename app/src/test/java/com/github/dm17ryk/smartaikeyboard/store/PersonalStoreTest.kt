package com.github.dm17ryk.smartaikeyboard.store

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * The personal store (#719): what goes in comes back, a deleted word is gone from every table but the
 * Removed list and from the bytes on disk, a move-in killed at any step leaves the text file or the
 * whole store, a damaged database is set aside and any other is left in place, never deleted.
 *
 * The deletion checks do not use the code under test ([com.github.dm17ryk.smartaikeyboard.engine.ForgottenWord]):
 * [holdsForm] splits a text into its words and folds case and "ё" itself, and the bytes on disk are
 * searched for each spelling. They are read while the store is still open: a clean close checkpoints
 * the log on its own, and would hide a missing checkpoint.
 */
@RunWith(RobolectricTestRunner::class)
class PersonalStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dbFile by lazy { File(tmp.root, "databases/${PersonalStore.NAME}") }
    private val asideDir by lazy { File(tmp.root, "no_backup/${PersonalStore.ASIDE_DIR}") }
    private val opened = ArrayList<PersonalStore>()

    /** Where a test's text files are: `userdict/<lang>.txt`, `personal/<lang>.txt`. */
    private fun textFile(lang: String, what: String) =
        File(tmp.root, "${if (what == PersonalStore.WORDS) "userdict" else "personal"}/$lang.txt")

    /** A store as one run of the app has it. */
    private fun store(file: File = dbFile, clock: () -> Long = { 1_000L }): PersonalStore =
        PersonalStore(file, asideDir, clock, ::textFile).also { opened += it }

    @After
    fun closeAll() = opened.forEach(PersonalStore::close)

    private fun words(): LearnedWords = LearnedWords().apply {
        add("ёлка", WordSource.TYPED, 10L, count = 3)
        add("Елка", WordSource.HAND, 15L) // the same word to the learner: "ё" as "е"
        add("мама", WordSource.HAND, 20L)
        setKept("мама", true)
        add("превед", WordSource.UNDO, 30L)
        rename("превед", "привет", 40L) // "превед" goes to the Removed list with the note "привет"
        add("кот", WordSource.PICKED, 50L)
        remove("кот", RemovedReason.CLEANUP, 60L)
    }

    private fun model(): PersonalModel = PersonalModel("ru").apply {
        learnWord(null, "ёлка")
        learnWord(null, "Елка")
        learnWord("зелёная", "ёлка")
        learnWord("ёлка", "горит")
        learnWord("привет", "мама")
        learnFix("ёлак", "ёлка")
        learnFix("превет", "привет")
        learnKeptOverCorrection("ёлка")
        learnKeptOverCorrection("ёлко")
        learnPhrase("наша ёлка")
        learnPhrase("моя ёлочка")
        learnPhrase("кто-то звонил")
        learnTouch('а', Touch(0.1f, -0.2f))
        learnTouch('б', Touch(-0.3f, 0.4f), large = true)
        learnRejectedCorrection()
    }

    private fun PersonalModel.lines(): List<String> = StringBuilder().also(::save).lines().filter { it.isNotEmpty() && !it.startsWith("personal-model") }.sorted()

    @Test
    fun `learned words and the model come back as they went in`() {
        val words = words()
        val model = model()
        val first = store()
        assertTrue(first.replaceWords("ru", words))
        assertTrue(first.replaceModel("ru", model))
        first.close()

        val next = store()
        assertEquals(words.toText(), next.loadWords("ru")!!.toText())
        assertEquals(model.lines(), next.loadModel("ru")!!.lines())
        assertEquals(0, next.loadWords("en")!!.size)
        assertEquals(listOf("b\t0.0"), next.loadModel("en")!!.lines())
        assertEquals(false, next.isMoved("ru", PersonalStore.WORDS))
    }

    @Test
    fun `a write puts only the rows that changed`() {
        var now = 1_000L
        val store = store(clock = { now })
        val words = words()
        val model = model()
        store.replaceWords("ru", words)
        store.replaceModel("ru", model)

        now = 2_000L
        val before = model.lines().toSet()
        words.bump("мама", 2_000L)
        words.add("новое", WordSource.TYPED, 2_000L)
        model.learnWord(null, "мама")
        val modelChanges = model.lines().filter { it !in before }
        store.replaceWords("ru", words)
        store.replaceModel("ru", model)
        assertEquals(words.toText(), store.loadWords("ru")!!.toText())
        assertEquals(model.lines(), store.loadModel("ru")!!.lines())
        store.close()
        val changed = rows().filter { it.table != "migration" && it.column == "changed_at" && it.text == "2000" }.map { it.table }
        // мама (bumped) and новое, and the lines of the model that changed (мама's count, the boldness).
        assertEquals(2, changed.count { it == "learned_word" })
        assertEquals(0, changed.count { it == "removed_word" })
        assertTrue(modelChanges.toString(), modelChanges.any { it.startsWith("w\tмама\t") })
        assertEquals(modelChanges.toString(), modelChanges.size, changed.count { it != "learned_word" })
        assertTrue("$changed of ${rows().count { it.column == "changed_at" }}", changed.size < 6)
    }

    @Test
    fun `a deleted word is left in no table but the Removed list, in any of its forms`() {
        val words = words()
        val model = model()
        store().apply { replaceWords("ru", words); replaceModel("ru", model); close() }
        // Nothing writes capitals yet (#679): put rows in by hand.
        SQLiteDatabase.openDatabase(dbFile.path, null, RAW).use { db ->
            db.execSQL(
                "INSERT INTO learned_capital VALUES ('ru', 'ёлка', 'Ёлка', 2, 0, 0, 0, 0, 0), " +
                    "('ru', 'мама', 'Мама', 2, 0, 0, 0, 0, 0)",
            )
        }

        val store = store()
        assertEquals(listOf("ёлка", "елка"), words.forget("ЁЛКА", 70L))
        model.forgetWord("ЁЛКА")
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "ЁЛКА", words, model))

        val holding = rows().filter { holdsForm(it.text, "елка") }
        // Only the Removed list's own rows: the two forms, as words, with no note naming them.
        assertEquals(listOf("removed_word word елка", "removed_word word ёлка"), holding.map { "${it.table} ${it.column} ${it.text}" }.sorted())
        // What does not hold the word as a whole word stays, and the store agrees with memory.
        assertTrue(rows().any { it.text == "моя ёлочка" })
        assertTrue(rows().any { it.text == "Мама" })
        store.close()
        val back = store()
        assertEquals(model.lines(), back.loadModel("ru")!!.lines())
        assertEquals(words.toText(), back.loadWords("ru")!!.toText())
    }

    @Test
    fun `a deleted word goes from the notes of the Removed list too, on disk and in memory`() {
        val words = words()
        val store = store()
        store.replaceWords("ru", words)
        assertEquals("привет", words.removedList().single { it.word == "превед" }.note)

        // Taken off a Removed list that only names it in a note: the note goes.
        words.remove("привет", RemovedReason.DELETED, 70L)
        store.replaceWords("ru", words)
        assertEquals(PersonalStore.Deleted.MADE, store.dropRemoved("ru", "привет"))
        assertTrue(words.dropRemoved("привет"))
        assertNull(words.removedList().single { it.word == "превед" }.note)
        assertEquals(listOf<String>(), rows().filter { holdsForm(it.text, "привет") }.map { it.text })
        assertFalse(bytesOnDisk().holdsAny("привет"))

        // Deleted while learned: its note in the store goes even when memory still has it.
        val again = words()
        store.replaceWords("ru", again)
        again.remove("привет", RemovedReason.DELETED, 80L)
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "привет", again, PersonalModel("ru")))
        assertEquals(
            listOf("removed_word word привет"),
            rows().filter { holdsForm(it.text, "привет") }.map { "${it.table} ${it.column} ${it.text}" },
        )
    }

    @Test
    fun `a deleted word is gone from the bytes on disk while the store is open`() {
        for (secureDelete in listOf(true, false)) {
            tmp.root.listFiles()!!.forEach { it.deleteRecursively() }
            val words = LearnedWords()
            val model = PersonalModel("ru")
            // The word goes in first, so the thousands of rows after it move it between pages.
            words.add("ёлка", WordSource.TYPED, 1L)
            model.learnWord("зелёная", "ёлка")
            model.learnPhrase("наша ёлка")
            model.learnFix("ёлак", "ёлка")
            fill(words, model)
            val store = store()
            store.wantSecureDelete = secureDelete // off: a VACUUM takes its place
            assertTrue(store.replaceWords("ru", words))
            assertTrue(store.replaceModel("ru", model))
            assertTrue(bytesOnDisk().holds("наша ёлка"))

            words.forget("ёлка", 2L)
            model.forgetWord("ёлка")
            assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "ёлка", words, model))
            val afterDelete = bytesOnDisk()
            for (text in listOf("наша ёлка", "зелёная\tёлка", "ёлак\tёлка")) assertFalse("$secureDelete $text", afterDelete.holds(text))

            assertEquals(PersonalStore.Deleted.MADE, store.dropRemoved("ru", "ёлка"))
            assertFalse("secure_delete $secureDelete", bytesOnDisk().holdsAny("ёлка"))
            store.close()
        }
    }

    @Test
    fun `clearing the Removed list leaves none of its words on disk`() {
        val words = words()
        val store = store()
        store.replaceWords("ru", words)
        assertEquals(PersonalStore.Deleted.MADE, store.clearRemoved("ru"))
        val disk = bytesOnDisk()
        assertFalse(disk.holdsAny("кот"))
        assertFalse(disk.holdsAny("превед"))
        assertTrue(disk.holds("мама"))
    }

    @Test
    fun `a checkpoint a reader holds up does not stop the deletion and is finished at the next use`() {
        val words = words()
        val store = store()
        store.replaceWords("ru", words)
        store.busyCheckpoints = 3
        words.remove("мама", RemovedReason.DELETED, 70L)
        // Made: the owed checkpoint is made at the next use and at every open.
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "мама", words, PersonalModel("ru")))
        assertTrue("owed", File(dbFile.path + "-wal").length() > 0)
        assertNotNull(store.loadWords("ru")) // the next use finishes the checkpoint
        assertEquals(0L, File(dbFile.path + "-wal").length())
        assertEquals(PersonalStore.Deleted.MADE, store.dropRemoved("ru", "мама"))
        assertFalse(bytesOnDisk().holdsAny("мама"))
    }

    @Test
    fun `a checkpoint owed again and again is counted, and the count ends when it finishes`() {
        val store = store()
        store.replaceWords("ru", words())
        store.busyCheckpoints = 6 // two rounds of tries
        assertEquals(PersonalStore.Deleted.MADE, store.dropRemoved("ru", "кот"))
        assertEquals(1, store.owedInARow)
        assertNotNull(store.loadWords("ru")) // owed again at this use
        assertEquals(2, store.owedInARow)
        assertNotNull(store.loadWords("ru")) // finished
        assertEquals(0, store.owedInARow)
        assertEquals(0L, File(dbFile.path + "-wal").length())
    }

    @Test
    fun `a real reader on an older snapshot makes the checkpoint busy, so it is owed and finished at the next use`() {
        val words = words()
        val store = store()
        store.replaceWords("ru", words)
        // Another connection reads in a transaction: SQLite answers the TRUNCATE checkpoint with a busy
        // row, not an exception, while it holds the snapshot from before the deletion.
        val reader = SQLiteDatabase.openDatabase(dbFile.path, null, RAW or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING)
        try {
            reader.beginTransactionReadOnly()
            reader.rawQuery("SELECT count(*) FROM learned_word", null).use { assertTrue(it.moveToFirst()) }
            words.remove("мама", RemovedReason.DELETED, 70L)
            // Made all the same (#727): the checkpoint is owed, and made at the next use and at every open.
            assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "мама", words, PersonalModel("ru")))
            assertEquals("the checkpoint did not finish", 1, store.owedInARow)
            assertTrue("the log was not truncated", File(dbFile.path + "-wal").length() > 0)
            reader.endTransaction()
        } finally {
            reader.close()
        }
        assertNotNull(store.loadWords("ru")) // the owed checkpoint is finished at the next use
        assertEquals(0L, File(dbFile.path + "-wal").length())
        assertEquals(PersonalStore.Deleted.MADE, store.dropRemoved("ru", "мама"))
        assertFalse(bytesOnDisk().holdsAny("мама"))
    }

    /** How many rows of [table] hold [word] for "ru". */
    private fun rows(table: String, word: String): Int = SQLiteDatabase.openDatabase(dbFile.path, null, RAW).use { db ->
        db.rawQuery("SELECT count(*) FROM $table WHERE lang = 'ru' AND word = ?", arrayOf(word)).use { it.moveToFirst(); it.getInt(0) }
    }

    /** Writes [words] with [StoreRows.writeWords], running [meanwhile] between the learned and the removed words. */
    private fun writeWithChange(words: LearnedWords, meanwhile: () -> Unit) {
        store().apply { replaceWords("ru", words()); close() }
        SQLiteDatabase.openDatabase(dbFile.path, null, RAW).use { db ->
            db.beginTransaction()
            try {
                StoreRows.writeWords(db, "ru", words, 2_000L, midway = meanwhile)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    @Test
    fun `a word restored while the words are written is stored in one of the two tables, not lost`() {
        val words = words()
        writeWithChange(words) { assertTrue(words.restore("кот")) }
        assertEquals("кот is in exactly one table", 1, rows("learned_word", "кот") + rows("removed_word", "кот"))
    }

    @Test
    fun `a word removed while the words are written is stored in one of the two tables, not both`() {
        val words = words()
        writeWithChange(words) { assertTrue(words.remove("мама", RemovedReason.DELETED, 70L)) }
        assertEquals("мама is in exactly one table", 1, rows("learned_word", "мама") + rows("removed_word", "мама"))
    }

    @Test
    fun `a checkpoint owed by a run that died is finished at the next open`() {
        val words = words()
        val store = store()
        store.replaceWords("ru", words)
        store.busyCheckpoints = 3
        assertEquals(PersonalStore.Deleted.MADE, store.dropRemoved("ru", "кот")) // the checkpoint is owed: "кот" is still in the log
        val crashed = crashCopy()
        store.close()
        assertTrue("the log holds the word", bytesOnDisk(crashed).holdsAny("кот"))

        val next = store(crashed)
        assertNotNull(next.loadWords("ru")) // the open checkpoints
        assertFalse(bytesOnDisk(crashed).holdsAny("кот"))
        assertEquals(0L, File(crashed.path + "-wal").length())
    }

    @Test
    fun `a newer version only in the log is found before the database is opened for writing`() {
        store().apply { replaceWords("ru", words()); close() }
        val writer = SQLiteDatabase.openDatabase(dbFile.path, null, RAW or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING)
        writer.version = 99
        val crashed = crashCopy() // the newer app died: its version is in the log only
        writer.close()
        val main = crashed.readBytes()
        val log = File(crashed.path + "-wal").readBytes()
        assertTrue("the version is in the log", log.isNotEmpty())

        val store = store(crashed)
        assertNull(store.loadWords("ru"))
        assertTrue(store.broken)
        store.close()
        assertArrayEquals(main, crashed.readBytes())
        assertArrayEquals(log, File(crashed.path + "-wal").readBytes())
        assertFalse(asideDir.exists())
    }

    /** The database and its log as they are now, copied as a kill leaves them: no close, no checkpoint. */
    private fun crashCopy(): File {
        val crashed = File(tmp.root, "crashed/${PersonalStore.NAME}").apply { parentFile!!.deleteRecursively(); parentFile!!.mkdirs() }
        for (suffix in listOf("", "-wal")) File(dbFile.path + suffix).takeIf { it.exists() }?.copyTo(File(crashed.path + suffix))
        return crashed
    }

    @Test
    fun `a move-in killed at any step leaves the text file or the whole store`() {
        // Seeded: the store has words of its own, so the words file is merged; not: the first move of both (#751).
        for (seeded in listOf(true, false)) {
            for (step in PersonalStore.Step.entries) {
                for (what in listOf(PersonalStore.WORDS, PersonalStore.MODEL)) {
                    tmp.root.listFiles()!!.forEach { it.deleteRecursively() }
                    val text = textFile("ru", what).apply { parentFile!!.mkdirs(); writeText("the old file") }
                    val words = words()
                    val model = model()
                    val store = store()
                    val own = if (seeded) listOf("старое") else emptyList()
                    if (seeded) store.replaceWords("ru", LearnedWords().apply { add("старое", WordSource.TYPED, 1L) })
                    store.failAt = step
                    assertThrows(PersonalStore.InjectedFailure::class.java) {
                        if (what == PersonalStore.WORDS) store.moveWordsIn("ru", text) { words } else store.moveModelIn("ru", text) { model }
                    }
                    // The process dies here: no clean close, no checkpoint. The files as they are now.
                    val crashed = crashCopy()
                    store.close()

                    val next = store(crashed)
                    val label = "seeded=$seeded $step $what"
                    val taken = step >= PersonalStore.Step.AFTER_COMMIT
                    if (taken) {
                        // Seeded, the words meet the store's own "старое": merged with it, never moved over it (#736).
                        if (what == PersonalStore.WORDS) {
                            val all = (own + words.entries().map { it.word }).sorted()
                            assertEquals(label, all, next.loadWords("ru")!!.entries().map { it.word }.sorted())
                        } else {
                            assertEquals(label, model.lines(), next.loadModel("ru")!!.lines())
                        }
                    } else {
                        assertEquals(label, "the old file", text.readText())
                        assertEquals(label, own, next.loadWords("ru")!!.entries().map { it.word })
                        assertEquals(label, listOf("b\t0.0"), next.loadModel("ru")!!.lines())
                    }
                    // Only a first move marks the file moved: the model always, the words when the store had none.
                    val firstMove = what == PersonalStore.MODEL || !seeded
                    assertEquals(label, firstMove && taken, next.isMoved("ru", what))
                    assertTrue(label, text.exists())
                    next.close()
                }
            }
        }
    }

    @Test
    fun `a move-in deletes the text file, and once moved only deletes a left-over one`() {
        val text = textFile("ru", PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("the old file") }
        val store = store()
        assertTrue(store.moveWordsIn("ru", text) { words() })
        assertEquals(PersonalStore.Took.MOVED, store.lastTook)
        assertFalse(text.exists())
        assertEquals(true, store.isMoved("ru", PersonalStore.WORDS))
        assertEquals(false, store.isMoved("ru", PersonalStore.MODEL))

        // The same file left over (a kill before its delete): its hash is known, it is not read in again.
        text.writeText("the old file")
        assertTrue(store.moveWordsIn("ru", text) { error("a left-over is not read") })
        assertEquals(PersonalStore.Took.LEFT_OVER, store.lastTook)
        assertFalse(text.exists())
        assertEquals(words().toText(), store.loadWords("ru")!!.toText())

        // A delete of a word takes a left-over copy along: it holds the word as plain text.
        text.writeText("the old file")
        val words = words().apply { forget("ёлка", 70L) }
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "ёлка", words, PersonalModel("ru")))
        assertFalse(text.exists())

        // No file: nothing to take in, nothing marked.
        assertTrue(store.moveModelIn("ru", text) { error("no file to read") })
        assertEquals(PersonalStore.Took.NOTHING, store.lastTook)
        assertEquals(false, store.isMoved("ru", PersonalStore.MODEL))
    }

    @Test
    fun `a file of unknown hash is not deleted with a word, and its merge does not bring the word back`() {
        val text = textFile("ru", PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("the old file") }
        val store = store()
        assertTrue(store.moveWordsIn("ru", text) { words() })

        // A build without the store wrote a new file, which learned the word again.
        text.writeText("written later")
        val words = words().apply { forget("мама", 70L) }
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "мама", words, PersonalModel("ru")))
        assertEquals("written later", text.readText())

        val later = LearnedWords().apply {
            add("мама", WordSource.TYPED, 80L)
            add("новое", WordSource.TYPED, 80L)
        }
        assertTrue(store.moveWordsIn("ru", text) { later })
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        assertFalse(text.exists())
        val stored = store.loadWords("ru")!!
        assertFalse("мама" in stored)
        assertTrue(stored.isRemoved("мама"))
        assertTrue("новое" in stored)
    }

    @Test
    fun `a damaged database is set aside as one set, not deleted, and the next run starts afresh`() {
        dbFile.parentFile!!.mkdirs()
        val garbage = ByteArray(8192) { (it * 31 + 7).toByte() }
        dbFile.writeBytes(garbage)

        val store = store()
        assertNull(store.loadWords("ru"))
        assertTrue(store.broken)
        assertFalse(store.replaceWords("ru", words()))
        assertFalse(dbFile.exists())
        val set = asideSet()
        assertArrayEquals(garbage, File(set, PersonalStore.NAME).readBytes())

        val next = store()
        assertTrue(next.replaceWords("ru", words()))
        assertEquals(words().toText(), next.loadWords("ru")!!.toText())
    }

    @Test
    fun `a database damaged past its first page is set aside when read`() {
        store().apply { replaceWords("ru", words()); replaceModel("ru", model()); close() }
        val bytes = dbFile.readBytes()
        for (i in PAGE until bytes.size) bytes[i] = 0x5A
        dbFile.writeBytes(bytes)

        val store = store()
        assertNull(store.loadModel("ru") ?: store.loadWords("ru"))
        assertTrue(store.broken)
        assertFalse(dbFile.exists())
        // Kept as it was: only the header's change counter may differ (SQLite opened it).
        val aside = File(asideSet(), PersonalStore.NAME).readBytes()
        assertEquals(bytes.size, aside.size)
        assertArrayEquals(bytes.copyOfRange(PAGE, bytes.size), aside.copyOfRange(PAGE, aside.size))
    }

    @Test
    fun `a database of a newer version is left where it is, untouched`() {
        store().apply { replaceWords("ru", words()); close() }
        SQLiteDatabase.openDatabase(dbFile.path, null, RAW).use { it.version = 99 }
        val before = dbFile.readBytes()

        val store = store()
        assertNull(store.loadWords("ru"))
        assertTrue(store.broken)
        assertFalse(store.replaceWords("ru", words()))
        store.close()
        assertArrayEquals(before, dbFile.readBytes())
        assertFalse(File(dbFile.path + "-wal").exists())
        assertFalse(asideDir.exists())
    }

    @Test
    fun `a database that will not open for another reason is left in place and tried at the next start`() {
        store().apply { replaceWords("ru", words()); close() }
        val moved = File(tmp.root, "kept.db")
        assertTrue(dbFile.renameTo(moved))
        dbFile.mkdirs() // a folder where the file should be: SQLite cannot open it, and it is no damage

        val store = store()
        assertNull(store.loadWords("ru"))
        assertTrue(store.broken)
        assertTrue(dbFile.isDirectory)
        assertFalse(asideDir.exists())

        assertTrue(dbFile.delete())
        assertTrue(moved.renameTo(dbFile))
        assertEquals(words().toText(), store().loadWords("ru")!!.toText())
    }

    @Test
    fun `only the newest set aside is kept, for 7 days, and none once a word is deleted`() {
        var now = 1_000L
        fun damage() {
            dbFile.parentFile!!.mkdirs()
            dbFile.writeBytes(ByteArray(8192) { (it * 31 + 7).toByte() })
            store(clock = { now }).loadWords("ru")
        }
        damage()
        now = 2_000L
        damage()
        assertEquals(listOf("2000"), asideDir.list()!!.toList())

        // A healthy run 7 days on: the set aside is too old.
        val week = PersonalStore.ASIDE_DAYS * 24 * 60 * 60 * 1000
        now = 2_000L + week
        store(clock = { now }).apply { replaceWords("ru", words()); close() }
        assertEquals(listOf("2000"), asideDir.list()!!.toList())
        now += 1
        store(clock = { now }).apply { loadWords("ru"); close() }
        assertEquals(0, asideDir.list().orEmpty().size)

        for (delete in listOf<PersonalStore.() -> PersonalStore.Deleted>(
            { deleteWord("ru", "мама", words().apply { forget("мама", 70L) }, PersonalModel("ru")) },
            { dropRemoved("ru", "кот") },
            { clearRemoved("ru") },
            { deleteLanguage("en") },
        )) {
            File(asideDir, now.toString()).apply { mkdirs(); File(this, PersonalStore.NAME).writeText("мама") }
            val store = store(clock = { now })
            assertEquals(PersonalStore.Deleted.MADE, store.delete())
            assertFalse(asideDir.exists())
            store.close()
        }
    }

    @Test
    fun `deleting a language or everything leaves nothing behind`() {
        val store = store()
        assertTrue(store.moveWordsIn("ru", File(tmp.root, "ru.txt").apply { writeText("the old file") }) { words() })
        store.replaceWords("en", LearnedWords().apply { add("hello", WordSource.TYPED, 1L) })
        assertEquals(PersonalStore.Deleted.MADE, store.deleteLanguage("ru"))
        assertEquals(0, store.loadWords("ru")!!.size)
        assertEquals(1, store.loadWords("en")!!.size)
        assertEquals("not moved in again", true, store.isMoved("ru", PersonalStore.WORDS))
        assertFalse(bytesOnDisk().holdsAny("мама"))

        asideDir.mkdirs()
        File(asideDir, "1").writeText("old")
        assertTrue(store.deleteAll())
        assertTrue(PersonalStore.FILE_SUFFIXES.none { File(dbFile.path + it).exists() })
        assertFalse(asideDir.exists())
        assertEquals(0, store.loadWords("en")!!.size)
    }

    @Test
    fun `a store of 5,000 words and 20,000 counts loads fast`() {
        val words = LearnedWords()
        val model = PersonalModel("ru")
        fill(words, model)
        assertEquals(5_000, words.size)
        val counts = model.entries().count { it.tag != PersonalModel.BOLDNESS && it.tag != PersonalModel.TOUCH }
        assertTrue("$counts counts", counts >= 20_000)
        store().apply { replaceWords("ru", words); replaceModel("ru", model); close() }
        store().apply { loadWords("en"); close() } // SQLite itself is loaded once per process

        val times = (1..3).map {
            val s = store()
            val start = System.nanoTime()
            val loadedWords = s.loadWords("ru")!!
            val loadedModel = s.loadModel("ru")!!
            val ms = (System.nanoTime() - start) / 1_000_000
            s.close()
            assertEquals(5_000, loadedWords.size)
            assertEquals(model.lines().size, loadedModel.lines().size)
            ms
        }
        println("PersonalStore load of 5,000 words and $counts counts: ${times.joinToString()} ms (open, read, rebuild)")
        assertTrue("${times.min()} ms", times.min() < 5_000)
    }

    @Test
    fun `a model at its caps is flushed and a word deleted, each within 30 s, the times printed`() {
        val entries = ArrayList<PersonalModel.Entry>()
        fun add(tag: Char, key: String) { entries += PersonalModel.Entry(tag, key, doubleArrayOf(2.0)) }
        repeat(20_000) { add(PersonalModel.WORD, name(it)) }
        repeat(30_000) { add(PersonalModel.PAIR, "${name(it)}\t${name(it + 1)}") }
        repeat(5_000) { add(PersonalModel.FIX, "ъ${name(it)}\t${name(it)}") }
        repeat(5_000) { add(PersonalModel.KEPT, name(it)) }
        repeat(2_000) { add(PersonalModel.PHRASE, "${name(it)} ${name(it + 7)}") }
        val model = PersonalModel.fromEntries("ru", entries.asSequence())
        val counts = model.entries().count { it.tag != PersonalModel.BOLDNESS }
        val words = LearnedWords()
        repeat(5_000) { words.add(name(it), WordSource.TYPED, it.toLong()) }
        val store = store()

        fun timed(block: () -> Boolean): Long {
            val start = System.nanoTime()
            assertTrue(block())
            return (System.nanoTime() - start) / 1_000_000
        }
        val first = timed { store.replaceModel("ru", model) }
        store.replaceWords("ru", words)
        model.learnWord(name(1), name(2))
        val flush = (1..3).map { timed { store.replaceModel("ru", model) } }
        val word = name(5)
        words.forget(word, 9L)
        model.forgetWord(word)
        val delete = timed { store.deleteWord("ru", word, words, model) == PersonalStore.Deleted.MADE }
        println("PersonalStore at the caps, $counts counts: first write $first ms, flush of one change ${flush.joinToString()} ms, deleteWord $delete ms")
        assertTrue("$counts counts", counts >= 55_000)
        // A generous bound for a desktop: the real measure is on a phone (PR 2 writes only changed keys).
        for (ms in listOf(first, delete) + flush) assertTrue("$ms ms", ms < CAPS_BOUND_MS)
        assertEquals(model.lines(), store.loadModel("ru")!!.lines())
    }

    /** A word of letters only, different for each [i]. */
    private fun name(i: Int): String {
        val letters = "абвгдежзиклмнопрстуфхцчшщэюя"
        val out = StringBuilder()
        var n = i
        do {
            out.append(letters[n % letters.length])
            n /= letters.length
        } while (n > 0)
        return "сл$out"
    }

    /** Learned words up to 5,000, and 20,001 counts: 10,001 words and the pairs between them, with touches. */
    private fun fill(words: LearnedWords, model: PersonalModel) {
        repeat(5_000 - words.size) { words.add("слово$it", WordSource.TYPED, it.toLong(), count = it % 7 + 1) }
        var previous: String? = null
        repeat(10_001) {
            val w = "слово$it"
            model.learnWord(previous, w)
            previous = w
        }
        "абвгдеёжзийклмнопрстуфхцчшщъыьэюя".forEach { model.learnTouch(it, Touch(0.1f, 0.1f)) }
    }

    private class Cell(val table: String, val column: String, val text: String)

    /** Every value of every table but the language, as text, with its table and column. */
    private fun rows(): List<Cell> =
        SQLiteDatabase.openDatabase(dbFile.path, null, RAW).use { db ->
            StoreRows.TABLES.flatMap { table ->
                db.rawQuery("SELECT * FROM $table", null).use { c ->
                    val out = ArrayList<Cell>()
                    while (c.moveToNext()) {
                        for (i in 0 until c.columnCount) {
                            if (c.getColumnName(i) != "lang" && c.getType(i) != Cursor.FIELD_TYPE_NULL) {
                                out += Cell(table, c.getColumnName(i), c.getString(i))
                            }
                        }
                    }
                    out
                }
            }
        }

    /** Whether [text] holds [word] as a whole word, in any case, "ё" as "е": split and folded here. */
    private fun holdsForm(text: String, word: String): Boolean {
        fun fold(s: String) = s.lowercase().replace('ё', 'е')
        return text.split(Regex("[^\\p{L}]+")).any { it.isNotEmpty() && fold(it) == fold(word) }
    }

    private fun bytesOnDisk(file: File = dbFile): ByteArray =
        PersonalStore.FILE_SUFFIXES.map { File(file.path + it) }.filter { it.exists() }
            .fold(ByteArray(0)) { all, f -> all + f.readBytes() }

    private fun ByteArray.holds(text: String): Boolean =
        listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE).any { indexOf(text.toByteArray(it)) >= 0 }

    /** Whether any spelling of [word] is on disk: as written, "ё" as "е", capitalised, upper case. */
    private fun ByteArray.holdsAny(word: String): Boolean {
        val plain = word.replace('ё', 'е')
        return listOf(word, plain).flatMap { listOf(it, it.replaceFirstChar(Char::uppercaseChar), it.uppercase()) }.any { holds(it) }
    }

    private fun ByteArray.indexOf(part: ByteArray): Int {
        outer@ for (i in 0..size - part.size) {
            for (j in part.indices) if (this[i + j] != part[j]) continue@outer
            return i
        }
        return -1
    }

    /** The one set of files set aside. */
    private fun asideSet(): File {
        val sets = asideDir.listFiles().orEmpty().toList()
        assertNotNull(sets.joinToString(), sets.singleOrNull())
        return sets.single()
    }

    private companion object {
        const val PAGE = 4096
        const val CAPS_BOUND_MS = 30_000L
        const val RAW = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
    }
}
