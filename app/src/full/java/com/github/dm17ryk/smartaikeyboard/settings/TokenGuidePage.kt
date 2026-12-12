package com.github.dm17ryk.smartaikeyboard.settings

import android.util.TypedValue
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView

/**
 * How to get a GitHub token for Debug mode (#307), opened from the Debug page: each step in words, a
 * picture of where to tap, and a button that opens the page it needs. GitHub's pages open in a real
 * browser ([openForm]): the GitHub app would catch the links and show its own screen instead.
 */
fun tokenGuidePage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val guide = TokenGuide()
    val root = ctx.column {
        addView(body(ctx, guide.guideIntro))
        guide.steps.forEachIndexed { i, step ->
            addView(ctx.section("Step ${i + 1}"))
            addView(ctx.subheading(step.title))
            addView(body(ctx, step.text))
            addView(TokenGuidePicture(ctx, step.picture).apply {
                contentDescription = TokenGuide.describe(step.picture)
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.dp(4) })
            val action = step.action
            if (step.button != null && action != null) {
                addView(ctx.button(step.button) {
                    val url = guide.url(action)
                    if (url == null) host.open(SettingsPage.DEBUG) else ctx.openForm(url)
                }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            }
        }
    }
    return PageContent(root)
}

/** A paragraph of the guide: easier to read than a note, which is for short remarks. */
private fun body(ctx: android.content.Context, text: String) = TextView(ctx).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
    setLineSpacing(0f, 1.1f)
    setPadding(0, ctx.dp(2), 0, ctx.dp(10))
}
