import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import com.github.dm17ryk.smartaikeyboard.engine.Lexicon
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import com.github.dm17ryk.smartaikeyboard.engine.Misspellings
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Compiles the word list of every bundled language (#644 stage 1): assets/dict/<lang>.txt, with the
 * words of assets/misspell/<lang>.txt left out as the app leaves them out, and its word pairs,
 * assets/dict/<lang>.bigrams.txt when there are some (stage 2), into [output]/dict/<lang>.lex
 * ([LexiconFile]), which the app maps into memory, or reads into its heap when it cannot map a copy.
 * The text stays the source, in the repository only: [DropWordListText] leaves it out of the APK (#698).
 */
@CacheableTask
abstract class BuildLexicons : DefaultTask() {
    /** The word lists, assets/dict/<lang>.txt, and their word pairs, <lang>.bigrams.txt. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val wordLists: ConfigurableFileCollection

    /** assets/misspell: <lang>.txt, the misspellings left out of each list. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val misspellings: DirectoryProperty

    /** An assets folder: the files land in its dict/. */
    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun compile() {
        val out = File(output.get().asFile, "dict")
        out.deleteRecursively()
        out.mkdirs()
        val dicts = wordLists.files.filter { it.isFile && LANG.matches(it.name) }.sortedBy { it.name }
        check(dicts.isNotEmpty()) { "no word lists among ${wordLists.files}" }
        for (dict in dicts) {
            val lang = dict.name.removeSuffix(".txt")
            val table = File(misspellings.get().asFile, "$lang.txt")
            val exclude = if (table.isFile) table.bufferedReader(Charsets.UTF_8).use { Misspellings.load(it) }.leftOut else emptySet()
            val lexicon = dict.bufferedReader(Charsets.UTF_8).use { Lexicon.load(it, exclude) }
            // The pairs are read over the words as the app reads them from the text, so the file keeps
            // their counts and the order of the frequent ones (BigramModel.frequentPairs).
            val pairsFile = File(dict.parentFile, "$lang.bigrams.txt")
            val pairs = if (pairsFile.isFile) pairsFile.bufferedReader(Charsets.UTF_8).use { BigramModel.load(it, lexicon) } else null
            val target = File(out, "$lang.${LexiconFile.EXTENSION}")
            // Written whole, then renamed: a build cut off never leaves half a file under the name.
            val tmp = File(out, "${target.name}.tmp")
            tmp.writeBytes(LexiconFile.write(lexicon, exclude, pairs))
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            logger.info("lexicon $lang: ${lexicon.size} words, pairs ${pairs != null}, ${target.length()} bytes")
        }
    }

    private companion object {
        /** A word list: <lang>.txt, not the word pairs (<lang>.bigrams.txt) or the NOTICE. */
        val LANG = Regex("[a-z]{2,3}\\.txt")
    }
}
