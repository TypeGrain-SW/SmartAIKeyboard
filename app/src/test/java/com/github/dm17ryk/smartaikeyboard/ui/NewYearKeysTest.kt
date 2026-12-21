package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.NewYearLegends
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.NewYearOverlay
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.OutlineGeometry
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.OutlineShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins535
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The New Year skins (#535) on the keyboard: the special keys' own legends give way to the pictures (shown
 * again as badges), the garland is drawn once for where the keys are and not on every draw, the snow knows
 * where each letter's legend is, and other skins have none of it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
class NewYearKeysTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the pictured keys hide their own legend`() {
        val root = build(Skins535.RED_GOLD)
        val icons = views(root).filterIsInstance<ImageButton>().filter { (it.background as? KeycapDrawable)?.showsPicture == true }
        val roles = icons.map { (it.background as KeycapDrawable).newYearRole }.toSet()
        assertEquals(setOf(KeyRole.SHIFT, KeyRole.DELETE, KeyRole.EMOJI, KeyRole.ENTER), roles)
        icons.forEach { assertEquals("icon of ${(it.background as KeycapDrawable).newYearRole}", 0, it.imageAlpha) }
        val mode = views(root).filterIsInstance<Button>().single { (it.background as? KeycapDrawable)?.showsPicture == true }
        assertEquals(Color.TRANSPARENT, mode.currentTextColor)
    }

    @Test
    fun `the garland is drawn once and the keys found once, not on every draw`() {
        val root = build(Skins535.NIGHT)
        val overlay = overlayOf(root)
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        repeat(3) { root.draw(Canvas(bmp)) }
        assertEquals(1, overlay.renders)
        assertEquals(1, overlay.collects)
        // A key going down redraws the keys (its badge sinks with it): nothing is looked for or drawn anew.
        val shift = views(root).single { (it.background as? KeycapDrawable)?.newYearRole == KeyRole.SHIFT }
        shift.isPressed = true
        idle()
        repeat(3) { root.draw(Canvas(bmp)) }
        assertEquals(1, overlay.renders)
        assertEquals(1, overlay.collects)
    }

    @Test
    fun `the lights lie in the keys' overlay, under the lens, not in front of it`() {
        // The lens (#401) is drawn in the keys' overlay: a foreground would be drawn over it.
        val root = build(Skins535.RED_GOLD)
        assertNull(root.foreground)
        val overlay = overlayOf(root)
        root.draw(Canvas(Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)))
        assertEquals("drawn with the keys", 1, overlay.renders)
        assertEquals(Rect(0, 0, root.width, root.height), overlay.bounds)
    }

    @Test
    fun `the lights wait for the entrance to end`() {
        val (keyboard, root) = buildKeyboard(KeyboardStyle(entrance = true, showHints = false).withSkin(Skins535.NIGHT))
        val overlay = overlayOf(root)
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        keyboard.playEntrance()
        assertTrue("the entrance plays", keyboard.entrancePlaying)
        repeat(3) { root.draw(Canvas(bmp)) }
        assertEquals("no garland while the keys come in", 0, overlay.renders)
        keyboard.finishEntrance()
        root.draw(Canvas(bmp))
        assertEquals("one garland once they are in place", 1, overlay.renders)
    }

    @Test
    fun `a new page of keys keeps the lights and their image`() {
        val (keyboard, root) = buildKeyboard(KeyboardStyle(entrance = false, showHints = false).withSkin(Skins535.NIGHT))
        val overlay = overlayOf(root)
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        keyboard.buildInto(root as LinearLayout, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        idle()
        assertSame(overlay, NewYearOverlay.of(root))
        root.draw(Canvas(bmp))
        assertEquals("drawn again for the new keys", 2, overlay.renders)
        assertEquals(2, overlay.collects)
        // Another skin's pictures take their place; a skin without them leaves none.
        keyboard.style = KeyboardStyle(entrance = false, showHints = false).withSkin(Skins535.RED_GOLD)
        keyboard.buildInto(root, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        idle()
        assertTrue(NewYearOverlay.of(root) !== overlay)
        keyboard.style = KeyboardStyle(entrance = false, showHints = false)
        keyboard.buildInto(root, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        idle()
        assertNull(NewYearOverlay.of(root))
    }

    @Test
    fun `a letter's snow knows its legend and its corner hint`() {
        val root = build(Skins535.RED_GOLD_SNOW, KeyboardStyle(entrance = false, showHints = true))
        root.draw(Canvas(Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)))
        val letters = views(root).filter { v ->
            val cap = v.background as? KeycapDrawable
            cap?.newYearRole == KeyRole.LETTER && v !is ViewGroup
        }
        assertTrue("letters found", letters.size >= 26)
        val space = NewYearLegends()
        var hinted = 0
        letters.forEach { v ->
            space.clear()
            (v.background as KeycapDrawable).newYearLegends!!.invoke(space)
            assertTrue("legend top ${space.top} inside the key of height ${v.height}", space.top > 0f && space.top < v.height * 0.75f)
            if (!space.hintTop.isNaN()) {
                hinted++
                assertTrue("the hint is above the label", space.hintTop < space.top)
                assertTrue("the hint is in the right half", space.hintLeft > v.width / 2f && space.hintRight <= v.width + 1f)
            }
        }
        assertTrue("letters with a corner hint: $hinted", hinted >= 20)
        // Every key its own drift.
        val seeds = letters.map { (it.background as KeycapDrawable).newYearSeed!!.invoke() }
        assertEquals(seeds.size, seeds.toSet().size)
    }

    @Test
    fun `the keyboard keeps a New Year style it draws as its own`() {
        // Kept as its keys are drawn, the keyboard's style is not the one saved: it must not be built again for every field.
        val worn = KeyboardStyle(entrance = false, showHints = false).withSkin(Skins535.RED_GOLD).withShape(KeyShape.ROUND).copy(mechanical = true)
        val (keyboard, _) = buildKeyboard(worn)
        assertTrue(worn != keyboard.style)
        assertTrue(worn.drawnAs(keyboard.style))
        assertFalse(KeyboardStyle(entrance = false, showHints = false).withSkin(Skins535.NIGHT).drawnAs(keyboard.style))
    }

    @Test
    fun `a badge never changes the key's own scaled icon`() {
        // Keys taller than 100% draw their icons scaled (#386): a wrapper the badge must not paint through.
        val root = build(Skins535.RED_GOLD, KeyboardStyle(entrance = false, showHints = false, heightPct = 130))
        val icons = views(root).filterIsInstance<ImageButton>().filter { (it.background as? KeycapDrawable)?.showsPicture == true }
        assertTrue("the icons are scaled", icons.isNotEmpty() && icons.all { it.drawable is ScaledIcon })
        val before = icons.map { Triple(it.drawable, it.drawable.alpha, Rect(it.drawable.bounds)) }
        repeat(2) { root.draw(Canvas(Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888))) }
        icons.zip(before).forEach { (b, was) ->
            val role = (b.background as KeycapDrawable).newYearRole
            assertSame("$role keeps its icon", was.first, b.drawable)
            assertEquals("$role icon stays hidden", 0, b.imageAlpha)
            assertEquals("$role icon's alpha", was.second, b.drawable.alpha)
            assertEquals("$role icon's bounds", was.third, b.drawable.bounds)
        }
    }

    @Test
    fun `the badges keep one icon copy per key however often Shift changes`() {
        // Each change of case gives Shift a new icon (a new scaled wrapper above 100%): the copies must not pile up.
        val (keyboard, root) = buildKeyboard(KeyboardStyle(entrance = false, showHints = false, heightPct = 130).withSkin(Skins535.RED_GOLD))
        val overlay = overlayOf(root)
        val shift = views(root).filterIsInstance<ImageButton>().single { (it.background as? KeycapDrawable)?.newYearRole == KeyRole.SHIFT }
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val iconKeys = views(root).filterIsInstance<ImageButton>().count { (it.background as? KeycapDrawable)?.showsPicture == true }
        assertEquals("one copy per icon badge", iconKeys, overlay.badgeIcons)
        val icons = HashSet<Any>()
        repeat(20) { i ->
            keyboard.setAutoShift(i % 2 == 0)
            idle()
            icons += shift.drawable
            root.draw(Canvas(bmp))
            assertEquals("after ${i + 1} changes of case", iconKeys, overlay.badgeIcons)
        }
        assertTrue("Shift's icon was replaced", icons.size > 2)
    }

    @Test
    fun `mechanical keys and a rimmed shape keep the New Year look`() {
        // The owner's phone: mechanical keys on, and a shape chosen after the skin (#535).
        for (shape in listOf(KeyShape.TYPEWRITER, KeyShape.ROUND)) {
            val worn = KeyboardStyle(entrance = false, showHints = false).withSkin(Skins535.RED_GOLD)
                .withShape(shape).copy(mechanical = true)
            val (keyboard, root) = buildKeyboard(worn)
            val caps = views(root).mapNotNull { it.background as? KeycapDrawable }
            assertTrue("$shape: letters wear baubles", caps.count { it.newYearRole == KeyRole.LETTER } >= 26)
            assertEquals("$shape: pictured keys", 5, caps.count { it.showsPicture })
            // The shape chose the rounded outline: the ornaments are round again, letters and the other keys.
            assertEquals("$shape: the keys' outline", KeyOutline.BAUBLE, keyboard.style.outline)
            // The ornaments hang on a mechanical body: the keycaps add only their 3D walls and long press (#623).
            assertTrue("$shape: mechanical keys", keyboard.style.mechanical)
            assertTrue("$shape: round letters", caps.filter { it.newYearRole == KeyRole.LETTER }.all { it.newYearOutline == KeyOutline.BAUBLE })
            assertTrue("$shape: round function keys", caps.filter { it.showsPicture }.all { it.newYearOutline == KeyOutline.CIRCLE })
            val overlay = overlayOf(root)
            root.draw(Canvas(Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)))
            assertEquals("$shape: the garland is drawn", 1, overlay.renders)
            // The gallery's cards and the panels' ABC key draw through the style's own keycap.
            assertNotNull("$shape: a card's key", worn.keycap(worn.theme.letter, 3f).newYearRole)
            // The options themselves stay, for the next skin.
            assertTrue(worn.mechanical)
            assertEquals(shape, worn.shape)
        }
    }

    @Test
    fun `other skins keep the user's mechanical keys`() {
        val worn = KeyboardStyle().withSkin(Skins.byId("space_mission")!!).copy(mechanical = true)
        assertSame(worn, worn.keysDrawn())
    }

    @Test
    fun `other skins draw no New Year pictures`() {
        val root = build(null)
        assertNull(NewYearOverlay.of(root))
        assertTrue(views(root).none { (it.background as? KeycapDrawable)?.newYearRole != null })
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun `a phone turned sideways keeps round ornaments`() {
        // Its letters are wider than a circle key may be: a BAUBLE letter stays a circle, and gets its cap.
        val root = build(Skins535.RED_GOLD)
        val letter = views(root).first { v -> (v.background as? KeycapDrawable)?.newYearRole == KeyRole.LETTER && v !is ViewGroup }
        assertTrue("a wide cell: ${letter.width} x ${letter.height}", letter.width > letter.height)
        assertEquals(KeyOutline.BAUBLE, (letter.background as KeycapDrawable).newYearOutline)
        // Drawn as a circle the key's height across, in the middle of its cell.
        val face = android.graphics.RectF().also { (letter.background as KeycapDrawable).restingFaceIn(letter.width, letter.height, it) }
        val box = OutlineGeometry.shape(KeyOutline.BAUBLE, face.left, face.top, face.right, face.bottom, 0f, 0) as OutlineShape.RoundBox
        assertEquals(box.right - box.left, box.bottom - box.top, 0.01f)
        assertEquals(face.height(), box.bottom - box.top, 0.01f)
    }

    private fun overlayOf(root: View): NewYearOverlay = NewYearOverlay.of(root) ?: error("no New Year overlay")

    /** The English letters drawn in [skin] (the plain keyboard for null), laid out. */
    private fun build(skin: Skin?, plain: KeyboardStyle = KeyboardStyle(entrance = false, showHints = false)): ViewGroup =
        buildStyled(if (skin == null) plain else plain.withSkin(skin))

    /** The English letters drawn in [style], laid out. */
    private fun buildStyled(style: KeyboardStyle): ViewGroup = buildKeyboard(style).second

    /** The English letters drawn in [style], laid out: the keyboard, and the rows it built. */
    private fun buildKeyboard(style: KeyboardStyle): Pair<DynamicKeyboardView, ViewGroup> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
        keyboard.style = style
        keyboard.buildInto(container, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        keyboard.pauseLights()
        idle()
        return keyboard to container
    }

    private fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()
}
