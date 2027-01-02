package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.ClipChip
import com.github.dm17ryk.smartaikeyboard.ime.ClipItem
import com.github.dm17ryk.smartaikeyboard.ime.ClipImage
import com.github.dm17ryk.smartaikeyboard.ime.ClipStore
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.LegendGlow

/**
 * The clipboard panel (#22), shown in place of the keys by the Clipboard tool: the copied texts as
 * cards, pinned ones first, then the newest. A tap on a card pastes it; each card has Pin and Delete.
 * Clear removes every card that is not pinned; ABC goes back to the keys.
 */
class ClipboardPanelView(context: Context) : LinearLayout(context) {

    var onPaste: (ClipItem) -> Unit = {}
    var onPin: (ClipItem) -> Unit = {}
    var onDelete: (ClipItem) -> Unit = {}
    var onClear: () -> Unit = {}
    var onAbc: () -> Unit = {}
    /** The button under the text that says why there are no cards ([setItems]). */
    var onLink: () -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private var textColor = 0xFFE0E0E0.toInt()
    private var textColorOnDeck = textColor
    private var hintColor = 0xFF9E9E9E.toInt()
    private var iconColor = 0xFF9E9E9E.toInt()
    private var pinColor = 0xFF4FC3F7.toInt()
    private var edgeColor = pinColor
    private var cardColor = 0x22FFFFFF
    /** Round the text on the deck (not on the cards), where the deck needs it ([DeckPanelColors.glow]). */
    private var glow: LegendGlow? = null

    private var items = emptyList<ClipItem>()
    private var emptyText = ""
    private var emptyLink: String? = null

