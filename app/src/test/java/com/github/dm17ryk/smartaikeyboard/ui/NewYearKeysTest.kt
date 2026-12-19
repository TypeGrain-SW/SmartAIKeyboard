package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.NewYearOverlay
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins535
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun `the garland is drawn once, not on every draw`() {
        val root = build(Skins535.NIGHT)
        val overlay = root.foreground as NewYearOverlay
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        repeat(3) { root.draw(Canvas(bmp)) }
        assertEquals(1, overlay.renders)
    }

    @Test
    fun `a letter's snow stays above its legend`() {
        val root = build(Skins535.RED_GOLD_SNOW)
        root.draw(Canvas(Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)))
        val letters = views(root).filter { v ->
            val cap = v.background as? KeycapDrawable
            cap?.newYearRole == KeyRole.LETTER && v !is ViewGroup
        }
        assertTrue("letters found", letters.size >= 26)
        letters.forEach { v ->
            val top = (v.background as KeycapDrawable).newYearLegendTop!!.invoke()
            assertTrue("legend top $top inside the key of height ${v.height}", top > 0f && top < v.height * 0.75f)
        }
        // Every key its own drift.
        val seeds = letters.map { (it.background as KeycapDrawable).newYearSeed!!.invoke() }
        assertEquals(seeds.size, seeds.toSet().size)
    }

    @Test
    fun `other skins draw no New Year pictures`() {
        val root = build(null)
        assertNull(root.foreground)
        assertTrue(views(root).none { (it.background as? KeycapDrawable)?.newYearRole != null })
    }

    /** The English letters drawn in [skin] (the plain keyboard for null), laid out. */
    private fun build(skin: Skin?): ViewGroup {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val container = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        activity.setContentView(FrameLayout(activity).apply { addView(container, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) })
        val keyboard = DynamicKeyboardView(activity) { }
        val plain = KeyboardStyle(entrance = false, showHints = false)
        keyboard.style = if (skin == null) plain else plain.withSkin(skin)
        keyboard.buildInto(container, KeyboardLoader.load(context, KeyboardLanguage.all(context).first().resId))
        keyboard.pauseLights()
        idle()
        return container
    }

    private fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()
}
