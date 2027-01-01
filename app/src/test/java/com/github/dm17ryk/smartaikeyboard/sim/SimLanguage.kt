package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.LanguageRules
import com.github.dm17ryk.smartaikeyboard.engine.Languages
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File

/**
 * A language for the typing simulator (#250): a letter layout, a dictionary and sentences to type.
 *
 * - The app's languages (en, ru, he) use its layouts and dictionaries from src/main and the held-out
 *   eval sentences (src/test/resources/eval/sentences_<code>.txt).
 * - Any other language is a folder src/test/resources/sim/lang/<code>/ with `layout.xml` (the app's
 *   layout format, first row digits), `dict.txt` (`word<TAB>count`), `sentences.txt` (one per line),
 *   optionally `bigrams.txt`, and a `SOURCES.md` with where they come from. Test data only: these
 *   layouts are not shipped. Adding one needs no code.
 */
internal class SimLanguage(
    val code: String,
    val letterRows: List<List<String>>,
    /** Whether its letter page shows Shift ([TestData.shiftKey]): false for letters without case. */
    val shiftKey: Boolean,
    val sentences: List<String>,
    /** The phone layout the fitted typist has per-key offsets for; null for a test-only language. */
    val layoutId: String?,
    private val buildCorrector: () -> Corrector,
) {
    val shipped: Boolean get() = layoutId != null

    val corrector: Corrector by lazy(buildCorrector)

    /** One more corrector, for a keyboard of another shape. */
    fun newCorrector(): Corrector = buildCorrector()

    /** This language with other [texts] to type. */
    fun typing(texts: List<String>) = SimLanguage(code, letterRows, shiftKey, texts, layoutId, buildCorrector)

    fun keyboard() = SimKeyboard(letterRows, shiftKey, casing = Casing.of(code))

    companion object {
        val testDir: File = File(TestData.resourceDir, "sim/lang")

        private val loaded = HashMap<String, SimLanguage>()

        /** The app's languages, then the test-only ones. */
        fun all(): List<String> = TestData.shippedLanguages.sorted() + testOnly()

        fun testOnly(): List<String> =
            testDir.listFiles { f -> File(f, "layout.xml").isFile }?.map { it.name }?.sorted().orEmpty()

        /** A language whose words are not in the app: from a pack (#980). */
        fun add(language: SimLanguage) { loaded[language.code] = language }

        fun load(code: String): SimLanguage = loaded.getOrPut(code) {
            if (code in TestData.shippedLanguages) shipped(code) else testOnly(code)
        }

        private fun shipped(code: String) = SimLanguage(
            code = code,
            letterRows = TestData.letterRows(code),
            shiftKey = TestData.shiftKey(code),
            sentences = lines(File(TestData.resourceDir, "eval/sentences_$code.txt")),
            layoutId = code,
        ) { TestData.corrector(code, withNames = true) }

        private fun testOnly(code: String): SimLanguage {
            val dir = File(testDir, code)
            require(File(dir, "layout.xml").isFile) { "no language '$code': $dir has no layout.xml" }
            val rows = TestData.letterRows(File(dir, "layout.xml"))
            val shiftKey = TestData.shiftKey(File(dir, "layout.xml"))
            return SimLanguage(code, rows, shiftKey, lines(File(dir, "sentences.txt")), layoutId = null) {
                val lexicon = File(dir, "dict.txt").bufferedReader(Charsets.UTF_8).use { Lexicon.load(it) }
                val bigrams = File(dir, "bigrams.txt").takeIf { it.isFile }
                    ?.bufferedReader(Charsets.UTF_8)?.use { BigramModel.load(it, lexicon) }
                // Proper nouns (#370) when the folder has a list, as the app loads assets/names.
                val names = TestData.properNouns(File(dir, "names.txt"))
                Languages.buildCorrector(LanguageRules.builtIn(code), lexicon, rows, shiftKey, bigrams = bigrams, properNouns = names)
            }
        }

        private fun lines(file: File): List<String> = file.readLines(Charsets.UTF_8).map { it.trim() }.filter { it.isNotEmpty() }
    }
}
