package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View

/**
 * One part of a [TokenGuidePicture]: a simplified piece of GitHub's form (or of the Debug page).
 * [mark] is the number of the badge that points it out, in the order to do things; 0: not pointed out.
 */
internal sealed class GuidePart {
    open val mark: Int get() = 0

    /** A page's title. */
    data class Heading(val text: String) : GuidePart()

    /** A field's name above it. */
    data class Label(val text: String) : GuidePart()

    /** A line of plain text, smaller and dimmer. */
    data class Line(val text: String) : GuidePart()

    /** A text box, filled in with [text]. */
    data class Field(val text: String, override val mark: Int = 0) : GuidePart()

    /** A drop-down menu showing [text]. */
    data class Menu(val text: String, override val mark: Int = 0) : GuidePart()

    /** One of a set of choices (a radio button), [on] when chosen. */
    data class Choice(val text: String, val on: Boolean, override val mark: Int = 0) : GuidePart()

    /** A permission's name, and its level in a menu at the end. */
    data class Permission(val name: String, val level: String, override val mark: Int = 0) : GuidePart()

    /** A button; [main] draws it filled. */
    data class Action(val text: String, override val mark: Int = 0, val main: Boolean = true) : GuidePart()

    /** A token shown once, with its copy button. */
    data class Secret(val text: String, override val mark: Int = 0) : GuidePart()

    /** A row of a list, with a button at its end. */
    data class ListRow(val text: String, val action: String, override val mark: Int = 0) : GuidePart()
}

/**
 * What a picture shows: a browser at [address] (GitHub's page), or, without one, the app's page
 * titled [appTitle]; and its [parts], top to bottom.
 */
internal data class GuideFrame(val address: String?, val appTitle: String, val parts: List<GuidePart>)

/**
 * A drawing of one step of the token guide (#307): a simple mock-up of GitHub's page, not a
 * screenshot, with what to tap outlined and numbered. The page it stands for is GitHub's, in English
 * and left to right, so it is drawn left to right on every phone. Colors follow light and dark.
 */
@SuppressLint("ViewConstructor")
internal class TokenGuidePicture(context: Context, private val frame: GuideFrame) : View(context) {
    private val metrics = resources.displayMetrics
    private val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val colors = if (dark) Palette.DARK else Palette.LIGHT

    private fun dp(v: Float) = v * metrics.density

