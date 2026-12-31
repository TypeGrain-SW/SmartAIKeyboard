package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.SuggestionSize
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes

/**
 * Three suggestion slots above the keys. The highlighted slot is what the space key will commit.
 * With no word being typed it can show a short status line instead (for example while loading).
 */
class SuggestionStripView(context: Context) : LinearLayout(context) {

    /**
     * [phrase]: [text] finishes a common phrase (#140) rather than being a spelling of the typed word.
     * [emoji]: [text] is an emoji found for the code being typed (":rose", #42).
     * [replaces]: [text] takes the place of this emoticon or emoji right before the cursor (#288).
     * [atCursor]: [text] is a candidate for the word the cursor was put in, not for a typed word (#385).
     * [fixes]: [text] takes the place of this word, the one before the last word typed (#495).
     * [letters]: [text] is the typed word meant in this language, typed on the wrong letters (#908).
     * [description]: what a screen reader says for the slot, when not its label.
     */
    data class Item(
        val text: String,
        val label: String = text,
        val highlighted: Boolean = false,
        val phrase: Boolean = false,
        val emoji: Boolean = false,
        val replaces: String? = null,
        val atCursor: Boolean = false,
        val fixes: String? = null,
        val letters: String? = null,
        val description: String? = null,
    )

    var onPick: (Item) -> Unit = {}
    /** The emoji at the right end was tapped (#42). */
    var onEmoji: (String) -> Unit = {}

    private val slots: List<TextView>
    private val dividers = ArrayList<View>()
    private lateinit var emojiDivider: View
    /** An emoji for the word being typed, at the right end; gone when there is none. */
    private lateinit var emojiSlot: TextView

    // Declared before init, which calls show().
    private var text = TEXT
    private var status = STATUS
    private var accent = ACCENT
    private var accentText = 0xFF000000.toInt()
    private var lastItems: List<Item> = emptyList()
    private var rankedItems: List<Item> = emptyList()
    private var theme = Themes.GRAPHITE
    private var longPressMs = KeyboardStyle.DEFAULT_LONG_PRESS_MS
    private var textScale = 1f
    private var size = SuggestionSize.DEFAULT
    private val popup = HoldPopup(this)
    internal val listShowing get() = popup.showing
    private val hold = HoldGesture(this, popup, { longPressMs }, ::openList, { super.dispatchTouchEvent(it) }) { x ->
        rankedItems.isNotEmpty() && (emojiSlot.visibility != VISIBLE || x < emojiSlot.left || x >= emojiSlot.right)
    }

    private fun openList() = popup.show(rankedItems.map { item ->
        HoldPopup.Row(item.label, item.highlighted) { onPick(item) }
    }, theme, textScale)

