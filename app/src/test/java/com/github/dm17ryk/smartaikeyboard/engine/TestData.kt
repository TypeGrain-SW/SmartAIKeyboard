package com.github.dm17ryk.smartaikeyboard.engine

import com.github.dm17ryk.smartaikeyboard.layout.KeySpec
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
import com.github.dm17ryk.smartaikeyboard.layout.LetterCase
import com.github.dm17ryk.smartaikeyboard.layout.RowSpec
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Loads the real app dictionaries and layouts from src/main for JVM tests (cached per language). */
object TestData {
    val moduleDir: File = listOf(File("."), File("app")).first { File(it, "src/main/assets/dict").isDirectory }

    val resourceDir: File = File(moduleDir, "src/test/resources")

    /** The languages the app ships, with their layouts. */
    val shippedLanguages: Set<String> get() = layoutFiles.keys

    private val layoutFiles = mapOf(
        "en" to "layout_en_qwerty.xml",
        "ru" to "layout_ru_jcuken.xml",
        "he" to "layout_he_hebrew.xml",
    )

    private val lexicons = HashMap<String, Lexicon>()
    private val charModels = HashMap<String, CharModel>()
    private val bigramModels = HashMap<String, BigramModel>()

    /** The app's assets folder. */
    val assetsDir: File = File(moduleDir, "src/main/assets")

    /**
     * The word lists compiled at build time (assets dict/<lang>.lex, #644): the Gradle test task runs
     * buildLexicons and passes its folder. A test run from the IDE without it takes the folder an
     * earlier build left ([BUILT_LEXICONS]); null when there is none.
     */
    val lexiconDir: File? = System.getProperty("typegrain.lexicons")?.let(::File)
        ?: File(moduleDir, BUILT_LEXICONS).takeIf { File(it, "en.${LexiconFile.EXTENSION}").isFile }

    /** Where buildLexicons puts the files (AGP's generated assets of the task). */
    private const val BUILT_LEXICONS = "build/generated/assets/buildLexicons/dict"

    /** [lexiconDir], or a failure that says how to make the files. */
    private fun builtLexicons(): File = checkNotNull(lexiconDir) {
        "no compiled word lists (#644): run `./gradlew :app:buildLexicons` once, or run the tests through Gradle"
    }

    /**
     * The bundled language [lang] read the way the app reads it (#476): an [AssetSource] over
     * [assetsDir], whose dict/ also holds the compiled word lists of [lexiconDir], mapped as the app
     * maps them.
     */
    fun source(lang: String): LanguageSource = AssetSource(
        lang,
        list = { folder ->
            val compiled = if (folder == DICT) lexiconDir?.list().orEmpty() else emptyArray()
            File(assetsDir, folder).list()?.plus(compiled)
        },
        // The compiled files from the build's folder, as the app's assets have them (#698: read whole when not mapped).
        openAsset = { path ->
            if (path.endsWith(".${LexiconFile.EXTENSION}")) File(builtLexicons(), path.removePrefix("$DICT/")).inputStream()
            else File(assetsDir, path).inputStream()
        },
        // Checked whole at every open: the tests read the build's files, not a checked copy.
        mapAsset = { path -> LexiconFile.Mapped(LexiconFile.map(File(builtLexicons(), path.removePrefix("$DICT/"))), bodyChecked = false) },
    )

    private const val DICT = "dict"

    /** A file of [lang] the tests need; fails when the language has none. */
    private fun required(lang: String, entry: LanguageEntry) =
        source(lang).open(entry) ?: error("the bundled language '$lang' has no $entry")

    /**
     * The app's dictionary of [lang], without its known misspellings, as the app loads it: the
     * compiled file, mapped ([Languages.lexicon], #644). Fails when that file cannot be used, rather
     * than test the text instead.
     */
    fun lexicon(lang: String): Lexicon = lexicons.getOrPut(lang) {
        builtLexicons()
        Languages.lexicon(source(lang), misspellings(lang)) { reason, error -> throw AssertionError(reason, error) }
            ?: error("the bundled language '$lang' has no words")
    }

    /** The app's dictionary of [lang] built from its text on the heap, as before #644: what [lexicon] must equal. */
    fun textLexicon(lang: String): Lexicon =
        required(lang, LanguageEntry.WORDS).use { Lexicon.load(it, misspellings(lang).leftOut) }

