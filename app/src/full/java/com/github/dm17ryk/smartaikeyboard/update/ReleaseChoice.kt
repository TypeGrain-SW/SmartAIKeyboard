package com.github.dm17ryk.smartaikeyboard.update

/** A file of a release, as GitHub lists it: its id (for the download), name and size in bytes. */
data class ReleaseAsset(val id: Long, val name: String, val size: Long)

/** A GitHub release of this repository (#335), as [ReleaseFeed] reads it. */
data class Release(
    val tag: String,
    /** GitHub's pre-release mark; release.yml sets it for a tag with a suffix (v0.2.0-beta.1). */
    val prerelease: Boolean,
    val draft: Boolean,
    /** The release notes, in GitHub's Markdown. */
    val notes: String,
    val assets: List<ReleaseAsset>,
)

/** A newer version this build can install: the release, its APK and the APK's `.sha256sum` file. */
data class UpdateOffer(
    val version: Version,
    val tag: String,
    val notes: String,
    val apk: ReleaseAsset,
    val checksum: ReleaseAsset,
    /** A pre-release by GitHub's mark or by its version: kept, so a kept offer follows Beta versions. */
    val prerelease: Boolean = version.isPrerelease,
)

/**
 * Which published release a release build is offered (#335). Pure, so it is tested on the JVM.
 *
 * - Only tags that are versions (`v1.2.3`, `v1.2.3-beta.1`) count: the repository also publishes
 *   other releases, such as the model engine's native libraries (`native-llm-N`), and drafts.
 * - A pre-release (GitHub's mark, or a version suffix) counts only when the installed build is a
 *   pre-release too, or Beta versions is on ([offersPrereleases]).
 * - A release counts only with an APK and that APK's checksum next to it (`<apk>.sha256sum`), as
 *   release.yml publishes them: an APK is never installed unchecked. Releases under the old
 *   application id had `<apk>.sha256` instead (#456): the builds of the new id never take them, and
 *   the old id's builds, which look for `.sha256`, never take a new id's release; their last
 *   release, the bridge, keeps `.sha256` and moves them over ([moveTarget]).
 * - Of those, the newest above the installed version is offered.
 */
object ReleaseChoice {
    private const val APK = ".apk"
    const val CHECKSUM = ".sha256sum"

    fun offersPrereleases(installed: Version, betas: Boolean): Boolean = installed.isPrerelease || betas

    fun choose(releases: List<Release>, installed: Version, betas: Boolean): UpdateOffer? {
        val prereleases = offersPrereleases(installed, betas)
        return releases.asSequence()
            .filter { !it.draft }
            .mapNotNull { release -> Version.parse(release.tag)?.let { release to it } }
            .filter { (release, version) -> prereleases || !(release.prerelease || version.isPrerelease) }
            .filter { (_, version) -> version > installed }
            .mapNotNull { (release, version) -> offer(release, version) }
            .maxByOrNull { it.version }
    }

    /**
     * [offer], found by an earlier check, while it still stands: newer than [installed], and a
     * pre-release only while pre-releases are offered. The choice is made again on every read, so
     * turning Beta versions off is obeyed even when no check could run since (offline).
     */
    fun stillOffered(offer: UpdateOffer?, installed: Version, betas: Boolean): UpdateOffer? =
        offer?.takeIf { it.version > installed && (offersPrereleases(installed, betas) || !it.prerelease) }

    /**
     * The new application id's release the bridge installs (#456): the newest with an APK and its
     * `.sha256sum`, whatever its version (it is another app, not an update of the bridge), a
     * pre-release only when [prereleases].
     */
    fun moveTarget(releases: List<Release>, prereleases: Boolean): UpdateOffer? =
        releases.asSequence()
            .filter { !it.draft }
            .mapNotNull { release -> Version.parse(release.tag)?.let { release to it } }
            .filter { (release, version) -> prereleases || !(release.prerelease || version.isPrerelease) }
            .mapNotNull { (release, version) -> offer(release, version) }
            .maxByOrNull { it.version }

    /** [release] with its APK and that APK's checksum, or null when either is missing. */
    private fun offer(release: Release, version: Version): UpdateOffer? {
        val byName = release.assets.associateBy { it.name }
        val apk = release.assets.firstOrNull { it.name.endsWith(APK, ignoreCase = true) && byName.containsKey(it.name + CHECKSUM) }
            ?: return null
        return UpdateOffer(
            version, release.tag, release.notes, apk, byName.getValue(apk.name + CHECKSUM),
            prerelease = release.prerelease || version.isPrerelease,
        )
    }
}

/** Release notes for a card or a notification: GitHub's Markdown as plain lines (#335). */
object ReleaseNotes {
    private val HEADING = Regex("""^#{1,6}\s*""")
    private val BULLET = Regex("""^[*-]\s+""")

    /** [markdown] with headings and bullets made plain, runs of blank lines made one, cut to [max] characters. */
    fun plain(markdown: String, max: Int): String {
        val lines = markdown.replace("\r", "").lines().map { line ->
            line.trimEnd().replace(HEADING, "").replace(BULLET, "• ")
        }
        val joined = lines.joinToString("\n").replace(Regex("""\n{3,}"""), "\n\n").trim()
        return if (joined.length <= max) joined else joined.take(max).trimEnd() + "…"
    }
}
