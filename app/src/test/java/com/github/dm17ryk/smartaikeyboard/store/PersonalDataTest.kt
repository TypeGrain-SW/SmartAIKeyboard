package com.github.dm17ryk.smartaikeyboard.store

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.MergedManifest
import com.github.dm17ryk.smartaikeyboard.TypegrainApp
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.ime.CorrectorRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * The process's one owner of the personal data (#736): the language asked for is taken in and handed
 * over before the others' text files are touched, the model before the words, the same objects every
 * time; nothing opens before the unlock; never in the `:llm` process.
 */
@RunWith(RobolectricTestRunner::class)
class PersonalDataTest {
    @get:Rule val tmp = TemporaryFolder()

    private val filesDir by lazy { File(tmp.root, "files") }
    private val dbFile by lazy { File(tmp.root, "databases/${PersonalStore.NAME}") }
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private val stores = ArrayList<PersonalStore>()

    @After
    fun tearDown() {
        executor.shutdownNow()
        stores.forEach(PersonalStore::close)
        MainProcess.nameForTest = null
    }

    private fun text(lang: String, what: String) = PersonalData.textFileOf(filesDir, lang, what)

    private fun write(lang: String, what: String, text: String) =
        text(lang, what).apply { parentFile!!.mkdirs(); writeText(text) }

    private val pendingFile by lazy { File(tmp.root, "pending.txt") }

    private fun newStore() = PersonalStore(dbFile, File(tmp.root, "aside"), { 1_000L }, { lang, what -> text(lang, what) }, pendingFile)
        .also { stores += it }

    private fun data(unlocked: () -> Boolean = { true }, store: PersonalStore = newStore()): PersonalData =
        PersonalData(store, ::text, { PersonalData.textLanguagesIn(filesDir) }, executor, unlocked, textDirs = PersonalData.textDirsIn(filesDir))

