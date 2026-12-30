package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.ElidedPart
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.correctBehind
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Words behind an elided part ("l'homme", #1051) of an installed pack, from its manifest to the text field. */
@RunWith(RobolectricTestRunner::class)
class PackElidedWordsTest {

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
    }

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var repository: CorrectorRepository
    private val editor = Editor()
    private lateinit var corrector: Corrector
    private val learner = FinalEditLearner { corrector }
    private val session = AutocorrectSession(editor) { corrector }.also { s ->
        s.onCommitted = learner::onCommitted
        s.onUndone = { restored, learned, after -> learner.onUndone(restored, learned, after) }
        s.rejectedHere = learner::rejectedHere
    }

    @Before
    fun setUp() = install(parts = true)

    private fun install(parts: Boolean) {
        LanguagePacks.reset()
        val dir = File(ctx.noBackupFilesDir, "langpacks/fr/1").apply { mkdirs() }
        val words = listOf("de" to 90000, "la" to 80000, "l" to 70000, "d" to 60000, "a" to 60000, "je" to 50000, "est" to 50000, "homme" to 30000,
            "\u00EAtre" to 40000, "d'\u00EAtre" to 9000, "l'homme" to 8000, "jusqu" to 3000, "jusqu'\u00E0" to 7000, "aujourd" to 3000, "aujourd'hui" to 9000,
            "maison" to 9000, "dame" to 6000, "didn" to 10, "clock" to 900, "l'europe" to 3000, "ami" to 9000, "l'ami" to 900, "un" to 70000, "un'amie" to 500, "amie" to 4000)
        val files = mapOf(
            "words.tsv" to words.joinToString("") { (word, count) -> "$word\t$count\n" },
            "names.tsv" to "Europe\n",
            "spelling.tsv" to "a\t\u00E0\t0.3\tkeys\ne\t\u00EA\t0.3\tkeys\n",
            "bigrams.tsv" to "de la\t500\nje l\t40\nl ami\t900\nde l\t900\nun ami\t900\nun amie\t900\n",
        )
        for ((name, text) in files) File(dir, name).writeText(text)
        val rules = if (parts) """{"elidedParts": ["l", "d", "un", "jusqu", "aujourd"]}""" else "{}"
        File(dir, PackSource.MANIFEST).writeText(
            """{"format": 8, "minFormat": 8, "kind": "language", "id": "fr", "version": 1, "name": "Fran\u00E7ais", "englishName": "French",
            "script": "Latn", "layouts": ["qwerty"], "rules": $rules,
            "files": {${files.keys.joinToString { """"$it": {"sha256": "${"0".repeat(64)}", "bytes": ${File(dir, it).length()}}""" }}}}""",
        )
        LanguagePacks.reset()
        repository = CorrectorRepository(ctx, freeHeap = { Long.MAX_VALUE }, packs = { LanguagePacks.store(ctx).installed() })
        repository.request("fr", CorrectorRepository.Keys(TestData.letterRows("en"), shiftKey = true))
        repository.awaitWorker()
        shadowOf(Looper.getMainLooper()).idle()
        corrector = repository.get("fr")!!.also { it.personal = PersonalModel("fr") }
    }

    /** The word pairs have "un amie", but it is written "un'amie": no slip is read as the two words. */
    @Test
    fun `a letter hit for the space and a slip make no pair of an elided part (#414)`() {
        for (typed in listOf("ynvamie", "unvamoe")) { // y for u, o for i; v for the space
            val r = corrector.correct(typed, null)
            assertTrue(r.toString(), r.candidates().none { it.text == "un amie" })
        }
    }

    @After
    fun tearDown() {
        repository.shutdown()
        LanguagePacks.reset()
    }

    private fun type(text: String): String {
        for (c in text) when {
            c == ' ' -> session.onSpace()
            c.isLetter() -> session.onLetter(c.toString())
            else -> session.onSeparator(c.toString())
        }
        return editor.text.toString().also {
            session.reset()
            editor.text.setLength(0)
        }
    }

    @Test
    fun `a slip behind an elided part is put right`() {
        assertEquals("l'homme ", type("l'hommr "))
        assertEquals("l\u2019homme ", type("l\u2019hommr "))
        assertEquals("d'\u00EAtre ", type("d'etre "))
        assertEquals("L'homme. ", type("L'hommr. "))
        assertEquals("d'maison ", type("d'maisin "))
    }

    @Test
    fun `the whole word tells an accent the letters alone do not`() {
        assertEquals("jusqu'\u00E0 ", type("jusqu'a "))
        assertEquals("aujourd'hui ", type("aujourd'hui "))
        assertEquals("l'a ", type("l'a "))
    }

    @Test
    fun `a name behind an elided part gets its capital`() {
        assertEquals("l'Europe ", type("l'europe "))
    }

    @Test
    fun `a left-out apostrophe is no space`() {
        assertFalse(corrector.correct("lami", "de").suggestions.any { it.text == "l ami" })
        assertFalse(corrector.correct("unamie", "de").suggestions.any { it.text == "un amie" })
        assertEquals("un ami ", type("unami ")) // the list has no "un'ami": two words
        repository.shutdown()
        install(parts = false)
        assertEquals("l ami", corrector.correct("lami", "de").autoCorrection)
    }

    @Test
    fun `behind any other apostrophe the letters stay`() {
        for (text in listOf("didn't ", "o'clocl ", "x'hommr ", "sl'hommr ")) assertEquals(text, type(text))
    }

    @Test
    fun `a pack without the rule leaves them as before`() {
        repository.shutdown()
        install(parts = false)
        for (text in listOf("l'hommr ", "d'etre ")) assertEquals(text, type(text))
    }

    @Test
    fun `backspace takes the correction back, and it stays so in this field`() {
        for (c in "l'hommr ") if (c == ' ') session.onSpace() else if (c == '\'') session.onSeparator("'") else session.onLetter(c.toString())
        assertEquals("l'homme ", editor.text.toString())
        session.onBackspace { editor.text.setLength(editor.text.length - 1) }
        assertEquals("l'hommr", editor.text.toString())
        session.onSpace()
        assertEquals("l'hommr l'hommr ", type("l'hommr "))
        assertTrue(corrector.personal!!.fixesOf("hommr").isEmpty())
        assertFalse(corrector.isKnown("hommr"))
    }

    @Test
    fun `an undone accent teaches nothing`() {
        for (c in "jusqu'a ") if (c == ' ') session.onSpace() else if (c == '\'') session.onSeparator("'") else session.onLetter(c.toString())
        assertEquals("jusqu'\u00E0 ", editor.text.toString())
        session.onBackspace { editor.text.setLength(editor.text.length - 1) }
        session.onSpace()
        assertEquals("jusqu'a ", editor.text.toString())
        session.reset()
        assertFalse(corrector.isOwnWord("a"))
    }

    @Test
    fun `a word never to suggest is not put in behind a part`() {
        for (blocked in listOf("\u00E0", "jusqu'\u00E0")) {
            corrector.blocked = BlockedWords.of(listOf(blocked))
            assertEquals(blocked, "jusqu'a ", type("jusqu'a "))
        }
        for (blocked in listOf("homme", "l'homme")) {
            corrector.blocked = BlockedWords.of(listOf(blocked))
            assertEquals(blocked, "l'hommr ", type("l'hommr "))
            val offers = corrector.correctBehind(ElidedPart("l", null), "hommr").suggestions
            assertFalse(blocked, offers.any { it.text == "homme" })
        }
    }
}
