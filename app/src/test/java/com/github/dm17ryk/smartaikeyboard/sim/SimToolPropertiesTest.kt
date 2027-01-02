package com.github.dm17ryk.smartaikeyboard.sim

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How the simulator's Gradle tasks hand their `-P` properties to [SimTools]: a path is made absolute, a setting goes as
 * it is. A yes/no property among the paths arrives as ".../true" and is never read as yes (#1179).
 */
class SimToolPropertiesTest {

    @Test
    fun `fitTypist hands simOlderLogs over as it is, not as a path`() {
        val line = File("build.gradle.kts").readLines().single { it.startsWith("registerSimTool(\"fitTypist\"") }
        val (paths, settings) = Regex("(?:listOf|emptyList)\\(([^)]*)\\)").findAll(line).map { it.groupValues[1] }.toList()
        assertFalse(line, "\"simOlderLogs\"" in paths)
        assertTrue(line, "\"simOlderLogs\"" in settings)
    }
}