    private fun PersonalData.getNow(lang: String, onReady: (PersonalStore.Loaded) -> Unit = {}): PersonalStore.Loaded {
        var got: PersonalStore.Loaded? = null
        val done = CountDownLatch(1)
        get(lang) {
            got = it.getOrThrow()
            onReady(got!!)
            done.countDown()
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        return got!!
    }

    /** What a task of the owner answers, waited for (never for ever). */
    private fun <T> answer(ask: ((Result<T>) -> Unit) -> Unit): Result<T> {
        val got = CompletableFuture<Result<T>>()
        ask { got.complete(it) }
        return got.get(10, TimeUnit.SECONDS)
    }

    /** The words of [lang] as a store opened anew over the same files finds them. */
    private fun storedWords(lang: String): LearnedWords? {
        stores.forEach(PersonalStore::close)
        return newStore().loadWords(lang)
    }

    private fun wordsFile(vararg words: String) = "learned-words v1\n" + words.joinToString("") { "w\t$it\ttyped\t2\t10\t10\t0\n" }

    @Test
    fun `the language asked for is handed over before the other languages' files are taken in`() {
        for (lang in listOf("ru", "en", "he")) {
            write(lang, PersonalStore.WORDS, wordsFile("слово$lang"))
            write(lang, PersonalStore.MODEL, "personal-model v1\nw\tслово$lang\t2.0\n")
        }
        val data = data()
        var othersThere = false
        val ru = data.getNow("ru") { othersThere = text("en", PersonalStore.WORDS).exists() && text("he", PersonalStore.MODEL).exists() }
        assertTrue("the others wait until ru is handed over", othersThere)
        assertFalse(text("ru", PersonalStore.WORDS).exists())
        assertFalse(text("ru", PersonalStore.MODEL).exists())
        assertEquals(listOf("словоru"), ru.words.entries().map { it.word })

        data.await()
        for (lang in listOf("en", "he")) {
            assertFalse(lang, text(lang, PersonalStore.WORDS).exists())
            assertFalse(lang, text(lang, PersonalStore.MODEL).exists())
        }
        assertEquals(listOf("словоen"), data.getNow("en").words.entries().map { it.word })
        assertEquals(2.0, data.getNow("he").model.wordCount("словоhe"), 0.0)
    }

    @Test
    fun `the old word list takes its counts from the model moved before it`() {
        write("ru", PersonalStore.MODEL, "personal-model v1\nw\tкот\t5.0\n")
        write("ru", PersonalStore.WORDS, "кот\nпёс\n")
        val words = data().getNow("ru").words
        assertEquals(5, words.get("кот")!!.count)
        assertEquals(1, words.get("пёс")!!.count)
        assertEquals(WordSource.UNKNOWN, words.get("кот")!!.source)
    }

    /**
     * A word of an old list keeps its source through the first move: learned earlier, so a known
     * misspelling among them is put right (#753). Insisted on, the source is saved through the owner like
     * every other change, and a new corrector built from the store keeps the word as typed.
     */
    @Test
    fun `a word's source survives the first move, and an insisted one is saved through the owner`() {
        write("ru", PersonalStore.WORDS, "сдесь\n")
        write("en", PersonalStore.WORDS, "learned-words v1\nw\tadress\tunknown\t2\t10\t10\t0\n")
        val data = data()
        val ru = data.getNow("ru")
        assertEquals(WordSource.UNKNOWN, ru.words.get("сдесь")!!.source)
        assertEquals(WordSource.UNKNOWN, data.getNow("en").words.get("adress")!!.source)
        assertTrue(ru.words.insist("сдесь", WordSource.HAND, 2_000L, inUse = true))
        data.changed()
        data.saver.saveNow()
        data.await()

        val storedRu = storedWords("ru")!!.get("сдесь")!!
        val storedEn = newStore().loadWords("en")!!.get("adress")!!
        assertEquals(WordSource.HAND, storedRu.source)
        assertEquals("the use is counted", 2, storedRu.count)
        assertEquals("still learned earlier after the first move", WordSource.UNKNOWN, storedEn.source)

        val russian = TestData.corrector("ru").apply { addUserWord(storedRu.word, CorrectorRepository.restoredSource(storedRu)) }
        assertNull(russian.correct("сдесь", "я").autoCorrection)
        val english = TestData.corrector("en").apply { addUserWord(storedEn.word, CorrectorRepository.restoredSource(storedEn)) }
        assertEquals("address", english.correct("adress", "my").autoCorrection)
    }

    @Test
    fun `a language is the same objects every time, and its changes are saved`() {
        val data = data()
        val first = data.getNow("ru")
        assertSame(first, data.getNow("ru"))
        first.words.add("новое", WordSource.TYPED, 5L)
        data.saver.saveNow()
        data.await()
        stores.first().close()
        assertTrue("новое" in stores.first().loadWords("ru")!!)
    }

    @Test
    fun `nothing is opened before the unlock, and what was asked for runs after it`() {
        write("ru", PersonalStore.WORDS, wordsFile("слово"))
        var open = false
        val data = data(unlocked = { open })
        var handed = false
        data.get("ru") { handed = true }
        data.await()
        assertFalse(handed)
        assertFalse("no database made while the storage is locked", dbFile.exists())
        assertTrue(text("ru", PersonalStore.WORDS).exists())

        open = true
        data.onUnlocked()
        data.await()
        assertTrue(handed)
        assertFalse(text("ru", PersonalStore.WORDS).exists())
    }

    @Test
    fun `a text file that cannot be read blocks nothing, is never deleted, and is counted in the log`() {
        write("ru", PersonalStore.WORDS, wordsFile("слово"))
        // The model file of "en" cannot be read: a folder stands where the file is, taken for a file.
        val stuckPath = text("en", PersonalStore.MODEL).apply { mkdirs() }.also { it.resolve("x").writeText("") }.path
        val unreadable = object : File(stuckPath) {
            override fun isFile() = true
            override fun exists() = true
        }
        val textOf = { lang: String, what: String -> if (lang == "en" && what == PersonalStore.MODEL) unreadable else text(lang, what) }
        val store = PersonalStore(dbFile, File(tmp.root, "aside"), { 1_000L }, textOf, File(tmp.root, "pending.txt"))
        stores += store
        val data = PersonalData(store, textOf, { PersonalData.textLanguagesIn(filesDir) + "en" }, executor) { 1_000L }
        ShadowLog.clear()
        assertEquals(listOf("слово"), data.getNow("ru").words.entries().map { it.word })
        data.await()
        val logged = ShadowLog.getLogs().joinToString("\n") { it.msg }
        assertTrue(logged, logged.contains("1 text files not taken in: kept"))
        assertFalse(logged, logged.contains("слово"))
        assertTrue("never deleted", File(stuckPath).isDirectory)

        // Deletions and saves of its language go on.
        val en = data.getNow("en")
        en.words.add("кот", WordSource.TYPED, 5L)
        var edited: PersonalData.Edited? = null
        data.editWords("en", { it.add("пёс", WordSource.HAND, 6L); true }) { edited = it.getOrNull() }
        var deleted: PersonalStore.Deleted? = null
        data.deleteWord("en", "кот", 7L) { deleted = it.getOrNull() }
        data.await()
        assertEquals(PersonalData.Edited.SAVED, edited)
        assertEquals(PersonalStore.Deleted.MADE, deleted)
        stores.first().close()
        val stored = PersonalStore(dbFile, File(tmp.root, "aside"), { 1_000L }).also { stores += it }.loadWords("en")!!
        assertTrue("пёс" in stored)
        assertTrue(stored.isRemoved("кот"))
    }

    @Test
    fun `a table past its cap is pruned on the owner's thread, not in the learn call (#733)`() {
        write("ru", PersonalStore.MODEL, "personal-model v1\n" + (0 until 20_000).joinToString("") { "w\tw$it\t1.0\n" })
        val data = data()
        val model = data.getNow("ru").model
        assertTrue("the owner takes the pass", model.pruneLater != null)
        model.learnWord(null, "новое")
        data.await()
        assertEquals(1.0, model.wordCount("новое"), 0.0)
        assertEquals(18_000, StringBuilder().also(model::save).lines().count { it.startsWith("w\t") })
    }

    @Test
    fun `a deletion neither made nor kept puts the word back in the words`() {
        // The pending list cannot be written (a file stands where its folder should), and the store fails the deletion.
        val blocked = File(tmp.root, "a-file").apply { writeText("") }
        val store = PersonalStore(dbFile, File(tmp.root, "aside"), { 1_000L }, { lang, what -> text(lang, what) }, File(blocked, "pending.txt"))
        stores += store
        val data = PersonalData(store, ::text, { PersonalData.textLanguagesIn(filesDir) }, executor, { true }) { 1_000L }
        val ru = data.getNow("ru")
        ru.words.add("ещё", WordSource.TYPED, 5L)
        ru.words.add("еще", WordSource.TYPED, 6L)
        ru.model.apply {
            learnWord(null, "ещё")
            learnWord("уже", "ещё")
            learnFix("исчо", "ещё")
            learnPhrase("ещё раз")
            learnKeptOverCorrection("ещё")
        }
        val before = modelText(ru.model)
        store.failingDeletions = 1
        var deleted: PersonalStore.Deleted? = null
        data.deleteWord("ru", "ещё", 7L) { deleted = it.getOrNull() }
        data.await()
        assertEquals(PersonalStore.Deleted.FAILED, deleted)
        assertTrue("both forms are back", "ещё" in ru.words && "еще" in ru.words)
        assertFalse(ru.words.isRemoved("ещё") || ru.words.isRemoved("еще"))
        assertEquals("the model's counts are back, the letter confusions with them", before, modelText(ru.model))

        // And the next save writes them back: no row of it is lost without a deletion recorded.
        data.saver.saveNow()
        data.await()
        assertEquals(before, modelText(newStore().loadModel("ru")!!))
    }

    private fun modelText(model: com.github.dm17ryk.smartaikeyboard.engine.PersonalModel) =
        model.entries().map { "${it.tag}\t${it.key}\t${it.values.joinToString(",")}" }.sorted().joinToString("\n")

    @Test
    fun `a language the store fails to read is never handed over empty, never saved over, and read again`() {
        val first = data()
        first.getNow("ru").words.add("слово", WordSource.TYPED, 5L)
        first.saver.saveNow()
        first.await()

        // A new start: the first read fails (an I/O error, the store still usable).
        val store = newStore()
        val data = data(store = store)
        store.failingReads = 1
        val failed = answer<PersonalStore.Loaded> { data.get("ru", it) }
        assertTrue(failed.exceptionOrNull() is PersonalData.Unreadable)
        assertEquals(null, data.loadedOrNull("ru"))
        // Nothing empty is saved over the rows, by any path: the timer or a hide, a page, a deletion.
        data.changed()
        data.saver.saveNow()
        store.failingReads = 2
        assertTrue(answer<PersonalData.Edited> { data.editWords("ru", { w -> w.add("другое", WordSource.HAND, 6L) }, it) }.isFailure)
        assertTrue(answer<PersonalStore.Deleted> { data.deleteWord("ru", "слово", 7L, it) }.isFailure)
        data.await()
        assertEquals(listOf("слово"), storedWords("ru")!!.entries().map { it.word })

        // The next ask reads it again, whole.
        assertEquals(listOf("слово"), data.getNow("ru").words.entries().map { it.word })
    }

    @Test
    fun `the pages hear an error, never loading for ever, when the store or one language cannot be read`() {
        val store = newStore()
        val data = data(store = store)
        store.failingReads = 1 // the languages stored
        assertTrue(answer<Map<String, LearnedWords>> { data.allWords(listOf("en"), it) }.exceptionOrNull() is PersonalData.Unreadable)
        store.failingReads = 1 // the words of "en"
        assertTrue(answer<Map<String, LearnedWords>> { data.allWords(listOf("en"), it) }.exceptionOrNull() is PersonalData.Unreadable)
        assertTrue(answer<Map<String, LearnedWords>> { data.allWords(listOf("en"), it) }.isSuccess)
    }

    @Test
    fun `a task that throws anything answers with it, and the keyboard's wait ends`() {
        val data = PersonalData(newStore(), ::text, { throw IllegalStateException("broken listing") }, executor)
        val waited = CompletableFuture.supplyAsync { runCatching { data.getBlocking("en") } }.get(10, TimeUnit.SECONDS)
        assertTrue(waited.exceptionOrNull() is IllegalStateException)
        val worked = answer<Int> { data.with("en", { error("a page's work failed") }, it) }
        assertTrue(worked.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun `a backup fails loudly when the store, or one language, cannot be read, or a text file is left`() {
        val first = data()
        first.getNow("ru").words.add("слово", WordSource.TYPED, 5L)
        first.getNow("en").words.add("word", WordSource.TYPED, 5L)
        first.saver.saveNow()
        first.await()

        val store = newStore()
        val data = data(store = store)
        store.failingReads = 1 // the languages stored
        assertThrows(PersonalData.Unreadable::class.java) { data.exportTexts() }
        store.failingLanguage = "ru" // the languages are read, one of them is not
        assertThrows(PersonalData.Unreadable::class.java) { data.exportTexts() }
        store.failingLanguage = null
        store.failingSaves = 1
        data.getNow("ru").words.add("новое", WordSource.TYPED, 6L)
        assertThrows(java.io.IOException::class.java) { data.exportTexts() }
        assertEquals(setOf("en", "ru"), data.exportTexts().first.keys)

        // A text file that could not be taken in: its words would be missing from the backup.
        val stuck = text("he", PersonalStore.WORDS).apply { mkdirs() }.also { it.resolve("x").writeText("") }
        val unreadable = object : File(stuck.path) {
            override fun isFile() = true
            override fun exists() = true
        }
        val textOf = { lang: String, what: String -> if (lang == "he" && what == PersonalStore.WORDS) unreadable else text(lang, what) }
        val withFile = PersonalData(newStore(), textOf, { setOf("he") }, executor)
        assertThrows(java.io.IOException::class.java) { withFile.exportTexts() }
    }

    @Test
    fun `a backup refuses while the store cannot be used this run, also as the first thing a cold owner does (#751)`() {
        dbFile.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { it.version = 99 }
        // Cold: nothing opened the store before the backup, which finds it cannot be used.
        assertThrows(java.io.IOException::class.java) { data().exportTexts() }
        assertThrows(java.io.IOException::class.java) { data().exportTexts(keepLeft = true) }
        val warm = data()
        warm.getNow("ru")
        assertThrows(java.io.IOException::class.java) { warm.exportTexts() }
    }

    @Test
    fun `a backup takes a text file left in once there is room - the keyboard's language saved, merged and let go (#751)`() {
        // The first start, the disk nearly full: the safety copy cannot be kept (a file stands where the
        // folder of the words' copy goes, in a copy made now, so its time does not expire it), so the words
        // file is not taken in, and the language loads all the same.
        val copyDir = File(tmp.root, "copy")
        val blocker = File(copyDir, PersonalStore.WORDS).apply { parentFile!!.mkdirs(); writeText("in the way") }
        File(copyDir, "made-at").writeText("1000")
        val store = PersonalStore(dbFile, File(tmp.root, "aside"), { 1_000L }, { lang, what -> text(lang, what) }, pendingFile, copyDir)
            .also { stores += it }
        val file = write("ru", PersonalStore.WORDS, "learned-words v1\nw\tфайл\ttyped\t2\t10\t10\t0\nw\tоба\ttyped\t2\t10\t10\t0\n")
        var letGo = 0
        val data = PersonalData(store, ::text, { PersonalData.textLanguagesIn(filesDir) }, executor, letGoOf = { letGo++ })
        val held = data.getNow("ru")
        assertTrue(file.exists())
        held.words.add("до", WordSource.TYPED, 20L)
        held.words.add("оба", WordSource.TYPED, 20L, count = 3)

        // Still no room: the backup fails loudly, and the keyboard keeps its objects.
        assertThrows(java.io.IOException::class.java) { data.exportTexts() }
        assertTrue(file.exists())
        assertSame(held, data.loadedOrNull("ru"))
        assertEquals(0, letGo)

        // Room again, but the save of what the keyboard learned fails: nothing is taken in, nothing let go.
        assertTrue(blocker.delete())
        held.words.add("ещё", WordSource.TYPED, 21L)
        store.failingSaves = 1
        assertThrows(java.io.IOException::class.java) { data.exportTexts() }
        assertTrue(file.exists())
        assertSame(held, data.loadedOrNull("ru"))
        assertEquals(0, letGo)

        // The backup now: what was learned and what the file held, each once, the counts of a word in both added.
        val backed = LearnedWords.parse(data.exportTexts().first.getValue("ru"))
        assertEquals(listOf("до", "ещё", "оба", "файл"), backed.entries().map { it.word }.sorted())
        assertEquals(5, backed.get("оба")!!.count)
        assertFalse(file.exists())
        assertEquals("the keyboard is told to read the language anew", 1, letGo)
        val fresh = data.getNow("ru")
        assertNotSame("the objects held are let go", held, fresh)
        assertEquals(5, fresh.words.get("оба")!!.count)
        // A save the keyboard makes with the objects it still holds never reaches the store.
        held.words.add("поздно", WordSource.TYPED, 30L)
        data.saver.saveNow()
        data.await()
        assertFalse("поздно" in storedWords("ru")!!)
    }

    @Test
    fun `a backup with no text file left of its languages never costs the keyboard its objects (#751)`() {
        var letGo = 0
        val data = PersonalData(newStore(), ::text, { PersonalData.textLanguagesIn(filesDir) }, executor, letGoOf = { letGo++ })
        val en = data.getNow("en")
        en.words.add("word", WordSource.TYPED, 5L)
        data.await()
        // A file of a language the keyboard does not hold: taken in, the keyboard's language untouched.
        val ru = write("ru", PersonalStore.WORDS, wordsFile("слово"))
        assertEquals(setOf("en", "ru"), data.exportTexts().first.keys)
        assertFalse(ru.exists())
        assertSame(en, data.loadedOrNull("en"))
        assertSame(en, data.getNow("en"))
        assertEquals(0, letGo)
    }

    @Test
    fun `a language let go before a later one fails is still told to the keyboard, and what it learns then is stored (#751)`() {
        var letGo = 0
        val store = newStore()
        val data = PersonalData(store, ::text, { PersonalData.textLanguagesIn(filesDir) }, executor, letGoOf = { letGo++ })
        val en = data.getNow("en")
        val ru = data.getNow("ru")
        // Files of both, written after the keyboard loaded them (an older build ran in between).
        write("en", PersonalStore.WORDS, wordsFile("file"))
        write("ru", PersonalStore.WORDS, wordsFile("файл"))
        ru.words.add("своё", WordSource.TYPED, 5L)
        store.failingSaves = 1 // en has nothing to save and is merged; the save of ru fails
        assertThrows(java.io.IOException::class.java) { data.exportTexts() }
        assertEquals("told about en, though ru failed", 1, letGo)
        assertSame("ru is kept", ru, data.loadedOrNull("ru"))

        // The keyboard reads en anew: what it learns into the new objects is stored.
        val fresh = data.getNow("en")
        assertNotSame(en, fresh)
        assertTrue("file" in fresh.words)
        fresh.words.add("after", WordSource.TYPED, 6L)
        data.saver.saveNow()
        data.await()
        assertTrue("after" in storedWords("en")!!)
    }

    @Test
    fun `a call that waits for the owner, made from a task's answer, runs at once (#751)`() {
        val data = data()
        val got = CompletableFuture<Set<String>>()
        data.get("en") { r ->
            r.getOrThrow().words.add("word", WordSource.TYPED, 5L)
            got.complete(data.exportTexts().first.keys)
        }
        assertEquals(setOf("en"), got.get(10, TimeUnit.SECONDS))
    }

    @Test
    fun `a text file Forget all cannot delete is never taken in, and what is learned after it stays (#751)`() {
        val real = write("ru", PersonalStore.WORDS, wordsFile("забытое"))
        // The file can be read but not deleted (as when its folder is read-only).
        val stuck = object : File(real.path) {
            override fun delete() = false
        }
        val textOf = { lang: String, what: String -> if (lang == "ru" && what == PersonalStore.WORDS) stuck else text(lang, what) }
        fun start(): PersonalData {
            val store = PersonalStore(dbFile, File(tmp.root, "aside"), { 1_000L }, textOf, pendingFile).also { stores += it }
            return PersonalData(store, textOf, { setOf("ru") }, executor)
        }
        val first = start()
        assertEquals(listOf("забытое"), first.getNow("ru").words.entries().map { it.word }) // moved in; the file stays
        first.getNow("en").words.add("старое", WordSource.TYPED, 5L)
        first.saver.saveNow()
        assertFalse("not all of it could be deleted", answer<Boolean> { r -> first.forgetAll { r(Result.success(it)) } }.getOrThrow())
        assertTrue(real.exists())
        first.getNow("en").words.add("после", WordSource.TYPED, 6L)
        first.saver.saveNow()
        first.await()
        stores.forEach(PersonalStore::close)
        stores.clear()

        // The next starts: no forget all again, the file never read in.
        repeat(2) {
            val next = start()
            assertEquals(listOf("после"), next.getNow("en").words.entries().map { it.word })
            assertEquals(0, next.getNow("ru").words.size)
            next.await()
            assertFalse(newStore().let { s -> s.forgetAllPending().also { s.close() } })
            stores.forEach(PersonalStore::close)
            stores.clear()
        }
    }

    @Test
    fun `a text file a restore cannot delete is never taken in over the restored words (#751)`() {
        val real = write("ru", PersonalStore.WORDS, wordsFile("старое"))
        val stuck = object : File(real.path) {
            override fun delete() = false
        }
        val textOf = { lang: String, what: String -> if (lang == "ru" && what == PersonalStore.WORDS) stuck else text(lang, what) }
        fun start(): PersonalData {
            val store = PersonalStore(dbFile, File(tmp.root, "aside"), { 1_000L }, textOf, pendingFile).also { stores += it }
            return PersonalData(store, textOf, { setOf("ru") }, executor)
        }
        val first = start()
        val backup = LearnedWords().apply { add("restored", WordSource.TYPED, 5L) }
        assertTrue(first.importAll(mapOf("en" to backup), emptyMap(), emptyMap()))
        first.deleteTextsLeft() // the restore is written whole
        assertTrue("it could not be deleted", real.exists())
        first.await()
        stores.forEach(PersonalStore::close)
        stores.clear()

        val next = start()
        assertEquals("never merged into the restored words", 0, next.getNow("ru").words.size)
        assertEquals(listOf("restored"), next.getNow("en").words.entries().map { it.word })
    }

    @Test
    fun `a page's change the store could not write says so, and the timer writes it`() {
        val store = newStore()
        val data = data(store = store)
        data.getNow("en")
        store.failingSaves = 1
        assertEquals(PersonalData.Edited.NOT_SAVED, answer<PersonalData.Edited> { data.editWords("en", { w -> w.add("quokka", WordSource.HAND, 6L) }, it) }.getOrThrow())
        assertEquals(PersonalData.Edited.UNCHANGED, answer<PersonalData.Edited> { data.editWords("en", { false }, it) }.getOrThrow())
        data.saver.saveNow()
        data.await()
        assertTrue("quokka" in storedWords("en")!!)
    }

    @Test
    fun `a call that waits for the owner, made from inside its task, runs at once`() {
        val data = data()
        data.getNow("en").words.add("word", WordSource.TYPED, 5L)
        val exported = answer<Set<String>> { data.with("en", { data.exportTexts().first.keys }, it) }
        assertEquals(setOf("en"), exported.getOrThrow())
    }

    @Test
    fun `Forget all deletes the temporary files beside the text files too`() {
        write("en", PersonalStore.WORDS, wordsFile("word"))
        val leftovers = listOf("userdict/en.txt.tmp", "personal/en.tmp", "userdict/de.restore.tmp", "personal/en.restore.tmp")
            .map { File(filesDir, it).apply { parentFile!!.mkdirs(); writeText("w\tsecret\n") } }
        val data = data()
        assertTrue(answer<Boolean> { r -> data.forgetAll { r(Result.success(it)) } }.getOrThrow())
        assertEquals(emptyList<File>(), leftovers.filter { it.exists() })
        assertFalse(text("en", PersonalStore.WORDS).exists())
    }

    @Test
    fun `a save the keyboard queued before Forget all with the old objects writes nothing`() {
        val data = data()
        val old = data.getNow("en")
        old.words.add("before", WordSource.TYPED, 5L)
        data.saver.saveNow()
        data.await()
        old.words.add("queued", WordSource.TYPED, 6L)
        data.changed() // on the timer
        assertTrue(answer<Boolean> { r -> data.forgetAll { r(Result.success(it)) } }.getOrThrow())
        old.words.add("after", WordSource.TYPED, 7L)
        data.changed()
        data.saver.saveNow()
        data.await()
        assertEquals(0, storedWords("en")!!.size)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `Forget all killed at any step is made again at the next start, its line last`() {
        for (step in PersonalData.ForgetStep.values()) {
            stores.forEach(PersonalStore::close)
            stores.clear()
            tmp.root.listFiles().orEmpty().forEach { it.deleteRecursively() }
            val first = data()
            first.getNow("en").words.add("word", WordSource.TYPED, 5L)
            first.saver.saveNow()
            first.await()
            write("ru", PersonalStore.WORDS, wordsFile("слово"))
            val tmpFile = File(filesDir, "personal/ru.tmp").apply { parentFile!!.mkdirs(); writeText("w\tслово\n") }

            first.killForgetAt = step
            assertEquals(step.name, false, answer<Boolean> { r -> first.forgetAll { r(Result.success(it)) } }.getOrThrow())
            // The process dies here: its store goes with it (an open one keeps the database file on Windows).
            stores.forEach(PersonalStore::close)
            stores.clear()
            assertTrue(step.name, newStore().let { s -> s.forgetAllPending().also { s.close() } })

            // The next start: a new owner over the same files makes the forget all again first.
            val next = data()
            assertEquals(step.name, 0, next.getNow("en").words.size)
            assertEquals(step.name, 0, next.getNow("ru").words.size)
            assertFalse(step.name, text("ru", PersonalStore.WORDS).exists())
            assertFalse(step.name, tmpFile.exists())
            assertFalse(step.name, newStore().forgetAllPending())
        }
    }

    @Test
    fun `a store that cannot be used gives empty data, saves nothing and leaves the text files`() {
        val words = write("ru", PersonalStore.WORDS, wordsFile("слово"))
        dbFile.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { it.version = 99 }
        val data = data()
        val ru = data.getNow("ru")
        assertEquals(0, ru.words.size)
        assertFalse(data.saving)
        assertTrue(words.exists())
        // A page's change: the keyboard follows, and the page says nothing will save it (#751).
        assertEquals(PersonalData.Edited.NOT_KEPT, answer<PersonalData.Edited> { data.editWords("ru", { w -> w.add("пока", WordSource.HAND, 6L) }, it) }.getOrThrow())
    }

    @Test
    fun `nothing that opens the personal data runs before the first unlock`() {
        // The keyboard service and the settings pages make the owner: none is direct-boot aware, so the
        // storage is unlocked when they run (the owner still waits for the unlock, above). The one such
        // component is ML Kit's discovery service: metadata only, never started.
        val early = MergedManifest.directBootAware().filterNot { it.endsWith(".MlKitComponentDiscoveryService") }
        assertEquals(emptyList<String>(), early)
    }

    @Test
    fun `the owner belongs to its app - a new app gets its own and the one before is let go (#751)`() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        PersonalData.wipeForTest(app)
        val first = PersonalData.of(app)
        val firstStore = PersonalStore.of(app)
        assertSame(first, PersonalData.of(app))
        // The next test's app, as Robolectric makes one per test: never answered with the last one's words.
        val next = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
        }
        // Learned, not saved yet (the timer has not run): the owner let go saves it first (#751).
        first.getBlocking("en").words.add("unsaved", WordSource.TYPED, 5L)
        val second = PersonalData.of(next)
        assertNotSame(first, second)
        assertTrue("unsaved" in PersonalStore.of(next).loadWords("en")!!)
        assertSame(second, PersonalData.of(next))
        assertNotSame(firstStore, PersonalStore.of(next))
        assertThrows(RejectedExecutionException::class.java) { first.await() }
        PersonalData.wipeForTest(app)
    }

    private companion object {
        /** How often [System.gc] is asked before an app still held counts as kept. */
        const val GC_TRIES = 50
        const val GC_PAUSE_MS = 20L
    }

    /** An earlier test's app, as Robolectric makes one per test. */
    private fun earlierApp(app: Context) = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
    }

    @Test
    fun `a late thread with an ended app that had an owner gets a stopped one - the present owner stays (#780)`() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        PersonalData.wipeForTest(app)
        val earlier = earlierApp(app)
        val old = PersonalData.of(earlier)
        PersonalData.appEnded(earlier) // the earlier test ends
        val present = PersonalData.of(app)
        val presentStore = PersonalStore.of(app)
        // A thread the earlier test left (the corrector's loader) asks with its app.
        val late = CompletableFuture.supplyAsync { PersonalData.of(earlier) }.get(10, TimeUnit.SECONDS)
        present.await() // still running: this test's page holds it
        assertSame(present, PersonalData.of(app))
        assertSame(presentStore, PersonalStore.of(app))
        assertNotSame(present, late)
        assertThrows(RejectedExecutionException::class.java) { late.getBlocking("en") }
        assertThrows(RejectedExecutionException::class.java) { old.await() }
        PersonalData.wipeForTest(app)
    }

