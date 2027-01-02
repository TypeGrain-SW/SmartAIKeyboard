package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.github.dm17ryk.smartaikeyboard.R
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Клавиша пробела с левой/правой стрелкой и центральной меткой языка.
 * - Фон: как у спец‑клавиш (Shift/Enter/Backspace). Сначала пробуем найти существующий drawable;
 *   если нет — даём аккуратный fallback (тёмный прямоугольник + ripple).
 * - Смещение метки: через translationX (никаких .z / getZ()).
 */
class SpaceBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    private val dm = resources.displayMetrics
    private fun dp(v: Float) = (v * dm.density).roundToInt()

    private val left = TextView(context).apply {
        text = "\u2039"
        setTextColor(0xFF84C1FF.toInt())
        textSize = 22f
        typeface = CHEVRON_FONT
        setPadding(dp(10f), 0, 0, dp(2f))
        gravity = Gravity.CENTER
        setSingleLine(true)
    }
    private val center = TextView(context).apply {
        text = "" // метка языка придёт снаружи
        setTextColor(Color.WHITE)
        textSize = 18f
        gravity = Gravity.CENTER
        setSingleLine(true)
        // Never seen: the name is fitted to the bar ([fitName]).
        ellipsize = android.text.TextUtils.TruncateAt.END
        isAllCaps = false
    }
    private val right = TextView(context).apply {
        text = "\u203A"
        setTextColor(0xFF84C1FF.toInt())
        textSize = 22f
        typeface = CHEVRON_FONT
        setPadding(0, 0, dp(10f), dp(2f))
        gravity = Gravity.CENTER
        setSingleLine(true)
    }

    // «охранные поля» под стрелки, чтобы центр не заезжал на них
    private val guardPx = dp(18f)
    private var maxOffset = 0f

    /** The language's name, and its two-letter code for a bar too narrow for the name (#1267); null: none known. */
    private var name = ""
    private var code: String? = null

    /** The name's full size, and the least one it is drawn at, px. */
    private var fullPx = center.textSize
    private var leastPx = fullPx * LEAST_NAME_SHARE
    private val probe = TextPaint()
    private val faceBox = RectF()

    init {
        isClickable = true
        isFocusable = false
        clipToPadding = false
        clipChildren = false

        // === ФОН ПРОБЕЛА: как у спец‑клавиш ===
        background = resolveSpecialKeyBackground(context)

        // Размещение: стрелки по краям, центр — между ними c маргинами
        addView(left, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, Gravity.START or Gravity.CENTER_VERTICAL))
        addView(right, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL))
        addView(center, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER).apply {
            leftMargin = guardPx
            rightMargin = guardPx
        })

        post { recomputeMaxOffset() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recomputeMaxOffset()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            fitName(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /**
     * Fits the name to a bar [w] x [h] px (#1267). Where it does not fit between the arrows, as on a screen 320dp wide,
     * the arrows first move out to the face's edge; then the name gets a little smaller, down to [leastPx]; where even
     * that is too wide, the bar shows the language's code.
     */
    private fun fitName(w: Int, h: Int) {
        if (w <= 0) return
        var shown = name
        var px = fullPx
        var side = guardPx
        var pad = dp(ARROW_PAD_DP)
        if (widthAt(name, fullPx) > w - 2 * guardPx) {
            pad = minOf(pad, faceInset(w, h) + dp(ARROW_EDGE_DP))
            probe.set(left.paint)
            side = minOf(guardPx, pad + ceil(probe.measureText(left.text.toString())).toInt() + dp(1f))
            val room = (w - 2 * side).coerceAtLeast(1)
            px = sizeIn(name, room)
            val short = code
            if (px < leastPx && short != null) { shown = short; px = sizeIn(short, room) }
        }
        if (left.paddingLeft != pad) left.setPadding(pad, 0, 0, dp(2f))
        if (right.paddingRight != pad) right.setPadding(0, 0, pad, dp(2f))
        val lp = center.layoutParams as LayoutParams
        if (lp.leftMargin != side) center.layoutParams = lp.apply { leftMargin = side; rightMargin = side }
        if (center.textSize != px) center.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        if (!center.text.contentEquals(shown)) center.text = shown
    }

    /** The width of [text] at [px], rounded up as its view rounds it. */
    private fun widthAt(text: String, px: Float): Int {
        probe.set(center.paint)
        probe.textSize = px
        return ceil(probe.measureText(text)).toInt()
    }

    /** The largest size, at most the full one, [text] fits [room] px at. */
    private fun sizeIn(text: String, room: Int): Float {
        var px = fullPx
        while (px > 1f && widthAt(text, px) > room) px -= 0.25f
        return px
    }

    /** How far the face of the keycap is from the bar's side. */
    private fun faceInset(w: Int, h: Int): Int {
        val cap = background as? com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable ?: return 0
        cap.restingFaceIn(w, h, faceBox)
        return ceil(faceBox.left).toInt().coerceAtLeast(0)
    }

    private fun recomputeMaxOffset() {
        val usable = (width - paddingLeft - paddingRight - guardPx * 2).coerceAtLeast(0)
        maxOffset = usable * 0.45f
    }

    /**
     * Draws the space bar as a keycap: [legend] for the language name, [arrows] for the swipe arrows.
     * [textPx] and [arrowPx] are their sizes in px, scaled for the font size as the keys' labels and
     * hints are (#266); [normalPx] is the name's size with the normal font size, which a narrow bar takes it from
     * (#1267).
     */
    fun applyKeycap(
        keycap: com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable, legend: Int, arrows: Int, textPx: Float, arrowPx: Float,
        normalPx: Float = textPx,
    ) {
        background = keycap
        center.setTextColor(legend)
        center.setTextSize(TypedValue.COMPLEX_UNIT_PX, textPx)
        left.setTextColor(arrows)
        right.setTextColor(arrows)
        left.setTextSize(TypedValue.COMPLEX_UNIT_PX, arrowPx)
        right.setTextSize(TypedValue.COMPLEX_UNIT_PX, arrowPx)
        fullPx = textPx
        leastPx = normalPx * LEAST_NAME_SHARE
        fitName(width, height)
        keycap.onFaceMoved = { dy ->
            faceDy = dy
            center.translationY = dy - nameLift; left.translationY = dy; right.translationY = dy
        }
        reportNameWidth()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        reportNameWidth()
        liftNameOverBar()
    }

    /** Where the face is now, from the key's middle, as the keycap last reported it. */
    private var faceDy = 0f

    /** How far the name is drawn above the face's middle, to keep clear of a skin's light bar (#598). */
    private var nameLift = 0f

    /**
     * Moves the language name up just far enough that its letters, and their glow, keep clear of a skin's light
     * bar under it (#598): a large keyboard's larger name reached down onto the bar. Never above the face.
     */
    private fun liftNameOverBar() {
        val cap = background as? com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
        val room = cap?.legendRoom(width, height)
        val shown = center.text.toString()
        val lift = if (room == null || shown.isEmpty() || center.height == 0) 0f else {
            val (below, above) = room
            val ink = android.graphics.Rect().also { center.paint.getTextBounds(shown, 0, shown.length, it) }
            // From the middle of the key (the face's, as the name moves with it): the name's view is centred on it.
            val baseline = center.top + center.baseline - height / 2f
            val clear = center.shadowRadius + dm.density * NAME_GAP_DP
            val need = baseline + ink.bottom + clear - below
            val most = above + baseline + ink.top - clear
            need.coerceAtMost(most).coerceAtLeast(0f)
        }
        if (lift == nameLift) return
        nameLift = lift
        center.translationY = faceDy - lift
    }

    /**
     * Tells the keycap how wide the language name is drawn (#598): a skin's marks round it and its shade under it
     * follow a long name ("Русский") as they do a short one. As laid out; measured before the first layout.
     */
    private fun reportNameWidth() {
        val cap = background as? com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable ?: return
        val shown = center.text
        val width = center.layout?.takeIf { it.lineCount > 0 }?.getLineWidth(0) ?: center.paint.measureText(shown, 0, shown.length)
        cap.legendHalfWidth = if (shown.isEmpty()) 0f else width / 2f
    }

    /** Gives the language name a skin's glow or shadow round its letters (#478), as the keys' legends have (#598). */
    fun setLegendGlow(radiusPx: Float, dyPx: Float, color: Int) = center.setShadowLayer(radiusPx, 0f, dyPx, color)

    /** The language name's color, as the key light changes it (#48). */
    fun setLegendColor(color: Int) = center.setTextColor(color)

    /** Установить полное имя языка в центр; [code] is shown where the name has no room (#1267). */
    fun setLanguageName(name: String, code: String? = null) {
        this.name = name
        this.code = code?.takeIf { it.isNotBlank() }
        if (width > 0) fitName(width, height) else center.text = name
        // One name for the whole bar, not its arrows and the language one by one (#1211).
        contentDescription = context.getString(R.string.key_name_space_language, name)
        reportNameWidth()
    }

    /** Смещение метки языка (px), безопасно — только translationX */
    /*fun offsetLabel(dx: Float) {
        val clamped = dx.coerceIn(-maxOffset, maxOffset)
        center.translationX = clamped
    }*/

    /** Перегрузка на Int для совместимости со старым кодом */
    //fun offsetLabel(dx: Int) = offsetLabel(dx.toFloat())

    /** Сброс метки в центр */
    /*fun resetOffset() {
        center.translationX = 0f
    }*/

    /** Показать/скрыть стрелки (если когда-то понадобится) */
    /*fun setArrowsVisible(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.INVISIBLE
        left.visibility = v
        right.visibility = v
    }*/

    /**
     * Копировать фон со «спец‑клавиши», если хочется гарантированного визуального совпадения.
     * Можно вызвать с view Shift/Enter/Backspace при построении раскладки.
     */
    /*fun applyBackgroundLike(other: View?) {
        val d = other?.background?.constantState?.newDrawable()?.mutate()
        if (d != null) background = d
    }*/

    companion object {
        /** The arrows are this many times as large as the language name. */
        const val ARROW_SCALE = 1.6f

        /** The room left between the name's glow and a skin's light bar under it, dp (#598). */
        private const val NAME_GAP_DP = 1.5f

        /** The name gets no smaller than this share of its normal size; then the language's code takes its place (#1267). */
        private const val LEAST_NAME_SHARE = 0.75f

        /** The arrows' room from the bar's sides, and on a bar too narrow for the name from its face's, dp (#1267). */
        private const val ARROW_PAD_DP = 10f
        private const val ARROW_EDGE_DP = 3f

        /** Thin chevrons read as "slide here", lighter than filled triangles. */
        val CHEVRON_FONT: android.graphics.Typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
    }

    // ==== helpers ====

    @SuppressLint("DiscouragedApi", "ObsoleteSdkInt")
    private fun resolveSpecialKeyBackground(context: Context): Drawable {
        // 1) Пытаемся найти существующий drawable по частым названиям
        val candidates = arrayOf(
            "bg_key_special", "key_bg_special", "bg_key_fn",
            "bg_special_key", "key_special_bg", "bg_key_action"
        )
        for (name in candidates) {
            val id = context.resources.getIdentifier(name, "drawable", context.packageName)
            if (id != 0) {
                ResourcesCompat.getDrawable(resources, id, context.theme)?.let { return it }
            }
        }

        // 2) Fallback: аккуратный тёмный прямоугольник со скруглениями + ripple (L+)
        val corner = dp(6f).toFloat()
        val base = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = corner
            // Цвет подобран под «спец»-фон; при необходимости поправьте под ваш стиль
            setColor(0xFF1F1F1F.toInt())
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val mask = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = corner
                setColor(Color.WHITE)
            }
            RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), base, mask)
        } else {
            base
        }
    }
}
