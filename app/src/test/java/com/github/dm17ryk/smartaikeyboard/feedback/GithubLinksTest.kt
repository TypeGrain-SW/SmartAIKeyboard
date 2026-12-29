package com.github.dm17ryk.smartaikeyboard.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class GithubLinksTest {

    @Test
    fun `a space is encoded as percent 20, never as a plus`() {
        assertEquals("a%20b", GithubLinks.encode("a b"))
        assertEquals("1%2B1", GithubLinks.encode("1+1"))
    }

    @Test
    fun `characters that would break the query are encoded`() {
        val encoded = GithubLinks.encode("a&b=c?d#e\nf/g")
        assertFalse(encoded.any { it in "&=?#\n/ " })
        assertEquals("a&b=c?d#e\nf/g", URLDecoder.decode(encoded, "UTF-8"))
    }

    @Test
    fun `non-Latin text is encoded as UTF-8`() {
        assertEquals("%D0%BF%D1%80%D0%B8", GithubLinks.encode("при"))
        assertEquals("%D7%A9", GithubLinks.encode("ש"))
    }

    @Test
    fun `an issue form names its template and fills fields by id`() {
        val url = GithubLinks.issueForm("bug.yml", listOf("build" to "1.0 (build 7)", "device" to "Pixel 9, Android 16"))
        assertEquals(
            "https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/new?template=bug.yml&build=1.0%20%28build%207%29&device=Pixel%209%2C%20Android%2016",
            url,
        )
    }

    @Test
    fun `a bug report fills in only the build and the phone`() {
        val url = GithubLinks.bugReport("1.2.3 (build 10203)", "Google Pixel 9, Android 16 (API 36)")
        assertEquals(
            "https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/new?template=bug.yml" +
                "&build=1.2.3%20%28build%2010203%29&device=Google%20Pixel%209%2C%20Android%2016%20%28API%2036%29",
            url,
        )
    }

    @Test
    fun `a feature request opens the feature form empty`() {
        assertEquals("https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/new?template=feature.yml", GithubLinks.featureRequest())
    }

    @Test
    fun `ideas and questions open a new discussion in their category`() {
        assertEquals("https://github.com/TypeGrain-SW/SmartAIKeyboard/discussions/new?category=ideas", GithubLinks.newDiscussion(GithubLinks.IDEAS))
        assertEquals("https://github.com/TypeGrain-SW/SmartAIKeyboard/discussions/new?category=q-a", GithubLinks.newDiscussion(GithubLinks.QUESTIONS))
    }

    @Test
    fun `wiki pages link to the wiki, Home to its front page`() {
        assertEquals("https://github.com/TypeGrain-SW/SmartAIKeyboard/wiki", GithubLinks.wikiPage("Home"))
        assertEquals("https://github.com/TypeGrain-SW/SmartAIKeyboard/wiki/Install-and-enable", GithubLinks.wikiPage("Install-and-enable"))
        assertEquals("https://github.com/TypeGrain-SW/SmartAIKeyboard/wiki/Home-ru", GithubLinks.wikiHome("ru"))
        for (hebrew in listOf("iw", "he")) assertEquals("https://github.com/TypeGrain-SW/SmartAIKeyboard/wiki/Home-he", GithubLinks.wikiHome(hebrew))
        for (other in listOf("en", "de", "")) assertEquals(GithubLinks.wikiPage("Home"), GithubLinks.wikiHome(other))
        assertEquals("https://github.com/TypeGrain-SW/SmartAIKeyboard/wiki/_pages", GithubLinks.ALL_WIKI_PAGES)
    }

    @Test
    fun `the wiki list starts at Home and names real page links`() {
        assertEquals("Home", GithubLinks.WIKI_PAGES.first().page)
        GithubLinks.WIKI_PAGES.forEach { page ->
            assertTrue(page.page, page.page.matches(Regex("[A-Za-z][A-Za-z-]*")))
            assertTrue(page.about.isNotBlank())
        }
        assertEquals(GithubLinks.WIKI_PAGES.size, GithubLinks.WIKI_PAGES.map { it.page }.toSet().size)
    }

    @Test
    fun `the legal documents come from one folder in the repository`() {
        assertEquals("https://github.com/TypeGrain-SW/SmartAIKeyboard/blob/master/docs/legal/privacy-policy.md", GithubLinks.PRIVACY_POLICY)
        assertEquals("https://github.com/TypeGrain-SW/SmartAIKeyboard/blob/master/docs/legal/terms-of-use.md", GithubLinks.TERMS_OF_USE)
    }

    @Test
    fun `each feedback kind opens its own GitHub place for Open on GitHub`() {
        assertEquals(GithubLinks.bugReport("1.0 (build 1)", "Pixel"), GithubLinks.forKind(FeedbackKind.BUG, "1.0 (build 1)", "Pixel"))
        assertEquals(GithubLinks.featureRequest(), GithubLinks.forKind(FeedbackKind.FEATURE, "1.0 (build 1)", "Pixel"))
        assertEquals(GithubLinks.newDiscussion(GithubLinks.IDEAS), GithubLinks.forKind(FeedbackKind.IDEA, "", ""))
        assertEquals(GithubLinks.newDiscussion(GithubLinks.QUESTIONS), GithubLinks.forKind(FeedbackKind.QUESTION, "", ""))
    }

    @Test
    fun `empty fields are left out`() {
        val url = GithubLinks.issueForm("feature.yml", listOf("build" to "", "device" to "x"))
        assertTrue(url.endsWith("?template=feature.yml&device=x"))
    }
}
