package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import com.github.dm17ryk.smartaikeyboard.engine.pack.PackSource
import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import java.io.File

/** Language packs without words, with the real letters and layouts of tools/langpacks/layouts (#981). */
object TestPacks {
    private val source = File(TestData.moduleDir.absoluteFile.normalize().parentFile, "tools/langpacks/layouts")
    private val rows = File(source, "languages.tsv").readLines().drop(1).map { it.split('\t') }.associateBy { it[0] }

    fun has(id: String) = id in rows

    /** The languages written in [script] ("Latn"). */
    fun ids(script: String): List<String> = rows.values.filter { it.getOrNull(2) == script }.map { it[0] }

    /** The pack of the language [id] ("es"), written into [dir]. */
    fun write(dir: File, id: String): PackSource {
        val (name, script, layouts, letters) = rows.getValue(id).drop(1)
        val own = layouts.split(' ').filter { it !in KeyboardLanguages.LATIN_LAYOUTS }
        File(dir, "layouts").mkdirs()
        val files = own.map { layout ->
            val file = LanguageManifest.layoutFile(layout)
            File(source, "$layout.xml").copyTo(File(dir, file), overwrite = true)
            """"$file": {"sha256": "${"0".repeat(64)}", "bytes": ${File(dir, file).length()}}"""
        }
        val longPress = letters.split('|').filter { it.isNotEmpty() }.joinToString { """"${it.substringBefore('=')}": "${it.substringAfter('=')} """" }
        File(dir, PackSource.MANIFEST).writeText(
            """{"format": 1, "kind": "language", "id": "$id", "version": 1, "name": "${NAMES[id] ?: name}", "englishName": "$name",
            "script": "$script", "layouts": [${layouts.split(' ').joinToString { "\"$it\"" }}], "longPress": {$longPress}, "files": {${files.joinToString()}}}""",
        )
        return PackSource.load(dir, id).let { it.source ?: error("$id: ${it.result}") }
    }

    /** Installs the packs of [ids] as the app's store keeps them, in place of those there. */
    fun install(context: Context, vararg ids: String) {
        clear(context)
        for (id in ids) write(File(folder(context), "$id/1").apply { mkdirs() }, id)
    }

    fun clear(context: Context) {
        folder(context).deleteRecursively()
        LanguagePacks.reset()
    }

    private fun folder(context: Context) = File(context.noBackupFilesDir, "langpacks")

    private val NAMES = mapOf("es" to "Español", "fr" to "Français", "pl" to "Polski", "sv" to "Svenska", "de" to "Deutsch", "uk" to "Українська")
}
