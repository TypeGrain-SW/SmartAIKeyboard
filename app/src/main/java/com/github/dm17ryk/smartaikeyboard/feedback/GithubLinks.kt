package com.github.dm17ryk.smartaikeyboard.feedback

import java.net.URLEncoder

/**
 * Links to the project on GitHub. Pure logic, so it can be tested without Android. Issue forms are
 * filled in through query parameters named after the form's field ids; posting happens on GitHub's
 * own page, from the user's own account. Nothing here needs a token.
 */
object GithubLinks {
    const val REPO = "https://github.com/TypeGrain-SW/SmartAIKeyboard"

    /** Longer links risk being cut by a browser or refused by GitHub. */
    const val MAX_URL = 7000

    /** Discussion categories, by the slug GitHub gives them. */
    const val IDEAS = "ideas"
    const val QUESTIONS = "q-a"

    /** A page of the project's wiki: its [title] as the sidebar shows it, its [page] name in the link, and what it covers. */
    data class WikiPage(val title: String, val page: String, val about: String)

    /** The wiki's pages for people using the keyboard, in the sidebar's order (_Sidebar.md). */
    val WIKI_PAGES = listOf(
        WikiPage("Home", "Home", "What Typegrain is and where to start"),
        WikiPage("Install and enable", "Install-and-enable", "Get the app and turn the keyboard on"),
        WikiPage("Typing and autocorrect", "Typing-and-autocorrect", "Corrections, suggestions and learning"),
        WikiPage("Keys and long press", "Keys-and-long-press", "Long press, the space bar, the toolbar, symbols"),
        WikiPage("Themes and look", "Themes-and-look", "Themes, key shapes and lights"),
        WikiPage("Settings reference", "Settings", "Every setting, one by one"),
        WikiPage("Privacy", "Privacy", "What stays on the phone"),
        WikiPage("FAQ", "FAQ", "Common questions"),
    )

    /** Where the legal documents live (#175); the one place to change if they move. */
    const val LEGAL_DOCS = "$REPO/blob/master/docs/legal"
    const val PRIVACY_POLICY = "$LEGAL_DOCS/privacy-policy.md"
    const val TERMS_OF_USE = "$LEGAL_DOCS/terms-of-use.md"

    /** The NOTICE file: every third-party credit and license of the app (#115). */
    const val NOTICE = "$REPO/blob/master/NOTICE"

    /** The wiki's list of every page. */
    const val ALL_WIKI_PAGES = "$REPO/wiki/_pages"

    /** [page] of the wiki; Home is the wiki's front page. */
    fun wikiPage(page: String): String = if (page == "Home") "$REPO/wiki" else "$REPO/wiki/${encode(page)}"

    /** The wiki's front page in [language] (a Locale's code): it is written in Russian and Hebrew too, else English. */
    fun wikiHome(language: String): String = wikiPage(
        when (language) {
            "ru" -> "Home-ru"
            "iw", "he" -> "Home-he" // Android and Java use the old code too
            else -> "Home"
        },
    )

    /** The bug form with only the [build] and the phone ([device]) filled in: never typed text or settings. */
    fun bugReport(build: String, device: String): String = issueForm("bug.yml", listOf("build" to build, "device" to device))

    /**
     * The bug form for a bad AI result (#676): the tool and what is wrong, in its title and its first field.
     * Never the result's text or the comment: the page is public, and its address goes to GitHub at once.
     */
    fun aiResult(tool: String, problem: AiProblem, build: String, device: String): String = issueForm(
        "bug.yml",
        listOf("title" to AiReport.title(tool, problem), "what" to AiReport.about(tool, problem), "build" to build, "device" to device),
    )

    fun featureRequest(): String = issueForm("feature.yml")

    /**
     * Where feedback of [kind] goes on GitHub: the bug form with [build] and [device] filled in, the
     * feature form, or a new discussion in Ideas or Q&A. The rows of Help & feedback open it in a
     * build without the crash relay, and the feedback form's "Open on GitHub" in every build (#278).
     */
    fun forKind(kind: FeedbackKind, build: String, device: String): String = when (kind) {
        FeedbackKind.BUG -> bugReport(build, device)
        FeedbackKind.FEATURE -> featureRequest()
        FeedbackKind.IDEA -> newDiscussion(IDEAS)
        FeedbackKind.QUESTION -> newDiscussion(QUESTIONS)
    }

    /** Issue [number] of the project: where the crash relay files a crash (#248). */
    fun issue(number: Int): String = "$REPO/issues/$number"

    /** A new discussion in [category] ([IDEAS] or [QUESTIONS]). */
    fun newDiscussion(category: String): String = "$REPO/discussions/new" + query(listOf("category" to category))

    /** A new issue from [template] (a file in .github/ISSUE_TEMPLATE) with [fields] filled in, by field id. */
    fun issueForm(template: String, fields: List<Pair<String, String>> = emptyList()): String =
        "$REPO/issues/new" + query(listOf("template" to template) + fields)

    /** `?a=1&b=2`, every value encoded; empty values are left out so the form shows its placeholder. */
    fun query(params: List<Pair<String, String>>): String =
        params.filter { it.second.isNotEmpty() }
            .joinToString("&", prefix = "?") { (key, value) -> "${encode(key)}=${encode(value)}" }

    /** Percent-encodes [text] as UTF-8 for a query value; a space becomes %20, not +. */
    fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
