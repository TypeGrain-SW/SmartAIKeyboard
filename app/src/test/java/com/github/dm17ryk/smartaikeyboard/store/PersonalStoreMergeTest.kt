package com.github.dm17ryk.smartaikeyboard.store

import android.database.sqlite.SQLiteDatabase
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * A text file written after its language moved into the store (a build without the store, #736) is
 * merged once, by its SHA-256: a kill at any step leaves it either not merged at all, or merged with
 * its hash, so the next run only deletes it and nothing is added twice. A word that file deleted is
 * deleted from the store as the user deletes one, through the pending list.
 */
@RunWith(RobolectricTestRunner::class)
class PersonalStoreMergeTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dbFile by lazy { File(tmp.root, "databases/${PersonalStore.NAME}") }
    private val asideDir by lazy { File(tmp.root, "no_backup/${PersonalStore.ASIDE_DIR}") }
    private val pendingFile by lazy { File(tmp.root, "no_backup/${PersonalStore.PENDING_NAME}") }
    private val opened = ArrayList<PersonalStore>()

    private fun textFile(lang: String, what: String) =
        File(tmp.root, "${if (what == PersonalStore.WORDS) "userdict" else "personal"}/$lang.txt")

    private fun store(file: File = dbFile, now: Long = 1_000L): PersonalStore =
        PersonalStore(file, asideDir, { now }, ::textFile, pendingFile).also { opened += it }

    @After
    fun closeAll() = opened.forEach(PersonalStore::close)

    private fun write(what: String, text: String): File =
        textFile("ru", what).apply { parentFile!!.mkdirs(); writeText(text) }

    private fun firstWords() = LearnedWords().apply {
        add("ёлка", WordSource.TYPED, 10L, count = 3)
        add("пёс", WordSource.TYPED, 20L)
        add("кот", WordSource.TYPED, 30L)
        remove("кот", RemovedReason.DELETED, 40L)
    }

    private fun firstModel() = PersonalModel("ru").apply {
        learnWord(null, "ёлка")
        learnWord("мой", "пёс")
        learnFix("пос", "пёс")
    }

    /** What a build without the store learned, from empty: "ёлка" again, "кот" again, and deleted "пёс". */
    private fun laterWords() = LearnedWords().apply {
        add("ёлка", WordSource.TYPED, 100L, count = 2)
        add("кот", WordSource.TYPED, 110L)
        add("новое", WordSource.TYPED, 120L)
        add("пёс", WordSource.TYPED, 125L)
        forget("пёс", 130L)
    }

    private fun laterModel() = PersonalModel("ru").apply {
        learnWord(null, "ёлка")
        learnWord(null, "кот")
        learnWord(null, "новое")
    }

    /** The store after the first move of both files. */
    private fun moved(): PersonalStore = store().also {
        assertTrue(it.moveModelIn("ru", write(PersonalStore.MODEL, "first model")) { firstModel() })
        assertTrue(it.moveWordsIn("ru", write(PersonalStore.WORDS, "first words")) { firstWords() })
    }

    private fun PersonalModel.count(tag: Char, key: String): Double? = entries().firstOrNull { it.tag == tag && it.key == key }?.value

    /** The store after the later files of a build without it were taken in, as in the merge after a move. */
    private fun assertMergedLater(store: PersonalStore) {
        val words = store.loadWords("ru")!!
        assertEquals(listOf("ёлка", "новое"), words.entries().map { it.word })
        assertEquals("the counts add", 5, words.get("ёлка")!!.count)
        assertTrue("the store's deletion holds", words.isRemoved("кот"))
        assertTrue("the file's deletion holds", words.isRemoved("пёс"))
        val model = store.loadModel("ru")!!
        assertEquals(2.0, model.count(PersonalModel.WORD, "ёлка")!!, 0.0)
        assertEquals("a word on the store's Removed list is not learned back", null, model.count(PersonalModel.WORD, "кот"))
        assertEquals(1.0, model.count(PersonalModel.WORD, "новое")!!, 0.0)
        assertEquals(null, model.count(PersonalModel.PAIR, "мой\tпёс"))
    }

    @Test
    fun `a file never replaces what the store learned without a move - both are merged (#736)`() {
        // A new install, or a new language, learns in the store: nothing is ever marked moved. Then a build
        // without the store writes its files, and the user comes back.
        val store = store()
        assertTrue(store.save("ru", firstWords(), firstModel()))
        assertTrue(store.moveModelIn("ru", write(PersonalStore.MODEL, "later model")) { laterModel() })
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        assertTrue(store.moveWordsIn("ru", write(PersonalStore.WORDS, "later words")) { laterWords() })
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        assertMergedLater(store)
    }

    @Test
    fun `a file after an import into a fresh install is merged, never put in place of the import (#736)`() {
        val store = store()
        assertTrue(store.replaceAll(mapOf("ru" to firstWords()), mapOf("ru" to firstModel()), emptyMap()))
        assertTrue(store.moveModelIn("ru", write(PersonalStore.MODEL, "later model")) { laterModel() })
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        assertTrue(store.moveWordsIn("ru", write(PersonalStore.WORDS, "later words")) { laterWords() })
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        assertMergedLater(store)
    }

    @Test
    fun `only the model moved, then the words learned in the store - the words file is merged (#736)`() {
        val store = store()
        assertTrue(store.moveModelIn("ru", write(PersonalStore.MODEL, "first model")) { firstModel() })
        assertEquals(PersonalStore.Took.MOVED, store.lastTook)
        assertTrue(store.save("ru", LearnedWords().apply { add("новое", WordSource.TYPED, 200L) }, PersonalModel("ru")))
        assertTrue(store.moveWordsIn("ru", write(PersonalStore.WORDS, "first words")) { firstWords() })
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        val words = store.loadWords("ru")!!
        assertTrue("what the store learned stays", "новое" in words)
        assertTrue("ёлка" in words && "пёс" in words)
        assertTrue(words.isRemoved("кот"))
    }

    @Test
    fun `a first move that failed is merged at its next try, keeping what the run learned meanwhile (#736)`() {
        val store = store()
        // Killed inside the first moves: nothing of them is stored, both files stay.
        store.failAt = PersonalStore.Step.ROWS
        assertThrows(PersonalStore.InjectedFailure::class.java) {
            store.moveModelIn("ru", write(PersonalStore.MODEL, "first model")) { firstModel() }
        }
        assertThrows(PersonalStore.InjectedFailure::class.java) {
            store.moveWordsIn("ru", write(PersonalStore.WORDS, "first words")) { firstWords() }
        }
        store.failAt = null
        // The run types on without the files, and saves what it learned into the store.
        val runWords = LearnedWords().apply { add("новое", WordSource.TYPED, 200L, count = 4) }
        val runModel = PersonalModel("ru").apply { learnWord(null, "новое"); learnWord(null, "ёлка") }
        assertTrue(store.save("ru", runWords, runModel))

        assertTrue(store.moveModelIn("ru", textFile("ru", PersonalStore.MODEL)) { firstModel() })
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        assertTrue(store.moveWordsIn("ru", textFile("ru", PersonalStore.WORDS)) { firstWords() })
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        val words = store.loadWords("ru")!!
        assertEquals(4, words.get("новое")!!.count)
        assertEquals(3, words.get("ёлка")!!.count)
        assertTrue(words.isRemoved("кот"))
        val model = store.loadModel("ru")!!
        assertEquals("the run's count and the file's added", 2.0, model.count(PersonalModel.WORD, "ёлка")!!, 0.0)
        assertEquals(1.0, model.count(PersonalModel.WORD, "новое")!!, 0.0)
        assertEquals(1.0, model.count(PersonalModel.PAIR, "мой\tпёс")!!, 0.0)
    }

    @Test
    fun `a later file is merged once, and a deletion wins from either side`() {
        val store = moved()
        assertTrue(store.moveModelIn("ru", write(PersonalStore.MODEL, "later model")) { laterModel() })
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        assertTrue(store.moveWordsIn("ru", write(PersonalStore.WORDS, "later words")) { laterWords() })
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        assertFalse(textFile("ru", PersonalStore.WORDS).exists())
        assertFalse(textFile("ru", PersonalStore.MODEL).exists())

        val words = store.loadWords("ru")!!
        assertEquals(listOf("ёлка", "новое"), words.entries().map { it.word })
        assertEquals(5, words.get("ёлка")!!.count)
        assertTrue(words.isRemoved("кот"))
        assertTrue(words.isRemoved("пёс"))
        val model = store.loadModel("ru")!!
        assertEquals(2.0, model.count(PersonalModel.WORD, "ёлка")!!, 0.0)
        assertEquals(null, model.count(PersonalModel.WORD, "кот"))
        assertEquals("the store forgot the word the file deleted", null, model.count(PersonalModel.PAIR, "мой\tпёс"))
        assertEquals(null, model.count(PersonalModel.FIX, "пос\tпёс"))
        assertEquals(1.0, model.count(PersonalModel.WORD, "новое")!!, 0.0)
        assertFalse("nothing left pending", pendingFile.exists())

        // The same files again (a kill before their delete): only deleted, nothing added twice.
        assertTrue(store.moveModelIn("ru", write(PersonalStore.MODEL, "later model")) { error("not read") })
        assertEquals(PersonalStore.Took.LEFT_OVER, store.lastTook)
        assertTrue(store.moveWordsIn("ru", write(PersonalStore.WORDS, "later words")) { error("not read") })
        assertEquals(PersonalStore.Took.LEFT_OVER, store.lastTook)
        assertEquals(5, store.loadWords("ru")!!.get("ёлка")!!.count)
        assertEquals(2.0, store.loadModel("ru")!!.count(PersonalModel.WORD, "ёлка")!!, 0.0)
    }

    @Test
    fun `a word added by hand in the later file comes back off the store's Removed list`() {
        val store = moved()
        val later = LearnedWords().apply { add("кот", WordSource.HAND, 200L) }
        assertTrue(store.moveWordsIn("ru", write(PersonalStore.WORDS, "by hand")) { later })
        val words = store.loadWords("ru")!!
        assertTrue("кот" in words)
        assertFalse(words.isRemoved("кот"))
        assertEquals(WordSource.HAND, words.get("кот")!!.source)
    }

    /** The database and its log as a kill leaves them: no close, no checkpoint. */
    private fun crashCopy(): File {
        val crashed = File(tmp.root, "crashed/${PersonalStore.NAME}").apply { parentFile!!.deleteRecursively(); parentFile!!.mkdirs() }
        for (suffix in listOf("", "-wal")) File(dbFile.path + suffix).takeIf { it.exists() }?.copyTo(File(crashed.path + suffix))
        return crashed
    }

    @Test
    fun `a merge killed at any step is made once in all`() {
        for (step in PersonalStore.Step.entries) {
            for (what in listOf(PersonalStore.WORDS, PersonalStore.MODEL)) {
                tmp.root.listFiles()!!.forEach { it.deleteRecursively() }
                val store = moved()
                val text = write(what, "later $what")
                store.failAt = step
                assertThrows(PersonalStore.InjectedFailure::class.java) {
                    if (what == PersonalStore.WORDS) store.moveWordsIn("ru", text) { laterWords() } else store.moveModelIn("ru", text) { laterModel() }
                }
                val crashed = crashCopy()
                store.close()
                val label = "$step $what"
                assertTrue(label, text.exists())

                // The next run takes the same file in: merged now, or only deleted when it was merged before the kill.
                val next = store(crashed)
                assertTrue(label, if (what == PersonalStore.WORDS) next.moveWordsIn("ru", text) { laterWords() } else next.moveModelIn("ru", text) { laterModel() })
                val expected = if (step >= PersonalStore.Step.AFTER_COMMIT) PersonalStore.Took.LEFT_OVER else PersonalStore.Took.MERGED
                assertEquals(label, expected, next.lastTook)
                assertFalse(label, text.exists())
                if (what == PersonalStore.WORDS) {
                    val words = next.loadWords("ru")!!
                    assertEquals(label, 5, words.get("ёлка")!!.count)
                    assertTrue(label, words.isRemoved("пёс"))
                } else {
                    assertEquals(label, 2.0, next.loadModel("ru")!!.count(PersonalModel.WORD, "ёлка")!!, 0.0)
                }
                next.close()
            }
        }
    }

    /** Takes the later file of [what] in: [PersonalStore.moveWordsIn] or [PersonalStore.moveModelIn]. */
    private fun PersonalStore.takeLater(what: String): Boolean = if (what == PersonalStore.WORDS) {
        moveWordsIn("ru", textFile("ru", what)) { laterWords() }
    } else {
        moveModelIn("ru", textFile("ru", what)) { laterModel() }
    }

    private fun madeIds(file: File): Int = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        db.rawQuery("SELECT count(*) FROM made_deletion", null).use { it.moveToFirst(); it.getInt(0) }
    }

    /**
     * The riskiest path of the stage: the user deleted "ёлка" while both later files were still to be
     * taken in, so its line is pending (kept by its note, or by a note that cannot be written), and the
     * words file deletes "пёс" through a line of its own. A kill at each step of either file, in either
     * order, then a restart that takes both in again: "ёлка" never comes back from a file, "пёс" is
     * deleted, nothing is added twice, and every line and every id made ends.
     *
     * What it does not prove: that the deletions are made on what is read from a text file
     * (PersonalStore's textMadeOn). A word deleted is kept out of a merge twice, by that and by the
     * store's Removed list, which wins in [TextMerge] whatever the dates: with textMadeOn taken out this
     * test still passes (checked by hand, #736). That path is proved for a merge by the test after this one,
     * and for the first move, which has no Removed list to fall back on, by PersonalStoreSaveTest's kill
     * test of a deletion while text files are left.
     */
    @Test
    fun `a merge killed at any step with a deletion pending keeps the deletion, in either order`() {
        val notesNew = File(pendingFile.parentFile, PersonalStore.TEXT_NOTES_NAME + ".new")
        val orders = listOf(listOf(PersonalStore.WORDS, PersonalStore.MODEL), listOf(PersonalStore.MODEL, PersonalStore.WORDS))
        for (step in PersonalStore.Step.entries) for (order in orders) for (killed in order) for (notesBlocked in listOf(false, true)) {
            tmp.root.listFiles()!!.forEach { it.deleteRecursively() }
            val label = "$step $order $killed notesBlocked=$notesBlocked"
            val store = moved()
            for (what in order) write(what, "later $what")
            // A note that cannot be written: the line stays pending, the only record for the text files.
            if (notesBlocked) notesNew.apply { mkdirs() }.resolve("x").writeText("")
            val words = store.loadWords("ru")!!.apply { forget("ёлка", 150L) }
            val model = store.loadModel("ru")!!.apply { forgetWord("ёлка") }
            assertEquals(label, PersonalStore.Deleted.MADE, store.deleteWord("ru", "ёлка", words, model))
            assertEquals(label, notesBlocked, pendingFile.exists())

            for (what in order) {
                if (what == killed) {
                    store.failAt = step
                    assertThrows(label, PersonalStore.InjectedFailure::class.java) { store.takeLater(what) }
                    break
                }
                assertTrue(label, store.takeLater(what))
            }
            val crashed = crashCopy()
            store.close()

            val next = store(crashed)
            for (what in order) assertTrue(label, next.takeLater(what))
            for (what in order) assertFalse(label, textFile("ru", what).exists())
            val loaded = next.load("ru")!! // the lines end once no text file is left
            assertEquals(label, listOf("новое"), loaded.words.entries().map { it.word })
            assertTrue(label, loaded.words.isRemoved("ёлка"))
            assertTrue(label, loaded.words.isRemoved("пёс"))
            assertEquals(label, null, loaded.model.count(PersonalModel.WORD, "ёлка"))
            assertEquals(label, null, loaded.model.count(PersonalModel.PAIR, "мой\tпёс"))
            assertEquals(label, 1.0, loaded.model.count(PersonalModel.WORD, "новое")!!, 0.0)
            assertFalse(label, pendingFile.exists())
            next.close()
            assertEquals(label, 0, madeIds(crashed))
            notesNew.deleteRecursively()
        }
    }

    @Test
    fun `a word the later file deleted stays pending when the merge fails, and is deleted at the next load`() {
        val store = moved()
        store.failAt = PersonalStore.Step.ROWS
        assertThrows(PersonalStore.InjectedFailure::class.java) {
            store.moveWordsIn("ru", write(PersonalStore.WORDS, "later words")) { laterWords() }
        }
        store.failAt = null
        assertTrue(pendingFile.exists())

        val loaded = store.load("ru")!!
        assertFalse("пёс" in loaded.words)
        assertEquals(null, loaded.model.count(PersonalModel.PAIR, "мой\tпёс"))
        assertFalse(store.loadWords("ru")!!.let { "пёс" in it })
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a database of version 2 gets the table of files taken in and keeps its data`() {
        store().apply {
            assertTrue(replaceWords("ru", firstWords()))
            close()
        }
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.withoutAsked()
            it.execSQL("DROP TABLE moved_file") // as #741 made it
            it.version = 2
        }

        val store = store()
        assertEquals(firstWords().toText(), store.loadWords("ru")!!.toText())
        assertTrue(store.moveModelIn("ru", write(PersonalStore.MODEL, "first model")) { firstModel() })
        // The store already has a Removed list ("кот"): the file is merged under it, never moved over it.
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        store.close()
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use {
            assertEquals(StoreRows.SCHEMA_VERSION, it.version)
            it.rawQuery("SELECT length, sha256 FROM moved_file WHERE lang = 'ru'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("first model".length.toLong(), c.getLong(0))
                assertEquals(64, c.getString(1).length)
            }
        }
    }

    @Test
    fun `a word added by hand after an older file's deletion stays, also when the merge is killed at any step (#750)`() {
        for (step in listOf(null) + PersonalStore.Step.entries) {
            tmp.root.listFiles()!!.forEach { it.deleteRecursively() }
            val label = "$step"
            // The first move kept failing, so the store never heard that the file deleted "пёс" (at 130).
            val text = write(PersonalStore.WORDS, "later words")
            var store = store()
            val byHand = LearnedWords().apply { add("пёс", WordSource.HAND, 200L) }
            assertTrue(label, store.save("ru", byHand, PersonalModel("ru").apply { learnWord(null, "пёс") }))
            if (step != null) {
                store.failAt = step
                assertThrows(label, PersonalStore.InjectedFailure::class.java) { store.takeLater(PersonalStore.WORDS) }
                val crashed = crashCopy()
                store.close()
                store = store(crashed)
                store.load("ru") // makes any deletion the killed merge left pending
            }
            assertTrue(label, store.takeLater(PersonalStore.WORDS))
            assertFalse(label, text.exists())
            val loaded = store.load("ru")!!
            assertEquals(label, WordSource.HAND, loaded.words.get("пёс")?.source)
            assertEquals(label, 1.0, loaded.model.count(PersonalModel.WORD, "пёс") ?: 0.0, 0.0)
            assertTrue(label, "новое" in loaded.words)
            assertFalse(label, pendingFile.exists())
            store.close()
        }
    }

    /**
     * Only the deletions made on what is read from a text file (PersonalStore's textMadeOn) keep the word
     * out here: once it is taken off the Removed list too, nothing in the store names it any more.
     */
    @Test
    fun `a word deleted and taken off the Removed list while files wait is not brought back by their merge (#750)`() {
        for (order in listOf(listOf(PersonalStore.WORDS, PersonalStore.MODEL), listOf(PersonalStore.MODEL, PersonalStore.WORDS))) {
            tmp.root.listFiles()!!.forEach { it.deleteRecursively() }
            val label = "$order"
            val store = moved()
            for (what in order) write(what, "later $what")
            val words = store.loadWords("ru")!!.apply { forget("ёлка", 150L) }
            val model = store.loadModel("ru")!!.apply { forgetWord("ёлка") }
            assertEquals(label, PersonalStore.Deleted.MADE, store.deleteWord("ru", "ёлка", words, model))
            assertEquals(label, PersonalStore.Deleted.MADE, store.dropRemoved("ru", "ёлка"))

            for (what in order) {
                assertTrue(label, store.takeLater(what))
                assertEquals(label, PersonalStore.Took.MERGED, store.lastTook)
            }
            val loaded = store.load("ru")!!
            assertEquals(label, listOf("новое"), loaded.words.entries().map { it.word })
            assertFalse(label, loaded.words.isRemoved("ёлка"))
            assertEquals(label, null, loaded.model.count(PersonalModel.WORD, "ёлка"))
            assertFalse(label, pendingFile.exists())
            store.close()
        }
    }

    /** The learned words' table as the versions before 4 made it, with the rows it has. */
    private fun SQLiteDatabase.withoutAsked() {
        val old = "lang, word, seq, source, count, added, last_used, kept, changed_at"
        execSQL("ALTER TABLE learned_word RENAME TO now_learned")
        execSQL(
            "CREATE TABLE learned_word(lang TEXT NOT NULL, word TEXT NOT NULL, seq INTEGER NOT NULL, source TEXT NOT NULL, count INTEGER NOT NULL, " +
                "added INTEGER NOT NULL, last_used INTEGER NOT NULL, kept INTEGER NOT NULL, changed_at INTEGER NOT NULL, PRIMARY KEY(lang, word)) WITHOUT ROWID",
        )
        execSQL("INSERT INTO learned_word($old) SELECT $old FROM now_learned")
        execSQL("DROP TABLE now_learned")
    }

    @Test
    fun `a full database of version 3 keeps every row, without a time the user asked for the words (#750)`() {
        val many = LearnedWords().apply {
            for (i in 0 until 6_134) add("слово$i", if (i % 3 == 0) WordSource.HAND else WordSource.TYPED, 10L + i, count = 1 + i % 7)
            remove("слово5", RemovedReason.DELETED, 9_000L)
        }
        store().apply {
            assertTrue(save("ru", many, firstModel()))
            close()
        }
        fun rows(db: SQLiteDatabase, asked: String) =
            db.rawQuery("SELECT word, seq, source, count, added, last_used, kept, changed_at$asked FROM learned_word ORDER BY seq", null).use { c ->
                buildList { while (c.moveToNext()) add((0 until c.columnCount).joinToString("|") { c.getString(it) }) }
            }
        val before = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.withoutAsked()
            it.version = 3
            rows(it, "")
        }
        assertEquals(6_133, before.size)

        val store = store(now = 5_000L)
        val loaded = store.load("ru")!!
        assertEquals(many.entries().map { it.copy(asked = 0L) }, loaded.words.entries())
        assertTrue(loaded.words.isRemoved("слово5"))
        // What the user asks for from now on is kept, across a restart.
        assertTrue(loaded.words.ask("слово0", 7_000L))
        assertTrue(store.save("ru", loaded.words, loaded.model))
        assertEquals("one row written", 1, store.lastSavedRows)
        store.close()
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            assertEquals(StoreRows.SCHEMA_VERSION, db.version)
            assertEquals("no other row touched", before.drop(1).map { "$it|0" }, rows(db, ", asked").drop(1))
        }
        assertEquals(7_000L, store().loadWords("ru")!!.get("слово0")!!.asked)
    }
}
