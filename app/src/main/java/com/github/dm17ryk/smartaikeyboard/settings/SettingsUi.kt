package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.OldPhoneIcons
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider

// Small view builders shared by the settings pages. Everything is built in code, no XML.

internal fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

/** The phone's language runs right to left (Hebrew, Arabic, Persian...): the screen is mirrored. */
internal val Context.isRtl: Boolean get() = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

/**
 * A field the user types in. The rest of the screen runs the way the phone's language does (see
 * SettingsActivity), but typed text runs the way its own first letter does, so English typed on a
 * Hebrew phone keeps its period at the end; without a letter, it follows the screen. Like the rest of
 * the screen, it starts at the screen's start side.
 */
internal fun <T : EditText> T.typedText(): T = apply {
    textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
}

/** A vertical column, the body of every page. */
internal fun Context.column(build: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    build()
}

internal fun Context.title(text: String) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
    setPadding(0, 0, 0, dp(12))
}

internal fun Context.section(text: String) = TextView(this).apply {
    this.text = text.uppercase()
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    letterSpacing = 0.08f
    setPadding(0, dp(24), 0, dp(8))
}

/** A smaller heading inside a section. */
internal fun Context.subheading(text: String) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    setPadding(0, dp(10), 0, dp(6))
}

/** A short explanation under a setting. */
internal fun Context.note(text: String) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    alpha = 0.75f
    setPadding(0, dp(2), 0, dp(8))
}

/** A small line under a button saying what it did, starting with [text] (the last result kept). */
internal fun Context.statusLine(text: String) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    setPadding(0, dp(6), 0, 0)
}

internal fun Context.row(vararg views: View) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    views.forEach { addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }) }
}

internal fun Context.button(text: String, onClick: () -> Unit) = MaterialButton(this).apply {
    this.text = text
    setOnClickListener { onClick() }
}

internal fun Context.switch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) = MaterialSwitch(this).apply {
    text = label
    isChecked = checked
    setOnCheckedChangeListener { _, c -> onChange(c) }
}

/** A captioned slider over [range]; [step] must divide the range, and [value] be on a step. */
internal fun Context.slider(label: String, range: IntRange, value: Int, unit: String, step: Int = 1, onChange: (Int) -> Unit): View =
    slider(label, range, value, { "$it$unit" }, step, onChange)

/** A [label]led slider whose value is written by [shown], as a time kept in ms and shown in seconds (#682). */
internal fun Context.slider(
    label: String,
    range: IntRange,
    value: Int,
    shown: (Int) -> String,
    step: Int = 1,
    onChange: (Int) -> Unit,
): View {
    val caption = TextView(this)
    fun show(v: Int) { caption.text = "$label: ${shown(v)}" }
    show(value)
    val slider = Slider(this).apply {
        valueFrom = range.first.toFloat()
        valueTo = range.last.toFloat()
        stepSize = step.toFloat()
        this.value = value.toFloat()
        // The bubble while dragging, and what TalkBack reads: as the caption has it.
        setLabelFormatter { shown(it.toInt()) }
        addOnChangeListener { _, v, fromUser -> show(v.toInt()); if (fromUser) onChange(v.toInt()) }
    }
    return column {
        addView(caption)
        addView(slider)
    }
}

/** Moves a [slider] made above to [value] without calling its onChange (e.g. after a reset). */
internal fun View.setSlider(value: Int) {
    val slider = (this as? ViewGroup)?.getChildAt(1) as? Slider ?: return
    slider.value = value.toFloat().coerceIn(slider.valueFrom, slider.valueTo)
}

/**
 * Exclusive choices side by side. When a label does not fit its share of the row on one line, the
 * buttons first give up most of their side padding; when that is not enough (a large font, a long
 * word), they are stacked as a list, where a label may wrap: none is cut (#882).
 */
internal class ChoiceRow(context: Context) : MaterialButtonToggleGroup(context) {

