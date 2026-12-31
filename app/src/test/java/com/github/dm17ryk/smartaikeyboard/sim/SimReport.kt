package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File

/** The simulator's report: a table per language and typist, then details, as Markdown and JSON. */
internal object SimReport {

    /** app/build/reports/sim/ */
    val dir: File get() = File(TestData.resourceDir, "../../../build/reports/sim").normalize()

    private const val TOP = 10

    fun markdown(title: String, results: List<SimTally>, notes: List<String> = emptyList()): String = buildString {
        appendLine("# $title")
        appendLine()
        notes.forEach { appendLine("- $it") }
        if (notes.isNotEmpty()) appendLine()
        appendLine("| lang | typist | shape | sentences | words | typos % | fixed % | broken % | wrong before % | wrong after % | lost-press words | recovered % |")
        appendLine("|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|")
        for (t in results) {
            appendLine(
                "| %s | %s | %s | %d | %d | %.1f | %.1f | %.2f | %.1f | %.1f | %d | %.0f |".format(
                    t.lang, t.typist, t.shape.id, t.sentences, t.words, t.typoPct, t.fixedPct, t.brokenPct, t.wrongBefore, t.wrongAfter,
                    t.lostWords, t.lostRecoveredPct,
                ),
            )
        }
        for (t in results) {
            appendLine()
            appendLine("## ${t.lang} ${t.typist} ${t.shape.id}")
            appendLine()
            appendLine("- slips per 100 presses: " + t.slips.entries.sortedBy { it.key }.joinToString(", ") {
                "%s %.2f".format(it.key.name.lowercase(), 100.0 * it.value / t.presses)
            })
            appendLine("- top confused (intended>got): " + t.top(t.confused, TOP).joinToString(", ") { "${it.key} ${it.value}" })
            appendLine("- most broken words: " + t.top(t.brokenWords, TOP).joinToString(", ") { "${it.key} ${it.value}" })
            if (!t.showTexts) continue
            appendLine("- broken (intended -> result): " + t.brokenExamples.take(TOP))
            appendLine("- missed (intended: typed -> result): " + t.missedExamples.take(TOP))
        }
    }

    fun json(results: List<SimTally>, settings: Map<String, Any?>): String = Json.write(
        linkedMapOf(
            "settings" to settings,
            "results" to results.map { t ->
                linkedMapOf(
                    "lang" to t.lang, "typist" to t.typist, "shape" to t.shape.id, "sentences" to t.sentences, "words" to t.words,
                    "typos" to t.typos, "fixed" to t.fixed, "broken" to t.broken, "missed" to t.missed,
                    "typoPct" to t.typoPct, "fixedPct" to t.fixedPct, "brokenPct" to t.brokenPct,
                    "wrongBeforePct" to t.wrongBefore, "wrongAfterPct" to t.wrongAfter,
                    "lostPressWords" to t.lostWords, "lostPressRecoveredPct" to t.lostRecoveredPct,
                    "presses" to t.presses,
                    "slips" to t.slips.entries.sortedBy { it.key }.associate { it.key.name.lowercase() to it.value },
                    "topConfused" to t.top(t.confused, TOP).associate { it.key to it.value },
                    "mostBroken" to t.top(t.brokenWords, TOP).associate { it.key to it.value },
                )
            },
        ),
    )

    /** Writes [name].md and [name].json to [dir]; a failure to write is printed, not thrown. */
    fun write(name: String, markdown: String, json: String) {
        runCatching {
            dir.mkdirs()
            File(dir, "$name.md").writeText(markdown, Charsets.UTF_8)
            File(dir, "$name.json").writeText(json, Charsets.UTF_8)
            println("Reports: ${File(dir, "$name.md")} and .json")
        }.onFailure { println("sim report not written: $it") }
    }
}
