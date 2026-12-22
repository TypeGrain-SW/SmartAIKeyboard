package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.Emoticons

/**
 * Emoticons ↔ emoji (#288), opened from Help & feedback: every row of [Emoticons.TABLE] both ways,
 * built from the table itself, so the page never goes out of date.
 */
fun emoticonsPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val root = ctx.column {
        addView(ctx.note(ctx.getString(R.string.emoticons_intro)))
        addView(ctx.section(ctx.getString(R.string.emoticons_to_emoji)))
        emoticonHelpRows().forEach { (typed, emoji) -> addView(ctx.tableRow(typed, emoji, textFirst = true), rowParams()) }
        addView(ctx.section(ctx.getString(R.string.emoticons_to_text)))
        emojiHelpRows().forEach { (emoji, texts) -> addView(ctx.tableRow(emoji, texts, textFirst = false), rowParams()) }
    }
    return PageContent(root)
}

/** Between the spellings of one row. */
internal const val HELP_SEPARATOR = "   "

/** Emoticon to emoji: one line per row of the table, its spellings and the emoji they offer, best first. */
internal fun emoticonHelpRows(): List<Pair<String, String>> =
    Emoticons.TABLE.map { it.texts.joinToString(HELP_SEPARATOR) to it.emoji.joinToString(HELP_SEPARATOR) }

/** Emoji to emoticon: one line per emoji of the table, and the text forms it offers. */
internal fun emojiHelpRows(): List<Pair<String, String>> =
    Emoticons.backTable().map { (emoji, texts) -> emoji to texts.joinToString(HELP_SEPARATOR) }

private fun rowParams() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)

/**
 * One line of the table: [from], an arrow, [to]. The text side ([textFirst]: [from]) is always laid out
 * left to right, so ":)" never turns into "(:" in Hebrew; the arrow points the way the page reads.
 */
private fun Context.tableRow(from: String, to: String, textFirst: Boolean): View = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    setPadding(dp(4), dp(6), dp(4), dp(6))
    addView(cell(from, text = textFirst), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    addView(TextView(context).apply {
        text = if (isRtl) "←" else "→"
        gravity = Gravity.CENTER
        alpha = 0.6f
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
    }, LinearLayout.LayoutParams(dp(36), WRAP_CONTENT))
    addView(cell(to, text = !textFirst), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    contentDescription = from + ", " + to
}

/** A cell: emoticons left to right in a fixed-width font, or emoji a little larger. */
private fun Context.cell(value: String, text: Boolean) = TextView(this).apply {
    this.text = value
    if (text) {
        typeface = android.graphics.Typeface.MONOSPACE
        textDirection = View.TEXT_DIRECTION_LTR
        // Still placed at the page's start, so a Hebrew page lines it up on the right like the emoji.
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    } else {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
    }
}