    /** Each button's side padding as it was made, to go back to. */
    private val madeWith = HashMap<View, Pair<Int, Int>>()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            fit(MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun fit(room: Int) {
        val buttons = (0 until childCount).map { getChildAt(it) as MaterialButton }
        val shown = buttons.filter { it.visibility != View.GONE }
        if (shown.isEmpty()) return
        buttons.forEach { b -> madeWith.getOrPut(b) { b.paddingLeft to b.paddingRight } }
        val share = room / shown.size
        val narrowest = context.dp(NARROW_PADDING_DP)
        fun fits(padding: (MaterialButton) -> Int) = shown.all { it.paint.measureText(it.text.toString()) <= share - padding(it) }
        val asMade = fits { madeWith.getValue(it).let { (left, right) -> left + right } }
        val narrow = !asMade && fits { 2 * narrowest }
        val stacked = !asMade && !narrow

        buttons.forEach { b ->
            val (left, right) = madeWith.getValue(b)
            val l = if (narrow) minOf(left, narrowest) else left
            val r = if (narrow) minOf(right, narrowest) else right
            if (b.paddingLeft != l || b.paddingRight != r) b.setPadding(l, b.paddingTop, r, b.paddingBottom)
        }
        val wanted = if (stacked) VERTICAL else HORIZONTAL
        if (orientation == wanted) return
        orientation = wanted
        buttons.forEach { b ->
            b.maxLines = if (stacked) Int.MAX_VALUE else 1
            b.ellipsize = if (stacked) null else TextUtils.TruncateAt.END
            b.layoutParams = (b.layoutParams as LinearLayout.LayoutParams).apply {
                width = if (stacked) MATCH_PARENT else 0
                weight = if (stacked) 0f else 1f
            }
        }
    }

    private companion object {
        const val NARROW_PADDING_DP = 4
    }
}

/** A row of exclusive choices; the picked one is filled. */
internal fun Context.choiceRow(labels: List<String>, selected: Int, onPick: (Int) -> Unit) = ChoiceRow(this).apply {
    isSingleSelection = true
    isSelectionRequired = true
    labels.forEachIndexed { i, label ->
        val b = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            id = View.generateViewId()
            text = label
            isAllCaps = false
        }
        addView(b, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (i == selected) check(b.id)
    }
    addOnButtonCheckedListener { _, id, checked -> if (checked) onPick(indexOfChild(findViewById(id))) }
}

// The same builders, with their text from the app's strings (#604): a page names a string resource
// instead of writing English in code, so it follows the phone's language. SettingsLiteralsTest keeps
// literal labels out of the pages.

internal fun Context.title(@StringRes text: Int) = title(getString(text))

internal fun Context.section(@StringRes text: Int) = section(getString(text))

internal fun Context.subheading(@StringRes text: Int) = subheading(getString(text))

internal fun Context.note(@StringRes text: Int) = note(getString(text))

internal fun Context.statusLine(@StringRes text: Int) = statusLine(getString(text))

internal fun Context.button(@StringRes text: Int, onClick: () -> Unit) = button(getString(text), onClick)

internal fun Context.switch(@StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit) =
    switch(getString(label), checked, onChange)

internal fun Context.slider(@StringRes label: Int, range: IntRange, value: Int, unit: String, step: Int = 1, onChange: (Int) -> Unit): View =
    slider(getString(label), range, value, unit, step, onChange)

/** A row of exclusive choices, their labels from the app's strings. */
internal fun Context.choiceRow(@StringRes labels: IntArray, selected: Int, onPick: (Int) -> Unit) =
    choiceRow(labels.map { getString(it) }, selected, onPick)

/** A thin rounded outline, readable on light and dark backgrounds. */
internal fun Context.outline(color: Int = OUTLINE, widthDp: Int = 1) = GradientDrawable().apply {
    cornerRadius = dp(14).toFloat()
    setStroke(dp(widthDp), color)
}

/** Two cells per row; an odd last cell keeps its half width. */
internal fun Context.twoColumns(cells: List<View>) = column {
    cells.chunked(2).forEach { pair ->
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        pair.forEach { row.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }) }
        if (pair.size == 1) row.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
}

