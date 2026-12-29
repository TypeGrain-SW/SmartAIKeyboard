package com.github.dm17ryk.smartaikeyboard.engine.pack

import com.github.dm17ryk.smartaikeyboard.engine.LanguageEntry
import com.github.dm17ryk.smartaikeyboard.engine.LanguageRules
import com.github.dm17ryk.smartaikeyboard.engine.LanguageSource
import com.github.dm17ryk.smartaikeyboard.engine.LexiconFile
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * A language pack unpacked in a folder (#476): manifest.json and the files it lists ([LanguageManifest.fileOf],
 * layouts/<layout>.xml). Its [rules] come from the manifest; a file the manifest does not list is never
 * opened. Installing a pack (download, checking each file's SHA-256, unzipping) is not this class's
 * work: it reads a folder already checked.
 */
class PackSource(val dir: File, val manifest: LanguageManifest) : LanguageSource {

    override val id: String get() = manifest.id

    override val rules: LanguageRules get() = manifest.rules

    /**
     * Tells these files from any others (#965): another version is in another folder, and the same version
     * downloaded again after it was removed has a newer manifest.
     */
    val stamp: String = "${dir.path} ${File(dir, MANIFEST).lastModified()}"

    override fun open(entry: LanguageEntry): BufferedReader? =
        listed(LanguageManifest.fileOf(entry))?.bufferedReader(Charsets.UTF_8)

    /** The pack's own file of [layout] (layouts/<layout>.xml) for [KeyboardLoader.load]; null when it has none. The caller closes it. */
    fun openLayout(layout: String): InputStream? = listed(LanguageManifest.layoutFile(layout))?.inputStream()

    /** Whether the pack lists the file of [entry] and has it. */
    fun has(entry: LanguageEntry): Boolean = listed(LanguageManifest.fileOf(entry)) != null

    /**
     * The words and word pairs of this pack compiled on this phone (#993, PackLexicons): no file of the pack
     * itself, which cannot list one of this name. It goes when the pack goes.
     */
    val compiled: File get() = File(dir, "words.${LexiconFile.EXTENSION}")

    /** [name] in [dir] when the manifest lists it and it is there. */
    private fun listed(name: String): File? {
        if (name !in manifest.files) return null
        return File(dir, name).takeIf { it.isFile }
    }

    companion object {
        const val MANIFEST = "manifest.json"

        /**
         * The pack in [dir], or why there is none: [ManifestResult.Broken] for a missing or broken
         * manifest, or one of another language than [id]; [ManifestResult.TooNew] for a pack this app
         * is too old for. Never throws for a bad pack.
         */
        fun load(dir: File, id: String): Loaded {
            val file = File(dir, MANIFEST)
            if (!file.isFile) return Loaded(null, ManifestResult.Broken("no $MANIFEST in ${dir.name}"))
            val result = try {
                file.inputStream().use { LanguageManifest.read(it, expectedId = id) }
            } catch (e: IOException) {
                ManifestResult.Broken("$MANIFEST unreadable: ${e.message}")
            }
            return Loaded((result as? ManifestResult.Ok)?.let { PackSource(dir, it.manifest) }, result)
        }
    }

    /** What [load] found: the [source] when its manifest is [ManifestResult.Ok], and the [result] either way. */
    data class Loaded(val source: PackSource?, val result: ManifestResult)
}