    /** Text sizes and the rows around text grow with the phone's font size. */
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, metrics)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(13f) }
    private val box = RectF()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), contentHeight().toInt())
    }

    private fun barHeight() = sp(30f)

    private fun height(part: GuidePart): Float = when (part) {
        is GuidePart.Heading -> sp(30f)
        is GuidePart.Label -> sp(22f)
        is GuidePart.Line -> sp(20f)
        is GuidePart.Choice -> sp(28f)
        is GuidePart.Field, is GuidePart.Menu, is GuidePart.Permission, is GuidePart.Action, is GuidePart.ListRow -> sp(34f)
        is GuidePart.Secret -> sp(38f)
    } + gapAfter(part)

    /** Room under a part: more under a box than under a label, which belongs to the box below it. */
    private fun gapAfter(part: GuidePart): Float = when (part) {
        is GuidePart.Label -> 0f
        is GuidePart.Heading, is GuidePart.Line, is GuidePart.Choice -> sp(4f)
        else -> sp(10f)
    }

    private fun contentHeight(): Float =
        dp(MARGIN_DP) * 2 + barHeight() + sp(12f) + frame.parts.sumOf { height(it).toDouble() }.toFloat() + sp(4f)

    override fun onDraw(canvas: Canvas) {
        val cardWidth = minOf(width - dp(MARGIN_DP) * 2, dp(MAX_WIDTH_DP))
        val left = (width - cardWidth) / 2
        val card = RectF(left, dp(MARGIN_DP), left + cardWidth, height - dp(MARGIN_DP))
        val radius = dp(12f)

        // The window: its background, its top bar, and its outline over both.
        fill.color = colors.card
        canvas.drawRoundRect(card, radius, radius, fill)
        canvas.save()
        canvas.clipRect(card.left, card.top, card.right, card.top + barHeight())
        fill.color = colors.bar
        canvas.drawRoundRect(card, radius, radius, fill)
        canvas.restore()
        stroke.color = colors.outline
        stroke.strokeWidth = dp(1f)
        canvas.drawRoundRect(card, radius, radius, stroke)
        canvas.drawLine(card.left, card.top + barHeight(), card.right, card.top + barHeight(), stroke)
        drawBar(canvas, card)

        // The body, with a gutter at the end for the numbered badges.
        val bodyLeft = card.left + dp(14f)
        val bodyRight = card.right - dp(GUTTER_DP)
        var y = card.top + barHeight() + sp(12f)
        for (part in frame.parts) {
            val h = height(part) - gapAfter(part)
            val drawn = drawPart(canvas, part, bodyLeft, bodyRight, y, h)
            if (part.mark > 0) pointOut(canvas, drawn, part.mark, card.right - dp(GUTTER_DP / 2))
            y += height(part)
        }
    }

    /** The browser's address, or the app page's title. */
    private fun drawBar(canvas: Canvas, card: RectF) {
        val mid = card.top + barHeight() / 2
        if (frame.address == null) {
            text.typeface = Typeface.DEFAULT_BOLD
            text.textSize = sp(13f)
            text.color = colors.text
            drawText(canvas, frame.appTitle, card.left + dp(14f), mid, card.width() - dp(28f))
            return
        }
        // Three window dots, then the address in a pill.
        fill.color = colors.muted
        for (i in 0..2) canvas.drawCircle(card.left + dp(14f + i * 10f), mid, dp(3f), fill)
        box.set(card.left + dp(48f), mid - sp(9f), card.right - dp(12f), mid + sp(9f))
        fill.color = colors.field
        canvas.drawRoundRect(box, box.height() / 2, box.height() / 2, fill)
        text.typeface = Typeface.DEFAULT
        text.textSize = sp(11f)
        text.color = colors.muted
        drawText(canvas, frame.address, box.left + dp(10f), mid, box.width() - dp(20f))
    }

    /** Draws [part] in the row from [top], [h] high, between [left] and [right]; answers where it is, for its outline. */
    private fun drawPart(canvas: Canvas, part: GuidePart, left: Float, right: Float, top: Float, h: Float): RectF {
        val mid = top + h / 2
        val whole = RectF(left, top, right, top + h)
        text.typeface = Typeface.DEFAULT
        text.textSize = sp(13f)
        text.color = colors.text
        when (part) {
            is GuidePart.Heading -> {
                text.typeface = Typeface.DEFAULT_BOLD
                text.textSize = sp(15f)
                drawText(canvas, part.text, left, mid, right - left)
            }
            is GuidePart.Label -> {
                text.typeface = Typeface.DEFAULT_BOLD
                drawText(canvas, part.text, left, mid, right - left)
            }
            is GuidePart.Line -> {
                text.textSize = sp(12f)
                text.color = colors.muted
                drawText(canvas, part.text, left, mid, right - left)
            }
            is GuidePart.Field -> {
                drawBox(canvas, whole, colors.field)
                drawText(canvas, part.text, left + dp(10f), mid, whole.width() - dp(20f))
            }
            is GuidePart.Menu -> return drawMenu(canvas, part.text, left, top, h, right - left)
            is GuidePart.Choice -> {
                val r = sp(7f)
                stroke.color = if (part.on) colors.text else colors.muted
                stroke.strokeWidth = dp(1.5f)
                canvas.drawCircle(left + r, mid, r, stroke)
                if (part.on) {
                    fill.color = colors.text
                    canvas.drawCircle(left + r, mid, r * 0.5f, fill)
                }
                val width = drawText(canvas, part.text, left + r * 2 + dp(8f), mid, right - left - r * 2 - dp(8f))
                return RectF(left, top, left + r * 2 + dp(8f) + width, top + h)
            }
            is GuidePart.Permission -> {
                val menuWidth = minOf(menuWidth(part.level), (right - left) * 0.62f)
                drawText(canvas, part.name, left, mid, right - left - menuWidth - dp(8f))
                drawMenu(canvas, part.level, right - menuWidth, top, h, menuWidth)
            }
            is GuidePart.Action -> return drawButton(canvas, part.text, left, top, h, part.main, right - left)
            is GuidePart.Secret -> {
                drawBox(canvas, whole, colors.bar)
                text.typeface = Typeface.MONOSPACE
                val icon = sp(14f)
                drawText(canvas, part.text, left + dp(10f), mid, whole.width() - icon - dp(28f))
                drawCopyIcon(canvas, right - dp(10f) - icon, mid - icon / 2, icon)
            }
            is GuidePart.ListRow -> {
                val buttonWidth = buttonWidth(part.action)
                drawText(canvas, part.text, left, mid, right - left - buttonWidth - dp(8f))
                return drawButton(canvas, part.action, right - buttonWidth, top, h, false, buttonWidth)
            }
        }
        return whole
    }

    private fun menuWidth(label: String): Float {
        text.typeface = Typeface.DEFAULT
        text.textSize = sp(13f)
        return text.measureText(label) + sp(40f)
    }

    /** A drop-down showing [label], at most [maxWidth] wide; answers its box. */
    private fun drawMenu(canvas: Canvas, label: String, left: Float, top: Float, h: Float, maxWidth: Float): RectF {
        val width = minOf(maxOf(menuWidth(label), sp(120f)), maxWidth)
        val menu = RectF(left, top, left + width, top + h)
        drawBox(canvas, menu, colors.bar)
        text.typeface = Typeface.DEFAULT
        text.color = colors.text
        drawText(canvas, label, menu.left + dp(10f), menu.centerY(), menu.width() - sp(30f))
        // The arrow: a small triangle at the end.
        val ax = menu.right - sp(14f)
        val ay = menu.centerY()
        val s = sp(4f)
        val arrow = android.graphics.Path().apply {
            moveTo(ax - s, ay - s / 2)
            lineTo(ax + s, ay - s / 2)
            lineTo(ax, ay + s / 2 + dp(1f))
            close()
        }
        fill.color = colors.text
        canvas.drawPath(arrow, fill)
        return menu
    }

    private fun buttonWidth(label: String): Float {
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = sp(13f)
        return text.measureText(label) + sp(28f)
    }

    /** A button labelled [label], at most [maxWidth] wide; answers its box. */
    private fun drawButton(canvas: Canvas, label: String, left: Float, top: Float, h: Float, main: Boolean, maxWidth: Float): RectF {
        val button = RectF(left, top, left + minOf(buttonWidth(label), maxWidth), top + h)
        val r = dp(8f)
        if (main) {
            fill.color = colors.text
            canvas.drawRoundRect(button, r, r, fill)
        } else {
            drawBox(canvas, button, colors.bar)
        }
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = sp(13f)
        text.color = if (main) colors.card else colors.text
        val shown = TextUtils.ellipsize(label, text, button.width() - sp(16f), TextUtils.TruncateAt.END).toString()
        canvas.drawText(shown, button.centerX() - text.measureText(shown) / 2, baseline(button.centerY()), text)
        return button
    }

    /** Two overlapping squares: copy. */
    private fun drawCopyIcon(canvas: Canvas, x: Float, y: Float, size: Float) {
        stroke.color = colors.text
        stroke.strokeWidth = dp(1.5f)
        val s = size * 0.72f
        val r = dp(2f)
        canvas.drawRoundRect(RectF(x + size - s, y, x + size, y + s), r, r, stroke)
        fill.color = colors.bar
        val front = RectF(x, y + size - s, x + s, y + size)
        canvas.drawRoundRect(front, r, r, fill)
        canvas.drawRoundRect(front, r, r, stroke)
    }

    private fun drawBox(canvas: Canvas, rect: RectF, background: Int) {
        val r = dp(8f)
        fill.color = background
        canvas.drawRoundRect(rect, r, r, fill)
        stroke.color = colors.outline
        stroke.strokeWidth = dp(1f)
        canvas.drawRoundRect(rect, r, r, stroke)
    }

    /** An outline round [rect] and a numbered badge in the gutter at [badgeX], on the same line. */
    private fun pointOut(canvas: Canvas, rect: RectF, number: Int, badgeX: Float) {
        val pad = dp(4f)
        box.set(rect.left - pad, rect.top - pad, rect.right + pad, rect.bottom + pad)
        stroke.color = colors.accent
        stroke.strokeWidth = dp(2.5f)
        canvas.drawRoundRect(box, dp(10f), dp(10f), stroke)
        // A short line from the outline to the badge, when there is room between them.
        val r = sp(10f)
        if (badgeX - r > box.right + dp(2f)) {
            stroke.strokeWidth = dp(2f)
            canvas.drawLine(box.right, rect.centerY(), badgeX - r, rect.centerY(), stroke)
        }
        fill.color = colors.accent
        canvas.drawCircle(badgeX, rect.centerY(), r, fill)
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = sp(12f)
        text.color = colors.onAccent
        val label = number.toString()
        canvas.drawText(label, badgeX - text.measureText(label) / 2, baseline(rect.centerY()), text)
    }

    /** Draws [value] from [x], centred on [midY], cut with an ellipsis to [maxWidth]; answers its width. */
    private fun drawText(canvas: Canvas, value: String, x: Float, midY: Float, maxWidth: Float): Float {
        if (maxWidth <= 0f) return 0f
        val shown = TextUtils.ellipsize(value, text, maxWidth, TextUtils.TruncateAt.END).toString()
        canvas.drawText(shown, x, baseline(midY), text)
        return text.measureText(shown)
    }

    private fun baseline(midY: Float): Float = text.fontMetrics.let { midY - (it.ascent + it.descent) / 2 }

    /** The colors of a picture, for the light or the dark system theme. */
    private class Palette(
        val card: Int,
        val bar: Int,
        val field: Int,
        val outline: Int,
        val text: Int,
        val muted: Int,
        val accent: Int,
        val onAccent: Int,
    ) {
        companion object {
            val LIGHT = Palette(
                card = 0xFFFFFFFF.toInt(), bar = 0xFFF2F3F5.toInt(), field = 0xFFFFFFFF.toInt(), outline = 0xFFC8CDD3.toInt(),
                text = 0xFF1F2328.toInt(), muted = 0xFF6A717A.toInt(), accent = 0xFF6200EE.toInt(), onAccent = 0xFFFFFFFF.toInt(),
            )
            val DARK = Palette(
                card = 0xFF1E2228.toInt(), bar = 0xFF2A2F37.toInt(), field = 0xFF23282F.toInt(), outline = 0xFF4A525C.toInt(),
                text = 0xFFE6EAEE.toInt(), muted = 0xFF9AA2AC.toInt(), accent = 0xFFC4A1FF.toInt(), onAccent = 0xFF1A1220.toInt(),
            )
        }
    }

    private companion object {
        /** The picture is at most this wide, centred: a form is narrow on a tablet too. */
        const val MAX_WIDTH_DP = 380f
        const val MARGIN_DP = 6f
        /** Room at the end of each row for the numbered badges. */
        const val GUTTER_DP = 34f
    }
}
