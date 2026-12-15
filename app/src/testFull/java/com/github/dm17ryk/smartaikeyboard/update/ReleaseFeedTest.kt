package com.github.dm17ryk.smartaikeyboard.update

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** GitHub's list of releases read into [Release]s (#335); org.json needs Robolectric. */
@RunWith(RobolectricTestRunner::class)
class ReleaseFeedTest {

    private val json = """
        [
          {"tag_name": "v0.1.0-beta.2", "prerelease": true, "draft": false, "body": "## What's Changed\n* a fix",
           "assets": [
             {"id": 11, "name": "Typegrain-0.1.0-beta.2.apk", "size": 52000000, "browser_download_url": "https://github.com/x"},
             {"id": 12, "name": "Typegrain-0.1.0-beta.2.apk.sha256sum", "size": 93}
           ]},
          {"tag_name": "native-llm-3", "prerelease": false, "draft": false, "body": null, "assets": []},
          {"tag_name": "v0.0.9", "draft": true}
        ]
    """.trimIndent()

    @Test
    fun `releases, their marks and their files are read`() {
        val releases = ReleaseFeed.parse(json)
        assertEquals(listOf("v0.1.0-beta.2", "native-llm-3", "v0.0.9"), releases.map { it.tag })
        val beta = releases[0]
        assertEquals(true, beta.prerelease)
        assertEquals(false, beta.draft)
        assertEquals("## What's Changed\n* a fix", beta.notes)
        assertEquals(
            listOf(ReleaseAsset(11, "Typegrain-0.1.0-beta.2.apk", 52_000_000), ReleaseAsset(12, "Typegrain-0.1.0-beta.2.apk.sha256sum", 93)),
            beta.assets,
        )
        assertEquals("", releases[1].notes)
        assertEquals(true, releases[2].draft)
        assertEquals(emptyList<ReleaseAsset>(), releases[2].assets)
    }

    @Test
    fun `the parsed feed offers the next beta`() {
        val offer = ReleaseChoice.choose(ReleaseFeed.parse(json), Version.parse("0.1.0-beta.1")!!, betas = false)!!
        assertEquals("v0.1.0-beta.2", offer.tag)
        assertEquals(11L, offer.apk.id)
        assertEquals(12L, offer.checksum.id)
    }
}
