package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.update.ApkChecksum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Dev builds through the crash relay (#338): latest.json, relay first or the token, and the checksum. */
@RunWith(RobolectricTestRunner::class) // org.json is Android's
class DevChannelTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val apkBytes = "PK\u0003\u0004 a dev build".toByteArray()
    private val sha = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }

    private fun latestJson(
        code: Long = 29951445,
        sha256: String = sha,
        size: Long = apkBytes.size.toLong(),
        url: String = "/v1/dev/$code.apk",
    ) = """{"versionCode":$code,"versionName":"dev-$code-8e3cc50","commit":"8e3cc500","notes":"master, commit 8e3cc50",""" +
        """"sha256":"$sha256","size":$size,"url":"$url"}"""

    private val build get() = DevChannel.parse(latestJson())!!

    @Test
    fun `the dev channel is on the crash relay's address`() {
        assertEquals(LATEST, DevChannel.latestUrl("https://crash-relay.example.workers.dev/v1/crash", OLD_ID, OLD_ID))
        assertEquals(LATEST, DevChannel.latestUrl(" https://crash-relay.example.workers.dev/ ", OLD_ID, OLD_ID))
        assertEquals("", DevChannel.latestUrl("", OLD_ID, OLD_ID))
    }

    @Test
    fun `each application id has its own newest build, the old id the one its installs read (#456)`() {
        assertEquals("$LATEST-$NEW_ID", DevChannel.latestUrl("https://crash-relay.example.workers.dev/v1/crash", NEW_ID, OLD_ID))
    }

    @Test
    fun `a build that names another application id is never installed (#456)`() {
        val other = DevLatest.Found(DevChannel.parse(latestJson().dropLast(1) + ""","package":"$OLD_ID"}""")!!)
        assertEquals(OLD_ID, other.build.packageName)
        assertEquals(
            DevPlan.Stop("The relay's newest dev build is for $OLD_ID, not this app"),
            DevChannel.plan(other, installed = 1, hasToken = true, packageName = NEW_ID),
        )
        // Its own id, or a latest.json that names none (written before #456), installs as before.
        val own = DevLatest.Found(DevChannel.parse(latestJson().dropLast(1) + ""","package":"$NEW_ID"}""")!!)
        assertEquals(DevPlan.Install(own.build), DevChannel.plan(own, installed = 1, hasToken = true, packageName = NEW_ID))
        assertEquals(DevPlan.Install(build), DevChannel.plan(DevLatest.Found(build), installed = 1, hasToken = true, packageName = NEW_ID))
    }

    @Test
    fun `latest json is read with every field`() {
        val b = DevChannel.parse(latestJson().replace(sha, sha.uppercase()))!!
        assertEquals(29951445L, b.versionCode)
        assertEquals("dev-29951445-8e3cc50", b.versionName)
        assertEquals("8e3cc500", b.commit)
        assertEquals("master, commit 8e3cc50", b.notes)
        assertEquals("the hash is kept in lowercase", sha, b.sha256)
        assertEquals(apkBytes.size.toLong(), b.size)
        assertEquals("/v1/dev/29951445.apk", b.url)
    }

    @Test
    fun `optional text fields may be missing or null`() {
        val b = DevChannel.parse("""{"versionCode":7,"versionName":null,"sha256":"$sha","size":10,"url":"/v1/dev/7.apk"}""")!!
        assertEquals("", b.versionName)
        assertEquals("", b.commit)
        assertEquals("", b.notes)
    }

    @Test
    fun `a latest json without a usable build is refused`() {
        listOf(
            "", "[]", "not json", "{}",
            latestJson(code = 0),
            latestJson(code = -5),
            latestJson(sha256 = "abc"),
            latestJson(sha256 = "z".repeat(64)),
            latestJson(size = 0),
            latestJson(size = DevChannel.MAX_APK_BYTES + 1),
            latestJson(url = ""),
            """{"versionCode":7,"sha256":"$sha","size":10}""",
        ).forEach { assertNull(it, DevChannel.parse(it)) }
    }

    @Test
    fun `the relay's answer becomes found, none or failed`() {
        assertEquals(DevLatest.Found(build), DevChannel.answerOf(200, latestJson()))
        assertEquals(DevLatest.None, DevChannel.answerOf(404, """{"error":"no dev build published","code":"not_found"}"""))
        assertTrue(DevChannel.answerOf(200, "{}") is DevLatest.Failed)
        assertEquals(DevLatest.Failed("the relay answered 500"), DevChannel.answerOf(500, ""))
        assertEquals(DevLatest.Failed("the relay answered 429"), DevChannel.answerOf(429, ""))
    }

    @Test
    fun `the relay comes first, a newer build installs, the same or an older one is up to date`() {
        val found = DevLatest.Found(build)
        assertEquals(DevPlan.Install(build), DevChannel.plan(found, installed = 29951444, hasToken = true))
        assertEquals(DevPlan.UpToDate(29951445), DevChannel.plan(found, installed = 29951445, hasToken = true))
        assertEquals(DevPlan.UpToDate(29960000), DevChannel.plan(found, installed = 29960000, hasToken = false))
    }

    @Test
    fun `the token is asked only when the relay has no dev build or the channel is off`() {
        assertEquals(DevPlan.GithubToken, DevChannel.plan(DevLatest.None, 1, hasToken = true))
        assertEquals(DevPlan.Stop("No dev build on the relay yet"), DevChannel.plan(DevLatest.None, 1, hasToken = false))
        assertEquals(DevPlan.GithubToken, DevChannel.plan(DevLatest.Off("why"), 1, hasToken = true))
        assertEquals(DevPlan.Stop("why"), DevChannel.plan(DevLatest.Off("why"), 1, hasToken = false))
        // A relay that fails is asked again next time; the token is not a way around it.
        assertEquals(DevPlan.Stop("Update check failed: down"), DevChannel.plan(DevLatest.Failed("down"), 1, hasToken = true))
    }

    @Test
    fun `Debug mode on is the dev channel on, in a dev build with a relay`() {
        assertNull(DevChannel.offReason(debugMode = true, devBuild = true, relay = true))
        assertEquals("Turn on Debug mode to get dev builds", DevChannel.offReason(debugMode = false, devBuild = true, relay = true))
        assertEquals("This build has no crash relay", DevChannel.offReason(debugMode = true, devBuild = true, relay = false))
        assertEquals("Dev builds install only over a dev build", DevChannel.offReason(debugMode = true, devBuild = false, relay = true))
    }

    @Test
    fun `the APK is taken only from the relay itself, under v1 dev`() {
        assertEquals("$BASE/v1/dev/29951445.apk", DevChannel.apkUrl(LATEST, build))
        assertEquals("$BASE/v1/dev/29951445.apk", DevChannel.apkUrl(LATEST, build.copy(url = "$BASE/v1/dev/29951445.apk")))
        listOf(
            "https://evil.example/v1/dev/29951445.apk",
            "http://crash-relay.example.workers.dev/v1/dev/29951445.apk",
            "https://crash-relay.example.workers.dev:8443/v1/dev/29951445.apk",
            "https://user@crash-relay.example.workers.dev/v1/dev/29951445.apk",
            "/v1/logs/x.apk",
            "/v1/dev/29951445.apk?x=1",
            "/v1/dev/29951445.txt",
            "//evil.example/v1/dev/1.apk",
        ).forEach { assertNull(it, DevChannel.apkUrl(LATEST, build.copy(url = it))) }
        assertNull(DevChannel.apkUrl("not a url", build))
    }

    @Test
    fun `a download matches only with the size and the SHA-256 of latest json`() {
        val apk = tmp.newFile("ok.apk").apply { writeBytes(apkBytes) }
        assertEquals(ApkChecksum.Verdict.OK, DevChannel.verify(apk, build))
        val changed = tmp.newFile("changed.apk").apply { writeBytes(apkBytes.copyOf().also { it[0] = 'X'.code.toByte() }) }
        assertEquals(ApkChecksum.Verdict.MISMATCH, DevChannel.verify(changed, build))
        val short = tmp.newFile("short.apk").apply { writeBytes(apkBytes.copyOf(apkBytes.size - 1)) }
        assertEquals(ApkChecksum.Verdict.MISMATCH, DevChannel.verify(short, build))
    }

    /** A [DevCheck] on fakes: [latest] is the relay's answer, [served] the bytes the download writes. */
    private inner class Fake(
        val latest: Pair<Int, String>? = 200 to latestJson(),
        val served: ByteArray = apkBytes,
        val downloadFails: Boolean = false,
    ) {
        val fetched = mutableListOf<String>()
        val downloaded = mutableListOf<Pair<String, Long>>()
        val installed = mutableListOf<File>()
        var githubAsked = 0
        val check = DevCheck(
            fetch = { url -> fetched += url; latest ?: throw IOException("no network") },
            download = { url, to, max ->
                downloaded += url to max
                if (downloadFails) throw IOException("connection reset")
                to.writeBytes(served)
            },
            install = { installed += it },
            githubCheck = { githubAsked++; "from GitHub" },
        )
        val apk = File(tmp.root, "update.apk")

        fun run(installedCode: Long = 29951444, hasToken: Boolean = false, offReason: String? = null, latestUrl: String = LATEST) =
            check.run(latestUrl, offReason, installedCode, hasToken, apk)
    }

    @Test
    fun `a newer build on the relay is downloaded with no token, checked and installed`() {
        val fake = Fake()
        assertEquals("Installing build 29951445", fake.run(hasToken = true))
        assertEquals(listOf(LATEST), fake.fetched)
        assertEquals(listOf("$BASE/v1/dev/29951445.apk" to apkBytes.size.toLong()), fake.downloaded)
        assertEquals(listOf(fake.apk), fake.installed)
        assertEquals("the relay had a build: GitHub is not asked", 0, fake.githubAsked)
    }

    @Test
    fun `a download that does not match its SHA-256 is deleted, not installed`() {
        val fake = Fake(served = apkBytes.copyOf().also { it[3] = 9 })
        assertEquals("Build 29951445 does not match its SHA-256: not installed", fake.run())
        assertTrue(fake.installed.isEmpty())
        assertFalse(fake.apk.exists())
        assertEquals(0, fake.githubAsked)
    }

    @Test
    fun `a failed download installs nothing and leaves no file`() {
        val fake = Fake(downloadFails = true)
        assertEquals("Download of build 29951445 failed: connection reset", fake.run())
        assertTrue(fake.installed.isEmpty())
        assertFalse(fake.apk.exists())
    }

    @Test
    fun `up to date asks for no download`() {
        val fake = Fake()
        assertEquals("Up to date (build 29951445)", fake.run(installedCode = 29951445))
        assertTrue(fake.downloaded.isEmpty())
    }

    @Test
    fun `no build on the relay falls back to the token, without one it says so`() {
        val withToken = Fake(latest = 404 to "")
        assertEquals("from GitHub", withToken.run(hasToken = true))
        assertEquals(1, withToken.githubAsked)
        val without = Fake(latest = 404 to "")
        assertEquals("No dev build on the relay yet", without.run(hasToken = false))
        assertEquals(0, without.githubAsked)
    }

    @Test
    fun `a relay that cannot be reached is no reason to fall back`() {
        val fake = Fake(latest = null)
        assertEquals("Update check failed: no network", fake.run(hasToken = true))
        assertEquals(0, fake.githubAsked)
    }

    @Test
    fun `with the channel off the relay is not asked, the token path still is`() {
        val fake = Fake()
        assertEquals("from GitHub", fake.run(hasToken = true, offReason = "Turn on Debug mode to get dev builds"))
        assertEquals("Turn on Debug mode to get dev builds", fake.run(hasToken = false, offReason = "Turn on Debug mode to get dev builds"))
        assertTrue(fake.fetched.isEmpty())
    }

    @Test
    fun `a latest json that points off the relay downloads nothing`() {
        val fake = Fake(latest = 200 to latestJson(url = "https://evil.example/v1/dev/29951445.apk"))
        assertEquals("Build 29951445: the relay names no valid address", fake.run())
        assertTrue(fake.downloaded.isEmpty())
    }

    private companion object {
        const val BASE = "https://crash-relay.example.workers.dev"
        const val LATEST = "$BASE/v1/dev/latest"
        const val OLD_ID = "com.github.dm17ryk.smartaikeyboard"
        const val NEW_ID = "com.typegrain.keyboard"
    }
}
