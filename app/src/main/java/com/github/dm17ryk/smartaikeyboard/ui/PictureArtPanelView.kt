package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.label
import com.github.dm17ryk.smartaikeyboard.translate.PictureArt
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * The Picture to art panel (#217), shown in place of the keys once a picture is picked. Its choices use
 * the shared panel controls (#236): on the first row the style and the contrast as drop-downs, then the
 * Invert and Taller switches; on the second the width as a slider (12 to 256 columns, every column up to
 * 40 and coarser steps above, #300) and the Code block switch. Then a live preview of the art and a status line; at the bottom ABC, Picture (pick another),
 * Copy and Insert. A drop-down's list opens over everything under the first row. The panel only shows
 * things; PictureArtPanelController decides.
 */
class PictureArtPanelView(context: Context) : LinearLayout(context) {

    var onAbc: () -> Unit = {}
    var onMode: (PictureArt.Mode) -> Unit = {}
    /** The width slider moved: [done] is false while a finger still drags it. */
    var onWidth: (width: Int, done: Boolean) -> Unit = { _, _ -> }
    var onInvert: (Boolean) -> Unit = {}
    var onContrast: (Float) -> Unit = {}
    var onCodeBlock: (Boolean) -> Unit = {}
    /** The Taller switch: the keyboard grows while the panel is open, for a larger preview. */
    var onTaller: (Boolean) -> Unit = {}
    var onPicture: () -> Unit = {}
    var onCopy: () -> Unit = {}
    var onInsert: () -> Unit = {}
    /** Report this result (#676): only for Draw me. */
    var onReport: () -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private var colors = PanelColors.DEFAULT

    private val preview = TextView(context).apply {
        typeface = Typeface.MONOSPACE
        setTextSize(TypedValue.COMPLEX_UNIT_SP, MAX_PREVIEW_SP)
        setHorizontallyScrolling(true)
        includeFontPadding = false
        setLineSpacing(0f, 1f)
        setPadding(dp(10), dp(6), dp(10), dp(6))
    }
    private var previewIsHint = true
    private var statusWarns = false
    private val previewScroll = ScrollView(context).apply {
        overScrollMode = OVER_SCROLL_NEVER
        addView(preview, ViewGroup.LayoutParams(MATCH, WRAP))
    }

    private val status = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(12), 0, dp(12), 0)
        gravity = Gravity.CENTER_VERTICAL
    }

    private val resultArea = ResultArea(context, previewScroll, status).also { r ->
        r.onReport = { onReport() }
        r.feedback = { feedback(it) }
    }

    private val abc = AbcButton(context) { feedback(it); onAbc() }
    private val picture = barButton(context.getString(R.string.art_picture), context.getString(R.string.art_picture_desc)) { onPicture() }
    private val copy = barButton(context.getString(R.string.undo_menu_copy), context.getString(R.string.art_copy_desc)) { onCopy() }
    private val insert = barButton(context.getString(R.string.art_insert), context.getString(R.string.art_insert_desc)) { onInsert() }
        .apply { typeface = Typeface.DEFAULT_BOLD }

    private val widthSlider = PanelSlider(context, SliderSteps(PictureArt.WIDTHS), context.getString(R.string.art_width_desc)) { context.getString(R.string.art_width, it) }.also { s ->
        s.onChange = { value, done -> onWidth(value, done) }
        s.feedback = { feedback(it) }
    }
    private val codeBlock = switch(context.getString(R.string.art_code), context.getString(R.string.art_code_desc)) { onCodeBlock(it) }

    /** Everything under the first row: what a drop-down's list opens over. */
    private val under = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(widthSlider, LayoutParams(0, MATCH, 1f))
            addView(codeBlock, LayoutParams(WRAP, MATCH))
        }, LayoutParams(MATCH, dp(PanelControl.TOUCH_DP)))
        addView(resultArea, LayoutParams(MATCH, 0, 1f))
        addView(ButtonBar(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(abc, LayoutParams(WRAP, MATCH))
            addView(View(context), LayoutParams(0, MATCH, 1f))
            for (b in listOf(picture, copy, insert)) addButton(b, LayoutParams(WRAP, MATCH))
        }, LayoutParams(MATCH, dp(BAR_DP)))
    }
    private val area = DropDownArea(context, under).also { it.feedback = { v -> feedback(v) } }

    private val mode = DropDown(
        context, area, context.getString(R.string.style_menu_style), context.getString(R.string.art_style_desc), PictureArt.Mode.entries,
        label = { it.label(resources) }, line = { "${it.label(resources)}  ·  ${context.getString(modeNote(it))}" },
    ).also { d ->
        d.onPick = { onMode(it) }
        d.feedback = { feedback(it) }
    }
    private val contrast = DropDown(
        context, area, context.getString(R.string.art_contrast), context.getString(R.string.art_contrast), PictureArt.CONTRASTS,
        label = { "◐ ${contrastLabel(it)}" }, line = { "${contrastLabel(it)}  ·  ${context.getString(contrastNote(it))}" }, spoken = { contrastLabel(it) },
    ).also { d ->
        d.onPick = { onContrast(it) }
        d.feedback = { feedback(it) }
    }
    private val invert = switch(context.getString(R.string.art_invert), context.getString(R.string.art_invert_desc)) { onInvert(it) }
    private val taller = switch(context.getString(R.string.art_taller), context.getString(R.string.art_taller_desc)) { onTaller(it) }

    init {
        orientation = VERTICAL
        addView(controlRow(listOf(mode.button, contrast.button, invert, taller)), LayoutParams(MATCH, dp(PanelControl.TOUCH_DP)))
        addView(area, LayoutParams(MATCH, 0, 1f))
        setActions(canUse = false)
    }

    /** The controls show these choices; nothing is reported back. */
    fun setChoices(choices: Choices) {
        mode.select(choices.mode)
        contrast.select(choices.contrast)
        invert.setOn(choices.invert)
        taller.setOn(choices.taller)
        widthSlider.setValue(choices.width)
        codeBlock.setOn(choices.codeBlock)
    }

    /** What the controls show. */
    data class Choices(
        val mode: PictureArt.Mode,
        val width: Int,
        val invert: Boolean,
        val contrast: Float,
        val codeBlock: Boolean,
        val taller: Boolean,
    )

    /** A drop-down's list is open. */
    val menuOpen: Boolean get() = area.isOpen

    /** Closes an open drop-down list (the keyboard's Back); true when one was open. */
    fun closeMenu(): Boolean = area.close()

    /** The art as it goes in, in a font small enough for its widest row to fit; [hint] shows a note instead. */
    fun showArt(text: String, hint: Boolean = false) {
        previewIsHint = hint
        preview.text = text
        preview.setTextColor(if (hint) colors.hint else colors.text)
        preview.typeface = if (hint) Typeface.DEFAULT else Typeface.MONOSPACE
        if (hint) {
            preview.setHorizontallyScrolling(false)
            preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, HINT_SP)
        } else {
            preview.setHorizontallyScrolling(true)
            previewScroll.post { fitPreview(text) }
        }
        previewScroll.scrollTo(0, 0)
    }

    /** The status line; [warn]: the app can't take the art as it is (#300), so it shows in the accent color. */
    fun showStatus(text: String, warn: Boolean = false) {
        status.text = text
        statusWarns = warn
        status.setTextColor(if (warn) colors.accent else colors.hint)
    }

    /** Copy and Insert work only while there is art. */
    fun setActions(canUse: Boolean) {
        enable(copy, canUse)
        enable(insert, canUse)
    }

    /** Whether the art shown is a Draw me result that can be reported (#676). */
    fun setReportable(on: Boolean) = resultArea.setReportable(on)

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle) {
        setBackgroundColor(theme.deck)
        colors = PanelColors.of(theme)
        preview.setTextColor(if (previewIsHint) colors.hint else colors.text)
        status.setTextColor(if (statusWarns) colors.accent else colors.hint)
        resultArea.setTextColor(colors.hint)
        abc.applyTheme(theme, keys)
        for (b in listOf(picture, copy)) b.setTextColor(colors.text)
        // Insert is the one filled button: it is what the panel is for.
        insert.setTextColor(colors.accentText)
        val fill = colors.accent // GradientDrawable has a colors of its own
        val face = InsetDrawable(
            GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(fill) },
            dp(4), dp(5), dp(6), dp(5),
        )
        PanelControl.setFace(insert, face, PanelControl.FILLED_PAD_DP)
        mode.button.applyColors(colors)
        contrast.button.applyColors(colors)
        area.applyColors(colors)
        widthSlider.applyColors(colors)
        for (s in listOf(invert, taller, codeBlock)) s.applyColors(colors)
    }

    /** The preview's text size: the widest row fills the preview's width, up to [MAX_PREVIEW_SP]. */
    private fun fitPreview(text: String) {
        val room = previewScroll.width - preview.paddingLeft - preview.paddingRight
        if (room <= 0 || text.isEmpty()) return
        val paint = TextPaint(preview.paint).apply {
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, MAX_PREVIEW_SP, resources.displayMetrics)
        }
        val rows = text.split('\n')
        // Text does not shrink exactly in step with its size, and the laid-out row can come out a few
        // pixels wider than measured here (hinting, more so at the small sizes of wide art, #300): so the
        // rows aim a little under the room, and are measured again at the new size.
        val target = room * FIT_ROOM
        for (attempt in 1..FIT_TRIES) {
            val widest = rows.maxOf { paint.measureText(it) }
            if (widest <= target) break
            paint.textSize *= target / widest
        }
        preview.setTextSize(TypedValue.COMPLEX_UNIT_PX, paint.textSize)
    }

    /**
     * A row of controls: they share the row's width when it is wide enough, and the row scrolls sideways
     * when the keyboard is narrow (one-handed mode).
     */
    private fun controlRow(controls: List<View>) = HorizontalScrollView(context).apply {
        overScrollMode = OVER_SCROLL_NEVER
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
            for (c in controls) addView(c, LayoutParams(WRAP, MATCH, 1f))
        }, ViewGroup.LayoutParams(WRAP, MATCH))
    }

    private fun switch(label: String, description: String, onChange: (Boolean) -> Unit) =
        PanelSwitch(context, label, description).also { s ->
            s.onChange = onChange
            s.feedback = { feedback(it) }
        }

    private fun barButton(label: String, description: String, onTap: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(dp(12), 0, dp(12), 0)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        contentDescription = description
        isFocusable = false
        setOnClickListener { feedback(it); onTap() }
    }

    private fun enable(v: View, on: Boolean) {
        v.isEnabled = on
        v.alpha = if (on) 1f else PanelControl.DISABLED_ALPHA
    }

    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    private companion object {
        const val BAR_DP = 44
        const val MAX_PREVIEW_SP = 14f
        const val HINT_SP = 14f
        /** How often the preview's size is measured again to fit its widest row. */
        const val FIT_TRIES = 3
        /** The share of the preview's width a row shrunk to fit aims at, so rounding never leaves it too wide. */
        const val FIT_ROOM = 0.98f
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

        /** What a style draws with, in its line of the list. */
        @StringRes
        fun modeNote(mode: PictureArt.Mode): Int = when (mode) {
            PictureArt.Mode.BRAILLE -> R.string.art_mode_braille_note
            PictureArt.Mode.CLASSIC -> R.string.art_mode_classic_note
            PictureArt.Mode.BLOCKS -> R.string.art_mode_blocks_note
        }

        /** "1×", "1.5×", "0.7×". */
        fun contrastLabel(contrast: Float): String {
            val whole = contrast.toInt()
            return if (contrast == whole.toFloat()) "$whole×" else "$contrast×"
        }

        /** What a contrast step does, after the step in its line of the list. */
        @StringRes
        fun contrastNote(contrast: Float): Int = when {
            contrast < PictureArt.DEFAULT_CONTRAST -> R.string.art_contrast_softer
            contrast == PictureArt.DEFAULT_CONTRAST -> R.string.art_contrast_same
            contrast == PictureArt.CONTRASTS.last() -> R.string.art_contrast_strongest
            else -> R.string.art_contrast_stronger
        }
    }
}
