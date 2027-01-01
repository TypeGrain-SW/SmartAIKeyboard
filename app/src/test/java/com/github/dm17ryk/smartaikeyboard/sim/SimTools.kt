package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The PC tools of the typing simulator (#250). Both are skipped in the normal test run; Gradle
 * tasks run them with their settings as system properties:
 *
 * - `./gradlew :app:fitTypist -PsimLogs=<folder of Debug-mode *.jsonl>` fits the typist to the logs and
 *   writes src/test/resources/sim/typist_fitted.json (statistics only; `-PsimFitOut=<file>` writes
 *   elsewhere, `-PsimFitReport=<file>` its short report too, numbers only, with the
 *   dates and thin counts that [PublicFit] keeps out of the fit: not for the repository). The logs are only read, never copied.
 * - `./gradlew :app:simulate -PsimLangs=uk,de -PsimProfile=compare -PsimSeed=98 -PsimSentences=300`
 *   types each language's sentences and reports to stdout and build/reports/sim/simulation.{md,json}.
 *   Languages default to all ([SimLanguage.all]); typists to "compare" ([SimTypists.parse]). More settings:
 *   -PsimShapes=all ([SimShape.parse], default phone); -PsimFit=<file> types with another fit;
 *   -PsimTexts=<folder> types cleaned conversation from outside the repository ([TalkTexts]) in place of the
 *   example sentences; -PsimThreads=<n> languages at a time (default 1).
 */
class SimTools {

    @Test
    fun fitTypist() {
        val logs = System.getProperty("simLogs")
        assumeTrue("run with ./gradlew :app:fitTypist -PsimLogs=<dir>", !logs.isNullOrBlank())
        val out = System.getProperty("simFitOut")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: File(TestData.resourceDir, TypistModel.RESOURCE)
        val previous = out.takeIf { it.isFile }?.let { runCatching { TypistModel.read(it) }.getOrNull() }
        // -PsimOlderLogs=true: also the logs without the consent's mark, only for the developer's own (#1179).
        val all = TypistFitter.readLogs(File(logs!!))
        val used = if (System.getProperty("simOlderLogs") == "true") all else TypistFitter.agreed(all)
        println("${used.size} of ${all.size} logs used")
        val model = TypistFitter(phoneLayouts()).fit(used)
        val (report, json) = writeFit(model, previous, out, prop("simFitReport")?.let(::File))
        println("Fit written to $out")
        SimReport.write("fit", "```\n$report```\n", json)
    }

    @Test
    fun simulate() {
        assumeTrue("run with ./gradlew :app:simulate", System.getProperty("simRun") == "true")
        val langs = prop("simLangs")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: SimLanguage.all()
        val profile = prop("simProfile") ?: "compare"
        val seed = prop("simSeed")?.toInt() ?: DEFAULT_SEED
        val sentences = prop("simSentences")?.toInt() ?: DEFAULT_SENTENCES
        val shapes = SimShape.parse(prop("simShapes") ?: SimShape.PHONE.id)
        val texts = prop("simTexts")?.let(::File)
        val model = prop("simFit")?.let { TypistModel.read(File(it)) } ?: SimTypists.model
        // The dictionaries are read one after another: their cache is not made for threads.
        val loaded = langs.map { code -> SimLanguage.load(code).also { it.corrector } }
        fun type(language: SimLanguage): List<SimTally> {
            val lang = if (texts == null) language else language.typing(TalkTexts.load(texts, language.code, sentences, seed))
            return shapes.flatMap { shape ->
                val corrector = if (shape == SimShape.PHONE) language.corrector else shape.corrector(language)
                SimTypists.parse(profile, lang, model).map { SimRun.runShape(lang, seed, sentences, it, shape, corrector, showTexts = texts == null) }
            }
        }
        val pool = Executors.newFixedThreadPool(prop("simThreads")?.toInt() ?: 1)
        val results = try {
            loaded.map { pool.submit(Callable { type(it) }) }.flatMap { it.get() }
        } finally {
            pool.shutdownNow()
        }
        val fit = model.source
        val notes = listOf(
            "typists: $profile; seed $seed; up to $sentences sentences per language",
            "fitted typist: ${(fit["touchPoints"] as? Number)?.toInt()} touch points",
            "texts: " + if (texts == null) "example sentences" else "conversation; counts and single words only",
            "test-only languages (report only): ${langs.filter { !SimLanguage.load(it).shipped }}",
        )
        val md = SimReport.markdown("Typing simulator", results, notes)
        print(md)
        SimReport.write(
            "simulation", md,
            SimReport.json(results, linkedMapOf("langs" to langs, "typists" to profile, "shapes" to shapes.map { it.id }, "talk" to (texts != null), "seed" to seed, "sentences" to sentences)),
        )
    }

    private fun prop(name: String) = System.getProperty(name)?.takeIf { it.isNotBlank() }

    companion object {
        const val DEFAULT_SEED = 98
        const val DEFAULT_SENTENCES = 300

        /** Writes the report first, so it is there whatever becomes of the fit, then [model] cleaned ([PublicFit]) to [out]. Returns both texts. */
        internal fun writeFit(model: TypistModel, previous: TypistModel?, out: File, reportTo: File?): Pair<String, String> {
            val report = FitReport.text(model, previous)
            reportTo?.absoluteFile?.parentFile?.mkdirs()
            reportTo?.writeText(report, Charsets.UTF_8)
            print(report)
            val json = Json.write(PublicFit.of(model).toJson())
            val problems = Json.parse(json).let { FitPrivacy.problems(it) + PublicFit.problems(it) }
            assertTrue("the fit must hold statistics only: $problems", problems.isEmpty())
            out.absoluteFile.parentFile?.mkdirs()
            out.writeText(json, Charsets.UTF_8)
            return report to json
        }

        /**
         * The phone layouts the Debug-mode logs were typed on, by language, as the phone draws them: Shift and Delete as wide as
         * a letter. (The engine, and [SimLanguage.keyboard] with it, still has them 1.5 keys wide: #1026.)
         */
        internal fun phoneLayouts(): Map<String, SimKeyboard> =
            TestData.shippedLanguages.associateWith { SimKeyboard(TestData.letterRows(it), TestData.shiftKey(it), edgeKeysAsLetters = true) }
    }
}
