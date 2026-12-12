package com.github.dm17ryk.smartaikeyboard.settings

import com.github.dm17ryk.smartaikeyboard.debug.DebugRepo

// What Debug mode does and how a friend with a GitHub account makes a token for it (#307). Every
// text is made from the debug repository's owner/name, so moving the repository is one line in
// DebugRepo. The steps follow GitHub's own pages (docs.github.com, "Managing your personal access
// tokens"); the field names are written as GitHub shows them.

/** What a step's button does. */
internal enum class GuideAction { INVITATION, NEW_TOKEN, DEBUG_PAGE, TOKENS }

/** A step of the guide: its title, what to do, its picture, and a button when one helps. */
internal data class GuideStep(
    val title: String,
    val text: String,
    val picture: GuideFrame,
    val button: String? = null,
    val action: GuideAction? = null,
)

/** The texts of the Debug page and its token guide, for the debug repository [repo] (owner/name). */
internal class TokenGuide(private val repo: String = DebugRepo.REPO) {
    private val org = DebugRepo.ownerOf(repo)
    private val name = DebugRepo.nameOf(repo)
    private val days = DebugRepo.TOKEN_DAYS
    private val tokenName = DebugRepo.TOKEN_NAME

    /** What Debug mode records, on the Debug page. */
    val records =
        "Debug mode helps the developer find and fix bugs. While it is on, the keyboard keeps a log on this phone of " +
            "the keys you press and where you touched them, the words you type, the suggestions and corrections it " +
            "shows, the app and the kind of field, and the text of fields where it may learn, when you close the keyboard."

    /** What it never records. */
    val never =
        "Never: password, e-mail or web address fields, fields that ask not to be learned from, incognito " +
            "fields, and nothing at all while learning from typing is off."

    /** Where the logs go (#336); who sees them is said next to it, in the app's languages. */
    val where =
        "Turning Debug mode on is your consent to send this full log, which includes the words and text you type, " +
            "to the developer: once a day, on Wi-Fi or another unmetered network, through the developer's crash " +
            "relay, into a folder named after the random install id below, not after you or your phone. Share logs " +
            "also sends it to an app you pick. No token is needed for this."

    /** How to stop. */
    val stop =
        "Turning Debug mode off stops its full log and deletes its logs not sent yet; Anonymous typing stats, if " +
            "you turned them on, go on. Logs already shared stay where " +
            "they went; logs already sent are deleted after 30 days. Debug mode off also stops dev builds from the " +
            "relay; Delete token stops those from GitHub."

    /** Where dev builds come from (#338), and why a release install and a dev install cannot update each other. */
    val devBuilds =
        "While Debug mode is on, new development builds install by themselves when the keyboard closes: from the " +
            "developer's crash relay, with no token. They are signed with the developer's dev key, not the release " +
            "key, so a dev build and a release build cannot update each other: to change from one to the other, " +
            "uninstall the app first, which deletes its settings and dictionaries."

    /** Above the token field: what a token is for, and the way to the guide. */
    val tokenIntro =
        "Needed only while the relay has no dev build: programmer friends with a GitHub account can save a token, " +
            "and new development builds then install from GitHub. Made as the guide shows, the token can only read " +
            "$repo. Logs do not need it."

    /** The top of the guide. */
    val guideIntro =
        "A GitHub token lets Typegrain install new development builds by itself, with no password. Made as below, " +
            "it can only read one repository, $repo, and nothing else of yours. Debug logs do not need it: they go " +
            "through the crash relay. You need a GitHub account; do the steps in a browser signed in to it."

