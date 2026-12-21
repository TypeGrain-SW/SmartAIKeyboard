package com.github.dm17ryk.smartaikeyboard.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which published release a release build is offered, and which of its files it downloads (#335). */
class ReleaseChoiceTest {

    private var nextId = 1L

    /** A release as release.yml publishes it: the APK and its .sha256sum next to it. */
    private fun published(tag: String, prerelease: Boolean = tag.contains('-'), draft: Boolean = false): Release {
        val apk = "Typegrain-${tag.removePrefix("v")}.apk"
        return Release(
            tag = tag, prerelease = prerelease, draft = draft, notes = "Notes of $tag",
            assets = listOf(ReleaseAsset(nextId++, apk, 1000), ReleaseAsset(nextId++, "$apk.sha256sum", 90)),
        )
    }

    private fun v(text: String) = Version.parse(text)!!

    private fun choose(releases: List<Release>, installed: String, betas: Boolean = false) =
        ReleaseChoice.choose(releases, v(installed), betas)

    @Test
    fun `a newer release is offered with its APK and checksum`() {
        val offer = choose(listOf(published("v0.2.0"), published("v0.1.0")), "0.1.0")!!
        assertEquals(v("0.2.0"), offer.version)
        assertEquals("v0.2.0", offer.tag)
        assertEquals("Typegrain-0.2.0.apk", offer.apk.name)
        assertEquals("Typegrain-0.2.0.apk.sha256sum", offer.checksum.name)
        assertEquals("Notes of v0.2.0", offer.notes)
    }

    @Test
    fun `the lower-case APK name release yml publishes for Obtainium is offered`() {
        // release.yml names the asset typegrain-<version>.apk (#457), which Obtainium's filter matches.
        val release = Release(
            tag = "v0.3.0", prerelease = false, draft = false, notes = "",
            assets = listOf(ReleaseAsset(7, "typegrain-0.3.0.apk", 1000), ReleaseAsset(8, "typegrain-0.3.0.apk.sha256sum", 90)),
        )
        val offer = choose(listOf(release, published("v0.2.0")), "0.1.0")!!
        assertEquals(v("0.3.0"), offer.version)
        assertEquals("typegrain-0.3.0.apk", offer.apk.name)
        assertEquals("typegrain-0.3.0.apk.sha256sum", offer.checksum.name)
    }

    @Test
    fun `nothing is offered when the installed version is the newest`() {
        assertNull(choose(listOf(published("v0.2.0"), published("v0.1.0")), "0.2.0"))
        assertNull(choose(listOf(published("v0.1.0")), "0.2.0"))
        assertNull(choose(emptyList(), "0.1.0"))
    }

    @Test
    fun `the newest is offered, whatever order GitHub lists them in`() {
        val releases = listOf(published("v0.1.1"), published("v0.3.0"), published("v0.2.0"))
        assertEquals(v("0.3.0"), choose(releases, "0.1.0")!!.version)
    }

    @Test
    fun `a beta install is offered the next beta`() {
        // The acceptance case of #335: a phone on v0.1.0-beta.1 is offered beta.2 once it is published.
        val releases = listOf(published("v0.1.0-beta.2"), published("v0.1.0-beta.1"))
        assertEquals(v("0.1.0-beta.2"), choose(releases, "0.1.0-beta.1")!!.version)
    }

    @Test
    fun `a release install is not offered pre-releases unless Beta versions is on`() {
        val releases = listOf(published("v0.3.0-beta.1"), published("v0.2.0"), published("v0.1.0"))
        assertEquals(v("0.2.0"), choose(releases, "0.1.0")!!.version)
        assertEquals(v("0.3.0-beta.1"), choose(releases, "0.1.0", betas = true)!!.version)
        assertNull(choose(releases, "0.2.0"))
    }

    @Test
    fun `GitHub's pre-release mark counts too`() {
        val marked = published("v0.3.0", prerelease = true)
        assertNull(choose(listOf(marked), "0.2.0"))
        assertEquals(v("0.3.0"), choose(listOf(marked), "0.2.0", betas = true)!!.version)
    }

    @Test
    fun `a beta install is offered the final release of its version`() {
        assertEquals(v("0.1.0"), choose(listOf(published("v0.1.0"), published("v0.1.0-beta.2")), "0.1.0-beta.2")!!.version)
    }

    @Test
    fun `drafts and tags that are not versions are skipped`() {
        val llm = Release("native-llm-3", prerelease = false, draft = false, notes = "",
            assets = listOf(ReleaseAsset(90, "typegrain-llm-3.zip", 5)))
        val releases = listOf(published("v0.9.0", draft = true), llm, published("v0.2.0"))
        assertEquals(v("0.2.0"), choose(releases, "0.1.0")!!.version)
    }

    @Test
    fun `a release without its checksum or without an APK is skipped`() {
        val noChecksum = published("v0.3.0").let { it.copy(assets = it.assets.filterNot { a -> a.name.endsWith(".sha256sum") }) }
        val noApk = published("v0.4.0").let { it.copy(assets = it.assets.filterNot { a -> a.name.endsWith(".apk") }) }
        assertEquals(v("0.2.0"), choose(listOf(noApk, noChecksum, published("v0.2.0")), "0.1.0")!!.version)
        assertNull(choose(listOf(noApk, noChecksum), "0.1.0"))
    }

    @Test
    fun `the APK paired with a checksum is taken when there are several`() {
        val release = Release(
            "v0.2.0", prerelease = false, draft = false, notes = "",
            assets = listOf(
                ReleaseAsset(1, "other.apk", 10),
                ReleaseAsset(2, "Typegrain-0.2.0.apk", 10),
                ReleaseAsset(3, "Typegrain-0.2.0.apk.sha256sum", 10),
            ),
        )
        val offer = choose(listOf(release), "0.1.0")!!
        assertEquals(2L, offer.apk.id)
        assertEquals(3L, offer.checksum.id)
    }

    @Test
    fun `pre-releases are offered when the install is one or Beta versions is on`() {
        assertEquals(true, ReleaseChoice.offersPrereleases(v("0.1.0-beta.1"), betas = false))
        assertEquals(true, ReleaseChoice.offersPrereleases(v("0.1.0"), betas = true))
        assertEquals(false, ReleaseChoice.offersPrereleases(v("0.1.0"), betas = false))
    }

    @Test
    fun `an offer keeps whether it is a pre-release, by GitHub's mark or its version`() {
        assertEquals(true, choose(listOf(published("v0.3.0", prerelease = true)), "0.2.0", betas = true)!!.prerelease)
        assertEquals(true, choose(listOf(published("v0.3.0-beta.1", prerelease = false)), "0.2.0", betas = true)!!.prerelease)
        assertEquals(false, choose(listOf(published("v0.3.0")), "0.2.0")!!.prerelease)
    }

    @Test
    fun `a kept beta offer is dropped once Beta versions is off`() {
        // Codex on #340: Beta on, a beta found, Beta off while offline. The failed check leaves the
        // offer kept, and it must not be offered or installed any more.
        val beta = choose(listOf(published("v0.3.0-beta.1")), "0.2.0", betas = true)!!
        assertNull(ReleaseChoice.stillOffered(beta, v("0.2.0"), betas = false))
        assertEquals(beta, ReleaseChoice.stillOffered(beta, v("0.2.0"), betas = true))
        // A pre-release build takes pre-releases anyway.
        assertEquals(beta, ReleaseChoice.stillOffered(beta, v("0.2.0-beta.1"), betas = false))
    }

    @Test
    fun `a kept offer marked pre-release by GitHub only is dropped too`() {
        val marked = choose(listOf(published("v0.3.0", prerelease = true)), "0.2.0", betas = true)!!
        assertNull(ReleaseChoice.stillOffered(marked, v("0.2.0"), betas = false))
    }

    @Test
    fun `a kept offer stands only while it is newer than the installed version`() {
        val offer = choose(listOf(published("v0.3.0")), "0.2.0")!!
        assertEquals(offer, ReleaseChoice.stillOffered(offer, v("0.2.0"), betas = false))
        assertNull(ReleaseChoice.stillOffered(offer, v("0.3.0"), betas = false))
        assertNull(ReleaseChoice.stillOffered(null, v("0.2.0"), betas = true))
    }

    /** A release of the old application id (#456): its checksum is `<apk>.sha256`, as the bridge's is. */
    private fun oldId(tag: String): Release {
        val apk = "Typegrain-${tag.removePrefix("v")}.apk"
        return Release(tag, prerelease = false, draft = false, notes = "",
            assets = listOf(ReleaseAsset(nextId++, apk, 1000), ReleaseAsset(nextId++, "$apk.sha256", 90)))
    }

    @Test
    fun `a release of the old application id is never offered`() {
        // The bridge (#456) and the releases before it: another app, which these builds cannot install over.
        assertNull(choose(listOf(oldId("v0.9.0")), "0.1.0"))
        assertEquals(v("0.2.0"), choose(listOf(oldId("v0.9.0"), published("v0.2.0")), "0.1.0")!!.version)
    }

    @Test
    fun `the bridge installs the new id's newest release, whatever its version`() {
        val releases = listOf(oldId("v0.9.0"), published("v0.3.0"), published("v0.2.0"), published("v0.4.0-beta.1"))
        assertEquals(v("0.3.0"), ReleaseChoice.moveTarget(releases, prereleases = false)!!.version)
        assertEquals(v("0.4.0-beta.1"), ReleaseChoice.moveTarget(releases, prereleases = true)!!.version)
        assertEquals("Typegrain-0.3.0.apk.sha256sum", ReleaseChoice.moveTarget(releases, prereleases = false)!!.checksum.name)
        assertNull(ReleaseChoice.moveTarget(listOf(oldId("v0.9.0"), published("v1.0.0", draft = true)), prereleases = true))
    }

    @Test
    fun `notes become plain text, cut at a limit`() {
        val md = "## What's Changed\n* feat: a thing by @someone in https://github.com/x/y/pull/1\n\n\n* fix: another\n"
        assertEquals("What's Changed\n• feat: a thing by @someone in https://github.com/x/y/pull/1\n\n• fix: another", ReleaseNotes.plain(md, 500))
        assertEquals("What's…", ReleaseNotes.plain(md, 7))
    }
}
