package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.update.ApkChecksum
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.MalformedURLException
import java.net.URL

// Dev builds through the crash relay (#338): CI puts each dev APK in R2, and the relay serves
// GET /v1/dev/latest (latest.json) and GET /v1/dev/<versionCode>.apk with no token. Debug mode on is
// the dev channel on. The GitHub token (#307) is asked only when the relay has no dev build. Pure
// logic, tested on the JVM; DebugSync is the Android side.
//
// One newest build per application id (#456): /v1/dev/latest is the old id's (installs made before the
// move read only that one, so it holds only old-id builds, at the end the dev bridge), and
// /v1/dev/latest-<id> any other id's. latest.json names its build's id too, and a build of another id is
// never installed.

/** One dev build as the relay's latest.json names it. */
data class DevBuild(
    val versionCode: Long,
    val versionName: String,
    val commit: String,
    val notes: String,
    /** The APK's SHA-256, 64 lowercase hex digits. */
    val sha256: String,
    /** The APK's size in bytes. */
    val size: Long,
    /** Where the APK is: a path on the relay, `/v1/dev/<versionCode>.apk`. */
    val url: String,
    /** The APK's application id (#456); "" in a latest.json written before it was named. */
    val packageName: String = "",
)

/** What the relay's dev channel says. */
sealed interface DevLatest {
    data class Found(val build: DevBuild) : DevLatest

    /** The relay has no dev build (404): the token path may have one. */
    data object None : DevLatest

    /** The relay could not be asked, or answered something else: no fallback, a later check tries again. */
    data class Failed(val reason: String) : DevLatest

    /** The channel is off on this phone ([why]: Debug mode off, not a dev build, no relay). */
    data class Off(val why: String) : DevLatest
}

/** What an update check does next. */
sealed interface DevPlan {
    data class Install(val build: DevBuild) : DevPlan

    data class UpToDate(val installed: Long) : DevPlan

    /** Ask the private debug repository with the saved GitHub token (#307), as before #338. */
    data object GithubToken : DevPlan

    /** Nothing to install; [status] says why. */
    data class Stop(val status: String) : DevPlan
}

object DevChannel {
    const val LATEST_PATH = "/v1/dev/latest"
    private const val DEV_PREFIX = "/v1/dev/"
    private const val CRASH_PATH = "/v1/crash"

    /** No dev APK is larger: a latest.json that says so is refused. */
    const val MAX_APK_BYTES = 512L * 1024 * 1024

    private val HASH = Regex("[0-9a-fA-F]{64}")

    /**
     * The dev channel's address of [packageName]'s newest build, for the crash relay at [crashUrl] (it
     * ends in /v1/crash): [LATEST_PATH] for the old application id [oldAppId], `/v1/dev/latest-<id>` for
     * any other. Empty when there is no relay.
     */
    fun latestUrl(crashUrl: String, packageName: String, oldAppId: String): String {
        val base = crashUrl.trim()
        if (base.isEmpty()) return ""
        val slot = if (packageName == oldAppId) LATEST_PATH else "$LATEST_PATH-$packageName"
        return base.removeSuffix(CRASH_PATH).trimEnd('/') + slot
    }

    /**
     * Whether the relay's dev channel is on, and why not: Debug mode on, in a build signed with the dev
     * key ([devBuild]; a release install and a dev install cannot update each other), with a relay.
     * Null when it is on.
     */
    fun offReason(debugMode: Boolean, devBuild: Boolean, relay: Boolean): String? = when {
        !devBuild -> "Dev builds install only over a dev build"
        !relay -> "This build has no crash relay"
        !debugMode -> "Turn on Debug mode to get dev builds"
        else -> null
    }

    /** latest.json read into a [DevBuild]; null when it is not one (a field missing or wrong). */
    fun parse(text: String): DevBuild? = try {
        val o = JSONObject(text)
        val code = o.optLong("versionCode", 0L)
        val sha = o.optString("sha256")
        val size = o.optLong("size", 0L)
        val url = if (o.isNull("url")) "" else o.optString("url")
        if (code <= 0 || !HASH.matches(sha) || size <= 0 || size > MAX_APK_BYTES || url.isEmpty()) {
            null
        } else {
            DevBuild(
                versionCode = code,
                versionName = text(o, "versionName"),
                commit = text(o, "commit"),
                notes = text(o, "notes"),
                sha256 = sha.lowercase(),
                size = size,
                url = url,
                packageName = text(o, "package"),
            )
        }
    } catch (e: JSONException) {
        null
    }

    /** A string field, "" for a missing or JSON null one (org.json gives null as the text "null"). */
    private fun text(o: JSONObject, name: String): String = if (o.isNull(name)) "" else o.optString(name)

    /** The relay's answer to GET /v1/dev/latest: 200 with a valid latest.json, 404 none, anything else a failure. */
    fun answerOf(status: Int, body: String): DevLatest = when (status) {
        200 -> parse(body)?.let { DevLatest.Found(it) } ?: DevLatest.Failed("the relay's latest.json is not valid")
        404 -> DevLatest.None
        else -> DevLatest.Failed("the relay answered $status")
    }

