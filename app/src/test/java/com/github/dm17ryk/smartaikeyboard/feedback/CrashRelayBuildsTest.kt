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
            // The unit tests run without it (#180): some check a build without a relay.
            assertTrue("$path runs unit tests with the relay address: ${build.lines().first()}", "UnitTest" !in build)
        }
    }

    @Test
    fun `the published builds' unit tests run without the relay address`() {
        listOf(".github/workflows/release.yml", ".github/workflows/dev-build.yml").forEach { path ->
            val text = repoFile(path).readText().replace("\r\n", "\n")
            // Each step is a block between blank lines: one that runs unit tests must not pass the address.
            text.split("\n\n").filter { "UnitTest" in it }.forEach { step ->
                assertTrue("$path: unit tests with the relay address:\n$step", "crashRelayUrl" !in step)
            }
        }
    }

    @Test
    fun `plain test builds keep the empty default`() {
        assertTrue(!repoFile(".github/workflows/ci.yml").readText().contains("crashRelayUrl"))
    }
}
