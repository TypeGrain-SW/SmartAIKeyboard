package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.GemCut
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.SkinKeyOptions
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A worn skin keeps the user's key options (#623): glowing letters take the spectrum ([SkinGlowTest]) and
 * accent Shift and Delete take its accent, never the app's; realistic mechanical keycaps scale the skin's whole
 * cap onto their smaller top. The options stay saved and draw as before with no skin or a plain theme.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinOwnKeysTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val plain = KeyboardStyle(entrance = false, showHints = false)
    private val activity: Activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val density get() = context.resources.displayMetrics.density

    /** [this] with the accent options of #623 on, as on the owner's phone. */
    private fun KeyboardStyle.withAccents() = copy(glowLegends = true, accentKeys = true)

    /** [this] with every key option of #623 on. */
    private fun KeyboardStyle.withKeyOptions() = withAccents().copy(mechanical = true)

    @Test
    fun `glowing letters and accent keys draw under a skin`() {
        for (id in listOf("space_mission", "laser", "navy_baroque")) {
            val worn = plain.withSkin(Skins.byId(id)!!)
            val options = worn.withAccents()
            assertTrue(id, options.skinWorn)
            assertTrue("$id: the options are drawn", options.keysDrawn().run { glowLegends && accentKeys })
            assertFalse("$id: the keyboard changes", render(worn).sameAs(render(options)))
        }
    }

    @Test
    fun `accent Shift and Delete take the skin's own accent`() {
        for (skin in Skins.ALL) {
            val style = plain.withSkin(skin).withAccents()
            val accent = style.accentKeyPalette
            val enter = skin.theme.paletteFor(KeyRole.ENTER, skin.theme.accent)
            val letter = skin.theme.letter
            if (SkinKeyOptions.distance(enter.top, letter.top) >= SkinKeyOptions.MIN_ACCENT_DE) {
                assertEquals("${skin.id}: its Enter's colours", enter, accent)
            } else {
                // No accent of its own: the letters' two colours swapped.
                assertEquals("${skin.id}: the letters' legend as the face", letter.legend, accent.top)
                assertEquals("${skin.id}: the letters' face as the legend", letter.top, accent.legend)
            }
        }
        // A skin's accent, not the app's: Laser's Enter is its letters' dark red, so Shift is its legends' red.
        val laser = Skins.byId("laser")!!
        assertEquals(laser.theme.letter.legend, plain.withSkin(laser).accentKeyPalette.top)
        assertSame("no skin: the theme's accent", plain.theme.accent, plain.copy(accentKeys = true).accentKeyPalette)
    }

    @Test
    fun `every skin's accent Shift and Delete icons stand out from their face as drawn`() {
        // Measured on the keys as the keyboard draws them, on the skin's deck: the cap effects (a dial, a picture,
        // a glass) and a see-through face count, not only the palette's colours. The skin's own Enter is measured
        // alongside, for the report.
        val low = mutableListOf<String>()
        val report = StringBuilder()
        // "typewriter": a rimmed shape the user picked, whose face is solid where the skin's own is see-through.
        for (skin in Skins.ALL) for (kind in listOf("flat", "mechanical", "typewriter")) {
            val worn = plain.withSkin(skin).copy(accentKeys = true, mechanical = kind == "mechanical")
            val style = if (kind == "typewriter") worn.copy(shape = KeyShape.TYPEWRITER) else worn
            val (shift, delete) = accentKeys(style)
            val enter = lastIconKey
            if (!(enter.background as KeycapDrawable).showsPicture) {
                report.append("${skin.id} $kind Enter %.2f\n".format(iconContrast(enter, style.theme.deck)))
            }
            for ((name, key) in listOf("Shift" to shift, "Delete" to delete)) {
                val what = "${skin.id} $kind $name"
                val cap = key.background as KeycapDrawable
                if (cap.showsPicture) {
                    // A New Year key keeps its picture (a star, a snowman) under the accent; its icon is on its badge,
                    // drawn in the badge's own colours whatever the key's.
                    assertEquals("$what: its own picture", if (name == "Shift") KeyRole.SHIFT else KeyRole.DELETE, cap.newYearRole)
                    report.append("$what picture\n")
                    continue
                }
                val ratio = iconContrast(key, style.theme.deck)
                report.append("$what %.2f\n".format(ratio))
                if (ratio < MIN_ICON_CONTRAST) low += "$what: %.2f".format(ratio)
            }
        }
        println(report)
        assertTrue(low.joinToString("\n"), low.isEmpty())
    }

    @Test
    fun `accent Shift and Delete wear the skin's Enter cap, not the letters'`() {
        // Watch dial: the letters are navy dials with hour marks, its Enter a green glass dial.
        val dial = Skins.byId("watch_dial")!!
        assertTrue(SkinKeyOptions.takesEnter(dial.theme))
        val (shift, _) = accentKeys(plain.withSkin(dial).copy(accentKeys = true))
        val drawn = keyBitmap(shift, dial.theme.deck)
        val centre = drawn.getPixel(drawn.width / 2, drawn.height / 4)
        assertTrue("green, not the navy dial: #%08X".format(centre), Color.green(centre) > Color.blue(centre))
        // Laser's Enter is its letters' colour: its Shift keeps the letters' cap, in their colours swapped.
        assertFalse(SkinKeyOptions.takesEnter(Skins.byId("laser")!!.theme))
    }

    @Test
    fun `glowing letters glow on a typewriter skin too, round its rim outline`() {
        // A typewriter skin's legend glow is a crisp outline for the rim (#598), not a glow: the user's glow goes round it.
        for (id in listOf("tw_mint_chrome", "tw_vintage", "tw_black_chrome")) {
            val skin = Skins.byId(id)!!
            val outline = skin.effects.legendGlow!!
            assertTrue("$id: outlined for the rim", outline.overRim)
            val plainLabel = letterLabel(plain.withSkin(skin))
            assertEquals("$id: no glow of its own", 0f, plainLabel.shadowRadius)
            val glowing = letterLabel(plain.withSkin(skin).copy(glowLegends = true))
            for (label in listOf(plainLabel, glowing)) assertTrue("$id: the rim outline stays", (label as OutlinedLegendView).outlined)
            assertTrue("$id: a glow round the letters", glowing.shadowRadius > 0f && Color.alpha(glowing.shadowColor) > 0)

            // The glow lies under the outline, not over it: every solid pixel of the outline keeps its colour.
            val before = labelBitmap(plainLabel)
            val after = labelBitmap(glowing)
            var solid = 0
            var lit = 0
            for (y in 0 until before.height) for (x in 0 until before.width) {
                if (before.getPixel(x, y) == BACKDROP && after.getPixel(x, y) != BACKDROP) lit++
                if (before.getPixel(x, y) != outline.color) continue
                solid++
                assertEquals("$id: the outline at $x, $y", outline.color, after.getPixel(x, y))
            }
            assertTrue("$id: an outline to compare", solid > MIN_OUTLINE_PX)
            assertTrue("$id: a glow outside it", lit > solid)
        }
    }

    @Test
    fun `a typewriter skin's letters in a letter style keep the thin shadow, or glow in the spectrum`() {
        for (id in listOf("tw_mint_chrome", "tw_vintage", "tw_black_chrome")) {
            val skin = Skins.byId(id)!!
            val rim = skin.effects.legendGlow!!
            val block = plain.withSkin(skin).copy(letterStyle = LetterStyle.BLOCK)
            val off = letterLabel(block)
            assertEquals("$id: the rim's outline as a shadow", rim.color, off.shadowColor)
            assertEquals("$id: a thin one", rim.radiusDp * density, off.shadowRadius, 0.01f)
            val on = letterLabel(block.copy(glowLegends = true))
            assertEquals("$id: the glow the plain letters have", letterLabel(plain.withSkin(skin).copy(glowLegends = true)).shadowColor, on.shadowColor)
        }
    }

    @Test
    fun `a skin's shade and marks follow the label on a mechanical top as on the flat key`() {
        // The key's view reports its label where it is drawn (#598): on a mechanical key, on the smaller top. The
        // skin's face is laid out as the flat key's and scaled onto that top (#623), so the same label, scaled as the
        // face is, must give the same picture. Compared with how much the label changes the picture at all.
        fun check(what: String, skin: Skin, role: KeyRole, w: Int, label: (KeycapDrawable, Float, Float) -> Unit) {
            val h = KEY_H
            val style = plain.withSkin(skin)
            val palette = skin.theme.paletteFor(role, skin.theme.letter)
            fun cap(mechanical: Boolean) = style.copy(mechanical = mechanical).keycap(palette, density, role, SEED)
            val flatFace = RectF().also { cap(false).holdPressed(0f, w, h, it) }
            val top = RectF().also { cap(true).holdPressed(0f, w, h, it) }
            val x = top.width() / flatFace.width()
            val y = top.height() / flatFace.height()
            val card = CARDS.first().second
            fun flat(set: Boolean) = drawFace(cap(false).also { if (set) label(it, 1f, 1f) }, w, h, flatFace, card, onto = top)
            fun mech(set: Boolean) = drawFace(cap(true).also { if (set) label(it, x, y) }, w, h, top, card)
            val effect = difference(flat(true), flat(false), top)
            val asIs = difference(flat(false), mech(false), top)
            val off = difference(flat(true), mech(true), top)
            assertTrue("$what: the label changes the picture", effect > 0)
            assertTrue("$what: $off off (without a label $asIs), the label's own change $effect", off < asIs + effect * FOLLOW_SHARE)
        }
        // A large key's letter, lower and larger than the shade as sized; the space bar's longer name between its marks.
        for (id in listOf("bubble_soap", "sweet_candy")) {
            check("$id's shade", Skins.byId(id)!!, KeyRole.LETTER, KEY_W) { cap, x, y -> cap.setLegendInk(-30f * x, -10f * y, 36f * x, 46f * y) }
        }
        // A letter's tail down onto the rim (the arc is drawn only once the ink reaches the rim's inner edge, #598):
        // the rim's color under it, the dial's hour mark left out.
        for (id in listOf("pearl_rose", "watch_dial")) {
            check("$id's edge under a tail", Skins.byId(id)!!, KeyRole.LETTER, KEY_W) { cap, x, y -> cap.setLegendInk(-20f * x, -20f * y, 24f * x, 58f * y) }
        }
        check("space_mission's stars", Skins.byId("space_mission")!!, KeyRole.SPACE, KEY_W * 5) { cap, x, _ -> cap.legendHalfWidth = 120f * x }
    }

    /** The sum of the channel differences between [a] and [b] inside [face], drawn at [MARGIN] ([drawFace]), off its very edge. */
    private fun difference(a: Bitmap, b: Bitmap, face: RectF): Long {
        val edge = (face.height() * INNER / 2).toInt()
        var sum = 0L
        for (y in MARGIN + edge until MARGIN + face.height().toInt() - edge) for (x in MARGIN + edge until MARGIN + face.width().toInt() - edge) {
            sum += channelDiff(a.getPixel(x, y), b.getPixel(x, y))
        }
        return sum
    }

    @Test
    fun `a gem's plate lies under the corner symbol, on a flat key and a mechanical one`() {
        val bad = mutableListOf<String>()
        val gems = Skins.ALL.filter { s -> s.effects.caps.any { it is GemCut } }
        assertTrue(gems.size >= 4)
        for (skin in gems) for (mechanical in listOf(false, true)) {
            val style = plain.withSkin(skin).copy(showHints = true, mechanical = mechanical)
            val plate = (skin.effects.capsFor(KeyRole.LETTER).first { it is GemCut } as GemCut).plate
            render(style)
            val cells = descendants(activity.findViewById<View>(android.R.id.content)).filterIsInstance<FrameLayout>()
                .filter { it.childCount == 3 && it.getChildAt(0).background is KeycapDrawable && it.getChildAt(2) is TextView }.toList()
            assertTrue("${skin.id}: ${cells.size} keys with a corner symbol", cells.size >= 26)
            for (cell in cells) {
                val hint = cell.getChildAt(2) as TextView
                fun draw(shown: Boolean): Bitmap {
                    hint.alpha = if (shown) 1f else 0f
                    return Bitmap.createBitmap(cell.width, cell.height, Bitmap.Config.ARGB_8888).also { cell.draw(Canvas(it)) }
                }
                val ground = draw(shown = false)
                val whole = draw(shown = true)
                var strokes = 0
                var off = 0
                for (y in 0 until cell.height) for (x in 0 until cell.width) {
                    if (ground.getPixel(x, y) == whole.getPixel(x, y)) continue
                    strokes++
                    if (channelDiff(ground.getPixel(x, y), plate) > PLATE_DIFF) off++
                }
                if (strokes == 0 || off > strokes * PLATE_MISS) bad += "${skin.id} ${if (mechanical) "mechanical" else "flat"} '${hint.text}': $off of $strokes off its plate"
            }
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    /** [label] alone, on a colour no skin's letters have. */
    private fun labelBitmap(label: TextView): Bitmap =
        Bitmap.createBitmap(label.width, label.height, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            canvas.drawColor(BACKDROP)
            label.draw(canvas)
        }

    /** The label of the Q key of the English letters drawn in [style]. */
    private fun letterLabel(style: KeyboardStyle): TextView {
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = style
        keyboard.buildInto(container, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        keyboard.pauseLights()
        idle()
        return descendants(container).filterIsInstance<TextView>().first { it.text.toString().equals("q", ignoreCase = true) }
    }

    /** The accent Shift and Delete keys of the English letters drawn in [style]. */
    private fun accentKeys(style: KeyboardStyle): Pair<ImageView, ImageView> {
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = style
        keyboard.buildInto(container, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        keyboard.pauseLights()
        idle()
        // The first icon keys: Shift, then Delete at the end of its row.
        val icons = descendants(container).filterIsInstance<ImageButton>().toList()
        lastIconKey = icons.last()
        return icons[0] to icons[1]
    }

    /** The last icon key [accentKeys] found: Enter. */
    private lateinit var lastIconKey: ImageView

    /** [key] drawn on [deck], its icon at [alpha]. */
    private fun keyBitmap(key: ImageView, deck: Int, alpha: Int = 255): Bitmap {
        key.imageAlpha = alpha
        val bitmap = Bitmap.createBitmap(key.width, key.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(deck or 0xFF000000.toInt())
        key.draw(canvas)
        key.imageAlpha = 255
        return bitmap
    }

    /**
     * How [key]'s icon stands out from its face as drawn on [deck]: the key drawn with and without its icon, the
     * icon's own pixels (the ones it changes most, averaged) against the face right round its strokes (the pixels
     * it leaves alone within [NEAR_DP] of them, their mean luminance). Their WCAG contrast ratio.
     */
    private fun iconContrast(key: ImageView, deck: Int): Double {
        val with = keyBitmap(key, deck)
        val without = keyBitmap(key, deck, alpha = 0)
        val w = with.width
        val h = with.height
        val diff = IntArray(w * h) { channelDiff(with.getPixel(it % w, it / w), without.getPixel(it % w, it / w)) }
        val most = diff.maxOrNull() ?: 0
        check(most > 0) { "the key shows no icon" }
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        var r = 0.0; var g = 0.0; var b = 0.0; var n = 0
        for (i in diff.indices) {
            if (diff[i] == 0) continue
            val x = i % w; val y = i / w
            x0 = minOf(x0, x); y0 = minOf(y0, y); x1 = max(x1, x); y1 = max(y1, y)
            if (diff[i] * 10 < most * 6) continue
            val c = with.getPixel(x, y)
            r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++
        }
        val icon = Color.rgb((r / n).roundToInt(), (g / n).roundToInt(), (b / n).roundToInt())
        // The face right round the icon's strokes, where the eye tells it from its ground: its mean luminance.
        val near = (NEAR_DP * density).roundToInt()
        var sum = 0.0
        var count = 0
        for (y in (y0 - near).coerceAtLeast(0)..(y1 + near).coerceAtMost(h - 1)) {
            for (x in (x0 - near).coerceAtLeast(0)..(x1 + near).coerceAtMost(w - 1)) {
                if (diff[y * w + x] != 0) continue
                if (!nearIcon(diff, w, h, x, y, near)) continue
                sum += ThemeColors.luminance(with.getPixel(x, y))
                count++
            }
        }
        val face = sum / count
        val lum = ThemeColors.luminance(icon)
        return (max(lum, face) + 0.05) / (minOf(lum, face) + 0.05)
    }

    /** Whether a pixel of the icon (one [diff] marks) is within [near] px of ([x], [y]). */
    private fun nearIcon(diff: IntArray, w: Int, h: Int, x: Int, y: Int, near: Int): Boolean {
        for (yy in (y - near).coerceAtLeast(0)..(y + near).coerceAtMost(h - 1)) {
            for (xx in (x - near).coerceAtLeast(0)..(x + near).coerceAtMost(w - 1)) {
                if (diff[yy * w + xx] != 0) return true
            }
        }
        return false
    }

    @Test
    fun `every skin's whole face is scaled onto a mechanical keycap's top`() {
        val failures = mutableListOf<String>()
        for (skin in Skins.ALL) {
            val flatStyle = plain.withSkin(skin)
            val mechStyle = flatStyle.copy(mechanical = true)
            val drawn = mechStyle.keysDrawn()
            assertTrue("${skin.id}: the mechanical body stays", drawn.mechanical)
            // Rimmed and soft keys draw their own body: realistic keycaps only make a rim's wall taller there.
            if (drawn.shape.rimmed || drawn.theme.morph) continue
            // At rest and held all the way down: the pressed face is the flat key's pressed face too.
            for (role in listOf(KeyRole.LETTER, KeyRole.ENTER)) for (press in listOf(0f, 1f)) {
                val palette = if (role == KeyRole.ENTER) drawn.theme.accent else drawn.theme.letter
                val flat = flatStyle.keycap(palette, density, role, SEED)
                val mech = mechStyle.keycap(palette, density, role, SEED)
                val what = "${skin.id} $role" + if (press > 0f) " pressed" else ""
                assertEquals("$what: the skin's cap painter", flat.drawsSkinCap, mech.drawsSkinCap)
                assertEquals("$what: the New Year picture", flat.newYearRole, mech.newYearRole)
                assertEquals("$what: the New Year outline", flat.newYearOutline, mech.newYearOutline)
                faceMismatch(what, flat, mech, press)?.let { failures += it }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun `a skin's rim and picture reach the mechanical top's edge, nothing cut off`() {
        // Navy baroque's gold rim, Watch dial's bezel round its circle, a honeycomb's hexagon and Space mission's
        // frame lie along the face's outline: scaled, every pixel of the flat face is on the mechanical top, up to
        // its edge. (A clear face, a crystal's, shows what is under it, so it has no pixels of its own to compare.)
        val failures = mutableListOf<String>()
        for (id in listOf("navy_baroque", "watch_dial", "honey_dark", "space_mission")) {
            val flatStyle = plain.withSkin(Skins.byId(id)!!)
            val mechStyle = flatStyle.copy(mechanical = true)
            val palette = mechStyle.keysDrawn().theme.letter
            val flat = flatStyle.keycap(palette, density, KeyRole.LETTER, SEED)
            val mech = mechStyle.keycap(palette, density, KeyRole.LETTER, SEED)
            val mechFace = RectF().also { mech.holdPressed(0f, KEY_W, KEY_H, it) }
            val flatFace = RectF().also { flat.holdPressed(0f, KEY_W, KEY_H, it) }
            val (dark, light) = CARDS.map { (_, card) -> drawFace(flat, KEY_W, KEY_H, flatFace, card, onto = mechFace) }
            // The face's own pixels: the same on either card (outside its outline the deck shows).
            val top = drawFace(mech, KEY_W, KEY_H, mechFace, CARDS[0].second)
            var face = 0
            var off = 0
            // Inside the top's box, less its outermost pixel, where the outline's edge blends into the walls.
            val x1 = MARGIN + mechFace.width().toInt() - 1
            val y1 = MARGIN + mechFace.height().toInt() - 1
            for (y in MARGIN + 1 until y1) for (x in MARGIN + 1 until x1) {
                if (channelDiff(dark.getPixel(x, y), light.getPixel(x, y)) > 0) continue
                face++
                if (channelDiff(dark.getPixel(x, y), top.getPixel(x, y)) > FAR) off++
            }
            if (face == 0 || off > face * FAR_SHARE) failures += "$id: $off of $face face pixels not on the top"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun `the corner slider rounds a skinned mechanical top as the flat key`() {
        val tops = listOf(10, 90).map { pct ->
            val flatStyle = plain.withSkin(Skins.byId("space_mission")!!).copy(cornerPct = pct)
            val mechStyle = flatStyle.copy(mechanical = true)
            val palette = mechStyle.keysDrawn().theme.letter
            val flat = flatStyle.keycap(palette, density, KeyRole.LETTER, SEED)
            val mech = mechStyle.keycap(palette, density, KeyRole.LETTER, SEED)
            assertEquals("corner $pct%", null, faceMismatch("corner $pct%", flat, mech, 0f, inner = EDGE))
            whole(mech)
        }
        assertFalse("the slider changes the mechanical top", tops[0].sameAs(tops[1]))
    }

    @Test
    fun `a skinned mechanical keycap draws as a new one after a new corner and a press`() {
        val style = plain.withSkin(Skins.byId("space_mission")!!).copy(mechanical = true)
        val rounder = style.copy(cornerPct = 40)
        val drawn = rounder.keysDrawn()
        assertTrue("the corner changes", drawn.cornerRatio != style.keysDrawn().cornerRatio)
        val palette = drawn.theme.letter
        val reused = style.keycap(palette, density, KeyRole.LETTER, SEED)
        whole(reused) // its clips made for the first corner
        // The slider moves (#434): the same drawable, in the same place, takes the new corner.
        reused.setShapeSize(drawn.cornerRatio, drawn.depthDp)
        val fresh = whole(rounder.keycap(palette, density, KeyRole.LETTER, SEED))
        assertTrue("drawn as a new keycap with that corner", whole(reused).sameAs(fresh))
        // Pressed and let go, it is the same again.
        reused.holdPressed(1f, KEY_W, KEY_H, RectF())
        whole(reused)
        reused.holdPressed(0f, KEY_W, KEY_H, RectF())
        assertTrue("and after a press", whole(reused).sameAs(fresh))
    }

    /** [cap] drawn whole in a letter key's [KEY_W] x [KEY_H] px. */
    private fun whole(cap: KeycapDrawable): Bitmap {
        val bitmap = Bitmap.createBitmap(KEY_W, KEY_H, Bitmap.Config.ARGB_8888)
        cap.setBounds(0, 0, KEY_W, KEY_H)
        cap.draw(Canvas(bitmap))
        return bitmap
    }

    @Test
    fun `with no skin or a plain theme the key options still draw`() {
        val options = plain.withKeyOptions()
        assertSame("no skin: the keys are the user's", options, options.keysDrawn())
        assertFalse("no skin: no skin cap on a mechanical key", options.keycap(options.theme.letter, density).drawsSkinCap)
        assertFalse("no skin: mechanical, glow and accent keys change the keyboard", render(plain).sameAs(render(options)))
        // A theme picked after a skin takes the skin off: the options are back, the skin's parts stay saved.
        val skinThenTheme = plain.withSkin(Skins.byId("space_mission")!!).withTheme(Themes.GRAPHITE).withKeyOptions()
        assertFalse(skinThenTheme.skinWorn)
        assertSame(skinThenTheme, skinThenTheme.keysDrawn())
        assertFalse(render(skinThenTheme.copy(mechanical = false, glowLegends = false, accentKeys = false)).sameAs(render(skinThenTheme)))
    }

    @Test
    fun `the saved key options stay under a skin and come back without one`() {
        val worn = plain.withSkin(Skins.byId("space_mission")!!).withKeyOptions()
        StylePrefs.save(context, worn)
        val saved = StylePrefs.load(context)
        assertTrue("saved as chosen", saved.mechanical && saved.glowLegends && saved.accentKeys)
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = saved
        assertTrue("drawn on a mechanical body", keyboard.style.mechanical)
        assertTrue("drawn with the accents, in the skin's colours", keyboard.style.glowLegends && keyboard.style.accentKeys)
        assertFalse("the glow switch changes the keys", saved.copy(glowLegends = false).drawnAs(keyboard.style))
        assertFalse("the mechanical switch changes the keys", saved.copy(mechanical = false).drawnAs(keyboard.style))
        val unskinned = saved.withTheme(Themes.GRAPHITE)
        assertTrue("back with a plain theme", unskinned.keysDrawn().run { mechanical && glowLegends && accentKeys })
    }

    /**
     * [mech]'s face held [press] of the way down is [flat]'s whole face, scaled onto the smaller mechanical top: the
     * flat key of the same size is drawn with its face (held as far down) mapped onto the mechanical face, and the
     * two compared pixel by pixel, all but [inner] of the face's size round its edge (where the lit lip and the
     * outline meet the walls). Null when they match.
     */
    private fun faceMismatch(what: String, flat: KeycapDrawable, mech: KeycapDrawable, press: Float, inner: Float = INNER): String? {
        val mechFace = RectF().also { mech.holdPressed(press, KEY_W, KEY_H, it) }
        val flatFace = RectF().also { flat.holdPressed(press, KEY_W, KEY_H, it) }
        // On a dark deck and a light one: what shows through a clear face (a shadow under it) shows on either.
        return CARDS.firstNotNullOfOrNull { (deck, card) ->
            val scaled = drawFace(flat, KEY_W, KEY_H, flatFace, card, onto = mechFace)
            compareFaces("$what on a $deck deck", drawFace(mech, KEY_W, KEY_H, mechFace, card), scaled, mechFace, inner)
        }
    }

    /** Compares the faces in [a] and [b] but [inner] of their size round the edge (see [faceMismatch]); null when they match. */
    private fun compareFaces(what: String, a: Bitmap, b: Bitmap, mechFace: RectF, inner: Float): String? {
        val x0 = MARGIN + (mechFace.width() * inner).toInt()
        val y0 = MARGIN + (mechFace.height() * inner).toInt()
        val x1 = MARGIN + (mechFace.width() * (1 - inner)).toInt()
        val y1 = MARGIN + (mechFace.height() * (1 - inner)).toInt()
        var off = 0
        var total = 0L
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            val d = channelDiff(a.getPixel(x, y), b.getPixel(x, y))
            total += d
            if (d > FAR) off++
            n++
        }
        val mean = total.toFloat() / max(n, 1)
        val bad = mean > MEAN_DIFF || off > n * FAR_SHARE
        return if (bad) "$what: mean difference $mean, $off of $n pixels far off" else null
    }

    /**
     * [cap] in [w] x [h] px, its [face] moved to [MARGIN], [MARGIN] of a card in [card]; scaled [onto] another face's
     * size first when given (the flat key's face as a mechanical top shows it).
     */
    private fun drawFace(cap: KeycapDrawable, w: Int, h: Int, face: RectF, card: Int, onto: RectF = face): Bitmap {
        val bitmap = Bitmap.createBitmap(ceil(onto.width()).toInt() + 2 * MARGIN, ceil(onto.height()).toInt() + 2 * MARGIN, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(card)
        val at = RectF(onto).apply { offsetTo(MARGIN.toFloat(), MARGIN.toFloat()) }
        canvas.concat(Matrix().apply { setRectToRect(face, at, Matrix.ScaleToFit.FILL) })
        cap.setBounds(0, 0, w, h)
        cap.draw(canvas)
        return bitmap
    }

    /** The largest difference of one colour channel between [a] and [b]. */
    private fun channelDiff(a: Int, b: Int): Int = maxOf(
        abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)),
    )

    /** The English letters drawn in [style], as a bitmap. */
    private fun render(style: KeyboardStyle): Bitmap {
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = style
        keyboard.buildInto(container, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        keyboard.pauseLights()
        idle()
        return Bitmap.createBitmap(container.width, container.height, Bitmap.Config.ARGB_8888).also { (container as View).draw(Canvas(it)) }
    }

    private companion object {
        /** How much of the label's own change a mechanical top may be off by: the scaling's soft edges. */
        const val FOLLOW_SHARE = 0.05f
        /** A channel this far from the plate's colour is the stone's facets or its lines, not the plate. */
        const val PLATE_DIFF = 24
        /** The share of a corner symbol's pixels that may lie off its plate: on the plate's own thin edge. */
        const val PLATE_MISS = 0.05f
        val BACKDROP = Color.rgb(0xFF, 0x00, 0xFF)
        const val MIN_OUTLINE_PX = 100
        /** A letter key on a phone, in px at xxhdpi. */
        const val KEY_W = 108
        const val KEY_H = 150
        const val SEED = 7
        const val MARGIN = 4
        /** The share of the face's size left out round its edge when the rim along it is compared too: about 2 px. */
        const val EDGE = 0.03f
        /**
         * The contrast Shift's arrow and Delete's backspace keep against their face: icons, not text, so the
         * WCAG 2.2 bar for graphical objects (1.4.11 Non-text Contrast, 3:1).
         */
        const val MIN_ICON_CONTRAST = 3.0
        /** How far round an icon's strokes its face is measured: the ground the eye tells it from. */
        const val NEAR_DP = 1.5f
        /** The decks the faces are compared on: a dark one and a light one (Aqua gel's clear faces on its pale water). */
        val CARDS = listOf("dark" to Color.rgb(0x20, 0x20, 0x20), "light" to Color.rgb(0xD8, 0xEE, 0xF2))
        /** The share of the face's size left out round its edge. */
        const val INNER = 0.2f
        /** A channel this far off is a different colour, not a shade's rounding. */
        const val FAR = 48
        const val FAR_SHARE = 0.03f
        /**
         * A skin's light under the key is laid round the whole key, the body's outline on a mechanical one: through
         * a clear face (the Laser skin's) it shows a shade darker there, about 6 of 255 on average.
         */
        const val MEAN_DIFF = 8f
    }
}
