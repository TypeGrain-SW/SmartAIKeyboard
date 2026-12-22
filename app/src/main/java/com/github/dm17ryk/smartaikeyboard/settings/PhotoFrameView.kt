package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.core.view.ViewCompat
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.PhotoEffects
import kotlin.math.roundToInt

/**
 * The user's whole photo with the part behind the keyboard framed (#163): drag the frame to move it,
 * pinch to zoom. [onChange] gets the new zoom and centre (in percent) when the fingers lift, so the
 * keyboard is redrawn once per gesture, not on every move. Without touch, the frame moves in steps
 * by the accessibility actions "Move frame left/right/up/down" and by the D-pad or arrow keys.
 */
@SuppressLint("ViewConstructor")
internal class PhotoFrameView(
    context: Context,
    private val photo: Bitmap,
    /**
     * Width over height of the keyboard the frame stands for, now. Asked again when the screen comes
     * back into focus: one-handed mode may have been switched on the keyboard meanwhile.
     */
    private val keyboardAspect: () -> Float,
    private var zoomPct: Int,
    private var xPct: Int,
    private var yPct: Int,
    private val onChange: (zoomPct: Int, xPct: Int, yPct: Int) -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private var aspect = keyboardAspect()
    private val image = RectF()
    private val frame = RectF()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint().apply { color = 0x99000000.toInt() }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFFFFFFFF.toInt()
    }
    private val outside = Path()
    private var lastX = 0f
    private var lastY = 0f
    /** The centre during a drag, in fractions of a percent; [xPct] and [yPct] are it rounded. */
    private var dragX = 0f
    private var dragY = 0f

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        private var zoom = 100f

        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            zoom = zoomPct.toFloat()
            return true
        }

        override fun onScale(d: ScaleGestureDetector): Boolean {
            // Fingers apart show less of the photo, bigger; kept in a float so slow pinches add up.
            val range = KeyboardStyle.PHOTO_ZOOM_RANGE
            zoom = (zoom * d.scaleFactor).coerceIn(range.first.toFloat(), range.last.toFloat())
            zoomPct = zoom.roundToInt()
            invalidate()
            return true
        }
    })

    init {
        contentDescription = context.getString(R.string.backdrop_frame_description)
        isFocusable = true // the D-pad and arrow keys move the frame
        ViewCompat.addAccessibilityAction(this, context.getString(R.string.backdrop_frame_left)) { _, _ -> nudge(-NUDGE_PCT, 0) }
        ViewCompat.addAccessibilityAction(this, context.getString(R.string.backdrop_frame_right)) { _, _ -> nudge(NUDGE_PCT, 0) }
        ViewCompat.addAccessibilityAction(this, context.getString(R.string.backdrop_frame_up)) { _, _ -> nudge(0, -NUDGE_PCT) }
        ViewCompat.addAccessibilityAction(this, context.getString(R.string.backdrop_frame_down)) { _, _ -> nudge(0, NUDGE_PCT) }
        describe()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (w * photo.height / photo.width.toFloat()).toInt().coerceAtMost((MAX_HEIGHT_DP * density).toInt())
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        // The whole photo, fitted and centred.
        val scale = minOf(width / photo.width.toFloat(), height / photo.height.toFloat())
        val iw = photo.width * scale
        val ih = photo.height * scale
        image.set((width - iw) / 2, (height - ih) / 2, (width + iw) / 2, (height + ih) / 2)
        canvas.drawBitmap(photo, null, image, bitmapPaint)
        // The part behind the keyboard, as the keyboard draws it.
        val c = PhotoEffects.crop(photo.width, photo.height, (aspect * 1000).toInt(), 1000, zoomPct, xPct, yPct)
        frame.set(image.left + c[0] * scale, image.top + c[1] * scale,
            image.left + (c[0] + c[2]) * scale, image.top + (c[1] + c[3]) * scale)
        outside.reset()
        outside.fillType = Path.FillType.EVEN_ODD
        outside.addRect(image, Path.Direction.CW)
        outside.addRect(frame, Path.Direction.CW)
        canvas.drawPath(outside, shade)
        // A thicker edge shows that the D-pad and arrow keys move the frame now.
        edge.strokeWidth = (if (isFocused) FOCUSED_EDGE_DP else EDGE_DP) * density
        canvas.drawRect(frame, edge)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) return
        val now = keyboardAspect()
        if (now != aspect) { aspect = now; invalidate() }
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        pinch.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true) // the page must not scroll while the frame moves
                lastX = e.x; lastY = e.y
                dragX = xPct.toFloat(); dragY = yPct.toFloat()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                lastX = e.x; lastY = e.y
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // The drag goes on from a finger that stays down, not from the one being lifted.
                val keep = FrameGesture.keptPointer(e.actionIndex)
                lastX = e.getX(keep); lastY = e.getY(keep)
            }
            MotionEvent.ACTION_MOVE -> if (!pinch.isInProgress && e.pointerCount == 1 && image.width() > 0) {
                // The centre is kept in fractions of a percent, so slow drags add up; it stops where the
                // photo ends, and travel past that edge is dropped, so dragging back responds at once.
                val (halfX, halfY) = halves()
                dragX = FrameGesture.pan(dragX, (e.x - lastX) / image.width() * 100, halfX)
                dragY = FrameGesture.pan(dragY, (e.y - lastY) / image.height() * 100, halfY)
                lastX = e.x; lastY = e.y
                xPct = dragX.roundToInt(); yPct = dragY.roundToInt()
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                describe()
                onChange(zoomPct, xPct, yPct)
            }
        }
        return true
    }

    /** Half the frame across and down, in percent of the photo. */
    private fun halves(): Pair<Float, Float> {
        val c = PhotoEffects.crop(photo.width, photo.height, (aspect * 1000).toInt(), 1000, zoomPct, xPct, yPct)
        return c[2] * 50f / photo.width to c[3] * 50f / photo.height
    }

    /**
     * Moves the frame by whole [dx] and [dy] percent (accessibility and D-pad) and saves it at once.
     * False when it is already at that edge, so a D-pad press moves the focus on instead.
     */
    private fun nudge(dx: Int, dy: Int): Boolean {
        val (halfX, halfY) = halves()
        val x = FrameGesture.pan(xPct.toFloat(), dx.toFloat(), halfX).roundToInt()
        val y = FrameGesture.pan(yPct.toFloat(), dy.toFloat(), halfY).roundToInt()
        if (x == xPct && y == yPct) return false
        xPct = x; yPct = y
        describe()
        invalidate()
        onChange(zoomPct, xPct, yPct)
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> nudge(-NUDGE_PCT, 0)
        KeyEvent.KEYCODE_DPAD_RIGHT -> nudge(NUDGE_PCT, 0)
        KeyEvent.KEYCODE_DPAD_UP -> nudge(0, -NUDGE_PCT)
        KeyEvent.KEYCODE_DPAD_DOWN -> nudge(0, NUDGE_PCT)
        else -> super.onKeyDown(keyCode, event)
    }

    /** Tells TalkBack where the frame is. */
    private fun describe() {
        ViewCompat.setStateDescription(this, context.getString(R.string.backdrop_frame_state, xPct, yPct))
    }

    /** Follows the style when it changes elsewhere (a new photo is framed whole again). */
    fun show(zoom: Int, x: Int, y: Int, keyboardAspect: Float = aspect) {
        if (zoom == zoomPct && x == xPct && y == yPct && keyboardAspect == aspect) return
        zoomPct = zoom; xPct = x; yPct = y; aspect = keyboardAspect
        describe()
        invalidate()
    }

    private companion object {
        const val MAX_HEIGHT_DP = 260
        const val EDGE_DP = 2f
        const val FOCUSED_EDGE_DP = 4f
        /** One accessibility or D-pad step, in percent of the photo. */
        const val NUDGE_PCT = 5
    }
}

/** The touch rules of [PhotoFrameView] that need no Android view, so they can be tested on the JVM. */
internal object FrameGesture {
    /**
     * The frame's centre [pos] (percent of the photo) moved by [delta] percent, kept where the frame
     * still fits in the photo ([half] is half the frame, in percent). Movement past the edge is lost,
     * not saved up, so a move back the other way responds at once.
     */
    fun pan(pos: Float, delta: Float, half: Float): Float {
        val lo = half.coerceAtMost(50f)
        return (pos.coerceIn(lo, 100 - lo) + delta).coerceIn(lo, 100 - lo)
    }

    /**
     * The pointer index the drag goes on from when the pointer at [liftedIndex] goes up: the first
     * other finger. Taking index 0 when that finger is the one lifting would make the next one-finger
     * move jump by the distance between the two fingers.
     */
    fun keptPointer(liftedIndex: Int): Int = if (liftedIndex == 0) 1 else 0
}
