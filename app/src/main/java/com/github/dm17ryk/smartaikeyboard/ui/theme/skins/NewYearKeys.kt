package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where the New Year pictures go on a key (#535): its outline's box, and the badge on a special key. */
internal object NewYearGeometry {
    /** The box of [outline] round the key's [face] (a circle's or a rounded rectangle's), its corners [cornerRatio] of its shorter side. */
    fun box(outline: KeyOutline, face: RectF, cornerRatio: Float): OutlineShape.RoundBox =
        OutlineGeometry.shape(outline, face.left, face.top, face.right, face.bottom, cornerRatio, 0) as? OutlineShape.RoundBox
            ?: OutlineShape.RoundBox(face.left, face.top, face.right, face.bottom, 0f, 0f)

    /**
     * The badge of a special key in [box], written to [out] as x, y and radius: on the rim of a round key, up
     * and to the right of its middle; in the top right corner of a rounded one. Its radius follows the key's
     * shorter side, with a least size for small keys (a low keyboard) that a narrow key (the symbols page's 123)
     * caps by its width.
     */
    fun badge(box: OutlineShape.RoundBox, density: Float, out: FloatArray) {
        val w = box.right - box.left
        val h = box.bottom - box.top
        val m = min(w, h)
        val cx = (box.left + box.right) / 2f
        val cy = (box.top + box.bottom) / 2f
        val r = max(m * BADGE_SHARE, min(BADGE_MIN_DP * density, w * BADGE_MOST))
        val round = box.rx >= w / 2f - 1f && box.ry >= h / 2f - 1f && abs(w - h) < 2f
        if (round) {
            out[0] = cx + m / 2f * BADGE_ON_RIM
            out[1] = cy - m / 2f * BADGE_ON_RIM
        } else {
            out[0] = box.right - r * BADGE_IN_CORNER
            out[1] = box.top + r * BADGE_IN_CORNER
        }
        out[2] = r
    }

    /** A badge's radius as a share of the key's shorter side, its least radius, and the most that least may take of the key's width. */
    private const val BADGE_SHARE = 0.21f
    private const val BADGE_MIN_DP = 7.5f
    private const val BADGE_MOST = 0.26f
    /** How far out a round key's badge is, as a share of its radius on each axis. */
    private const val BADGE_ON_RIM = 0.62f
    /** How far in from the corner a rounded key's badge is, in badge radii. */
    private const val BADGE_IN_CORNER = 1.05f
}

/**
 * Where a key's legends are, in its bounds (#535), as its keycap asks for them on every draw: the [top] of its
 * label or icon, which a New Year skin's snow stays above, and its corner hint's box ([hintLeft], [hintTop],
 * [hintRight]), which the snow keeps clear of. NaN where there is none. One per keycap, filled again each draw.
 */
class NewYearLegends {
    var top = Float.NaN
        private set
    var hintLeft = Float.NaN
        private set
    var hintTop = Float.NaN
        private set
    var hintRight = Float.NaN
        private set

    fun clear() {
        top = Float.NaN; hintLeft = Float.NaN; hintTop = Float.NaN; hintRight = Float.NaN
    }

    /** A legend whose top is [t]: the highest counts. */
    fun takeTop(t: Float) {
        if (!t.isNaN() && (top.isNaN() || t < top)) top = t
    }

    /** The corner hint, from [l] to [r], its ink from [t] down. */
    fun takeHint(l: Float, t: Float, r: Float) {
        if (t.isNaN()) return
        hintLeft = l; hintTop = t; hintRight = r
    }
}

/**
 * A New Year skin's pictures on one keycap of [role] (#535), drawn over the cap: snow lying on its top (the
 * snowy caps) and, on a special key ([NewYearDecor.PICTURED]), its picture: a star (Shift), a snowman (Delete),
 * a bell (the 123 key), a clock at midnight (emoji) or a gift box (Enter). The key's own icon or text is then
 * hidden; [NewYearOverlay] shows it as a badge.
 *
 * Laid out once for the face's size and kept (the snow for its depth and where the legends are, the picture
 * recorded once), then drawn where the face is: a press, a light passing over the key, redraws nothing new.
 */
internal class NewYearKeyPainter(
    private val decor: NewYearDecor,
    private val role: KeyRole,
    /** The outline the pictures follow on this key. */
    val outline: KeyOutline,
    private val density: Float,
) {
    private val art = NewYearArt(decor.colors, density)

    /** Whether the key shows a picture instead of its icon or text. */
    val pictured: Boolean = role in NewYearDecor.PICTURED

    /** The face's size and corner the layout below is for, and its outline's box there, from 0, 0. */
    private var faceW = -1f
    private var faceH = -1f
    private var faceCorner = -1f
    private var box = OutlineShape.RoundBox(0f, 0f, 0f, 0f, 0f, 0f)
    private val local = RectF()

    private var snow: NewYearArt.Snow? = null
    /** What [snow] was laid out for, in 1/4 px: depth, the hint's box kept clear (left, top, right), seed, the drips' reach. */
    private val snowFor = IntArray(6)
    private val wantFor = IntArray(6)
    private val keepOut = RectF()

    private var picture: Picture? = null
    private var pictureSize = 0f

    /** The snow as last drawn, for tests: its path in the box's coordinates and where the box was in the key. */
    internal class SnowDrawn {
        var snow: NewYearArt.Snow? = null
        var dx = 0f
        var dy = 0f
    }

    private val lastSnow = SnowDrawn()
    internal val snowDrawn: SnowDrawn? get() = lastSnow.takeIf { it.snow != null }

    /**
     * Draws the pictures on [face] (as it is now, a press included), its corners [cornerRatio] of its shorter
     * side. [legends] says where the key's legends are, in the same coordinates (see [NewYearLegends]): the snow
     * stays above the label and clear of the corner hint. [seed] makes the key's drift its own. The picture is
     * drawn when [withPicture] says so too.
     */
    fun draw(canvas: Canvas, face: RectF, cornerRatio: Float, legends: NewYearLegends, seed: Int, withPicture: Boolean = true) {
        layout(face.width(), face.height(), cornerRatio)
        val dx = face.left + box.left
        val dy = face.top + box.top
        if (!decor.ornaments) snow(canvas, legends, dx, dy, seed)
        if (pictured && withPicture) picture(canvas, face)
    }

    private fun layout(w: Float, h: Float, cornerRatio: Float) {
        if (w == faceW && h == faceH && cornerRatio == faceCorner) return
        faceW = w; faceH = h; faceCorner = cornerRatio
        local.set(0f, 0f, w, h)
        box = NewYearGeometry.box(outline, local, cornerRatio)
        snow = null
        picture = null
    }

    /** Snow on the box at [dx], [dy] in the key. */
    private fun snow(canvas: Canvas, legends: NewYearLegends, dx: Float, dy: Float, seed: Int) {
        val w = box.right - box.left
        val h = box.bottom - box.top
        val gap = LEGEND_GAP_DP * density
        val top = legends.top - dy
        // No deeper than the room above the label leaves: on a short key, or under a tall legend, little or none.
        val room = if (top.isNaN()) h * NO_LEGEND_ROOM else top - gap
        val depth = min(h * SNOW_DEPTH, room).coerceAtLeast(0f)
        val hinted = !legends.hintTop.isNaN()
        if (hinted) {
            keepOut.set(legends.hintLeft - dx - gap, legends.hintTop - dy - gap, legends.hintRight - dx + gap, h)
            // A hint near a side keeps the snow off that side's corner too.
            if (w - keepOut.right < box.rx) keepOut.right = w + density
            if (keepOut.left < box.rx) keepOut.left = -density
        }
        // Its drips stop above the label too; with no label they run as they fall.
        val reach = if (top.isNaN()) Float.MAX_VALUE else room
        wantFor[0] = quarter(depth)
        wantFor[1] = if (hinted) quarter(keepOut.left) else Int.MIN_VALUE
        wantFor[2] = if (hinted) quarter(keepOut.top) else Int.MIN_VALUE
        wantFor[3] = if (hinted) quarter(keepOut.right) else Int.MIN_VALUE
        wantFor[4] = seed
        wantFor[5] = if (top.isNaN()) Int.MIN_VALUE else quarter(reach)
        val s = snow?.takeIf { wantFor.contentEquals(snowFor) }
            ?: art.snowCap(w, h, box.rx, depth, seed, if (hinted) keepOut else null, reach).also {
                snow = it
                wantFor.copyInto(snowFor)
            }
        canvas.save()
        canvas.translate(dx, dy)
        art.drawSnow(canvas, s)
        canvas.restore()
        lastSnow.snow = s
        lastSnow.dx = dx
        lastSnow.dy = dy
    }

    private fun quarter(v: Float) = (v * 4f).roundToInt()

    private fun picture(canvas: Canvas, face: RectF) {
        val b = box
        val w = b.right - b.left
        val h = b.bottom - b.top
        val m = min(w, h)
        val s = m * PICTURE_SHARE
        val x = (b.left + b.right) / 2f - s * 0.06f
        // On a snowy cap the picture sits a little lower, under the snow; on a key taller than wide (the symbols
        // page's 123), lower again, clear of the badge in its corner.
        val y = (b.top + b.bottom) / 2f + s * 0.07f + (if (decor.ornaments) 0f else m * 0.05f) + max(0f, h - w) * TALL_DROP
        val pic = picture?.takeIf { pictureSize == s } ?: record(s).also { picture = it; pictureSize = s }
        canvas.save()
        canvas.translate(face.left + x - s, face.top + y - s)
        canvas.drawPicture(pic)
        canvas.restore()
    }

    /** The picture [s] across, recorded once round the middle of a 2[s] x 2[s] square. */
    private fun record(s: Float): Picture {
        val side = ceil(2f * s).toInt().coerceAtLeast(1)
        return Picture().also { p ->
            val c = p.beginRecording(side, side)
            when (role) {
                KeyRole.SHIFT -> art.star(c, s, s, s * 1.05f)
                KeyRole.DELETE -> art.snowman(c, s, s, s * 1.08f)
                KeyRole.ENTER -> art.gift(c, s, s, s)
                KeyRole.MODE -> art.bell(c, s, s, s)
                KeyRole.EMOJI -> art.clock(c, s, s, s)
                else -> Unit
            }
            p.endRecording()
        }
    }

    private companion object {
        /** The snow's depth as a share of the box's height, at most. */
        const val SNOW_DEPTH = 0.22f
        /** The room a key without a legend leaves the snow, as a share of its height. */
        const val NO_LEGEND_ROOM = 0.3f
        /** Room kept between the snow and a legend. */
        const val LEGEND_GAP_DP = 2f
        /** A picture's size as a share of the key's shorter side. */
        const val PICTURE_SHARE = 0.62f
        /** How much lower the picture sits on a key taller than wide, as a share of the difference. */
        const val TALL_DROP = 0.3f
    }
}

/**
 * A New Year skin's pictures over all the keys of [keys] (#535), in the keys' overlay (under the lens, #401):
 * along every row a garland of small glowing lights on a wire, hooked on each glass ornament's metal cap (or just
 * over each snowy key) and sagging between the keys, and on each special key its function as a small badge,
 * over the lights, so none hides it. The keys are found as the views whose background is a [KeycapDrawable] of
 * the skin, in the rows (the children of [keys]), again only when they move or change; the garland is drawn into
 * an image once for where they are, then again only then. The badges show each key's icon as it is now (Shift's
 * changes) and sink with its face, so they are drawn on every draw: the keyboard redraws this when a key's icon
 * changes or a pictured key goes down. Nothing is drawn while [paused] says so (the keys' entrance: they come
 * in one by one, faded and scaled). [outline] and [cornerRatio] are the keys'; [typeface] gives the legend font,
 * for the 123 key's badge.
 *
 * Kept for the next page of keys while the skin's pictures stay the same ([drawsFor]): its image is drawn again,
 * not made again.
 */
class NewYearOverlay(
    private val decor: NewYearDecor,
    private val outline: KeyOutline,
    private val cornerRatio: Float,
    private val density: Float,
    private val keys: ViewGroup,
    private val typeface: () -> Typeface,
    private val paused: () -> Boolean = { false },
) : Drawable() {
    private val art = NewYearArt(decor.colors, density)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var image: Bitmap? = null

    /** A key as found: its view, keycap, role, row, its cell in [keys] and its outline's box there. */
    private class Key(val view: View, val cap: KeycapDrawable, val role: KeyRole, val row: Int, val cell: RectF, val box: OutlineShape.RoundBox)

    private val found = ArrayList<Key>()
    /** What the keys were when [found] was made ([signature]), and whether it is made, and the image drawn for it. */
    private var seen = 0L
    private var collected = false
    private var rendered = false

    /** How many times the garland was drawn into its image (a test counts them: not per frame). */
    var renders = 0
        private set

    /** How many times the keys were looked for (a test counts them: not per frame). */
    var collects = 0
        private set

    /** A badge's own copy of its key's icon: the icon [src] it copies, and the [copy] (null: none to be had). */
    private class BadgeIcon(val src: Drawable, val copy: Drawable?)

    /**
     * The badges' copies, one per key that shows a badge with an icon: replaced when the key's icon changes
     * (Shift's, on every change of case) and dropped when the key no longer shows one, so they never outnumber
     * the badges on screen.
     */
    private val copies = HashMap<View, BadgeIcon>()
    /** The keys given a badge icon on this draw, the ones [copies] keeps. */
    private val badged = HashSet<View>()
    private val badgeAt = FloatArray(3)

    /** How many icon copies the badges keep (a test checks they stay as many as the badges). */
    val badgeIcons: Int get() = copies.size

    /** The keys' size: this drawable covers them, for the overlay's invalidation. */
    private val follow = View.OnLayoutChangeListener { _, l, t, r, b, _, _, _, _ -> setBounds(0, 0, r - l, b - t) }

    init {
        setBounds(0, 0, keys.width, keys.height)
        keys.addOnLayoutChangeListener(follow)
    }

    /** Whether this draws [decor]'s pictures on keys of [outline] and [cornerRatio] at [density]: it may stay for new keys. */
    fun drawsFor(decor: NewYearDecor, outline: KeyOutline, cornerRatio: Float, density: Float): Boolean =
        decor == this.decor && outline == this.outline && cornerRatio == this.cornerRatio && density == this.density

    /** New keys were built: looked for again on the next draw. */
    fun keysChanged() {
        collected = false
        invalidateSelf()
    }

    /** Lets go of [keys] and the image: another overlay, or none, takes this one's place. */
    fun release() {
        keys.removeOnLayoutChangeListener(follow)
        image = null
        found.clear()
        copies.clear()
        collected = false
    }

    override fun draw(canvas: Canvas) {
        // The keys come in one by one during the entrance (#49): the lights and badges come when it ends.
        if (paused()) return
        val w = keys.width
        val h = keys.height
        if (w <= 0 || h <= 0) return
        val sig = signature()
        if (!collected || sig != seen) {
            collect()
            seen = sig
            collected = true
            rendered = false
        }
        if (found.isEmpty()) return
        if (!rendered || image?.width != w || image?.height != h) {
            image = render(w, h)
            rendered = true
        }
        image?.let { canvas.drawBitmap(it, 0f, 0f, paint) }
        // The badges last: no light hides a key's function.
        badged.clear()
        for (k in found) {
            if (!k.cap.showsPicture) continue
            NewYearGeometry.badge(k.box, density, badgeAt)
            val src = (k.view as? ImageView)?.drawable
            val icon = src?.let { iconFor(k.view, it) }
            val text = if (src == null) (k.view as? TextView)?.text?.toString() else null
            // The badge sinks with the key's face as it goes down.
            art.badge(canvas, badgeAt[0], badgeAt[1] + k.cap.pressTravel(), badgeAt[2], icon, text, typeface())
        }
        // Keys gone, or no longer showing an icon badge, leave no copy behind.
        if (copies.size > badged.size) copies.keys.retainAll(badged)
    }

    /** The badge copy of [view]'s icon [src]: the one kept for it while its icon stays [src], else a new one. */
    private fun iconFor(view: View, src: Drawable): Drawable? {
        badged += view
        copies[view]?.takeIf { it.src === src }?.let { return it.copy }
        return copyOf(src).also { copies[view] = BadgeIcon(src, it) }
    }

    /**
     * A badge's own copy of a key's icon [src]: the badge tints it, sizes it and draws it opaque, which must
     * never touch the key's icon (hidden under the picture). A wrapper with no copy of its own (a larger
     * keyboard's scaled icon) is copied through the icon it wraps. Null when there is no copy to be had: the
     * badge then shows no icon rather than the key's own.
     */
    private fun copyOf(src: Drawable): Drawable? {
        var d: Drawable = src
        while (d.constantState == null) d = (d as? DrawableWrapper)?.drawable ?: return null
        return d.constantState?.newDrawable()?.mutate()
    }

    /**
     * What the keys are now, as one number: each key's keycap, place and size, and the rows shown. Walks the
     * views without making anything, so a draw that finds them as they were costs no more than that.
     */
    private fun signature(): Long {
        var s = keys.width * 31L + keys.height
        for (i in 0 until keys.childCount) {
            val row = keys.getChildAt(i)
            if (row !is LinearLayout) continue
            s = s * 31 + if (row.visibility == View.VISIBLE) sign(row, row.left + row.translationX, row.top + row.translationY) else HIDDEN_ROW
        }
        return s
    }

    private fun sign(v: View, x: Float, y: Float): Long {
        var s = 0L
        val cap = v.background as? KeycapDrawable
        if (cap?.newYearRole != null) {
            s = System.identityHashCode(cap).toLong()
            s = s * 31 + x.toRawBits()
            s = s * 31 + y.toRawBits()
            s = s * 31 + v.width
            s = s * 31 + v.height
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) {
            val c = v.getChildAt(i)
            if (c.visibility == View.VISIBLE) s = s * 31 + sign(c, x + c.left + c.translationX, y + c.top + c.translationY)
        }
        return s
    }

    /** Every keycap of the skin in the rows of [keys] (its [LinearLayout] children, counted from 0), with its row. */
    private fun collect() {
        collects++
        found.clear()
        var r = 0
        for (i in 0 until keys.childCount) {
            val row = keys.getChildAt(i)
            if (row !is LinearLayout) continue
            if (row.visibility == View.VISIBLE) collect(row, r, row.left + row.translationX, row.top + row.translationY)
            r++
        }
    }

    private fun collect(v: View, row: Int, x: Float, y: Float) {
        val cap = v.background as? KeycapDrawable
        val role = cap?.newYearRole
        if (cap != null && role != null && v.width > 0 && v.height > 0) {
            val cell = RectF(x, y, x + v.width, y + v.height)
            val face = RectF().also { cap.restingFaceIn(v.width, v.height, it) }
            face.offset(cell.left, cell.top)
            found += Key(v, cap, role, row, cell, NewYearGeometry.box(cap.newYearOutline ?: outline, face, cornerRatio))
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) {
            val c = v.getChildAt(i)
            if (c.visibility == View.VISIBLE) collect(c, row, x + c.left + c.translationX, y + c.top + c.translationY)
        }
    }

    private fun render(w: Int, h: Int): Bitmap {
        renders++
        // The same image is drawn again for the next keys of the same size: no new one each time.
        val bmp = image?.takeIf { it.width == w && it.height == h }?.also { it.eraseColor(0) }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bulbs = mutableListOf<NewYearArt.Bulb>()
        val rings = mutableListOf<Pair<RectF, Float>>()
        found.groupBy { it.row }.toSortedMap().forEach { (r, row) -> garland(c, row.sortedBy { it.cell.left }, r, bulbs, rings) }
        rings.forEach { (orb, wireY) -> art.ornamentCap(c, orb, wireY) }
        art.bulbs(c, bulbs, decor.bulbDp)
        return bmp
    }

    /**
     * The garland along row [r]: hooked on each ornament's ring (or just over each key's top), sagging between
     * the keys with a bulb at every low point, from beyond the left edge to beyond the right.
     */
    private fun garland(c: Canvas, row: List<Key>, r: Int, bulbs: MutableList<NewYearArt.Bulb>, rings: MutableList<Pair<RectF, Float>>) {
        val hooks = mutableListOf<FloatArray>()
        val orbs = mutableListOf<RectF>()
        // Wide keys (the space bar): the bulbs over them hang no lower than just above them.
        val wide = mutableListOf<RectF>()
        val step = row.minOf { it.cell.width() }.coerceAtLeast(1f)
        val d = density
        row.forEach { k ->
            val box = k.box
            val w = box.right - box.left
            val h = box.bottom - box.top
            val isWide = w > h * WIDE
            if (isWide) wide += RectF(box.left, box.top, box.right, box.bottom)
            val y = if (decor.ornaments) {
                if (isWide) box.top - h * 0.12f else {
                    orbs += RectF(box.left, box.top, box.right, box.bottom)
                    // Through the top of the ornament's ring (see NewYearArt.ornamentCap).
                    box.top - w / 2f * 0.27f
                }
            } else box.top - min(h * 0.1f, 3.5f * d) * 1.6f - 1f * d
            val parts = max(1, (w / step).toInt())
            for (i in 0 until parts) hooks += floatArrayOf(box.left + w * (i + 0.5f) / parts, y)
        }
        val y0 = hooks.minOf { it[1] }
        hooks.forEach { it[1] = y0 }
        orbs.forEach { rings += it to y0 }
        val pitch = (hooks.last()[0] - hooks.first()[0]) / max(1, hooks.size - 1)
        hooks.add(0, floatArrayOf(hooks.first()[0] - pitch, y0))
        hooks.add(floatArrayOf(hooks.last()[0] + pitch, y0))
        val sag = if (decor.ornaments) pitch * 0.28f else min(pitch * 0.12f, 4f * d)
        val bulbH = decor.bulbDp * d
        art.wire(c, hooks, { x ->
            val under = wide.firstOrNull { x in it.left..it.right }
            if (under == null) sag else (under.top - y0 - bulbH * 1.1f).coerceIn(0f, sag)
        }, r, bulbs)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** A key this many times as wide as tall is a wide one (the space bar): no ornament cap, the wire over it. */
        private const val WIDE = 1.2f
        private const val HIDDEN_ROW = 7L

        /** The New Year pictures over the keys in [keys], when a New Year skin draws them there. */
        fun of(keys: View): NewYearOverlay? = keys.getTag(R.id.new_year_overlay) as? NewYearOverlay
    }
}
