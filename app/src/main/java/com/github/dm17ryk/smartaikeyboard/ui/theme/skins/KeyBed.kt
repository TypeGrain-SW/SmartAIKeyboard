package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import kotlin.math.min

/**
 * What a deck shows under each of its keys (#479, #124), where the keys are: a light that spills past the
 * key onto the deck and the keys round it (and shows through a clear cap), and the switch seen through a
 * clear cap. Sizes are in dp, from the key's face at rest.
 *
 * The light is the face's own rounded outline, or an [oval] when set, from [top] of the way down the face
 * (0 its top edge, 1 its bottom edge) to [belowDp] under the face, [sideDp] past its sides (less than 0 keeps
 * inside them), blurred [blurDp] (a Gaussian's spread). [core] (ARGB, 0 for none) is a brighter round spot in
 * its middle, [coreDp] across its radius: a lamp's hot spot.
 *
 * [switchInk] (ARGB, 0 for none) draws the outline of a switch under the middle of each key, [switchDp] its
 * half-width and [switchDropDp] how far below the key's middle.
 *
 * [stem] (0 for none) stands each key on a short metal stem of that color (#613), [stemDp] wide, showing
 * [stemBelowDp] under the face, on a round foot with its shadow; a wide key (the space bar) stands on two.
 *
 * [straps] (null for none) runs webbing across the deck between the rows, under everything else here (#609).
 */
data class KeyBed(
    val light: Int = 0,
    val blurDp: Float = 4f,
    val oval: Boolean = false,
    val top: Float = 0f,
    val sideDp: Float = 0f,
    val belowDp: Float = 0f,
    val core: Int = 0,
    val coreDp: Float = 5f,
    val switchInk: Int = 0,
    val switchDp: Float = 7f,
    val switchDropDp: Float = 0f,
    val stem: Int = 0,
    val stemDp: Float = 9f,
    val stemBelowDp: Float = 2f,
    /** How far right of the key the light is moved (#610): a hard printed shadow cast to one side. */
    val shiftDp: Float = 0f,
    val straps: Webbing? = null,
    /** Rails or seams along the gaps between the rows (#608), over the lights; null for none. */
    val rails: KeyRails? = null,
)

/**
 * What [deck] shows under the keys of a style with [effects]: its own [DeckLook.bed], or an empty one when a
 * halo of the keys is drawn under them ([CapEffect.Halo.under], #478); null for none.
 */
fun bedUnder(deck: DeckLook, effects: KeyEffects): KeyBed? = deck.bed ?: haloBed(effects)

/** An empty bed, only for the halos of keys with [effects] drawn under them ([CapEffect.Halo.under]); null for none. */
fun haloBed(effects: KeyEffects): KeyBed? = KeyBed().takeIf { effects.caps.any { it is CapEffect.Halo && it.under } }

/** This deck with [bed] under the keys in [keys] (see [KeyBedDrawable]); the deck alone without one. */
fun Drawable.withBed(bed: KeyBed?, keys: ViewGroup, density: Float, corner: Float): Drawable =
    bed?.let { KeyBedDrawable(this, it, keys, density, corner) } ?: this

/**
 * The deck ([deck], the skin's [DeckDrawable]) with its [bed] under every key of [keys] (#479, #124): the keys are
 * found as the views in [keys] whose background is a [KeycapDrawable], and the bed is drawn once into an
 * image for where they are, then again only when they move. [corner] is the keys' corner as a share of
 * their shorter side.
 */
