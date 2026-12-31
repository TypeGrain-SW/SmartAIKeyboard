package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.os.Build
import android.text.BidiFormatter
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModel
import com.github.dm17ryk.smartaikeyboard.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup

// The search at the top of the settings home (#60).

/**
 * What is typed in the search, for as long as the screen lives: turning the phone keeps it, closing Settings drops
 * it. It is never saved, logged or learned (the field asks the keyboard not to learn from it).
 */
internal class SettingsSearch : ViewModel() {
    var text: String = ""

    /** The page a result opened: Back from it returns to the results. */
    var opened: SettingsPage? = null

    /** A result on the home list itself is shown, over the results: Back returns to them. */
    var aside: Boolean = false

    /** Back has something to return to on the home list. */
    val active: Boolean get() = text.isNotBlank()
}

/** The search field, and its results in place of [home] while something is typed. */
internal fun searchable(host: SettingsHost, search: SettingsSearch, home: View): View {
    val ctx = host.activity
    val lookup by lazy { SettingsLookup(ctx) }
    // Read out when it changes: how many were found.
    val count = ctx.note("").apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    val rows = ctx.column()
    val results = ctx.column {
        addView(count)
        addView(rows, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
    fun show(typed: String) {
        rows.removeAllViews()
        results.isVisible = typed.isNotBlank()
        home.isVisible = typed.isBlank()
        if (typed.isBlank()) return
        val found = lookup.find(typed)
        count.text = when {
            found.isEmpty() -> ctx.getString(R.string.search_nothing)
            found.size > MAX_RESULTS -> ctx.getString(R.string.search_best, MAX_RESULTS)
            else -> ctx.resources.getQuantityString(R.plurals.search_found, found.size, found.size)
        }
        found.take(MAX_RESULTS).forEach { f -> rows.addView(ctx.resultRow(f) { host.openFound(f.entry) }, navRowParams(ctx)) }
    }

    val clear = TextView(ctx).apply {
        text = "✕"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        contentDescription = ctx.getString(R.string.search_clear)
        val ripple = TypedValue().also { ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }
        setBackgroundResource(ripple.resourceId)
    }
    val field = EditText(ctx).typedText().apply {
        // Its name for TalkBack too, before what is typed in it.
        hint = ctx.getString(R.string.search_hint)
        background = null
        setPadding(0, 0, 0, 0)
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT
        // Not learned from, and no full screen editor over the results when the phone is sideways.
        imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        isSaveEnabled = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        setText(if (search.aside) "" else search.text)
        setOnEditorActionListener { v, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) v.hideKeyboard()
            action == EditorInfo.IME_ACTION_SEARCH
        }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable) {
                search.aside = false
                search.text = s.toString()
                clear.isVisible = s.isNotEmpty()
                host.searchChanged()
                show(search.text)
            }
        })
    }
    clear.isVisible = field.text.isNotEmpty()
    clear.setOnClickListener { field.text.clear(); field.requestFocus() }
    val bar = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ctx.outline()
        setPaddingRelative(ctx.dp(12), 0, 0, 0)
        minimumHeight = ctx.dp(48)
        addView(TextView(ctx).apply {
            text = "🔍"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = ctx.dp(8) })
        addView(field, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { topMargin = ctx.dp(8); bottomMargin = ctx.dp(8) })
        addView(clear, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)))
    }
    show(field.text.toString())
    return ctx.column {
        addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.dp(8) })
        addView(results, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(home, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
}

/** "Typing › One-handed mode" and its note; a button for TalkBack. */
private fun Context.resultRow(found: SearchFound, onClick: () -> Unit): View {
    val glyph = found.entry.page?.glyph ?: "⚙️"
    return navRow(glyph, found.path(this), found.about, onClick = onClick).apply {
        contentDescription = listOf(found.title, found.page, found.about).filter { it.isNotEmpty() }.distinct().joinToString(". ")
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        }
    }
}

/**
 * The page and the setting on it. Each name keeps its own direction, so the arrow between them follows the screen's:
 * "›" is a mirrored character and points left on a right-to-left screen.
 */
internal fun SearchFound.path(ctx: Context): String {
    if (entry.wholePage) return title
    val bidi = BidiFormatter.getInstance(ctx.isRtl)
    return bidi.unicodeWrap(page) + " › " + bidi.unicodeWrap(title)
}

internal fun View.hideKeyboard() {
    context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
    clearFocus()
}

/**
 * What to point out for the setting labelled [label] under this view, among what is shown: its switch, its heading or
 * its slider, its row, or its button. Null when the page does not show it now.
 */
internal fun View.findShown(label: String): View? {
    val views = shownViews().toList()
    views.firstOrNull { it is CompoundButton && it.text.toString() == label }?.let { return it }
    views.filterIsInstance<TextView>().filter { it !is Button && it !is EditText }.forEach { v ->
        val text = v.text.toString()
        if (text.startsWith("$label: ")) return v.parent as? View ?: v
        if (text == label || text == label.uppercase()) return rowAround(v)
    }
    return views.firstOrNull { it is MaterialButton && it.parent !is MaterialButtonToggleGroup && it.text.toString() == label }
}

/** The row [text] is the title of, when it is in one that can be tapped; else [text] itself. */
private fun View.rowAround(text: View): View =
    generateSequence(text) { v -> (v.parent as? View)?.takeIf { it !== this } }.firstOrNull { it.isClickable } ?: text

private fun View.shownViews(): Sequence<View> = sequence {
    if (visibility != View.VISIBLE) return@sequence
    yield(this@shownViews)
    if (this@shownViews is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).shownViews())
}

/** More rows than anyone reads: a word more narrows them down. */
internal const val MAX_RESULTS = 40
