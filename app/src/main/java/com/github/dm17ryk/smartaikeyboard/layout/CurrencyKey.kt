package com.github.dm17ryk.smartaikeyboard.layout

import android.content.Context
import android.icu.util.ULocale
import java.text.Normalizer
import java.util.Currency
import java.util.IllformedLocaleException
import java.util.Locale

/**
 * The currency key of the 123 page (#41): the sign it shows, and a long press that still offers every
 * other sign, so none is lost. The setting is Automatic (null) or one of [CHOICES]; Automatic lets the
 * keyboard language pick the sign ([automatic]), for any language, from the phone's locale data.
 */
object CurrencyKey {

    /** The signs the setting offers to keep on the key, in the order the setting shows them. */
    val CHOICES = listOf("$", "€", "£", "¥", "₹", "₽", "₪")

    /** The sign when nothing better is known: the dollar, which the key always showed. */
    const val FALLBACK = "$"

    /**
     * Currencies whose sign the code alone settles, whatever the language: also where the locale data
     * writes them otherwise ("руб.", "US$", "￥"). Every other currency takes its locale's own sign ([signOf]).
     */
    private val SIGNS = mapOf(
        "USD" to "$", "EUR" to "€", "GBP" to "£", "JPY" to "¥", "CNY" to "¥", "INR" to "₹", "RUB" to "₽",
        "ILS" to "₪", "KRW" to "₩", "TRY" to "₺", "UAH" to "₴", "KZT" to "₸", "PHP" to "₱",
    )

    /** The sign the key shows: the [choice] kept in the setting, or the one [automatic] picks for [language]. */
    fun sign(choice: String?, language: String, phoneLocales: List<Locale>, likelyCountry: (String) -> String?): String =
        choice ?: automatic(language, phoneLocales, likelyCountry)

    /**
     * The sign for the keyboard language [language] ("ru") when the setting is Automatic, in this order:
     * 1. the first of the phone's languages ([phoneLocales]) that is [language] with a country whose
     *    currency has a sign: Russian as set for Israel (ru-IL) gives ₪, English for Britain £;
     * 2. the country the language is most likely spoken in ([likelyCountry]): Russian Russia, ₽;
     *    Hebrew Israel, ₪; English the United States, $;
     * 3. [FALLBACK].
     */
    fun automatic(language: String, phoneLocales: List<Locale>, likelyCountry: (String) -> String?): String {
        val lang = canonical(language)
        phoneLocales.asSequence()
            .filter { canonical(it.language) == lang && it.country.isNotEmpty() }
            .firstNotNullOfOrNull { signOf(language, it.country) }
            ?.let { return it }
        return likelyCountry(language)?.let { signOf(language, it) } ?: FALLBACK
    }

    /**
     * The sign of the currency of [country] (ISO 3166, "IL") as written in [language]: [SIGNS]'s when it
     * has the currency, else the locale's own symbol when that is one currency sign ("$" for Canada's
     * dollar, "₦" for Nigeria's naira, "￥" read as "¥"). Null for a country without one (Switzerland's
     * "CHF") or unknown to the phone.
     */
    fun signOf(language: String, country: String): String? {
        val locale = localeOf(language, country) ?: return null
        val currency = try {
            Currency.getInstance(locale)
        } catch (e: IllegalArgumentException) {
            null
        } ?: return null
        return SIGNS[currency.currencyCode] ?: oneSign(currency.getSymbol(locale))
    }

    /**
     * A locale's [symbol] for a currency as the key can show it: one currency sign, its compatibility
     * form folded ("￥" is "¥"); null for anything longer ("CHF", "US$") or not a currency sign.
     */
    internal fun oneSign(symbol: String): String? =
        Normalizer.normalize(symbol, Normalizer.Form.NFKC).takeIf { isOneSign(it) }

    /**
     * The currency key of a page, [key], showing [sign]: its long press starts with [sign], then every
     * sign the key had, in their order; nothing is repeated and nothing is lost.
     * The long-press picks counted for Most picked first (#120) are kept by the key's label, so each sign
     * shown on the key keeps its own counts.
     */
    fun show(key: KeySpec, sign: String): KeySpec {
        val options = (listOf(sign, key.label) + key.options).filter { it.isNotEmpty() }.distinct()
        return key.copy(label = sign, longPress = options.joinToString(" "))
    }

    /** [spec] with its currency keys ([KeySpec.currency]) showing [sign]; a page without one stays as it is. */
    fun applyTo(spec: KeyboardSpec, sign: String): KeyboardSpec {
        if (spec.rows.none { row -> row.keys.any { it.currency } }) return spec
        return spec.copy(rows = spec.rows.map { row -> RowSpec(row.keys.map { if (it.currency) show(it, sign) else it }) })
    }

    /** The phone's languages, in the order set in the phone's settings. */
    fun phoneLocales(context: Context): List<Locale> {
        val list = context.resources.configuration.locales
        return (0 until list.size()).map { list[it] }
    }

    /** The country [language] is most likely spoken in, from the phone's locale data ("ru" -> "RU"); null if none. */
    fun likelyCountry(language: String): String? =
        ULocale.addLikelySubtags(ULocale(language)).country.takeIf { it.isNotEmpty() }

    /** The sign the key shows on this phone for [language], with the setting's [choice] (null: Automatic). */
    fun sign(context: Context, choice: String?, language: String): String =
        sign(choice, language, phoneLocales(context), ::likelyCountry)

    /** One code point, and a currency sign. */
    private fun isOneSign(text: String): Boolean =
        text.isNotEmpty() && text.codePointCount(0, text.length) == 1 &&
            Character.getType(text.codePointAt(0)) == Character.CURRENCY_SYMBOL.toInt()

    private fun localeOf(language: String, country: String): Locale? = try {
        Locale.Builder().setLanguage(language).setRegion(country).build()
    } catch (e: IllformedLocaleException) {
        null
    }

    /** One code per language: Java before 17, and Android, still give Hebrew, Indonesian and Yiddish their old codes. */
    internal fun canonical(code: String): String = when (val c = code.lowercase(Locale.ROOT)) {
        "iw" -> "he"
        "in" -> "id"
        "ji" -> "yi"
        else -> c
    }
}
