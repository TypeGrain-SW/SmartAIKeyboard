package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.EditAction
import com.github.dm17ryk.smartaikeyboard.ime.EditKeys
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * The editing panel (#28), shown in place of the keys by the Edit text tool: arrows, Home and End to
 * move the cursor, Select to make the arrows select, Select all, Copy, Cut, Paste, Undo, Redo and
 * Backspace. Holding an arrow or Backspace repeats it. ABC goes back to the keys.
 */
class EditPanelView(context: Context) : LinearLayout(context) {

    var onAction: (EditAction) -> Unit = {}
    var onAbc: () -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private var textColor = 0xFFE0E0E0.toInt()
    private var hintColor = 0xFF9E9E9E.toInt()
    private var accent = 0xFF4FC3F7.toInt()
    private var accentText = 0xFF000000.toInt()
    private var tileColor = 0x22FFFFFF
    private var pressedColor = 0x44FFFFFF

    private var selecting = false

    private val tiles = LinkedHashMap<EditAction, FrameLayout>()
    private val faces = HashMap<EditAction, View>()

    private val grid = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(6), dp(4), dp(6), dp(4))
    }
    private val note = BarNote(context)
    private val abc = AbcButton(context) { feedback(it); onAbc() }

    private val handler = Handler(Looper.getMainLooper())
    /** The button being held, and how many times it has repeated. */
    private var held: EditAction? = null
    private var repeats = 0
    private val repeat = object : Runnable {
        override fun run() {
            val action = held ?: return
            repeats++
            onAction(action)
            handler.postDelayed(this, EditKeys.repeatDelayMs(repeats))
        }
    }

    init {
        orientation = VERTICAL
        for (row in ROWS) {
            val line = LinearLayout(context).apply { orientation = HORIZONTAL }
            for (action in row) {
                val weight = if (action == EditAction.BACKSPACE) 2f else 1f
                line.addView(tile(action), LayoutParams(0, MATCH, weight))
            }
            grid.addView(line, LayoutParams(MATCH, 0, 1f))
        }
        addView(grid, LayoutParams(MATCH, 0, 1f))
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(abc, LayoutParams(WRAP, MATCH))
            addView(note, LayoutParams(0, MATCH, 1f))
        }
        addView(bar, LayoutParams(MATCH, dp(BAR_DP)))
        setSelecting(false)
    }

    /** Shows whether Select is on: its button lights up and the note says what the arrows do. */
    fun setSelecting(on: Boolean) {
        selecting = on
        note.text = context.getString(if (on) R.string.edit_selecting else R.string.edit_how_to)
        tiles[EditAction.SELECT]?.let {
            style(EditAction.SELECT, it)
            it.isSelected = on // TalkBack reads the toggle's state on the tile itself
        }
    }

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle) {
        setBackgroundColor(theme.deck)
        textColor = theme.stripText
        hintColor = theme.hint
        accent = theme.accent.top
        accentText = theme.accent.legend
        tileColor = (textColor and 0x00FFFFFF) or 0x1A000000
        pressedColor = (textColor and 0x00FFFFFF) or 0x40000000
        abc.applyTheme(theme, keys)
        note.setTextColor(hintColor)
        for ((action, tile) in tiles) style(action, tile)
    }

    /** A held button stops repeating when the panel goes away. */
    override fun onDetachedFromWindow() {
        stopRepeat()
        super.onDetachedFromWindow()
    }

    private fun tile(action: EditAction): FrameLayout {
        val face: View = ICONS[action]?.let { (res, turn) ->
            ImageView(context).apply {
                setImageResource(res)
                rotation = turn
                scaleType = ImageView.ScaleType.CENTER
            }
        } ?: WordFitText(context).apply {
            text = LABELS[action]?.let(context::getString)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(4), 0, dp(4), 0)
        }
        val tile = FrameLayout(context).apply {
            contentDescription = (DESCRIPTIONS[action] ?: LABELS[action])?.let(context::getString)
            isFocusable = false
            addView(face, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        // Accessibility services click without touching; a touch never calls the click listener below.
        tile.setOnClickListener { feedback(it); onAction(action) }
        if (action.repeats) holdToRepeat(tile, action)
        tiles[action] = tile
        faces[action] = face
        style(action, tile)
        return tile
    }

    private fun style(action: EditAction, tile: FrameLayout) {
        val on = action == EditAction.SELECT && selecting
        tile.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), rounded(pressedColor))
            addState(intArrayOf(), rounded(if (on) accent else tileColor))
        }
        val color = if (on) accentText else textColor
        when (val face = faces[action]) {
            is ImageView -> face.imageTintList = ColorStateList.valueOf(color)
            is TextView -> face.setTextColor(color)
        }
    }

    private fun rounded(color: Int) = InsetDrawable(
        GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(color)
        },
        dp(3),
    )

    /** The button acts at once when touched, then again and again while it is held. */
    @SuppressLint("ClickableViewAccessibility")
    private fun holdToRepeat(tile: View, action: EditAction) {
        tile.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stopRepeat()
                    v.isPressed = true
                    feedback(v)
                    onAction(action)
                    held = action
                    repeats = 0
                    handler.postDelayed(repeat, EditKeys.repeatDelayMs(0))
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    // Another finger may hold a newer button: only the button that repeats stops it.
                    if (held == action) stopRepeat()
                }
            }
            true
        }
    }

    private fun stopRepeat() {
        held = null
        handler.removeCallbacks(repeat)
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    companion object {
        private const val BAR_DP = 44
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

        /** The buttons, row by row: the arrows on the left, the commands on the right. */
        private val ROWS = listOf(
            listOf(EditAction.HOME, EditAction.UP, EditAction.END, EditAction.SELECT_ALL, EditAction.COPY),
            listOf(EditAction.LEFT, EditAction.SELECT, EditAction.RIGHT, EditAction.CUT, EditAction.PASTE),
            listOf(EditAction.UNDO, EditAction.DOWN, EditAction.REDO, EditAction.BACKSPACE),
        )

        /** Buttons drawn as icons: the drawable and how far it is turned (the arrow points left). */
        private val ICONS = mapOf(
            EditAction.LEFT to (R.drawable.ic_edit_arrow to 0f),
            EditAction.UP to (R.drawable.ic_edit_arrow to 90f),
            EditAction.RIGHT to (R.drawable.ic_edit_arrow to 180f),
            EditAction.DOWN to (R.drawable.ic_edit_arrow to 270f),
            EditAction.BACKSPACE to (R.drawable.ic_key_backspace to 0f),
        )

        private val LABELS = mapOf(
            EditAction.HOME to R.string.edit_home,
            EditAction.END to R.string.edit_end,
            EditAction.SELECT to R.string.edit_select,
            EditAction.SELECT_ALL to R.string.undo_menu_select_all,
            EditAction.COPY to R.string.undo_menu_copy,
            EditAction.CUT to R.string.undo_menu_cut,
            EditAction.PASTE to R.string.undo_menu_paste,
            EditAction.UNDO to R.string.toolbar_undo_desc,
            EditAction.REDO to R.string.toolbar_redo_desc,
        )

        /** What a screen reader says, where the label alone is not enough. */
        private val DESCRIPTIONS = mapOf(
            EditAction.LEFT to R.string.edit_left_desc,
            EditAction.RIGHT to R.string.edit_right_desc,
            EditAction.UP to R.string.edit_up_desc,
            EditAction.DOWN to R.string.edit_down_desc,
            EditAction.HOME to R.string.edit_home_desc,
            EditAction.END to R.string.edit_end_desc,
            EditAction.BACKSPACE to R.string.key_name_delete,
        )
    }
}
