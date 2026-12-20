package com.github.dm17ryk.smartaikeyboard.ui.theme.skins

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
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
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Where the New Year pictures go on a key (#535): its outline's box, and the badge on a special key. */
internal object NewYearGeometry {
    /** The box of [outline] round the key's [face] (a circle's or a rounded rectangle's), its corners [cornerRatio] of its shorter side. */
    fun box(outline: KeyOutline, face: RectF, cornerRatio: Float): OutlineShape.RoundBox =
        OutlineGeometry.shape(outline, face.left, face.top, face.right, face.bottom, cornerRatio, 0) as? OutlineShape.RoundBox
            ?: OutlineShape.RoundBox(face.left, face.top, face.right, face.bottom, 0f, 0f)

    /**
     * The badge of a special key in [box], written to [out] as x, y and radius: on the rim of a round key, up
     * and to the right of its middle; in the top right corner of a rounded one.
     */
    fun badge(box: OutlineShape.RoundBox, density: Float, out: FloatArray) {
        val w = box.right - box.left
        val h = box.bottom - box.top
        val m = min(w, h)
        val cx = (box.left + box.right) / 2f
        val cy = (box.top + box.bottom) / 2f
        val r = max(m * BADGE_SHARE, BADGE_MIN_DP * density)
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

    /** A badge's radius as a share of the key's shorter side, and its least radius. */
    private const val BADGE_SHARE = 0.21f
    private const val BADGE_MIN_DP = 7.5f
    /** How far out a round key's badge is, as a share of its radius on each axis. */
    private const val BADGE_ON_RIM = 0.62f
    /** How far in from the corner a rounded key's badge is, in badge radii. */
    private const val BADGE_IN_CORNER = 1.05f
}

/**
 * A New Year skin's pictures on one keycap of [role] (#535), drawn over the cap: snow lying on its top (the
 * snowy caps) and, on a special key ([NewYearDecor.PICTURED]), its picture: a star (Shift), a snowman (Delete),
 * a bell (the 123 key), a clock at midnight (emoji) or a gift box (Enter). The key's own icon or text is then
 * hidden; [NewYearOverlay] shows it as a badge.
 */
internal class NewYearKeyPainter(
    private val decor: NewYearDecor,
    private val role: KeyRole,
    private val outline: KeyOutline,
    private val density: Float,
) {
    private val art = NewYearArt(decor.colors, density)
    private val top = RectF()

    /** Whether the key shows a picture instead of its icon or text. */
    val pictured: Boolean = role in NewYearDecor.PICTURED

    /**
     * Draws the pictures on [face] (as it is now, a press included), its corners [cornerRatio] of its shorter
     * side. [legendTop] is the top of the key's highest legend in the same coordinates (NaN: none), which the
     * snow stays above; [seed] makes the key's drift its own. The picture is drawn when [withPicture] says so too.
     */
    fun draw(canvas: Canvas, face: RectF, cornerRatio: Float, legendTop: Float, seed: Int, withPicture: Boolean = true) {
        val box = NewYearGeometry.box(outline, face, cornerRatio)
        if (!decor.ornaments) snow(canvas, box, legendTop, seed)
        if (pictured && withPicture) picture(canvas, box)
    }

    private fun snow(canvas: Canvas, box: OutlineShape.RoundBox, legendTop: Float, seed: Int) {
        top.set(box.left, box.top, box.right, box.bottom)
        val h = top.height()
        val room = if (legendTop.isNaN()) h * NO_LEGEND_ROOM else legendTop - top.top - LEGEND_GAP_DP * density
        val depth = min(h * SNOW_DEPTH, room).coerceAtLeast(h * SNOW_MIN)
        art.snowCap(canvas, top, box.rx, depth, seed)
    }

    private fun picture(canvas: Canvas, box: OutlineShape.RoundBox) {
        val w = box.right - box.left
        val h = box.bottom - box.top
        val m = min(w, h)
        val s = m * PICTURE_SHARE
        val x = (box.left + box.right) / 2f - s * 0.06f
        // On a snowy cap the picture sits a little lower, under the snow.
        val y = (box.top + box.bottom) / 2f + s * 0.07f + if (decor.ornaments) 0f else m * 0.05f
        when (role) {
            KeyRole.SHIFT -> art.star(canvas, x, y, s * 1.05f)
            KeyRole.DELETE -> art.snowman(canvas, x, y, s * 1.08f)
            KeyRole.ENTER -> art.gift(canvas, x, y, s)
            KeyRole.MODE -> art.bell(canvas, x, y, s)
            KeyRole.EMOJI -> art.clock(canvas, x, y, s)
            else -> Unit
        }
    }

    private companion object {
        /** The snow's depth as a share of the face's height: at most, and at least (where a legend is high). */
        const val SNOW_DEPTH = 0.22f
        const val SNOW_MIN = 0.1f
        /** The room a key without a legend leaves the snow, as a share of its height. */
        const val NO_LEGEND_ROOM = 0.3f
        /** Room kept between the snow and the legend. */
        const val LEGEND_GAP_DP = 2f
        /** A picture's size as a share of the key's shorter side. */
        const val PICTURE_SHARE = 0.62f
    }
}

/**
 * A New Year skin's pictures over all the keys of [keys] (#535), its foreground: along every row a garland of
 * small glowing lights on a wire, hooked on each glass ornament's metal cap (or just over each snowy key) and
 * sagging between the keys, and on each special key its function as a small badge, over the lights, so none
 * hides it. The keys are found as the views whose background is a [KeycapDrawable] of the skin, in the rows
 * (the children of [keys]); the garland is drawn into an image once for where they are, then again only when
 * they move. The badges show each key's icon as it is now (Shift's changes), so they are drawn on every draw:
 * the keyboard redraws this when a key's icon changes. [outline] and [cornerRatio] are the keys'; [typeface]
 * gives the legend font, for the 123 key's badge.
 */
class NewYearOverlay(
    private val decor: NewYearDecor,
    private val outline: KeyOutline,
    private val cornerRatio: Float,
    private val density: Float,
    private val keys: ViewGroup,
    private val typeface: () -> Typeface,
) : Drawable() {
    private val art = NewYearArt(decor.colors, density)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var image: Bitmap? = null

    /** A key as found on a draw: its view, keycap, role, row, and its cell and face in [keys]. */
    private class Key(val view: View, val cap: KeycapDrawable, val role: KeyRole, val row: Int, val cell: RectF, val face: RectF) {
        lateinit var box: OutlineShape.RoundBox
    }

    private val found = ArrayList<Key>()
    /** The keys the image was drawn for: their keycaps and cells. */
    private val drawnCaps = ArrayList<KeycapDrawable>()
    private var drawnCells = FloatArray(0)

    /** How many times the garland was drawn into its image (a test counts them: not per frame). */
    var renders = 0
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

    override fun draw(canvas: Canvas) {
        collect()
        if (found.isEmpty()) return
        val w = keys.width
        val h = keys.height
        if (w <= 0 || h <= 0) return
        if (image == null || !sameKeys() || image?.width != w || image?.height != h) {
            image = render(w, h)
            drawnCaps.clear()
            found.mapTo(drawnCaps) { it.cap }
            drawnCells = cells()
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
            art.badge(canvas, badgeAt[0], badgeAt[1], badgeAt[2], icon, text, typeface())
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

    private fun cells(): FloatArray {
        val out = FloatArray(found.size * 4)
        found.forEachIndexed { i, k -> out[4 * i] = k.cell.left; out[4 * i + 1] = k.cell.top; out[4 * i + 2] = k.cell.right; out[4 * i + 3] = k.cell.bottom }
        return out
    }

    private fun sameKeys(): Boolean {
        if (drawnCaps.size != found.size) return false
        for (i in found.indices) if (drawnCaps[i] !== found[i].cap) return false
        return cells().contentEquals(drawnCells)
    }

    /** Every keycap of the skin in the rows of [keys] (its [LinearLayout] children, counted from 0), with its row. */
    private fun collect() {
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
            found += Key(v, cap, role, row, cell, face).also { it.box = NewYearGeometry.box(outline, face, cornerRatio) }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) {
            val c = v.getChildAt(i)
            if (c.visibility == View.VISIBLE) collect(c, row, x + c.left + c.translationX, y + c.top + c.translationY)
        }
    }

    private fun render(w: Int, h: Int): Bitmap {
        renders++
        // The same image is drawn again while the keys move (an entrance): no new one each time.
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

    private companion object {
        /** A key this many times as wide as tall is a wide one (the space bar): no ornament cap, the wire over it. */
        const val WIDE = 1.2f
    }
}
