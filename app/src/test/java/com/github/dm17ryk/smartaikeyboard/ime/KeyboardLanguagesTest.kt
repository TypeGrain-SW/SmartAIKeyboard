package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.backup.AppBackupStore
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.layout.KeySpec
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Which languages are on, their order and layouts (#476 step 5): what is stored, and what it gives on this phone. */
@RunWith(RobolectricTestRunner::class)
class KeyboardLanguagesTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val prefs = TypingPrefs(ctx)
    private val languages = KeyboardLanguages(ctx)

    @get:Rule
    val temp = TemporaryFolder()

    @Before
    fun clean() = wipe()

    @After
    fun cleanUp() = wipe()

    private fun wipe() {
        ctx.getSharedPreferences(TypingPrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun ids(of: KeyboardLanguages = languages) = of.enabled().map { it.id }

    private fun letters(language: KeyboardLanguage) = language.spec.letterRows.map { row -> row.keys.joinToString("") { it.label } }

    private val german = PackSource.load(File(TestData.resourceDir, "langpacks/de"), "de").source!!
    private val withGerman = KeyboardLanguages(ctx) { listOf(german) }

    // ------------------------------------------------------------------ what everybody has today

    @Test
    fun `with nothing stored, as after an update, the keyboard is what it was`() {
        // What the keyboard did before #476 step 5: every layout_* resource, in the order of the names.
        val before = R.xml::class.java.fields.filter { it.name.startsWith("layout_") }.sortedBy { it.name }.map { f ->
            val spec = KeyboardLoader.load(ctx, f.getInt(null))
            listOf(spec.label, spec.name, f.getInt(null), spec.lang, spec)
        }
        assertEquals(before, languages.enabled().map { listOf(it.label, it.name, it.resId, it.id, it.spec) })
        assertEquals(listOf("en", "he", "ru"), ids())
        assertEquals(listOf("English", "עברית", "Русский"), languages.enabled().map { it.nameOrLabel() })
        // Reading stores nothing.
        assertEquals(listOf(null, null, emptyList<Any>(), true), languages.stored())
    }

    // ------------------------------------------------------------------ on, off and in order

    @Test
    fun `languages go off and on and into the user's order`() {
        assertTrue(languages.setOn("he", false))
        assertEquals(listOf("en", "ru"), ids())
        languages.setOrder(listOf("ru", "xx", "en", "ru"))
        assertEquals(listOf("ru", "en"), ids())
        assertTrue(languages.setOn("he", true))
        assertEquals(listOf("ru", "en", "he"), ids())
        languages.setOrder(listOf("he"))
        assertEquals("one left out stays on", listOf("he", "ru", "en"), ids())
        assertFalse("not on this phone", languages.setOn("de", true))
        assertEquals(listOf("he", "ru", "en"), ids(KeyboardLanguages(ctx)))
    }

    @Test
    fun `the last language cannot be turned off`() {
        assertTrue(languages.setOn("en", false))
        assertTrue(languages.setOn("he", false))
        assertFalse(languages.setOn("ru", false))
        assertEquals(listOf("ru"), ids())
    }

    @Test
    fun `whatever is stored, there is a language`() {
        for (stored in listOf("", ",", "de", "xx,yy", "../en", "EN", "=")) {
            prefs.languages = stored
            prefs.languageLayouts = stored
            assertEquals(stored, listOf("en"), ids())
        }
        prefs.languages = "ru,ru,,he"
        assertEquals(listOf("ru", "he"), ids())
    }

    // ------------------------------------------------------------------ layouts

    @Test
    fun `a Latin language takes each of the Latin layouts, the others only their own`() {
        val rows = mapOf(
            "qwerty" to listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"),
            "qwertz" to listOf("qwertzuiop", "asdfghjkl", "yxcvbnm"),
            "azerty" to listOf("azertyuiop", "qsdfghjklm", "wxcvbn'"),
            "colemak" to listOf("qwfpgjluy", "arstdhneio", "zxcvbkm"),
            "dvorak" to listOf("',.pyfgcrl", "aoeuidhtns", "qjkxbmwvz"),
        )
        assertEquals(rows.keys.toList(), KeyboardLanguages.LATIN_LAYOUTS)
        for ((layout, letters) in rows) {
            assertTrue(layout, languages.setLayout("en", layout))
            val en = languages.enabled().first()
            assertEquals(layout, en.layout)
            assertEquals(layout, letters, letters(en))
            // The language stays itself on every layout.
            assertEquals(listOf("en", "En", "English", "en", true), listOf(en.id, en.label, en.name, en.spec.lang, en.spec.cased))
        }
        assertTrue(languages.setLayout("en", "qwerty"))
        assertEquals("QWERTY is the app's own page, as before", KeyboardLanguage.all(ctx).first(), languages.enabled().first())
        assertEquals(listOf("QWERTY", "QWERTZ", "AZERTY", "Colemak", "Dvorak"), languages.layouts("en").map { it.layoutName })
        assertEquals(listOf(null, "ЙЦУКЕН"), listOf("he", "ru").map { languages.layouts(it).single().layoutName })
        assertEquals(emptyList<KeyboardLanguage>(), languages.layouts("de"))
        assertFalse(languages.setLayout("ru", "azerty"))
        assertFalse(languages.setLayout("he", "qwerty"))
        assertFalse(languages.setLayout("en", "jcuken-ru"))
        assertFalse(languages.setLayout("de", "qwertz"))
        assertEquals(
            listOf("en" to KeyboardLanguages.LATIN_LAYOUTS, "he" to listOf("hebrew"), "ru" to listOf("jcuken-ru")),
            languages.available().map { l -> l.id to languages.layouts(l.id).map { it.layout } },
        )
    }

    @Test
    fun `a layout is kept while its language is off, and one this phone does not have gives way`() {
        languages.setLayout("en", "dvorak")
        languages.setOn("en", false)
        assertEquals("dvorak", languages.available().single { !it.on }.layout)
        languages.setOn("en", true)
        assertEquals("dvorak", languages.enabled().last().layout)
        prefs.languageLayouts = "en=neo,ru=qwerty,he,=,xx=azerty"
        assertEquals(listOf("jcuken-ru", "hebrew", "qwerty").toSet(), languages.enabled().map { it.layout }.toSet())
    }

    // ------------------------------------------------------------------ packs

    @Test
    fun `a pack's language is typed on its own file or a Latin layout, with its long presses`() {
        assertEquals("a new pack does not turn itself on", listOf("en", "he", "ru"), ids(withGerman))
        assertTrue(withGerman.setOn("de", true))
        val de = withGerman.enabled().last()
        assertEquals(listOf("de", "De", "Deutsch", "qwertz"), listOf(de.id, de.label, de.name, de.layout))
        assertTrue("its own file, with ü", letters(de).first().endsWith("ü"))
        assertTrue(withGerman.setLayout("de", "azerty"))
        val azerty = withGerman.enabled().last()
        assertEquals("azertyuiop", letters(azerty).first())
        val s = azerty.spec.letterRows[1].keys[1]
        assertEquals("the corner keeps the sign", "#", s.hintText)
        for ((letter, options) in german.manifest.longPress) {
            val key = azerty.spec.letterRows.flatMap { it.keys }.single { it.label == letter }
            assertTrue(letter, key.options.containsAll(KeySpec.parseOptions(options)))
        }
    }

    @Test
    fun `a language whose pack goes away is skipped and comes back with its place kept`() {
        withGerman.setOn("de", true)
        withGerman.setLayout("de", "azerty")
        assertEquals(listOf("en", "he", "ru"), ids())
        languages.setOn("he", false) // a change made meanwhile does not forget it
        assertEquals(listOf("en", "ru", "de"), ids(withGerman))
        assertEquals("azerty", withGerman.enabled().last().layout)
    }

    @Test
    fun `a pack without a layout that can be read is skipped`() {
        val broken = listOf(
            "<keyboard", "", "<keyboard/>", "<keyboard><row><key l=\"1\"/></row></keyboard>",
            "<keyboard><row><key l=\"1\"/></row><row><key l=\"2\"/></row></keyboard>",
            "<keyboard><row><key l=\"а\"/></row><row><key l=\"б\"/></row></keyboard>",
            "<!DOCTYPE x><keyboard><row><key l=\"1\"/></row><row><key l=\"б\"/></row></keyboard>",
        )
        prefs.languages = "uk,ru"
        val good = "<keyboard><row><key l=\"1\"/></row><row><key l=\"б\"/></row></keyboard>"
        assertEquals(listOf("uk", "ru"), ids(KeyboardLanguages(ctx) { listOf(ukrainian(good)) }))
        assertTrue(languages.canType(ukrainian(good)))
        assertTrue("a Latin language has the app's layouts", languages.canType(german))
        for (xml in broken + listOf(null)) {
            assertFalse("$xml", languages.canType(ukrainian(xml)))
            val here = KeyboardLanguages(ctx) { listOf(ukrainian(xml)) }
            assertEquals("$xml", listOf("ru"), ids(here))
            assertFalse("$xml", here.available().any { it.id == "uk" })
            assertFalse("$xml", here.setLayout("uk", "jcuken-uk"))
        }
    }

    /** A Ukrainian pack whose layout file holds [xml]; null: the file is missing. */
    private fun ukrainian(xml: String?): PackSource {
        val dir = temp.newFolder()
        xml?.let { File(dir, "layouts").mkdirs(); File(dir, "layouts/jcuken-uk.xml").writeText(it) }
        val manifest = """{"format": 1, "kind": "language", "id": "uk", "version": 1, "name": "Українська", "englishName": "Ukrainian",
            "script": "Cyrl", "layouts": ["jcuken-uk"],
            "files": {"${LanguageManifest.layoutFile("jcuken-uk")}": {"sha256": "${"0".repeat(64)}", "bytes": 1}}}"""
        File(dir, PackSource.MANIFEST).writeText(manifest)
        return PackSource.load(dir, "uk").source!!
    }

    // ------------------------------------------------------------------ backup

    @Test
    fun `a backup brings the languages back, and one the other phone does not have is ignored there`() {
        withGerman.setOn("de", true)
        withGerman.setLayout("de", "azerty")
        withGerman.setLayout("en", "colemak")
        withGerman.setOrder(listOf("de", "ru", "en"))
        withGerman.setOn("he", false)
        withGerman.sharedPage = false
        val backup = AppBackupStore.collect(ctx)
        wipe()
        AppBackupStore.restore(ctx, BackupContents.plan(backup))
        assertEquals(listOf("de" to "azerty", "ru" to "jcuken-ru", "en" to "colemak"), withGerman.enabled().map { it.id to it.layout })
        assertEquals(listOf("ru" to "jcuken-ru", "en" to "colemak"), languages.enabled().map { it.id to it.layout })
        assertFalse(languages.sharedPage)
    }

    // ------------------------------------------------------------------ autocorrect

    @Test
    fun `a slip to a neighbour key is judged by the chosen layout's places, not QWERTY's`() {
        // On AZERTY z is beside e, and m is beside l; on QWERTY neither is.
        val slips = listOf(Triple("wzre", "were", "ware"), Triple("hzre", "here", "hare"), Triple("woumd", "would", "wound"))
        val azerty = corrector("azerty")
        val qwerty = corrector("qwerty")
        for ((typed, onAzerty, onQwerty) in slips) {
            assertEquals("$typed on AZERTY", onAzerty, azerty.correct(typed).autoCorrection)
            assertEquals("$typed on QWERTY", onQwerty, qwerty.correct(typed).autoCorrection)
        }
    }
    /** The app's English corrector with the keys of [layout] as the keyboard gives them to it. */
    private fun corrector(layout: String) = languages.run {
        setLayout("en", layout)
        val spec = enabled().first { it.id == "en" }.spec
        val keys = CorrectorRepository.Keys(spec.letterRows.map { row -> row.keys.map { it.label } }, spec.cased)
        Languages.buildCorrector(
            TestData.source("en").rules, TestData.lexicon("en"), keys.letterRows, keys.shiftKey,
            bigrams = TestData.bigrams("en"), misspellings = TestData.misspellings("en"),
            spellingSlips = TestData.spellingSlips("en"), geometry = keys.geometry(),
        )
    }
}
