package com.github.dm17ryk.smartaikeyboard.store

import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.BufferedReader
import java.io.File
import java.io.StringReader
import java.util.concurrent.TimeUnit

/**
 * The safety net of the first move (#736): the text files of a language are copied as they were
 * before it, once; the copy keeps the deletion rule (every deletion made on it, no trace of a word
 * deleted), goes after [TextCopy.DAYS] days, at Forget all and with its language.
 */
@RunWith(RobolectricTestRunner::class)
class PersonalStoreTextCopyTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dbFile by lazy { File(tmp.root, "databases/${PersonalStore.NAME}") }
    private val noBackup by lazy { File(tmp.root, "no_backup") }
    private val copyDir by lazy { File(noBackup, PersonalStore.TEXT_COPY_DIR) }
    private val opened = ArrayList<PersonalStore>()
    private var now = 1_000L

    private fun textOf(lang: String, what: String) =
        File(tmp.root, (if (what == PersonalStore.WORDS) "files/userdict/" else "files/personal/") + "$lang.txt")

    private fun copyOf(lang: String, what: String) = File(File(copyDir, what), "$lang.txt")

    private fun store(): PersonalStore = PersonalStore(
        dbFile, File(noBackup, PersonalStore.ASIDE_DIR), { now }, ::textOf,
        File(noBackup, PersonalStore.PENDING_NAME), copyDir,
    ).also { opened += it }

    @After
    fun closeAll() = opened.forEach(PersonalStore::close)

    private val wordsText = LearnedWords().apply {
        add("кот", WordSource.TYPED, 10L, count = 2)
        add("пёс", WordSource.TYPED, 20L)
        add("ёлка", WordSource.TYPED, 30L)
        forget("ёлка", 40L)
    }.toText()

    private val modelText = StringBuilder().also(PersonalModel("ru").apply {
        learnWord(null, "кот")
        learnWord("мой", "кот")
        learnWord(null, "пёс")
    }::save).toString()

    private fun write(what: String, text: String) = textOf("ru", what).apply { parentFile!!.mkdirs(); writeText(text) }

    private fun moveBoth(store: PersonalStore) {
        assertTrue(store.moveModelIn("ru", write(PersonalStore.MODEL, modelText)) { PersonalModel.load("ru", BufferedReader(StringReader(it))) })
        assertTrue(store.moveWordsIn("ru", write(PersonalStore.WORDS, wordsText)) { LearnedWords.parse(it) })
    }

    @Test
    fun `the first move keeps the files as they were, once`() {
        val store = store()
        moveBoth(store)
        assertEquals(wordsText, copyOf("ru", PersonalStore.WORDS).readText())
        assertEquals(modelText, copyOf("ru", PersonalStore.MODEL).readText())
        assertFalse(textOf("ru", PersonalStore.WORDS).exists())

        // A later file (a build without the store) is merged, not copied over the first.
        val later = LearnedWords().apply { add("новое", WordSource.TYPED, 50L) }
        assertTrue(store.moveWordsIn("ru", write(PersonalStore.WORDS, later.toText())) { LearnedWords.parse(it) })
        assertEquals(PersonalStore.Took.MERGED, store.lastTook)
        assertEquals(wordsText, copyOf("ru", PersonalStore.WORDS).readText())
    }

    @Test
    fun `a deleted word leaves no trace in the copy, the other words stay`() {
        val store = store()
        moveBoth(store)
        val loaded = store.load("ru")!!
        loaded.words.forget("кот", 60L)
        loaded.model.forgetWord("кот")
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", loaded.words, loaded.model))
        for (what in listOf(PersonalStore.WORDS, PersonalStore.MODEL)) {
            val copy = copyOf("ru", what).readText()
            assertFalse(what, copy.contains("кот"))
            assertTrue(what, copy.contains("пёс"))
        }
        assertTrue(LearnedWords.parse(copyOf("ru", PersonalStore.WORDS).readText()).isRemoved("ёлка"))

        assertEquals(PersonalStore.Deleted.MADE, store.clearRemoved("ru"))
        assertFalse(copyOf("ru", PersonalStore.WORDS).readText().contains("ёлка"))
    }

    @Test
    fun `a word deleted before the move is made on the copy as on the store`() {
        write(PersonalStore.WORDS, wordsText)
        val store = store()
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "пёс", LearnedWords(), PersonalModel("ru")))
        assertTrue(store.moveWordsIn("ru", textOf("ru", PersonalStore.WORDS)) { LearnedWords.parse(it) })
        val copy = copyOf("ru", PersonalStore.WORDS).readText()
        assertFalse(copy.contains("пёс"))
        assertTrue(copy.contains("кот"))
    }

    @Test
    fun `the old one-word-per-line list is scrubbed too`() {
        val store = store()
        assertTrue(store.moveWordsIn("ru", write(PersonalStore.WORDS, "кот\nпёс\n")) { LearnedWords.parse(it) })
        assertEquals("кот\nпёс\n", copyOf("ru", PersonalStore.WORDS).readText())
        assertEquals(PersonalStore.Deleted.MADE, store.deleteWord("ru", "кот", LearnedWords(), PersonalModel("ru")))
        val copy = copyOf("ru", PersonalStore.WORDS).readText()
        assertFalse(copy.contains("кот"))
        assertTrue("пёс" in LearnedWords.parse(copy))
    }

    @Test
    fun `the copy goes after its days, at Forget all and with its language`() {
        var store = store()
        moveBoth(store)
        now += TimeUnit.DAYS.toMillis(TextCopy.DAYS) - 1
        store.load("ru")
        assertTrue("kept within its days", copyDir.exists())
        now += 1
        store.load("ru")
        assertFalse("gone after them", copyDir.exists())

        store.close()
        dbFile.parentFile!!.deleteRecursively()
        now = 1_000L
        store = store()
        moveBoth(store)
        assertEquals(PersonalStore.Deleted.MADE, store.deleteLanguage("ru"))
        assertFalse(copyOf("ru", PersonalStore.WORDS).exists())
        assertFalse(copyOf("ru", PersonalStore.MODEL).exists())

        store.close()
        dbFile.parentFile!!.deleteRecursively()
        store = store()
        moveBoth(store)
        assertTrue(store.deleteAll())
        assertFalse(copyDir.exists())
    }

    @Test
    fun `a copy made at a time ahead of now goes at once, never outliving its days`() {
        now = TimeUnit.DAYS.toMillis(30)
        val store = store()
        moveBoth(store)
        now = TimeUnit.DAYS.toMillis(30) - 1 // the clock set back: the copy's time lies ahead
        store.load("ru")
        assertFalse(copyDir.exists())
    }

    @Test
    fun `an import deletes the copy - the pending deletions it drops are never made on it`() {
        val store = store()
        moveBoth(store)
        assertTrue(copyDir.exists())
        assertTrue(store.replaceAll(mapOf("ru" to LearnedWords()), emptyMap(), emptyMap()))
        assertFalse(copyDir.exists())
    }

    @Test
    fun `a file whose copy cannot be kept is not moved, and is at the next try`() {
        noBackup.mkdirs()
        copyDir.writeText("") // a file takes the folder's name: nothing can be kept in it
        val store = store()
        val words = write(PersonalStore.WORDS, wordsText)
        assertFalse(store.moveWordsIn("ru", words) { LearnedWords.parse(it) })
        assertTrue("the file stays", words.exists())
        assertEquals(PersonalStore.Took.NOTHING, store.lastTook)

        copyDir.delete()
        assertTrue(store.moveWordsIn("ru", words) { LearnedWords.parse(it) })
        assertEquals(PersonalStore.Took.MOVED, store.lastTook)
        assertEquals(wordsText, copyOf("ru", PersonalStore.WORDS).readText())
    }
}
