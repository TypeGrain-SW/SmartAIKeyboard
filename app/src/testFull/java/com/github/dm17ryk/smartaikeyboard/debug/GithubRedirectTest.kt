package com.github.dm17ryk.smartaikeyboard.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL

/** GitHub's redirects are followed, and the token goes to https://api.github.com only (#307). */
class GithubRedirectTest {
    private val old = URL("https://api.github.com/repos/someone/debug/contents/logs/a.txt")

    @Test
    fun `moved, temporary and permanent redirects are followed`() {
        listOf(301, 302, 307, 308).forEach { assertTrue("$it", GithubRedirect.isRedirect(it)) }
    }

    @Test
    fun `other answers are not redirects`() {
        listOf(200, 201, 204, 300, 303, 304, 404, 422).forEach { assertFalse("$it", GithubRedirect.isRedirect(it)) }
    }

    @Test
    fun `a moved repository's new address is read from Location`() {
        val moved = "https://api.github.com/repositories/123/contents/logs/a.txt"
        assertEquals(URL(moved), GithubRedirect.next(old, moved))
    }

    @Test
    fun `a relative Location is resolved against the request`() {
        assertEquals(URL("https://api.github.com/repositories/123/contents/x"), GithubRedirect.next(old, "/repositories/123/contents/x"))
    }

    @Test
    fun `no Location, or one that is no web address, leads nowhere`() {
        assertNull(GithubRedirect.next(old, null))
        assertNull(GithubRedirect.next(old, "  "))
        assertNull(GithubRedirect.next(old, "file:///data/local/tmp/x"))
        assertNull(GithubRedirect.next(old, "ftp://api.github.com/x"))
    }

    @Test
    fun `a redirect to plain http is refused (#363)`() {
        assertNull(GithubRedirect.next(old, "http://api.github.com/repositories/123/contents/x"))
        assertNull(GithubRedirect.next(old, "HTTP://objects.githubusercontent.com/a?sig=1"))
        assertNull(GithubRedirect.next(URL("${DebugRepo.API}/releases/assets/1"), "http://release-assets.githubusercontent.com/x"))
    }

    @Test
    fun `https redirects to GitHub's hosts are still followed`() {
        listOf(
            "https://api.github.com/repositories/123/contents/x",
            "https://objects.githubusercontent.com/github-production-release-asset/1/2?sig=1",
            "https://release-assets.githubusercontent.com/x",
        ).forEach { assertEquals(it, URL(it), GithubRedirect.next(old, it)) }
    }

    @Test
    fun `the token goes to the API over https`() {
        assertTrue(GithubRedirect.sendsToken(old))
        assertTrue(GithubRedirect.sendsToken(URL("https://API.GitHub.com/repositories/123")))
        assertTrue(GithubRedirect.sendsToken(URL("https://api.github.com:443/repositories/123")))
    }

    @Test
    fun `the token never goes to asset storage or other hosts`() {
        listOf(
            "https://objects.githubusercontent.com/github-production-release-asset/1/2",
            "https://release-assets.githubusercontent.com/x",
            "https://github.com/someone/debug",
            "https://api.github.com.example.com/repos/x",
            "https://example.com/api.github.com/repos/x",
        ).forEach { assertFalse(it, GithubRedirect.sendsToken(URL(it))) }
    }

    @Test
    fun `the token never goes over plain http, to another port or with user info`() {
        assertFalse(GithubRedirect.sendsToken(URL("http://api.github.com/repos/x")))
        assertFalse(GithubRedirect.sendsToken(URL("https://api.github.com:8443/repos/x")))
        assertFalse(GithubRedirect.sendsToken(URL("https://user@api.github.com/repos/x")))
    }

    @Test
    fun `a redirect to storage is followed without the token`() {
        val storage = GithubRedirect.next(URL("${DebugRepo.API}/releases/assets/1"), "https://objects.githubusercontent.com/a?sig=1")!!
        assertFalse(GithubRedirect.sendsToken(storage))
    }
}
