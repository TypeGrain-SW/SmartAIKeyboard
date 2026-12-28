package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/*
 * The controls every keyboard panel shares (#236): a switch for an on/off, a slider for a number and a
 * drop-down for a one-of-many choice, each at least [PanelControl.TOUCH_DP] high, with a label, a
 * content description TalkBack reads with its state, and the theme's panel colors ([PanelColors]).
 * They work inside the keyboard's own window: nothing opens a popup window or a dialog.
 */

/** The colors of a panel's controls, from the keyboard theme, as the panels already use them. */
data class PanelColors(val text: Int, val hint: Int, val accent: Int, val accentText: Int) {
    companion object {
        /** Until the theme is applied. */
        val DEFAULT = PanelColors(0xFFE0E0E0.toInt(), 0xFF9E9E9E.toInt(), 0xFF4FC3F7.toInt(), 0xFF000000.toInt())

        fun of(theme: KeyboardTheme) = PanelColors(theme.stripText, theme.hint, theme.accent.top, theme.accent.legend)
    }
}

/** The sizes the controls share. */
internal object PanelControl {
    /** The least height (and width) a finger can hit reliably. */
    const val TOUCH_DP = 48
    const val TEXT_SP = 13f
    const val SIDE_PAD_DP = 10
    const val GAP_DP = 8
    const val CORNER_DP = 14
    /** The outline's inset inside a control's touch area, so the outline is smaller than what can be hit. */
    const val INSET_X_DP = 3
    const val INSET_Y_DP = 6
    const val TRACK_WIDTH_DP = 34
    const val TRACK_HEIGHT_DP = 20
    const val THUMB_DP = 14
    const val THUMB_MARGIN_DP = 3
    const val OPEN_STROKE_DP = 2
    const val STROKE_DP = 1
    const val DISABLED_ALPHA = 0.35f
    /** From a filled button's edge to its label: its round ends need more room than an outline's. */
    const val FILLED_PAD_DP = 18
    const val OUTLINE_PAD_DP = 12
    /** The class names TalkBack knows these roles by. */
    const val ROLE_SWITCH = "android.widget.Switch"
    const val ROLE_DROP_DOWN = "android.widget.Spinner"

    fun dp(view: View, value: Int): Int = (view.resources.displayMetrics.density * value).toInt()

    /** The rounded outline (or fill) of a control, inside its touch area. */
    fun outline(view: View, color: Int, strokeDp: Int, filled: Boolean = false) = InsetDrawable(
        GradientDrawable().apply {
            cornerRadius = dp(view, CORNER_DP).toFloat()
            if (filled) setColor(color) else setStroke(dp(view, strokeDp), color)
        },
        dp(view, INSET_X_DP), dp(view, INSET_Y_DP), dp(view, INSET_X_DP), dp(view, INSET_Y_DP),
    )

    /**
     * Draws the button [view] on [face], its label [sideDp] from the sides. A background replaces a view's
     * padding with its own insets, so the padding must be set after it, or the label touches the face's ends.
     */
    fun setFace(view: View, face: Drawable, sideDp: Int) {
        view.background = face
        view.setPadding(dp(view, sideDp), 0, dp(view, sideDp), 0)
    }

    /** TalkBack reads [view] as a [role] (a class name such as Switch); [checked] non-null: it is checkable. */
    fun describeAs(view: View, role: String, checked: () -> Boolean? = { null }) {
        ViewCompat.setAccessibilityDelegate(view, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = role
                val on = checked() ?: return
                info.isCheckable = true
                info.checked = if (on) AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE else AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE
            }
        })
    }
}

/**
 * An on/off with its [label] and a small switch after it; the whole row is the touch target. [onChange]
 * runs only when the user flips it, never for [setOn].
 */
class PanelSwitch(context: Context, label: String, description: String) : LinearLayout(context) {

    var onChange: (Boolean) -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    var isOn = false
        private set

