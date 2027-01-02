package com.github.dm17ryk.smartaikeyboard.llm.catalog

import com.github.dm17ryk.smartaikeyboard.packs.LanguagePacks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.URL

/** The rules every catalogue and download request follows (#327). The token here is a made-up word. */
class HttpsTest {
    private val token = "not-a-real-token"

    @Test
    fun `only https links with a host are used`() {
        assertTrue(Https.isHttps("https://huggingface.co/a/b"))
        assertFalse(Https.isHttps("http://huggingface.co/a/b"))
        assertFalse(Https.isHttps("ftp://example.com/x.gguf"))
        assertFalse(Https.isHttps("file:///sdcard/x.gguf"))
        assertFalse(Https.isHttps("huggingface.co/a"))
        assertFalse(Https.isHttps(""))
    }

    @Test(expected = IOException::class)
    fun `a plain http link is refused before any connection`() {
        HttpsClient().open(HttpRequest("http://huggingface.co/api/models"))
    }

    @Test
    fun `the token goes to huggingface co only, never to the file storage or another host`() {
        assertEquals("Bearer $token", Https.authorization(URL("https://huggingface.co/api/models"), token))
        assertEquals("Bearer $token", Https.authorization(URL("https://HuggingFace.co/x"), " $token "))
        assertNull(Https.authorization(URL("https://cdn-lfs.huggingface.co/x"), token))
        assertNull(Https.authorization(URL("https://cas-bridge.xethub.hf.co/x"), token))
        assertNull(Https.authorization(URL("https://huggingface.co.evil.example/x"), token))
        assertNull(Https.authorization(URL("https://huggingface.co/x"), null))
        assertNull(Https.authorization(URL("https://huggingface.co/x"), "  "))
    }

    @Test
    fun `a redirect stays on https, and on its host where that is asked (#945)`() {
        val from = URL("https://packs.example/v1/a.zip")
        for (sameHost in listOf(true, false)) {
            assertEquals("https://packs.example/v2/b.zip", Https.redirect(from, "/v2/b.zip", sameHost))
            assertEquals("https://PACKS.example:443/b.zip", Https.redirect(from, "https://PACKS.example:443/b.zip", sameHost))
        }
        assertEquals("https://other.example/b.zip", Https.redirect(from, "https://other.example/b.zip", false))
        for (to in listOf("https://other.example/b.zip", "//other.example/b.zip", "https://packs.example.evil.example/", "https://packs.example:8443/b.zip")) {
            assertRefused(from, to, sameHost = true)
        }
        for (to in listOf("http://packs.example/b.zip", "ftp://packs.example/b.zip", "file:///b.zip")) {
            assertRefused(from, to, sameHost = true)
            assertRefused(from, to, sameHost = false)
        }
    }

    @Test
    fun `only a file of the spare address may be sent on to another host, and only to the storage of GitHub (#1040)`() {
        val exception = LanguagePacks.SPARE_REDIRECT
        val spare = URL(LanguagePacks.SPARE_CATALOG_ADDRESS)
        val storage = "https://release-assets.githubusercontent.com/github-production-release-asset/1/2?sp=r&sig=a%2Bb"
        assertEquals(storage, Https.redirect(spare, storage, true, exception))
        assertRefused(spare, storage, sameHost = true) // without the exception
        for (to in listOf(
            "https://objects.githubusercontent.com/a", "https://githubusercontent.com/a", "https://x.release-assets.githubusercontent.com/a",
            "https://release-assets.githubusercontent.com.evil.example/a", "https://release-assets.githubusercontent.com:8443/a",
            "https://user@release-assets.githubusercontent.com/a", "http://release-assets.githubusercontent.com/a", "https://packs.typegrain-sw.com/a",
        )) assertRefused(spare, to, sameHost = true, exception)
        for (from in listOf(
            LanguagePacks.CATALOG_ADDRESS, "https://github.com/TypeGrain-SW/SmartAIKeyboard/releases/download/v1/catalog.json",
            "https://github.com/TypeGrain-SW/SmartAIKeyboard/releases/download/language-packs/../v1/catalog.json",
            "https://github.com/TypeGrain-SW/SmartAIKeyboard/releases/download/language-packs/", "https://github.com.evil.example/catalog.json",
            "https://release-assets.githubusercontent.com/a",
        )) assertRefused(URL(from), if (from.contains("release-assets")) "https://other.example/a" else storage, sameHost = true, exception)
    }

    private fun assertRefused(from: URL, to: String, sameHost: Boolean, exception: Https.Redirect? = null) {
        val answer = runCatching { Https.redirect(from, to, sameHost, exception) }
        assertTrue("$to gave $answer", answer.exceptionOrNull() is IOException)
    }

    @Test
    fun `an answer's headers are read in any case and its length when given`() {
        val r = CatalogFixtures.response(200, ByteArray(3), mapOf("Content-Length" to "3", "ETag" to "\"v1\""))
        assertEquals("\"v1\"", r.header("etag"))
        assertEquals(3L, r.contentLength)
        assertEquals(-1L, CatalogFixtures.response(200).contentLength)
    }
}
