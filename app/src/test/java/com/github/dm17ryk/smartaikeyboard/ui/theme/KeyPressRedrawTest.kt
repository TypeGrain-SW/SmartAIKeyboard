package com.github.dm17ryk.smartaikeyboard.ui.theme

import android.R
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RenderNode
import android.graphics.drawable.Drawable
import android.os.Looper
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration
import java.util.concurrent.TimeUnit

/** A pressed key is drawn again only when it looks another way (#1143): what is on the screen is always the key as it is now. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real pixels
class KeyPressRedrawTest {

    init {
        // Frames come 16 ms apart, as on a phone; by default an animation is over at once.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME_MS))
    }

    /** A key on a screen that draws it again only when it asks. */
    private class Screen(val what: String, val cap: KeycapDrawable) : Drawable.Callback {
        private var asked = true
        private val chip = RenderNode("key").apply { setPosition(0, 0, W, H) }
        private var shown = picture()
        var draws = 0
            private set
        /** Whether the key is drawn from pictures of its parts while it moves. */
        var inParts = false
            private set

        init { cap.callback = this; cap.setBounds(0, 0, W, H); frame(); draws = 0 }

        override fun invalidateDrawable(who: Drawable) { asked = true }
        override fun scheduleDrawable(who: Drawable, what: Runnable, at: Long) = Unit
        override fun unscheduleDrawable(who: Drawable, what: Runnable) = Unit

        private fun picture() = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { cap.draw(Canvas(it)) }

        fun frame() {
            val now = picture()
            val parts = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            if (cap.drawInParts(Canvas(parts))) { inParts = true; assertTrue("$what: another key in its parts", parts.sameAs(now)) }
            if (asked) {
                asked = false
                shown = now
                draws++
                // As the view does it, on the graphics chip's canvas.
                cap.draw(chip.beginRecording())
                chip.endRecording()
            } else assertTrue("$what: the screen shows an old picture", shown.sameAs(now))
        }

        fun run(ms: Long) {
            for (i in 0 until ms / FRAME_MS) { shadowOf(Looper.getMainLooper()).idleFor(FRAME_MS, TimeUnit.MILLISECONDS); frame() }
        }

        fun press(down: Boolean) { cap.state = if (down) intArrayOf(R.attr.state_pressed) else intArrayOf() }
    }

    /** Presses and lets go of a key of [style]; how many times it was drawn. */
    private fun tap(what: String, style: KeyboardStyle, role: KeyRole): Int {
        val palette = if (role == KeyRole.ENTER) style.theme.accent else style.theme.letter
        val screen = Screen("$what $role", style.keycap(palette, DENSITY, role, "q".hashCode()))
        val rest = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { screen.cap.draw(Canvas(it)) }
        screen.press(true)
        screen.run(80)
        assertFalse("$what $role held: drawn itself, not from its pictures", screen.cap.picturesShown)
        screen.press(false)
        screen.run(480)
        assertFalse("$what $role at rest: drawn itself, not from its pictures", screen.cap.picturesShown)
        val after = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { screen.cap.draw(Canvas(it)) }
        assertTrue("$what $role: as before the press", rest.sameAs(after))
        return screen.draws
    }

    @Test
    fun `the screen shows the key as it is, in every frame of a press, on every skin`() {
        for (skin in Skins.ALL) for (role in listOf(KeyRole.LETTER, KeyRole.ENTER)) {
            val style = KeyboardStyle().withSkin(skin)
            assertTrue("${skin.id} $role: a press is seen", tap(skin.id, style, role) > 0)
            tap("${skin.id} mechanical", style.copy(mechanical = true), role)
        }
        for (shape in KeyShape.entries) tap(shape.name, KeyboardStyle().withShape(shape), KeyRole.LETTER)
    }

    @Test
    fun `heavy skins are drawn from pictures while a key moves, never while it stands still`() {
        for (id in listOf("bubble_soap", "diamond_platinum")) {
            val style = KeyboardStyle().withSkin(checkNotNull(Skins.byId(id)) { id })
            val screen = Screen(id, style.keycap(style.theme.letter, DENSITY, KeyRole.LETTER, 7))
            assertTrue("$id: in parts", screen.inParts)
            assertFalse("$id at rest", screen.cap.picturesShown)
            screen.press(true); screen.run(32)
            assertTrue("$id on the way down", screen.cap.picturesShown)
            screen.run(80)
            assertFalse("$id held", screen.cap.picturesShown)
            screen.press(false); screen.run(32)
            assertTrue("$id on the way up", screen.cap.picturesShown)
            screen.run(480)
            assertFalse("$id at rest again", screen.cap.picturesShown)
        }
    }

    @Test
    fun `a flat key is drawn only for the few steps its color takes`() {
        val soap = KeyboardStyle().withSkin(checkNotNull(Skins.byId("bubble_soap")))
        val draws = tap("soap", soap, KeyRole.LETTER)
        assertTrue("$draws times", draws in 1..MOST_STEPS)
        // A keycap that moves is drawn all the way.
        val moving = tap("SA", KeyboardStyle().withShape(KeyShape.SA), KeyRole.LETTER)
        assertTrue("$moving times", moving > MOST_STEPS)
    }

    @Test
    fun `a key pressed again before it is up ends up at rest`() {
        val style = KeyboardStyle().withSkin(checkNotNull(Skins.byId("bubble_soap")))
        val screen = Screen("soap", style.keycap(style.theme.letter, DENSITY, KeyRole.LETTER, 7))
        val rest = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { screen.cap.draw(Canvas(it)) }
        repeat(3) { screen.press(true); screen.run(32); screen.press(false); screen.run(48) }
        screen.run(480)
        assertEquals(true, rest.sameAs(Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { screen.cap.draw(Canvas(it)) }))
    }

    private companion object {
        const val FRAME_MS = 16L
        const val W = 112
        const val H = 66
        const val DENSITY = 1.5f
        /** Down and up; the 80 ms down and the release are some 12 frames. */
        const val MOST_STEPS = 9
    }
}
