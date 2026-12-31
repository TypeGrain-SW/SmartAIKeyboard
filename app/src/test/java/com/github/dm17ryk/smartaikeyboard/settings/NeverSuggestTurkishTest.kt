package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.backup.AppBackupStore
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.backup.BackupFile
import com.github.dm17ryk.smartaikeyboard.backup.BackupSchema
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import java.io.File
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Never suggest list and the two letters i of Turkish (#1110): a word is saved as written, each language reads its own capitals. */
@RunWith(RobolectricTestRunner::class)
class NeverSuggestTurkishTest {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val prefs = app.getSharedPreferences(NeverSuggest.FILE, Context.MODE_PRIVATE)
    private val tr = Casing.of("tr")
    private val en = Casing.of("en")

    @After
    fun tearDown() {
        LanguagesUi.packs = null
        app.getSharedPreferences(TypingPrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        PersonalData.resetForTest()
    }

    private fun turkishOn() {
        LanguagesUi.packs = { listOf(PackSource(File("none"), LanguageManifest(1, 1, "tr", 1, "Türkçe", "Turkish", script = "Latn"))) }
        assertTrue(LanguagesUi.languages(app).setOn("tr", true))
    }

    /** What an older version, or an old backup, leaves: the words in small letters by the plain rules, nothing else. */
    private fun savedBefore(vararg words: String) {
        prefs.edit().clear().putString(NeverSuggest.KEY_WORDS, words.joinToString("\n")).commit()
    }

    private fun check(casing: Casing, blocked: List<String>, free: List<String>) {
        val list = NeverSuggest(app).blocked()
        for (w in blocked) {
            assertTrue("$w is blocked", list.contains(w, casing))
            assertTrue("$w is blocked in a text", list.hits("a $w!", casing))
        }
        for (w in free) {
            assertFalse("$w is free", list.contains(w, casing))
            assertFalse("$w is free in a text", list.hits("a $w!", casing))
        }
    }

    @Test
    fun `each language reads a new word by its own capitals`() {
        NeverSuggest(app).add("Irak")
        check(en, blocked = listOf("irak", "Irak", "IRAK"), free = listOf("ırak"))
        check(tr, blocked = listOf("ırak", "Irak", "IRAK"), free = listOf("irak", "İrak", "İRAK"))
    }

    @Test
    fun `a word in capitals blocks every ı in it`() {
        NeverSuggest(app).add("IŞIK")
        check(tr, blocked = listOf("ışık", "Işık", "IŞIK"), free = listOf("işık", "İŞİK"))
    }

    @Test
    fun `a new word with a small i does not block the one with ı`() {
        NeverSuggest(app).add("irak")
        check(tr, blocked = listOf("irak", "İrak", "İRAK"), free = listOf("ırak", "Irak"))
        check(en, blocked = listOf("irak", "Irak", "IRAK"), free = emptyList())
    }

    @Test
    fun `a word saved before keeps its rule, also next to new ones`() {
        savedBefore("irak", "kitip")
        val before = BlockedWords.of(listOf("irak", "kitip"))
        assertEquals(before, NeverSuggest(app).blocked())
        assertTrue(NeverSuggest(app).add("Bursa"))
        check(tr, blocked = listOf("irak", "ırak", "Irak", "İrak", "kitip", "bursa"), free = listOf("kıtıp"))
        check(en, blocked = listOf("irak", "Irak", "kitip", "KITIP", "BURSA"), free = listOf("ırak"))
        assertEquals(listOf("Bursa", "irak", "kitip"), NeverSuggest(app).words(Locale.ENGLISH))
        assertFalse("on the list already, as before", NeverSuggest(app).add("Irak"))
        assertTrue(NeverSuggest(app).remove("Bursa"))
        assertEquals("the others are as they were", before, NeverSuggest(app).blocked())
        assertTrue("removed in any case", NeverSuggest(app).remove("IRAK"))
        assertEquals(listOf("kitip"), NeverSuggest(app).words())
    }

    @Test
    fun `with Turkish on, a word that adds a Turkish reading can be added and removed on its own`() {
        turkishOn()
        val list = NeverSuggest(app)
        assertTrue(list.add("irak"))
        assertTrue("ırak in Turkish", list.add("Irak"))
        assertFalse("the same in both languages", list.add("IRAK"))
        check(tr, blocked = listOf("irak", "ırak"), free = emptyList())
        assertEquals(setOf("irak", "Irak"), list.words().toSet())
        assertTrue(list.remove("Irak"))
        assertEquals(listOf("irak"), list.words())
        check(tr, blocked = listOf("irak"), free = listOf("ırak"))
        check(en, blocked = listOf("irak"), free = emptyList())
    }

    @Test
    fun `an older version reads a new backup, and drops nothing it knew`() {
        savedBefore("istanbul")
        NeverSuggest(app).add("Irak")
        NeverSuggest(app).add("блин")
        val bytes = BackupFile.write(AppBackupStore.collect(app), null)
        // The older version knows the file and one key of it.
        val older = BackupSchema { file, key -> if (key == "written") null else BackupContents.schema.typeOf(file, key) }
        val read = BackupFile.read(bytes, null, older).settings.getValue(NeverSuggest.FILE)
        assertEquals(setOf(NeverSuggest.KEY_WORDS), read.keys)
        assertEquals(setOf("istanbul", "irak", "блин"), (read.getValue(NeverSuggest.KEY_WORDS) as String).lines().toSet())
        // This version brings back both kinds.
        val before = NeverSuggest(app).blocked()
        NeverSuggest(app).add("other")
        AppBackupStore.restore(app, BackupContents.plan(BackupFile.read(bytes, null, BackupContents.schema)))
        assertEquals(before, NeverSuggest(app).blocked())
        assertEquals(setOf("istanbul", "Irak", "блин"), NeverSuggest(app).words().toSet())
    }

    @Test
    fun `an old backup is restored with today's rule, whatever was on the list`() {
        savedBefore("irak")
        val old = BackupFile.write(AppBackupStore.collect(app), null)
        prefs.edit().clear().commit()
        NeverSuggest(app).add("Irak")
        AppBackupStore.restore(app, BackupContents.plan(BackupFile.read(old, null, BackupContents.schema)))
        assertEquals(BlockedWords.of(listOf("irak")), NeverSuggest(app).blocked())
        check(tr, blocked = listOf("irak", "ırak"), free = emptyList())
    }

    @Test
    fun `a word an older version removed does not come back`() {
        NeverSuggest(app).add("Irak")
        NeverSuggest(app).add("Bursa")
        // The older version writes only its own key.
        prefs.edit().putString(NeverSuggest.KEY_WORDS, "bursa\nankara").commit()
        assertEquals(setOf("Bursa", "ankara"), NeverSuggest(app).words().toSet())
    }

    /** The list as it was before #1110, for the languages with the plain rules: one set of words in small letters. */
    private class Before {
        val keys = LinkedHashSet<String>()
        fun add(word: String) = BlockedWords.isValid(word) && keys.add(BlockedWords.key(word))
        fun remove(word: String) = keys.remove(BlockedWords.key(word))
        fun list() = BlockedWords.of(keys)
    }

    @Test
    fun `in English, Russian and Hebrew nothing changes`() {
        val words = listOf(
            "Idiot", "idiot", "IDIOT", "iPhone", "I", "damn!", "«Damn»", "it's", "it’s", "e-mail", "café", "two words", "?!",
            "Ёлки", "елки", "ИРАК", "ирак", "Ирак", "типа", "кто-то", "Йод",
            "כאילו", "„כאילו”", "צה״ל", "ג׳ירפה", "ג'ירפה", "עיראק",
        )
        val texts = (words + listOf("phone", "iphones", "ну ирак, да", "ok,damn", "the IDIOT!", "елка", "אילו", "irak", "צה", "d", "id", "ир"))
            .flatMap { listOf(it, it.lowercase(Locale.ROOT), it.uppercase(Locale.ROOT), it.replaceFirstChar(Char::uppercaseChar)) }.distinct()
        val before = Before()
        val now = NeverSuggest(app)
        fun same(step: String) {
            val old = before.list()
            val new = now.blocked()
            assertEquals(step, old.size, new.size)
            for (text in texts) {
                val at = "$step: $text"
                for (lang in listOf("en", "ru", "he")) {
                    assertEquals(at, old.contains(text, Casing.of(lang)), new.contains(text, Casing.of(lang)))
                    assertEquals(at, old.hits(text, Casing.of(lang)), new.hits(text, Casing.of(lang)))
                }
                assertEquals(at, text in old, text in new)
                assertEquals(at, old.startsWord(text), new.startsWord(text))
                assertEquals(at, old.beginsWithWord(text), new.beginsWithWord(text))
                assertEquals(at, old.mask(text, prefixes = true), new.mask(text, prefixes = true))
                assertEquals(at, before.keys.contains(BlockedWords.key(text)) && BlockedWords.isValid(text), text in now)
            }
        }
        for (w in words) {
            assertEquals("add $w", before.add(w), now.add(w))
            same("after $w")
        }
        for (w in words.map { it.uppercase(Locale.ROOT) }) {
            assertEquals("remove $w", before.remove(w), now.remove(w))
            same("without $w")
        }
        assertTrue(now.blocked().isEmpty)
        assertTrue(prefs.all.isEmpty())
    }
}