    /** An ended app whose owner was let go, made and dropped here: only the returned reference is left. */
    private fun endedAndLetGo(app: Context): java.lang.ref.WeakReference<Context> {
        val earlier = earlierApp(app)
        PersonalData.of(earlier).getBlocking("en")
        PersonalData.appEnded(earlier)
        PersonalData.of(app) // the next app: the earlier one's owner and store are let go
        CompletableFuture.supplyAsync { PersonalData.of(earlier) }.get(10, TimeUnit.SECONDS) // a late caller
        return java.lang.ref.WeakReference(earlier)
    }

    @Test
    fun `an ended app is not kept - nothing of the personal data holds it (#780)`() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        PersonalData.wipeForTest(app)
        val ref = endedAndLetGo(app)
        var tries = 0
        while (ref.get() != null && tries++ < GC_TRIES) {
            System.gc()
            Thread.sleep(GC_PAUSE_MS)
        }
        assertNull("the ended app is collected", ref.get())
        PersonalData.wipeForTest(app)
    }

    @Test
    fun `a late thread with an ended app that had no owner gets one that never ran (#780)`() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        PersonalData.wipeForTest(app)
        val earlier = earlierApp(app)
        PersonalData.appEnded(earlier) // ended before its loader got to the personal data
        val present = PersonalData.of(app)
        val presentStore = PersonalStore.of(app)
        val late = CompletableFuture.supplyAsync { PersonalData.of(earlier) }.get(10, TimeUnit.SECONDS)
        present.await()
        assertSame(present, PersonalData.of(app))
        assertSame(presentStore, PersonalStore.of(app))
        assertNotSame(present, late)
        assertThrows(RejectedExecutionException::class.java) { late.getBlocking("en") }
        assertThrows(RejectedExecutionException::class.java) { late.editWords("en", { true }) {} }
        assertFalse(late.saver.saveNow())
        late.changed() // a word the old keyboard learns late: nothing scheduled, no error
        assertSame(late, PersonalData.of(earlier))
        // With no owner at all (the next test's start), the ended app still makes none.
        PersonalData.resetForTest()
        assertSame(late, PersonalData.of(earlier))
        PersonalData.wipeForTest(app)
    }

    @Test
    fun `the app's end marks it ended - once another app's owner is made, it gets a stopped one (#780)`() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        PersonalData.wipeForTest(app)
        val mine = PersonalData.of(app)
        (app as TypegrainApp).onTerminate()
        assertSame("still the process's one until another app asks", mine, PersonalData.of(app))
        val next = earlierApp(app) // here: the next test's app
        val nextOwner = PersonalData.of(next)
        assertNotSame(mine, nextOwner)
        val late = CompletableFuture.supplyAsync { PersonalData.of(app) }.get(10, TimeUnit.SECONDS)
        assertNotSame(nextOwner, late)
        assertThrows(RejectedExecutionException::class.java) { late.await() }
        nextOwner.await()
        assertSame(nextOwner, PersonalData.of(next))
        PersonalData.resetForTest()
        PersonalData.wipeForTest(next)
    }

    @Test
    fun `the store and the owner refuse to open in the model's process`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        MainProcess.nameForTest = "${context.packageName}:llm"
        assertThrows(IllegalStateException::class.java) { PersonalData.of(context) }
        assertThrows(IllegalStateException::class.java) { PersonalStore.of(context) }
    }

    @Test
    fun `nothing of the model's process refers to the personal data`() {
        val llm = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
            .resolve("com/github/dm17ryk/smartaikeyboard/llm")
        val sources = llm.walk().filter { it.extension == "kt" || it.extension == "java" }.toList()
        assertTrue(sources.isNotEmpty())
        for (f in sources) {
            val text = f.readText()
            assertFalse(f.name, "smartaikeyboard.store" in text)
            assertFalse(f.name, "PersonalData" in text || "PersonalStore" in text)
        }
    }

    @Test
    fun `a deletion neither made nor kept puts the notes of other removed words back too (#750)`() {
        val blocked = File(tmp.root, "a-file").apply { writeText("") } // the pending list cannot be written
        val store = PersonalStore(dbFile, File(tmp.root, "aside"), { 1_000L }, { lang, what -> text(lang, what) }, File(blocked, "pending.txt"))
        stores += store
        val data = PersonalData(store, ::text, { PersonalData.textLanguagesIn(filesDir) }, executor)
        val asked = mapOf<String, (String, (Result<PersonalStore.Deleted>) -> Unit) -> Unit>(
            "ru" to { lang, done -> data.deleteWord(lang, "пёсик", 7L, done) },
            "en" to { lang, done -> data.deleteName(lang, "пёсик", 7L, done = done) },
        )
        for ((lang, delete) in asked) {
            val words = data.getNow(lang).words
            words.add("превед", WordSource.TYPED, 5L)
            words.rename("превед", "пёсик", 6L) // on the Removed list, noted "пёсик"
            store.failingDeletions = 1
            assertEquals(lang, PersonalStore.Deleted.FAILED, answer<PersonalStore.Deleted> { delete(lang, it) }.getOrThrow())
            assertEquals("$lang: still asked for when it was", 6L, words.get("пёсик")?.asked)
            assertEquals(lang, "пёсик", words.removedEntries().single { it.word == "превед" }.note)
        }
        data.saver.saveNow()
        data.await()
        for (lang in asked.keys) {
            assertEquals(lang, "пёсик", newStore().loadWords(lang)!!.removedEntries().single { it.word == "превед" }.note)
        }
    }

    @Test
    fun `an import the store did not take loses nothing learned and not saved yet (#750)`() {
        var letGo = 0
        val store = newStore()
        val data = PersonalData(store, ::text, { PersonalData.textLanguagesIn(filesDir) }, executor, letGoOf = { letGo++ })
        val ru = data.getNow("ru")
        ru.words.add("своё", WordSource.HAND, 5L) // not saved yet
        fun sql(text: String) = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL(text) }
        sql("CREATE TRIGGER refuse BEFORE INSERT ON learned_word BEGIN SELECT RAISE(ABORT, 'injected'); END")
        val backup = LearnedWords().apply { add("backup", WordSource.TYPED, 5L) }
        assertFalse(data.importAll(mapOf("en" to backup), emptyMap(), emptyMap()))
        assertSame("the keyboard's words stay with the owner", ru, data.loadedOrNull("ru"))
        assertEquals("nothing was let go", 0, letGo)

        sql("DROP TRIGGER refuse")
        data.saver.saveNow()
        data.await()
        assertTrue("своё" in storedWords("ru")!!)
    }

    @Test
    fun `a keyboard that cannot be told changes nothing of what the owner's work came to (#750)`() {
        val store = newStore()
        val data = PersonalData(store, ::text, { PersonalData.textLanguagesIn(filesDir) }, executor, letGoOf = { error("not told") })
        data.getNow("en")
        data.getNow("ru").words.add("своё", WordSource.TYPED, 5L)
        write("en", PersonalStore.WORDS, wordsFile("file"))
        write("ru", PersonalStore.WORDS, wordsFile("файл"))
        store.failingSaves = 1 // en is merged and let go; the save of ru fails
        assertThrows("the save's own error", java.io.IOException::class.java) { data.exportTexts() }

        val backup = LearnedWords().apply { add("backup", WordSource.TYPED, 5L) }
        assertTrue("an import that is in is never answered as failed", data.importAll(mapOf("en" to backup), emptyMap(), emptyMap()))
        assertTrue("Forget all goes on to its end", answer<Boolean> { r -> data.forgetAll { r(Result.success(it)) } }.getOrThrow())
        assertFalse(store.forgetAllPending())
    }

    /** The text file of [lang]'s words: never deleted, and not read either, while [stuck] says so. */
    private fun stuckFile(lang: String, unreadable: () -> Boolean, stuck: () -> Boolean = { true }): File {
        val folder = File(tmp.root, "no-file-$lang").apply { mkdirs() } // reading a folder fails
        val real = write(lang, PersonalStore.WORDS, wordsFile("старое"))
        return object : File(real.path) {
            override fun getPath(): String = if (unreadable()) folder.path else real.path
            override fun isFile() = real.isFile
            override fun exists() = real.exists()
            override fun lastModified() = real.lastModified()
            override fun length() = real.length()
            override fun delete() = !stuck() && real.delete()
        }
    }

    /** An owner as a new start makes it, with [files] in place of the words files of their languages. */
    private fun startWith(files: Map<String, File>): PersonalData {
        stores.forEach(PersonalStore::close)
        stores.clear()
        val textOf = { lang: String, what: String -> files[lang]?.takeIf { what == PersonalStore.WORDS } ?: text(lang, what) }
        val store = PersonalStore(dbFile, File(tmp.root, "aside"), { 1_000L }, textOf, pendingFile).also { stores += it }
        return PersonalData(store, textOf, { files.keys }, executor)
    }

    @Test
    fun `a text file that cannot be read does not keep the others of a restore from being known (#750)`() {
        val files = mapOf("he" to stuckFile("he", unreadable = { true }), "ru" to stuckFile("ru", unreadable = { false }))
        val first = startWith(files)
        val backup = LearnedWords().apply { add("restored", WordSource.TYPED, 5L) }
        assertTrue(first.importAll(mapOf("en" to backup), emptyMap(), emptyMap()))
        first.deleteTextsLeft()

        val next = startWith(files)
        assertEquals(listOf("restored"), next.getNow("en").words.entries().map { it.word })
        assertEquals("never merged into the restored words", 0, next.getNow("ru").words.size)
    }

    @Test
    fun `a text file Forget all can neither read nor delete never costs the words learned after it (#750)`() {
        var unreadable = true
        var stuck = true
        val files = mapOf("ru" to stuckFile("ru", { unreadable }, { stuck }))
        val first = startWith(files)
        assertFalse("not all of it could be deleted", answer<Boolean> { r -> first.forgetAll { r(Result.success(it)) } }.getOrThrow())
        first.getNow("en").words.add("after", WordSource.HAND, 6L)
        first.getNow("ru").words.add("после", WordSource.HAND, 6L)
        first.saver.saveNow()
        first.await()

        // The next starts: no forget all again, and a backup is not held up by a file that is to be thrown away.
        repeat(2) {
            val next = startWith(files)
            assertEquals(listOf("after"), next.getNow("en").words.entries().map { it.word })
            assertEquals(listOf("после"), next.getNow("ru").words.entries().map { it.word })
            assertEquals(setOf("en", "ru"), next.exportTexts().first.keys)
        }

        // Read again at last, still not deleted: what was forgotten never comes back. Then it goes.
        unreadable = false
        assertEquals(listOf("после"), startWith(files).getNow("ru").words.entries().map { it.word })
        stuck = false
        assertEquals(listOf("после"), startWith(files).getNow("ru").words.entries().map { it.word })
        assertFalse(files.getValue("ru").exists())
        assertFalse("no note is left", File(tmp.root, PersonalStore.TEXT_NOTES_NAME).exists())
    }

    @Test
    fun `a file Forget all could not read stays thrown away after a restore that was rolled back (#750)`() {
        var unreadable = true
        val files = mapOf("ru" to stuckFile("ru", { unreadable }))
        val first = startWith(files)
        assertFalse(answer<Boolean> { r -> first.forgetAll { r(Result.success(it)) } }.getOrThrow())
        // The restore's import, then the rollback's: the restore is never written whole, so [PersonalData.deleteTextsLeft] never runs.
        repeat(2) { assertTrue(first.importAll(emptyMap(), emptyMap(), emptyMap())) }
        unreadable = false
        assertEquals("what was forgotten never comes back", 0, startWith(files).getNow("ru").words.size)
    }

    @Test
    fun `a text file Forget all could not read is deleted unread once it can be (#750)`() {
        var stuck = true
        val files = mapOf("ru" to stuckFile("ru", { true }, { stuck }))
        val first = startWith(files)
        assertFalse(answer<Boolean> { r -> first.forgetAll { r(Result.success(it)) } }.getOrThrow())
        stuck = false
        assertEquals(0, startWith(files).getNow("ru").words.size)
        assertFalse(files.getValue("ru").exists())
        assertFalse("no note is left", File(tmp.root, PersonalStore.TEXT_NOTES_NAME).exists())
    }

    /** What a build without the store writes for "ru" once the user went back to it: a new file each time. */
    private fun olderBuildWrites(file: File) {
        file.writeText("learned-words v1\nw\tновое\thand\t1\t10\t10\t0\n")
        assertTrue(file.setLastModified(file.lastModified() + 60_000L)) // written later, whatever the disk's clock tells apart
        write("ru", PersonalStore.MODEL, "personal-model v1\nw\tновое\t2.0\n")
    }

    @Test
    fun `files an older build writes after a restore threw an unreadable one away are merged (#750)`() {
        val real = text("ru", PersonalStore.WORDS)
        val first = startWith(mapOf("ru" to stuckFile("ru", { true }, { false })))
        assertTrue(first.importAll(emptyMap(), emptyMap(), emptyMap()))
        first.deleteTextsLeft()
        assertFalse("it could not be read, but deleted", real.exists())

        // Russian is not used again here; an older build learns, and the user comes back.
        olderBuildWrites(real)
        val ru = startWith(mapOf("ru" to real)).getNow("ru")
        assertEquals(listOf("новое"), ru.words.entries().map { it.word })
        assertEquals(2.0, ru.model.wordCount("новое"), 0.0)
    }

    @Test
    fun `a file an older build writes in place of one Forget all could not read or delete is merged (#750)`() {
        val real = text("ru", PersonalStore.WORDS)
        val first = startWith(mapOf("ru" to stuckFile("ru", { true })))
        assertFalse(answer<Boolean> { r -> first.forgetAll { r(Result.success(it)) } }.getOrThrow())
        assertEquals("it stays unread", 0, startWith(mapOf("ru" to stuckAgain(real))).getNow("ru").words.size)

        olderBuildWrites(real)
        val ru = startWith(mapOf("ru" to real)).getNow("ru")
        assertEquals(listOf("новое"), ru.words.entries().map { it.word })
        assertEquals(2.0, ru.model.wordCount("новое"), 0.0)
    }

    /** [real] as it is, still neither read nor deleted. */
    private fun stuckAgain(real: File): File = object : File(real.path) {
        override fun getPath(): String = File(tmp.root, "no-file-ru").path
        override fun isFile() = real.isFile
        override fun exists() = real.exists()
        override fun lastModified() = real.lastModified()
        override fun length() = real.length()
        override fun delete() = false
    }

    @Test
    fun `a word moved here from another language outlives an older file's deletion of it (#750)`() {
        val real = text("ru", PersonalStore.WORDS)
        val old = LearnedWords().apply {
            add("привет", WordSource.TYPED, 100L)
            forget("привет", 150L)
        }
        for ((at, stays) in listOf(200L to true, 120L to false)) {
            stores.forEach(PersonalStore::close)
            tmp.root.listFiles().orEmpty().forEach { it.deleteRecursively() }
            // The file cannot be read at first: the keyboard goes on without it.
            val unread = stuckFile("ru", { true })
            real.writeText(old.toText())
            val first = startWith(mapOf("ru" to unread))
            first.getNow("en").words.add("privet", WordSource.TYPED, 100L)
            assertEquals(PersonalData.Edited.SAVED, answer<PersonalData.Edited> { first.moveWord("en", "privet", "ru", "привет", at, it) }.getOrThrow())
            assertEquals("a backup has the time too", at, LearnedWords.parse(first.exportTexts(keepLeft = true).first.getValue("ru")).get("привет")!!.asked)
            first.await()

            val ru = startWith(mapOf("ru" to real)).getNow("ru").words
            assertFalse("the file was taken in", real.exists())
            assertEquals("moved at $at", stays, "привет" in ru)
            assertEquals("moved at $at", !stays, ru.isRemoved("привет"))
        }
    }
}
