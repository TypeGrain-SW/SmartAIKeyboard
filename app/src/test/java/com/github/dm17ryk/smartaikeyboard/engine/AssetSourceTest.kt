package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A bundled language read through its [LanguageSource] (#476) gives exactly the files the app read before. */
class AssetSourceTest {

    /** Where the app read each file before #476, as an assets path. */
    private fun pathBefore(lang: String, entry: LanguageEntry): String = when (entry) {
        LanguageEntry.WORDS -> "dict/$lang.txt"
        LanguageEntry.BIGRAMS -> "dict/$lang.bigrams.txt"
        LanguageEntry.MISSPELLINGS -> "misspell/$lang.txt"
        // New with #773: no file was read before.
        LanguageEntry.MISSPELLED_ENDINGS -> "misspell/$lang.endings"
        // New with #497: no file was read before.
        LanguageEntry.SPELLING -> "spelling/$lang.txt"
        LanguageEntry.ABBREVIATIONS -> "abbrev/$lang.txt"
        LanguageEntry.NAMES -> "names/$lang.txt"
        LanguageEntry.PHRASES -> "phrases/$lang.txt"
        LanguageEntry.EMOJI -> "emoji/$lang.txt"
        // New with #126: no file was read before.
        LanguageEntry.CHECK_RULES -> "rules/$lang.txt"
        // New with #907: no file was read before.
        LanguageEntry.RUDE -> "rude/$lang.txt"
    }

    @Test
    fun `every file maps to the asset the app read before`() {
        for (lang in listOf("en", "ru", "he", "uk")) {
            val source = AssetSource(lang, list = { null }, openAsset = { error("not opened") })
            for (entry in LanguageEntry.entries) {
                val (folder, name) = source.path(entry)
                assertEquals("$lang $entry", pathBefore(lang, entry), "$folder/$name")
            }
        }
    }

    @Test
    fun `each bundled language reads every file the assets have, byte for byte`() {
        for (lang in TestData.shippedLanguages) {
            val source = TestData.source(lang)
            for (entry in LanguageEntry.entries) {
                val file = File(TestData.assetsDir, pathBefore(lang, entry))
                val read = source.open(entry)?.use { it.readText() }
                if (file.isFile) {
                    assertEquals("$lang $entry", file.readText(Charsets.UTF_8), read)
                } else {
                    assertNull("$lang $entry", read)
                }
            }
        }
    }

    @Test
    fun `the bundled languages have their files`() {
        for (lang in TestData.shippedLanguages) {
            val source = TestData.source(lang)
            for (entry in listOf(LanguageEntry.WORDS, LanguageEntry.BIGRAMS, LanguageEntry.ABBREVIATIONS, LanguageEntry.PHRASES, LanguageEntry.EMOJI)) {
                assertNotNull("$lang $entry", source.open(entry)?.use { it.readLine() })
            }
        }
        // Hebrew has a misspellings table since #984; it has no proper nouns (no case), and no spelling slips yet (#497).
        for (lang in TestData.shippedLanguages) assertNotNull(lang, TestData.source(lang).open(LanguageEntry.MISSPELLINGS)?.use { it.readLine() })
        assertNull(TestData.source("he").open(LanguageEntry.NAMES))
        assertNull(TestData.source("he").open(LanguageEntry.SPELLING))
        for (lang in listOf("en", "ru")) assertNotNull(lang, TestData.source(lang).open(LanguageEntry.SPELLING)?.use { it.readLine() })
        // Only Russian has endings that lack their soft sign (#773, #762).
        assertNotNull(TestData.source("ru").open(LanguageEntry.MISSPELLED_ENDINGS)?.use { it.readLine() })
        assertNull(TestData.source("en").open(LanguageEntry.MISSPELLED_ENDINGS))
    }

    @Test
    fun `a bundled language gets its built-in rules`() {
        for (lang in TestData.shippedLanguages) assertSame(lang, LanguageRules.builtIn(lang), TestData.source(lang).rules)
    }

    @Test
    fun `a language with no assets has no files`() {
        val source = TestData.source("xx")
        for (entry in LanguageEntry.entries) assertNull("$entry", source.open(entry))
        assertSame(LanguageRules.DEFAULT, source.rules)
    }

    @Test
    fun `a file not listed is never opened, and a missing folder is no error`() {
        val opened = mutableListOf<String>()
        val folders = mapOf("dict" to arrayOf("en.txt", "ru.bigrams.txt"))
        val source = AssetSource("en", list = { folders[it] }, openAsset = { opened += it; "w\t1\n".byteInputStream() })
        assertEquals("w\t1", source.open(LanguageEntry.WORDS)?.use { it.readText().trim() })
        assertNull(source.open(LanguageEntry.BIGRAMS)) // ru's pairs are not en's
        assertNull(source.open(LanguageEntry.PHRASES)) // no such folder
        assertEquals(listOf("dict/en.txt"), opened)
    }

    @Test
    fun `given rules replace the built-in ones`() {
        val rules = LanguageRules(wordPrefixes = listOf("l'"))
        val source = AssetSource("fr", list = { null }, openAsset = { error("not opened") }, rules = rules)
        assertSame(rules, source.rules)
        assertTrue(source.rules.wordPrefixes.contains("l'"))
    }
}