class KeyBedDrawable(
    private val deck: Drawable,
    private val bed: KeyBed,
    private val keys: ViewGroup,
    private val density: Float,
    private val corner: Float,
) : Drawable(), Drawable.Callback {
    // A background that redraws itself (a picture that loads later) redraws the whole.
    init { deck.callback = this }

    override fun invalidateDrawable(who: Drawable) = invalidateSelf()
    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = scheduleSelf(what, `when`)
    override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var image: Bitmap? = null
    /** The keys found on this draw (left, top, right, bottom of each, in [keys]) and their keycaps. */
    private var where = FloatArray(INITIAL_KEYS * 4)
    private val caps = ArrayList<KeycapDrawable>()
    /** The keys the image was drawn for, as [where]. */
    private var drawnFor = FloatArray(0)

    /** How many times the bed was drawn into its image (a test counts them: not per frame). */
    var renders = 0
        private set

    override fun onBoundsChange(bounds: Rect) {
        deck.bounds = bounds
        image = null
    }

    override fun draw(canvas: Canvas) {
        deck.draw(canvas)
        val b = bounds
        if (b.isEmpty) return
        caps.clear()
        collect(keys, 0, 0)
        if (caps.isEmpty()) return
        if (image == null || !sameKeys()) {
            image = render(b.width(), b.height())
            drawnFor = where.copyOf(caps.size * 4)
            drawnCaps.clear()
            drawnCaps.addAll(caps)
        }
        image?.let { canvas.drawBitmap(it, b.left.toFloat(), b.top.toFloat(), paint) }
    }

    /** The keycaps the image was drawn for: a new page's keys in the same places (with other halos) draw it again. */
    private val drawnCaps = ArrayList<KeycapDrawable>()

    private fun sameKeys(): Boolean {
        if (drawnFor.size != caps.size * 4) return false
        for (i in drawnFor.indices) if (drawnFor[i] != where[i]) return false
        for (i in caps.indices) if (caps[i] !== drawnCaps[i]) return false
        return true
    }

    /** Every keycap under [v], with its view's box in [keys], [dx], [dy] being [v]'s place there. */
    private fun collect(v: View, dx: Int, dy: Int) {
        val cap = v.background
        if (v !== keys && cap is KeycapDrawable && v.width > 0 && v.height > 0) {
            val i = caps.size * 4
            if (i + 4 > where.size) where = where.copyOf(where.size * 2)
            where[i] = dx.toFloat(); where[i + 1] = dy.toFloat()
            where[i + 2] = (dx + v.width).toFloat(); where[i + 3] = (dy + v.height).toFloat()
            caps += cap
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) {
            val c = v.getChildAt(i)
            if (c.visibility == View.VISIBLE) collect(c, dx + c.left, dy + c.top)
        }
    }

    private fun render(w: Int, h: Int): Bitmap {
        renders++
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val face = RectF()
        val shape = RectF()
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = bed.switchInk }
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bed.light
            maskFilter = blur(bed.blurDp)
        }
        val hot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bed.core; maskFilter = blur(bed.blurDp) }
        val box = RectF()
        bed.straps?.let { WebbingStraps.draw(c, where, caps.size, w, it, density) }
        caps.forEachIndexed { i, cap ->
            box.set(where[4 * i], where[4 * i + 1], where[4 * i + 2], where[4 * i + 3])
            // A halo of the key's own, under everything else here (#478).
            c.save()
            c.translate(box.left, box.top)
            cap.drawHaloUnder(c, box.width().toInt(), box.height().toInt())
            c.restore()
            if (bed.switchInk ushr 24 != 0) switch(c, box, stroke)
            if (bed.light ushr 24 == 0) return@forEachIndexed
            // A round key's circle, not its face's box: a tall one casts no dark tail (#612).
            cap.restingCapIn(box.width().toInt(), box.height().toInt(), face)
            face.offset(box.left, box.top)
            shape.set(
                face.left - bed.sideDp * density + bed.shiftDp * density,
                face.top + face.height() * bed.top,
                face.right + bed.sideDp * density + bed.shiftDp * density,
                face.bottom + bed.belowDp * density,
            )
            if (bed.oval) {
                c.drawOval(shape, glow)
            } else {
                val r = corner * min(face.width(), face.height())
                c.drawRoundRect(shape, r, r, glow)
            }
            if (bed.core ushr 24 != 0) c.drawCircle(shape.centerX(), shape.centerY(), bed.coreDp * density, hot)
        }
        bed.rails?.let { r ->
            val faces = caps.mapIndexed { i, cap ->
                RectF().also { f -> cap.restingFaceIn((where[4 * i + 2] - where[4 * i]).toInt(), (where[4 * i + 3] - where[4 * i + 1]).toInt(), f); f.offset(where[4 * i], where[4 * i + 1]) }
            }
            KeyRailsPainter(r, density).draw(c, faces, w)
        }
        // The stems over every key's shadow, so a row's shadow does not fall on the stems of the row above.
        if (bed.stem ushr 24 != 0) {
            val stems = KeyStems(bed, density)
            caps.forEachIndexed { i, cap ->
                box.set(where[4 * i], where[4 * i + 1], where[4 * i + 2], where[4 * i + 3])
                cap.restingFaceIn(box.width().toInt(), box.height().toInt(), face)
                face.offset(box.left, box.top)
                stems.draw(c, face)
            }
        }
        return bmp
    }

    /** A switch's outline under the middle of the key in [box]: its housing, the cross of its stem and a small light. */
    private fun switch(c: Canvas, box: RectF, stroke: Paint) {
        val k = bed.switchDp * density / SWITCH_HALF
        val cx = box.centerX()
        val cy = box.centerY() + bed.switchDropDp * density
        val half = bed.switchDp * density
        stroke.strokeWidth = SWITCH_LINE * k
        c.drawRoundRect(cx - half, cy - half, cx + half, cy + half, SWITCH_CORNER * k, SWITCH_CORNER * k, stroke)
        c.drawCircle(cx + SWITCH_LED_X * k, cy + SWITCH_LED_Y * k, SWITCH_LED_R * k, stroke)
        stroke.strokeWidth = SWITCH_CROSS_LINE * k
        val arm = SWITCH_ARM * k
        c.drawLine(cx - arm, cy, cx + arm, cy, stroke)
        c.drawLine(cx, cy - arm, cx, cy + arm, stroke)
    }

    /** A blur spreading [dp] (a Gaussian's sigma) as Android's blur radius; none for 0. */
    private fun blur(dp: Float): BlurMaskFilter? {
        val sigma = dp * density
        if (sigma <= 0.5f) return null
        return BlurMaskFilter((sigma - 0.5f) / SIGMA_PER_RADIUS, BlurMaskFilter.Blur.NORMAL)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; deck.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; deck.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE

    private companion object {
        /** Room for the keys of a page before the list grows. */
        const val INITIAL_KEYS = 48
        /** Android's blur: sigma = radius * this + 0.5. */
        const val SIGMA_PER_RADIUS = 0.57735f
        /** The switch outline, in its own units: the housing's half-width, its corner and line, the stem's arms and line, the light. */
        const val SWITCH_HALF = 22f
        const val SWITCH_CORNER = 5f
        const val SWITCH_LINE = 2f
        const val SWITCH_ARM = 8f
        const val SWITCH_CROSS_LINE = 3f
        const val SWITCH_LED_X = -26f
        const val SWITCH_LED_Y = 24f
        const val SWITCH_LED_R = 4f
    }
}

