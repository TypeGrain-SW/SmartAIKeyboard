package com.github.dm17ryk.smartaikeyboard

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The store texts fit into Play Console, which refuses longer ones, and their headings say how long they are. */
class StoreListingTest {
    private val folder = listOf("docs/play-listing", "../docs/play-listing").map(::File).first { it.isDirectory }

    private val limits = mapOf("App name" to 30, "Short description" to 80, "Full description" to 4_000)

    private val block = Regex("^## ([^\n(]+) \\(([^)]+)\\)\n(?:(?!^## ).*\n)*?```text\n((?:(?!```).*\n)*)```", RegexOption.MULTILINE)

    @Test
    fun `each text of each listing is within the limit of its place, and its heading has the true count`() {
        val listings = folder.listFiles { file -> file.name.matches(Regex("listing-\\w+\\.md")) }.orEmpty()
        assertTrue("$listings", listings.size >= 3)
        for (listing in listings) {
            val texts = block.findAll(listing.readText().replace("\r\n", "\n")).associate { it.groupValues[1] to (it.groupValues[2] to it.groupValues[3].removeSuffix("\n")) }
            assertEquals(listing.name, limits.keys, texts.keys)
            for ((name, found) in texts) {
                val (heading, text) = found
                val limit = limits.getValue(name)
                assertTrue("${listing.name}, $name: ${text.length}", text.length in 1..limit)
                assertEquals("${listing.name}, $name", String.format(Locale.ROOT, "%,d / %,d", text.length, limit), heading)
            }
        }
    }
}
