package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Abbreviations
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Common short forms typed with their period stay as typed (#795): "др." is not "до.", "обл." not
 * "обо.", "עמ." not "עם.". Each listed form was measured against the slips of a frequent word at a
 * sentence end; one whose slips are too many is only offered on the strip ("кв. ?"), one a name only
 * with the user's own capital ("Мих. ^"), and some are left out ("окт.": "лет." with a slip is meant
 * three times as often). Without the period nothing changes.
 */
class ShortFormsTest {

    /** Editor with the cursor at the end of its text and nothing after it, like InputConnection. */
    private class Editor : TextTarget {
        private val text = StringBuilder()
        private var composingStart = -1
        override fun setComposing(text: CharSequence) {
            clear()
            composingStart = if (text.isEmpty()) -1 else this.text.length
            this.text.append(text)
        }
        override fun commit(text: CharSequence) { clear(); this.text.append(text) }
        override fun finishComposing() { composingStart = -1 }
        override fun deleteBefore(count: Int) { text.setLength(maxOf(0, text.length - count)) }
        override fun textBefore(count: Int): CharSequence = text.takeLast(count)
        override fun textAfter(count: Int): CharSequence = ""
        override fun composeBefore(count: Int, text: CharSequence) {
            composingStart = maxOf(0, this.text.length - count)
            setComposing(text)
        }
        private fun clear() {
            if (composingStart >= 0) text.setLength(composingStart)
            composingStart = -1
        }
        override fun toString() = text.toString()
    }

    /** As the app builds it: the abbreviations and the names of [lang]. */
    private fun corrector(lang: String, abbreviations: Abbreviations = TestData.abbreviations(lang)): Corrector =
        TestData.corrector(lang, abbreviations = abbreviations, withNames = true)

    /** The same, as before #795: the abbreviations without their short forms. */
    private fun before(lang: String): Corrector = corrector(lang, Abbreviations(TestData.abbreviations(lang).entries))

    private val ru = corrector("ru")
    private val en = corrector("en")
    private val he = corrector("he")
    private val ruBefore = before("ru")
    private val enBefore = before("en")
    private val heBefore = before("he")

    /**
     * Types [text] into a fresh session over [c], key by key, and returns what the editor holds. A capital
     * at the very start is put in by auto caps when [autoCaps]; any other capital is the user's own Shift.
     */
    private fun type(c: Corrector, text: String, autoCaps: Boolean = false): String {
        val editor = Editor()
        val session = AutocorrectSession(editor) { c }
        for ((i, ch) in text.withIndex()) when {
            ch == ' ' -> session.onSpace()
            ch.isLetter() -> session.onLetter(ch.toString(), autoCapital = autoCaps && i == 0)
            else -> session.onSeparator(ch.toString())
        }
        return editor.toString()
    }

    private fun capitalized(form: String) = form.replaceFirstChar { it.uppercaseChar() }

    // ------------------------------------------------------------ the lists

    @Test
    fun `the lists are the files' short forms`() {
        for ((lang, lists) in LISTS) {
            val forms = TestData.abbreviations(lang).shortForms
            assertEquals(lang, lists.stays.toSet(), forms.filter { !it.ambiguous && !it.capitalOnly }.map { it.form.dropLast(1) }.toSet())
            assertEquals(lang, lists.names.toSet(), forms.filter { !it.ambiguous && it.capitalOnly }.map { it.form.dropLast(1) }.toSet())
            assertEquals(lang, lists.offered.toSet(), forms.filter { it.ambiguous }.map { it.form.dropLast(1) }.toSet())
            // None of the left-out ones slipped in.
            assertTrue(lang, forms.none { it.form.dropLast(1).lowercase() in lists.leftOut })
        }
    }