    val steps: List<GuideStep> = listOf(
        GuideStep(
            "Join the $org organization",
            "Send the developer your GitHub username and ask to be added to the $org organization. GitHub e-mails " +
                "you an invitation: open it and join. The invitation is valid for 7 days. If the organization asks " +
                "for two-factor authentication, turn it on first.",
            GuideFrame(
                "github.com/orgs/$org/invitation", "",
                listOf(
                    GuidePart.Heading("Invitation to join $org"),
                    GuidePart.Line("You are invited to join the $org organization"),
                    GuidePart.Action("Join $org", mark = 1),
                ),
            ),
            "Open the invitation", GuideAction.INVITATION,
        ),
        GuideStep(
            "Open the new token page",
            "The button opens GitHub's form for a new fine-grained personal access token, with most of it filled " +
                "in: Token name, Description, Resource owner $org, Expiration $days days, and Contents: Read-only. " +
                "If GitHub asks you to sign in, do, then tap the button again.",
            GuideFrame(
                NEW_TOKEN_ADDRESS, "",
                listOf(
                    GuidePart.Heading("New fine-grained personal access token"),
                    GuidePart.Label("Token name"),
                    GuidePart.Field(tokenName),
                    GuidePart.Label("Description"),
                    GuidePart.Field("Typegrain Debug mode: installs dev builds from $repo"),
                ),
            ),
            "Open the token page", GuideAction.NEW_TOKEN,
        ),
        GuideStep(
            "Check the owner and the expiry",
            "Resource owner must be $org. If it shows your own name, pick $org; if $org is not in the list, the " +
                "invitation is not accepted yet. If a box asks why you need the token, write a few words, such as " +
                "\"Typegrain debug logs\". Expiration: $days days is filled in; pick another if you like, the " +
                "organization may allow fewer.",
            GuideFrame(
                NEW_TOKEN_ADDRESS, "",
                listOf(
                    GuidePart.Label("Resource owner"),
                    GuidePart.Menu(org, mark = 1),
                    GuidePart.Label("Expiration"),
                    GuidePart.Menu("$days days", mark = 2),
                ),
            ),
        ),
        GuideStep(
            "Choose the debug repository",
            "Under Repository access, choose Only select repositories. Then, in the Selected repositories menu, " +
                "pick $name. Pick nothing else.",
            GuideFrame(
                NEW_TOKEN_ADDRESS, "",
                listOf(
                    GuidePart.Label("Repository access"),
                    GuidePart.Choice("Public repositories", on = false),
                    GuidePart.Choice("All repositories", on = false),
                    GuidePart.Choice("Only select repositories", on = true, mark = 1),
                    GuidePart.Menu("Select repositories"),
                    GuidePart.Field(repo, mark = 2),
                ),
            ),
        ),
        GuideStep(
            "Check the permission and generate",
            "Under Permissions, Contents must be Read-only: the link set it. GitHub adds Metadata: " +
                "Read-only by itself. Add nothing else. Then tap Generate token at the bottom of the page, and " +
                "confirm if GitHub asks.",
            GuideFrame(
                NEW_TOKEN_ADDRESS, "",
                listOf(
                    GuidePart.Label("Permissions"),
                    GuidePart.Line("Repository permissions"),
                    GuidePart.Permission("Contents", "Read-only", mark = 1),
                    GuidePart.Permission("Metadata", "Read-only"),
                    GuidePart.Action("Generate token", mark = 2),
                ),
            ),
        ),
        GuideStep(
            "Copy the token",
            "GitHub shows the token, which starts with github_pat_, only once: copy it now. If you lose it, delete " +
                "it and make a new one. An organization asks its owner to approve each new token unless the owner " +
                "turned that off, so the token may wait as pending: until the developer approves it, it cannot " +
                "reach $name. Tell the developer you made one.",
            GuideFrame(
                "github.com/settings/personal-access-tokens", "",
                listOf(
                    GuidePart.Heading("Fine-grained personal access tokens"),
                    GuidePart.Line("Copy it now: it is shown only once"),
                    GuidePart.Secret("github_pat_11A•••••••••••••••••", mark = 1),
                ),
            ),
        ),
        GuideStep(
            "Save it in Typegrain",
            "On the Debug page, paste the token into the GitHub token field and tap Save token. Then tap Check for " +
                "update: \"Up to date\" or \"Installing build\" means the token works. \"GitHub answered 404\" or " +
                "\"403\" means it still waits for approval, or $name or Contents: Read-only is missing. New " +
                "development builds now install by themselves when the keyboard closes.",
            GuideFrame(
                null, "Debug",
                listOf(
                    GuidePart.Label("GitHub token"),
                    GuidePart.Field("github_pat_11A•••••••••••••••••", mark = 1),
                    GuidePart.Action("Save token", mark = 2, main = false),
                    GuidePart.Action("Check for update", mark = 3, main = false),
                    GuidePart.Line("Up to date (build 10042)"),
                ),
            ),
            "Open the Debug page", GuideAction.DEBUG_PAGE,
        ),
        GuideStep(
            "To stop",
            "Tap Delete token on the Debug page: updates from GitHub stop. To make the token useless everywhere, " +
                "delete it on GitHub too: Settings, Developer settings, Personal access tokens, Fine-grained " +
                "tokens, then Delete next to $tokenName. Turning Debug mode off stops recording and deletes the " +
                "logs not sent yet.",
            GuideFrame(
                "github.com/settings/personal-access-tokens", "",
                listOf(
                    GuidePart.Heading("Fine-grained personal access tokens"),
                    GuidePart.ListRow(tokenName, "Delete", mark = 1),
                ),
            ),
            "Open my tokens on GitHub", GuideAction.TOKENS,
        ),
    )

    /** Where [action] leads on the web; null for a page of the app. */
    fun url(action: GuideAction): String? = when (action) {
        GuideAction.INVITATION -> DebugRepo.invitationUrl(repo)
        GuideAction.NEW_TOKEN -> DebugRepo.newTokenUrl(repo)
        GuideAction.TOKENS -> DebugRepo.TOKENS_URL
        GuideAction.DEBUG_PAGE -> null
    }

    companion object {
        private const val NEW_TOKEN_ADDRESS = "github.com/settings/personal-access-tokens/new"

        /** A picture in words, for TalkBack: the page it shows, and what to tap in order, or what it shows. */
        fun describe(frame: GuideFrame): String {
            val page = frame.address ?: "Typegrain's ${frame.appTitle} page"
            val marked = frame.parts.filter { it.mark > 0 }.sortedBy { it.mark }
            val what = if (marked.isEmpty()) frame.parts.joinToString(", ") { label(it) }
            else marked.joinToString("; ") { "${it.mark}: ${label(it)}" }
            return "Picture of $page. $what"
        }

        private fun label(part: GuidePart): String = when (part) {
            is GuidePart.Heading -> part.text
            is GuidePart.Label -> part.text
            is GuidePart.Line -> part.text
            is GuidePart.Field -> part.text
            is GuidePart.Menu -> part.text
            is GuidePart.Choice -> part.text
            is GuidePart.Permission -> "${part.name}, ${part.level}"
            is GuidePart.Action -> part.text
            is GuidePart.Secret -> "the token, with its copy button"
            is GuidePart.ListRow -> "${part.action} next to ${part.text}"
        }
    }
}
