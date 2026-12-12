package com.github.dm17ryk.smartaikeyboard.feedback

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every published build (#248) is made with the crash relay's address: the release workflow, the
 * dev-build workflow and tools/publish_dev.sh all read it from tools/crash-relay-url.txt. Plain test
 * builds pass none and keep the empty default.
 */
class CrashRelayBuildsTest {
    /** Tests run from the app module; the repository root is tried from there and from itself. */
    private fun repoFile(path: String): File =
        listOf("../$path", path).map(::File).firstOrNull { it.isFile }
            ?: error("$path not found from ${File(".").absolutePath}")

    @Test
    fun `the published relay address is one https address`() {
        val url = repoFile("tools/crash-relay-url.txt").readText().trim()
        // The same check as app/build.gradle.kts makes on -PcrashRelayUrl.
        assertTrue(url, Regex("https://[^\\s\"\\\\]+/v1/crash").matches(url))
    }

    @Test
    fun `every published build passes the relay address from that file`() {
        val pass = "-PcrashRelayUrl=\"\$(< tools/crash-relay-url.txt)\""
        listOf(
            ".github/workflows/release.yml" to ":app:assembleRelease",
            // The Google Play bundle (#180).
            ".github/workflows/release.yml" to ":app:bundlePlay",
            ".github/workflows/dev-build.yml" to ":app:assembleDebug",
            "tools/publish_dev.sh" to "assembleDebug",
        ).forEach { (path, task) ->
            val text = repoFile(path).readText().replace("\r\n", "\n")
            val build = text.substring(text.indexOf(task)).substringBefore("\n\n")
            assertTrue("$path builds without the relay address", build.contains(pass))
        }
    }

    @Test
    fun `plain test builds keep the empty default`() {
        assertTrue(!repoFile(".github/workflows/ci.yml").readText().contains("crashRelayUrl"))
    }
}
