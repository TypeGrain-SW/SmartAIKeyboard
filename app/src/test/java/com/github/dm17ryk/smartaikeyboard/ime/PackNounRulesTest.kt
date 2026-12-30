package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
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

/** The rules for nouns of an installed pack (#1033), from its manifest to the text field. */
@RunWith(RobolectricTestRunner::class)
class PackNounRulesTest {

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
    private val repository = CorrectorRepository(ctx, freeHeap = { Long.MAX_VALUE }, packs = { LanguagePacks.store(ctx).installed() })
    private val editor = Editor()
    private lateinit var corrector: Corrector
    private val learner = FinalEditLearner { corrector }
    private val session = AutocorrectSession(editor) { corrector }.also { s ->
        s.onCommitted = learner::onCommitted
        s.onUndone = { restored, learned, after -> learner.onUndone(restored, learned, after) }
        s.rejectedHere = learner::rejectedHere
    }

    @Before
    fun setUp() {
        LanguagePacks.reset()
        val dir = File(ctx.noBackupFilesDir, "langpacks/de/1").apply { mkdirs() }
        val words = listOf("die" to 90000, "und" to 80000, "ich" to 70000, "in" to 60000, "der" to 60000, "das" to 50000, "stadt" to 30000,
            "mädchen" to 20000, "damen" to 5000, "umkleide" to 400, "kuchen" to 3000, "garten" to 7000, "xylem" to 10)
        val files = mapOf(
            "words.tsv" to words.joinToString("") { (word, count) -> "$word\t$count\n" },
            "names.tsv" to "Stadt\nMädchen\nDamen\nUmkleide\nKuchen\nGarten\nXylem\n",
            "bigrams.tsv" to "und ich\t500\nin der\t400\n",
        )
        for ((name, text) in files) File(dir, name).writeText(text)
        File(dir, PackSource.MANIFEST).writeText(
            """{"format": 7, "minFormat": 7, "kind": "language", "id": "de", "version": 1, "name": "Deutsch", "englishName": "German",
            "script": "Latn", "layouts": ["qwerty"], "rules": {"nounCapitals": true, "compoundJoints": ["s", "n"], "digraphs": {"ae": "ä"}},
            "files": {${files.keys.joinToString { """"$it": {"sha256": "${"0".repeat(64)}", "bytes": ${File(dir, it).length()}}""" }}}}""",
        )
        LanguagePacks.reset()
        repository.request("de", CorrectorRepository.Keys(TestData.letterRows("en"), shiftKey = true))
        repository.awaitWorker()
        shadowOf(Looper.getMainLooper()).idle()
        corrector = repository.get("de")!!.also { it.personal = PersonalModel("de") }
    }

    @After
    fun tearDown() {
        repository.shutdown()
        LanguagePacks.reset()
    }

    private fun type(text: String) = text.forEach { if (it == ' ') session.onSpace() else session.onLetter(it.toString()) }

    @Test
    fun `an unknown compound is typed whole and teaches no slip`() {
        repeat(3) {
            type("in der Damenumkleide ")
            assertEquals("in der Damenumkleide ", editor.text.toString())
            session.reset()
            learner.finish(editor.text.toString())
            learner.newField()
            editor.text.setLength(0)
        }
        assertTrue(corrector.personal!!.fixesOf("damenumkleide").isEmpty())
        assertFalse(corrector.isKnown("undich"))
    }

    @Test
    fun `a missing space goes in and a noun gets its umlaut`() {
        type("in der stadt undich ")
        assertEquals("in der Stadt und ich ", editor.text.toString())
        editor.text.setLength(0)
        session.reset()
        type("das Maedchen ")
        assertEquals("das Mädchen ", editor.text.toString())
    }
}