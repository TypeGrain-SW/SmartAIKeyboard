package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.layout.Accents
import com.github.dm17ryk.smartaikeyboard.layout.KeySpec
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
import com.github.dm17ryk.smartaikeyboard.layout.RowSpec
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
import java.text.Normalizer

/** One letter page for languages of one alphabet (#981), with the letters of real packs. */
@RunWith(RobolectricTestRunner::class)
class SharedPageTest {

    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @get:Rule
    val temp = TemporaryFolder()

    @Before
    @After
    fun clean() {
        ctx.getSharedPreferences(TypingPrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private lateinit var shown: KeyboardLanguages

    /** The keyboard with [ids] on, in this order; those not bundled come from packs. */
    private fun keyboard(vararg ids: String): KeyboardLanguages {
        val packs = (ids.toList() - KeyboardLanguage.BUNDLED_IDS.toSet()).map { TestPacks.write(temp.newFolder(), it) }
        TypingPrefs(ctx).languages = ids.joinToString(",")
        return KeyboardLanguages(ctx) { packs }.also { shown = it }
    }

    private fun KeyboardLanguages.shape() = pages().map { page -> page.all.map { it.id } }

    private fun KeyboardLanguage.key(label: String) = spec.letterRows.flatMap { it.keys }.single { it.label == label }

    /** The options of the key [label] on the page of [id]. */
    private fun KeyboardLanguages.options(id: String, label: String) = pages().single { it.id == id }.key(label).options

    /** Fails when a letter is on [page] twice, on a key or a long press, however it is written. */
    private fun assertNoneTwice(page: KeyboardLanguage) {
        val letters = page.spec.letterRows.flatMap { it.keys }.flatMap { listOf(it.label) + it.options }
            .filter { it[0].isLetter() }.map { Normalizer.normalize(it, Normalizer.Form.NFC) }
        assertEquals("${page.id}: ${letters.groupingBy { it }.eachCount().filter { it.value > 1 }}", letters.size, letters.toSet().size)
        // The drawn keys offer the accents too: a letter that came from another language is still on one key only.
        val own = shown.enabled().single { it.id == page.id }.spec
        val had = own.letterRows.flatMap { it.keys }.flatMap { listOf(it.label) + it.options }.toSet()
        val drawn = page.spec.letterRows.flatMap { it.keys }.flatMap { (listOf(it.label) + it.options + Accents.of(it.label)).distinct() }
        for (letter in letters - had) assertEquals("${page.id} $letter", 1, drawn.count { Normalizer.normalize(it, Normalizer.Form.NFC) == letter })
    }

    /** All Latin languages on: the most letters a key can offer, which the lens and the popup are tested with. */
    @Test
    fun `no key offers more letters than fit a narrow phone`() {
        val latin = TestPacks.ids("Latn") - "en"
        val most = keyboard("en", *latin.toTypedArray()).pages().first().spec.letterRows.flatMap { it.keys }
            .map { it.label to (it.options + Accents.of(it.label)).distinct().size }.maxBy { it.second }
        assertTrue("$most with ${latin.size} languages", latin.size > 20 && most.second <= 40)
    }

    @Test
    fun `the three bundled languages have the pages they had`() {
        val languages = KeyboardLanguages(ctx)
        assertEquals(languages.enabled(), languages.pages())
        assertEquals(KeyboardLanguage.all(ctx), languages.pages())
        assertFalse(languages.canShare())
    }

    @Test
    fun `two languages with the same keys are one page, which goes by the first`() {
        val languages = keyboard("en", "ru", "es")
        languages.setLayout("es", "qwerty")
        assertTrue(languages.canShare())
        assertEquals(listOf(listOf("en", "es"), listOf("ru")), languages.shape())
        val page = languages.pages().first()
        assertEquals(listOf("English", "En", "en"), listOf(page.name, page.label, page.spec.lang))
        assertEquals(listOf("/", "ñ"), page.key("n").options)
        assertEquals(listOf("<", "ú", "ü"), page.key("u").options)
        assertEquals("the page's own first", listOf("@", "á", "à", "ä"), page.key("a").options)
        assertEquals("the corner keeps its sign", "/", page.key("n").hintText)
        assertNoneTwice(page)

        languages.setOrder(listOf("es", "en", "ru"))
        assertEquals(listOf(listOf("es", "en"), listOf("ru")), languages.shape())
        assertEquals("Español", languages.pages().first().name)
    }

    @Test
    fun `languages of one alphabet on other layouts keep their pages, with each other's letters`() {
        val languages = keyboard("en", "es", "fr")
        assertEquals(listOf(listOf("en"), listOf("es"), listOf("fr")), languages.shape())
        assertEquals(listOf("/", "ñ"), languages.options("en", "n"))
        assertEquals("ñ has a key there", listOf("/"), languages.options("es", "n"))
        assertEquals("the letters of its own language first", listOf("~", "é", "è", "ê", "ë"), languages.options("es", "e"))
        assertEquals(listOf("%", "à", "â", "æ", "á", "ä"), languages.options("fr", "a"))
        languages.pages().forEach(::assertNoneTwice)
    }

    @Test
    fun `three languages give their letters in the user's order, none twice`() {
        val languages = keyboard("en", "fr", "pl")
        languages.setLayout("fr", "qwerty")
        assertEquals(listOf(listOf("en", "fr", "pl")), languages.shape())
        assertEquals(listOf("@", "á", "à", "ä", "â", "æ", "ą"), languages.options("en", "a"))
        assertEquals(listOf("~", "é", "è", "ê", "ë", "ę"), languages.options("en", "e"))
        assertEquals(listOf("{", "ô", "œ", "ó"), languages.options("en", "o"))
        languages.setOrder(listOf("en", "pl", "fr"))
        assertEquals(listOf("~", "ę", "é", "è", "ê", "ë"), languages.options("en", "e"))
        assertEquals("the same each time", languages.pages(), languages.pages())
        languages.pages().forEach(::assertNoneTwice)
    }

    @Test
    fun `turned off, each language has its own page and only its own letters`() {
        val languages = keyboard("en", "es", "ru")
        languages.setLayout("es", "qwerty")
        val stored = languages.stored()
        languages.sharedPage = false
        assertFalse("the keyboard reads its pages again", stored == languages.stored())
        assertEquals(languages.enabled(), languages.pages())
        assertEquals(listOf(listOf("en"), listOf("es"), listOf("ru")), languages.shape())
        assertEquals(listOf("/"), languages.options("en", "n"))
        assertTrue("the setting can still be turned on", languages.canShare())
    }

    @Test
    fun `a letter that has only a key on the other page finds a place`() {
        val languages = keyboard("ru", "uk")
        assertEquals(listOf(listOf("ru"), listOf("uk")), languages.shape())
        assertEquals("where the accents have і", listOf("і", "ї"), languages.options("ru", "и").drop(1))
        assertEquals("the accents have it on е", listOf("є"), languages.options("ru", "е").filter { it[0].isLetter() } - "ё")
        assertEquals(listOf("÷"), languages.options("ru", "э"))
        assertEquals(listOf("<", "ґ"), languages.options("ru", "г"))
        for (page in languages.pages()) {
            val here = page.spec.letterRows.flatMap { it.keys }.flatMap { listOf(it.label) + it.options }
            for (letter in "абвгґдеёєжзиіїйклмнопрстуфхцчшщъыьэюя") assertTrue("$letter on the page of ${page.id}", "$letter" in here)
            assertNoneTwice(page)
        }
    }

    @Test
    fun `every pair of Latin and Cyrillic languages gives every letter once`() {
        for (pair in listOf("de" to "sv", "cs" to "pl", "bg" to "ru", "be" to "kk", "bas" to "blo", "vi" to "fr", "tr" to "es").filter { (a, b) -> TestPacks.has(a) && TestPacks.has(b) }) {
            for (page in keyboard(pair.first, pair.second).pages()) {
                assertNoneTwice(page)
                page.spec.letterRows.flatMap { it.keys }.forEach { key -> assertTrue("$pair $key", key.options.none { it.isBlank() }) }
            }
        }
    }

    @Test
    fun `a letter written as two characters is the same letter, and one of two characters stays one`() {
        fun page(vararg keys: KeySpec) = KeyboardSpec(listOf(RowSpec(listOf(KeySpec("1"))), RowSpec(keys.toList())))
        val here = page(KeySpec("n", "/ñ"), KeySpec("e", "~"))
        val there = SharedPage.Letters(page(KeySpec("n"), KeySpec("e")), mapOf("n" to "n\u0303 ń ", "e" to "ɛ\u0300 "))
        val keys = SharedPage.withLettersOf(here, listOf(there, there)).letterRows.single().keys
        assertEquals(listOf(listOf("/", "ñ", "ń"), listOf("~", "ɛ\u0300")), keys.map { it.options })
        assertTrue("nothing to add, the page itself", here === SharedPage.withLettersOf(here, listOf(SharedPage.Letters(here, emptyMap()))))
    }
}