    private var colors = PanelColors.DEFAULT
    private val labelText = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, PanelControl.TEXT_SP)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val thumb = View(context)
    private val track = FrameLayout(context).apply {
        addView(thumb, FrameLayout.LayoutParams(dp(PanelControl.THUMB_DP), dp(PanelControl.THUMB_DP)))
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(PanelControl.TOUCH_DP)
        setPaddingRelative(dp(PanelControl.SIDE_PAD_DP), 0, dp(PanelControl.SIDE_PAD_DP), 0)
        contentDescription = description
        isFocusable = false
        addView(labelText, LayoutParams(WRAP, WRAP))
        addView(track, LayoutParams(dp(PanelControl.TRACK_WIDTH_DP), dp(PanelControl.TRACK_HEIGHT_DP)).apply {
            marginStart = dp(PanelControl.GAP_DP)
        })
        setOnClickListener {
            feedback(it)
            setOn(!isOn)
            onChange(isOn)
        }
        PanelControl.describeAs(this, PanelControl.ROLE_SWITCH) { isOn }
        paint()
    }

    /** Shows [on] without telling [onChange]. */
    fun setOn(on: Boolean) {
        if (on == isOn) return
        isOn = on
        paint()
    }

    fun applyColors(colors: PanelColors) {
        this.colors = colors
        paint()
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else PanelControl.DISABLED_ALPHA
    }

    private fun paint() {
        val palette = colors
        labelText.setTextColor(palette.text)
        track.background = GradientDrawable().apply {
            cornerRadius = dp(PanelControl.TRACK_HEIGHT_DP).toFloat()
            if (isOn) setColor(palette.accent) else setStroke(dp(PanelControl.STROKE_DP), palette.hint)
        }
        thumb.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (isOn) palette.accentText else palette.hint)
        }
        (thumb.layoutParams as FrameLayout.LayoutParams).apply {
            gravity = Gravity.CENTER_VERTICAL or if (isOn) Gravity.END else Gravity.START
            marginStart = dp(PanelControl.THUMB_MARGIN_DP)
            marginEnd = dp(PanelControl.THUMB_MARGIN_DP)
        }
        thumb.requestLayout()
    }

    private fun dp(v: Int) = PanelControl.dp(this, v)

    private companion object {
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}

/**
 * A number on a slider (#236): the value as [format] writes it ("Width 30"), then the bar. [onChange]
 * gets every step while a finger drags (done = false) and the value it is let go at (done = true); a
 * step by TalkBack's scroll actions is done at once. [setValue] moves the thumb without telling it.
 */
class PanelSlider(
    context: Context,
    private val steps: SliderSteps,
    description: String,
    private val format: (Int) -> String,
) : LinearLayout(context) {

    var onChange: (value: Int, done: Boolean) -> Unit = { _, _ -> }
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private var dragging = false
    private val valueText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, PanelControl.TEXT_SP)
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        maxLines = 1
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // the bar reads the value
    }
    private val bar = SeekBar(context).apply {
        max = steps.lastPosition
        contentDescription = description
        minimumHeight = dp(PanelControl.TOUCH_DP)
    }

    /** The value the thumb is at. */
    val value: Int get() = steps.valueAt(bar.progress)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(PanelControl.TOUCH_DP)
        setPaddingRelative(dp(PanelControl.SIDE_PAD_DP), 0, 0, 0)
        // As wide as the widest value, so the bar does not jump as the number changes.
        valueText.minWidth = steps.values.maxOf { valueText.paint.measureText(format(it)).toInt() }
        addView(valueText, LayoutParams(WRAP, MATCH))
        addView(bar, LayoutParams(0, MATCH, 1f))
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                show(steps.valueAt(progress))
                if (fromUser) onChange(steps.valueAt(progress), !dragging)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                dragging = true
                feedback(seekBar)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                dragging = false
                onChange(steps.valueAt(seekBar.progress), true)
            }
        })
        show(value)
    }

    /** Puts the thumb at [value] (or the nearest step) without telling [onChange]. */
    fun setValue(value: Int) {
        val position = steps.positionOf(value)
        if (bar.progress != position) bar.progress = position
        show(steps.valueAt(position))
    }

    fun applyColors(colors: PanelColors) {
        valueText.setTextColor(colors.text)
        bar.progressTintList = ColorStateList.valueOf(colors.accent)
        bar.thumbTintList = ColorStateList.valueOf(colors.accent)
        bar.progressBackgroundTintList = ColorStateList.valueOf(colors.hint)
    }

    private fun show(value: Int) {
        val text = format(value)
        valueText.text = text
        ViewCompat.setStateDescription(bar, text) // TalkBack reads "Width 30", not a percentage
    }

    private fun dp(v: Int) = PanelControl.dp(this, v)

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}