    /** The app's misspellings table of [lang] (assets/misspell), with its endings; empty for a language without one. */
    fun misspellings(lang: String): Misspellings =
        (source(lang).open(LanguageEntry.MISSPELLINGS)?.use { Misspellings.load(it) } ?: Misspellings.EMPTY)
            .let { table -> source(lang).open(LanguageEntry.MISSPELLED_ENDINGS)?.use(table::withEndings) ?: table }

    /** The app's spelling slips of [lang] (assets/spelling, #497); empty for a language without them. */
    fun spellingSlips(lang: String): SpellingSlips =
        source(lang).open(LanguageEntry.SPELLING)?.use { SpellingSlips.load(it) } ?: SpellingSlips.EMPTY

    /** The app's dictionary of [lang] as the file has it, misspellings included. */
    fun rawLexicon(lang: String): Lexicon = required(lang, LanguageEntry.WORDS).use { Lexicon.load(it) }

    /** Letter rows of the layout (the first row of every layout holds the digits and is skipped). */
    fun letterRows(lang: String): List<List<String>> = letterRows(File(moduleDir, "src/main/res/xml/${layoutFiles.getValue(lang)}"))

    /** Letter rows of a layout file in the app's format (its first row, the digits, is skipped). */
    fun letterRows(file: File): List<List<String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val rows = doc.getElementsByTagName("row")
        return (0 until rows.length).map { r ->
            val keys = (rows.item(r) as Element).getElementsByTagName("key")
            (0 until keys.length).map { (keys.item(it) as Element).getAttribute("l") }
        }.drop(1)
    }

    /** Whether the letter page of [lang] shows Shift: [KeyboardSpec.cased], decided as the app's loader does. */
    fun shiftKey(lang: String): Boolean = shiftKey(File(moduleDir, "src/main/res/xml/${layoutFiles.getValue(lang)}"))

    /** Whether a layout file's letter page shows Shift ([LetterCase.resolve] of its `cased` and its keys). */
    fun shiftKey(file: File): Boolean {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val rows = doc.getElementsByTagName("row")
        val specs = (0 until rows.length).map { r ->
            val keys = (rows.item(r) as Element).getElementsByTagName("key")
            RowSpec((0 until keys.length).map { k ->
                val e = keys.item(k) as Element
                KeySpec(e.getAttribute("l"), special = e.getAttribute("special").ifEmpty { null })
            })
        }
        return LetterCase.resolve(doc.documentElement.getAttribute("cased").ifEmpty { null }, specs)
    }

    /** The layout file of [lang] as the app's loader reads it: every row, digits first. */
    fun spec(lang: String): KeyboardSpec = spec(layoutFile(lang))

    /** The app's layout file of [lang] under src/main/res/xml. */
    fun layoutFile(lang: String): File = File(moduleDir, "src/main/res/xml/${layoutFiles.getValue(lang)}")

    /** A layout file in the app's format as KeyboardLoader reads it: keys with their long presses and hints, and the case. */
    fun spec(file: File): KeyboardSpec {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val rowNodes = doc.getElementsByTagName("row")
        val rows = (0 until rowNodes.length).map { r ->
            val keys = (rowNodes.item(r) as Element).getElementsByTagName("key")
            RowSpec((0 until keys.length).map { k ->
                val e = keys.item(k) as Element
                KeySpec(
                    label = e.getAttribute("l"),
                    longPress = e.getAttribute("lp").ifEmpty { null },
                    hint = e.getAttribute("hint") != "false",
                    special = e.getAttribute("special").ifEmpty { null },
                )
            })
        }
        val root = doc.documentElement
        return KeyboardSpec(
            rows = rows, label = root.getAttribute("label"), name = root.getAttribute("name"),
            cased = LetterCase.resolve(root.getAttribute("cased").ifEmpty { null }, rows),
        )
    }

    fun geometry(lang: String): KeyGeometry = KeyGeometry(letterRows(lang), shiftKey(lang))

    /**
     * The app's word pairs of [lang] as the app reads them: from the compiled file of [lexicon],
     * mapped (#644 stage 2). Fails when that file has none, rather than test the text instead.
     */
    fun bigrams(lang: String): BigramModel = bigramModels.getOrPut(lang) {
        checkNotNull(BigramModel.compiled(lexicon(lang))) { "the compiled word list of '$lang' has no word pairs" }
    }

    /** The word pairs of [lang] read from their text over [lexicon], as before #644 stage 2: what [bigrams] must equal. */
    fun textBigrams(lang: String, lexicon: Lexicon = textLexicon(lang)): BigramModel =
        required(lang, LanguageEntry.BIGRAMS).use { BigramModel.load(it, lexicon) }

    /** The app's abbreviation list of [lang] (assets/abbrev). */
    fun abbreviations(lang: String): Abbreviations =
        required(lang, LanguageEntry.ABBREVIATIONS).use { Abbreviations.load(it) }

    /** The app's proper-noun list of [lang] (assets/names, #370); empty for a language without one. */
    fun properNouns(lang: String): ProperNouns =
        source(lang).open(LanguageEntry.NAMES)?.use { ProperNouns.load(it) } ?: ProperNouns.EMPTY

    /** The app's rude words of [lang] (assets/rude, #907). */
    fun rudeWords(lang: String): RudeWords = Languages.rudeWords(source(lang))

    /** A proper-noun list file in the app's format; empty when there is none. */
    fun properNouns(file: File): ProperNouns =
        if (file.isFile) file.bufferedReader(Charsets.UTF_8).use { ProperNouns.load(it) } else ProperNouns.EMPTY

    /**
     * A [corrector] of [lang] whose dictionary lacks [without] (lower case): for a case from before
     * the list had those words (the forms #246 added), whose rule it still shows.
     */
    fun correctorWithout(lang: String, without: Set<String>): Corrector {
        val lexicon = required(lang, LanguageEntry.WORDS).use { Lexicon.load(it, misspellings(lang).leftOut + without) }
        return Languages.buildCorrector(
            source(lang).rules, lexicon, letterRows(lang), shiftKey(lang),
            bigrams = required(lang, LanguageEntry.BIGRAMS).use { BigramModel.load(it, lexicon) },
            misspellings = misspellings(lang),
            spellingSlips = spellingSlips(lang),
        )
    }

    /** The app's dictionary of [lang] built from its text, less the words [without] (lower case). */
    fun textLexiconExcluding(lang: String, without: Set<String>): Lexicon =
        required(lang, LanguageEntry.WORDS).use { Lexicon.load(it, misspellings(lang).leftOut + without) }

    /**
     * [corrector] with the dictionary of [lang] less the words [without] (lower case), its letter model and
     * word pairs made from what is left: the list as it was before words were added (#761), for a
     * before-and-after count.
     */
    fun correctorLeaving(lang: String, without: Set<String>): Corrector {
        val misspelt = misspellings(lang)
        val lexicon = required(lang, LanguageEntry.WORDS).use { Lexicon.load(it, misspelt.leftOut + without) }
        return Languages.buildCorrector(
            source(lang).rules, lexicon, letterRows(lang), shiftKey(lang), Corrector.Config(),
            Languages.charModel(lexicon, misspelt),
            required(lang, LanguageEntry.BIGRAMS).use { BigramModel.load(it, lexicon) },
            Abbreviations.EMPTY,
            misspelt,
            ProperNouns.EMPTY,
            spellingSlips = spellingSlips(lang),
        )
    }

    fun corrector(
        lang: String,
        config: Corrector.Config = Corrector.Config(),
        withContext: Boolean = true,
        withAbbreviations: Boolean = false,
        abbreviations: Abbreviations = if (withAbbreviations) abbreviations(lang) else Abbreviations.EMPTY,
        withNames: Boolean = false,
        names: ProperNouns = if (withNames) properNouns(lang) else ProperNouns.EMPTY,
        misspellings: Misspellings = misspellings(lang),
        slips: SpellingSlips = spellingSlips(lang),
    ): Corrector =
        Languages.buildCorrector(
            source(lang).rules, lexicon(lang), letterRows(lang), shiftKey(lang), config,
            charModels.getOrPut(lang) { Languages.charModel(lexicon(lang), misspellings(lang)) },
            if (withContext) bigrams(lang) else null,
            abbreviations,
            misspellings,
            names,
            spellingSlips = slips,
        )
}
