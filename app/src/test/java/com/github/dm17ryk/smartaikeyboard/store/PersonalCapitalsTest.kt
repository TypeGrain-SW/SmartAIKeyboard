package com.github.dm17ryk.smartaikeyboard.store

import android.database.sqlite.SQLiteDatabase
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.backup.BackupData
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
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
import java.io.BufferedReader
import java.io.File
import java.io.StringReader
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The capitals the user keeps on words (#679) in the personal store and its owner: written with the
 * changes, read back, deleted with their word, exported and imported with a backup. Nothing of it is
 * seen by the user yet: no one counts them until the learner is wired.
 */
@RunWith(RobolectricTestRunner::class)
class PersonalCapitalsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val filesDir by lazy { File(tmp.root, "files") }
    private val dbFile by lazy { File(tmp.root, "databases/${PersonalStore.NAME}") }
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val stores = ArrayList<PersonalStore>()
    // The real time: rows a language loads are checked against the clock ([LearnedCapitals.dropIdle]).
    private val t0 = System.currentTimeMillis()
    private var now = t0

    @After
    fun tearDown() {
        executor.shutdownNow()
        stores.forEach(PersonalStore::close)
    }

    private fun text(lang: String, what: String) = PersonalData.textFileOf(filesDir, lang, what)

    private val pendingFile by lazy { File(tmp.root, "pending.txt") }

    private fun newStore() = PersonalStore(dbFile, File(tmp.root, "aside"), { now }, { lang, what -> text(lang, what) }, pendingFile)
        .also { stores += it }

    private fun data(store: PersonalStore = newStore()) =
        PersonalData(store, ::text, { PersonalData.textLanguagesIn(filesDir) }, executor, textDirs = PersonalData.textDirsIn(filesDir))

    private fun PersonalData.getNow(lang: String): PersonalStore.Loaded {
        var got: PersonalStore.Loaded? = null
        val done = CountDownLatch(1)
        get(lang) {
            got = it.getOrThrow()
            done.countDown()
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        return got!!
    }

    private fun <T> answer(ask: ((Result<T>) -> Unit) -> Unit): Result<T> {
        val got = CompletableFuture<Result<T>>()
        ask { got.complete(it) }
        return got.get(10, TimeUnit.SECONDS)
    }

    /** The capitals of [lang] as a store opened anew over the same file finds them. */
    private fun stored(lang: String): LearnedCapitals {
        stores.forEach(PersonalStore::close)
        return newStore().loadCapitals(lang)!!
    }

    private fun LearnedCapitals.rows() = snapshot().mapValues { (_, r) -> r.forms to r.lowerUses }

    /** [rows] put into [into] as uses that were just counted: they are changes to save. */
    private fun fill(into: LearnedCapitals, rows: Map<String, LearnedCapitals.Row> = capitals().snapshot()) =
        rows.forEach { (word, row) -> into.restore(word, row) }

    private fun capitals(clock: () -> Long = { now }) = LearnedCapitals(clock).apply {
        noteCapital("зорбекс", "Зорбекс")
        noteCapital("зорбекс", "Зорбекс")
        noteCapital("марк", "Марк")
        noteCapital("марк", "МАРК")
        noteLower("марк")
    }

    @Test
    fun `what was counted is saved with the words and comes back as it was`() {
        val store = newStore()
        val words = LearnedWords()
        val model = PersonalModel("ru")
        val c = capitals()
        assertTrue(store.save("ru", words, model, c))
        assertFalse("the changes are taken", c.hasChanges)
        assertEquals(c.rows(), stored("ru").rows())
        assertEquals(c.snapshot(), stored("ru").snapshot())
        assertTrue(stored("en").snapshot().isEmpty())
    }

    @Test
    fun `a save writes only the word that changed, and a word that went has no row left`() {
        val store = newStore()
        val c = capitals().also { it.noteCapital("альфа", "Альфа") }
        store.save("ru", LearnedWords(), PersonalModel("ru"), c)
        now = t0 + 1_000L
        c.noteCapital("зорбекс", "Зорбекс")
        c.forget("марк")
        assertTrue(store.save("ru", LearnedWords(), PersonalModel("ru"), c))
        store.close()
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val changed = HashMap<String, Long>()
            db.rawQuery("SELECT word, form, changed_at FROM learned_capital", null).use {
                while (it.moveToNext()) changed[it.getString(0) + "/" + it.getString(1)] = it.getLong(2)
            }
            assertEquals(mapOf("зорбекс/Зорбекс" to t0 + 1_000L, "альфа/Альфа" to t0), changed)
        }
    }

    @Test
    fun `a form given up leaves its row, the word keeps the others`() {
        val store = newStore()
        val c = capitals()
        store.save("ru", LearnedWords(), PersonalModel("ru"), c)
        assertEquals(setOf("Марк", "МАРК"), stored("ru").row("марк")!!.forms.keys)
        c.forget("марк")
        c.noteCapital("марк", "Марк")
        c.noteCapital("марк", "Марк")
        assertTrue(newStore().save("ru", LearnedWords(), PersonalModel("ru"), c))
        assertEquals(mapOf("Марк" to 2), stored("ru").row("марк")!!.forms)
    }

    @Test
    fun `a save that fails gives the changes back, the next one writes them`() {
        val store = newStore()
        val c = capitals()
        store.failingSaves = 1
        assertFalse(store.save("ru", LearnedWords(), PersonalModel("ru"), c))
        assertTrue(c.hasChanges)
        assertTrue(store.save("ru", LearnedWords(), PersonalModel("ru"), c))
        assertEquals(c.snapshot(), stored("ru").snapshot())
    }

    @Test
    fun `a deleted word takes its capitals with it, from the store and from memory, and the Removed list holds it`() {
        val data = data()
        val ru = data.getNow("ru")
        ru.words.add("зорбекс", WordSource.TYPED, 5L)
        fill(ru.capitals)
        ru.capitals.noteCapital("марк", "Марк")
        assertEquals(PersonalData.Edited.SAVED, answer<PersonalData.Edited> { data.editCapitals("ru", { true }, it) }.getOrThrow())
        assertEquals(setOf("зорбекс", "марк"), stored("ru").snapshot().keys)

        val again = data(newStore())
        val loaded = again.getNow("ru")
        var done: PersonalStore.Deleted? = null
        again.deleteWord("ru", "Зорбекс", 9L) { done = it.getOrNull() }
        again.await()
        assertEquals(PersonalStore.Deleted.MADE, done)
        assertNull(loaded.capitals.row("зорбекс"))
        assertNotNull(loaded.capitals.row("марк"))
        assertTrue(loaded.words.isRemoved("зорбекс"))
        assertEquals(setOf("марк"), stored("ru").snapshot().keys)
    }

    @Test
    fun `a deletion that failed puts the capitals back`() {
        // No pending list: a deletion the store cannot make is neither made nor kept.
        val store = PersonalStore(dbFile, File(tmp.root, "aside"), { now }, { lang, what -> text(lang, what) }).also { stores += it }
        val data = data(store)
        val ru = data.getNow("ru")
        fill(ru.capitals)
        store.failingDeletions = 1
        var done: PersonalStore.Deleted? = null
        data.deleteWord("ru", "зорбекс", 9L) { done = it.getOrNull() }
        data.await()
        assertEquals(PersonalStore.Deleted.FAILED, done)
        assertNotNull(ru.capitals.row("зорбекс"))
    }

    @Test
    fun `a deletion still pending is made on the capitals loaded, before anyone sees them`() {
        val first = newStore()
        first.save("ru", LearnedWords(), PersonalModel("ru"), capitals())
        first.failingDeletions = 5 // not made: the line waits in the pending list
        first.deleteWord("ru", "зорбекс", LearnedWords().also { it.forget("зорбекс", 9L) }, PersonalModel("ru"))
        first.close()
        val loaded = newStore().load("ru")!!
        assertNull(loaded.capitals.row("зорбекс"))
        assertNotNull(loaded.capitals.row("марк"))
    }

    @Test
    fun `a deleted name goes on the Removed list as no word, its row is gone from the store and memory (#811)`() {
        val data = data()
        val ru = data.getNow("ru")
        fill(ru.capitals)
        assertEquals(PersonalData.Edited.SAVED, answer<PersonalData.Edited> { data.editCapitals("ru", { true }, it) }.getOrThrow())
        var done: PersonalStore.Deleted? = null
        data.deleteName("ru", "Зорбекс", 9L) { done = it.getOrNull() }
        data.await()
        assertEquals(PersonalStore.Deleted.MADE, done)
        assertNull(ru.capitals.row("зорбекс"))
        assertNotNull(ru.capitals.row("марк"))
        assertTrue(ru.words.isRemoved("зорбекс"))
        assertNull("no learned word", ru.words.get("зорбекс"))
        assertEquals(setOf("марк"), stored("ru").snapshot().keys)
        val read = newStore().load("ru")!!
        assertTrue("the Removed list holds it in the store", read.words.isRemoved("зорбекс"))
        assertNull(read.words.get("зорбекс"))
        // Restoring only lifts the block.
        assertTrue(read.words.restore("зорбекс"))
        assertNull(read.words.get("зорбекс"))
    }

    @Test
    fun `uses made while a name was blocked stay counted over a restart, and Restore takes them off the model, also over the next one (#831)`() {
        val first = data()
        val ru = first.getNow("ru")
        fill(ru.capitals)
        first.deleteName("ru", "Зорбекс", 9L) {}
        first.await()
        // Six uses while the name is on the Removed list: the mark counts them, the model counts them too.
        repeat(6) {
            assertTrue(ru.words.noteBlockedUse("зорбекс"))
            ru.model.learnWord("был", "зорбекс")
        }
        assertEquals(PersonalData.Edited.SAVED, answer<PersonalData.Edited> { first.editWords("ru", { true }, it) }.getOrThrow())
        first.await()
        stores.forEach(PersonalStore::close) // a restart
        val second = data(newStore())
        val again = second.getNow("ru")
        assertEquals("the mark kept the count", 6, again.words.blockedUses("зорбекс"))
        assertEquals(6.0, again.model.wordCount("зорбекс"), 0.0)
        assertEquals(PersonalData.Edited.SAVED, answer<PersonalData.Edited> { second.restoreWord("ru", "зорбекс", it) }.getOrThrow())
        assertEquals("the uses made while blocked weigh nothing", 0.0, again.model.wordCount("зорбекс"), 0.0)
        assertFalse(again.words.isRemoved("зорбекс"))
        assertNull("a name is no word", again.words.get("зорбекс"))
        second.await()
        stores.forEach(PersonalStore::close) // and another one
        val third = data(newStore()).getNow("ru")
        assertEquals(0.0, third.model.wordCount("зорбекс"), 0.0)
        assertFalse(third.words.isRemoved("зорбекс"))
        assertNull(third.words.get("зорбекс"))
    }

    @Test
    fun `the process dying right after Delete of a name changes nothing, the line is pending first and made at the next start (#811)`() {
        val first = newStore()
        first.save("ru", LearnedWords(), PersonalModel("ru"), capitals())
        first.failingDeletions = 5 // the store does not get to make it: the line waits in the pending list
        val words = LearnedWords().also { it.removeName("зорбекс", 9L) }
        assertEquals(PersonalStore.Deleted.PENDING, first.deleteName("ru", "зорбекс", words, PersonalModel("ru")))
        // Version 3: the builds since #736 read version 2, drop an action they do not know, and would lose the deletion.
        assertTrue(pendingFile.readText().startsWith("3\tname\tru\tзорбекс\t"))
        first.close() // the process is gone
        val loaded = newStore().load("ru")!!
        assertNull(loaded.capitals.row("зорбекс"))
        assertNotNull(loaded.capitals.row("марк"))
        assertTrue("the word is on the Removed list at once", loaded.words.isRemoved("зорбекс"))
        assertNull(loaded.words.get("зорбекс"))
        val later = newStore().load("ru")!!
        assertTrue("and in the store", later.words.isRemoved("зорбекс"))
        assertEquals(setOf("марк"), stored("ru").snapshot().keys)
    }

    @Test
    fun `a deleted name takes the learned word of the other spelling, yo as ye, and blocks both (#811)`() {
        val data = data()
        val ru = data.getNow("ru")
        ru.words.add("королев", WordSource.TYPED, 5L)
        ru.capitals.noteCapital("королёв", "Королёв")
        ru.capitals.noteCapital("королёв", "Королёв", "и")
        assertEquals(PersonalData.Edited.SAVED, answer<PersonalData.Edited> { data.editCapitals("ru", { true }, it) }.getOrThrow())
        var done: PersonalStore.Deleted? = null
        data.deleteName("ru", "королёв", 9L) { done = it.getOrNull() }
        data.await()
        assertEquals(PersonalStore.Deleted.MADE, done)
        assertNull("the learned word is gone from memory too", ru.words.get("королев"))
        assertTrue(ru.words.isRemoved("королев"))
        assertTrue(ru.words.isRemoved("королёв"))
        val read = newStore().load("ru")!!
        assertNull("and from the store, which is where the next start reads it", read.words.get("королев"))
        assertTrue(read.words.isRemoved("королев"))
        assertTrue(read.words.isRemoved("королёв"))
    }

    @Test
    fun `a word learned while the page was open is deleted by Delete of its name, and a failure puts it back (#811)`() {
        val data = data()
        val ru = data.getNow("ru")
        ru.words.add("зорблат", WordSource.TYPED, 5L)
        ru.capitals.noteCapital("зорблат", "Зорблат")
        var done: PersonalStore.Deleted? = null
        data.deleteName("ru", "зорблат", 9L) { done = it.getOrNull() }
        data.await()
        assertEquals(PersonalStore.Deleted.MADE, done)
        assertNull(ru.words.get("зорблат"))
        assertTrue(ru.words.isRemoved("зорблат"))
        assertNull(newStore().load("ru")!!.words.get("зорблат"))

        val store = PersonalStore(File(tmp.root, "databases/second.db"), File(tmp.root, "aside2"), { now }, { lang, what -> text(lang, what) }).also { stores += it }
        val second = data(store)
        val loaded = second.getNow("en")
        loaded.words.add("zorblat", WordSource.TYPED, 5L)
        loaded.capitals.noteCapital("zorblat", "Zorblat")
        store.failingDeletions = 1
        second.deleteName("en", "zorblat", 9L) { done = it.getOrNull() }
        second.await()
        assertEquals(PersonalStore.Deleted.FAILED, done)
        assertNotNull("the learned word is back", loaded.words.get("zorblat"))
        assertFalse(loaded.words.isRemoved("zorblat"))
        assertNotNull(loaded.capitals.row("zorblat"))
    }

    @Test
    fun `without a dictionary only the rows and the mark go, the counts stay, also when the line is made at the next start (#811)`() {
        val first = newStore()
        val model = PersonalModel("ru").also { m -> repeat(12) { m.learnWord(null, "марк") } }
        val counted = model.wordCount("марк")
        assertTrue(counted > 0.0)
        first.save("ru", LearnedWords(), model, capitals())
        first.failingDeletions = 5 // the line waits in the pending list
        val words = LearnedWords().also { it.forgetName("марк", listOf("марк"), 9L) }
        assertEquals(PersonalStore.Deleted.PENDING, first.deleteName("ru", "марк", words, model, withCounts = false))
        first.close()
        val loaded = newStore().load("ru")!!
        assertNull(loaded.capitals.row("марк"))
        assertTrue(loaded.words.isRemoved("марк"))
        assertEquals("the counts stayed", counted, loaded.model.wordCount("марк"), 0.0)
        val later = newStore().load("ru")!!
        assertTrue(later.words.isRemoved("марк"))
        assertEquals(counted, later.model.wordCount("марк"), 0.0)
        assertNotNull(later.capitals.row("зорбекс"))
    }

    @Test
    fun `a name deletion that failed puts everything back`() {
        val store = PersonalStore(dbFile, File(tmp.root, "aside"), { now }, { lang, what -> text(lang, what) }).also { stores += it }
        val data = data(store)
        val ru = data.getNow("ru")
        fill(ru.capitals)
        store.failingDeletions = 1
        var done: PersonalStore.Deleted? = null
        data.deleteName("ru", "зорбекс", 9L) { done = it.getOrNull() }
        data.await()
        assertEquals(PersonalStore.Deleted.FAILED, done)
        assertNotNull(ru.capitals.row("зорбекс"))
        assertFalse(ru.words.isRemoved("зорбекс"))
    }

    @Test
    fun `forget all and a language's deletion leave no capitals`() {
        val data = data()
        fill(data.getNow("ru").capitals)
        assertEquals(PersonalData.Edited.SAVED, answer<PersonalData.Edited> { data.editCapitals("ru", { true }, it) }.getOrThrow())
        val forgot = CompletableFuture<Boolean>()
        data.forgetAll { forgot.complete(it) }
        assertTrue(forgot.get(10, TimeUnit.SECONDS))
        assertTrue(stored("ru").snapshot().isEmpty())

        val store = newStore()
        store.save("ru", LearnedWords(), PersonalModel("ru"), capitals())
        store.deleteLanguage("ru")
        assertTrue(stored("ru").snapshot().isEmpty())
    }

    @Test
    fun `a page's change is written at once, no change writes nothing`() {
        val data = data()
        val ru = data.getNow("ru")
        assertEquals(PersonalData.Edited.UNCHANGED, answer<PersonalData.Edited> { data.editCapitals("ru", { false }, it) }.getOrThrow())
        val edited = answer<PersonalData.Edited> { data.editCapitals("ru", { it.noteCapital("зорбекс", "Зорбекс"); true }, it) }
        assertEquals(PersonalData.Edited.SAVED, edited.getOrThrow())
        assertEquals(ru.capitals.snapshot(), stored("ru").snapshot())
    }

    @Test
    fun `the timer's save writes the capitals too`() {
        val data = data()
        fill(data.getNow("ru").capitals)
        data.getNow("ru").capitals.noteCapital("альфа", "Альфа")
        data.saver.saveNow()
        data.await()
        assertEquals(setOf("альфа", "зорбекс", "марк"), stored("ru").snapshot().keys)
    }

    @Test
    fun `a backup takes the capitals as lines of the model's text, also of a language with nothing else`() {
        val data = data()
        fill(data.getNow("ru").capitals)
        data.getNow("en").capitals.noteCapital("zorbex", "Zorbex")
        val (_, models) = data.exportTexts()
        assertEquals(setOf("ru", "en"), models.keys)
        assertEquals(3, models.getValue("ru").lines().count { it.startsWith("k\t") })
        assertTrue(models.getValue("en").startsWith("personal-model v1"))
        assertEquals(LearnedCapitals.parse(models.getValue("ru")), data.getNow("ru").capitals.snapshot())
        // An older app's reader takes the model and skips the lines.
        PersonalModel.load("ru", BufferedReader(StringReader(models.getValue("ru"))))
    }

    @Test
    fun `a restore puts the capitals of the backup in place of every other, and a backup with none empties them`() {
        val source = data()
        fill(source.getNow("ru").capitals)
        val (words, models) = source.exportTexts()

        val plan = BackupContents.plan(BackupData(1, "x", 1L, emptyMap(), words, models))
        assertEquals(3, plan.learned.getValue("ru").lines().count { it.startsWith("k\t") })

        val target = data()
        for (lang in listOf("ru", "he")) {
            val word = if (lang == "ru") "лишнее" else "אבג"
            assertEquals(PersonalData.Edited.SAVED, answer<PersonalData.Edited> { target.editCapitals(lang, { it.noteCapital(word, word.replaceFirstChar(Char::uppercase)); true }, it) }.getOrThrow())
        }
        val parsed = plan.learned.mapValues { (lang, t) -> PersonalModel.load(lang, BufferedReader(StringReader(t))) }
        val capitals = plan.learned.mapValues { (_, t) -> LearnedCapitals().load(LearnedCapitals.parse(t)) }
        assertTrue(target.importAll(emptyMap(), parsed, capitals))
        assertEquals(setOf("зорбекс", "марк"), stored("ru").snapshot().keys)
        assertTrue("a language the backup does not have", stored("he").snapshot().isEmpty())

        // A backup of an older app has no lines: what the phone had is replaced by none.
        val older = data(newStore())
        assertTrue(older.importAll(emptyMap(), parsed, emptyMap()))
        assertTrue(stored("ru").snapshot().isEmpty())
    }

    @Test
    fun `a row idle for eighteen months with few uses is dropped when its language loads, one with five uses or recent stays (#679)`() {
        val month = 30L * 24 * 60 * 60 * 1000
        val old = t0 - 20 * month
        val store = newStore()
        val c = LearnedCapitals { now }
        c.restore("зорбекс", LearnedCapitals.Row(mapOf("Зорбекс" to 3), 3, 0, 0L, 0, old)) // idle, few uses: goes
        c.restore("марк", LearnedCapitals.Row(mapOf("Марк" to 6), 6, 0, 0L, 0, old)) // idle, many uses: stays
        c.restore("альфа", LearnedCapitals.Row(mapOf("Альфа" to 2), 2, 0, 0L, 0, t0 - month)) // recent: stays
        store.save("ru", LearnedWords(), PersonalModel("ru"), c)
        store.close()

        val data = data(newStore())
        val ru = data.getNow("ru")
        assertEquals(setOf("марк", "альфа"), ru.capitals.snapshot().keys)
        // Written with the next save, not only dropped in memory.
        data.saver.saveNow()
        data.await()
        assertEquals(setOf("марк", "альфа"), stored("ru").snapshot().keys)
    }

    @Test
    fun `a word deleted on a page takes its capitals, whatever its case and with yo as ye`() {
        val data = data()
        val ru = data.getNow("ru")
        ru.words.add("ёлка", WordSource.TYPED, 5L)
        ru.capitals.restore("ёлка", LearnedCapitals.Row(mapOf("Ёлка" to 3), 3, 0, 0L, 0, 10L))
        ru.capitals.restore("мама", LearnedCapitals.Row(mapOf("Мама" to 3), 3, 0, 0L, 0, 10L))
        assertEquals(PersonalData.Edited.SAVED, answer<PersonalData.Edited> { data.editCapitals("ru", { true }, it) }.getOrThrow())

        var done: PersonalStore.Deleted? = null
        data.deleteWord("ru", "ЕЛКА", 9L) { done = it.getOrNull() }
        data.await()
        assertEquals(PersonalStore.Deleted.MADE, done)
        assertEquals(setOf("мама"), ru.capitals.snapshot().keys)
        assertEquals(setOf("мама"), stored("ru").snapshot().keys)
    }
}
