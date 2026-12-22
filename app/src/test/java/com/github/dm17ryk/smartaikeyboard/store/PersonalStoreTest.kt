package com.github.dm17ryk.smartaikeyboard.store

import android.database.sqlite.SQLiteDatabase
import com.github.dm17ryk.smartaikeyboard.engine.ForgottenWord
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
 * whole store, and a damaged or newer database is set aside, never deleted.
 */
@RunWith(RobolectricTestRunner::class)
class PersonalStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dbFile by lazy { File(tmp.root, "databases/${PersonalStore.NAME}") }
    private val asideDir by lazy { File(tmp.root, "no_backup/${PersonalStore.ASIDE_DIR}") }
    private val opened = ArrayList<PersonalStore>()

    /** A store as one run of the app has it. */
    private fun store(): PersonalStore = PersonalStore(dbFile, asideDir, clock = { 1_000L }).also { opened += it }

    @After
    fun closeAll() = opened.forEach(PersonalStore::close)

    private fun words(): LearnedWords = LearnedWords().apply {
        add("ёлка", WordSource.TYPED, 10L, count = 3)
        add("мама", WordSource.HAND, 20L)
        setKept("мама", true)
        add("превед", WordSource.UNDO, 30L)
        rename("превед", "привет", 40L)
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
    fun `a deleted word is left in no table but the Removed list`() {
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
        words.remove("ёлка", RemovedReason.DELETED, 70L)
        model.forgetWord("ёлка")
        assertTrue(store.deleteWord("ru", "ёлка", words, model))
        store.close()

        val gone = ForgottenWord("ёлка")
        val holding = rows().filter { (table, text) ->
            table != "removed_word" && (text.split('\t', ' ').any(gone::isWord) || gone.inPhrase(text))
        }
        assertEquals(emptyList<Pair<String, String>>(), holding)
        assertTrue(rows().any { it == "removed_word" to "ёлка" })
        // What does not hold the word as a whole word stays, and the store agrees with memory.
        assertTrue(rows().any { it == "personal_count" to "моя ёлочка" })
        assertTrue(rows().any { it == "learned_capital" to "Мама" })
        val back = store()
        assertEquals(model.lines(), back.loadModel("ru")!!.lines())
        assertEquals(words.toText(), back.loadWords("ru")!!.toText())
    }

    @Test
    fun `a deleted word is gone from the bytes on disk once off the Removed list`() {
        val words = LearnedWords()
        val model = PersonalModel("ru")
        // The word goes in first, so the thousands of rows after it move it between pages.
        words.add("ёлка", WordSource.TYPED, 1L)
        model.learnWord("зелёная", "ёлка")
        model.learnPhrase("наша ёлка")
        model.learnFix("ёлак", "ёлка")
        fill(words, model)
        val store = store()
        assertTrue(store.replaceWords("ru", words))
        assertTrue(store.replaceModel("ru", model))
        assertTrue(bytesOnDisk().holds("наша ёлка"))

        words.remove("ёлка", RemovedReason.DELETED, 2L)
        model.forgetWord("ёлка")
        assertTrue(store.deleteWord("ru", "ёлка", words, model))
        store.close()
        val afterDelete = bytesOnDisk()
        for (text in listOf("наша ёлка", "зелёная\tёлка", "ёлак\tёлка")) assertFalse(text, afterDelete.holds(text))

        val next = store()
        assertTrue(next.dropRemoved("ru", "ёлка"))
        next.close()
        assertFalse(bytesOnDisk().holds("ёлка"))
    }

    @Test
    fun `clearing the Removed list leaves none of its words on disk`() {
        val words = words()
        val store = store()
        store.replaceWords("ru", words)
        assertTrue(store.clearRemoved("ru"))
        store.close()
        val disk = bytesOnDisk()
        assertFalse(disk.holds("кот"))
        assertFalse(disk.holds("превед"))
        assertTrue(disk.holds("мама"))
    }

    @Test
    fun `a move-in killed at any step leaves the text file or the whole store`() {
        for (step in PersonalStore.Step.entries) {
            for (what in listOf(PersonalStore.WORDS, PersonalStore.MODEL)) {
                tmp.root.listFiles()!!.forEach { it.deleteRecursively() }
                val text = File(tmp.root, "$what.txt").apply { writeText("the old file") }
                val words = words()
                val model = model()
                val store = store()
                store.replaceWords("ru", LearnedWords().apply { add("старое", WordSource.TYPED, 1L) })
                store.failAt = step
                assertThrows(PersonalStore.InjectedFailure::class.java) {
                    if (what == PersonalStore.WORDS) store.moveWordsIn("ru", text, words) else store.moveModelIn("ru", text, model)
                }
                store.close() // the process dies: an open transaction never commits

                val next = store()
                val moved = next.isMoved("ru", what)!!
                val label = "$step $what"
                if (moved) {
                    if (what == PersonalStore.WORDS) assertEquals(label, words.toText(), next.loadWords("ru")!!.toText())
                    else assertEquals(label, model.lines(), next.loadModel("ru")!!.lines())
                } else {
                    assertEquals(label, "the old file", text.readText())
                    assertEquals(label, listOf("старое"), next.loadWords("ru")!!.entries().map { it.word })
                    assertEquals(label, listOf("b\t0.0"), next.loadModel("ru")!!.lines())
                }
                assertEquals(label, step >= PersonalStore.Step.CHECKPOINT, moved)
                assertTrue(label, text.exists())
                next.close()
            }
        }
    }

    @Test
    fun `a move-in that runs through deletes the text file`() {
        val text = File(tmp.root, "ru.txt").apply { writeText("the old file") }
        val store = store()
        assertTrue(store.moveWordsIn("ru", text, words()))
        assertFalse(text.exists())
        assertEquals(true, store.isMoved("ru", PersonalStore.WORDS))
        assertEquals(false, store.isMoved("ru", PersonalStore.MODEL))
    }

    @Test
    fun `a damaged database is set aside, not deleted, and the next run starts afresh`() {
        dbFile.parentFile!!.mkdirs()
        val garbage = ByteArray(8192) { (it * 31 + 7).toByte() }
        dbFile.writeBytes(garbage)

        val store = store()
        assertNull(store.loadWords("ru"))
        assertTrue(store.broken)
        assertFalse(store.replaceWords("ru", words()))
        assertFalse(dbFile.exists())
        assertArrayEquals(garbage, asideCopy().readBytes())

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
        val aside = asideCopy().readBytes()
        assertEquals(bytes.size, aside.size)
        assertArrayEquals(bytes.copyOfRange(PAGE, bytes.size), aside.copyOfRange(PAGE, aside.size))
    }

    @Test
    fun `a database of a newer version is set aside, not read or changed`() {
        store().apply { replaceWords("ru", words()); close() }
        SQLiteDatabase.openDatabase(dbFile.path, null, RAW).use { it.version = 99 }

        val store = store()
        assertNull(store.loadWords("ru"))
        assertTrue(store.broken)
        assertFalse(dbFile.exists())
        SQLiteDatabase.openDatabase(asideCopy().path, null, RAW).use {
            assertEquals(99, it.version)
        }
    }

    @Test
    fun `deleting a language or everything leaves nothing behind`() {
        val store = store()
        store.replaceWords("ru", words())
        store.replaceWords("en", LearnedWords().apply { add("hello", WordSource.TYPED, 1L) })
        assertTrue(store.deleteLanguage("ru"))
        assertEquals(0, store.loadWords("ru")!!.size)
        assertEquals(1, store.loadWords("en")!!.size)
        store.close()
        assertFalse(bytesOnDisk().holds("мама"))

        asideDir.mkdirs()
        File(asideDir, "${PersonalStore.NAME}.1").writeText("old")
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

    /** Every TEXT value of every table but the language, with its table. */
    private fun rows(): List<Pair<String, String>> =
        SQLiteDatabase.openDatabase(dbFile.path, null, RAW).use { db ->
            StoreRows.TABLES.flatMap { table ->
                db.rawQuery("SELECT * FROM $table", null).use { c ->
                    val out = ArrayList<Pair<String, String>>()
                    while (c.moveToNext()) {
                        for (i in 0 until c.columnCount) {
                            if (c.getColumnName(i) != "lang" && c.getType(i) == android.database.Cursor.FIELD_TYPE_STRING) {
                                out += table to c.getString(i)
                            }
                        }
                    }
                    out
                }
            }
        }

    private fun bytesOnDisk(): ByteArray =
        PersonalStore.FILE_SUFFIXES.map { File(dbFile.path + it) }.filter { it.exists() }
            .fold(ByteArray(0)) { all, f -> all + f.readBytes() }

    private fun ByteArray.holds(text: String): Boolean =
        listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE).any { indexOf(text.toByteArray(it)) >= 0 }

    private fun ByteArray.indexOf(part: ByteArray): Int {
        outer@ for (i in 0..size - part.size) {
            for (j in part.indices) if (this[i + j] != part[j]) continue@outer
            return i
        }
        return -1
    }

    private fun asideCopy(): File {
        val copies = asideDir.listFiles().orEmpty().filter { it.name == "${PersonalStore.NAME}.1000" }
        assertNotNull(asideDir.listFiles()?.joinToString(), copies.singleOrNull())
        return copies.single()
    }

    private companion object {
        const val PAGE = 4096
        const val RAW = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
    }
}
