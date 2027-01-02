package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.layout.ScriptMarks
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Typing Arabic, Persian and Urdu (#1291) on their pages, each with a small pack of the tests' own ([TestPacks]). */
@RunWith(RobolectricTestRunner::class)
class ArabicPacksTest {

    /** An editor with the cursor at the end of its text. */
    private class Editor : TextTarget {
        val text = StringBuilder()
        private var composing = -1
        override fun setComposing(text: CharSequence) {
            clear()
            if (text.isNotEmpty()) composing = this.text.length
            this.text.append(text)
        }
        override fun commit(text: CharSequence) { clear(); this.text.append(text) }
        override fun finishComposing() { composing = -1 }
        override fun deleteBefore(count: Int) = text.setLength(maxOf(0, text.length - count))
        override fun textBefore(count: Int): CharSequence = text.substring(maxOf(0, text.length - count))
        override fun textAfter(count: Int): CharSequence = ""
        override fun composeBefore(count: Int, text: CharSequence) {
            composing = maxOf(0, this.text.length - count)
            setComposing(text)
        }
        private fun clear() {
            if (composing >= 0) text.setLength(composing)
            composing = -1
        }
        override fun toString() = text.toString()
    }

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val repository = CorrectorRepository(ctx, freeHeap = { Long.MAX_VALUE }, packs = { LanguagePacks.store(ctx).installed() })
    private val editor = Editor()
    private var corrector: Corrector? = null
    private val learner = FinalEditLearner { corrector }
    private val session = AutocorrectSession(editor) { corrector }.also { s ->
        s.onCommitted = learner::onCommitted
        s.onUndone = { restored, learned, after -> learner.onUndone(restored, learned, after) }
        s.rejectedHere = learner::rejectedHere
    }

    @After
    fun tearDown() {
        repository.shutdown()
        TestPacks.clear(ctx)
    }

    private fun page(lang: String): KeyboardLanguage {
        TestPacks.install(ctx, lang)
        return KeyboardLanguages(ctx).layouts(lang).single()
    }

    private fun on(lang: String): Corrector {
        val page = page(lang)
        repository.request(lang, CorrectorRepository.Keys(page.spec.letterRows.map { row -> row.keys.map { it.label } }, shiftKey = false))
        repository.awaitWorker()
        shadowOf(Looper.getMainLooper()).idle()
        return repository.get(lang)!!.also { it.personal = PersonalModel(lang); corrector = it }
    }

    private fun type(text: String): String {
        for (c in text) when {
            c == ' ' -> session.onSpace()
            AutocorrectSession.isWordChar(c) -> session.onLetter(c.toString())
            else -> session.onSeparator(c.toString())
        }
        return editor.toString()
    }

    private fun typed(text: String): String {
        session.reset()
        editor.text.setLength(0)
        return type(text)
    }

    @Test
    fun `each language has its page, its digits and the letters of its neighbours`() {
        val digits = mapOf("ar" to "١٢٣٤٥٦٧٨٩٠", "fa" to "۱۲۳۴۵۶۷۸۹۰", "ur" to "1234567890")
        for ((lang, first) in digits) {
            val page = page(lang)
            assertFalse(lang, page.spec.cased)
            assertEquals(lang, first, page.spec.rows.first().keys.joinToString("") { it.label })
            val offered = page.spec.letterRows.flatMap { it.keys }.flatMap { listOf(it.label) + it.options }
            for (x in listOf("أ", "إ", "آ", "ؤ", "ئ", "ة", "ي", "ی", "ك", "ک", "لا", "\u064E", "\u0651", "\u0670", "\u0640")) {
                assertTrue("$lang $x", x in offered)
            }
        }
    }

    @Test
    fun `nothing of them is there without a pack`() {
        TestPacks.clear(ctx)
        val ids = setOf("ar", "fa", "ur")
        assertTrue(KeyboardLanguages(ctx).available().none { it.id in ids })
        assertTrue(ctx.assets.list("langpacks").orEmpty().none { it in ids })
        assertTrue(ctx.assets.list("layouts").orEmpty().none { it.substringBefore('.') in setOf("arabic", "persian", "urdu") })
    }

    @Test
    fun `a word with vowel marks or tatweel is the word without them and stays as typed`() {
        val c = on("ar")
        for (word in listOf("كِتَاب", "مَدْرَسَةٌ", "كتـــاب", "مُدير")) {
            assertTrue(word, c.isKnown(word))
            assertEquals("$word ", typed("$word "))
        }
        assertEquals("مكتبة ", typed("مَكنبة "))
    }

    @Test
    fun `a listed word typed with marks is neither changed nor learned as a second word`() {
        val c = on("ar")
        repeat(6) {
            assertEquals("كِتَابٌ ", typed("كِتَابٌ "))
            session.reset()
            learner.finish(editor.toString())
            learner.newField()
        }
        assertEquals(emptyList<String>(), c.learnedWords())
        assertEquals("its uses count for the one word", 6.0, c.personal!!.wordCount("كتاب"), 0.0)
        assertEquals(0.0, c.personal!!.wordCount("كِتَابٌ"), 0.0)
    }

    @Test
    fun `a tatweel or a vowel mark typed alone is no word and stays, with its spaces`() {
        for ((lang, word) in listOf("ar" to "مكتبة", "fa" to "کتاب", "ur" to "کتاب")) {
            val c = on(lang)
            for (mark in listOf("\u0640", "\u064E", "\u0640\u064E", "\u0640\u0640")) {
                val text = "$word $mark $word "
                assertEquals("$lang $mark", "$word $mark ", typed("$word $mark "))
                assertEquals("$lang $mark", text, typed(text))
                session.reset()
                learner.finish(editor.toString())
                learner.newField()
                assertEquals("$lang $mark", emptyList<String>(), c.correct(mark).suggestions.map { it.text })
                assertNull("$lang $mark", c.tryMerge(listOf(word, mark)))
                assertFalse("$lang $mark", c.addUserWord(mark))
                assertEquals("$lang $mark", 0.0, c.personal!!.wordCount(mark) + c.personal!!.wordCount(""), 0.0)
                assertEquals("$lang $mark", 0.0, c.personal!!.pairCount(mark, word) + c.personal!!.pairCount("", word), 0.0)
            }
            assertEquals(lang, emptyList<String>(), c.learnedWords())
            assertEquals(lang, 0, c.learnedPhrases().size)
        }
    }

    @Test
    fun `Delete after lam-alef from its one key takes one letter`() {
        on("ar")
        session.reset()
        editor.text.setLength(0)
        session.onLetter("س")
        session.onLetter("لا")
        session.onBackspace { error("the word is being typed") }
        assertEquals("سل", editor.toString())
        session.onLetter("ام")
        assertEquals("سلام", session.currentWord)
    }

    @Test
    fun `the phone's own Arabic says which digits come first`() {
        fun row() = page("ar").spec.rows.first().keys
        fun on(vararg tags: String) {
            val config = android.content.res.Configuration(ctx.resources.configuration)
            config.setLocales(android.os.LocaleList.forLanguageTags(tags.joinToString(",")))
            @Suppress("DEPRECATION")
            ctx.resources.updateConfiguration(config, ctx.resources.displayMetrics)
        }
        val arabic = "١٢٣٤٥٦٧٨٩٠"
        on("en-US")
        assertEquals(arabic, row().joinToString("") { it.label })
        on("fr-FR", "ar-MA")
        assertEquals("1234567890", row().joinToString("") { it.label })
        assertEquals(listOf("1", "١", "¹"), row().first().options.take(3))
        val digits = ScriptMarks.applyTo(KeyboardLoader.load(ctx, R.xml.digits), page("ar").spec).rows.first().keys
        assertEquals(listOf("1", "١"), digits.first().options.take(2))
        on("ar-EG")
        assertEquals(arabic, row().joinToString("") { it.label })
        on("ar-MA")
        assertEquals("۱", page("fa").spec.rows.first().keys.first().label)
    }

    @Test
    fun `a slip is put right in the codes of the page`() {
        on("ar")
        assertEquals("مكتبة ", typed("مكنبة "))
        assertEquals("مكتبة ", typed("مکنبة "))
        on("fa")
        assertEquals("کتابخانه ", typed("كتابخاته "))
    }

    @Test
    fun `either code of yeh, kaf and heh is the same word and stays as typed`() {
        for ((lang, word) in listOf("ar" to "کتاب", "ar" to "مدیر", "fa" to "كتاب", "fa" to "زيبا", "ur" to "هفته", "ur" to "كام")) {
            val c = on(lang)
            assertTrue("$lang $word", c.isKnown(word))
            assertNull("$lang $word", c.correct(word).autoCorrection)
            assertEquals("$word ", typed("$word "))
        }
    }

    @Test
    fun `the half-space is in the word`() {
        val c = on("fa")
        assertTrue(c.isKnown("می\u200Cخواهم"))
        assertEquals("می\u200Cخواهم ", typed("می\u200Cخواهم "))
        assertEquals("می\u200Cخواهم ", typed("می\u200Cخواهن "))
        // A word left open keeps what was typed.
        assertEquals("می\u200C ", typed("می\u200C "))
    }

    @Test
    fun `Backspace takes one mark at a time`() {
        on("ar")
        typed("كَّ")
        session.onBackspace { error("the word is being typed") }
        assertEquals("كَ", editor.toString())
        session.onBackspace { error("the word is being typed") }
        assertEquals("ك", editor.toString())
    }

    @Test
    fun `the comma, the semicolon and the question mark have the spaces of the Latin ones`() {
        on("ar")
        assertEquals("نعم، شكرا ", typed("نعم،شكرا "))
        assertEquals("نعم؟ شكرا ", typed("نعم ؟شكرا "))
        assertEquals("نعم؛ شكرا ", typed("نعم؛شكرا "))
        on("ur")
        assertEquals("شکریہ۔ سلام ", typed("شکریہ۔سلام "))
    }

    @Test
    fun `a number in any digits stays and takes no space`() {
        on("fa")
        for (number in listOf("۱۲۳۴", "١٢٣٤", "1234", "۱۲،۵", "۳.۱۴")) assertEquals("$number ", typed("$number "))
        assertEquals("سلام ۱۲، ", typed("سلام ۱۲ ، "))
    }

    @Test
    fun `a sentence ends at the marks of the script`() {
        for (mark in listOf("؟", "۔")) {
            assertEquals(mark, BigramModel.START, AutocorrectSession.previousWordOf("سلام$mark ", atFieldStart = true))
            assertEquals(mark, true, sentenceStartsAfter("سلام$mark ", whole = true))
        }
        assertNull(AutocorrectSession.previousWordOf("سلام، ", atFieldStart = true))
        assertEquals(false, sentenceStartsAfter("سلام، ", whole = true))
        assertEquals("سَلامٌ", AutocorrectSession.previousWordOf("سَلامٌ ", atFieldStart = true))
    }

    @Test
    fun `a word learned with marks is known without them, and a blocked one is blocked in every code`() {
        val c = on("ar")
        assertTrue(c.addUserWord("بَرمجيّات", WordSource.HAND))
        assertEquals(listOf("برمجيات"), c.learnedWords())
        assertTrue(c.isKnown("برمجیات"))
        val blocked = BlockedWords.of(emptyList(), listOf("کتاب"))
        assertTrue(blocked.contains("كِتاب", Casing.of("ar")))
        assertTrue(blocked.contains("كتاب", Casing.of("fa")))
        assertFalse(blocked.contains("كاتب", Casing.of("ar")))
    }

    @Test
    fun `a learned phrase keeps the vowel marks of its first word (#1292)`() {
        val c = on("ar")
        repeat(3) {
            assertEquals("مُدير مكتبة ", typed("مُدير مكتبة "))
            session.reset()
            learner.finish(editor.toString())
            learner.newField()
        }
        assertEquals(3.0, c.personal!!.phraseCount("مُدير مكتبة"), 0.0)
        assertEquals(0.0, c.personal!!.phraseCount("مدير مكتبة"), 0.0)
    }

    @Test
    fun `the 123 page has the digits and marks of the language`() {
        val digits = KeyboardLoader.load(ctx, R.xml.digits)
        val persian = ScriptMarks.applyTo(digits, page("fa").spec)
        assertEquals("۱۲۳۴۵۶۷۸۹۰", persian.rows.first().keys.joinToString("") { it.label })
        assertEquals(listOf("۱", "1"), persian.rows.first().keys.first().options.take(2))
        val labels = persian.rows.flatMap { it.keys }.map { it.label }
        assertTrue(labels.containsAll(listOf("؟", "؛", "٪")))
        assertTrue(labels.none { it in listOf("?", ";", "%") })
        val urdu = ScriptMarks.applyTo(digits, page("ur").spec)
        assertEquals(listOf("1", "۱"), urdu.rows.first().keys.first().options.take(2))
        for (language in KeyboardLanguage.all(ctx)) assertSame(language.id, digits, ScriptMarks.applyTo(digits, language.spec))
    }

    @Test
    fun `only Persian has a key for the half-space, and today's languages keep their marks`() {
        assertEquals(listOf("fa"), listOf("ar", "fa", "ur").filter { ScriptMarks.of(it)!!.halfSpace })
        for (id in KeyboardLanguage.BUNDLED_IDS + "de") assertNull(id, ScriptMarks.of(id))
        assertEquals(listOf("،", "،", "،"), listOf("ar", "fa", "ur").map { ScriptMarks.of(it)!!.comma.label })
        assertEquals("۔", ScriptMarks.of("ur")!!.period.label)
        assertEquals("\u0640\u064E", ScriptMarks.shown("\u064E"))
        assertEquals("а\u0301", ScriptMarks.shown("а\u0301"))
    }
}
