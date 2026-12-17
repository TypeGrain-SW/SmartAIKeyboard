package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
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
     */
    data class Item(
        val text: String,
        val label: String = text,
        val highlighted: Boolean = false,
        val phrase: Boolean = false,
        val emoji: Boolean = false,
        val replaces: String? = null,
        val atCursor: Boolean = false,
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
    private val popup = SuggestionPopup(this)
    internal val listShowing get() = popup.showing
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private var held = false
    private val hold = Runnable {
        if (tracking && popup.show(rankedItems, theme, textScale)) {
            held = true
            // End the ordinary slot tap. Its UP now belongs exclusively to the list.
            val now = SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, downX, downY, 0)
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
    }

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
            if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK) popup.show(rankedItems, theme, textScale)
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
            TextView(context).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                accessibilityDelegate = listAction
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(dp(4), 0, dp(4), 0)
                isFocusable = false
            }.also { addView(it, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)) }
        }
        emojiDivider = View(context).apply { setBackgroundColor(DIVIDER); visibility = GONE }
        addView(emojiDivider, LayoutParams(dp(1), dp(20)))
        emojiSlot = TextView(context).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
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
        emojiSlot.contentDescription = emoji?.let { "Emoji $it" }
        emojiSlot.visibility = if (emoji == null) GONE else VISIBLE
        emojiDivider.visibility = emojiSlot.visibility
    }

    /** Colors from the keyboard theme: the strip sits on the keyboard deck, the space-bar pick is an accent pill. */
    fun applyTheme(
        theme: KeyboardTheme,
        /** A skin's frame round the strip (#478); null for none. */
        frame: com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckFrame? = null,
        longPressMs: Int = KeyboardStyle.DEFAULT_LONG_PRESS_MS,
        textScale: Float = 1f,
    ) {
        dismissList()
        this.theme = theme
        this.longPressMs = longPressMs
        this.textScale = textScale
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
        val words = ranked.filter { it.text.isNotEmpty() && !it.emoji && it.replaces == null }
            .distinctBy { it.text }.take(MAX_ROWS)
        if (words != rankedItems) dismissList()
        lastItems = items
        rankedItems = words
        slots.forEachIndexed { i, tv ->
            val item = items.getOrNull(i)
            tv.text = item?.label ?: ""
            val highlighted = item?.highlighted == true && item.label.isNotEmpty()
            tv.setTextColor(if (highlighted) accentText else text)
            tv.background = if (highlighted) android.graphics.drawable.InsetDrawable(
                android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(accent) },
                dp(4),
            ) else null
            tv.typeface = if (highlighted) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            if (item != null) tv.setOnClickListener { onPick(item) } else tv.setOnClickListener(null)
            tv.isClickable = item != null
        }
        dividers.forEach { it.visibility = if (items.size > 1) VISIBLE else INVISIBLE }
    }

    /** A single informational line in the middle of the strip (not clickable). */
    fun showStatus(text: String) {
        showEmoji(null)
        show(emptyList())
        slots[1].text = text
        slots[1].setTextColor(status)
        slots[1].background = null
        slots[1].typeface = Typeface.DEFAULT
        dividers.forEach { it.visibility = INVISIBLE }
    }

    /** Observe the whole words area, including gaps and vacant slots, but leave the emoji alone. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            removeCallbacks(hold)
            held = false
            downX = event.x
            downY = event.y
            tracking = rankedItems.isNotEmpty() &&
                (emojiSlot.visibility != VISIBLE || downX < emojiSlot.left || downX >= emojiSlot.right)
            if (tracking) postDelayed(hold, longPressMs.toLong())
        }
        if (held) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> popup.slide(event.rawX, event.rawY, release = false)
                MotionEvent.ACTION_UP -> {
                    held = false
                    tracking = false
                    popup.slide(event.rawX, event.rawY, release = true)
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    held = false
                    dismissList()
                }
            }
            return true
        }
        val wasTracking = tracking
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(event.x - downX) > slop || kotlin.math.abs(event.y - downY) > slop) {
                removeCallbacks(hold)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(hold)
                tracking = false
            }
        }
        return super.dispatchTouchEvent(event) || wasTracking
    }

    internal fun dismissList() {
        removeCallbacks(hold)
        tracking = false
        popup.dismiss()
    }

    override fun onDetachedFromWindow() {
        dismissList()
        super.onDetachedFromWindow()
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    private companion object {
        const val SLOTS = 3
        const val MAX_ROWS = 6
        const val EMOJI_SLOT_DP = 48
        const val BACKGROUND = 0xFF161616.toInt()
        const val DIVIDER = 0xFF3A3A3A.toInt()
        const val TEXT = 0xFFE0E0E0.toInt()
        const val ACCENT = 0xFF4FC3F7.toInt()
        const val STATUS = 0xFF9E9E9E.toInt()
    }
}