/**
 * A [KeyBed]'s stems (#613): under a key's face, a short metal stem in [KeyBed.stem], lit down its left side,
 * on a round foot with a soft shadow under it. A wide key stands on two.
 */
private class KeyStems(private val bed: KeyBed, density: Float) {
    private val width = bed.stemDp * density
    private val below = bed.stemBelowDp * density
    private val metal = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(bed.stem, Color.BLACK, SHADOW_DARK), SHADOW_ALPHA)
        maskFilter = BlurMaskFilter((below * SHADOW_BLUR).coerceAtLeast(1f), BlurMaskFilter.Blur.NORMAL)
    }
    private val colors = intArrayOf(
        ColorUtils.blendARGB(bed.stem, Color.BLACK, EDGE_DARK),
        ColorUtils.blendARGB(bed.stem, Color.WHITE, LIT),
        bed.stem,
        ColorUtils.blendARGB(bed.stem, Color.BLACK, EDGE_DARK),
    )
    private val stops = floatArrayOf(0f, 0.3f, 0.5f, 1f)
    private val oval = RectF()

    fun draw(c: Canvas, face: RectF) {
        if (face.width() > WIDE * face.height()) {
            stem(c, face.left + face.width() * WIDE_AT, face.bottom)
            stem(c, face.right - face.width() * WIDE_AT, face.bottom)
        } else {
            stem(c, face.centerX(), face.bottom)
        }
    }

    private fun stem(c: Canvas, cx: Float, bottom: Float) {
        val half = width / 2f
        oval.set(cx - width * SHADOW_WIDE, bottom + below * SHADOW_TOP, cx + width * SHADOW_WIDE, bottom + below * SHADOW_BOTTOM)
        c.drawOval(oval, shadow)
        metal.shader = LinearGradient(cx - width * FOOT_WIDE, 0f, cx + width * FOOT_WIDE, 0f, colors, stops, Shader.TileMode.CLAMP)
        c.drawRect(cx - half, bottom - below * HIDDEN, cx + half, bottom + below, metal)
        oval.set(cx - width * FOOT_WIDE, bottom + below * FOOT_TOP, cx + width * FOOT_WIDE, bottom + below * FOOT_BOTTOM)
        c.drawOval(oval, metal)
    }

    private companion object {
        /** A key this many times wider than tall stands on two stems, each this share of its width in from an end. */
        const val WIDE = 2.5f
        const val WIDE_AT = 0.22f
        /** How much of the stem is drawn up under the face, in [KeyBed.stemBelowDp]: hidden by the key. */
        const val HIDDEN = 2f
        /** The foot: half its width in stems, its top and bottom in [KeyBed.stemBelowDp] under the face. */
        const val FOOT_WIDE = 0.66f
        const val FOOT_TOP = 0.5f
        const val FOOT_BOTTOM = 1.67f
        /** The foot's shadow, likewise, blurred by a share of [KeyBed.stemBelowDp]. */
        const val SHADOW_WIDE = 0.8f
        const val SHADOW_TOP = 0.83f
        const val SHADOW_BOTTOM = 2.17f
        const val SHADOW_BLUR = 0.6f
        const val SHADOW_DARK = 0.6f
        const val SHADOW_ALPHA = 120
        /** The metal: its edges darker, its lit side lighter, by these shares. */
        const val EDGE_DARK = 0.45f
        const val LIT = 0.55f
    }
}
