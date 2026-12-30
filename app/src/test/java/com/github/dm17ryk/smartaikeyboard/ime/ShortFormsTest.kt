package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Abbreviations
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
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
 * with the user's own capital ("Вл. ^"), and some are left out ("окт.": "лет." with a slip is meant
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
    fun `a word cut short with a period is not replaced by another word (#1055)`() {
        for ((c, text) in listOf(ru to "черная кож.", ru to "сумка кож.", en to "phone ext.", he to "איז.")) {
            assertEquals(text, type(c, text))
            assertEquals(text, type(c, "$text ").trimEnd())
            // The other word is still offered while the word is typed, and goes in without the period.
            val typed = text.dropLast(1).substringAfterLast(' ')
            val previous = if (' ' in text) text.substringBefore(' ') else BigramModel.START
            val r = c.correct(typed, previous)
            assertTrue("$text: $r", r.autoCorrection != null && r.candidates().any { it.text == r.autoCorrection })
            assertNotEquals(text.dropLast(1), type(c, text.dropLast(1) + " ").trimEnd())
        }
    }

    @Test
    fun `a word cut short with a period teaches no word, also when it is checked late (#1055)`() {
        for (late in listOf(false, true)) {
            val me = PersonalModel("ru")
            val c = corrector("ru").also { it.personal = me }
            val learner = FinalEditLearner { c }
            repeat(3) {
                var ready = !late
                val editor = Editor()
                val session = AutocorrectSession(editor) { c.takeIf { ready } }
                session.onCommitted = { learner.onCommitted(it) }
                for (ch in "черная кож. ") if (ch == ' ') session.onSpace() else if (ch.isLetter()) session.onLetter(ch.toString()) else session.onSeparator(ch.toString())
                if (late) {
                    ready = true
                    session.onCorrectorReady()
                }
                learner.finish(editor.toString())
                assertEquals("черная кож. ", editor.toString())
            }
            assertEquals("late $late", 0.0, me.wordCount("кож"), 0.0)
            assertTrue("late $late", me.wordCount("черная") > 0.0)
        }
    }

    @Test
    fun `a slip before a period is put right where no longer word speaks for it (#1055)`() {
        for ((c, typed, right) in listOf(Triple(ru, "семидесяти лат.", "семидесяти лет."), Triple(ru, "между строу.", "между строк."),
            Triple(en, "want mire.", "want more."), Triple(en, "of hum.", "of him."), Triple(he, "בחצי דעה.", "בחצי שעה."))) assertEquals(typed, right, type(c, typed))
    }

    @Test
    fun `without the period nothing changes`() {
        val failed = ArrayList<String>()
        for ((lang, lists) in LISTS) {
            val c = correctors.getValue(lang)
            val old = befores.getValue(lang)
            // An offered form is no reading of the word either, when the next word reads it again (#809:
            // "наб мной " became "наб. мной ").
            for (form in lists.stays + lists.names + lists.offered) {
                for (text in listOf("$form ", "${lists.word} $form ", "$form, ", "$form ${lists.next} ", "${lists.word} $form ${lists.next} ")) {
                    val now = type(c, text)
                    val was = type(old, text)
                    if (now != was) failed += "$text -> $now, before $was"
                }
            }
        }
        assertEquals(failed.joinToString("\n"), 0, failed.size)
    }

    @Test
    fun `the word after an offered form does not bring the form in`() {
        // #809 review: the re-check of the word before took the offered form for its best reading.
        assertEquals("над мной ", type(ru, "наб мной "))
        for ((c, old, text) in listOf(Triple(en, enBefore, "and est house "), Triple(he, heBefore, "דיר גדולה "))) {
            val now = type(c, text)
            assertEquals(text, type(old, text), now)
            assertFalse(now, '.' in now)
        }
    }

    // ------------------------------------------------------------ learning

    @Test
    fun `a form kept for its period teaches no word`() {
        // #809 review: three "של עמ." taught "עמ", so "של עמ " stayed and was no longer "של עם".
        val c = corrector("he").also { it.personal = PersonalModel("he") }
        val learner = FinalEditLearner { c }
        fun message(text: String): String {
            val editor = Editor()
            val session = AutocorrectSession(editor) { c }
            session.onCommitted = { learner.onCommitted(it) }
            for (ch in text) when {
                ch == ' ' -> session.onSpace()
                ch.isLetter() -> session.onLetter(ch.toString())
                else -> session.onSeparator(ch.toString())
            }
            learner.finish(editor.toString())
            return editor.toString()
        }
        repeat(3) { assertEquals("של עמ. ", message("של עמ. ")) }
        assertFalse(c.isKnown("עמ"))
        assertEquals("של עם ", message("של עמ "))
    }

    /** [text] typed and sent three times stays as typed and teaches no [part] of it; "של [part] " is still corrected to [then]. */
    private fun teachesNoPart(text: String, part: String, then: String?, autoCorrect: Boolean = true) {
        val c = corrector("he").also { it.personal = PersonalModel("he") }
        val learner = FinalEditLearner { c }
        fun message(text: String): String {
            val editor = Editor()
            val session = AutocorrectSession(editor) { c }
            session.autoCorrectEnabled = autoCorrect
            session.onCommitted = { learner.onCommitted(it) }
            for (ch in text) when {
                ch == ' ' -> session.onSpace()
                ch.isLetter() -> session.onLetter(ch.toString())
                else -> session.onSeparator(ch.toString())
            }
            learner.finish(editor.toString())
            return editor.toString()
        }
        repeat(3) { assertEquals(text, message(text)) }
        assertFalse("$part of $text", c.isKnown(part))
        if (then != null) assertEquals(then, message("של $part "))
    }

    @Test
    fun `a form kept for its geresh teaches no word (#873)`() = teachesNoPart("של עמ' ", "עמ", "של עם ")

    @Test
    fun `the letters before the quote of an abbreviation teach no word (#873)`() = teachesNoPart("של מנכ\"ל ", "מנכ", null)

    /** Not in the list: corrected at the quote, and put back when the letter after it is typed. */
    @Test
    fun `letters put back before a quote inside a word teach no word (#873)`() = teachesNoPart("של הרמב\"ם ", "הרמב", null)

    @Test
    fun `letters before a quote inside a word teach no word with autocorrection off either (#873)`() =
        teachesNoPart("של הרמב\"ם ", "הרמב", null, autoCorrect = false)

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
        // The period typed right after the pick is the one the pick wrote (#809 review: "кв. .").
        session.onSeparator(".")
        assertEquals("кв. ", editor.toString())
        for (ch in "дом") session.onLetter(ch.toString())
        session.onSpace()
        assertEquals("кв. дом ", editor.toString())
    }

    @Test
    fun `the offered short form keeps every candidate the next word re-checks`() {
        // #809 review: the offer pushed the last candidate off, and "לפ שנים" no longer became "לפני שנים".
        assertEquals("לפני שנים ", type(heBefore, "לפ שנים "))
        assertEquals("לפני שנים ", type(he, "לפ שנים "))
    }

    @Test
    fun `a second period typed later is typed`() {
        val editor = Editor()
        val session = AutocorrectSession(editor) { ru }
        for (ch in "кв") session.onLetter(ch.toString())
        session.pick("кв.")
        session.onSpace()
        session.onSeparator(".")
        assertTrue(editor.toString(), editor.toString().endsWith("."))
    }

    @Test
    fun `a word the cursor is in that has its period already is offered no short form`() {
        // #809 review: a tap into "кв. 7" offered "кв.", and its pick wrote "кв.. 7".
        for ((c, before, after, script) in listOf(
            Quad(ru, "ул. Мира, кв", ". 7", Character.UnicodeScript.CYRILLIC),
            Quad(en, "John Jr", ". came", Character.UnicodeScript.LATIN),
        )) {
            val found = CursorWord.find(before, beforeWhole = true, after, afterWhole = true, script = script)!!
            assertTrue(found.periodAfter)
            val texts = found.offer(c.correct(found.checked, found.context), autoCorrect = true)?.let { it.texts + it.extra }.orEmpty()
            assertFalse(texts.toString(), texts.any { it?.endsWith('.') == true })
        }
        // Without the period after it, the form is offered as on the strip.
        val found = CursorWord.find("ул. Мира, кв", beforeWhole = true, " 7", afterWhole = true, script = Character.UnicodeScript.CYRILLIC)!!
        assertTrue(found.offer(ru.correct(found.checked, found.context), autoCorrect = true)!!.let { it.texts + it.extra }.contains("кв."))
    }

    private data class Quad(val c: Corrector, val before: String, val after: String, val script: Character.UnicodeScript)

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

    /** The short forms of a language by how they are listed, a word to type them after and one to type after them. */
    private class Lists(
        val word: String, val next: String, val stays: List<String>, val names: List<String>, val offered: List<String>, val leftOut: List<String>,
    )

    private companion object {
        val LISTS = mapOf(
            "ru" to Lists(
                "и", "дом",
                """ул пр обл тыс млн млрд кг гр напр др проф акад инж зам отд изд экз шт факс вн вх исх эл худ сб чт янв
                авг рус фр греч разг экон геогр физ спец общ муницип респ зд эт сл""".split(Regex("\\s+")),
                "Вл Дж Св Кс Ев Ив Ан Конст Екат".split(' '),
                """пл наб бул кв корп пос сек гл ср доц уп муз ст пн вт пт апр дек лат юр хим рн миним ауд пом Дм Ст Мих
                устар прибл авт соор фев просп каб зав полит перен табл""".split(Regex("\\s+")),
                // Left out at the review of #809: forms that stay anyway, where the list only stops fixes ("см.").
                """стр нач сост моб доб окт биол гос см мар ред итал букв тел ноя руб лит пер дер коп яз ист перев вс окр
                англ фед исп рег Ал Юл Влад Мк Серг""".split(Regex("\\s+")),
            ),
            "he" to Lists(
                "של", "גדולה",
                "עמ פרופ וכו וגו דוא וכד דצמ".split(' '),
                emptyList(),
                "רח טל בע עי כנ דיר שכ הנ לפ אפ דר קומ סמנ".split(' '),
                "חב מנ בנ סה שד ות פקס בס אינג".split(' '),
            ),
            "en" to Lists(
                "and", "house",
                "approx dept etc govt incl misc vol vs univ assoc inc ltd feb jul aug oct lb avg".split(' '),
                "Mrs Blvd Capt Sgt Rev Hon Mt".split(' '),
                "est ref pp jr apr nov dec thur thurs hr hrs cf ie thu Ave".split(' '),
                "nos sr tue tues yd mins mar ext sep fri ft sept lbs bros jun corp eg Mr Ms Prof Dr Lt".split(' '),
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
