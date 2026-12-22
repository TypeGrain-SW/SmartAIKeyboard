import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import javax.inject.Inject

/**
 * The assets the app is packaged with (#698): [input], the variant's merged assets, without the text of
 * the word lists and their word pairs, dict/<lang>.txt and dict/<lang>.bigrams.txt. The app reads every
 * bundled language from its compiled file, dict/<lang>.lex ([BuildLexicons]), so the text only took room
 * in the APK. It stays in the repository, the source the build compiles and the tests read.
 * Everything else, dict/NOTICE.txt among it, is packaged as it was.
 */
@CacheableTask
abstract class DropWordListText : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val input: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun copy() {
        val from = input.get().asFile
        files.sync {
            from(from)
            into(output)
            exclude { element -> !element.isDirectory && isWordListText(element.relativePath.pathString) }
        }
        val dropped = File(from, DICT).listFiles().orEmpty().count { it.isFile && isWordListText("$DICT/${it.name}") }
        logger.info("left $dropped word list texts out of the packaged assets")
    }

    companion object {
        private const val DICT = "dict"
        /** A word list's text (dict/en.txt) or its word pairs (dict/en.bigrams.txt); not dict/NOTICE.txt. */
        private val TEXT = Regex("$DICT/[a-z]{2,3}(\\.bigrams)?\\.txt")

        /** Whether [path], under the assets, is the text of a word list or of its word pairs. */
        fun isWordListText(path: String): Boolean = TEXT.matches(path)
    }
}