    // Expose the named action on each spoken word, without enabling a second long-press timer.
    private val listAction = object : AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            if (rankedItems.isNotEmpty() && (host === this@SuggestionStripView || host.isClickable)) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(
                    AccessibilityNodeInfo.ACTION_LONG_CLICK, context.getString(R.string.show_full_suggestions),
                ))
            }
        }

        override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean =
            if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK) openList()
            else super.performAccessibilityAction(host, action, args)
    }

    init {
        orientation = HORIZONTAL
        accessibilityDelegate = listAction
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(BACKGROUND)
        slots = (0 until SLOTS).map { i ->
            if (i > 0) {
                val divider = View(context).apply { setBackgroundColor(DIVIDER) }
                dividers += divider
                addView(divider, LayoutParams(dp(1), dp(20)))
            }
            Slot(context).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                accessibilityDelegate = listAction
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(dp(SLOT_PADDING_DP), 0, dp(SLOT_PADDING_DP), 0)
                isFocusable = false
            }.also { addView(it, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)) }
        }
        emojiDivider = View(context).apply { setBackgroundColor(DIVIDER); visibility = GONE }
        addView(emojiDivider, LayoutParams(dp(1), dp(20)))
        emojiSlot = TextView(context).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setTextSize(TypedValue.COMPLEX_UNIT_SP, EMOJI_SP)
            isFocusable = false
            visibility = GONE
            setOnClickListener { onEmoji(text.toString()) }
        }
        addView(emojiSlot, LayoutParams(dp(EMOJI_SLOT_DP), LayoutParams.MATCH_PARENT))
        show(emptyList())
    }

    /** Shows [emoji] at the right end of the strip, or takes it away when null. */
    fun showEmoji(emoji: String?) {
        emojiSlot.text = emoji.orEmpty()
        emojiSlot.contentDescription = emoji?.let { context.getString(R.string.toolbar_emoji_desc, it) }
        emojiSlot.visibility = if (emoji == null) GONE else VISIBLE
        emojiDivider.visibility = emojiSlot.visibility
        fitWords(width, height)
    }

    /** Colors from the keyboard theme: the strip sits on the keyboard deck, the space-bar pick is an accent pill. */
    fun applyTheme(
        theme: KeyboardTheme,
        /** A skin's frame round the strip (#478); null for none. */
        frame: com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckFrame? = null,
        longPressMs: Int = KeyboardStyle.DEFAULT_LONG_PRESS_MS,
        textScale: Float = 1f,
        /** How large the words are (#27). */
        size: SuggestionSize = SuggestionSize.DEFAULT,
    ) {
        dismissList()
        this.theme = theme
        this.longPressMs = longPressMs
        this.textScale = textScale
        if (size != this.size) {
            this.size = size
            // The usual size as the strip was built with it; any other is fitted to its word ([fitWords]).
            slots.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, SuggestionSize.DEFAULT.textSp); it.maxLines = 1; pad(it, 0) }
            emojiSlot.setTextSize(TypedValue.COMPLEX_UNIT_SP, EMOJI_SP)
        }
        if (frame == null) setBackgroundColor(theme.deck)
        else background = com.github.dm17ryk.smartaikeyboard.ui.theme.skins.StripFrameDrawable(theme.deck, frame, resources.displayMetrics.density)
        text = theme.stripText
        status = theme.hint
        accent = theme.accent.top
        accentText = theme.accent.legend
        // A skin may draw them in a color of its own (#494).
        val divider = if (theme.stripDivider != 0) theme.stripDivider else theme.letter.side
        dividers.forEach { it.setBackgroundColor(divider) }
        emojiDivider.setBackgroundColor(divider)
        show(lastItems, rankedItems)
    }

    /** [items] are the physical slots. [ranked] starts with the first choice and can contain more words. */
    fun show(items: List<Item>, ranked: List<Item> = items) {
        val words = ranked.filter { it.text.isNotEmpty() && !it.emoji && it.replaces == null && it.fixes == null }
            .distinctBy { it.text }.take(MAX_ROWS)
        if (words != rankedItems) dismissList()
        lastItems = items
        rankedItems = words
        slots.forEachIndexed { i, tv ->
            val item = items.getOrNull(i)
            tv.text = item?.label ?: ""
            tv.contentDescription = item?.description
            val highlighted = item?.highlighted == true && item.label.isNotEmpty()
            tv.setTextColor(if (highlighted) accentText else text)
            tv.background = if (highlighted) android.graphics.drawable.InsetDrawable(
                android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(accent) },
                dp(PILL_INSET_DP),
            ) else null
            tv.typeface = if (highlighted) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            if (item != null) tv.setOnClickListener { onPick(item) } else tv.setOnClickListener(null)
            tv.isClickable = item != null
        }
        dividers.forEach { it.visibility = if (items.size > 1) VISIBLE else INVISIBLE }
        fitWords(width, height)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // The words' sizes are set before the slots are measured: they follow the room the bar gives them now.
        fitWords(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * Larger words (#27) in a strip [w] x [h] px: each at the chosen size, or as large as its slot holds it, so
     * that a long word is seen whole. One that would be smaller than [MIN_SP] in one line takes two. At the
     * default size the slots stay as they always were. The highlighted word also keeps [PILL_SIDE] of its size
     * free at each side of its pill.
     */
    private fun fitWords(w: Int, h: Int) {
        if (size == SuggestionSize.DEFAULT || w <= 0 || h <= 0) return
        val emoji = if (emojiSlot.visibility == VISIBLE) dp(EMOJI_SLOT_DP) + dp(1) else 0
        val slot = (w - paddingLeft - paddingRight - emoji - dividers.size * dp(1)) / SLOTS - 1
        val high = h - 2 * dp(PILL_INSET_DP)
        slots.forEach { tv ->
            val room = (slot - 2 * dp(SLOT_PADDING_DP)).toFloat()
            // Free at each side, for every pixel of the text size.
            val side = if (tv.background != null) PILL_SIDE else 0f
            if (room <= 0f || high <= 0) return@forEach
            val full = minOf(sp(size.textSp), high / LINE_HEIGHT)
            val paint = android.text.TextPaint(tv.paint).apply { textSize = full }
            val wide = paint.measureText(tv.text, 0, tv.text.length)
            val needs = wide + 2 * side * full
            val one = if (needs <= room) full else full * room / needs * FIT_SLACK
            val twoHigh = high / LINE_HEIGHT / 2
            // Two lines lose up to a letter at the end of the first; they are as large as the bar holds them.
            val min = minOf(sp(MIN_SP), twoHigh)
            var px = if (one >= min) one else minOf(twoHigh, full * room / (wide / TWO_LINES_ROOM + 2 * side * full)).coerceAtLeast(one)
            val lines = if (one >= min || px == one) 1 else 2
            // As laid out: a phrase breaks at its spaces and leaves its lines half empty, and a text's width does
            // not follow its size to the pixel. Smaller until it does fit.
            fun free() = kotlin.math.ceil(side * px).toInt()
            if (needs > room * FIT_SLACK) while (px > 1f && linesOf(tv, paint.apply { textSize = px }, room.toInt() - 2 * free()) > lines) px *= SHRINK_STEP
            pad(tv, free())
            if (tv.maxLines != lines) tv.maxLines = lines
            if (tv.textSize != px) tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        }
        if (emojiSlot.visibility == VISIBLE && high > 0) {
            // Its place keeps its width, also with a large system font.
            val full = minOf(sp(EMOJI_SP * size.textSp / SuggestionSize.DEFAULT.textSp), high / LINE_HEIGHT)
            val wide = android.text.TextPaint(emojiSlot.paint).apply { textSize = full }.measureText(emojiSlot.text.toString())
            val room = dp(EMOJI_SLOT_DP).toFloat()
            val px = if (wide <= room) full else full * room / wide * FIT_SLACK
            if (emojiSlot.textSize != px) emojiSlot.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        }
    }

    /** [free] px at each side of [tv]'s text, besides the slot's own padding. */
    private fun pad(tv: TextView, free: Int) {
        val side = dp(SLOT_PADDING_DP) + free
        if (tv.paddingLeft != side) tv.setPadding(side, 0, side, 0)
    }

    /** How many lines [tv]'s text takes in [room] px, broken as the slot itself breaks it. */
    private fun linesOf(tv: TextView, paint: android.text.TextPaint, room: Int): Int =
        android.text.StaticLayout.Builder.obtain(tv.text, 0, tv.text.length, paint, maxOf(1, room))
            .setBreakStrategy(tv.breakStrategy).setHyphenationFrequency(tv.hyphenationFrequency).build().lineCount

    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    /** A single informational line in the middle of the strip (not clickable). */
    fun showStatus(text: String) {
        showEmoji(null)
        show(emptyList())
        slots[1].text = text
        slots[1].setTextColor(status)
        slots[1].background = null
        slots[1].typeface = Typeface.DEFAULT
        dividers.forEach { it.visibility = INVISIBLE }
        fitWords(width, height)
    }

    /** Observe the whole words area, including gaps and vacant slots, but leave the emoji alone. */
    override fun dispatchTouchEvent(event: MotionEvent) = hold.dispatch(event)

    internal fun dismissList() = hold.dismiss()

    override fun onDetachedFromWindow() {
        dismissList()
        super.onDetachedFromWindow()
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    /**
     * A slot's size is given by the strip, never by its word. So a new word, its color, weight or pill lays the slot out
     * anew by itself: asked up the tree, every letter would measure the whole bar and the keyboard's window again (#1143).
     * While the strip itself is waiting for a layout, the slot waits with it.
     */
    @SuppressLint("AppCompatCustomView")
    private class Slot(context: Context) : TextView(context) {
        override fun requestLayout() {
            if (!isLaidOut || width <= 0 || height <= 0 || parent?.isLayoutRequested != false) return super.requestLayout()
            forceLayout()
            measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            layout(left, top, right, bottom)
            invalidate()
        }
    }

    internal companion object {
        const val SLOTS = 3
        const val MAX_ROWS = 6
        const val EMOJI_SLOT_DP = 48
        const val EMOJI_SP = 20f
        /** The room above and below the highlighted word's pill. */
        const val PILL_INSET_DP = 4
        const val SLOT_PADDING_DP = 4
        /** The room at each side of the highlighted word in its pill, in parts of the text size: as much as above and below it at the default size (#27). */
        const val PILL_SIDE = 0.4f
        /** The smallest a long word gets in one line, before it takes two (#27). */
        const val MIN_SP = 11f
        /** A line of text is about this many times as high as its size. */
        const val LINE_HEIGHT = 1.3f
        /** Just under the slot's width, so that rounding never cuts the last letter. */
        const val FIT_SLACK = 0.98f
        const val TWO_LINES_ROOM = 1.7f
        const val SHRINK_STEP = 0.97f
        const val BACKGROUND = 0xFF161616.toInt()
        const val DIVIDER = 0xFF3A3A3A.toInt()
        const val TEXT = 0xFFE0E0E0.toInt()
        const val ACCENT = 0xFF4FC3F7.toInt()
        const val STATUS = 0xFF9E9E9E.toInt()
    }
}

/**
 * The strip's label for a re-check offer (#495): the arrow goes from [earlier] to [fix]. The slot's text
 * runs right to left when it starts with a right-to-left letter (the text view's default: first strong
 * character), then [earlier] is on the right, and an arrow glyph is not mirrored: it must point left.
 */
fun recheckOfferLabel(earlier: String, fix: String): String {
    val rtl = earlier.firstNotNullOfOrNull {
        when (Character.getDirectionality(it)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> false
            else -> null
        }
    } ?: false
    return "$earlier ${if (rtl) '←' else '→'} $fix"
}