/**
 * The button of a drop-down: its choice and "▾", outlined, the outline in the accent color while its
 * list is open. TalkBack reads it as a drop-down list with [description] and the choice.
 */
// A framework TextView like every keyboard view: the IME window has no AppCompat theme, and colors are set by hand.
@SuppressLint("AppCompatCustomView")
class DropDownButton(context: Context, private val description: String) : TextView(context) {

    private var colors = PanelColors.DEFAULT

    /** Its list is open. */
    var open = false
        set(value) {
            field = value
            paint()
        }

    init {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, PanelControl.TEXT_SP)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        minHeight = PanelControl.dp(this, PanelControl.TOUCH_DP)
        minWidth = PanelControl.dp(this, PanelControl.TOUCH_DP)
        val pad = PanelControl.dp(this, PanelControl.SIDE_PAD_DP + PanelControl.INSET_X_DP)
        setPadding(pad, 0, pad, 0)
        contentDescription = description
        isFocusable = false
        PanelControl.describeAs(this, PanelControl.ROLE_DROP_DOWN)
        paint()
    }

    /** Shows [label] (and the arrow); TalkBack reads "[description]: [spoken]". */
    fun setChoice(label: String, spoken: String = label) {
        text = "$label  ▾"
        contentDescription = "$description: $spoken"
    }

    fun applyColors(colors: PanelColors) {
        this.colors = colors
        paint()
    }

    private fun paint() {
        setTextColor(colors.text)
        background = if (open) PanelControl.outline(this, colors.accent, PanelControl.OPEN_STROKE_DP)
        else PanelControl.outline(this, colors.hint, PanelControl.STROKE_DP)
    }
}

/**
 * The part of a panel a drop-down's list opens over (#207, #236): [content] under it, and while a
 * [DropDown] is open its list ([DropMenuView]) over all of it, inside the keyboard's own view, as the
 * Translate and Fix & style menus open. One list is open at a time; its Close, its button tapped again,
 * a pick, or [close] (the keyboard's Back) close it.
 */
class DropDownArea(context: Context, private val content: View) : FrameLayout(context) {

    private val menu = DropMenuView(context).also { m ->
        m.visibility = GONE
        m.onClose = { close() }
    }
    private var openOne: DropDown<*>? = null

    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit
        get() = menu.feedback
        set(value) {
            menu.feedback = value
        }

    /** A list is open. */
    val isOpen: Boolean get() = openOne != null

    init {
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(menu, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    /** Closes the open list, if any; true when one was open. */
    fun close(): Boolean {
        val was = openOne ?: return false
        was.button.open = false
        openOne = null
        menu.visibility = GONE
        content.visibility = VISIBLE
        return true
    }

    fun applyColors(colors: PanelColors) = menu.applyColors(colors.text, colors.hint, colors.accent, colors.accentText)

    internal fun isOpen(dropDown: DropDown<*>) = openOne === dropDown

    internal fun open(dropDown: DropDown<*>, title: String, lines: List<String>, selected: Int) {
        openOne?.button?.open = false
        openOne = dropDown
        menu.onPick = { index -> dropDown.pick(index) }
        menu.show(title, lines.map { DropMenuView.Line(it) }, selected, query = null)
        menu.visibility = VISIBLE
        content.visibility = INVISIBLE
        dropDown.button.open = true
    }
}

/**
 * A one-of-many choice (#236): a [DropDownButton] that opens the [options] as a list in [area]. The
 * button shows [label]; the list may say more ([line]). [onPick] runs only when the user picks, never
 * for [select].
 */
class DropDown<T>(
    context: Context,
    private val area: DropDownArea,
    private val title: String,
    description: String,
    private val options: List<T>,
    private val label: (T) -> String,
    private val line: (T) -> String = label,
    private val spoken: (T) -> String = label,
) {
    var onPick: (T) -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private var selected: T? = null

    val button = DropDownButton(context, description).also { b ->
        b.setOnClickListener {
            feedback(it)
            if (area.isOpen(this)) area.close() else area.open(this, title, options.map(line), options.indexOf(selected))
        }
    }

    /** Shows [value] on the button without telling [onPick]. */
    fun select(value: T) {
        selected = value
        button.setChoice(label(value), spoken(value))
    }

    internal fun pick(index: Int) {
        area.close()
        val value = options.getOrNull(index) ?: return
        select(value)
        onPick(value)
    }
}
