package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * Type for the Translate panel (#149): while the user types a new text on the keys, this line above them
 * shows it, in place of the suggestions. The field is not touched. Cancel goes back to the panel with the
 * old text; Translate (or Enter) goes back and translates the typed one.
 *
 * The language search (#198) types here the same way: the line shows the query and, as it is typed, the
 * languages that match it. Tapping one picks it; Done (or Enter) goes back to the list, filtered. The
 * Fix & style panel's own instruction (#328) is typed here too ([showInstruction]).
 */
class TranslateInputBar(context: Context) : LinearLayout(context) {

    var onCancel: () -> Unit = {}
    var onDone: () -> Unit = {}
    /** A language of the search line was tapped, by its index in the list given to [showSearch]. */
    var onMatch: (Int) -> Unit = {}
    var feedback: (View) -> Unit = {}

    private var textColor = 0xFFE0E0E0.toInt()
    private var hintColor = 0xFF9E9E9E.toInt()

    private val cancel = button("✕", context.getString(R.string.input_cancel_desc)) { onCancel() }
    private val pair = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        setPaddingRelative(0, 0, dp(8), 0)
    }
    private val text = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        // The end of the text, where the user types, stays in sight.
        ellipsize = TextUtils.TruncateAt.START
    }
    private val matchRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val matches = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        visibility = GONE
        addView(matchRow, ViewGroup.LayoutParams(WRAP, MATCH))
    }
    private val done = button(context.getString(R.string.undo_menu_translate), context.getString(R.string.input_translate_desc)) { onDone() }.apply { typeface = Typeface.DEFAULT_BOLD }
    private var typed = ""

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        // Over the suggestions: it takes the touches meant for them.
        isClickable = true
        addView(cancel, LayoutParams(dp(40), MATCH))
        addView(pair, LayoutParams(WRAP, MATCH))
        addView(text, LayoutParams(0, MATCH, 1f))
        addView(matches, LayoutParams(0, MATCH, 1f))
        addView(done, LayoutParams(WRAP, MATCH))
        show("", "")
    }

    /**
     * The typed text with a cursor at its end, and the pair it is for ("EN → RU"). [byGoogle]: Google
     * Translate will translate it, and its rules want the button to say so (#917).
     */
    fun show(typed: String, pairLabel: String, byGoogle: Boolean = false) {
        layOut(withMatches = false)
        cancel.contentDescription = context.getString(R.string.input_cancel_desc)
        setDone(
            context.getString(if (byGoogle) R.string.input_translate_google else R.string.undo_menu_translate),
            context.getString(if (byGoogle) R.string.input_translate_google_desc else R.string.input_translate_desc),
        )
        this.typed = typed
        pair.text = pairLabel
        text.text = if (typed.isEmpty()) context.getString(R.string.input_translate_hint) else "$typed▏"
        text.setTextColor(if (typed.isEmpty()) hintColor else textColor)
    }

    /**
     * The Fix & style panel's own instruction (#328): [typed] with a cursor at its end, or the question
     * "What should I do with the text?". Done (or Enter) runs it.
     */
    fun showInstruction(typed: String) {
        layOut(withMatches = false)
        cancel.contentDescription = context.getString(R.string.style_own_cancel_desc)
        setDone(context.getString(R.string.style_own_done), context.getString(R.string.style_own_done_desc))
        this.typed = typed
        pair.text = "✎"
        text.text = if (typed.isEmpty()) context.getString(R.string.style_own_hint) else "$typed▏"
        text.setTextColor(if (typed.isEmpty()) hintColor else textColor)
    }

    /**
     * The language search: [query] with a cursor at its end, and the languages that match it ([labels],
     * best first; [descriptions] for TalkBack). With an empty query, only the hint shows.
     */
    fun showSearch(query: String, labels: List<String>, descriptions: List<String>) {
        layOut(withMatches = query.isNotEmpty())
        cancel.contentDescription = context.getString(R.string.translate_search_cancel_desc)
        setDone(context.getString(R.string.translate_search_done), context.getString(R.string.translate_search_done_desc))
        typed = query
        pair.text = "🔍"
        text.text = if (query.isEmpty()) context.getString(R.string.translate_search_typing_hint) else "$query▏"
        text.setTextColor(if (query.isEmpty()) hintColor else textColor)
        matchRow.removeAllViews()
        if (query.isNotEmpty() && labels.isEmpty()) {
            matchRow.addView(TextView(context).apply {
                text = context.getString(R.string.translate_search_no_match)
                setTextColor(hintColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(8), 0, dp(8), 0)
            }, LayoutParams(WRAP, MATCH))
        }
        labels.forEachIndexed { i, label ->
            matchRow.addView(TextView(context).apply {
                text = label
                contentDescription = descriptions.getOrNull(i) ?: label
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                gravity = Gravity.CENTER
                maxLines = 1
                val face = InsetDrawable(
                    GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setStroke(dp(1), hintColor) },
                    dp(2), dp(5), dp(2), dp(5),
                )
                PanelControl.setFace(this, face, PanelControl.OUTLINE_PAD_DP)
                isFocusable = false
                setOnClickListener { feedback(it); onMatch(i) }
            }, LayoutParams(WRAP, MATCH))
        }
        // The best match first in sight: on the left, or on the right in a right-to-left layout.
        matches.post {
            val end = (matchRow.width - matches.width).coerceAtLeast(0)
            matches.scrollTo(if (layoutDirection == LAYOUT_DIRECTION_RTL) end else 0, 0)
        }
    }

    /** The button's label; one on two lines is smaller, so that the typed text keeps its room. */
    private fun setDone(label: String, description: String) {
        done.text = label
        done.contentDescription = description
        done.setTextSize(TypedValue.COMPLEX_UNIT_SP, if ('\n' in label) TWO_LINES_SP else BUTTON_SP)
    }

    /** Type: the text takes the line. Search with a query: the query is short, the matches take the rest. */
    private fun layOut(withMatches: Boolean) {
        matches.visibility = if (withMatches) VISIBLE else GONE
        val params = text.layoutParams as LayoutParams
        val width = if (withMatches) WRAP else 0
        val weight = if (withMatches) 0f else 1f
        if (params.width != width || params.weight != weight) {
            params.width = width
            params.weight = weight
            text.layoutParams = params
        }
        text.maxWidth = if (withMatches) dp(QUERY_MAX_DP) else Int.MAX_VALUE
    }

    fun applyTheme(theme: KeyboardTheme) {
        setBackgroundColor(theme.deck)
        textColor = theme.stripText
        hintColor = theme.hint
        cancel.setTextColor(textColor)
        pair.setTextColor(hintColor)
        done.setTextColor(theme.accent.legend)
        val face = InsetDrawable(
            GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(theme.accent.top) },
            dp(4), dp(4), dp(4), dp(4),
        )
        PanelControl.setFace(done, face, PanelControl.FILLED_PAD_DP)
        text.setTextColor(if (typed.isEmpty()) hintColor else textColor)
    }

    private fun button(label: String, description: String, onTap: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, BUTTON_SP)
        setPadding(dp(12), 0, dp(12), 0)
        contentDescription = description
        isFocusable = false
        setOnClickListener { feedback(it); onTap() }
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        /** The widest the query gets next to the matches. */
        const val QUERY_MAX_DP = 120
        const val BUTTON_SP = 15f
        const val TWO_LINES_SP = 11f
    }
}
