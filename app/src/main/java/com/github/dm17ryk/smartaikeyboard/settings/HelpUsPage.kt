package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackRelay
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import com.google.android.material.button.MaterialButton

/**
 * "Help make Typegrain better" (#260): the first-run step, opened once by itself after the keyboard
 * is turned on and chosen ([FirstRunHelp]), and again from Help & feedback. It asks for crash
 * reports, with pictures of how they work, and shows how to send feedback: the in-app form with the
 * crash relay, GitHub without it.
 *
 * It turns nothing on. Turn it on opens the crash card's switch and points it out ([Highlight]); the
 * switch still asks for its consent. In a build without a crash relay only the feedback part shows.
 * At the end, once, the typing logs' card ([typingLogsOfferPart], #455), whose Turn on asks the logs'
 * own consents.
 *
 * In a wide window (values-w600dp) the content keeps a readable width, centred. On a tablet
 * (values-sw600dp) the pictures go beside the crash text; on a phone on its side they stay above it,
 * across the whole width, so each caption fits in two lines (#276). The pictures are smaller on a phone
 * on its side (values-land) and larger on tablets. Every row's description shows in full, in any
 * language (#275). The page scrolls like every page, so a short window reaches everything.
 */
fun helpUsPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    FirstRunHelp.step(ctx).markShown()
    val twoColumns = ctx.resources.getBoolean(R.bool.help_step_two_columns)
    val leave = { ctx.onBackPressedDispatcher.onBackPressed() }
    val logsOffered = FirstRunHelp.logsOffer(ctx).shouldShow(RelayLogs.available, RelayLogs.statsOn(ctx))
    val sections = HelpSection.of(CrashRelay.available, logsOffered)
    val content = ReadableColumn(ctx, ctx.resources.getDimensionPixelSize(R.dimen.help_step_max_width)).apply {
        addView(ctx.textButton(ctx.getString(R.string.help_us_skip), leave), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = Gravity.END
        })
        // "Both ways below" fits crash reports and feedback; with the typing logs' card there are three.
        val intro = if (HelpSection.TYPING_LOGS in sections) R.string.help_us_intro_logs else R.string.help_us_intro
        addView(ctx.bodyText(ctx.getString(intro)))
        sections.forEach { section ->
            when (section) {
                HelpSection.CRASH_REPORTS -> addView(crashReportsPart(host, twoColumns))
                HelpSection.FEEDBACK -> addView(feedbackPart(host))
                HelpSection.TYPING_LOGS -> addView(typingLogsOfferPart(host), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = ctx.dp(16)
                })
            }
        }
        addView(ctx.button(ctx.getString(R.string.help_us_done), leave), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = ctx.dp(16)
        })
    }
    val root = FrameLayout(ctx).apply {
        addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
    }
    return PageContent(root)
}

/** Why crash reports help, the three pictures, what is sent and never sent, and Turn it on. */
private fun crashReportsPart(host: SettingsHost, twoColumns: Boolean): View {
    val ctx = host.activity
    val prefs = RelayPrefs(ctx)
    val pictures = stepPictures(ctx)
    val words = ctx.column {
        addView(ctx.bodyText(ctx.getString(R.string.help_us_crash_why)))
        addView(ctx.bodyText(ctx.getString(R.string.help_us_sent)))
        addView(ctx.bodyText(ctx.getString(R.string.help_us_never)).apply { setTypeface(typeface, Typeface.BOLD) })
        addView(ctx.navRow("🔒", ctx.getString(R.string.help_us_privacy), ctx.getString(R.string.help_us_privacy_desc), IN_FULL) {
            ctx.openInTab(GithubLinks.PRIVACY_POLICY)
        }, navRowParams(ctx).apply { topMargin = ctx.dp(4) })
        if (prefs.autoSend && prefs.consent) {
            addView(ctx.bodyText("✅ " + ctx.getString(R.string.help_us_already_on)))
        } else {
            addView(ctx.button(ctx.getString(R.string.help_us_turn_on)) { host.openAt(Highlight.CRASH_AUTO_SEND) },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(ctx.note(ctx.getString(R.string.help_us_turn_on_note)))
        }
    }
    return ctx.column {
        addView(ctx.section(ctx.getString(R.string.help_us_crash_section)))
        if (twoColumns) {
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(pictures, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = ctx.dp(16) })
            })
        } else {
            addView(pictures, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.dp(8) })
            addView(words)
        }
    }
}

