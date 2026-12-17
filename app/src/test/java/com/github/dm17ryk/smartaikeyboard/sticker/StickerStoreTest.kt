package com.github.dm17ryk.smartaikeyboard.sticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The user's stickers live as PNG files in one private folder (#541), newest first. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StickerStoreTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @After
    fun wipe() {
        File(ctx.filesDir, StickerStore.DIR).deleteRecursively()
    }

    /** A red disc on a see-through square. */
    private fun disc(size: Int = 40): Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
        val r = size / 2f
        for (y in 0 until size) for (x in 0 until size) {
            val dx = x + 0.5f - r
            val dy = y + 0.5f - r
            setPixel(x, y, if (dx * dx + dy * dy <= (r - 2) * (r - 2)) Color.RED else Color.TRANSPARENT)
        }
    }

    @Test
    fun `a saved sticker comes back with its see-through parts`() {
        val id = StickerStore.save(ctx, disc())
        assertNotNull(id)
        assertEquals(listOf(id), StickerStore.list(ctx))
        val back = StickerStore.load(ctx, id!!, maxSide = 512)!!
        assertEquals(40, back.width)
        assertEquals(0, Color.alpha(back.getPixel(0, 0)))
        assertEquals(Color.RED, back.getPixel(20, 20))
    }

    @Test
    fun `stickers are listed newest first`() {
        val first = StickerStore.save(ctx, disc())!!
        val second = StickerStore.save(ctx, disc())!!
        val third = StickerStore.save(ctx, disc())!!
        assertEquals(listOf(third, second, first), StickerStore.list(ctx))
    }

    @Test
    fun `a big sticker loads smaller when asked`() {
        val id = StickerStore.save(ctx, disc(400))!!
        val small = StickerStore.load(ctx, id, maxSide = 100)!!
        assertTrue(small.width <= 100 && small.height <= 100)
    }

    @Test
    fun `a deleted sticker is gone`() {
        val keep = StickerStore.save(ctx, disc())!!
        val gone = StickerStore.save(ctx, disc())!!
        assertTrue(StickerStore.delete(ctx, gone))
        assertEquals(listOf(keep), StickerStore.list(ctx))
        assertNull(StickerStore.load(ctx, gone, maxSide = 512))
        assertFalse(StickerStore.delete(ctx, gone))
    }

    @Test
    fun `ids are plain letters and digits`() {
        val id = StickerStore.save(ctx, disc())!!
        assertTrue(id, id.matches(Regex("[a-z0-9]+")))
    }

    @Test
    fun `half-written and foreign files are not stickers`() {
        val id = StickerStore.save(ctx, disc())!!
        val dir = File(ctx.filesDir, StickerStore.DIR)
        File(dir, "abc.png.part").writeText("half")
        File(dir, "notes.txt").writeText("x")
        File(dir, "Bad-Name.png").writeText("x")
        assertEquals(listOf(id), StickerStore.list(ctx))
    }

    @Test
    fun `an id that is not ours reaches nothing outside the folder`() {
        val outside = File(ctx.filesDir, "secret.png").apply { writeText("keep me") }
        assertNull(StickerStore.load(ctx, "../secret", maxSide = 512))
        assertFalse(StickerStore.delete(ctx, "../secret"))
        assertFalse(StickerStore.delete(ctx, ""))
        assertTrue(outside.isFile)
        outside.delete()
    }
}
