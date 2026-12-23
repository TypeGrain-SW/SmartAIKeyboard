package com.github.dm17ryk.smartaikeyboard.store

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.MergedManifest
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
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

    private fun data(unlocked: () -> Boolean = { true }): PersonalData {
        val store = PersonalStore(dbFile, File(tmp.root, "aside"), { 1_000L }, { lang, what -> text(lang, what) }, File(tmp.root, "pending.txt"))
        stores += store
        return PersonalData(store, ::text, { PersonalData.textLanguagesIn(filesDir) }, executor, unlocked) { 1_000L }
    }

    private fun PersonalData.getNow(lang: String, onReady: (PersonalStore.Loaded) -> Unit = {}): PersonalStore.Loaded {
        var got: PersonalStore.Loaded? = null
        val done = CountDownLatch(1)
        get(lang) {
            onReady(it)
            got = it
            done.countDown()
        }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        return got!!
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
        var edited: Boolean? = null
        data.editWords("en", { it.add("пёс", WordSource.HAND, 6L); true }) { edited = it }
        var deleted: PersonalStore.Deleted? = null
        data.deleteWord("en", "кот", 7L) { deleted = it }
        data.await()
        assertEquals(true, edited)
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
        store.failingDeletions = 1
        var deleted: PersonalStore.Deleted? = null
        data.deleteWord("ru", "ещё", 7L) { deleted = it }
        data.await()
        assertEquals(PersonalStore.Deleted.FAILED, deleted)
        assertTrue("both forms are back", "ещё" in ru.words && "еще" in ru.words)
        assertFalse(ru.words.isRemoved("ещё") || ru.words.isRemoved("еще"))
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
}
