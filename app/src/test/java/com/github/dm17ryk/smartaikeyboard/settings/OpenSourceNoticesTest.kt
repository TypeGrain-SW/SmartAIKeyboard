package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.engine.pack.SpeechEntry
import com.github.dm17ryk.smartaikeyboard.voice.own.ModelFiles
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Open source page (#115) is read from the NOTICE files in the app's assets. These tests keep
 * those files complete: every shipped asset file and every runtime Gradle dependency must have a
 * credit, and every credit must name its author, license and link.
 */
class OpenSourceNoticesTest {

    /** Tests run from the app module; the paths are tried from there and from the repository root. */
    private fun find(vararg paths: String): File =
        paths.map(::File).firstOrNull { it.exists() } ?: error("${paths.first()} not found from ${File(".").absolutePath}")

    private val assets: File by lazy { find("src/main/assets", "app/src/main/assets") }

    /** Every asset file in the source, as a path under assets ("dict/en.txt"). */
    private val sourceFiles: List<String> by lazy {
        assets.walk().filter { it.isFile }.map { it.relativeTo(assets).invariantSeparatorsPath }.sorted().toList()
    }

    /**
     * Every asset file the APK ships ("dict/en.lex"): the source's, less the word lists' text and their
     * word pairs (#698, buildSrc DropWordListText), plus the file each word list is compiled into
     * (#644, buildSrc BuildLexicons).
     */
    private val assetFiles: List<String> by lazy {
        val compiled = sourceFiles.mapNotNull { WORD_LIST.matchEntire(it)?.let { m -> "dict/${m.groupValues[1]}.lex" } }
        (sourceFiles.filterNot(WORD_LIST_TEXT::matches) + compiled).sorted()
    }

    private fun isNotice(path: String) = path.substringAfterLast('/') in OpenSourceNotices.NOTICE_NAMES

    /** The credits of every shipped notice, read as the app reads them. */
    private val credits: List<Credit> by lazy {
        assetFiles.filter(::isNotice).flatMap { path ->
            OpenSourceNotices.parse(File(assets, path).readText(), path.substringBeforeLast('/', ""))
        }
    }

    /**
     * Asset files written for Typegrain, which need no credit: abbreviations, misspellings (and their endings, #773), phrases,
     * spelling slips, the text check's rule packs (#126), the rude words (#907), the per-language emoji word lists, the recorded
     * key sound packs (the owner's own recordings, #529) and the five Latin layouts (#56: written by us, the places of the letters are facts) and the bundled languages' manifests (their names
     * and rules, #476). Anything else (a new dictionary, a font) needs one.
     */
    private val own = Regex(
        """(abbrev|misspell|phrases|spelling|rules|rude)/[^/]+\.txt|misspell/[a-z]{2,3}\.endings|emoji/[a-z]{2,3}\.txt|sound_packs/[a-z_]+/[^/]+\.(wav|json)|langpacks/[A-Za-z0-9-]+/manifest\.json|layouts/(qwerty|qwertz|azerty|colemak|dvorak)\.xml""",
    )

    /** The files of [files] that are neither a notice, nor credited in [credits], nor Typegrain's own. */
    private fun uncredited(files: List<String>, credits: List<Credit>): List<String> {
        val credited = credits.flatMap { it.files }.toSet()
        return files.filterNot { isNotice(it) || it in credited || own.matches(it) }
    }

    @Test
    fun `a credit is read from its block, and prose around it is skipped`() {
        val text = """
            Word lists (en.txt), see below.
            License: prose, not a credit.

            Name: Word lists
            Files: en.txt  ru.txt
            By: Someone
            License: CC BY-SA 4.0
            License link: https://creativecommons.org/licenses/by-sa/4.0/
            Link: https://example.org/words
            Note: Filtered,
              and cleaned.

            Name: A library
            Artifacts: androidx.* com.example:lib
            By: Others
            License: MIT
            Link: https://example.org/lib
        """.trimIndent()

        val credits = OpenSourceNotices.parse(text, "dict")

        assertEquals(2, credits.size)
        val words = credits[0]
        assertEquals("Word lists", words.name)
        assertEquals(listOf("dict/en.txt", "dict/ru.txt"), words.files)
        assertEquals("Someone", words.by)
        assertEquals("CC BY-SA 4.0", words.license)
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0/", words.licenseLink)
        assertEquals("https://example.org/words", words.link)
        assertEquals("Filtered, and cleaned.", words.note)
        assertTrue(words.isData)
        val library = credits[1]
        assertFalse(library.isData)
        assertEquals(listOf("androidx.*", "com.example:lib"), library.artifacts)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `an unknown key is an error, so a misspelt license is not dropped`() {
        OpenSourceNotices.parse("Name: X\nBy: Y\nLicence: MIT\nLink: https://example.org")
    }

    @Test
    fun `artifact patterns match whole module names, with a star for anything`() {
        val credit = Credit("X", "Y", "MIT", "https://example.org", artifacts = listOf("androidx.*", "com.google.mlkit:*", "javax.inject:javax.inject"))
        assertTrue(credit.covers("androidx.core:core-ktx"))
        assertTrue(credit.covers("com.google.mlkit:translate"))
        assertTrue(credit.covers("javax.inject:javax.inject"))
        assertFalse(credit.covers("com.google.mlkitx:translate"))
        assertFalse(credit.covers("javax.inject:javax.inject.extra"))
        assertFalse(credit.covers("org.androidx:core"))
    }

    @Test
    fun `a link shows without its scheme`() {
        assertEquals("tatoeba.org", OpenSourceNotices.displayLink("https://tatoeba.org/"))
        assertEquals("github.com/ggml-org/llama.cpp", OpenSourceNotices.displayLink("https://github.com/ggml-org/llama.cpp"))
    }

    @Test
    fun `every shipped asset file is credited or is Typegrain's own`() {
        assertTrue("no notices found under $assets", credits.isNotEmpty())
        val missing = uncredited(assetFiles, credits)
        assertTrue("No credit in a NOTICE of its folder for: $missing", missing.isEmpty())
    }

    @Test
    fun `a new dictionary without a credit is caught`() {
        assertEquals(listOf("dict/de.lex"), uncredited(assetFiles + "dict/de.lex", credits))
    }

    @Test
    fun `every credited file is shipped`() {
        val stale = credits.flatMap { it.files }.filterNot { it in assetFiles }
        assertTrue("Credited but not in the APK's assets: $stale", stale.isEmpty())
    }

    @Test
    fun `the APK ships the compiled word lists instead of their text`() {
        assertTrue("dict/ru.lex" in assetFiles)
        assertFalse("dict/ru.txt" in assetFiles)
        assertFalse("dict/ru.bigrams.txt" in assetFiles)
        assertTrue("dict/NOTICE.txt" in assetFiles)
    }

    @Test
    fun `every credit has a name, an author, a license and a web link`() {
        for (credit in credits) {
            assertTrue("a credit has no name: $credit", credit.name.isNotBlank())
            assertTrue("${credit.name} has no author", credit.by.isNotBlank())
            assertTrue("${credit.name} has no license", credit.license.isNotBlank())
            for (link in listOf(credit.link, credit.licenseLink).filter { it.isNotEmpty() }) {
                assertTrue("${credit.name}: $link is not a web link", link.startsWith("https://") || link.startsWith("http://"))
            }
            assertTrue("${credit.name} has no link", credit.link.isNotEmpty())
        }
        assertEquals("credit names repeat", credits.size, credits.map { it.name }.toSet().size)
    }

    @Test
    fun `every runtime dependency has a library credit`() {
        val modules = runtimeModules()
        assertTrue("no runtime dependencies found in app/build.gradle.kts", modules.isNotEmpty())
        val missing = modules.filter { module -> credits.none { it.covers(module) } }
        assertTrue("No credit in assets/libraries/NOTICE.txt for: $missing", missing.isEmpty())
    }

    @Test
    fun `the on-device model runtime is credited`() {
        assertTrue(find("../native/llm/LLAMA_CPP_COMMIT", "native/llm/LLAMA_CPP_COMMIT").isFile)
        assertTrue(credits.any { "github.com/ggml-org/llama.cpp" in it.link })
    }

    @Test
    fun `the speech library and ONNX Runtime inside it are credited as libraries, with their license texts`() {
        for ((name, start) in mapOf("sherpa-onnx" to "Apache License", "ONNX Runtime" to "MIT License")) {
            val credit = credits.single { it.name == name }
            assertFalse("$name is a library", credit.isData)
            assertTrue(credit.covers("com.k2fsa.sherpa.onnx:sherpa-onnx-static-link-onnxruntime"))
            assertTrue("$name: no license text", start in File(assets, credit.files.single()).readText())
        }
    }

    @Test
    fun `TinyASR is credited with its license text, and what its models were trained on`() {
        assertTrue(find("../native/tinyasr/Cargo.toml", "native/tinyasr/Cargo.toml").isFile)
        val library = credits.single { it.name == "TinyASR" }
        assertFalse(library.isData)
        assertTrue("Apache License" in File(assets, library.files.single()).readText())
        assertTrue(credits.any { "TinyASR speech models" in it.name && "YODAS v3" in it.note && "CC BY 3.0" in it.note })
    }

    /** The speech models of the catalogue (tools/packs/speech_zip.py makes their zips), and the detector in each (#1000). */
    private val speechModels: Set<String> by lazy {
        val tool = find("../tools/packs/speech_zip.py", "tools/packs/speech_zip.py").readText().substringAfter("\nMODELS = [").substringBefore("\n]")
        val made = Regex("""'id': '([^']+)'|tiny\('\w+', '([^']+)'""").findAll(tool).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }.toSet()
        assertEquals("the tool makes other models than the app knows", ModelFiles.KNOWN.keys, made)
        made + "silero-vad"
    }

    /** What is wrong with the credit of a speech model; null when it is complete and its terms let anyone use and change it. */
    private fun modelProblem(id: String, credits: List<Credit>): String? {
        val credit = credits.singleOrNull { it.covers("model:$id") } ?: return "$id: not exactly one credit"
        return when {
            credit.by.isBlank() || credit.link.isBlank() -> "$id: no author or link"
            credit.licenseLink.isBlank() -> "$id: no license link"
            "Changes: " !in credit.note -> "$id: does not say what was changed"
            !MODEL_LICENSE.matches(credit.license) -> "$id: ${credit.license} was not looked at yet"
            else -> null
        }
    }

    @Test
    fun `every speech model is credited, with author, license, link and what was changed`() {
        assertEquals(emptyList<String>(), speechModels.mapNotNull { modelProblem(it, credits) })
        for ((file, owner) in mapOf("gigaam-license.txt" to "Copyright (c) 2026 Giga", "silero-vad-license.txt" to "Silero Team")) {
            val text = File(assets, "libraries/$file").readText()
            assertTrue(file, text.startsWith("MIT License") && owner in text && "Permission is hereby granted" in text)
        }
    }

    @Test
    fun `a speech model without a credit, or under terms that bind what is made with it, is caught`() {
        fun model(license: String, note: String = "Changes: none.", link: String = "https://example.org/license") =
            listOf(Credit("X", "Y", license, "https://example.org", link, note, artifacts = listOf("model:x")))
        assertEquals(null, modelProblem("x", model("CC BY 4.0")))
        val bad = listOf(
            emptyList(), model("CC BY 4.0", note = ""), model("CC BY 4.0", link = ""),
            model("CC BY-SA 4.0"), model("CC BY-NC 4.0"), model("Some terms"),
        )
        for (credits in bad) assertTrue("$credits", modelProblem("x", credits) != null)
    }

    @Test
    fun `no model is taken whose download holds no license file`() {
        for (model in SpeechModel.entries) {
            val files = ModelFiles.KNOWN.getValue(model.id).map { it.name }.toSet()
            val engine = if (model == SpeechModel.RUSSIAN_ENGLISH) SpeechEntry.Engine.NEMO_TRANSDUCER else SpeechEntry.Engine.TINYASR
            assertTrue(model.id, engine.takes(files + SpeechEntry.LICENSE_FILE))
            assertFalse(model.id, engine.takes(files))
        }
    }

    /**
     * The "group:name" of every dependency the app ships, read from app/build.gradle.kts and the
     * version catalog. Test-only and project dependencies are not shipped (or are our own code).
     */
    private fun runtimeModules(): List<String> {
        val catalog = catalogModules(find("../gradle/libs.versions.toml", "gradle/libs.versions.toml").readText())
        val declaration = Regex("""^\s*(implementation|api|runtimeOnly)\((.+)\)\s*$""")
        return find("build.gradle.kts", "app/build.gradle.kts").readLines().mapNotNull { line ->
            val arg = declaration.find(line.substringBefore("//"))?.groupValues?.get(2)?.trim() ?: return@mapNotNull null
            when {
                arg.startsWith("libs.") -> catalog[arg.removePrefix("libs.")] ?: error("$arg is not in libs.versions.toml")
                arg.startsWith("\"") -> arg.trim('"').split(':').take(2).joinToString(":")
                arg.startsWith("project(") -> null
                else -> error("Cannot read the dependency \"$arg\"; teach this test its form")
            }
        }
    }

    /** The libraries of a version catalog, by their accessor ("androidx.core.ktx") to "group:name". */
    private fun catalogModules(toml: String): Map<String, String> {
        val section = toml.substringAfter("[libraries]").substringBefore("\n[")
        val entry = Regex("""^([\w-]+)\s*=\s*\{(.*)}""", RegexOption.MULTILINE)
        fun field(body: String, name: String) = Regex("""\b$name\s*=\s*"([^"]+)"""").find(body)?.groupValues?.get(1)
        return entry.findAll(section).associate { m ->
            val body = m.groupValues[2]
            val module = field(body, "module") ?: "${field(body, "group")}:${field(body, "name")}"
            m.groupValues[1].replace('-', '.').replace('_', '.') to module
        }
    }

    private companion object {
        /** Licenses of models that ask for no more than a credit: neither share-alike nor non-commercial. */
        val MODEL_LICENSE = Regex("""MIT License|Apache License 2\.0|CC BY [34]\.0""")
        /** A word list's text (dict/en.txt), compiled by the build into dict/en.lex. */
        val WORD_LIST = Regex("""dict/([a-z]{2,3})\.txt""")
        /** What the APK leaves out (buildSrc DropWordListText): a word list's text or its word pairs. */
        val WORD_LIST_TEXT = Regex("""dict/[a-z]{2,3}(\.bigrams)?\.txt""")
    }
}
