package com.github.dm17ryk.smartaikeyboard.store

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteFullException
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.After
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
import org.robolectric.shadows.ShadowLog
import java.io.File

/**
 * The personal store's saves of what changed and its pending deletions (#727): a save writes only the
 * rows that changed, reads each value when it writes, so a deletion wins over a change taken before
 * it; a deletion the store cannot make waits in a list outside the database, is made before any save
 * and at the next start, and a word added again after it keeps its new row only.
 */
@RunWith(RobolectricTestRunner::class)
class PersonalStoreSaveTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dbFile by lazy { File(tmp.root, "databases/${PersonalStore.NAME}") }
    private val asideDir by lazy { File(tmp.root, "no_backup/${PersonalStore.ASIDE_DIR}") }
    private val pendingFile by lazy { File(tmp.root, "no_backup/${PersonalStore.PENDING_NAME}") }
    private val opened = ArrayList<PersonalStore>()

    private fun store(pending: File? = pendingFile): PersonalStore =
        PersonalStore(dbFile, asideDir, { 1_000L }, pendingFile = pending).also { opened += it }

    @After
    fun closeAll() = opened.forEach(PersonalStore::close)

    private fun words(): LearnedWords = LearnedWords().apply {
        add("кот", WordSource.TYPED, 10L, count = 3)
        add("мама", WordSource.HAND, 20L)
        add("ёлка", WordSource.PICKED, 30L)
        remove("ёлка", RemovedReason.CLEANUP, 40L)
    }

    private fun model(): PersonalModel = PersonalModel("ru").apply {
        learnWord(null, "кот")
        learnWord("мама", "кот")
        learnFix("кто", "кот")
        learnPhrase("мой кот")
        learnTouch('к', Touch(0.1f, 0.2f))
        learnMissedCorrection()
    }

    /** A store holding [words] and [model] as saved, with nothing left to save. */
    private fun saved(words: LearnedWords, model: PersonalModel): PersonalStore = store().also {
        assertTrue(it.replaceWords("ru", words))
        assertTrue(it.replaceModel("ru", model))
        assertFalse(words.hasChanges)
        assertFalse(model.hasChanges)
    }

    private fun PersonalModel.lines(): List<String> =
        StringBuilder().also(::save).lines().filter { it.isNotEmpty() && !it.startsWith("personal-model") }.sorted()

    // ------------------------------------------------------------ saving what changed

    @Test
    fun `a save writes only the rows that changed, and they read back as memory has them`() {
        val words = words()
        val model = model()
        val store = saved(words, model)

        model.learnWord("кот", "мама") // boldness, a word, a new pair
        model.learnTouch('о', Touch(-0.1f, 0.0f))
        words.bump("кот", 50L)
        words.add("дом", WordSource.TYPED, 60L)
        words.remove("мама", RemovedReason.DELETED, 70L)
        assertTrue(store.save("ru", words, model))
        // model: boldness, мама, кот/мама, о; words: кот, дом, мама gone; removed: мама
        assertEquals(8, store.lastSavedRows)

        val back = store.load("ru")!!
        assertEquals(model.lines(), back.model.lines())
        assertEquals(words.toText(), back.words.toText())
    }

    @Test
    fun `word notes that outgrew the lists are saved as the lists whole`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        repeat(3 * LearnedWords.MAX_REMOVED) {
            words.add("w$it", WordSource.TYPED, 1L)
            words.remove("w$it", RemovedReason.DELETED, 2L)
        }
        words.add("дом", WordSource.HAND, 3L) // after the notes turned whole
        assertTrue(store.save("ru", words, model))
        assertEquals(words.toText(), store.loadWords("ru")!!.toText())
    }

    @Test
    fun `nothing changed, nothing is written`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        val log = File(dbFile.path + "-wal").length()
        assertTrue(store.save("ru", words, model))
        assertEquals(0, store.lastSavedRows)
        assertEquals(log, File(dbFile.path + "-wal").length())
    }

    @Test
    fun `a table pruned at its cap is written whole and the rest by key`() {
        val words = LearnedWords()
        val model = PersonalModel("ru")
        val store = saved(words, model)
        repeat(20_001) { model.learnWord(null, name(it)) } // one past the cap: the words are pruned (#733)
        model.learnTouch('а', Touch(0f, 0f))
        val changes = model.takeChanges()
        assertEquals(setOf(PersonalModel.WORD), changes.tables)
        model.giveBack(changes)
        assertTrue(store.save("ru", words, model))
        assertEquals(model.lines(), store.loadModel("ru")!!.lines())
    }

    @Test
    fun `words dropped off the Removed list at its cap are deleted by key`() {
        val words = LearnedWords()
        repeat(LearnedWords.MAX_REMOVED) {
            words.add(name(it), WordSource.TYPED, it.toLong())
            words.remove(name(it), RemovedReason.DELETED, it.toLong())
        }
        val model = PersonalModel("ru")
        val store = saved(words, model)
        words.add("кот", WordSource.TYPED, 9_000L)
        words.remove("кот", RemovedReason.DELETED, 9_001L) // the oldest removal drops off
        assertTrue(store.save("ru", words, model))
        // кот joins the Removed list and the oldest removal is deleted; кот was never stored as learned
        assertEquals(2, store.lastSavedRows)
        assertEquals(words.toText(), store.loadWords("ru")!!.toText())
    }

    @Test
    fun `a word added again goes after the others, as memory has it`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        words.remove("кот", RemovedReason.DELETED, 50L)
        words.add("кот", WordSource.HAND, 60L) // back, now the newest
        words.bump("мама", 70L)
        assertTrue(store.save("ru", words, model))
        assertEquals(words.toText(), store.loadWords("ru")!!.toText())
    }

    @Test
    fun `a deletion wins over a change taken before it`() {
        val words = words()
        val model = model()
        store().apply {
            replaceWords("ru", words)
            replaceModel("ru", model)
            close()
        }
        model.learnWord("мама", "кот")
        words.bump("кот", 50L)
        val modelChanges = model.takeChanges()
        val wordChanges = words.takeChanges()
        // The user deletes the word after the flush took the changes, before it wrote them.
        words.forget("кот", 60L)
        model.forgetWord("кот")
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            StoreRows.writeModelChanges(db, "ru", model, modelChanges, 70L)
            StoreRows.writeWordChanges(db, "ru", words, wordChanges, 70L)
            assertEquals(0, count(db, "SELECT COUNT(*) FROM personal_count WHERE lang = 'ru' AND key IN ('кот', 'мама\tкот')"))
            assertEquals(0, count(db, "SELECT COUNT(*) FROM learned_word WHERE lang = 'ru' AND word = 'кот'"))
            // Its place in the Removed list is a change of its own, written by the next save.
            StoreRows.writeWordChanges(db, "ru", words, words.takeChanges(), 71L)
            assertEquals(1, count(db, "SELECT COUNT(*) FROM removed_word WHERE lang = 'ru' AND word = 'кот'"))
        }
    }

    @Test
    fun `a save that failed is given back and a deletion since still wins`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        model.learnWord(null, "дом")
        words.add("дом", WordSource.TYPED, 50L)
        store.failingSaves = 1
        assertFalse(store.save("ru", words, model))
        assertTrue(model.hasChanges)
        assertTrue(words.hasChanges)
        words.forget("дом", 60L)
        model.forgetWord("дом")
        assertTrue(store.save("ru", words, model))
        val back = store.load("ru")!!
        assertFalse("дом" in back.words)
        assertTrue(back.words.isRemoved("дом"))
        assertEquals(0.0, back.model.wordCount("дом"), 0.0)
        assertEquals(model.lines(), back.model.lines())
    }

    @Test
    fun `a flush holds the model's lock only to copy the values out`() {
        val model = PersonalModel("ru")
        repeat(19_000) { model.learnWord(if (it > 0) name(it - 1) else null, name(it)) }
        model.takeChanges()
        for (n in listOf(1, 20, 200)) {
            repeat(n) { model.learnWord(null, name(it)) }
            val changes = model.takeChanges()
            model.rowsOf(changes)
            // The time the lock was held, as the model measures it: not the copy of whole tables, made outside it.
            val ms = model.lastLockNanos / 1e6
            println("PersonalModel.rowsOf of $n changed keys: lock held ${"%.3f".format(ms)} ms")
            assertTrue("$ms ms", ms < LOCK_BOUND_MS)
        }
    }

    // ------------------------------------------------------------ pending deletions

    @Test
    fun `a deletion the store cannot make waits in the list and is made before the next save`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        store.failingDeletions = 1
        assertEquals("kept to be made", PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model))
        assertTrue(pendingFile.readText().contains("кот"))
        assertTrue("still stored", "кот" in store.loadWords("ru")!!)

        assertTrue(store.save("ru", words, model))
        assertFalse(pendingFile.exists())
        val back = store.loadWords("ru")!!
        assertFalse("кот" in back)
        assertTrue(back.isRemoved("кот"))
    }

    @Test
    fun `a word deleted while the store fails and added again keeps its new row only`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        store.failingDeletions = 1
        assertEquals(PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model))
        words.add("кот", WordSource.HAND, 60L) // the user adds it by hand
        assertTrue(store.save("ru", words, model)) // the store works again
        assertFalse(pendingFile.exists())
        val back = store.loadWords("ru")!!
        assertEquals(1, back.get("кот")!!.count)
        assertEquals(60L, back.get("кот")!!.added)
        assertFalse(back.isRemoved("кот"))
        assertEquals(0.0, store.loadModel("ru")!!.wordCount("кот"), 0.0)

        // The same after a restart: nothing is left to replay over the new row.
        store.close()
        val again = store().load("ru")!!
        assertEquals(60L, again.words.get("кот")!!.added)
    }

    @Test
    fun `a word added again over a pending deletion survives a whole write of the words and a restart`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        store.failingDeletions = 1
        assertEquals("kept to be made", PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model))
        words.add("кот", WordSource.HAND, 60L)
        // The pending deletion goes first, then the whole list with "кот" in it again.
        assertTrue(store.replaceWords("ru", words))
        assertFalse(pendingFile.exists())
        assertTrue(store.save("ru", words, model))
        store.close()
        val again = store().load("ru")!!
        assertEquals(60L, again.words.get("кот")!!.added)
        assertFalse(again.words.isRemoved("кот"))
    }

    @Test
    fun `the model learned again over a pending deletion survives a whole write of it and a restart`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        store.failingDeletions = 1
        assertEquals("kept to be made", PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model))
        model.learnWord(null, "кот")
        assertTrue(store.replaceModel("ru", model))
        assertFalse(pendingFile.exists())
        assertTrue(store.save("ru", words, model))
        store.close()
        assertEquals(1.0, store().loadModel("ru")!!.wordCount("кот"), 0.0)
    }

    @Test
    fun `while a pending deletion cannot be made, a whole write refuses and keeps its changes`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        store.failingDeletions = 2 // the deletion, then its retry before the whole write
        assertEquals("kept to be made", PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model))
        words.add("кот", WordSource.HAND, 60L)
        assertFalse(store.replaceWords("ru", words))
        assertTrue("the changes wait for the next save", words.hasChanges)
        assertTrue(store.save("ru", words, model))
        store.close()
        assertEquals(60L, store().load("ru")!!.words.get("кот")!!.added)
    }

    @Test
    fun `a move makes the pending deletions first and never brings a deleted word back`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        store.failingDeletions = 1
        assertEquals("kept to be made", PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model))
        // A text file older than the deletion, still to be moved in: it holds "кот".
        val file = File(tmp.root, "files/userdict/ru.txt").apply {
            parentFile!!.mkdirs()
            writeText(words().toText())
        }
        assertTrue(store.moveWordsIn("ru", file) { LearnedWords.parse(it) })
        assertFalse(file.exists())
        assertFalse(pendingFile.exists())
        val stored = store.loadWords("ru")!!
        assertFalse("кот" in stored)
        assertTrue(stored.isRemoved("кот"))
        assertTrue("мама" in stored)
    }

    private fun textOf(lang: String, what: String): File =
        File(tmp.root, (if (what == PersonalStore.WORDS) "files/userdict/" else "files/personal/") + "$lang.txt")

    /** A store that knows the text files of [textOf], as the app's does. */
    private fun textStore(): PersonalStore =
        PersonalStore(dbFile, asideDir, { 1_000L }, textFile = ::textOf, pendingFile = pendingFile).also { opened += it }

    private val notesFile by lazy { File(tmp.root, "no_backup/${PersonalStore.TEXT_NOTES_NAME}") }

    @Test
    fun `a deletion while text files are left is made at once and kept out of them through every kill`() {
        // Seeded: a deletion made before the first move, noted for the text files (the store holds no row of
        // it, so each file is still a first move); not: the first moves alone, with nothing noted (#751).
        for (seeded in listOf(true, false)) for (modelFirst in listOf(false, true)) for (step in PersonalStore.Step.entries) {
            opened.forEach(PersonalStore::close)
            opened.clear()
            tmp.root.listFiles()!!.forEach { it.deleteRecursively() }
            val label = "seeded=$seeded $step, ${if (modelFirst) "model" else "words"} first"
            val wordsText = textOf("ru", PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("old words") }
            val modelText = textOf("ru", PersonalStore.MODEL).apply { parentFile!!.mkdirs(); writeText("old model") }
            val fromWords = { s: PersonalStore -> s.moveWordsIn("ru", wordsText) { words().apply { add("дом", WordSource.TYPED, 5L) } } }
            val fromModel = { s: PersonalStore -> s.moveModelIn("ru", modelText) { model() } }
            val (first, second) = if (modelFirst) fromModel to fromWords else fromWords to fromModel

            var store = textStore()
            if (seeded) {
                assertEquals(label, PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", LearnedWords(), PersonalModel("ru")))
                assertFalse("$label: made in the store at once", pendingFile.exists())
                assertTrue(label, notesFile.readText().contains("кот"))
            }

            store.failAt = step // the first move fails or is killed there; the store starts again
            assertThrows(label, PersonalStore.InjectedFailure::class.java) { first(store) }
            store.close()
            store = textStore()
            assertTrue(label, first(store))
            // A kill after the commit leaves only the file to delete; else the try again is the first move.
            val took = if (step >= PersonalStore.Step.AFTER_COMMIT) PersonalStore.Took.LEFT_OVER else PersonalStore.Took.MOVED
            assertEquals(label, took, store.lastTook)
            assertEquals(label, true, store.isMoved("ru", if (modelFirst) PersonalStore.MODEL else PersonalStore.WORDS))
            if (seeded) assertTrue("$label: the other file holds it still", notesFile.readText().contains("кот"))

            // A second deletion while one file is left, as the user makes it on what is loaded.
            val live = store.load("ru")!!
            live.words.forget("мама", 60L)
            live.model.forgetWord("мама")
            assertEquals(label, PersonalStore.Deleted.MADE, store.deleteWord("ru", "мама", live.words, live.model))
            store.close() // killed between the two moves
            store = textStore()

            store.failAt = step
            assertThrows(label, PersonalStore.InjectedFailure::class.java) { second(store) }
            store.close()
            store = textStore()
            assertTrue(label, second(store))
            assertFalse("$label: every text file moved in, the notes are done", notesFile.exists())
            assertFalse(label, pendingFile.exists())

            val loaded = store.load("ru")!!
            for (gone in if (seeded) listOf("кот", "мама") else listOf("мама")) {
                assertFalse("$label $gone", gone in loaded.words)
                assertTrue("$label $gone", loaded.words.isRemoved(gone))
                assertEquals("$label $gone", 0.0, loaded.model.wordCount(gone), 0.0)
            }
            assertTrue(label, "дом" in loaded.words)
        }
    }

    @Test
    fun `the notes for the text files keep their order and their repeats`() {
        val wordsText = textOf("ru", PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("old words") }
        val store = textStore()
        assertEquals(PersonalStore.Deleted.MADE, store.clearRemoved("ru"))
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", LearnedWords(), PersonalModel("ru")))
        assertEquals(PersonalStore.Deleted.MADE, store.clearRemoved("ru"))
        assertFalse(pendingFile.exists())
        assertTrue(store.moveWordsIn("ru", wordsText) { words() })
        val stored = store.loadWords("ru")!!
        assertFalse("кот" in stored)
        assertFalse("the last clear holds", stored.isRemoved("кот"))
        assertFalse("the file's Removed list was cleared too", stored.isRemoved("ёлка"))
        assertFalse(notesFile.exists())
    }

    @Test
    fun `a note that cannot be written keeps the pending line until the move, across a restart`() {
        val wordsText = textOf("ru", PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("old words") }
        File(notesFile, "x").apply { parentFile!!.mkdirs(); writeText("") } // a folder takes the notes' name
        var store = textStore()
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", LearnedWords(), PersonalModel("ru")))
        assertTrue("the line is the only record: it stays", pendingFile.readText().contains("кот"))
        assertTrue("saves go on", store.save("ru", LearnedWords().apply { add("дом", WordSource.HAND, 5L) }, PersonalModel("ru")))
        store.close()
        store = textStore()
        assertNotNull(store.load("ru"))
        assertTrue(pendingFile.readText().contains("кот"))
        assertTrue(store.moveWordsIn("ru", wordsText) { words() })
        assertTrue(store.save("ru", LearnedWords(), PersonalModel("ru"))) // no text file left: the line ends
        assertFalse(pendingFile.exists())
        val stored = store.loadWords("ru")!!
        assertFalse("кот" in stored)
        assertTrue(stored.isRemoved("кот"))
    }

    @Test
    fun `a deletion is on disk at its commit, so its line ends while the checkpoint is owed`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        store.busyCheckpoints = 3
        ShadowLog.clear()
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", words, model))
        val logged = ShadowLog.getLogs().joinToString("\n") { it.msg }
        assertTrue(logged, logged.contains("checkpoint owed (1 in a row)"))
        assertFalse("the line ended all the same", pendingFile.exists())
        words.add("кот", WordSource.HAND, 60L)
        assertTrue(store.save("ru", words, model))
        store.close()
        assertEquals(60L, store().load("ru")!!.words.get("кот")!!.added)
    }

    @Test
    fun `a line kept by its note never deletes the word added again, nor lets the text file bring it back`() {
        val modelText = textOf("ru", PersonalStore.MODEL).apply { parentFile!!.mkdirs(); writeText("old model") }
        File(notesFile, "x").apply { parentFile!!.mkdirs(); writeText("") } // the notes cannot be written
        var store = textStore()
        val words = words()
        val model = PersonalModel("ru")
        assertTrue(store.replaceWords("ru", words))
        words.forget("кот", 50L)
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", words, model))
        assertTrue("kept by its note", pendingFile.readText().contains("кот"))
        words.add("кот", WordSource.HAND, 60L)
        assertTrue(store.save("ru", words, model))
        assertEquals("a second load in the run", 60L, store.load("ru")!!.words.get("кот")!!.added)
        store.close()

        store = textStore()
        val live = store.load("ru")!!
        assertEquals("after a restart", 60L, live.words.get("кот")!!.added)
        assertEquals(60L, store.loadWords("ru")!!.get("кот")!!.added)
        assertTrue("the line stays for the text file", pendingFile.readText().contains("кот"))
        assertTrue(store.moveModelIn("ru", modelText) { model() }) // the file is older than the deletion
        assertEquals("its old copy stays out", 0.0, store.loadModel("ru")!!.wordCount("кот"), 0.0)
        assertTrue(store.save("ru", live.words, live.model))
        assertFalse("no text file left: the line ends", pendingFile.exists())
        assertEquals(60L, store.loadWords("ru")!!.get("кот")!!.added)
        store.close()
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            assertEquals("the store forgot the id with the line", 0, count(it, "SELECT COUNT(*) FROM made_deletion"))
        }
    }

    @Test
    fun `a line kept by a list that cannot be written never deletes the word added again`() {
        val words = words()
        val model = model()
        var store = saved(words, model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        store.failingDeletions = 1
        assertEquals(PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model)) // on the list, not made
        // The list cannot be replaced from now on: a folder (not empty) takes the name of the next one.
        val blocker = File(pendingFile.path + ".new").apply { mkdirs() }
        blocker.resolve("x").writeText("")
        assertTrue("made; its line stays and saves go on", store.save("ru", words, model))
        assertTrue(pendingFile.readText().contains("кот"))
        assertFalse("кот" in store.loadWords("ru")!!)
        words.add("кот", WordSource.HAND, 60L)
        assertTrue(store.save("ru", words, model))
        assertEquals("a second load in the run", 60L, store.load("ru")!!.words.get("кот")!!.added)
        store.close()

        store = store()
        assertEquals("after a restart", 60L, store.load("ru")!!.words.get("кот")!!.added)
        assertTrue(pendingFile.readText().contains("кот"))
        blocker.deleteRecursively()
        assertEquals(60L, store.load("ru")!!.words.get("кот")!!.added)
        assertFalse("the line ended", pendingFile.exists())
        assertEquals(60L, store.loadWords("ru")!!.get("кот")!!.added)
    }

    @Test
    fun `an import is in once committed - a failure after it is no failure, and a line that stays never deletes what it brought back (#751)`() {
        saved(words(), model()).close()
        // A line a kill left alone, and from now on the list cannot be replaced.
        val line = PendingDeletions.Deletion(PendingDeletions.Action.WORD, "ru", "кот", PendingDeletions.newId())
        assertTrue(PendingDeletions(pendingFile).add(line))
        val blocker = File(pendingFile.path + ".new").apply { mkdirs() }
        blocker.resolve("x").writeText("")
        var store = store()
        store.failAt = PersonalStore.Step.AFTER_COMMIT
        assertTrue("committed: the caller must not roll it back", store.replaceAll(mapOf("ru" to words()), mapOf("ru" to model()), emptyMap()))
        store.failAt = null
        assertTrue("the line stayed", pendingFile.readText().contains("кот"))
        assertTrue("кот" in store.load("ru")!!.words)
        assertTrue("кот" in store.loadWords("ru")!!)
        store.close()

        store = store()
        assertTrue("after a restart", "кот" in store.load("ru")!!.words)
        blocker.deleteRecursively()
        assertTrue("кот" in store.load("ru")!!.words)
        assertTrue("кот" in store.loadWords("ru")!!)
    }

    @Test
    fun `a line a kill left alone is made at the next start and noted for the text files`() {
        val wordsText = textOf("ru", PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("old words") }
        var store = textStore()
        assertTrue(store.replaceWords("ru", words()))
        store.close()
        // The line is written first; the run was killed right after it.
        val line = PendingDeletions.Deletion(PendingDeletions.Action.WORD, "ru", "кот", PendingDeletions.newId())
        assertTrue(PendingDeletions(pendingFile).add(line))

        store = textStore()
        val loaded = store.load("ru")!!
        assertFalse("кот" in loaded.words)
        assertTrue(loaded.words.isRemoved("кот"))
        assertFalse("кот" in store.loadWords("ru")!!)
        assertFalse(pendingFile.exists())
        assertTrue("noted for the text file", notesFile.readText().contains("кот"))
        assertTrue(store.moveWordsIn("ru", wordsText) { words() })
        assertFalse("кот" in store.loadWords("ru")!!)
        assertFalse(notesFile.exists())
    }

    @Test
    fun `the notes follow the order of the pending list, also when one is written late`() {
        val wordsText = textOf("ru", PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("old words") }
        File(notesFile, "x").apply { parentFile!!.mkdirs(); writeText("") } // the notes cannot be written
        var store = textStore()
        assertEquals(PersonalStore.Deleted.MADE, store.clearRemoved("ru"))
        assertTrue("kept by its note", pendingFile.exists())
        store.close()
        notesFile.deleteRecursively() // the notes can be written again

        store = textStore()
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", LearnedWords(), PersonalModel("ru")))
        assertFalse(pendingFile.exists())
        assertTrue(store.moveWordsIn("ru", wordsText) { words() })
        val stored = store.loadWords("ru")!!
        assertFalse("кот" in stored)
        assertTrue("the deletion after the clear stays on the Removed list", stored.isRemoved("кот"))
        assertFalse("the clear came first", stored.isRemoved("ёлка"))
    }
    @Test
    fun `a text file that is never moved holds back neither the deletion nor the saves`() {
        val wordsText = textOf("ru", PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("cannot be read") }
        textOf("ru", PersonalStore.MODEL).mkdirs() // a folder with the file's name is not a file
        val store = textStore()
        val words = words()
        val model = model()
        assertTrue(store.replaceWords("ru", words))
        assertTrue(store.replaceModel("ru", model))
        words.forget("кот", 50L)
        model.forgetWord("кот")
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", words, model))
        assertFalse("made at once", pendingFile.exists())
        assertTrue("noted for the words file only", notesFile.readText().contains("кот"))
        assertFalse("кот" in store.loadWords("ru")!!)

        words.add("кот", WordSource.HAND, 60L) // added again by hand: the note never touches the store
        assertTrue("saves go on", store.save("ru", words, model))
        assertEquals(60L, store.load("ru")!!.words.get("кот")!!.added)

        wordsText.delete() // the file is gone: its note is done at the next use
        assertTrue(store.save("ru", words, model))
        assertFalse(notesFile.exists())
    }

    @Test
    fun `a left-over that cannot be deleted fails no deletion and is counted in the log`() {
        // A real file, read by its hash, that will not go.
        textOf("ru", PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("old words") }
        val stuck = object : File(textOf("ru", PersonalStore.WORDS).path) {
            override fun isFile() = true
            override fun delete() = false
        }
        val store = PersonalStore(
            dbFile, asideDir, { 1_000L }, textFile = { _, what -> stuck.takeIf { what == PersonalStore.WORDS } }, pendingFile = pendingFile,
        ).also { opened += it }
        val words = words()
        val model = model()
        assertFalse("moved, the file not deleted", store.moveWordsIn("ru", stuck) { words })
        assertTrue(store.replaceModel("ru", model))
        ShadowLog.clear()
        for (word in listOf("кот", "мама")) {
            words.forget(word, 50L)
            model.forgetWord(word)
            assertEquals(word, PersonalStore.Deleted.MADE, store.deleteWord("ru", word, words, model))
        }
        assertFalse(pendingFile.exists())
        assertFalse(notesFile.exists())
        val logged = ShadowLog.getLogs().joinToString("\n") { it.msg }
        assertTrue(logged, logged.contains("left-over text files not deleted, 2 deletions in a row"))
    }

    @Test
    fun `a later deletion makes the pending ones of its language first, so a restart never undoes it`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        store.failingDeletions = 1
        assertEquals("kept to be made", PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model))
        // The user then takes it off the Removed list, leaving no trace of it.
        words.dropRemoved("кот")
        assertEquals(PersonalStore.Deleted.MADE, store.dropRemoved("ru", "кот"))
        assertFalse("both made, in their order", pendingFile.exists())
        store.close()
        val next = store()
        val again = next.load("ru")!!
        assertFalse("кот" in again.words)
        assertFalse("not put back on the Removed list by a replay", again.words.isRemoved("кот"))

        // While the older one still fails, the later one waits behind it, and both are made in order.
        again.words.forget("мама", 70L)
        again.model.forgetWord("мама")
        next.failingDeletions = 2
        assertEquals(PersonalStore.Deleted.PENDING, next.deleteWord("ru", "мама", again.words, again.model))
        again.words.dropRemoved("мама")
        assertEquals(PersonalStore.Deleted.PENDING, next.dropRemoved("ru", "мама"))
        assertEquals(2, pendingFile.readLines().size)
        assertTrue(next.save("ru", again.words, again.model))
        assertFalse(pendingFile.exists())
        next.close()
        val last = store().load("ru")!!
        assertFalse("мама" in last.words)
        assertFalse(last.words.isRemoved("мама"))
    }

    @Test
    fun `a deletion left pending by a run is made at the next start on the loaded data`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        store.failingDeletions = 1
        assertEquals(PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model))
        store.close() // the run ends before the store works again

        val next = store()
        val loaded = next.load("ru")!!
        assertFalse("кот" in loaded.words)
        assertTrue(loaded.words.isRemoved("кот"))
        assertEquals(0.0, loaded.model.wordCount("кот"), 0.0)
        assertFalse(pendingFile.exists())
        assertFalse("кот" in next.loadWords("ru")!!)
        assertEquals(0.0, next.loadModel("ru")!!.wordCount("кот"), 0.0)
    }

    // ------------------------------------------------------------ a word an older build stored after the deletion (#841)

    /** A store whose clock says [now], as another run of the app; [pending] null: an older build, which reads no such line. */
    private fun storeAt(now: Long, pending: File? = pendingFile): PersonalStore =
        PersonalStore(dbFile, asideDir, { now }, pendingFile = pending).also { opened += it }

    /** "кот" deleted at 2000 while the store fails, and the run ends: its line waits. */
    private fun deletedAndPending() {
        val words = words()
        val model = model()
        saved(words, model).close()
        val store = storeAt(2_000L)
        words.forget("кот", 2_000L)
        model.forgetWord("кот")
        store.failingDeletions = 1
        assertEquals(PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model))
        store.close()
        assertTrue(pendingFile.readText(), Regex("4\tword\tru\tкот\t[0-9a-f]{16}\t2000\n").matches(pendingFile.readText()))
    }

    /** [change] made on the learned words of "ru" by an older build at 3000. */
    private fun onOlderBuild(change: (LearnedWords) -> Unit) {
        val older = storeAt(3_000L, pending = null)
        val words = older.loadWords("ru")!!
        change(words)
        assertTrue(older.save("ru", words, older.loadModel("ru")!!))
        older.close()
    }

    @Test
    fun `a word added on an older build after its deletion stays, and the line ends (#841)`() {
        deletedAndPending()
        onOlderBuild {
            it.remove("кот", RemovedReason.DELETED, 2_500L)
            it.add("кот", WordSource.HAND, 3_000L)
        }
        val store = storeAt(4_000L)
        val loaded = store.load("ru")!!
        assertEquals(WordSource.HAND, loaded.words.get("кот")!!.source)
        assertEquals(3_000L, loaded.words.get("кот")!!.added)
        assertFalse(loaded.words.isRemoved("кот"))
        assertFalse("the line ended", pendingFile.exists())
        assertTrue("кот" in store.loadWords("ru")!!)
        store.close()
        assertTrue("also after another start", "кот" in storeAt(5_000L).load("ru")!!.words)
    }

    @Test
    fun `a word used on an older build after its deletion stays, with its counts (#841)`() {
        deletedAndPending()
        onOlderBuild { assertTrue(it.bump("кот", 3_000L)) }
        val store = storeAt(4_000L)
        val loaded = store.load("ru")!!
        assertEquals(4, loaded.words.get("кот")!!.count)
        assertTrue(loaded.model.wordCount("кот") > 0.0)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `another word stored on an older build does not keep the deleted one (#841)`() {
        deletedAndPending()
        onOlderBuild { it.add("дом", WordSource.HAND, 3_000L) }
        val store = storeAt(4_000L)
        val loaded = store.load("ru")!!
        assertFalse("кот" in loaded.words)
        assertTrue(loaded.words.isRemoved("кот"))
        assertTrue("дом" in loaded.words)
        assertFalse("кот" in store.loadWords("ru")!!)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `the word stored later stays through a save too, and a new deletion of it is made (#841)`() {
        deletedAndPending()
        onOlderBuild { it.bump("кот", 3_000L) }
        val store = storeAt(4_000L)
        val loaded = store.load("ru")!!
        assertTrue(store.save("ru", loaded.words, loaded.model))
        assertTrue("кот" in store.loadWords("ru")!!)
        loaded.words.forget("кот", 4_000L)
        loaded.model.forgetWord("кот")
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", loaded.words, loaded.model))
        assertFalse("кот" in store.loadWords("ru")!!)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a word written by a clock that was ahead is deleted all the same (#841)`() {
        val words = words()
        val model = model()
        storeAt(9_000L).apply {
            assertTrue(replaceWords("ru", words))
            assertTrue(replaceModel("ru", model))
            close()
        }
        val store = storeAt(2_000L) // the clock was set right since
        words.forget("кот", 2_000L)
        model.forgetWord("кот")
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", words, model))
        assertFalse("кот" in store.loadWords("ru")!!)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a word stored later stays through the move of an old text file too, and the note for it goes (#841)`() {
        val wordsText = textOf("ru", PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("old words") }
        fun texts(now: Long) = PersonalStore(dbFile, asideDir, { now }, textFile = ::textOf, pendingFile = pendingFile).also { opened += it }
        saved(words(), model()).close()
        val first = texts(2_000L)
        val words = first.loadWords("ru")!!.apply { forget("кот", 2_000L) }
        first.failingDeletions = 1
        assertEquals(PersonalStore.Deleted.PENDING, first.deleteWord("ru", "кот", words, model().apply { forgetWord("кот") }))
        assertTrue("noted for the text file", notesFile.readText().contains("кот"))
        first.close()
        onOlderBuild { assertTrue(it.bump("кот", 3_000L)) }

        // As the app starts: the text file is moved in first, then the language is loaded.
        val store = texts(4_000L)
        assertTrue(store.moveWordsIn("ru", wordsText) { words() })
        assertTrue("кот" in store.loadWords("ru")!!)
        assertFalse("the line ended", pendingFile.exists())
        assertFalse("and its note", notesFile.exists())
        assertTrue("кот" in store.load("ru")!!.words)
        assertFalse(store.loadWords("ru")!!.isRemoved("кот"))
    }

    /** A store at [now] that knows the text files, as the app's does. */
    private fun textStoreAt(now: Long): PersonalStore =
        PersonalStore(dbFile, asideDir, { now }, textFile = ::textOf, pendingFile = pendingFile).also { opened += it }

    /** The words file a build without the store wrote at [at]: "кот" learned from [source]. */
    private fun textBuildLearned(source: WordSource, at: Long): File = textOf("ru", PersonalStore.WORDS).apply {
        parentFile!!.mkdirs()
        writeText(LearnedWords().apply { assertTrue(add("кот", source, at)) }.toText())
    }

    @Test
    fun `a word added or used in a build that keeps text files after its deletion stays (#841)`() {
        for (source in listOf(WordSource.HAND, WordSource.TYPED)) {
            deletedAndPending()
            val file = textBuildLearned(source, 3_000L)
            val store = textStoreAt(4_000L)
            assertTrue(store.moveWordsIn("ru", file) { LearnedWords.parse(it) })
            assertTrue("$source", "кот" in store.load("ru")!!.words)
            assertTrue("$source", "кот" in store.loadWords("ru")!!)
            assertFalse("$source: the line ended", pendingFile.exists())
            store.deleteAll()
            store.close()
        }
    }

    @Test
    fun `a word such a build used before the deletion does not keep it (#841)`() {
        deletedAndPending()
        val file = textBuildLearned(WordSource.HAND, 1_500L)
        val store = textStoreAt(4_000L)
        assertTrue(store.moveWordsIn("ru", file) { LearnedWords.parse(it) })
        assertFalse("кот" in store.load("ru")!!.words)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a word added by hand in such a build after a deletion that was made comes in, its note or not (#841)`() {
        val stale = textOf("ru", PersonalStore.MODEL).apply { parentFile!!.mkdirs(); writeText("old model") }
        val words = words()
        val model = model()
        saved(words, model).close()
        val store = textStoreAt(2_000L)
        words.forget("кот", 2_000L)
        model.forgetWord("кот")
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", words, model))
        assertTrue("noted while a text file is left", notesFile.readText().contains("кот"))
        store.close()
        val file = textBuildLearned(WordSource.HAND, 3_000L)
        val next = textStoreAt(4_000L)
        assertTrue(next.moveModelIn("ru", stale) { PersonalModel("ru") })
        assertTrue(next.moveWordsIn("ru", file) { LearnedWords.parse(it) })
        assertTrue("кот" in next.load("ru")!!.words)
    }

    /** "кот" as it was before the user asks for it by hand, by [LearnedWords.askFor] at a time. */
    private val before = mapOf<String, LearnedWords.() -> Unit>(
        "unknown" to { },
        "learned by typing" to { assertTrue(add("кот", WordSource.TYPED, 1_200L)) },
        "their own" to { assertTrue(add("кот", WordSource.HAND, 1_200L)) },
    )

    @Test
    fun `a deletion made on a text file only later holds with its own time (#750)`() {
        val wrong = ArrayList<String>()
        for (source in listOf(WordSource.HAND, WordSource.PICKED, WordSource.UNDO, WordSource.EDITED)) {
            for ((was, prepare) in before) for ((asked, stays) in listOf(3_000L to true, 1_500L to false)) for (noted in listOf(true, false)) {
                opened.forEach(PersonalStore::close)
                opened.clear()
                tmp.root.listFiles()!!.forEach { it.deleteRecursively() }
                val label = "$source, $was, asked at $asked, ${if (noted) "noted and replayed" else "in the file"}"
                val file = textOf("ru", PersonalStore.WORDS).apply { parentFile!!.mkdirs() }
                val inFile = LearnedWords().apply { add("кот", WordSource.TYPED, 1_000L) }
                file.writeText(inFile.toText())
                var store = textStoreAt(2_000L)
                if (noted) {
                    assertEquals(label, PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", LearnedWords(), PersonalModel("ru")))
                    assertTrue(label, notesFile.readText().contains("кот"))
                } else {
                    file.writeText(inFile.apply { forget("кот", 2_000L) }.toText())
                }
                // What the store holds when the file is taken in at last.
                val live = LearnedWords().apply { prepare(); assertTrue(label, askFor("кот", source, asked) != LearnedWords.Asked.NOTHING) }
                assertTrue(label, store.replaceWords("ru", live))
                store.close()
                store = textStoreAt(9_000L)
                assertTrue(label, store.moveWordsIn("ru", file) { LearnedWords.parse(it) })
                val words = store.load("ru")!!.words
                if ("кот" in words != stays) wrong += "$label: ${if (stays) "deleted" else "stayed"}"
                if (!stays) words.removedEntries().single { it.word == "кот" }.removedAt.let { if (it != 2_000L) wrong += "$label: removed at $it" }
            }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test
    fun `a deletion made at the next start is on the Removed list with its own time (#750)`() {
        deletedAndPending()
        val store = storeAt(9_000L)
        assertEquals(2_000L, store.load("ru")!!.words.removedEntries().single { it.word == "кот" }.removedAt)
        assertEquals(2_000L, store.loadWords("ru")!!.removedEntries().single { it.word == "кот" }.removedAt)
    }

    @Test
    fun `a word used after its deletion stays though the clock was ahead before (#841)`() {
        // Ahead when the word was saved, or still when it was deleted; right again when an older build used the word.
        for ((savedAt, deletedAt) in listOf(9_000L to 2_000L, 9_000L to 9_000L)) {
            val words = words()
            val model = model()
            storeAt(savedAt).apply {
                assertTrue(replaceWords("ru", words))
                assertTrue(replaceModel("ru", model))
                close()
            }
            val store = storeAt(deletedAt)
            words.forget("кот", deletedAt)
            model.forgetWord("кот")
            store.failingDeletions = 1
            assertEquals(PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model))
            store.close()
            onOlderBuild { assertTrue(it.bump("кот", 3_000L)) }
            val next = storeAt(4_000L)
            assertEquals("saved at $savedAt, deleted at $deletedAt", 4, next.load("ru")!!.words.get("кот")?.count)
            next.deleteAll()
            next.close()
        }
    }

    @Test
    fun `a line of a build before the time was written is made as before (#841)`() {
        saved(words(), model()).close()
        pendingFile.parentFile!!.mkdirs()
        pendingFile.writeText("1\tword\tru\tкот\t0123456789abcdef\n")
        onOlderBuild { it.bump("кот", 3_000L) }
        assertFalse("кот" in storeAt(4_000L).load("ru")!!.words)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a line with the time reads back as written, and a wrong one is dropped (#841)`() {
        val name = PendingDeletions.Deletion(PendingDeletions.Action.NAME, "ru", "анна", PendingDeletions.newId(), at = 77L)
        assertTrue(PendingDeletions(pendingFile).add(name))
        assertEquals("4\tname\tru\tанна\t${name.id}\t77\n", pendingFile.readText())
        assertEquals(listOf(name), PendingDeletions(pendingFile).all())
        val id = name.id
        for (bad in listOf("4\tname\tru\tанна\t$id", "4\tname\tru\tанна\t\t77", "4\tname\tru\tанна\t$id\tx", "4\tname\tru\tанна\t$id\t-1", "4\tremoved\tru\tанна\t$id\t77")) {
            assertNull(bad, PendingDeletions.deletionOf(bad))
        }
    }

    @Test
    fun `a deletion beside a newer database waits in the list`() {
        store().apply {
            replaceWords("ru", words())
            close()
        }
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = 99 }
        val store = store()
        assertNull(store.load("ru"))
        val words = LearnedWords()
        val model = PersonalModel("ru")
        assertEquals("kept to be made", PersonalStore.Deleted.PENDING, store.deleteWord("ru", "кот", words, model))
        assertEquals(PersonalStore.Deleted.PENDING, store.dropRemoved("ru", "ёлка"))
        assertEquals(pendingFile.readText(), 2, pendingFile.readLines().size)
        assertFalse(store.save("ru", words, model))
    }

    @Test
    fun `a database of version 1 gets the table of deletions made and keeps its rows`() {
        // The tables of #726 (version 1), as they were: no made_deletion.
        dbFile.parentFile!!.mkdirs()
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY).use { db ->
            listOf(
                "CREATE TABLE learned_word(lang TEXT NOT NULL, word TEXT NOT NULL, seq INTEGER NOT NULL, source TEXT NOT NULL, " +
                    "count INTEGER NOT NULL, added INTEGER NOT NULL, last_used INTEGER NOT NULL, kept INTEGER NOT NULL, " +
                    "changed_at INTEGER NOT NULL, PRIMARY KEY(lang, word)) WITHOUT ROWID",
                "CREATE TABLE removed_word(lang TEXT NOT NULL, word TEXT NOT NULL, seq INTEGER NOT NULL, source TEXT NOT NULL, " +
                    "count INTEGER NOT NULL, added INTEGER NOT NULL, last_used INTEGER NOT NULL, kept INTEGER NOT NULL, " +
                    "removed_at INTEGER NOT NULL, reason TEXT NOT NULL, note TEXT, changed_at INTEGER NOT NULL, " +
                    "PRIMARY KEY(lang, word)) WITHOUT ROWID",
                "CREATE TABLE personal_count(lang TEXT NOT NULL, kind TEXT NOT NULL CHECK(kind IN ('w', 'p', 'f', 'r', 'c', 's')), " +
                    "key TEXT NOT NULL, value REAL NOT NULL, changed_at INTEGER NOT NULL, PRIMARY KEY(lang, kind, key)) WITHOUT ROWID",
                "CREATE TABLE touch(lang TEXT NOT NULL, large INTEGER NOT NULL, letter TEXT NOT NULL, count REAL NOT NULL, " +
                    "dx REAL NOT NULL, dy REAL NOT NULL, changed_at INTEGER NOT NULL, PRIMARY KEY(lang, large, letter)) WITHOUT ROWID",
                "CREATE TABLE personal_value(lang TEXT NOT NULL, name TEXT NOT NULL, value REAL NOT NULL, " +
                    "changed_at INTEGER NOT NULL, PRIMARY KEY(lang, name)) WITHOUT ROWID",
                "CREATE TABLE learned_capital(lang TEXT NOT NULL, word TEXT NOT NULL, form TEXT NOT NULL, " +
                    "capital_uses INTEGER NOT NULL, lower_uses INTEGER NOT NULL, undone INTEGER NOT NULL, " +
                    "undone_at INTEGER NOT NULL, last_used INTEGER NOT NULL, changed_at INTEGER NOT NULL, " +
                    "PRIMARY KEY(lang, word, form)) WITHOUT ROWID",
                "CREATE TABLE migration(lang TEXT NOT NULL, file TEXT NOT NULL, rows INTEGER NOT NULL, " +
                    "done_at INTEGER NOT NULL, PRIMARY KEY(lang, file)) WITHOUT ROWID",
                "INSERT INTO learned_word VALUES ('ru', 'кот', 1, '${WordSource.TYPED.code}', 3, 10, 10, 0, 1)",
                "INSERT INTO learned_word VALUES ('ru', 'мама', 2, '${WordSource.HAND.code}', 1, 20, 20, 0, 1)",
                "INSERT INTO personal_count VALUES ('ru', 'w', 'кот', 2.0, 1)",
                "INSERT INTO personal_count VALUES ('ru', 'w', 'мама', 1.0, 1)",
            ).forEach(db::execSQL)
            db.version = 1
        }

        var store = store()
        val live = store.load("ru")!!
        assertTrue("мама" in live.words)
        live.words.forget("кот", 50L)
        live.model.forgetWord("кот")
        assertEquals("the deletion is made", PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", live.words, live.model))
        assertFalse(pendingFile.exists())
        live.words.add("дом", WordSource.HAND, 60L)
        assertTrue("saves go on", store.save("ru", live.words, live.model))
        store.close()

        store = store()
        val again = store.load("ru")!!
        assertEquals(setOf("мама", "дом"), again.words.entries().map { it.word }.toSet())
        assertTrue(again.words.isRemoved("кот"))
        assertEquals(1.0, again.model.wordCount("мама"), 0.0)
        assertEquals(0.0, again.model.wordCount("кот"), 0.0)
        store.close()
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            assertEquals(StoreRows.SCHEMA_VERSION, it.version)
            assertEquals(0, count(it, "SELECT COUNT(*) FROM made_deletion"))
        }
    }

    @Test
    fun `a deletion commits with synchronous FULL and leaves the connection at NORMAL`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        var inside = -1
        store.insideDeletion = { db -> inside = db.rawQuery("PRAGMA synchronous", null).use { it.moveToFirst(); it.getInt(0) } }
        words.forget("кот", 50L)
        model.forgetWord("кот")
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", words, model))
        assertEquals("FULL inside the deletion", 2, inside)
        assertEquals("NORMAL after it", 1, store.synchronousNow())
    }
    @Test
    fun `a list that cannot be written does not stop the deletion, and only both failing is false`() {
        val words = words()
        val model = model()
        val blocked = File(tmp.root, "a-file").apply { writeText("") }
        val store = PersonalStore(dbFile, asideDir, { 1_000L }, pendingFile = File(blocked, "pending.txt")).also { opened += it }
        store.replaceWords("ru", words)
        store.replaceModel("ru", model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", words, model))
        assertFalse("кот" in store.loadWords("ru")!!)

        words.forget("мама", 60L)
        model.forgetWord("мама")
        store.failingDeletions = 1
        assertEquals(PersonalStore.Deleted.FAILED, store.deleteWord("ru", "мама", words, model))
        // Kept in memory: the next save makes it first.
        assertTrue(store.save("ru", words, model))
        assertFalse("мама" in store.loadWords("ru")!!)
    }

    @Test
    fun `a bad line is dropped alone, a cut-off last line is never made, a newer one is kept`() {
        pendingFile.parentFile!!.mkdirs()
        pendingFile.writeText(
            "1\tword\tru\tкот\n" +
                "1\tjump\tru\tмышь\n" + // an action this version does not know
                "гусь\n" + // not a line at all
                "1\tword\tru\tдва слова\n" + // not one word
                "1\tremoved\tru\tдом\n" + // good, after the bad ones
                "5\tword\tru\tпёс\textra\n" + // a newer version's line
                "1\tword\tru\tкотен", // cut off: it would read as a shorter word
        )
        ShadowLog.clear()
        val pending = PendingDeletions(pendingFile)
        // Lines written without an id (an older build) get one as they are read.
        val read = pending.all()
        assertEquals(listOf(PendingDeletions.Action.WORD to "кот", PendingDeletions.Action.REMOVED to "дом"), read.map { it.action to it.word })
        assertTrue(read.all { it.id.length == 16 })
        val (kot, dom) = read
        val logged = ShadowLog.getLogs().joinToString("\n") { it.msg }
        assertTrue(logged, logged.contains("4 pending deletions unreadable, dropped"))
        assertTrue(logged, logged.contains("1 pending deletions of a newer version, kept"))
        for (word in listOf("пёс", "мышь", "гусь", "два", "котен")) assertFalse(logged, logged.contains(word))
        // The dropped lines are gone from the file too: a deleted word never stays there in plain text.
        val rewritten = pendingFile.readText()
        for (word in listOf("мышь", "гусь", "два", "котен")) assertFalse(rewritten, rewritten.contains(word))
        assertTrue(rewritten, rewritten.contains("пёс"))

        assertTrue(pending.done(kot))
        assertEquals("1\tremoved\tru\tдом\t${dom.id}\n5\tword\tru\tпёс\textra\n", pendingFile.readText())
    }

    @Test
    fun `a line read without an id gets one, on disk, and none is added without one`() {
        pendingFile.parentFile!!.mkdirs()
        pendingFile.writeText("1\tword\tru\tкот\n")
        val id = PendingDeletions(pendingFile).all().single().id
        assertEquals(16, id.length)
        assertEquals("1\tword\tru\tкот\t$id\n", pendingFile.readText())
        assertEquals(id, PendingDeletions(pendingFile).all().single().id)
        val list = PendingDeletions(pendingFile)
        assertThrows(IllegalArgumentException::class.java) {
            list.add(PendingDeletions.Deletion(PendingDeletions.Action.WORD, "ru", "дом"))
        }
        assertEquals(listOf("кот"), PendingDeletions(pendingFile).all().map { it.word })
    }

    @Test
    fun `the list is replaced whole at each change and reads back in order`() {
        val first = PendingDeletions.Deletion(PendingDeletions.Action.WORD, "ru", "кот", PendingDeletions.newId())
        val second = PendingDeletions.Deletion(PendingDeletions.Action.REMOVED, "ru", "ёлка", PendingDeletions.newId())
        val third = PendingDeletions.Deletion(PendingDeletions.Action.LANGUAGE, "en", id = PendingDeletions.newId())
        val list = PendingDeletions(pendingFile)
        assertTrue(list.add(first))
        assertTrue(list.add(second))
        assertTrue(list.add(third))
        assertTrue(list.done(second))
        assertEquals(listOf(first, third), PendingDeletions(pendingFile).all())
        assertEquals(listOf(first), PendingDeletions(pendingFile).of("ru"))
        assertFalse(File(pendingFile.path + ".new").exists())
    }

    @Test
    fun `a deletion whose done cannot be written stays in the list, as it stays in the file`() {
        val first = PendingDeletions.Deletion(PendingDeletions.Action.WORD, "ru", "кот", PendingDeletions.newId())
        val second = PendingDeletions.Deletion(PendingDeletions.Action.REMOVED, "ru", "ёлка", PendingDeletions.newId())
        val list = PendingDeletions(pendingFile)
        assertTrue(list.add(first))
        assertTrue(list.add(second))
        // The next list cannot be written beside the file: a folder (not empty) takes its name.
        File(pendingFile.path + ".new").apply { mkdirs() }.resolve("x").writeText("")
        assertFalse(list.done(first))
        assertEquals(listOf(first, second), list.all())
        assertTrue(pendingFile.readText().contains("кот"))
    }

    @Test
    fun `the list is deleted as soon as it is empty`() {
        val words = words()
        val model = model()
        val store = saved(words, model)
        words.forget("кот", 50L)
        model.forgetWord("кот")
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", words, model))
        assertFalse(pendingFile.exists())
        assertTrue(pendingFile.parentFile!!.listFiles().orEmpty().none { it.name.startsWith(PersonalStore.PENDING_NAME) })
    }

    @Test
    fun `a full disk at the checkpoint of an open leaves it owed and the store usable`() {
        store().apply {
            replaceWords("ru", words())
            close()
        }
        val store = store()
        store.checkpointError = SQLiteFullException("injected")
        assertNotNull(store.loadWords("ru"))
        assertFalse(store.broken)
        assertTrue(store.replaceModel("ru", model()))
    }

    private fun count(db: SQLiteDatabase, sql: String): Int = db.rawQuery(sql, null).use {
        it.moveToFirst()
        it.getInt(0)
    }

    /** A word of letters only, different for each [i]. */
    private fun name(i: Int): String {
        val letters = "абвгдежзиклмнопрстуфхцчшщэюя"
        var n = i
        val s = StringBuilder()
        do {
            s.append(letters[n % letters.length])
            n /= letters.length
        } while (n > 0)
        return s.append("ка").toString()
    }

    private companion object {
        /** A generous bound for a desktop: the emulator's numbers are in the PR. */
        const val LOCK_BOUND_MS = 50.0
    }
}
