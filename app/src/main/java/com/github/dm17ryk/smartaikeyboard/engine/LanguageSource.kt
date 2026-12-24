package com.github.dm17ryk.smartaikeyboard.engine

import java.io.BufferedReader
import java.io.InputStream
import java.nio.ByteBuffer

/** The files a language may have (#476); each is read in the format its loader takes. */
enum class LanguageEntry {
    /** `word<TAB>count` ([Lexicon]); every language has it. */
    WORDS,
    /** `prev next<TAB>count` ([BigramModel]). */
    BIGRAMS,
    /** `wrong<TAB>right` ([Misspellings]). */
    MISSPELLINGS,
    /** `wrong ending<TAB>right ending`, and words the rule leaves alone ([Misspellings.withEndings], #773, #762). */
    MISSPELLED_ENDINGS,
    /** `typed<TAB>meant<TAB>cost` ([SpellingSlips], #497): letters written for others by their sound. */
    SPELLING,
    /** [Abbreviations]. */
    ABBREVIATIONS,
    /** [ProperNouns] (#370). */
    NAMES,
    /** Phrase suggestions (#140). */
    PHRASES,
    /** Emoji suggestions (#42). */
    EMOJI,
    /** The language's own rules of the text check ([RulePack], #126); the rules of every language are [RulePack.COMMON]. */
    CHECK_RULES,
}

/**
 * Where the files and rules of one language come from (#476): the keyboard reads a language only
 * through this, so a language bundled with the app ([AssetSource]) and one downloaded later load alike.
 */
interface LanguageSource {
    /** The language's code ("en"); learned words and the personal model are kept under it. */
    val id: String

    val rules: LanguageRules

    /** A UTF-8 reader of [entry], or null when this language has none. The caller closes it. */
    fun open(entry: LanguageEntry): BufferedReader?

    /**
     * The language's neural model for predictions (#489), a binary file engine/nlm/NeuralModel
     * reads; null when the language has none. The caller closes it.
     */
    fun openNeuralModel(): InputStream? = null

    /**
     * The word list compiled at build time ([LexiconFile], #644), mapped into memory; null when this
     * language has none, and the words are read from [LanguageEntry.WORDS] instead.
     *
     * @throws java.io.IOException when the file is there but cannot be mapped.
     */
    fun mapLexicon(): LexiconFile.Mapped? = null

    /**
     * The same compiled word list read whole into the heap ([LexiconFile.read], #698), for when it
     * cannot be mapped (no room for a copy, a copy that failed); null when this language has none.
     *
     * @throws java.io.IOException when the file is there but cannot be read, or is no whole file.
     */
    fun readLexicon(): ByteBuffer? = null
}

/**
 * A language bundled with the app, read from its assets: its compiled word list with its word pairs,
 * assets/dict/<id>.lex (#644), and assets/<folder>/<id>.txt for the other files. The text of the word
 * list and pairs, assets/dict/<id>.txt and <id>.bigrams.txt, is read where it is there: in the
 * repository's assets folder (the tests), not in the APK (#698).
 * [list] gives the names in an assets folder (null or empty when there is none), [openAsset] opens
 * a file by its path in the assets; both come from the app's AssetManager, or from a folder in tests.
 * [mapAsset] maps the compiled word list (the app maps a copy of it, BuiltInLanguages); null where
 * nothing is mapped, and the file is read into the heap ([readLexicon]) or the words from their text.
 * [assetLength] gives the length of an asset from its stream, just opened, so a damaged header
 * cannot ask [LexiconFile.read] for more than the file holds; null where it is not known.
 */
class AssetSource(
    override val id: String,
    private val list: (folder: String) -> Array<String>?,
    private val openAsset: (path: String) -> InputStream,
    override val rules: LanguageRules = LanguageRules.builtIn(id),
    private val mapAsset: ((path: String) -> LexiconFile.Mapped)? = null,
    private val assetLength: ((InputStream) -> Long)? = null,
) : LanguageSource {

    override fun open(entry: LanguageEntry): BufferedReader? {
        val (folder, name) = path(entry)
        if (name !in list(folder).orEmpty()) return null
        return openAsset("$folder/$name").bufferedReader(Charsets.UTF_8)
    }

    override fun openNeuralModel(): InputStream? {
        val name = "$id.nlm"
        if (name !in list(NEURAL_DIR).orEmpty()) return null
        return openAsset("$NEURAL_DIR/$name")
    }

    override fun mapLexicon(): LexiconFile.Mapped? {
        val map = mapAsset ?: return null
        val name = lexiconName()
        if (name !in list(DICT_DIR).orEmpty()) return null
        return map("$DICT_DIR/$name")
    }

    override fun readLexicon(): ByteBuffer? {
        val name = lexiconName()
        if (name !in list(DICT_DIR).orEmpty()) return null
        return openAsset("$DICT_DIR/$name").use { asset ->
            val length = assetLength?.invoke(asset)?.takeIf { it > 0 } ?: -1L
            LexiconFile.read(asset.buffered(READ_BUFFER), length)
        }
    }

    private fun lexiconName() = "$id.${LexiconFile.EXTENSION}"

    /** The assets folder and file name of [entry] for this language. */
    fun path(entry: LanguageEntry): Pair<String, String> = when (entry) {
        LanguageEntry.WORDS -> DICT_DIR to "$id.txt"
        LanguageEntry.BIGRAMS -> DICT_DIR to "$id.bigrams.txt"
        LanguageEntry.MISSPELLINGS -> "misspell" to "$id.txt"
        LanguageEntry.MISSPELLED_ENDINGS -> "misspell" to "$id.endings"
        LanguageEntry.SPELLING -> "spelling" to "$id.txt"
        LanguageEntry.ABBREVIATIONS -> "abbrev" to "$id.txt"
        LanguageEntry.NAMES -> "names" to "$id.txt"
        LanguageEntry.PHRASES -> "phrases" to "$id.txt"
        LanguageEntry.EMOJI -> "emoji" to "$id.txt"
        LanguageEntry.CHECK_RULES -> RulePack.DIR to "$id.txt"
    }

    private companion object {
        /** Dictionaries and word pairs: assets/dict/<lang>.lex, and their text in the repository, <lang>.txt and <lang>.bigrams.txt. */
        const val DICT_DIR = "dict"

        /** Neural models (#489): assets/nlm/<lang>.nlm, bundled in debug builds only for now. */
        const val NEURAL_DIR = "nlm"
        const val READ_BUFFER = 1 shl 16
    }
}