    /**
     * Relay first: its build when it is newer than [installed] and of this app's id [packageName] (a
     * build that names another id is never installed; "" checks nothing). The token path only when the
     * relay has no dev build, or the channel is off, and a token is saved ([hasToken]). A failed relay
     * is never a reason to fall back: the next check asks it again.
     */
    fun plan(relay: DevLatest, installed: Long, hasToken: Boolean, packageName: String = ""): DevPlan = when (relay) {
        is DevLatest.Found -> when {
            !isFor(relay.build, packageName) -> DevPlan.Stop("The relay's newest dev build is for ${relay.build.packageName}, not this app")
            relay.build.versionCode > installed -> DevPlan.Install(relay.build)
            else -> DevPlan.UpToDate(installed)
        }
        is DevLatest.Failed -> DevPlan.Stop("Update check failed: ${relay.reason}")
        DevLatest.None -> if (hasToken) DevPlan.GithubToken else DevPlan.Stop("No dev build on the relay yet")
        is DevLatest.Off -> if (hasToken) DevPlan.GithubToken else DevPlan.Stop(relay.why)
    }

    /**
     * The APK's full address: [build]'s url read against [latestUrl]. Only an https address on the
     * relay itself, under /v1/dev/ and without a query, is taken; else null.
     */
    fun apkUrl(latestUrl: String, build: DevBuild): String? {
        val base = try {
            URL(latestUrl)
        } catch (e: MalformedURLException) {
            return null
        }
        val apk = try {
            URL(base, build.url)
        } catch (e: MalformedURLException) {
            return null
        }
        val sameOrigin = apk.protocol == "https" && base.protocol == "https" &&
            apk.host.equals(base.host, ignoreCase = true) && apk.port == base.port && apk.userInfo == null
        val inChannel = apk.path.startsWith(DEV_PREFIX) && apk.path.endsWith(".apk") && !apk.path.contains("..") &&
            apk.query == null && apk.ref == null
        return if (sameOrigin && inChannel) apk.toString() else null
    }

    /** Whether [build] may install as [packageName]: it names no id, or that one ("" checks nothing). */
    fun isFor(build: DevBuild, packageName: String): Boolean =
        packageName.isEmpty() || build.packageName.isEmpty() || build.packageName == packageName

    /** The downloaded [apk] checked against [build]: its size, then its SHA-256 ([ApkChecksum]). */
    fun verify(apk: File, build: DevBuild): ApkChecksum.Verdict =
        if (apk.length() != build.size) ApkChecksum.Verdict.MISMATCH
        else ApkChecksum.verify(apk, build.sha256, "${build.versionCode}.apk")
}

/**
 * One dev update check (#338), with its network and install given, so tests run it on fakes:
 * [fetch] answers a GET with its code and text, [download] writes a URL into a file (at most so many
 * bytes), [install] hands an APK to Android, [githubCheck] is the token path (#307) and says what it did.
 */
class DevCheck(
    private val fetch: (url: String) -> Pair<Int, String>,
    private val download: (url: String, to: File, maxBytes: Long) -> Unit,
    private val install: (apk: File) -> Unit,
    private val githubCheck: () -> String,
) {
    /**
     * Asks the relay at [latestUrl] (empty: the channel is off, [offReason] says why), then installs a
     * newer build into [apk] once its size and SHA-256 match latest.json, or falls back to the token
     * path. Returns the status line for the Debug page. A download that does not match is deleted.
     */
    fun run(latestUrl: String, offReason: String?, installed: Long, hasToken: Boolean, apk: File, packageName: String = ""): String {
        val relay = when {
            offReason != null -> DevLatest.Off(offReason)
            latestUrl.isEmpty() -> DevLatest.Off("This build has no crash relay")
            else -> try {
                val (code, text) = fetch(latestUrl)
                DevChannel.answerOf(code, text)
            } catch (e: IOException) {
                DevLatest.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
        return when (val plan = DevChannel.plan(relay, installed, hasToken, packageName)) {
            is DevPlan.Install -> installBuild(latestUrl, plan.build, apk)
            is DevPlan.UpToDate -> "Up to date (build ${plan.installed})"
            DevPlan.GithubToken -> githubCheck()
            is DevPlan.Stop -> plan.status
        }
    }

    private fun installBuild(latestUrl: String, build: DevBuild, apk: File): String {
        val url = DevChannel.apkUrl(latestUrl, build) ?: return "Build ${build.versionCode}: the relay names no valid address"
        try {
            download(url, apk, build.size)
        } catch (e: IOException) {
            apk.delete()
            return "Download of build ${build.versionCode} failed: ${e.message}"
        }
        val verdict = DevChannel.verify(apk, build)
        if (verdict != ApkChecksum.Verdict.OK) {
            apk.delete()
            return "Build ${build.versionCode} does not match its SHA-256: not installed"
        }
        install(apk)
        return "Installing build ${build.versionCode}"
    }
}