    @Test
    fun `every form that stays is kept at its period, in any case and with what follows`() {
        val failed = ArrayList<String>()
        for ((lang, lists) in LISTS) {
            val c = correctors.getValue(lang)
            for (form in lists.stays) {
                val texts = listOf("$form.", "$form. ", "$form., ", "$form.) ", "${lists.word} $form. ")
                for (text in texts) type(c, text).let { if (it != text) failed += "$text -> $it" }
                if (lang == "he") continue
                // At a sentence start, with the capital auto caps put in, and typed in capitals.
                for (text in listOf("${capitalized(form)}.", "${capitalized(form)}. ")) {
                    type(c, text, autoCaps = true).let { if (it != text) failed += "$text (auto caps) -> $it" }
                }
                for (text in listOf("${form.uppercase()}.", "${lists.word} ${form.uppercase()}. ")) {
                    type(c, text).let { if (it != text) failed += "$text -> $it" }
                }
            }
        }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    @Test
    fun `a name form stays only with the user's own capital`() {
        val failed = ArrayList<String>()
        for ((lang, lists) in LISTS) {
            val c = correctors.getValue(lang)
            val old = befores.getValue(lang)
            for (form in lists.names) {
                for (text in listOf("$form.", "$form. ", "${lists.word} $form. ")) {
                    type(c, text).let { if (it != text) failed += "$text -> $it" }
                }
                // In lower case, and with the capital auto caps put in, it is judged as before.
                val lower = form.lowercase()
                // "гр." stays in any case of its own: the gram, not the name.
                if (lower in lists.stays) continue
                for ((text, autoCaps) in listOf("$lower." to false, "${lists.word} $lower. " to false, "$form." to true)) {
                    val now = type(c, text, autoCaps)
                    val was = type(old, text, autoCaps)
                    if (now != was) failed += "$text (auto caps $autoCaps) -> $now, before $was"
                }
            }
        }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    @Test
    fun `the forms only offered and those left out are corrected at their period as before`() {
        val failed = ArrayList<String>()
        for ((lang, lists) in LISTS) {
            val c = correctors.getValue(lang)
            val old = befores.getValue(lang)
            for (form in lists.offered + lists.leftOut) {
                for (text in listOf("$form.", "$form. ", "${lists.word} $form. ")) {
                    val now = type(c, text)
                    val was = type(old, text)
                    if (now != was) failed += "$text -> $now, before $was"
                }
            }
        }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    @Test
    fun `the issue's forms were changed before and stay now`() {
        for ((c, old, text) in listOf(
            Triple(ru, ruBefore, "др."), Triple(ru, ruBefore, "обл."), Triple(he, heBefore, "עמ."),
        )) {
            assertNotEquals(text, type(old, text))
            assertEquals(text, type(c, text))
        }
    }

    @Test
    fun `okt is left out, a slip of let at a sentence end`() {
        // "лет." with a slip is meant about three times as often as "окт." (#795): corrected as before.
        for (text in listOf("окт.", "Окт.", "мне 20 окт.")) assertEquals(text, type(ruBefore, text, autoCaps = text[0].isUpperCase()), type(ru, text, autoCaps = text[0].isUpperCase()))
    }

    @Test
    fun `a slip of a frequent short word at a sentence end is still put right`() {
        val failed = ArrayList<String>()
        for ((c, slip, word) in SLIPS) {
            for (text in listOf("$slip.", "это $slip.")) {
                val now = type(c, text)
                if (now != text.replace(slip, word)) failed += "$text -> $now"
            }
        }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    @Test
    fun `without the period nothing changes`() {
        val failed = ArrayList<String>()
        for ((lang, lists) in LISTS) {
            val c = correctors.getValue(lang)
            val old = befores.getValue(lang)
            for (form in lists.stays + lists.names) {
                for (text in listOf("$form ", "${lists.word} $form ", "$form, ")) {
                    val now = type(c, text)
                    val was = type(old, text)
                    if (now != was) failed += "$text -> $now, before $was"
                }
            }
        }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    // ------------------------------------------------------------ the strip

    @Test
    fun `a form only offered is second on the strip, with its period`() {
        assertEquals("кв.", ru.correct("кв").suggestions[1].text)
        assertEquals("Кв.", ru.correct("Кв").suggestions[1].text)
        assertEquals("est.", en.correct("est").suggestions[1].text)
        assertEquals("רח.", he.correct("רח").suggestions[1].text)
        // "Дм. ? ^": the name only for a word typed with its capital, never the decimetre "дм".
        assertEquals("Дм.", ru.correct("Дм", ownCapital = true).suggestions[1].text)
        assertFalse(ru.correct("дм").suggestions.any { it.text.endsWith(".") })
        // A form that stays needs no offer: its period keeps it.
        assertFalse(ru.correct("др").suggestions.any { it.text.endsWith(".") })
    }

    @Test
    fun `picking an offered form writes one period`() {
        val editor = Editor()
        val session = AutocorrectSession(editor) { ru }
        for (ch in "кв") session.onLetter(ch.toString())
        session.pick(ru.correct("кв").suggestions[1].text)
        assertEquals("кв. ", editor.toString())
    }

    // ------------------------------------------------------------ a stray letter after the period (#774)

    @Test
    fun `a stray letter after a form that stays brings nothing back`() {
        for (text in listOf("др.ю ", "др.И")) {
            val editor = Editor()
            val session = AutocorrectSession(editor) { ru }
            val events = ArrayList<String>()
            session.trace = { event, _ -> events += event }
            for (ch in text) when {
                ch == ' ' -> session.onSpace()
                ch.isLetter() -> session.onLetter(ch.toString())
                else -> session.onSeparator(ch.toString())
            }
            assertTrue(text, editor.toString().startsWith("др."))
            assertFalse(text, "address_kept" in events)
            assertFalse(text, "address_dropped" in events)
        }
    }

    private val correctors by lazy { mapOf("ru" to ru, "en" to en, "he" to he) }
    private val befores by lazy { mapOf("ru" to ruBefore, "en" to enBefore, "he" to heBefore) }

    /** The short forms of a language by how they are listed, and a word to type them after. */
    private class Lists(val word: String, val stays: List<String>, val names: List<String>, val offered: List<String>, val leftOut: List<String>)

    private companion object {
        val LISTS = mapOf(
            "ru" to Lists(
                "и",
                """ул см пр пер просп обл дер руб коп тыс млн млрд кг гр табл напр др проф акад инж зав зам отд ред изд
                авт перев экз шт тел факс вн вх исх эл яз лит худ сб вс чт янв фев мар авг ноя рус англ фр итал исп греч
                букв перен разг устар экон полит ист геогр физ спец общ муницип фед рег респ окр прибл зд соор эт каб""".split(Regex("\\s+")),
                "Ал Вл Дж Св Мк Ст Юл Кс Ев Ив Ан Серг Мих Конст Влад Екат Гр".split(' '),
                "пл наб бул кв корп пос сек гл ср доц уп муз ст пн вт пт апр дек лат юр хим рн миним ауд пом Дм".split(' '),
                "стр нач сост моб доб окт биол гос".split(' '),
            ),
            "he" to Lists(
                "של",
                "עמ שד פקס דר פרופ וכו וגו סמנ דוא קומ אינג בס ות".split(' '),
                emptyList(),
                "רח טל בע עי כנ דיר שכ הנ לפ אפ".split(' '),
                "חב מנ בנ סה".split(' '),
            ),
            "en" to Lists(
                "and",
                """approx dept etc govt incl misc ext vol vs univ assoc bros corp inc ltd feb mar jun jul aug sep sept oct
                thu fri ft lb lbs eg""".split(Regex("\\s+")),
                "Mr Mrs Ms Dr Prof Ave Blvd Capt Lt Sgt Rev Hon".split(' '),
                "est ref pp jr apr nov dec thur thurs hr hrs cf ie".split(' '),
                "nos sr tue tues yd mins".split(' '),
            ),
        )

        /** Slips of a frequent short word, not listed, typed at a sentence end ("жо." for "до."). */
        val SLIPS: List<Triple<Corrector, String, String>> by lazy {
            val ru = TestData.corrector("ru", withAbbreviations = true, withNames = true)
            listOf(
                Triple(ru, "жо", "до"), Triple(ru, "ро", "по"), Triple(ru, "нл", "но"),
            )
        }
    }
}
