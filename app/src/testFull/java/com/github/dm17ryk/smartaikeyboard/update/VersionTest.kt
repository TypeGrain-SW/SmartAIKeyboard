package com.github.dm17ryk.smartaikeyboard.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Versions compare the way SemVer 2.0 orders them, pre-releases included (#335). */
class VersionTest {

    private fun v(text: String) = Version.parse(text) ?: error("'$text' does not parse")

    @Test
    fun `a release tag and a version name parse alike`() {
        assertEquals(Version(0, 1, 0, listOf("beta", "1")), v("v0.1.0-beta.1"))
        assertEquals(Version(0, 1, 0, listOf("beta", "1")), v("0.1.0-beta.1"))
        assertEquals(Version(1, 2, 3), v("1.2.3"))
        assertEquals("0.1.0-beta.1", v("v0.1.0-beta.1").toString())
    }

    @Test
    fun `build metadata is ignored`() {
        assertEquals(0, v("1.2.3+abc").compareTo(v("1.2.3")))
    }

    @Test
    fun `what is not a version gives null`() {
        for (bad in listOf("", "v", "1.2", "1.2.3.4", "native-llm-1", "dev-42", "v1.2.x", "01.2.3", "1.2.3-", "1.2.3-beta..1", "1.2.3-be_ta")) {
            assertNull("'$bad' parsed", Version.parse(bad))
        }
    }

    @Test
    fun `numbers compare as numbers, not as text`() {
        assertTrue(v("0.10.0") > v("0.9.0"))
        assertTrue(v("1.0.0") > v("0.99.99"))
        assertTrue(v("0.1.10") > v("0.1.9"))
    }

    @Test
    fun `a pre-release comes before its release`() {
        assertTrue(v("0.1.0-beta.1") < v("0.1.0"))
        assertTrue(v("0.1.0") > v("0.1.0-rc.1"))
        assertTrue(v("0.1.0-beta.9") > v("0.0.9"))
    }

    @Test
    fun `pre-releases order by their identifiers`() {
        // The ladder from the SemVer 2.0 specification, item 11.
        val ladder = listOf(
            "1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta",
            "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0",
        ).map(::v)
        ladder.zipWithNext().forEach { (a, b) -> assertTrue("$a < $b", a < b) }
        assertEquals(ladder, ladder.shuffled(java.util.Random(7)).sorted())
    }

    @Test
    fun `beta 2 is newer than beta 1, and equal versions are equal`() {
        assertTrue(v("v0.1.0-beta.2") > v("0.1.0-beta.1"))
        assertEquals(0, v("v0.1.0-beta.2").compareTo(v("0.1.0-beta.2")))
    }

    @Test
    fun `a version knows when it is a pre-release`() {
        assertTrue(v("0.1.0-beta.1").isPrerelease)
        assertTrue(v("0.1.0-dev").isPrerelease)
        assertFalse(v("0.1.0").isPrerelease)
    }
}
