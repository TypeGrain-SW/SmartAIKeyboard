package com.github.dm17ryk.smartaikeyboard.engine.pack

import com.github.dm17ryk.smartaikeyboard.engine.HyphenParticles
import com.github.dm17ryk.smartaikeyboard.engine.KnownLanguages
import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageRules
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier

/**
 * The language-pack manifest (#476): the bundled languages' rules come from theirs, and a manifest
 * with an unknown field, a broken value or a newer schema is refused, never half read.
 */
class LanguageManifestTest {

    private val sha = "0".repeat(64)

    /** The smallest valid manifest, with [extra] fields (JSON members, without braces) added. */
    private fun manifest(extra: String = "", id: String = "de", format: String = "\"format\": 1"): String =
        """{ $format, "kind": "language", "id": "$id", "version": 1, "name": "Deutsch", "englishName": "German"${if (extra.isEmpty()) "" else ", $extra"} }"""

    private fun ok(text: String, expectedId: String? = null): LanguageManifest =
        when (val result = LanguageManifest.read(text, expectedId)) {
            is ManifestResult.Ok -> result.manifest
            else -> throw AssertionError("refused: $result\n$text")
        }

    private fun broken(text: String, expectedId: String? = null): String =
        when (val result = LanguageManifest.read(text, expectedId)) {
            is ManifestResult.Broken -> result.reason
            else -> throw AssertionError("not refused: $result\n$text")
        }

    @Test
    fun `the smallest manifest reads with the default rules`() {
        val m = ok(manifest())
        assertEquals("de", m.id)
        assertEquals(1, m.format)
        assertEquals(1, m.minFormat)
        assertEquals(1, m.version)
        assertEquals("Deutsch", m.name)
        assertEquals("German", m.englishName)
        assertSame(LanguageRules.DEFAULT, m.rules)
        assertFalse(m.rtl)
        assertNull(m.script)
        assertEquals(emptyMap<String, PackFile>(), m.files)
    }

    @Test
    fun `every bundled language has a valid manifest in the assets, read through the class loader as the app reads it`() {
        val dir = File(TestData.assetsDir, BundledPacks.ASSETS_DIR)
        assertEquals(KnownLanguages.ids.toSet(), dir.list().orEmpty().toSet())
        for (id in KnownLanguages.ids) {
            val file = File(dir, "$id/${PackSource.MANIFEST}")
            val fromFile = file.inputStream().use { LanguageManifest.read(it, id) }
            assertEquals(id, ManifestResult.Ok(BundledPacks.manifest(id)), fromFile)
            val m = BundledPacks.manifest(id)
            assertEquals(id, 0, m.version) // the bundled copy is version 0 of its pack
            assertEquals(id, LanguageManifest.FORMAT, m.format)
            // Each uses something newer than format 1 (#852): an app of format 1 gets TooNew, not Broken.
            assertEquals(id, if (id == "ru") 4 else 2, m.minFormat)
            assertEquals(id, KnownLanguages.byId(id)!!.rules, m.rules)
            assertEquals(id, KnownLanguages.byId(id)!!.nativeName, m.name)
            assertEquals(id, KnownLanguages.byId(id)!!.englishName, m.englishName)
        }
        assertTrue(BundledPacks.manifest("he").rtl)
        assertEquals("Hebr", BundledPacks.manifest("he").script)
    }

