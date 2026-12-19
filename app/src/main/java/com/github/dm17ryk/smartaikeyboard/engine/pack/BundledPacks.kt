package com.github.dm17ryk.smartaikeyboard.engine.pack

/**
 * The manifests of the languages bundled with the app (#476): assets/langpacks/<id>/manifest.json,
 * the same schema a downloaded pack has. Their rules are the bundled languages' rules
 * ([KnownLanguages]), so the code holds no language's rules.
 *
 * Read through the class loader, which sees the APK's assets/ folder: the rules are needed where no
 * Context is at hand (text rules, any process), and the JVM tests read the same files from their
 * class path (app/build.gradle.kts). Each manifest is read once, when [KnownLanguages] is first used.
 */
object BundledPacks {
    /** The assets folder of the bundled manifests. */
    const val ASSETS_DIR = "langpacks"

    /** The class-loader path of [id]'s bundled manifest. */
    fun path(id: String): String = "assets/$ASSETS_DIR/$id/${PackSource.MANIFEST}"

    /**
     * The bundled manifest of [id]. The manifests are part of the app and a unit test reads every one,
     * so a missing or broken one is a build error, never a downloaded pack's fault: it throws.
     */
    fun manifest(id: String): LanguageManifest {
        val path = path(id)
        val stream = BundledPacks::class.java.classLoader?.getResourceAsStream(path)
            ?: throw IllegalStateException("the bundled manifest $path is missing")
        return when (val result = stream.use { LanguageManifest.read(it, expectedId = id) }) {
            is ManifestResult.Ok -> result.manifest
            else -> throw IllegalStateException("the bundled manifest $path is unreadable: $result")
        }
    }
}
