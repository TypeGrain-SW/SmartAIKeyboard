package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackKind
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackRelay
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Help & feedback (#172): report a bug, request a feature, post an idea or a question, read the
 * wiki, and the crash reports (#171). In a build with the crash relay the feedback rows open the
 * in-app form (#278), which sends privately to the developer without a GitHub account; without it
 * they go straight to GitHub, where the user posts from their own account. Only the build, phone
 * model and Android version are filled in, never typed text, settings or the clipboard. In Debug
 * mode, Report a bug on GitHub can also share the debug logs through the share sheet (#231).
 */
fun helpPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val card = crashCard(host)
    val root = ctx.column {
        addView(ctx.section("Feedback"))
        // With the crash relay, the rows open the in-app form (#278); without it, GitHub as before.
        addView(ctx.note(
            if (FeedbackRelay.available) {
                ctx.getString(R.string.feedback_rows_note_form)
            } else {
                "These open GitHub, where the project's issues and discussions are. You post from your own GitHub " +
                    "account. A bug report comes with the build, phone model and Android version filled in, nothing else."
            }
        ))
        feedbackRows(host).forEach { addView(it, navRowParams(ctx)) }
        // The first-run step again (#260): why crash reports help, and these links.
        addView(ctx.navRow("🌱", ctx.getString(R.string.help_us_title), ctx.getString(R.string.help_us_row_desc)) {
            host.open(SettingsPage.HELP_US)
        }, navRowParams(ctx))

        addView(ctx.section("Help"))
        addView(ctx.note("The wiki, opened right here."))
        GithubLinks.WIKI_PAGES.forEach { page ->
            addView(ctx.navRow("📖", page.title, page.about) { ctx.openInTab(GithubLinks.wikiPage(page.page)) }, navRowParams(ctx))
        }
        addView(ctx.navRow("📚", "All pages", "Every page of the wiki") { ctx.openInTab(GithubLinks.ALL_WIKI_PAGES) }, navRowParams(ctx))
        // The emoticon table (#288), from the same table the keyboard uses.
        val emoticons = SettingsPage.EMOTICONS
        addView(ctx.navRow(emoticons.glyph, ctx.getString(emoticons.titleRes), ctx.getString(R.string.emoticons_row_desc)) {
            host.open(emoticons)
        }, navRowParams(ctx))

        addView(crashSettings(host) { card.refreshCrashCard() })
        addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        addView(legalLinks(host))
    }
    return PageContent(root, onStart = { card.refreshCrashCard() })
}

/**
 * Report a bug, request a feature, post an idea, ask a question. Shared by this page and the
 * first-run step (#260). In a build with the crash relay each opens the feedback form (#278) for its
 * kind, no GitHub account needed; without it, GitHub's own form or a new discussion, as before.
 * Each description takes at most [descriptionLines] lines (see [navRow]).
 */
internal fun feedbackRows(host: SettingsHost, descriptionLines: Int = NAV_ROW_DESCRIPTION_LINES): List<View> {
    val ctx = host.activity
    val target = FeedbackTarget.of(FeedbackRelay.available)
    val form = target == FeedbackTarget.FORM
    fun row(glyph: String, kind: FeedbackKind, @StringRes title: Int, @StringRes github: Int, @StringRes inForm: Int) =
        ctx.navRow(glyph, ctx.getString(title), ctx.getString(if (form) inForm else github), descriptionLines) {
            when (target) {
                FeedbackTarget.FORM -> host.openFeedback(kind)
                FeedbackTarget.GITHUB -> openOnGithub(ctx, kind)
            }
        }
    return listOf(
        row("🐞", FeedbackKind.BUG, R.string.feedback_bug, R.string.feedback_bug_desc, R.string.feedback_bug_desc_form),
        row("✨", FeedbackKind.FEATURE, R.string.feedback_feature, R.string.feedback_feature_desc, R.string.feedback_feature_desc),
        row("💡", FeedbackKind.IDEA, R.string.feedback_idea, R.string.feedback_idea_desc, R.string.feedback_idea_desc_form),
        row("❓", FeedbackKind.QUESTION, R.string.feedback_question, R.string.feedback_question_desc, R.string.feedback_question_desc_form),
    )
}

/**
 * Where a feedback row leads (#278): the in-app form in a build with the crash relay, else GitHub (#172).
 * [rowsNote] is the note above the rows on the first-run step, so it always says what the rows do (#432).
 */
enum class FeedbackTarget(@StringRes val rowsNote: Int) {
    /** The private form: no GitHub account needed. */
    FORM(R.string.feedback_rows_note_form),

    /** GitHub's own form or a new discussion: a GitHub account is needed. */
    GITHUB(R.string.feedback_rows_note_github);

    companion object {
        fun of(relayAvailable: Boolean): FeedbackTarget = if (relayAvailable) FORM else GITHUB
    }
}

/** GitHub's own form or a new discussion for [kind]: the rows without a relay, and the form's Open on GitHub. */
internal fun openOnGithub(ctx: Activity, kind: FeedbackKind) {
    if (kind == FeedbackKind.BUG) reportBug(ctx) else ctx.openForm(GithubLinks.forKind(kind, "", ""))
}

/**
 * Report a bug: GitHub's bug form. In Debug mode it first offers to attach the logs (#231). A link
 * to the form cannot carry a file, so Attach logs opens the share sheet with the log zip and a short
 * report to fill in, sent by whichever app the user picks; the form stays one tap away.
 */
private fun reportBug(ctx: Activity) {
    val openForm = { ctx.openForm(GithubLinks.forKind(FeedbackKind.BUG, CrashCatcher.version(ctx), CrashCatcher.device())) }
    if (!DebugPrefs(ctx).enabled) {
        openForm()
        return
    }
    MaterialAlertDialogBuilder(ctx)
        .setTitle("Attach the debug logs?")
        .setMessage(REPORT_WITH_LOGS_TEXT)
        .setPositiveButton("Attach logs") { _, _ ->
            ctx.shareLogs("Typegrain problem report", ctx.logsText("Typegrain problem report") + "\n\nWhat went wrong:\n") { problem ->
                if (problem != null) Toast.makeText(ctx, problem, Toast.LENGTH_LONG).show()
            }
        }
        .setNeutralButton("Open the form") { _, _ -> openForm() }
        .setNegativeButton("Cancel", null)
        .show()
}

/** Why Attach logs uses the share sheet, and what goes with it. */
internal const val REPORT_WITH_LOGS_TEXT =
    "Debug mode is on, so the logs can go with your report. GitHub's form cannot take a file from a link, so " +
        "Attach logs opens the share sheet instead: pick an app (e-mail, a chat) and say what went wrong. The zip " +
        "holds the debug logs and the crash reports kept on the phone, and it goes only to the app you pick. " +
        "Open the form to post on GitHub without the logs."

/**
 * The open-source credits (#115), and the privacy policy and terms of use, opened in a Custom Tab
 * (Google Play wants the policy reachable in the app).
 */
internal fun legalLinks(host: SettingsHost) = host.activity.let { ctx ->
    ctx.column {
        addView(ctx.section("Legal"))
        val openSource = SettingsPage.OPEN_SOURCE
        addView(ctx.navRow(openSource.glyph, openSource.title, openSource.description) { host.open(openSource) }, navRowParams(ctx))
        addView(ctx.navRow("🔒", "Privacy policy", "What the app keeps, what it sends, and when") {
            ctx.openInTab(GithubLinks.PRIVACY_POLICY)
        }, navRowParams(ctx))
        addView(ctx.navRow("📜", "Terms of use", "The terms for using Typegrain") {
            ctx.openInTab(GithubLinks.TERMS_OF_USE)
        }, navRowParams(ctx))
    }
}
