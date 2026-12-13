package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.debug.DebugRepo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

/**
 * The Debug page's texts and the token guide (#307) come from the debug repository's one name: they
 * read right for any owner: the one it has now and the one it had before.
 */
class TokenGuideTest {
    private val repos = listOf(MOVED, FORMER)

    @Test
    fun `the debug repository is the organization's`() {
        assertEquals(MOVED, DebugRepo.REPO)
        assertEquals("TypeGrain-SW", DebugRepo.ownerOf())
        assertEquals("SmartAIKeyboard-debug", DebugRepo.nameOf())
        assertEquals("https://api.github.com/repos/TypeGrain-SW/SmartAIKeyboard-debug", DebugRepo.API)
        assertFalse(allText(TokenGuide()).contains("dm17ryk"))
    }

    /** Every word of the guide and the Debug page for [repo], pictures included. */
    private fun allText(guide: TokenGuide): String = (
        listOf(guide.records, guide.never, guide.where, guide.stop, guide.devBuilds, guide.tokenIntro, guide.guideIntro) +
            guide.steps.flatMap { step ->
                listOfNotNull(step.title, step.text, step.button, step.picture.address, TokenGuide.describe(step.picture)) +
                    step.picture.parts.map { it.toString() }
            }
        ).joinToString("\n")

    private fun query(url: String): Map<String, String> = URI(url).rawQuery.split("&").associate {
        val (k, v) = it.split("=", limit = 2)
        k to URLDecoder.decode(v, "UTF-8")
    }

    @Test
    fun `the texts name the organization and the repository from the one constant`() {
        for (repo in repos) {
            val (org, name) = repo.split("/")
            val text = allText(TokenGuide(repo))
            assertTrue(repo, text.contains("the $org organization"))
            assertTrue(repo, text.contains(repo))
            assertTrue(repo, text.contains("pick $name"))
            val other = repos.first { it != repo }.substringBefore('/')
            assertFalse("$repo: the guide names $other", text.contains(other))
        }
    }

    @Test
    fun `the new token link fills in what GitHub documents, for the repository's owner`() {
        for (repo in repos) {
            val url = TokenGuide(repo).url(GuideAction.NEW_TOKEN)!!
            assertTrue(url, url.startsWith("https://github.com/settings/personal-access-tokens/new?"))
            val q = query(url)
            assertEquals(setOf("name", "description", "target_name", "expires_in", "contents"), q.keys)
            assertEquals(repo.substringBefore('/'), q["target_name"])
            assertEquals("read", q["contents"])
            assertTrue("name up to 40 characters", q.getValue("name").length <= 40)
            assertTrue("description up to 1024 characters", q.getValue("description").length <= 1024)
            assertTrue(q.getValue("description").contains(repo))
            assertTrue("expiry from 1 to 366 days", q.getValue("expires_in").toInt() in 1..366)
            assertFalse("spaces are %20, not +", url.contains("+"))
        }
    }

    @Test
    fun `the invitation and token list links`() {
        assertEquals("https://github.com/orgs/TypeGrain-SW/invitation", TokenGuide(MOVED).url(GuideAction.INVITATION))
        assertEquals("https://github.com/settings/personal-access-tokens", TokenGuide().url(GuideAction.TOKENS))
        assertNull("the Debug page is a page of the app", TokenGuide().url(GuideAction.DEBUG_PAGE))
    }

    @Test
    fun `the steps say the field names as GitHub shows them`() {
        val text = allText(TokenGuide())
        listOf(
            "Token name", "Description", "Resource owner", "Expiration", "Repository access",
            "Only select repositories", "Selected repositories", "Permissions", "Contents", "Read-only",
            "Generate token", "Fine-grained tokens", "Developer settings", "Save token", "Check for update", "Delete token",
        ).forEach { assertTrue("the guide does not say \"$it\"", text.contains(it)) }
    }

    @Test
    fun `each picture points out something, numbered from 1 without gaps`() {
        TokenGuide().steps.forEach { step ->
            val marks = step.picture.parts.map { it.mark }.filter { it > 0 }
            assertEquals(step.title, (1..marks.size).toList(), marks.sorted())
        }
    }

    @Test
    fun `a picture is described in words for TalkBack`() {
        val step = TokenGuide(MOVED).steps.first()
        assertEquals("Picture of github.com/orgs/TypeGrain-SW/invitation. 1: Join TypeGrain-SW", TokenGuide.describe(step.picture))
    }

    @Test
    fun `after the move the guide reads with the organization as written`() {
        val guide = TokenGuide(MOVED)
        assertEquals("Join the TypeGrain-SW organization", guide.steps.first().title)
        assertTrue(guide.guideIntro.contains("it can only read one repository, TypeGrain-SW/SmartAIKeyboard-debug"))
        assertTrue(guide.steps[2].text.startsWith("Resource owner must be TypeGrain-SW."))
        assertEquals("TypeGrain-SW", query(guide.url(GuideAction.NEW_TOKEN)!!)["target_name"])
    }

    @Test
    fun `the guide is a page of Debug, not of the home list`() {
        assertEquals(SettingsPage.DEBUG, SettingsPage.TOKEN_GUIDE.parent)
        assertFalse(SettingsPage.TOKEN_GUIDE in SettingsPage.home)
    }

    @Test
    fun `the token is for dev builds only, read-only, and logs go through the crash relay`() {
        val guide = TokenGuide()
        val text = allText(guide)
        assertFalse(text.contains("Read and write"))
        assertFalse(Regex("upload", RegexOption.IGNORE_CASE).containsMatchIn(text))
        assertTrue(guide.where.contains("includes the words and text you type"))
        assertTrue(guide.where.contains("crash relay"))
        assertTrue(guide.tokenIntro.contains("Logs do not need it"))
    }

    @Test
    fun `dev builds come from the relay with no token, and cannot update a release install (#338)`() {
        val guide = TokenGuide()
        assertTrue(guide.devBuilds.contains("crash relay, with no token"))
        assertTrue(guide.devBuilds.contains("dev key"))
        assertTrue(guide.devBuilds.contains("cannot update each other"))
        assertTrue(guide.tokenIntro.startsWith("Needed only while the relay has no dev build"))
        assertTrue(guide.stop.contains("Debug mode off also stops dev builds from the relay"))
    }

    @Test
    fun `no real token is in the pictures`() {
        val text = allText(TokenGuide())
        assertFalse(Regex("github_pat_[A-Za-z0-9_]{20,}").containsMatchIn(text))
    }

    private companion object {
        /** Where the debug repository is now (#307). */
        const val MOVED = "TypeGrain-SW/SmartAIKeyboard-debug"

        /** Where it was before the move. */
        const val FORMER = "dm17ryk/SmartAIKeyboard-debug"
    }
}
