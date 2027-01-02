package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.BarItem
import com.github.dm17ryk.smartaikeyboard.ime.ClipImage
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.ime.ToolbarState
import com.github.dm17ryk.smartaikeyboard.ime.Tools
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import kotlin.math.abs

/**
 * The row above the keys (#80, #160). [ToolbarState] decides what it shows. With the tools grouped:
 * the clipboard or emoji chip, the grid and Hide. The grid turns the row into the tool row (X, the
 * pinned tools, More, Hide). While a word is typed, the suggestion strip and the grid share the row.
 * With the tools not grouped, the pinned tools are always on the bar and the strip takes the whole row.
 * A one-tap tool's notice (#289) takes the clipboard chip's place, or the tool row's free space.
 * The grabber (#25), which resizes the keyboard, is at the left of every bar.
 * Undo and the optional separate Redo (#367, #517) end the row in every state, after what [ToolbarState] lists, so they are always
 * in the same place; right to left they end it on the left. With Hide, and the grid while the tools are
 * grouped, they are compact (#388, #395), close together. While there is nothing to undo or redo, a microphone
 * stands in Undo's place (#1281, [onVoice]).
 */
class ToolbarView(context: Context) : LinearLayout(context) {

    /** Open or close the tools panel: More, or the grid when the tools are not grouped. */
    var onTools: () -> Unit = {}
    /** A pinned tool was tapped. */
    var onTool: (Tool) -> Unit = {}
    var onHide: () -> Unit = {}
    /** The copy can be on screen only while the toolbar has its slot and the window is visible. */
    var onClipSlotChanged: () -> Unit = {}
    var clipSlotVisible = false
        private set

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        updateClipSlot(isVisible)
    }

    private fun updateClipSlot(visible: Boolean = isShown) {
        val next = visible && clip.parent === this
        if (next == clipSlotVisible) return
        clipSlotVisible = next
        onClipSlotChanged()
    }

    /** The clipboard chip was tapped: paste the last copied text. */
    var onPasteClip: () -> Unit = {}
    var onPastePicture: () -> Unit = {}
    var onOpenClipboard: () -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    /**
     * The grabber (#25) is being dragged: [dyPx] is how far the finger moved from where it went down,
     * up negative, on the screen (the bar itself moves as the keyboard grows). Called from the first
     * move past the touch slop on, for every move.
     */
    var onResize: (dyPx: Float) -> Unit = {}

    /**
     * The drag ended: released after [dyPx] (the height to keep), or null when the system took the touch
     * back (the height to give back). A tap, with no drag, calls neither.
     */
    var onResizeEnd: (dyPx: Float?) -> Unit = {}

    private var iconColor = 0xFFE0E0E0.toInt()
    private var accent = 0xFF4FC3F7.toInt()
    private var accentIcon = 0xFF000000.toInt()

    private var state = ToolbarState()
    private var pinned = emptyList<Tool>()
    /** The tool whose panel is open (highlighted), or null. */
    private var active: Tool? = null
    /** The switch tools that are on (Incognito, Lens), highlighted like an open panel's button. */
    private var switchedOn = emptySet<Tool>()
    private var toolsOpen = false
    private var aiVisible = true

    private val grid = button(R.drawable.ic_tb_tools, context.getString(R.string.toolbar_show_desc)) { tapGrid() }
    private val close = button(R.drawable.ic_tb_close, context.getString(R.string.toolbar_close_desc)) { setState(state.collapse()) }
    private val more = button(R.drawable.ic_tb_more, context.getString(R.string.toolbar_all_desc)) { onTools() }
    private val pinButtons = HashMap<Tool, ImageView>()
    private val hide = button(R.drawable.ic_tb_hide, context.getString(R.string.toolbar_hide_desc)) { onHide() }
    private val fill = Space(context)

    /** Takes back the last edit in the field (#367); greyed out while there is none ([setUndoRedo]). */
    var onUndo: () -> Unit = {}
    /** Puts back the edit Undo took back. */
    var onRedo: () -> Unit = {}
    /**
     * The microphone in Undo's place was tapped (#1281); null where voice typing is not offered or the user wants none
     * there: Undo then stays, greyed out.
     */
    var onVoice: (() -> Unit)? = null
        set(value) {
            val changed = (value == null) != (field == null)
            field = value
            if (changed) refresh()
        }
    private var canUndo = false
    private var canRedo = false
    private var separateRedo = false
    private var theme = Themes.GRAPHITE
    private var longPressMs = KeyboardStyle.DEFAULT_LONG_PRESS_MS
    private var textScale = 1f
    internal var editingActions: () -> List<HoldPopup.Row> = { emptyList() }
    private val undo = UndoButton()
    internal val menuShowing get() = undo.popup.showing
    internal fun dismissMenu() = undo.hold.dismiss()
    /** Undo's button, for tests, whatever it shows now. */
    internal val undoButton: ImageView get() = undo

    // The keyboard window has no AppCompat theme, so the AppCompat image view would only add a theme check and tinting.
    @SuppressLint("AppCompatCustomView")
    private inner class UndoButton : ImageView(this@ToolbarView.context) {
        val popup = HoldPopup(this)
        // Holding must never turn into Undo or start listening: it opens the same menu on both faces, even when there is no action or no room for a popup.
        val hold = HoldGesture(this, popup, { longPressMs }, { openMenu(); true }, { super.dispatchTouchEvent(it) })
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            setImageResource(R.drawable.ic_tb_undo)
            scaleType = ScaleType.CENTER_INSIDE
            setOnClickListener {
                // What the finger went down on counts, not what the button has become since.
                val asMic = touchedMic ?: showsMic
                val meantOther = if (touchedMic != null) touchedEarly else justChanged()
                when {
                    meantOther -> Unit
                    asMic -> onVoice?.let { open -> feedback(it); open() }
                    canUndo -> { feedback(it); undoneAt = SystemClock.uptimeMillis(); onUndo() }
                    // One more of the quick row, on the greyed Undo: the row goes on, also for a screen reader's clicks.
                    undoneAt != NEVER -> undoneAt = SystemClock.uptimeMillis()
                }
            }
        }

        /** The button is the microphone now, not Undo. */
        var showsMic = false
            private set
        private var changedAt = NEVER
        private var undoneAt = NEVER
        /** What the finger that is down went down on; null for a click without a touch (a screen reader's). */
        private var touchedMic: Boolean? = null
        private var touchedEarly = false
        private val settle = Runnable { refresh() }

        private fun justChanged() = changedAt != NEVER && SystemClock.uptimeMillis() - changedAt < CHANGE_GUARD_MS

        /**
         * Undo or the microphone. A tap too many in a quick row of Undo must not start to listen: the microphone comes
         * [MIC_AFTER_UNDO_MS] after the last one, and the greyed Undo stands there until then. Nothing changes under a
         * finger that is down. While voice typing is open the microphone stays, whatever was written: the second tap on
         * it closes the panel, and must not take back what was said.
         */
        fun chooseFace(stays: Boolean = showsMic) {
            removeCallbacks(settle)
            val nothingToUndo = !canUndo && !canRedo
            val wants = onVoice != null && (nothingToUndo || stays && active == Tool.VOICE)
            if (wants == showsMic || touchedMic != null) return
            val wait = if (wants && undoneAt != NEVER) undoneAt + MIC_AFTER_UNDO_MS - SystemClock.uptimeMillis() else 0L
            if (wait > 0) {
                postDelayed(settle, wait)
                return
            }
            showsMic = wants
            changedAt = SystemClock.uptimeMillis()
            setImageResource(if (wants) R.drawable.ic_mic_24 else R.drawable.ic_tb_undo)
        }

        private fun letGo() {
            if (touchedMic == null) return
            touchedMic = null
            refresh()
        }

        private fun openMenu() = popup.show(editingActions(), theme, textScale)

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                touchedMic = showsMic
                touchedEarly = justChanged()
                // One more tap of the quick row, on the greyed Undo: the row goes on.
                if (!showsMic && undoneAt != NEVER) undoneAt = SystemClock.uptimeMillis()
            }
            val taken = hold.dispatch(event)
            // The click of this touch is posted: it runs before this.
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) post { letGo() }
            return taken
        }

        override fun onDetachedFromWindow() {
            touchedMic = null
            hold.dismiss()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (canRedo && !separateRedo) {
                dot.color = accent
                val x = if (layoutDirection == LAYOUT_DIRECTION_RTL) dp(6) else width - dp(6)
                canvas.drawCircle(x.toFloat(), height / 2f - dp(10), dp(3).toFloat(), dot)
            }
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.addAction(AccessibilityAction(
                AccessibilityNodeInfo.ACTION_LONG_CLICK, context.getString(R.string.undo_menu_more),
            ))
        }

        override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean =
            if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK) openMenu()
            else super.performAccessibilityAction(action, arguments)
    }

    fun setSeparateRedo(separate: Boolean) {
        if (separateRedo == separate) return
        separateRedo = separate
        relayout()
    }

    private val redo = button(R.drawable.ic_tb_redo, context.getString(R.string.toolbar_redo_none_desc)) { if (canRedo) onRedo() }

    /**
     * The grabber (#25, placed by #80): a few dots at the bar's left, on every bar. Dragging it up or
     * down resizes the keyboard ([onResize], [onResizeEnd]); a tap does nothing. Its description says
     * where the height slider is, the way to change the height without dragging.
     */
    private val grabber = ImageView(context).apply {
        setImageResource(R.drawable.ic_tb_grabber)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        contentDescription = context.getString(R.string.resize_grabber_desc, context.getString(R.string.resize_height_slider))
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        setOnTouchListener(GrabberTouch())
    }
    /** The suggestion strip, shown while a word is typed; see [setSuggestions]. */
    private var suggestions: View? = null

    /**
     * The last copied text, in the middle; one tap pastes it. Hidden when there is none. Its label, the
     * start of the copy, stays away from accessibility services (#187), as the clipboard cards' previews
     * do: the description gives only the length ([showClip]). On Android 14 and later the chip is marked
     * sensitive, so only accessibility tools (screen readers and the like) see it, label included; before
     * that no service can be told apart, so its label reaches none of them.
     */
    private val clip = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(dp(12), 0, dp(12), 0)
        isFocusable = false
        visibility = INVISIBLE
        setOnClickListener { feedback(it); onPasteClip() }
        setOnLongClickListener { feedback(it); onOpenClipboard(); true }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
        } else {
            accessibilityDelegate = LabelHidden
        }
    }

    private val picture = ClipThumbnail(context).apply {
        visibility = GONE
        setPadding(dp(8), dp(4), dp(8), dp(4))
        setOnClickListener { feedback(it); onPastePicture() }
        setOnLongClickListener { feedback(it); onOpenClipboard(); true }
    }

    // Give the message and action the whole strip, even with pinned tools or suggestions showing.
    private val copyPicture = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        text = context.getString(R.string.clip_picture_unsupported) + "\n" + context.getString(R.string.clip_picture_copy)
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private var copyAction: (() -> Unit)? = null
    private val endCopyAction = Runnable { offerPictureCopy(null) }

    fun offerPictureCopy(action: (() -> Unit)?) {
        removeCallbacks(endCopyAction)
        if (action == null && copyAction == null) return
        copyAction = action
        if (action != null) {
            copyPicture.setOnClickListener {
                feedback(it)
                val copy = copyAction
                offerPictureCopy(null)
                copy?.invoke()
            }
            postDelayed(endCopyAction, 8000L)
        }
        relayout()
    }

    /** The emoji for the word just typed (#42), before Hide; one tap puts it after the word. Gone when there is none. */
    private val emoji = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        isFocusable = false
        visibility = GONE
        setOnClickListener { feedback(it); onEmoji(text.toString()) }
    }

    /** The emoji chip was tapped. */
    var onEmoji: (String) -> Unit = {}

    /**
     * A one-tap tool's notice (#289): "Fixing… ✕", "Fixed · Undo", "No errors found". It takes the
     * clipboard chip's place, or the free space of the tool row; see [showNotice].
     */
    private val notice = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(dp(12), 0, dp(12), 0)
        isFocusable = false
        setOnClickListener { feedback(it); onNotice() }
    }

    /** The notice was tapped: stop, undo, open the model page or dismiss, as the notice says. */
    var onNotice: () -> Unit = {}

    /**
     * The spelling and punctuation check's chip (#126): "2 suggestions" or "Checking…", after the
     * clipboard chip; see [showCheck]. A tap opens its list ([openCheckList]) above it.
     */
    private val check = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(dp(12), 0, dp(12), 0)
        isFocusable = false
        setOnClickListener { feedback(it); onCheck() }
    }
    private val checkList = HoldPopup(check)

    /** The text check's chip was tapped. */
    var onCheck: () -> Unit = {}

    /** Shows the text check's chip with [text], read as [description], or takes it away when [text] is null. */
    fun showCheck(text: String?, description: String?) {
        check.text = text.orEmpty()
        check.contentDescription = description
        if (text == null) dismissCheckList()
        setState(state.withCheck(text != null))
    }

    /** Opens the text check's list above its chip; false when the chip is not shown or there is no room. */
    internal fun openCheckList(rows: List<HoldPopup.Row>): Boolean = checkList.show(rows, theme, textScale)

    fun dismissCheckList() = checkList.dismiss()

    /** Whether the text check's list is open. */
    internal val checkListShowing get() = checkList.showing

    /** The text check's chip, for tests: on the bar only while [showCheck] shows it. */
    internal val checkChip: TextView get() = check

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, dp(4), 0)
        relayout()
    }

    /** The suggestion strip the row shows while a word is typed. */
    fun setSuggestions(view: View) {
        (suggestions?.parent as? LinearLayout)?.removeView(suggestions)
        suggestions = view
        relayout()
    }

    /** A word is typed (suggestions wanted) or not. */
    fun setTyping(typing: Boolean) = setState(state.withTyping(typing))

    /** The "Group the tools" setting. */
    fun setGrouped(grouped: Boolean) = setState(state.withGrouped(grouped))

    /** Closes the tool row: a tool was used, the keyboard hid, or a new field started. */
    fun collapse() = setState(state.collapse())

    /** Shows [text] as the emoji chip for the word just typed, or takes it away when null. */
    fun showEmoji(text: String?) {
        emoji.text = text.orEmpty()
        emoji.contentDescription = text?.let { context.getString(R.string.toolbar_emoji_desc, it) }
        emoji.visibility = if (text == null) GONE else VISIBLE
    }

    /** The tools pinned to the bar, in their order. */
    fun setPinned(tools: List<Tool>) {
        if (tools == pinned) return
        pinned = tools
        pinButtons.clear()
        for (tool in tools) pinButtons[tool] = button(tool.icon, tool.description(context)) { onTool(tool) }
        relayout()
    }

    /** Whether the microphone stands in Undo's place now (#1281). */
    val showsMic: Boolean get() = undo.showsMic

    /**
     * This bar took the place of one whose microphone closes the voice panel that is open still, as when the phone's
     * theme changes during a dictation: the microphone stays, as it would have there.
     */
    fun keepMic() {
        undo.chooseFace(stays = true)
        refresh()
    }

    /** Highlights the pinned [tool] whose panel is open (or none), and the grid and More while the tools panel is open. */
    fun setActive(tool: Tool?, toolsPanelOpen: Boolean) {
        active = tool
        toolsOpen = toolsPanelOpen
        refresh()
    }

    /** Whether Undo and Redo have something to take back or put back; each is greyed out, and says so, while not. */
    fun setUndoRedo(canUndo: Boolean, canRedo: Boolean) {
        if (canUndo == this.canUndo && canRedo == this.canRedo) return
        this.canUndo = canUndo
        this.canRedo = canRedo
        refresh()
    }

    /** Highlights the pinned switch tools that are on ([tools], such as Incognito), whatever panel is open. */
    fun setSwitchedOn(tools: Set<Tool>) {
        if (tools == switchedOn) return
        switchedOn = tools
        refresh()
    }

    /** Hides the AI tools (styles, Translate) in password fields: their text never goes to them ([FieldPrivacy.aiTools]). */
    fun setAiVisible(visible: Boolean) {
        if (visible == aiVisible) return
        aiVisible = visible
        relayout()
    }

    fun applyTheme(theme: KeyboardTheme, longPressMs: Int = KeyboardStyle.DEFAULT_LONG_PRESS_MS, textScale: Float = 1f) {
        dismissMenu()
        dismissCheckList()
        this.theme = theme
        this.longPressMs = longPressMs
        this.textScale = textScale
        setBackgroundColor(theme.deck)
        iconColor = theme.stripText
        accent = theme.accent.top
        accentIcon = theme.accent.legend
        refresh()
    }

    /**
     * Shows the clipboard chip with [label], read as [description] (which never holds the copied text,
     * see [com.github.dm17ryk.smartaikeyboard.ime.ClipChip.describe]), or hides it when [label] is null.
     */
    fun showClip(label: String?, description: String?, image: ClipImage? = null) {
        clip.text = label.orEmpty()
        clip.contentDescription = description.takeIf { label != null }
        clip.visibility = when {
            label != null -> VISIBLE
            image != null -> GONE
            else -> INVISIBLE
        }
        picture.show(image)
        val visible = image != null
        if (visible != (picture.visibility == VISIBLE)) {
            picture.visibility = if (visible) VISIBLE else GONE
            relayout()
        } else {
            updateClipSlot()
        }
    }

    /** Shows a one-tap tool's notice [text], read as [description], or takes it away when [text] is null. */
    fun showNotice(text: String?, description: String?) {
        notice.text = text.orEmpty()
        notice.contentDescription = description
        setState(state.withNotice(text != null))
    }

    private fun tapGrid() {
        if (state.gridOpensPanel) onTools() else setState(state.tapGrid())
    }

    private fun setState(next: ToolbarState) {
        if (next == state) return
        state = next
        relayout()
    }

    /** Puts the items [state] asks for in its order; the views themselves are kept. */
    private fun relayout() {
        removeAllViews()
        if (copyAction != null) {
            addView(copyPicture, flexParams())
            updateClipSlot()
            refresh()
            return
        }
        // Not one of the state's items: always first, whatever the bar shows.
        addView(grabber, LayoutParams(dp(GRABBER_DP), LayoutParams.MATCH_PARENT))
        for (item in state.items(pinned, aiVisible)) {
            when (item) {
                BarItem.Grid -> addButton(grid)
                BarItem.Close -> addButton(close)
                is BarItem.Pin -> pinButtons[item.tool]?.let { addButton(it) }
                BarItem.More -> addButton(more)
                BarItem.Clip -> {
                    if (picture.visibility == VISIBLE) addView(picture, flexParams())
                    addView(clip, flexParams())
                }
                BarItem.Notice -> addView(notice, flexParams())
                BarItem.Check -> addView(check, flexParams())
                BarItem.Emoji -> addButton(emoji)
                BarItem.Suggestions -> suggestions?.let { addView(it, flexParams()) }
                BarItem.Fill -> addView(fill, flexParams())
                BarItem.Hide -> addButton(hide)
            }
        }
        // Outside the state's items: the same place in every state, the bar's far end (#367).
        addButton(undo)
        if (separateRedo) addButton(redo)
        updateClipSlot()
        grid.contentDescription = context.getString(if (state.gridOpensPanel) R.string.toolbar_all_desc else R.string.toolbar_show_desc)
        refresh()
    }

    private fun refresh() {
        copyPicture.setTextColor(iconColor)
        copyPicture.setBackgroundColor((iconColor and 0x00FFFFFF) or 0x1A000000)
        for (chip in listOf(clip, notice, check)) {
            chip.setTextColor(iconColor)
            val face = InsetDrawable(
                GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), accent)
                },
                dp(4), dp(7), dp(4), dp(7),
            )
            PanelControl.setFace(chip, face, PanelControl.OUTLINE_PAD_DP)
        }
        paint(grid, toolsOpen)
        paint(more, toolsOpen)
        paint(close, false)
        paint(hide, false)
        paint(grabber, false)
        undo.chooseFace()
        if (undo.showsMic) {
            // The same size and place as Undo; its name is set once, not over Undo's: a screen reader hears one change.
            undo.isEnabled = true
            paint(undo, active == Tool.VOICE)
            undo.contentDescription = context.getString(R.string.tool_voice)
        } else {
            paintHistory(undo, canUndo, R.string.toolbar_undo_desc, R.string.toolbar_undo_none_desc)
        }
        undo.invalidate()
        paintHistory(redo, canRedo, R.string.toolbar_redo_desc, R.string.toolbar_redo_none_desc)
        for ((tool, b) in pinButtons) {
            paint(b, tool == active || tool in switchedOn)
            b.contentDescription = when {
                tool in Tools.SWITCHES -> tool.switchDescription(context, tool in switchedOn)
                // A one-tap tool is highlighted while it runs (#289): a second tap stops it.
                tool == active && tool.oneTap -> context.getString(R.string.quick_fix_running_button_desc, tool.description(context))
                else -> tool.description(context)
            }
        }
    }

    private fun paint(b: ImageView, on: Boolean) {
        b.imageTintList = ColorStateList.valueOf(if (on) accentIcon else iconColor)
        b.background = if (on) InsetDrawable(
            GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(accent) }, dp(2), dp(5), dp(2), dp(5),
        ) else null
    }

    /**
     * Dim unavailable taps. The single Undo still accepts a hold and the named accessibility action
     * when there is nothing to take back (for example Paste in a new field).
     */
    private fun paintHistory(b: ImageView, able: Boolean, desc: Int, noneDesc: Int) {
        b.isEnabled = able || (b === undo && !separateRedo)
        b.imageTintList = ColorStateList.valueOf(if (able) iconColor else greyed(iconColor))
        b.background = null
        b.contentDescription = context.getString(if (able) desc else noneDesc)
    }

    /** [color] at [DISABLED_ALPHA] of its own alpha. */
    private fun greyed(color: Int): Int = (((color ushr 24) * DISABLED_ALPHA).toInt() shl 24) or (color and 0xFFFFFF)

    private fun button(icon: Int, description: String, action: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        contentDescription = description
        isFocusable = false
        setOnClickListener { feedback(it); action() }
    }

    /**
     * Buttons are [BUTTON_DP] wide when there is room, the pinned tools [PIN_DP] (#463), and the bar's end
     * group (the grid while the tools are grouped, Hide, Undo, Redo) [COMPACT_DP] (#388, #395). On a narrow
     * screen they share what is left after [MIN_FLEX_DP] for the chip or the suggestions, so those and Hide
     * always fit: the wide buttons narrow first ([fitWidths]). The last pinned tools that would get narrower
     * than [MIN_PIN_DP] leave the bar ([pinsThatFit]); the tools panel (More) has every tool.
     */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val inBar = (0 until childCount).map { getChildAt(it) }
        val unbounded = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
        val needsRoom = inBar.any { it.visibility != GONE && it !== fill && (it.layoutParams as LayoutParams).weight > 0f }
        val room = buttonRoom(MeasureSpec.getSize(widthMeasureSpec), needsRoom)
        showPinsThatFit(inBar, room, unbounded)
        val shown = inBar.filter { it.visibility != GONE }
        // The grabber keeps its own narrow width (#25): only the buttons share what is left.
        val buttons = shown.filter { it !== grabber && (it.layoutParams as LayoutParams).weight == 0f }
        if (buttons.isNotEmpty()) {
            val preferred = buttons.map { dp(widthDp(it)) }
            val widths = if (unbounded) preferred else fitWidths(preferred, room)
            // Set in place, without a new layout request: the measure below reads it right away.
            buttons.forEachIndexed { i, b -> b.layoutParams.width = widths[i] }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * Shows the pinned tools of [inBar] that fit [room] px next to the other buttons, in their order, and
     * hides the rest (#463). Hidden ones are measured again each time, so they come back with the room.
     */
    private fun showPinsThatFit(inBar: List<View>, room: Int, unbounded: Boolean) {
        val pins = inBar.filter { v -> pinButtons.values.any { it === v } }
        if (pins.isEmpty()) return
        val others = inBar.filter { v ->
            v.visibility != GONE && v !== grabber && (v.layoutParams as LayoutParams).weight == 0f && pins.none { it === v }
        }
        val fitting = if (unbounded) pins.size else pinsFitting(others, pins.size, room)
        pins.forEachIndexed { i, p ->
            val visibility = if (i < fitting) VISIBLE else GONE
            if (p.visibility != visibility) p.visibility = visibility
        }
    }

    /**
     * The pinned tools the bar leaves out at its width for lack of room (#463): the last ones on the tool
     * row, or on the bar itself when the tools are not grouped. They are only in the tools panel (More).
     * Empty while the bar has no width yet.
     */
    fun pinsLeftOut(): List<Tool> {
        if (width == 0) return emptyList()
        // Where the pins show: the tool row when the tools are grouped, else the bar while no word is typed.
        val items = (if (state.grouped) state.copy(expanded = true, typing = false) else state.copy(typing = false))
            .items(pinned, aiVisible)
        val pins = items.filterIsInstance<BarItem.Pin>().map { it.tool }
        val others = items.mapNotNull { item ->
            when (item) {
                BarItem.Grid -> grid
                BarItem.Close -> close
                BarItem.More -> more
                BarItem.Hide -> hide
                BarItem.Emoji -> emoji.takeIf { it.visibility != GONE }
                else -> null
            }
        } + if (separateRedo) listOf(undo, redo) else listOf(undo)
        val needsRoom = items.any { it == BarItem.Clip || it == BarItem.Notice || it == BarItem.Check || it == BarItem.Suggestions }
        return pins.drop(pinsFitting(others, pins.size, buttonRoom(width, needsRoom)))
    }

    /** The room the buttons share on a bar [barWidth] px wide, less [MIN_FLEX_DP] when a chip or the suggestions need some. */
    private fun buttonRoom(barWidth: Int, needsRoom: Boolean): Int =
        barWidth - paddingLeft - paddingRight - dp(GRABBER_DP) - if (needsRoom) dp(MIN_FLEX_DP) else 0

    /** How many of [count] pins fit [room] px next to [others] ([pinsThatFit]). */
    private fun pinsFitting(others: List<View>, count: Int, room: Int): Int =
        pinsThatFit(others.map { dp(widthDp(it)) }, dp(PIN_DP), count, room, dp(MIN_PIN_DP))

    /**
     * A button's width when there is room: [COMPACT_DP] for the bar's end group (#388, #395), [PIN_DP] for
     * a pinned tool (#463), else [BUTTON_DP]. The grid is in the end group while the tools are grouped; not
     * grouped, it leads the pinned tools at the bar's start and is as wide as they are.
     */
    private fun widthDp(b: View) = when {
        b === hide || b === undo || b === redo || (b === grid && state.grouped) -> COMPACT_DP
        b === grid || pinButtons.values.any { it === b } -> PIN_DP
        else -> BUTTON_DP
    }

    private fun addButton(b: View) = addView(b, LayoutParams(dp(widthDp(b)), LayoutParams.MATCH_PARENT))

    private fun flexParams() = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)

    /**
     * The grabber's drag (#25): a finger that goes down on it and moves past the touch slop up or down
     * resizes the keyboard; one that lifts before that was a tap, which changes nothing. Distances are
     * on the screen ([MotionEvent.getRawY]), as the bar moves with the keyboard's top.
     */
    private inner class GrabberTouch : OnTouchListener {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downY = 0f
        private var dragging = false

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val dy = event.rawY - downY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.rawY
                    dragging = false
                    // The bar's parents must not take the drag for a scroll of their own.
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && abs(dy) > slop) {
                        dragging = true
                        feedback(v)
                    }
                    if (dragging) onResize(dy)
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) onResizeEnd(dy) else v.performClick()
                    dragging = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) onResizeEnd(null)
                    dragging = false
                }
            }
            return true
        }
    }

    internal companion object {
        /** X and More on the tool row. */
        const val BUTTON_DP = 52
        /**
         * A pinned tool (#463): narrower than [BUTTON_DP], so five fit on a phone's tool row next to X,
         * More, Hide, Undo and Redo; its 24dp icon keeps 8dp on each side.
         */
        const val PIN_DP = 40
        /**
         * The narrowest a pinned tool gets before it leaves the bar for the tools panel (#463). Each button is
         * hit over its whole slot: the buttons touch, with no gap between them, and are as tall as the bar.
         */
        const val MIN_PIN_DP = 36
        /**
         * The bar's end group (#388, #395): the grid while the tools are grouped, Hide, Undo and Redo.
         * Narrower than [BUTTON_DP], so their icons sit close together and the suggestions or the chip get
         * the room; each is still hit over the bar's whole height. The one value to change for that width.
         */
        const val COMPACT_DP = 28
        /** How long after the last tap on Undo the microphone may take its place (#1281). */
        const val MIC_AFTER_UNDO_MS = 1500L
        /** A tap this soon after the button changed was meant for what stood there before, and does nothing. */
        const val CHANGE_GUARD_MS = 300L
        private const val NEVER = -1L
        /** The grabber's width: narrow, so the suggestions and the chip lose little of the row. */
        private const val GRABBER_DP = 24
        /** The narrowest the clipboard chip or the suggestions get: room for a few letters. */
        private const val MIN_FLEX_DP = 64
        /** A greyed-out Undo or Redo: the share of the icon color's alpha kept (Material's disabled 38%). */
        private const val DISABLED_ALPHA = 0.38f
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()
}

