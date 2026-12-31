package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.engine.TestData
import java.io.File
import kotlin.random.Random

/**
 * Reads the cleaned conversation texts of tools/talk (#1133, docs/typing-tester) from a folder outside the
 * repository: `<folder>/<lang>/<source>.tsv`, a message a line: source, topic, writer, text. They are other
 * people's words: they stay in memory, and a report about them has counts and single words only
 * ([SimTally.showTexts]).
 */
internal object TalkTexts {
    /** Sentences of so many words are typed; a longer one is a list or a quotation more often than talk. */
    private val WORDS = 2..40
    private val SENTENCE_END = Regex("(?<=[.!?…])\\s+")
    private val BLANKS = Regex("\\s+")

    /** [count] sentences in [lang] from [folder], the same ones for the same [seed], each as likely as any other. */
    fun load(folder: File, lang: String, count: Int, seed: Int): List<String> {
        val repo = File(TestData.moduleDir.absoluteFile, "..").canonicalFile
        require(!folder.canonicalFile.startsWith(repo)) { "the texts must stay outside the repository" }
        val files = File(folder, lang).listFiles { f -> f.isFile && f.name.endsWith(".tsv") }?.sortedBy { it.name }.orEmpty()
        require(files.isNotEmpty()) { "no .tsv of '$lang' in the texts' folder" }
        // Reservoir sampling: the files are larger than what is typed.
        val rnd = Random(seed)
        val kept = ArrayList<String>(count)
        var seen = 0
        for (file in files) file.useLines(Charsets.UTF_8) { lines ->
            for (line in lines) for (sentence in sentences(line)) {
                seen++
                if (kept.size < count) kept += sentence else rnd.nextInt(seen).let { if (it < count) kept[it] = sentence }
            }
        }
        return kept
    }

    private fun sentences(line: String): List<String> = line.split('\t').getOrNull(TEXT_COLUMN).orEmpty()
        .split(SENTENCE_END).map { it.trim().replace(BLANKS, " ") }
        .filter { s -> s.count { it == ' ' } + 1 in WORDS && s.any(Char::isLetter) }

    private const val TEXT_COLUMN = 3
}
