package com.github.dm17ryk.smartaikeyboard.debug

import java.net.MalformedURLException
import java.net.URL
import java.net.URLEncoder

/**
 * The private debug repository (#307): every name, link and guide text about it comes from [REPO],
 * so moving it to another owner is a change of that one line. It moved from dm17ryk to the TypeGrain-SW
 * organization; GitHub answers a former name with a redirect, which [GithubRedirect] follows.
 */
object DebugRepo {
    /** owner/name of the repository the logs go to and the dev builds come from. */
    const val REPO = "TypeGrain-SW/SmartAIKeyboard-debug"

    /** Its REST API root. */
    const val API = "https://api.github.com/repos/$REPO"

    /** The account that owns [repo]: the organization a friend joins. */
    fun ownerOf(repo: String = REPO): String = repo.substringBefore('/')

    /** [repo]'s name without its owner. */
    fun nameOf(repo: String = REPO): String = repo.substringAfter('/')

    /** The page that shows a pending invitation to [repo]'s organization. */
    fun invitationUrl(repo: String = REPO): String = "https://github.com/orgs/${ownerOf(repo)}/invitation"

    /** The list of the user's fine-grained tokens, where one is deleted. */
    const val TOKENS_URL = "https://github.com/settings/personal-access-tokens"

    /** Days a token made from [newTokenUrl] lasts; the organization may allow fewer. */
    const val TOKEN_DAYS = 90

    /** The name filled in for the token (GitHub allows up to 40 characters). */
    const val TOKEN_NAME = "Typegrain debug"

    /**
     * GitHub's form for a new fine-grained token, filled in through the URL parameters GitHub
     * documents (docs.github.com, "Managing your personal access tokens", pre-filling with URL
     * parameters): name, description, the organization as resource owner, the expiry, and Contents:
     * Read-only: the token only installs dev builds; logs go through the crash relay (#336). The
     * repository itself cannot be picked by a parameter: the user picks it.
     */
    fun newTokenUrl(repo: String = REPO): String {
        val params = listOf(
            "name" to TOKEN_NAME,
            "description" to "Typegrain Debug mode: installs dev builds from $repo",
            "target_name" to ownerOf(repo),
            "expires_in" to TOKEN_DAYS.toString(),
            "contents" to "read",
        )
        return "$TOKENS_URL/new?" + params.joinToString("&") { (k, v) -> "$k=${encode(v)}" }
    }

    /** A query value encoded, spaces as %20. */
    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}

/**
 * GitHub's redirects (#307): a moved or renamed repository answers its old address with 301 or 307
 * (and a release asset with 302, to its storage). The request is repeated at the new address, the
 * token only ever to https://api.github.com: never to another host, such as the storage an asset
 * download goes to, and never over plain http. A redirect to plain http is not followed at all (#363):
 * every request, with a token or without, stays on https.
 */
object GithubRedirect {
    /** How many redirects one request follows before it gives up. */
    const val MAX = 5

    private val CODES = setOf(301, 302, 307, 308)

    fun isRedirect(code: Int): Boolean = code in CODES

    /**
     * Where a redirect from [from] with the Location header [location] leads; null when it leads
     * nowhere usable: no address, or one that is not https (plain http included, #363).
     */
    fun next(from: URL, location: String?): URL? {
        if (location.isNullOrBlank()) return null
        val to = try {
            URL(from, location.trim())
        } catch (e: MalformedURLException) {
            return null
        }
        return to.takeIf { it.protocol == "https" }
    }

    /** Whether a request to [url] may carry the GitHub token: https to api.github.com on its own port only. */
    fun sendsToken(url: URL): Boolean =
        url.protocol == "https" && url.host.equals(API_HOST, ignoreCase = true) &&
            (url.port == -1 || url.port == url.defaultPort) && url.userInfo == null

    private const val API_HOST = "api.github.com"
}