/**
 * The toolbar buttons' widths in [room] px, in the order of [preferred] (their widths when there is
 * room, #388). All [preferred] when they fit; else the widest narrow first, down to the next width,
 * then all alike, so the compact end keeps its width as long as a wider button can give room. Never
 * below 1px; the sum stays within [room] while [room] has at least 1px per button.
 */
internal fun fitWidths(preferred: List<Int>, room: Int): List<Int> {
    if (preferred.sum() <= room) return preferred
    val sorted = preferred.sorted()
    var left = room
    var cap = 0
    for ((i, w) in sorted.withIndex()) {
        val sharing = sorted.size - i
        if (w * sharing > left) {
            cap = left / sharing
            break
        }
        left -= w
    }
    return preferred.map { minOf(it, cap).coerceAtLeast(1) }
}

/**
 * How many of [count] pinned tools, each [pin] px wide when there is room, the bar shows in [room] px next
 * to buttons [others] px wide (#463): the most that [fitWidths] leaves at least [minPin] px each. The
 * others give up their room first, down to the pins' width; the pins left out are in the tools panel.
 */
internal fun pinsThatFit(others: List<Int>, pin: Int, count: Int, room: Int, minPin: Int): Int =
    (count downTo 1).firstOrNull { k ->
        fitWidths(others + List(k) { pin }, room).takeLast(k).all { it >= minPin }
    } ?: 0

/**
 * Before Android 14 (#187): the clipboard chip's node and events carry its description but never its
 * label, the start of a copy that every accessibility service could read. It is still announced and
 * still taps; reading it by character or word, which would walk the label, is taken away.
 */
private object LabelHidden : View.AccessibilityDelegate() {
    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.text = null
        info.movementGranularities = 0
        info.removeAction(AccessibilityAction.ACTION_NEXT_AT_MOVEMENT_GRANULARITY)
        info.removeAction(AccessibilityAction.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY)
        info.removeAction(AccessibilityAction.ACTION_SET_SELECTION)
        // The places of the label's characters on screen.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) info.availableExtraData = emptyList()
    }

    /** A TextView adds its text to the events it sends (a tap, a hover); here only the description goes. */
    override fun onPopulateAccessibilityEvent(host: View, event: AccessibilityEvent) = Unit

    override fun onInitializeAccessibilityEvent(host: View, event: AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(host, event)
        event.beforeText = null
    }
}
