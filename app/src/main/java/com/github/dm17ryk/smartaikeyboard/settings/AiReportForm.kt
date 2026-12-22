package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.AiProblem
import com.github.dm17ryk.smartaikeyboard.feedback.AiReport
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.feedback.CrashCatcher
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackDevice
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks

/** "Report this result" on the keyboard (#676): where it leads. Nothing is sent here. */
internal object AiReportOpener {

    /**
     * Opens the feedback form for [result]. The result goes there in memory ([FeedbackDraft]), never in
     * the intent, which the system keeps. In a build without the relay the page asks only what is wrong, for
     * GitHub's bug form ([aiReportGithub]).
     */
    fun open(context: Context, result: AiResult) {
        FeedbackDraft.startReport(result)
        context.startActivity(
            Intent(context, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.FEEDBACK.name)
                .putExtra(SettingsActivity.EXTRA_BACK_TO_APP, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
    }
}

/** The question what is wrong with the result: its [view], its [buttons], and [chosen], which asks for a choice when there is none. */
private class ProblemRow(val view: LinearLayout, val buttons: List<View>, val chosen: () -> AiProblem?)

private fun problemRow(ctx: Context, report: AiReport): ProblemRow {
    val problems = AiProblem.entries
    val choose = ctx.note(ctx.getString(R.string.ai_report_choose)).apply {
        visibility = View.GONE
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    val problemRow = ctx.choiceRow(problems.map { ctx.getString(it.label) }, problems.indexOf(report.problem)) { i ->
        FeedbackDraft.editReport { it.copy(problem = problems[i]) }
        choose.visibility = View.GONE
    }
    val buttons = (0 until problemRow.childCount).map { problemRow.getChildAt(it) }
    // As the kind buttons: the wide default side padding would cut the longer words on a phone.
    buttons.forEach { it.setPaddingRelative(ctx.dp(PROBLEM_PADDING_DP), it.paddingTop, ctx.dp(PROBLEM_PADDING_DP), it.paddingBottom) }
    val view = ctx.column {
        addView(ctx.subheading(ctx.getString(R.string.ai_report_tool, isolated(report.result.tool))))
        addView(ctx.subheading(ctx.getString(R.string.ai_report_problem)))
        addView(problemRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(choose)
    }
    return ProblemRow(view, buttons) {
        FeedbackDraft.report?.problem.also { choose.visibility = if (it == null) View.VISIBLE else View.GONE }
    }
}

/**
 * Opens GitHub's bug form in the browser with the tool and what is wrong (#676), and the build and the phone
 * unless switched off; never the result's text or the comment. Asks what is wrong first.
 */
private fun openReportOnGithub(ctx: Activity, row: ProblemRow) {
    val problem = row.chosen() ?: return
    val tool = FeedbackDraft.report?.result?.tool ?: return
    val phone = FeedbackDraft.addDevice
    ctx.openForm(GithubLinks.aiResult(tool, problem, if (phone) CrashCatcher.version(ctx) else "", if (phone) CrashCatcher.device() else ""))
}

/** The whole page of a report in a build without the relay: what is wrong, then GitHub's form. */
internal fun aiReportGithub(ctx: Activity, report: AiReport): View {
    val row = problemRow(ctx, report)
    return ctx.column {
        addView(row.view)
        addView(ctx.note(ctx.getString(R.string.ai_report_github_note)))
        addView(ctx.navRow("🐙", ctx.getString(R.string.feedback_form_open_github), ctx.getString(R.string.feedback_form_open_github_desc)) {
            openReportOnGithub(ctx, row)
        }, navRowParams(ctx))
    }
}

/** The report's part of the feedback form (#676): the tool, what is wrong, a comment, and the result's text. */
internal fun aiReportFields(ctx: Activity, report: AiReport, device: FeedbackDevice): FormFields {
    val row = problemRow(ctx, report)
    val comment = ctx.formField(
        ctx.getString(R.string.ai_report_comment_hint), report.comment, AiReport.MAX_COMMENT_CHARS,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE, multiLine = true,
    ) { text -> FeedbackDraft.editReport { it.copy(comment = text) } }
    val view = row.view.apply {
        addView(comment, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
    }
    val textSwitch = view.addResultText(report)
    return FormFields(view, row.buttons + comment + listOfNotNull(textSwitch), openGithub = { openReportOnGithub(ctx, row) }) {
        row.chosen()?.let { FeedbackDraft.reportMessage(device) }
    }
}

/**
 * The switch that adds the result's text, off at first, and under it the exact text while it is on.
 * A private result ([AiResult.text] null) has no switch, only a line that says why. Returns the switch.
 */
private fun LinearLayout.addResultText(report: AiReport): View? {
    val text = report.result.text
    if (text == null) {
        addView(context.note(context.getString(R.string.ai_report_text_private)))
        return null
    }
    val note = context.note("")
    val shown = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
        background = context.outline()
        // The result's own language, not the phone's.
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }
    fun update(on: Boolean) {
        note.text = context.getString(if (on) R.string.ai_report_text_on else R.string.ai_report_text_off)
        shown.visibility = if (on) View.VISIBLE else View.GONE
    }
    val switch = context.switch(context.getString(R.string.ai_report_text_switch), report.addText) { on ->
        FeedbackDraft.editReport { it.copy(addText = on) }
        update(on)
    }
    update(report.addText)
    addView(switch, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.dp(8) })
    addView(note)
    addView(shown, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dp(8) })
    return switch
}

private val AiProblem.label: Int
    get() = when (this) {
        AiProblem.OFFENSIVE -> R.string.ai_report_offensive
        AiProblem.WRONG -> R.string.ai_report_wrong
        AiProblem.OTHER -> R.string.ai_report_other
    }

/** Side padding of the problem buttons. */
private const val PROBLEM_PADDING_DP = 4
