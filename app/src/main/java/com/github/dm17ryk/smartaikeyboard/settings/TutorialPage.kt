package com.github.dm17ryk.smartaikeyboard.settings

import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.GithubLinks
import com.github.dm17ryk.smartaikeyboard.ui.OldPhoneIcons

/** The tutorial's main tricks, each with its picture. */
private val TRICKS = listOf(
    "🌐" to R.string.tutorial_trick_language,
    "↔️" to R.string.tutorial_trick_cursor,
    "👆" to R.string.tutorial_trick_hold,
    "↩️" to R.string.tutorial_trick_undo,
    "🧰" to R.string.tutorial_trick_tools,
)

/**
 * The tutorial (#114): one short page. Turn the keyboard on and choose it, the main tricks, and what
 * stays on the phone. Opened from About; a fresh install starts with the wizard (#1180).
 * It turns nothing on; Skip, Done and Back all leave it.
 */
fun tutorialPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val leave = { ctx.onBackPressedDispatcher.onBackPressed() }
    val (hint, renderHint) = ctx.keyboardHint()
    val content = ReadableColumn(ctx, ctx.resources.getDimensionPixelSize(R.dimen.help_step_max_width)).apply {
        addView(ctx.textButton(ctx.getString(R.string.help_us_skip), leave), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = Gravity.END
        })
        addView(ctx.section(R.string.tutorial_on_section))
        addView(ctx.bodyText(ctx.getString(R.string.tutorial_on_text)))
        addView(ctx.row(
            ctx.button(R.string.home_enable_keyboard) { ctx.openKeyboardList() },
            ctx.button(R.string.home_switch_keyboard) { ctx.getSystemService(InputMethodManager::class.java).showInputMethodPicker() },
        ))
        addView(hint)
        addView(ctx.section(R.string.tutorial_tricks_section))
        TRICKS.forEach { (picture, text) -> addView(ctx.bodyText("${OldPhoneIcons.shown(picture)}  ${ctx.getString(text)}")) }
        addView(ctx.section(R.string.tutorial_privacy_section))
        addView(ctx.bodyText(ctx.getString(R.string.tutorial_privacy_text)))
        addView(ctx.navRow("🔒", ctx.getString(R.string.help_us_privacy), ctx.getString(R.string.help_us_privacy_desc), IN_FULL) {
            ctx.openInTab(GithubLinks.PRIVACY_POLICY)
        }, navRowParams(ctx).apply { topMargin = ctx.dp(4) })
        addView(ctx.button(R.string.common_done, leave), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = ctx.dp(16)
        })
    }
    return PageContent(FrameLayout(ctx).apply {
        addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
    }, onStart = renderHint, onFocus = renderHint)
}
