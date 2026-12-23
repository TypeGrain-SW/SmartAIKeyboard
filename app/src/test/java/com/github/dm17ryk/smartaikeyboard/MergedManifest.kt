package com.github.dm17ryk.smartaikeyboard

import java.io.File
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * The merged manifest of the build under test (#457), where the Android Gradle plugin's unit-test
 * config names it: src/main with src/full in testDebugUnitTest, with src/play in testPlayUnitTest.
 */
object MergedManifest {
    private const val ANDROID = "http://schemas.android.com/apk/res/android"

    fun file(): File {
        val config = Properties()
        val stream = javaClass.classLoader!!.getResourceAsStream("com/android/tools/test_config.properties")
            ?: error("no test_config.properties: unitTests.isIncludeAndroidResources is off")
        stream.use { config.load(it) }
        val path = config.getProperty("android_merged_manifest") ?: error("no android_merged_manifest in test_config.properties")
        // A path from the app module, where the tests run; tried from the repository root too.
        return listOf(File(path), File("app", path)).firstOrNull { it.isFile } ?: error("merged manifest not found: $path")
    }

    /** The package names the manifest's `<queries>` declare. */
    fun queriedPackages(): Set<String> = queried("package")

    /** The intent actions the manifest's `<queries>` declare. */
    fun queriedActions(): Set<String> = queried("action")

    /**
     * The `android:name` of every component marked `android:directBootAware="true"`: Android may start
     * it before the first unlock (#736). The application itself is named "application".
     */
    fun directBootAware(): Set<String> {
        val document = parse()
        return listOf("application", "activity", "activity-alias", "service", "receiver", "provider").flatMap { tag ->
            val found = document.getElementsByTagName(tag)
            (0 until found.length).map { found.item(it) as Element }
        }.filter { it.getAttributeNS(ANDROID, "directBootAware") == "true" }
            .map { it.getAttributeNS(ANDROID, "name").ifEmpty { it.tagName } }
            .toSet()
    }

    private fun parse() = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file())

    /** The `android:name` of every [tag] inside the manifest's `<queries>`. */
    private fun queried(tag: String): Set<String> {
        val document = parse()
        val queries = document.getElementsByTagName("queries")
        return (0 until queries.length).flatMap { q ->
            val found = (queries.item(q) as Element).getElementsByTagName(tag)
            (0 until found.length).map { (found.item(it) as Element).getAttributeNS(ANDROID, "name") }
        }.toSet()
    }
}