    private val list = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(6), dp(4), dp(6), dp(4))
    }
    private val scroll = ScrollView(context).apply {
        overScrollMode = OVER_SCROLL_NEVER
        addView(list, ViewGroup.LayoutParams(MATCH, WRAP))
    }
    private val note = BarNote(context)
    private val abc = AbcButton(context) { feedback(it); onAbc() }
    private val clear = barButton(context.getString(R.string.clip_clear), context.getString(R.string.clip_clear_desc)) { onClear() }

    init {
        orientation = VERTICAL
        addView(scroll, LayoutParams(MATCH, 0, 1f))
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(abc, LayoutParams(WRAP, MATCH))
            addView(note, LayoutParams(0, MATCH, 1f))
            addView(clear, LayoutParams(WRAP, MATCH))
        }
        addView(bar, LayoutParams(MATCH, dp(BAR_DP)))
    }

    /** Shows [items] as cards in the order given; [emptyText] says why there are none, and [link] names what helps ([onLink]). */
    fun setItems(items: List<ClipItem>, emptyText: String, link: String? = null) {
        emptyLink = link
        this.items = items
        this.emptyText = emptyText
        clear.visibility = if (items.any { !it.pinned }) View.VISIBLE else View.GONE // the note takes the room
        rebuild()
    }

    /** A short line next to ABC: how the cards work, or what just happened. */
    fun showNote(text: String) {
        note.text = text
    }

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle) {
        val colors = DeckPanelColors(theme, keys, resources.displayMetrics.density)
        // On the skin's deck, drawn by the keys' area behind the panel, as on the letters page (#593).
        if (colors.onDeck) background = null else setBackgroundColor(theme.deck)
        textColor = colors.cardText
        hintColor = colors.hint
        iconColor = colors.cardIcon
        pinColor = colors.pinned
        edgeColor = colors.pinnedEdge
        cardColor = colors.card
        abc.applyTheme(theme, keys)
        glow = colors.glow
        clear.setTextColor(colors.text)
        textColorOnDeck = colors.text
        clear.panelGlow(glow)
        note.setTextColor(hintColor)
        note.panelGlow(glow)
        rebuild()
    }

    private fun rebuild() {
        list.removeAllViews()
        if (items.isEmpty()) {
            list.addView(PanelText(context).apply {
                text = emptyText
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(hintColor)
                panelGlow(glow)
                setPadding(dp(16), dp(24), dp(16), if (emptyLink == null) dp(24) else 0)
            }, LayoutParams(MATCH, WRAP))
            emptyLink?.let { list.addView(linkButton(it), LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL }) }
            return
        }
        for (item in items) list.addView(card(item), LayoutParams(MATCH, WRAP))
    }

    private fun card(item: ClipItem) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        isFocusable = false
        background = InsetDrawable(
            GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(cardColor)
                // The accent, unless it does not show on the card: then the pin's own readable color (#593).
                if (item.pinned) setStroke(dp(2), edgeColor)
            },
            dp(3),
        )
        // The whole card pastes, padding included; Pin and Delete keep their own taps. The spoken
        // description never carries the copied text. The preview is left out of the default accessibility
        // tree; on Android 14 and later it is also marked sensitive, so only accessibility tools (screen
        // readers and the like) can see it even when a service asks for views that are not important.
        val image = item.image
        contentDescription = image?.description(context) ?: ClipCard.describe(item, resources)
        setOnClickListener { feedback(it); onPaste(item) }
        if (image != null) {
            addView(ClipThumbnail(context).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                show(image)
            }, LayoutParams(dp(72), dp(52)).apply {
                marginStart = dp(14)
                topMargin = dp(10)
                bottomMargin = dp(10)
            })
        }
        addView(TextView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
            }
            text = if (image == null) ClipCard.preview(item.text) else "${image.width} × ${image.height}"
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(textColor)
            setPadding(dp(14), dp(12), dp(4), dp(12))
        }, LayoutParams(0, WRAP, 1f))
        addView(icon(R.drawable.ic_clip_pin, context.getString(if (item.pinned) R.string.clip_unpin else R.string.clip_pin), if (item.pinned) pinColor else iconColor) {
            onPin(item)
        }, LayoutParams(dp(ICON_DP), dp(ICON_DP)))
        addView(icon(R.drawable.ic_clip_delete, context.getString(R.string.key_name_delete), iconColor) { onDelete(item) }, LayoutParams(dp(ICON_DP), dp(ICON_DP)))
    }

    private fun icon(res: Int, label: String, tint: Int, action: () -> Unit) = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(10), dp(10), dp(10), dp(10))
        contentDescription = label
        isFocusable = false
        setOnClickListener { feedback(it); action() }
    }

    private fun linkButton(label: String) = PanelText(context).apply {
        text = label
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        minHeight = dp(PanelControl.TOUCH_DP)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(textColorOnDeck)
        panelGlow(glow)
        setPadding(dp(16), 0, dp(16), 0)
        setOnClickListener { feedback(it); onLink() }
        PanelControl.describeAs(this, "android.widget.Button")
    }

    private fun barButton(label: String, description: String, action: () -> Unit) = PanelText(context).apply {
        text = label
        contentDescription = description
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(dp(14), 0, dp(14), 0)
        isFocusable = false
        setOnClickListener { feedback(it); action() }
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    companion object {
        private const val ICON_DP = 44
        private const val BAR_DP = 44
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}

private fun ClipImage.description(context: Context) = context.getString(R.string.clip_picture_desc, width, height)

/** A delayed disk preview must never replace a newer copy on the strip. */
// The keyboard window has no AppCompat theme, so the AppCompat image view would only add a theme check and tinting.
@SuppressLint("AppCompatCustomView")
internal class ClipThumbnail(context: Context) : ImageView(context) {
    private var current: ClipImage? = null
    /** The picture whose preview was asked for and has not come back yet: it is not asked for twice. */
    private var pending: ClipImage? = null

    init {
        scaleType = ScaleType.FIT_CENTER
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
        }
    }

    fun show(image: ClipImage?) {
        // The same picture with no preview yet (a failed decode) is asked for again, once its last ask is back.
        if (current == image && (image == null || drawable != null || pending == image)) return
        current = image
        setImageDrawable(null)
        contentDescription = image?.description(context)
        if (image == null) return
        pending = image
        ClipStore.preview(context, image) { bitmap ->
            if (pending == image) pending = null
            if (current == image && bitmap != null) {
                setImageDrawable(RoundedBitmapDrawableFactory.create(resources, bitmap).apply {
                    cornerRadius = minOf(intrinsicWidth, intrinsicHeight) * 0.16f
                })
            }
        }
    }
}

/** What a clipboard card shows and says. */
object ClipCard {
    /** A card shows at most this much of a copy: two lines never need more, and a huge copy stays cheap. */
    const val PREVIEW_CHARS = 300

    private val WHITESPACE = Regex("\\s+")

    /** The copy on one line, cut short without splitting an emoji: what a card shows. */
    fun preview(text: String): String = ClipChip.cut(text, PREVIEW_CHARS).trim().replace(WHITESPACE, " ")

    /**
     * What a screen reader says for a card: its length and whether it is pinned, never the copied text,
     * which may be private and would reach every accessibility service.
     */
    fun describe(item: ClipItem, words: Resources): String {
        val chars = item.text.codePointCount(0, item.text.length)
        return words.getQuantityString(if (item.pinned) R.plurals.clip_card_pinned_desc else R.plurals.clip_card_desc, chars, chars)
    }
}