/**
 * The crash report in three pictures: the keyboard stops, a report with no words goes out, the fix
 * comes in the next update. Each picture says what it shows to TalkBack; its caption repeats the
 * gist for the eye only. The row follows the reading direction: right to left in Hebrew or Arabic,
 * with the arrows mirrored (ic_help_flow_next is autoMirrored).
 */
private fun stepPictures(ctx: Activity): View {
    val size = ctx.resources.getDimensionPixelSize(R.dimen.help_step_picture)
    val steps = listOf(
        Triple(R.drawable.ill_help_crash_stops, R.string.help_us_step_stops, R.string.help_us_step_stops_desc),
        Triple(R.drawable.ill_help_crash_report, R.string.help_us_step_report, R.string.help_us_step_report_desc),
        Triple(R.drawable.ill_help_crash_fixed, R.string.help_us_step_fixed, R.string.help_us_step_fixed_desc),
    )
    return LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        steps.forEachIndexed { i, (picture, caption, description) ->
            if (i > 0) addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_help_flow_next)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20)).apply { topMargin = (size - ctx.dp(20)) / 2 })
            addView(ctx.stepCell(size, picture, caption, description), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }
}

private fun Context.stepCell(size: Int, @DrawableRes picture: Int, @StringRes caption: Int, @StringRes description: Int) = column {
    gravity = Gravity.CENTER_HORIZONTAL
    addView(ImageView(context).apply {
        setImageResource(picture)
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = getString(description)
        // [size] high and the cell's width: FIT_CENTER draws it at [size], or smaller when the cell
        // is narrower (two columns on a tablet held upright).
    }, LinearLayout.LayoutParams(MATCH_PARENT, size))
    addView(TextView(context).apply {
        text = getString(caption)
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(dp(2), dp(4), dp(2), 0)
        // The picture's description already says it, more fully.
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    })
}

/**
 * Report a bug, request a feature, post an idea, ask a question: the rows of Help & feedback (#172).
 * With the crash relay they open the feedback form (#278), no GitHub account needed.
 *
 * One under the other at every width (#275): side by side, in the step's column of at most
 * help_step_max_width (560dp), each row's description had about 170dp and was cut short, the more so
 * in longer languages and larger fonts. Two columns would need some 700dp, more than the column gets.
 */
private fun feedbackPart(host: SettingsHost): View {
    val ctx = host.activity
    return ctx.column {
        addView(ctx.section(ctx.getString(R.string.help_us_feedback_section)))
        addView(ctx.bodyText(feedbackNote(ctx)))
        feedbackRows(host, IN_FULL).forEach { addView(it, navRowParams(ctx)) }
    }
}

/** A row's description on the step shows in full, never cut short with an ellipsis (#275). */
private const val IN_FULL = Int.MAX_VALUE

/**
 * What the feedback rows do, from the same [FeedbackTarget] the rows follow ([feedbackRows]): with the
 * crash relay they open the private form, no account needed (#278); without it they open GitHub and
 * need an account (#432).
 */
private fun feedbackNote(ctx: Context): String =
    ctx.getString(FeedbackTarget.of(FeedbackRelay.available).rowsNote)

/** Plain text at reading size. */
internal fun Context.bodyText(text: String) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    setPadding(0, dp(4), 0, dp(8))
}

/** A button without a frame, for Skip and Not now. */
internal fun Context.textButton(text: String, onClick: () -> Unit) =
    MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
        this.text = text
        setOnClickListener { onClick() }
    }

/**
 * A column no wider than [maxWidth] pixels (0: no limit), so text does not run across a tablet's
 * whole width. Put it in a parent that centres it.
 */
internal class ReadableColumn(context: Context, private val maxWidth: Int) : LinearLayout(context) {
    init {
        orientation = VERTICAL
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec)
        val width = if (maxWidth in 1 until available) MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.EXACTLY) else widthMeasureSpec
        super.onMeasure(width, heightMeasureSpec)
    }
}
