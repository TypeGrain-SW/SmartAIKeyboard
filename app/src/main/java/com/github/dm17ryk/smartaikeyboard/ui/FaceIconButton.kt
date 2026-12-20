package com.github.dm17ryk.smartaikeyboard.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.annotation.VisibleForTesting
import androidx.appcompat.widget.AppCompatImageButton
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable

/**
 * A function key with an icon (Shift, Delete, Enter, the emoji key). On a round typewriter key the icon sits in
 * the middle of the face, as the letters and the page keys' labels do, no larger than the face holds clear of
 * its rim (#598): the face is higher than the middle of the key, and a pill's may be off its middle across.
 * Given its keycap ([followPress]), it sinks with the face while the key is held. On the other keys it stays
 * where its padding centres it.
 */
@SuppressLint("ViewConstructor")
internal class FaceIconButton(context: Context) : AppCompatImageButton(context) {
    /** How far the icon is drawn from where its padding centres it, in px, onto the round face's middle (#598); 0 on other keys. */
    @VisibleForTesting
    internal var onFaceX = 0f
        private set

    @VisibleForTesting
    internal var onFaceY = 0f
        private set

    /** The share of its size the icon is drawn at: 1, or less on a round face too small for it. */
    @VisibleForTesting
    internal var faceScale = 1f
        private set

    /** How far the icon has sunk with the cap's face below where it rests, in px (0 while the key is up). */
    @VisibleForTesting
    internal var iconTravel = 0f
        private set

    /** Sinks the icon with [cap]'s face while the key is held, as the labels do (#598). */
    fun followPress(cap: KeycapDrawable) {
        cap.onFaceMoved = { dy -> sink(dy - cap.restingFaceOffset()) }
    }

    private fun sink(travel: Float) {
        if (travel == iconTravel) return
        iconTravel = travel
        invalidate()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        place()
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        place()
    }

    /**
     * Moves the icon onto a round key's resting face, from the middle of what the padding leaves (where
     * CENTER_INSIDE draws it), and makes it smaller if the face cannot hold it. A key that moves its legend
     * itself ([KeycapDrawable.movesLegend]: over a skin's caption) keeps it where its padding puts it.
     */
    private fun place() {
        if (width == 0 || height == 0) return
        onFaceX = 0f
        onFaceY = 0f
        faceScale = 1f
        val cap = background as? KeycapDrawable
        val face = cap?.takeUnless { it.movesLegend }?.restingRoundFace(width, height)
        if (face != null) {
            val boxW = (width - paddingLeft - paddingRight).toFloat()
            val boxH = (height - paddingTop - paddingBottom).toFloat()
            onFaceX = face.centerDx - (paddingLeft + boxW / 2f - width / 2f)
            onFaceY = face.centerDy - (paddingTop + boxH / 2f - height / 2f)
            val d = drawable
            val iw = d?.intrinsicWidth ?: 0
            val ih = d?.intrinsicHeight ?: 0
            if (iw > 0 && ih > 0 && boxW > 0f && boxH > 0f) {
                // As drawn (CENTER_INSIDE only shrinks), the strokes keep inside ICON_INK of it.
                val shown = minOf(1f, boxW / iw, boxH / ih)
                val hw = iw * shown * ICON_INK / 2f
                val hh = ih * shown * ICON_INK / 2f
                val gap = RoundFace.GAP_DP * resources.displayMetrics.density
                faceScale = KeyFit.faceShare(face, listOf(KeyFit.Ink(-hw, -hh, hw, hh)), 0f, 0f, gap).coerceAtMost(1f)
            }
        }
        invalidate()
    }

    /** The icon, on the face's middle ([onFaceX], [onFaceY]) at [faceScale] and sunk with it ([iconTravel]); the keycap is drawn before. */
    override fun onDraw(canvas: Canvas) {
        val dx = onFaceX
        val dy = onFaceY + iconTravel
        if (dx == 0f && dy == 0f && faceScale == 1f) return super.onDraw(canvas)
        val saved = canvas.save()
        canvas.translate(dx, dy)
        if (faceScale != 1f) {
            val cx = paddingLeft + (width - paddingLeft - paddingRight) / 2f
            val cy = paddingTop + (height - paddingTop - paddingBottom) / 2f
            canvas.scale(faceScale, faceScale, cx, cy)
        }
        super.onDraw(canvas)
        canvas.restoreToCount(saved)
    }

    private companion object {
        /** The keys' line icons keep their strokes in the middle 85% of their 24 dp grid. */
        const val ICON_INK = 0.85f
    }
}
