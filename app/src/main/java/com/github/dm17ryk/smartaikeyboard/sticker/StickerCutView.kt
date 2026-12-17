package com.github.dm17ryk.smartaikeyboard.sticker

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** What a finger does on the picture. */
enum class CutTool { LASSO, ERASE, RESTORE, COLOR }

/**
 * The cut editor (#541): the picture on a checkerboard, what is kept in full colour and what is cut
 * faintly, so a wrong cut is easy to see and bring back. One finger uses the [tool]; two fingers zoom
 * and move the picture for fine edges.
 */
@SuppressLint("ViewConstructor")
class StickerCutView(context: Context, private val picture: Bitmap, val session: CutSession) : View(context) {

    var tool = CutTool.LASSO
    /** The brush's radius on the screen, in pixels. */
    var brushRadius = 24f * resources.displayMetrics.density
    /** Called after every change of the cut, for the undo and redo buttons. */
    var onChanged: () -> Unit = {}

    private val pixels = IntArray(picture.width * picture.height).also {
        picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height)
    }
    private val kept = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
    private var keptVersion = -1

    private val base = Matrix() // fits the picture in the view
    private val zoom = Matrix() // the user's pinch and pan on top
    private val toView = Matrix()
    private val toPicture = Matrix()

    private val faint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = FAINT_ALPHA }
    private val full = Paint(Paint.FILTER_BITMAP_FLAG)
    private val lassoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * resources.displayMetrics.density
        color = Color.WHITE
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(18f, 10f), 0f)
    }
    private val brushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
        color = Color.WHITE
    }

    private val lassoScreen = Path()
    private val lassoPoints = ArrayList<Float>()
    private var brushAt: FloatArray? = null
    private var lastDab: FloatArray? = null
    private var drawing = false
    private var pinching = false

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val now = currentZoom()
            val factor = (now * d.scaleFactor).coerceIn(1f, MAX_ZOOM) / now
            zoom.postScale(factor, factor, d.focusX, d.focusY)
            invalidate()
            return true
        }
    })
    private var panFrom: FloatArray? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val scale = min(w.toFloat() / picture.width, h.toFloat() / picture.height)
        base.setScale(scale, scale)
        base.postTranslate((w - picture.width * scale) / 2f, (h - picture.height * scale) / 2f)
        zoom.reset()
    }

    init {
        background = Checkers((CHECK_DP * resources.displayMetrics.density).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        if (keptVersion != session.version) refreshKept()
        toView.set(base)
        toView.postConcat(zoom)
        canvas.drawBitmap(picture, toView, faint)
        canvas.drawBitmap(kept, toView, full)
        if (tool == CutTool.LASSO && !lassoScreen.isEmpty) canvas.drawPath(lassoScreen, lassoPaint)
        brushAt?.let { canvas.drawCircle(it[0], it[1], brushRadius, brushPaint) }
    }

    /** Copies the kept pixels into [kept]; the cut ones become see-through. */
    private fun refreshKept() {
        val w = picture.width
        val out = IntArray(pixels.size)
        val bits = session.mask.bits
        for (i in pixels.indices) if (bits[i] != CutMask.CUT) out[i] = pixels[i]
        kept.setPixels(out, 0, w, 0, 0, w, picture.height)
        keptVersion = session.version
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        if (e.pointerCount > 1 || pinching) return pinchOrPan(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> start(e.x, e.y)
            MotionEvent.ACTION_MOVE -> move(e.x, e.y)
            MotionEvent.ACTION_UP -> finish(e.x, e.y)
            MotionEvent.ACTION_CANCEL -> cancel()
        }
        return true
    }

    /** A second finger stops what the first was doing and moves or zooms the picture instead. */
    private fun pinchOrPan(e: MotionEvent): Boolean {
        if (!pinching) {
            cancel()
            pinching = true
        }
        val cx = (0 until e.pointerCount).map { e.getX(it) }.average().toFloat()
        val cy = (0 until e.pointerCount).map { e.getY(it) }.average().toFloat()
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> panFrom?.let { zoom.postTranslate(cx - it[0], cy - it[1]); invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { pinching = false; panFrom = null; return true }
        }
        panFrom = if (e.actionMasked == MotionEvent.ACTION_POINTER_UP) null else floatArrayOf(cx, cy)
        return true
    }

    private fun start(x: Float, y: Float) {
        drawing = true
        when (tool) {
            CutTool.LASSO -> {
                lassoScreen.reset()
                lassoScreen.moveTo(x, y)
                lassoPoints.clear()
                addLassoPoint(x, y)
            }
            CutTool.ERASE, CutTool.RESTORE -> {
                session.beginStroke()
                lastDab = null
                dab(x, y)
            }
            CutTool.COLOR -> Unit
        }
        invalidate()
    }

    private fun move(x: Float, y: Float) {
        if (!drawing) return
        when (tool) {
            CutTool.LASSO -> {
                lassoScreen.lineTo(x, y)
                addLassoPoint(x, y)
            }
            CutTool.ERASE, CutTool.RESTORE -> dab(x, y)
            CutTool.COLOR -> Unit
        }
        invalidate()
    }

    private fun finish(x: Float, y: Float) {
        if (!drawing) return
        drawing = false
        when (tool) {
            CutTool.LASSO -> {
                addLassoPoint(x, y)
                session.lasso(lassoPoints.toFloatArray())
                lassoScreen.reset()
            }
            CutTool.ERASE, CutTool.RESTORE -> {
                dab(x, y)
                session.endStroke()
                brushAt = null
            }
            CutTool.COLOR -> {
                val p = toPictureXY(x, y)
                session.removeColor(p[0].toInt(), p[1].toInt(), COLOR_TOLERANCE)
            }
        }
        onChanged()
        invalidate()
    }

    private fun cancel() {
        if (!drawing) return
        drawing = false
        lassoScreen.reset()
        if (tool == CutTool.ERASE || tool == CutTool.RESTORE) {
            session.endStroke()
            onChanged()
        }
        brushAt = null
        invalidate()
    }

    private fun addLassoPoint(x: Float, y: Float) {
        val p = toPictureXY(x, y)
        lassoPoints.add(p[0])
        lassoPoints.add(p[1])
    }

    /** Brushes from the last dab to ([x], [y]) in steps, so a quick swipe leaves no gaps. */
    private fun dab(x: Float, y: Float) {
        brushAt = floatArrayOf(x, y)
        val radius = brushRadius / (scaleOnScreen())
        val keep = tool == CutTool.RESTORE
        val to = toPictureXY(x, y)
        val from = lastDab ?: to
        val steps = max(1, (hypot(to[0] - from[0], to[1] - from[1]) / max(1f, radius / 2f)).toInt())
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            session.brush(from[0] + (to[0] - from[0]) * t, from[1] + (to[1] - from[1]) * t, radius, keep)
        }
        lastDab = to
    }

    private fun toPictureXY(x: Float, y: Float): FloatArray {
        toView.set(base)
        toView.postConcat(zoom)
        toView.invert(toPicture)
        return floatArrayOf(x, y).also { toPicture.mapPoints(it) }
    }

    private fun scaleOnScreen(): Float {
        val v = FloatArray(9)
        toView.set(base)
        toView.postConcat(zoom)
        toView.getValues(v)
        return v[Matrix.MSCALE_X]
    }

    private fun currentZoom(): Float = FloatArray(9).also { zoom.getValues(it) }[Matrix.MSCALE_X]

    companion object {
        /** How faint the cut parts are drawn (0..255). */
        private const val FAINT_ALPHA = 70
        private const val CHECK_DP = 12
        private const val MAX_ZOOM = 8f
        /** How close a colour must be to the tapped one to go with it (per channel, 0..255). */
        const val COLOR_TOLERANCE = 40
    }
}
