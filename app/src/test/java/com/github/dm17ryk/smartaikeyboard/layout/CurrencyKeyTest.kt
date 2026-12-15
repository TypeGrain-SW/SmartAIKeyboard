package com.github.dm17ryk.smartaikeyboard.layout

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * The currency key's sign (#41): Automatic follows the keyboard language, through the phone's region for
 * that language first, then the country the language is most spoken in, then the dollar; a sign kept in
 * the setting wins in every language. Its long press keeps every sign the key had.
 */
class CurrencyKeyTest {

    /** The country each language is most spoken in, as the phone's locale data gives it. */
    private val likely = mapOf("en" to "US", "ru" to "RU", "he" to "IL", "ja" to "JP", "hi" to "IN", "uk" to "UA", "de" to "DE", "fr" to "FR")
    private val likelyCountry: (String) -> String? = { likely[it] }
    private val usPhone = listOf(Locale.US)

    private fun auto(language: String, phone: List<Locale> = usPhone, country: (String) -> String? = likelyCountry) =
        CurrencyKey.automatic(language, phone, country)

    @Test
    fun `automatic picks each language's own currency`() {
        val expected = mapOf("en" to "$", "ru" to "₽", "he" to "₪", "ja" to "¥", "hi" to "₹", "uk" to "₴", "de" to "€", "fr" to "€")
        for ((language, sign) in expected) assertEquals(language, sign, auto(language))
    }

    @Test
    fun `the phone's region for the keyboard language comes first`() {
        assertEquals("Russian set for Israel", "₪", auto("ru", listOf(Locale.US, Locale.forLanguageTag("ru-IL"))))
        assertEquals("English set for Britain", "£", auto("en", listOf(Locale.UK)))
        assertEquals("English set for India", "₹", auto("en", listOf(Locale.forLanguageTag("en-IN"))))
        assertEquals("English set for Canada: its dollar", "$", auto("en", listOf(Locale.CANADA)))
        // A region of another language does not count: Hebrew typed on an English (Britain) phone.
        assertEquals("₪", auto("he", listOf(Locale.UK)))
    }

    @Test
    fun `old language codes are the same language as the new ones`() {
        assertEquals("he", CurrencyKey.canonical("iw"))
        assertEquals("id", CurrencyKey.canonical("in"))
        assertEquals("yi", CurrencyKey.canonical("ji"))
        assertEquals("he", CurrencyKey.canonical("HE"))
        assertEquals("ru", CurrencyKey.canonical("ru"))
        // A keyboard language kept under the old code still finds the phone's Israel region.
        assertEquals("₪", auto("iw", listOf(Locale.forLanguageTag("he-IL")), country = { null }))
    }

    @Test
    fun `a region whose currency has no sign gives way to the next`() {
        // Antarctica has no currency: the next German region, then Germany itself.
        assertEquals("€", auto("de", listOf(Locale.forLanguageTag("de-AQ"), Locale.forLanguageTag("de-AT"))))
        assertEquals("€", auto("de", listOf(Locale.forLanguageTag("de-AQ"))))
    }

    @Test
    fun `with nothing known the dollar stays`() {
        assertEquals(CurrencyKey.FALLBACK, auto("xx", emptyList(), country = { null }))
        assertEquals(CurrencyKey.FALLBACK, auto("de", listOf(Locale.forLanguageTag("de-AQ")), country = { "AQ" }))
        assertEquals("$", CurrencyKey.FALLBACK)
    }

    @Test
    fun `a sign kept in the setting wins in every language`() {
        for (language in likely.keys) {
            assertEquals(language, "€", CurrencyKey.sign("€", language, usPhone, likelyCountry))
            assertEquals(language, auto(language), CurrencyKey.sign(null, language, usPhone, likelyCountry))
        }
    }

    @Test
    fun `the setting offers the common signs, the dollar first`() {
        assertEquals(listOf("$", "€", "£", "¥", "₹", "₽", "₪"), CurrencyKey.CHOICES)
    }

    @Test
    fun `a country's sign comes from its currency`() {
        assertEquals("₪", CurrencyKey.signOf("ru", "IL"))
        assertEquals("¥", CurrencyKey.signOf("ja", "JP"))
        assertEquals("€", CurrencyKey.signOf("en", "IE"))
        assertNull("Antarctica has no currency", CurrencyKey.signOf("en", "AQ"))
        assertNull("no such country", CurrencyKey.signOf("en", "Q1"))
    }

    @Test
    fun `a currency not in the table shows the locale's symbol only when it is one sign`() {
        assertEquals("$", CurrencyKey.oneSign("$"))
        assertEquals("₦", CurrencyKey.oneSign("₦"))
        assertEquals("the full-width yen folds to the yen", "¥", CurrencyKey.oneSign("￥"))
        assertNull("a franc written CHF", CurrencyKey.oneSign("CHF"))
        assertNull("a dollar written US$", CurrencyKey.oneSign("US$"))
        assertNull("a letter is not a sign", CurrencyKey.oneSign("R"))
        assertNull(CurrencyKey.oneSign(""))
    }

    @Test
    fun `the key shows the sign and its long press keeps every sign it had`() {
        val key = KeySpec("$", "$ € £ ¥ ₽ ₪ ₹ ₩ ₺ ₴ ₸ ₱ ₿ ¢ ¤", hint = false, currency = true)
        val rouble = CurrencyKey.show(key, "₽")
        assertEquals("₽", rouble.label)
        assertEquals(listOf("₽", "$", "€", "£", "¥", "₪", "₹", "₩", "₺", "₴", "₸", "₱", "₿", "¢", "¤"), rouble.options)
        assertEquals("nothing lost", (listOf(key.label) + key.options).toSet(), rouble.options.toSet())
        assertEquals(false, rouble.hint)
        assertEquals("the dollar shows as it always did", key, CurrencyKey.show(key, "$"))
        // A sign the key did not list comes first, and the dollar is still there.
        assertEquals(listOf("₦", "$", "€"), CurrencyKey.show(KeySpec("$", "$ €", currency = true), "₦").options)
    }

    @Test
    fun `only the currency key of a page changes`() {
        val dollar = KeySpec("$", "$ €", hint = false, currency = true)
        val hash = KeySpec("#", "# №", hint = false)
        val page = KeyboardSpec(rows = listOf(RowSpec(listOf(hash, dollar))), cased = false)
        val shown = CurrencyKey.applyTo(page, "₪")
        assertEquals(listOf(hash, CurrencyKey.show(dollar, "₪")), shown.rows.single().keys)
        val letters = KeyboardSpec(rows = listOf(RowSpec(listOf(KeySpec("a")))))
        assertSame("a page without one stays as it is", letters, CurrencyKey.applyTo(letters, "₪"))
    }
}