/**
 * A tappable row: glyph, title, short description and a chevron (settings categories, help links). The
 * description takes at most [descriptionLines] lines and ends with an ellipsis past them; a page that
 * must show it in full passes [Int.MAX_VALUE] (#275).
 */
internal fun Context.navRow(
    glyph: String,
    title: String,
    description: String,
    descriptionLines: Int = NAV_ROW_DESCRIPTION_LINES,
    onClick: () -> Unit,
): View = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    setPadding(dp(12), dp(12), dp(12), dp(12))
    background = outline()
    foreground = TypedValue().let {
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        context.getDrawable(it.resourceId)
    }
    addView(TextView(context).apply {
        text = OldPhoneIcons.shown(glyph)
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
    }, LinearLayout.LayoutParams(dp(44), WRAP_CONTENT).apply { marginEnd = dp(12) })
    addView(column {
        addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        })
        // A search result (#60) may have none.
        if (description.isNotEmpty()) addView(TextView(context).apply {
            text = OldPhoneIcons.shown(description)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            alpha = 0.7f
            maxLines = descriptionLines
            ellipsize = TextUtils.TruncateAt.END
        })
    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    addView(TextView(context).apply {
        // Points the way the row leads, to the screen's end side: left on a right-to-left screen.
        // Pinned left to right, so the glyph is never mirrored a second time by the text's direction.
        text = if (context.isRtl) "‹" else "›"
        textDirection = View.TEXT_DIRECTION_LTR
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        alpha = 0.5f
        // The texts take the rest of the row; a gap keeps their longest line clear of the chevron (#271).
    }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(NAV_ROW_CHEVRON_GAP_DP) })
    contentDescription = "$title. $description"
    setOnClickListener { onClick() }
}

/** The lines a [navRow]'s description takes at most, unless its page asks for more. */
internal const val NAV_ROW_DESCRIPTION_LINES = 2

/** The gap between a [navRow]'s texts and its chevron (#271). */
internal const val NAV_ROW_CHEVRON_GAP_DP = 12

/** Full width with a gap under it, for a list of [navRow]s. */
internal fun navRowParams(ctx: Context) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.dp(8) }

/** The space at each side of a settings page on a phone. */
internal const val PAGE_SIDE_DP = 16

/**
 * The side padding of a page [width] pixels wide (#270): [minSide] at least, more where the page is
 * wider than [maxContent] (0: no limit), so its content keeps that width, centred.
 */
internal fun pageSidePadding(width: Int, maxContent: Int, minSide: Int): Int =
    if (maxContent <= 0) minSide else maxOf(minSide, (width - maxContent) / 2)

/**
 * The scrolling view a settings page sits in. On a tablet (values-sw600dp) it keeps the page's
 * content at a readable width, centred, by widening the page's side padding (#270); a phone keeps
 * [PAGE_SIDE_DP] at each side, either way up. The page stays its only child, as wide as the window,
 * so scrolling and pointing out a setting ([spotlight]) work as before.
 */
internal class PageScrollView(context: Context) : ScrollView(context) {
    private val maxContent = context.resources.getDimensionPixelSize(R.dimen.settings_page_max_content_width)
    private val minSide = context.dp(PAGE_SIDE_DP)

    /** Told when a touch starts anywhere on the page: the user takes over from [spotlight]. */
    var onUserTouch: (() -> Unit)? = null

    /** Told of every touch and key anywhere on the screen, the header too ([SettingsActivity.onUserInteraction]). */
    var onUserInput: (() -> Unit)? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) onUserTouch?.invoke()
        return super.dispatchTouchEvent(ev)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val page = getChildAt(0)
        if (page != null) {
            val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
            val side = pageSidePadding(width, maxContent, minSide)
            // Unchanged padding asks for no new layout: this runs before the page is measured.
            if (page.paddingLeft != side || page.paddingRight != side) page.setPadding(side, page.paddingTop, side, page.paddingBottom)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** Mid-grey with low alpha: visible on both the light and the dark system theme. */
internal const val OUTLINE = 0x40888888