    @Test
    fun `a missing bundled manifest is an error, not an empty language`() {
        try {
            BundledPacks.manifest("xx")
            fail()
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!, e.message!!.contains("assets/langpacks/xx/manifest.json"))
        }
    }

    @Test
    fun `rules are read field for field`() {
        val m = ok(manifest(""""rules": {
            "wordPrefixes": ["l'", "d'"], "nonFinalLetters": "σ", "hyphenParticles": {"suffixes": ["то"], "prefixes": []},
            "equivalentLetters": {"ё": "е"}, "finalForms": {"ς": "σ"}, "wordMarks": "'", "rareSpellingSlipLength": 10, "gluedParticles": "жб" }"""))
        assertEquals(
            LanguageRules(
                wordPrefixes = listOf("l'", "d'"),
                nonFinalLetters = "σ",
                hyphenParticles = HyphenParticles(listOf("то"), emptyList()),
                equivalentLetters = mapOf('ё' to 'е'),
                finalForms = mapOf('ς' to 'σ'),
                wordMarks = "'",
                rareSpellingSlipLength = 10,
                gluedParticles = "жб",
            ),
            m.rules,
        )
    }

    @Test
    fun `marks written like a letter are among the word's marks (#994)`() {
        assertEquals("", ok(manifest(""""rules": {"wordMarks": "·"}""")).rules.letterMarks)
        assertEquals("·", ok(manifest(""""rules": {"wordMarks": "·'", "letterMarks": "·"}""")).rules.letterMarks)
        assertTrue(broken(manifest(""""rules": {"wordMarks": "'", "letterMarks": "·"}""")).contains("not in wordMarks"))
    }

    @Test
    fun `the rules for nouns are read (#1033)`() {
        val rules = ok(manifest(""""rules": {"nounCapitals": true, "compoundJoints": ["s"], "digraphs": {"ss": "ß"}, "offeredLetters": "ß"}""")).rules
        assertEquals(LanguageRules(nounCapitals = true, compoundJoints = listOf("s"), digraphs = mapOf("ss" to "ß"), offeredLetters = "ß"), rules)
        assertTrue(broken(manifest(""""rules": {"offeredLetters": "ß"}""")).contains("not in digraphs"))
    }

    @Test
    fun `the joints of compounds need no capitals of nouns (#1087)`() {
        assertEquals(LanguageRules(compoundJoints = listOf("s", "e")), ok(manifest(""""rules": {"compoundJoints": ["s", "e"]}""")).rules)
        assertEquals(LanguageRules(compoundJoints = emptyList()), ok(manifest(""""rules": {"nounCapitals": false, "compoundJoints": []}""")).rules)
    }

    @Test
    fun `the parts written onto the next word are read (#1051)`() {
        assertEquals(listOf("l", "dell"), ok(manifest(""""rules": {"elidedParts": ["l", "dell"]}""")).rules.elidedParts)
        assertTrue(broken(manifest(""""rules": {"elidedParts": ["l'"]}""")).contains("not small letters"))
        assertTrue(broken(manifest(""""rules": {"elidedParts": ["L"]}""")).contains("not small letters"))
    }

    @Test
    fun `hyphen particles - absent is none, null is no hyphens put back`() {
        assertEquals(HyphenParticles.NONE, ok(manifest(""""rules": {}""")).rules.hyphenParticles)
        assertSame(LanguageRules.DEFAULT, ok(manifest(""""rules": {}""")).rules)
        assertNull(ok(manifest(""""rules": {"hyphenParticles": null}""")).rules.hyphenParticles)
        // Empty rules written out are the default rules.
        assertSame(
            LanguageRules.DEFAULT,
            ok(manifest(""""rules": {"wordPrefixes": [], "nonFinalLetters": "", "hyphenParticles": {"suffixes": [], "prefixes": []},
                "equivalentLetters": {}, "finalForms": {}, "wordMarks": ""}""")).rules,
        )
    }

    @Test
    fun `an unknown field anywhere refuses the pack`() {
        assertTrue(broken(manifest(""""colour": "red"""")).contains("unknown field 'colour'"))
        assertTrue(broken(manifest(""""rules": {"elisionPrefixes": ["l'"]}""")).contains("manifest.rules: unknown field 'elisionPrefixes'"))
        broken(manifest(""""rules": {"hyphenParticles": {"suffixes": [], "infixes": []}}"""))
        broken(manifest(""""files": {"words.tsv": {"sha256": "$sha", "bytes": 1, "zip": true}}"""))
        broken(manifest(""""credits": [{"name": "n", "by": "b", "license": "l", "year": 2020}]"""))
    }

    @Test
    fun `a broken value refuses the pack`() {
        for (extra in listOf(
            """"rtl": "yes"""",
            """"script": "latin"""",
            """"license": """"",
            """"layouts": ["QWERTZ"]""",
            """"layouts": ["qwertz", "qwertz"]""",
            """"layouts": "qwertz"""",
            """"layouts": ["qwertz"], "defaultLayout": "azerty"""",
            """"longPress": {"ab": "x"}""",
            """"longPress": {"a": 1}""",
            """"rules": []""",
            """"rules": {"wordPrefixes": ["a b"]}""",
            """"rules": {"wordPrefixes": [""]}""",
            """"rules": {"wordPrefixes": "ו"}""",
            """"rules": {"nonFinalLetters": "aa"}""",
            """"rules": {"nonFinalLetters": "a b"}""",
            """"rules": {"equivalentLetters": {"ё": "ее"}}""",
            """"rules": {"equivalentLetters": {"ab": "е"}}""",
            """"rules": {"equivalentLetters": {"е": "е"}}""",
            """"rules": {"finalForms": {"ך": 1}}""",
            """"rules": {"hyphenParticles": "то"}""",
            """"credits": [{"name": "n", "by": "b"}]""",
            """"credits": [{"name": "n", "by": "b", "license": "l", "link": "http://x"}]""",
        )) broken(manifest(extra))
        for (text in listOf(
            """{ "format": 1, "kind": "language", "id": "de", "version": 1, "name": "Deutsch" }""",
            """{ "format": 1, "kind": "language", "id": "de", "version": -1, "name": "D", "englishName": "G" }""",
            """{ "format": 1, "kind": "language", "id": "de", "version": 1.5, "name": "D", "englishName": "G" }""",
            """{ "format": 1, "kind": "language", "id": "de", "version": 1, "name": "", "englishName": "G" }""",
            """{ "format": 1, "kind": "language", "id": "de", "version": 1, "name": "D\u0007", "englishName": "G" }""",
            """{ "format": 1, "kind": "font", "id": "de", "version": 1, "name": "D", "englishName": "G" }""",
            """{ "format": "1", "kind": "language", "id": "de", "version": 1, "name": "D", "englishName": "G" }""",
            """{ "kind": "language", "id": "de", "version": 1, "name": "D", "englishName": "G" }""",
            "[]", "", "not json",
        )) broken(text)
    }

    @Test
    fun `the id is a BCP 47 language, never an old code, and the one expected`() {
        for (id in listOf("en", "pt-BR", "sr-Latn", "nb", "fil", "es-419", "zh-Hant-TW")) assertEquals(id, ok(manifest(id = id)).id)
        for (id in listOf("EN", "pt_BR", "pt-br", "sr-latn", "e", "english", "iw", "in", "iw-IL", "", "../he")) broken(manifest(id = id))
        assertEquals("he", ok(manifest(id = "he"), expectedId = "he").id)
        assertTrue(broken(manifest(id = "de"), expectedId = "he").contains("'de' where 'he' was expected"))
    }

    @Test
    fun `a manifest for a newer app is too new, read no further`() {
        // Its other fields may be anything: an older app never reads them.
        assertEquals(ManifestResult.TooNew(10), LanguageManifest.read("""{"format": 10, "kind": "keyboard-theme", "shiny": true}"""))
        assertEquals(ManifestResult.TooNew(10), LanguageManifest.read(manifest(format = "\"format\": 11, \"minFormat\": 10")))
        // A newer schema that an older app can still read says so with minFormat.
        val m = ok(manifest(format = "\"format\": 2, \"minFormat\": 1"))
        assertEquals(2, m.format)
        assertEquals(1, m.minFormat)
        broken(manifest(format = "\"format\": 1, \"minFormat\": 2"))
        broken(manifest(format = "\"format\": 0"))
        assertTrue(LanguageManifest.canRead(1))
        assertTrue(LanguageManifest.canRead(2))
        assertTrue(LanguageManifest.canRead(3))
        assertTrue(LanguageManifest.canRead(4))
        assertTrue(LanguageManifest.canRead(5))
        assertTrue(LanguageManifest.canRead(6))
        assertTrue(LanguageManifest.canRead(7))
        assertTrue(LanguageManifest.canRead(8))
        assertTrue(LanguageManifest.canRead(9))
        assertFalse(LanguageManifest.canRead(10))
        assertFalse(LanguageManifest.canRead(0))
    }

    @Test
    fun `files - only the names a pack may hold, each with its SHA-256 and size`() {
        val m = ok(manifest(""""layouts": ["qwertz"], "files": {
            "words.tsv": {"sha256": "$sha", "bytes": 10}, "layouts/qwertz.xml": {"sha256": "$sha", "bytes": 2}}"""))
        assertEquals(PackFile(sha, 10), m.files["words.tsv"])
        assertEquals(setOf("words.tsv", "layouts/qwertz.xml"), m.files.keys)
        for (entry in LanguageEntry.entries) ok(manifest(""""files": {"${LanguageManifest.fileOf(entry)}": {"sha256": "$sha", "bytes": 1}}"""))
        for (name in listOf("../words.tsv", "/words.tsv", "words.txt", "model.bin", "classes.dex", "layouts/qwertz.xml", "layouts/../x.xml", "manifest.json")) {
            broken(manifest(""""files": {"$name": {"sha256": "$sha", "bytes": 1}}"""))
        }
        broken(manifest(""""files": {"words.tsv": {"sha256": "${sha.uppercase().replace('0', 'A')}", "bytes": 1}}"""))
        broken(manifest(""""files": {"words.tsv": {"sha256": "abc", "bytes": 1}}"""))
        broken(manifest(""""files": {"words.tsv": {"sha256": "$sha", "bytes": -1}}"""))
        broken(manifest(""""files": {"words.tsv": {"sha256": "$sha"}}"""))
        val huge = LanguageManifest.MAX_TOTAL_BYTES / 2 + 1
        broken(manifest(""""files": {"words.tsv": {"sha256": "$sha", "bytes": $huge}, "bigrams.tsv": {"sha256": "$sha", "bytes": $huge}}"""))
    }

    @Test
    fun `a pack without words on purpose says so, and lists none (#965)`() {
        assertFalse(ok(manifest()).layoutOnly)
        assertTrue(ok(manifest("\"layoutOnly\": true")).layoutOnly)
        // Files that need no word list may be there.
        ok(manifest(""""layoutOnly": true, "files": {"emoji.tsv": {"sha256": "$sha", "bytes": 1}}"""))
        for (name in listOf("words.tsv", "bigrams.tsv")) {
            val reason = broken(manifest(""""layoutOnly": true, "files": {"$name": {"sha256": "$sha", "bytes": 1}}"""))
            assertTrue(reason, reason.contains("the pack has $name"))
        }
        broken(manifest("\"layoutOnly\": false"))
    }

    @Test
    fun `the bytes must be UTF-8 JSON of a bounded size`() {
        val good = manifest().toByteArray()
        assertTrue(LanguageManifest.read(good) is ManifestResult.Ok)
        assertTrue(LanguageManifest.read(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + good) is ManifestResult.Broken)
        assertTrue(LanguageManifest.read(manifest().replace("Deutsch", "Deutsché").toByteArray(Charsets.ISO_8859_1)) is ManifestResult.Broken)
        val padded = manifest().replace("{", "{" + " ".repeat(LanguageManifest.MAX_BYTES))
        assertTrue(LanguageManifest.read(padded.toByteArray()) is ManifestResult.Broken)
        assertTrue(LanguageManifest.read(padded.byteInputStream()) is ManifestResult.Broken)
        assertTrue(LanguageManifest.read(good.inputStream()) is ManifestResult.Ok)
    }

    /**
     * The gate for manifest fields (#852): a new one fails here until it is listed with the format that
     * brought it, and [PackFormat.needed] asks that format of a pack that uses it.
     */
    @Test
    fun `every manifest field has the format that brought it`() {
        fun fields(type: Class<*>) = type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }.map { it.name }.toSet()
        assertEquals(
            setOf("format", "minFormat", "id", "version", "name", "englishName", "script", "rtl", "layouts",
                "defaultLayout", "longPress", "rules", "files", "credits", "license") + // format 1
                "layoutOnly", // format 5
            fields(LanguageManifest::class.java),
        )
        assertEquals(
            setOf("wordPrefixes", "nonFinalLetters", "hyphenParticles", "equivalentLetters", "finalForms", "wordMarks") + // format 1
                "rareSpellingSlipLength" + // format 2
                "gluedParticles" + // format 3
                "letterMarks" + // format 6
                setOf("nounCapitals", "compoundJoints", "digraphs", "offeredLetters") + // format 7
                "elidedParts", // format 8
            fields(LanguageRules::class.java),
        )
        // The tool that makes the catalogue (#936) refuses a field it does not know.
        val tool = StrictJson.parse(File(TestData.moduleDir, "../tools/packs/format.json").readText()) as Map<*, *>
        assertEquals(fields(LanguageManifest::class.java) + "kind", (tool["manifestFields"] as Map<*, *>).keys)
        assertEquals(fields(LanguageRules::class.java), (tool["ruleFields"] as Map<*, *>).keys)
        assertEquals(setOf("suffixes", "prefixes"), fields(HyphenParticles::class.java))
        assertEquals(setOf("sha256", "bytes"), fields(PackFile::class.java))
        assertEquals(setOf("name", "by", "license", "link", "note"), fields(PackCredit::class.java))
    }

    /** tools/packs/catalog.py (#936) refuses the manifests this reader refuses: both read these cases. */
    @Test
    fun `the catalogue tool's manifest cases are right`() {
        val tool = StrictJson.parse(File(TestData.moduleDir, "../tools/packs/format.json").readText()) as Map<*, *>
        val cases = tool["manifestCases"] as List<*>
        assertTrue(cases.isNotEmpty())
        for (case in cases) {
            val (extra, taken) = case as List<*>
            assertEquals("$extra", taken, LanguageManifest.read(manifest(extra as String)) is ManifestResult.Ok)
        }
    }

    @Test
    fun `a layout id is plain`() {
        assertTrue(LanguageManifest.isLanguageId("sr-Latn"))
        ok(manifest(""""layouts": ["qwertz", "de-neo", "t9"]"""))
        broken(manifest(""""layouts": ["de_neo"]"""))
        broken(manifest(""""layouts": ["-neo"]"""))
        broken(manifest(""""layouts": ["neo/x"]"""))
    }
}
