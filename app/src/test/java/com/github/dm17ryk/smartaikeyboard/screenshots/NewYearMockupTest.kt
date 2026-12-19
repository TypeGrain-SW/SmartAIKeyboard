package com.github.dm17ryk.smartaikeyboard.screenshots

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import com.github.dm17ryk.smartaikeyboard.ui.SpaceBarView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendFont
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendWeight
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckFrame
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLayer
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckTexture
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.FrameStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyEffects
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.OutlineGeometry
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.OutlineShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.SkinFont
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Mockups of the New Year skin (#535), for the owner to pick from before it is built: the real keyboard
 * (English letters page, phone) in a prototype skin of the engine's own parts (round glass keys with gloss,
 * glint and a metal rim, or rounded keys), with the New Year pictures of [NewYearArt] drawn round and on
 * the keys: snowflakes and a fir branch on the deck, a garland of lights along the rows, an ornament's cap
 * on each round key or snow on each key, and the special keys as a star, a snowman, a gift box, a bell and a
 * clock at midnight, each keeping its function as a corner badge.
 *
 * Writes `build/newyear535/<look>.png` and `contrast.txt`: every legend's contrast measured on the drawn
 * image (the legend's own color against each pixel under it, the pictures and lights included) and every
 * badge's, all 4.5:1 or more. Not a golden test: it compares nothing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NewYearMockupTest {
    @get:Rule
    val relay = RelayShown()

    @Test fun redGold() = render(NewYearLooks.RED_GOLD)
    @Test fun silverBlue() = render(NewYearLooks.SILVER_BLUE)
    @Test fun night() = render(NewYearLooks.NIGHT)
    @Test fun redGoldSnowyCaps() = render(NewYearLooks.RED_GOLD_SNOW)
    @Test fun nightSnowyCaps() = render(NewYearLooks.NIGHT_SNOW)

    @After
    fun forgetFont() = LegendTypefaces.forget()

    private val out = File("build/newyear535").apply { mkdirs() }

    private fun render(look: NewYearLook) {
        applyScreen(Device.PHONE, Look.DARK)
        RuntimeEnvironment.setQualifiers("+en")
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.setup().get()
            putFontOnPhone(activity, look.skin)
            val keys = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            activity.setContentView(FrameLayout(activity).apply { addView(keys, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
            val style = KeyboardStyle(entrance = false, showHints = false, lighting = LightingStyle(reflections = false))
                .withSkin(look.skin).shown(systemNight = true)
            DynamicKeyboardView(activity) { }.apply {
                this.style = style
                buildInto(keys, KeyboardLoader.load(activity, LetterLayout.EN.xml))
                pauseLights()
            }
            idle()
            val d = activity.resources.displayMetrics.density
            val art = NewYearArt(look.colors, d)
            // The deck's own pictures lie under the keys: snowflakes and the fir branch.
            keys.background = LayerDrawable(arrayOf(keys.background, DeckArt(art, look, d)))
            idle()
            val found = findKeys(keys, style)
            // The special keys show their picture instead of their icon or text.
            found.filter { it.kind.special }.forEach { k -> hideLegends(k.view) }
            val clean = draw(keys)
            val legends = found.filter { !it.kind.special }.associateWith { k -> legendViews(k.view) }
            legends.values.flatten().forEach { it.hide() }
            val bare = draw(keys)
            legends.values.flatten().forEach { it.show() }

            val masks = found.associateWith { k -> legendMask(clean, bare, k.cell, legends[k].orEmpty(), keys) }
            val overlay = Overlay(art, look, d, style, found, masks)
            val final = clean.copy(Bitmap.Config.ARGB_8888, true).also { overlay.draw(Canvas(it)) }
            val probe = bare.copy(Bitmap.Config.ARGB_8888, true).also { overlay.draw(Canvas(it)) }
            save(final, File(out, "${look.file}.png"))
            report(look, found, masks, final, probe, overlay)
        }
        idle()
    }

    // ---------- the keys ----------

    private enum class Kind(val special: Boolean) { LETTER(false), PUNCT(false), SPACE(false), SHIFT(true), DELETE(true), MODE(true), EMOJI(true), ENTER(true) }

    /** A key as drawn: its view, keycap, cell and resting face in the keyboard's coordinates, row and kind. */
    private class KeyAt(val view: View, val cap: KeycapDrawable, val cell: RectF, val face: RectF, val row: Int, val kind: Kind) {
        var icon: Drawable? = null
        var text: String? = null
    }

    private fun findKeys(keys: LinearLayout, style: KeyboardStyle): List<KeyAt> {
        val found = mutableListOf<KeyAt>()
        val rows = (0 until keys.childCount).mapNotNull { keys.getChildAt(it) as? LinearLayout }
        rows.forEachIndexed { r, row ->
            val inRow = (0 until row.childCount).map { (row.getChildAt(it) as ViewGroup).getChildAt(0) }
            val icons = inRow.filterIsInstance<ImageButton>()
            val bottom = r == rows.lastIndex
            inRow.forEach { v ->
                val cap = (v.background as? KeycapDrawable) ?: ((v as? ViewGroup)?.getChildAt(0)?.background as? KeycapDrawable) ?: return@forEach
                val kind = when {
                    v is SpaceBarView -> Kind.SPACE
                    v is ImageButton -> if (bottom) (if (v === icons.first() && icons.size > 1) Kind.EMOJI else Kind.ENTER)
                        else (if (v === icons.first()) Kind.SHIFT else Kind.DELETE)
                    v is Button -> Kind.MODE
                    else -> {
                        val label = descendants(v).filterIsInstance<TextView>().firstOrNull()?.text?.toString().orEmpty()
                        if (label == "," || label == ".") Kind.PUNCT else Kind.LETTER
                    }
                }
                val cell = rectIn(v, keys)
                val face = RectF().also { cap.restingFaceIn(v.width, v.height, it) }
                face.offset(cell.left, cell.top)
                found += KeyAt(v, cap, cell, face, r, kind).apply {
                    if (v is ImageButton) icon = v.drawable
                    if (v is Button) text = v.text.toString()
                }
            }
        }
        return found
    }

    private fun rectIn(v: View, root: View): RectF {
        var x = 0f
        var y = 0f
        var at: View = v
        while (at !== root) {
            x += at.left + at.translationX
            y += at.top + at.translationY
            at = at.parent as View
        }
        return RectF(x, y, x + v.width, y + v.height)
    }

    private fun hideLegends(v: View) {
        when (v) {
            is ImageView -> v.imageAlpha = 0
            is TextView -> v.setTextColor(Color.TRANSPARENT)
        }
    }

    /** A legend of a key (a label, a hint, the space bar's name or arrows): its view and color, hidden and shown again. */
    private class Legend(val view: View, val color: Int, val what: String) {
        fun hide() { if (view is TextView) view.setTextColor(Color.TRANSPARENT) else (view as ImageView).imageAlpha = 0 }
        fun show() { if (view is TextView) view.setTextColor(color) else (view as ImageView).imageAlpha = 255 }
    }

    private fun legendViews(v: View): List<Legend> = descendants(v).mapNotNull { child ->
        when {
            child is TextView && child.visibility == View.VISIBLE && child.text.isNotEmpty() ->
                Legend(child, child.currentTextColor, if (v is SpaceBarView) "space bar name and arrows" else "key labels")
            child is ImageView && child !is ImageButton && child.drawable != null && child.visibility == View.VISIBLE ->
                child.imageTintList?.defaultColor?.let { Legend(child, it, "corner hint (microphone)") }
            else -> null
        }
    }.toList()

    /** Which pixels of a key are its legends: where the image with legends differs from the one without, and whose legend. */
    private class Mask(val pixels: IntArray, val colors: IntArray, val whats: List<String>) {
        val top: Float = if (pixels.isEmpty()) Float.NaN else pixels.minOf { it ushr 16 }.toFloat()
    }

    private fun legendMask(clean: Bitmap, bare: Bitmap, cell: RectF, legends: List<Legend>, root: View): Mask {
        val px = mutableListOf<Int>()
        val colors = mutableListOf<Int>()
        val whats = mutableListOf<String>()
        val rects = legends.map { it to rectIn(it.view, root) }.sortedBy { it.second.width() * it.second.height() }
        for (y in max(0, cell.top.toInt()) until min(clean.height, cell.bottom.toInt())) {
            for (x in max(0, cell.left.toInt()) until min(clean.width, cell.right.toInt())) {
                val a = clean.getPixel(x, y)
                val b = bare.getPixel(x, y)
                val diff = abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b))
                if (diff < LEGEND_DIFF) continue
                val owner = rects.firstOrNull { it.second.contains(x + 0.5f, y + 0.5f) }?.first ?: continue
                px += (y shl 16) or x
                colors += owner.color
                whats += owner.what
            }
        }
        return Mask(px.toIntArray(), colors.toIntArray(), whats)
    }

    private fun draw(v: View): Bitmap {
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        return bmp
    }

    private fun save(bmp: Bitmap, file: File) {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        img.setRGB(0, 0, w, h, px, 0, w)
        ImageIO.write(img, "png", file)
    }

    // ---------- the pictures over the keys ----------

    private inner class Overlay(
        private val art: NewYearArt,
        private val look: NewYearLook,
        private val d: Float,
        private val style: KeyboardStyle,
        private val keys: List<KeyAt>,
        private val masks: Map<KeyAt, Mask>,
    ) {
        /** Each badge drawn: its ground and ink, for the contrast report. */
        val badges = mutableListOf<Pair<Kind, Pair<Int, Int>>>()

        /** The key's outline as drawn: a circle (an ornament), a pill or a rounded rectangle. */
        fun outline(k: KeyAt): OutlineShape.RoundBox =
            OutlineGeometry.shape(look.skin.outline, k.face.left, k.face.top, k.face.right, k.face.bottom, style.cornerRatio, 0) as OutlineShape.RoundBox

        fun draw(c: Canvas) {
            badgeDraws.clear()
            if (!look.ornaments) keys.forEach { k -> snow(c, k) }
            keys.filter { it.kind.special }.forEach { k -> picture(c, k) }
            val bulbs = mutableListOf<NewYearArt.Bulb>()
            val rings = mutableListOf<Pair<RectF, Float>>()
            keys.groupBy { it.row }.toSortedMap().forEach { (r, row) -> garland(c, row.sortedBy { it.cell.left }, r, bulbs, rings) }
            rings.forEach { (orb, wireY) -> art.ornamentCap(c, orb, wireY) }
            art.bulbs(c, bulbs, look.bulbDp)
            // The badges last: no light hides a key's function.
            badgeDraws.forEach { it(c) }
        }

        private val badgeDraws = mutableListOf<(Canvas) -> Unit>()

        private fun snow(c: Canvas, k: KeyAt) {
            val box = outline(k)
            val f = RectF(box.left, box.top, box.right, box.bottom)
            val legendTop = masks[k]?.top ?: Float.NaN
            val room = if (legendTop.isNaN()) f.height() * 0.3f else legendTop - f.top - 2f * d
            val depth = min(f.height() * 0.22f, room).coerceAtLeast(f.height() * 0.1f)
            art.snowCap(c, f, box.rx, depth, k.cell.left.toInt() * 31 + k.row)
        }

        private fun picture(c: Canvas, k: KeyAt) {
            val box = outline(k)
            val w = box.right - box.left
            val h = box.bottom - box.top
            val m = min(w, h)
            val cx = (box.left + box.right) / 2f
            val cy = (box.top + box.bottom) / 2f
            val s = m * 0.62f
            val px = cx - s * 0.06f
            val py = cy + s * 0.07f + if (look.ornaments) 0f else m * 0.05f
            when (k.kind) {
                Kind.SHIFT -> art.star(c, px, py, s * 1.05f)
                Kind.DELETE -> art.snowman(c, px, py, s * 1.08f)
                Kind.ENTER -> art.gift(c, px, py, s)
                Kind.MODE -> art.bell(c, px, py, s)
                Kind.EMOJI -> art.clock(c, px, py, s)
                else -> Unit
            }
            val r = max(m * 0.21f, 7.5f * d)
            val round = box.rx >= w / 2f - 1f && box.ry >= h / 2f - 1f && abs(w - h) < 2f
            val bx: Float
            val by: Float
            if (round) {
                bx = cx + m / 2f * 0.62f
                by = cy - m / 2f * 0.62f
            } else {
                bx = box.right - r * 1.05f
                by = box.top + r * 1.05f
            }
            val face = LegendTypefaces.get(k.view.context, style.font, style.legendWeight, style.legendItalic)
            badgeDraws += { canvas -> art.badge(canvas, bx, by, r, k.icon, k.text, face) }
            badges += k.kind to (look.colors.badgeGround to look.colors.badgeInk)
        }

        /**
         * The garland along row [r]: hooked on each ornament's ring (or just over each key's top), sagging
         * between the keys with a bulb at every low point, from beyond the left edge to beyond the right.
         */
        private fun garland(c: Canvas, row: List<KeyAt>, r: Int, bulbs: MutableList<NewYearArt.Bulb>, rings: MutableList<Pair<RectF, Float>>) {
            val hooks = mutableListOf<FloatArray>()
            val orbs = mutableListOf<RectF>()
            /** Wide keys (the space bar): the bulbs over them hang no lower than just above them. */
            val wide = mutableListOf<RectF>()
            val step = row.minOf { it.cell.width() }.coerceAtLeast(1f)
            row.forEach { k ->
                val box = outline(k)
                val w = box.right - box.left
                val h = box.bottom - box.top
                if (w > h * 1.2f) wide += RectF(box.left, box.top, box.right, box.bottom)
                val y = if (look.ornaments) {
                    if (w > h * 1.2f) box.top - h * 0.12f else {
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
            val sag = if (look.ornaments) pitch * 0.28f else min(pitch * 0.12f, 4f * d)
            val bulbH = look.bulbDp * d
            art.wire(c, hooks, { x ->
                val under = wide.firstOrNull { x in it.left..it.right }
                if (under == null) sag else (under.top - y0 - bulbH * 1.1f).coerceIn(0f, sag)
            }, r, bulbs)
        }
    }

    // ---------- contrast ----------

    private fun report(look: NewYearLook, keys: List<KeyAt>, masks: Map<KeyAt, Mask>, final: Bitmap, probe: Bitmap, overlay: Overlay) {
        val lines = mutableListOf("== ${look.file}")
        val worst = sortedMapOf<String, Pair<Double, String>>()
        var covered = 0
        keys.filter { !it.kind.special }.forEach { k ->
            val m = masks[k] ?: return@forEach
            for (i in m.pixels.indices) {
                val x = m.pixels[i] and 0xFFFF
                val y = m.pixels[i] ushr 16
                val under = probe.getPixel(x, y)
                if (final.getPixel(x, y) == under) covered++
                val c = contrast(m.colors[i], under)
                if (c < (worst[m.whats[i]]?.first ?: Double.MAX_VALUE)) worst[m.whats[i]] = c to "${k.kind} row ${k.row} at x=${k.cell.left.toInt()}"
            }
        }
        // Each legend's color against every pixel under it, in the drawn image (gloss, glint, snow and lights included).
        worst.forEach { (what, w) -> lines += "%s: lowest %.2f:1 (%s)".format(what, w.first, w.second) }
        lines += "legend pixels covered by pictures: $covered"
        overlay.badges.distinct().forEach { (kind, colors) -> lines += "badge $kind: %.2f:1".format(contrast(colors.second, colors.first)) }
        File(out, "contrast.txt").appendText(lines.joinToString("\n", postfix = "\n"))
    }

    /** WCAG contrast of [fg] (opaque) against [bg]. */
    private fun contrast(fg: Int, bg: Int): Double {
        val a = ColorUtils.calculateLuminance(fg or 0xFF000000.toInt())
        val b = ColorUtils.calculateLuminance(bg or 0xFF000000.toInt())
        return (max(a, b) + 0.05) / (min(a, b) + 0.05)
    }

    private fun putFontOnPhone(context: Context, skin: Skin) {
        val font = skin.font.font
        if (!font.downloadable) return
        val copy = javaClass.classLoader?.getResourceAsStream("skin_fonts/${font.name.lowercase(java.util.Locale.ROOT)}.ttf") ?: return
        val target: File = LegendTypefaces.file(context, font, font.nearest(skin.font.weight))
        target.parentFile?.mkdirs()
        copy.use { input -> target.outputStream().use { input.copyTo(it) } }
        LegendTypefaces.forget()
    }

    /** The deck's pictures, over the deck and under the keys: snowflakes, and fir branches along the top. */
    private class DeckArt(private val art: NewYearArt, private val look: NewYearLook, private val d: Float) : Drawable() {
        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            art.snowflakes(canvas, w, h, look.flakeCount, 4f, 15f, look.seed)
            art.firBranch(canvas, -6f * d, 4f * d, w * 0.47f, 6f * d, 9f, 0.06f, look.seed + 1)
            art.firBranch(canvas, w + 6f * d, 3f * d, w * 0.55f, 7f * d, 9f, -0.07f, look.seed + 2)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private companion object {
        /** How much a pixel must change (sum over R, G, B) to count as a legend's. */
        const val LEGEND_DIFF = 24
    }
}

/** One mockup: its file name, the prototype skin, the pictures' colors, round ornaments or snowy caps. */
internal data class NewYearLook(
    val file: String,
    val skin: Skin,
    val colors: NewYearColors,
    val ornaments: Boolean,
    val flakeCount: Int = 46,
    val bulbDp: Float = 7.5f,
    val seed: Int = 535,
)

/** The prototype skins of the mockups: palettes per kind of key, the cap effects and the deck. */
internal object NewYearLooks {
    private const val WHITE = 0xFFFFFFFF.toInt()
    private val FONT = SkinFont(LegendFont.NUNITO, LegendWeight.BOLD)
    /** Room round the keys, so the fir branch along the top shows. */
    private val ROOM = DeckFrame(FrameStyle.LINE, 0, widthDp = 0f, marginDp = 8)

    private fun theme(id: String, dark: Boolean, deck: Int, letter: KeyPalette, roles: Map<KeyRole, KeyPalette>, letters: List<KeyPalette> = emptyList()) =
        roles.getValue(KeyRole.PUNCT).let { punct ->
            // The theme's own letter palette is the punctuation keys': the comma's corner hint (the microphone)
            // then takes the theme's hint at the legend's full strength, readable on a glossy cap too; a
            // blended hint falls under 4.5:1 where the gloss lightens the cap. The letters keep theirs by role.
            KeyboardTheme(
                id = "skin_newyear_$id", name = "New Year $id", dark = dark, deck = deck,
                letter = punct, function = roles.getValue(KeyRole.SHIFT), accent = roles.getValue(KeyRole.ENTER),
                hint = punct.legend, stripText = letter.legend, popup = letter.top, popupText = letter.legend,
                collection = "Skins", roles = if (letters.isEmpty()) roles + (KeyRole.LETTER to letter) else roles, letters = letters,
                spread = if (letters.isEmpty()) KeyboardTheme.Spread.ROWS else KeyboardTheme.Spread.SCATTER,
            )
        }

    /** Glass ornaments: gloss on the upper half, a glint, a thin metal rim, the face darker toward its bottom. */
    private fun glass(rimLight: Int, rimMid: Int, rimDark: Int, gloss: Float) = KeyEffects(caps = listOf(
        CapEffect.FaceShade(top = 0x1EFFFFFF, bottom = 0x40000000),
        CapEffect.Gloss(alpha = gloss, share = 0.44f, insetDp = 3f),
        CapEffect.Rim(rimLight, rimMid, rimDark, widthDp = 1.3f),
        CapEffect.Glint(arcFrom = 200f, arcTo = 248f, arcDp = 1.3f, dotDp = 2.2f),
    ))

    private val SOFT = KeyEffects(caps = listOf(
        CapEffect.FaceShade(top = 0x1AFFFFFF, bottom = 0x30000000),
        CapEffect.Bevel(light = 0x40FFFFFF, dark = 0x40000000, widthDp = 1f),
    ))

    private fun skin(id: String, theme: KeyboardTheme, deck: DeckLook, ornaments: Boolean, effects: KeyEffects) = Skin(
        id = "newyear_$id", name = R.string.skin_sweet_candy, theme = theme,
        shape = if (ornaments) KeyShape.FLAT else KeyShape.CHICLET,
        outline = if (ornaments) KeyOutline.CIRCLE else KeyOutline.ROUNDED,
        corner = if (ornaments) null else 0.24f,
        effects = effects, deck = deck, font = FONT,
    )

    // ---------- 1. Classic red and gold ----------

    private val RED = KeyPalette(0xFFB0182B.toInt(), 0xFF5E0812.toInt(), WHITE)
    private val GOLD = KeyPalette(0xFFD4A12A.toInt(), 0xFF7A560E.toInt(), 0xFF1E0E00.toInt())
    private val FIR = KeyPalette(0xFF1C6644.toInt(), 0xFF0A3320.toInt(), WHITE)
    private val WINE = KeyPalette(0xFF8C1022.toInt(), 0xFF4E0711.toInt(), 0xFFFFE7A6.toInt())
    private val RED_GOLD_ROLES = mapOf(
        KeyRole.DIGIT to GOLD, KeyRole.PUNCT to GOLD, KeyRole.SPACE to WINE,
        KeyRole.SHIFT to RED, KeyRole.DELETE to FIR, KeyRole.MODE to RED, KeyRole.EMOJI to FIR, KeyRole.ENTER to GOLD,
    )
    private val RED_GOLD_DECK = DeckLook(0xFF0F3D2C.toInt(), 0xFF06231A.toInt(), DeckTexture.NOISE, ink = 0xFF1D6046.toInt(),
        scaleDp = 36f, amount = 0.35f, seed = 535, frame = ROOM)
    private val RED_GOLD_COLORS = NewYearColors(
        flakes = listOf(0xC8FFFFFF.toInt(), 0x96E8F4FF.toInt()),
        twig = 0xFF5A3A1E.toInt(), needleDark = 0xFF1E5E34.toInt(), needleLight = 0xFF3C8A4E.toInt(), needleTip = 0xFF7CC47A.toInt(), tipShare = 0.25f,
        wire = 0xFF2C4A30.toInt(), wireShade = 0x66000000, socket = 0xFF1F3A22.toInt(),
        bulbs = listOf(0xFFFF4636.toInt(), 0xFFFFC93A.toInt(), 0xFF46D46E.toInt(), 0xFFFFF0C0.toInt(), 0xFF4FA8FF.toInt()),
        capLight = 0xFFFFF0B0.toInt(), capMid = 0xFFE0AE40.toInt(), capDark = 0xFF8A5E10.toInt(),
        badgeGround = 0xFFFFF7E2.toInt(), badgeRing = 0xFFD4A12A.toInt(), badgeInk = 0xFF5A0A14.toInt(),
    )

    val RED_GOLD = NewYearLook("1_red_gold",
        skin("red_gold", theme("red_gold", true, 0xFF0B3022.toInt(), RED, RED_GOLD_ROLES), RED_GOLD_DECK, true,
            glass(0xFFFFEDB0.toInt(), 0xFFD9A63A.toInt(), 0xFF7A520C.toInt(), 0.55f)),
        RED_GOLD_COLORS, ornaments = true)

    val RED_GOLD_SNOW = NewYearLook("4_red_gold_snowy_caps",
        skin("red_gold_snow", theme("red_gold_snow", true, 0xFF0B3022.toInt(), RED, RED_GOLD_ROLES), RED_GOLD_DECK, false, SOFT),
        RED_GOLD_COLORS, ornaments = false, bulbDp = 6.5f)

    // ---------- 2. Silver and blue ----------

    private val BLUE = KeyPalette(0xFF1D4E9E.toInt(), 0xFF0C2856.toInt(), WHITE)
    private val SILVER = KeyPalette(0xFFC9D2DE.toInt(), 0xFF7E8A9C.toInt(), 0xFF0A1630.toInt())
    private val NAVY = KeyPalette(0xFF173E7E.toInt(), 0xFF0A2048.toInt(), WHITE)
    val SILVER_BLUE = NewYearLook("2_silver_blue",
        skin("silver_blue",
            theme("silver_blue", false, 0xFFD2E3F2.toInt(), BLUE, mapOf(
                KeyRole.DIGIT to SILVER, KeyRole.PUNCT to SILVER, KeyRole.SPACE to NAVY,
                KeyRole.SHIFT to NAVY, KeyRole.DELETE to NAVY, KeyRole.MODE to NAVY, KeyRole.EMOJI to NAVY, KeyRole.ENTER to SILVER,
            )),
            DeckLook(0xFFE6F0FA.toInt(), 0xFFB7D0E8.toInt(), DeckTexture.NOISE, ink = WHITE, scaleDp = 40f, amount = 0.55f, seed = 536, frame = ROOM),
            true, glass(WHITE, 0xFFC4CDD9.toInt(), 0xFF6F7C90.toInt(), 0.6f)),
        NewYearColors(
            flakes = listOf(0xFFFFFFFF.toInt(), 0xB47FA8D4.toInt()),
            twig = 0xFF5E5A56.toInt(), needleDark = 0xFF2C5E5C.toInt(), needleLight = 0xFF47857E.toInt(), needleTip = 0xFFF4FAFF.toInt(), tipShare = 0.5f,
            wire = 0xFF8C98AA.toInt(), wireShade = 0x55304060, socket = 0xFF6F7C90.toInt(),
            bulbs = listOf(0xFFFFFFFF.toInt(), 0xFF8AD6FF.toInt(), 0xFFB7C4FF.toInt(), 0xFF4E9CFF.toInt()),
            bulbOutline = 0x80506A8C.toInt(), glowReach = 1.5f, glowAlpha = 0x60,
            capLight = WHITE, capMid = 0xFFC4CDD9.toInt(), capDark = 0xFF6A7890.toInt(),
            goldLight = WHITE, goldDark = 0xFFA9B6C8.toInt(), goldEdge = 0xFF3E5070.toInt(), scarf = 0xFF2F6FD0.toInt(),
            giftLight = 0xFF3C7BE0.toInt(), giftDark = 0xFF1A4A9E.toInt(), ribbon = 0xFFEFF3F8.toInt(), ribbonEdge = 0xFF7D8BA0.toInt(),
            badgeGround = WHITE, badgeRing = 0xFF8C98AA.toInt(), badgeInk = 0xFF13254A.toInt(),
        ),
        ornaments = true, seed = 536)

    // ---------- 3. Night ----------

    private const val CREAM = 0xFFFFF6E0.toInt()
    private val JEWELS = listOf(
        KeyPalette(0xFF22307A.toInt(), 0xFF0E1440.toInt(), CREAM),
        KeyPalette(0xFF4E2066.toInt(), 0xFF240C33.toInt(), CREAM),
        KeyPalette(0xFF0F4E58.toInt(), 0xFF06262C.toInt(), CREAM),
        KeyPalette(0xFF661832.toInt(), 0xFF330816.toInt(), CREAM),
        KeyPalette(0xFF165232.toInt(), 0xFF082816.toInt(), CREAM),
    )
    private val MIDNIGHT = KeyPalette(0xFF1C2758.toInt(), 0xFF0A1030.toInt(), WHITE)
    private val NIGHT_ROLES = mapOf(
        KeyRole.PUNCT to MIDNIGHT, KeyRole.SPACE to MIDNIGHT,
        KeyRole.SHIFT to MIDNIGHT, KeyRole.DELETE to MIDNIGHT, KeyRole.MODE to MIDNIGHT, KeyRole.EMOJI to MIDNIGHT, KeyRole.ENTER to JEWELS[3],
    )
    private val NIGHT_DECK = DeckLook(0xFF0E1A3E.toInt(), 0xFF03061A.toInt(), DeckTexture.STARS, ink = 0xDCFFFFFF.toInt(), scaleDp = 9f, amount = 0.9f,
        seed = 537, layers = listOf(DeckLayer(DeckTexture.STARS, 0xB4AFC8FF.toInt(), scaleDp = 9f, amount = 0.8f, seed = 538)), frame = ROOM)
    private val NIGHT_COLORS = NewYearColors(
        flakes = listOf(0xB4D2E2FF.toInt(), 0x78FFFFFF),
        twig = 0xFF3A2A1E.toInt(), needleDark = 0xFF123A28.toInt(), needleLight = 0xFF225E40.toInt(), needleTip = 0xFF8FB8D0.toInt(), tipShare = 0.3f,
        wire = 0xFF2A3350.toInt(), wireShade = 0x80000000.toInt(), socket = 0xFF39425E.toInt(),
        bulbs = listOf(0xFFFF4FA3.toInt(), 0xFFFFB63A.toInt(), 0xFF3FE0FF.toInt(), 0xFF8CFF5A.toInt(), 0xFFB07CFF.toInt()),
        glowReach = 2.6f, glowAlpha = 0xC0,
        capLight = 0xFFFFF0B0.toInt(), capMid = 0xFFE0AE40.toInt(), capDark = 0xFF8A5E10.toInt(),
        snowBottom = 0xFFD8E4F6.toInt(),
        badgeGround = 0xFFFFF3D6.toInt(), badgeRing = 0xFFE0AE40.toInt(), badgeInk = 0xFF1A1440.toInt(),
    )

    val NIGHT = NewYearLook("3_night",
        skin("night", theme("night", true, 0xFF081030.toInt(), JEWELS[0], NIGHT_ROLES, letters = JEWELS), NIGHT_DECK, true,
            glass(0xFFFFE6A8.toInt(), 0xFFB08A3A.toInt(), 0xFF5A4012.toInt(), 0.38f)),
        NIGHT_COLORS, ornaments = true, flakeCount = 30, seed = 537)

    val NIGHT_SNOW = NewYearLook("5_night_snowy_caps",
        skin("night_snow", theme("night_snow", true, 0xFF081030.toInt(), JEWELS[0], NIGHT_ROLES, letters = JEWELS), NIGHT_DECK, false, SOFT),
        NIGHT_COLORS, ornaments = false, flakeCount = 30, bulbDp = 6.5f, seed = 537)
}
