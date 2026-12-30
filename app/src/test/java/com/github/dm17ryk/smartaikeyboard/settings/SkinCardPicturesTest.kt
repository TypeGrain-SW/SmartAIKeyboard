package com.github.dm17ryk.smartaikeyboard.settings

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Keys & look draws only the skin cards near the screen, and renders their decks off the main thread (#632). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xhdpi")
class SkinCardPicturesTest {
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val queued = ArrayDeque<Runnable>()
    private val worker = SkinCardPictures.worker

    @Before
    fun queueRenders() {
        SkinCardPictures.worker = Executor { queued += it }
    }

    @After
    fun giveWorkerBack() {
        SkinCardPictures.worker = worker
    }

    @Test
    fun `the page opens with plain cards of their final size, and renders no deck on the main thread`() = onKeysPage { page ->
        val renders = DeckDrawable.renders
        page.frame()
        val patterned = page.rows.filter { it.deck?.flat == false }
        assertTrue(patterned.isNotEmpty())
        patterned.forEach { assertFalse("a card is drawn without its deck", it.shown) }
        assertEquals(renders, DeckDrawable.renders)
        assertEquals("one render at a time", 1, queued.size)
        val sizes = page.rows.map { it.width to it.height }
        page.settle()
        assertEquals("the page jumped", sizes, page.rows.map { it.width to it.height })
    }

    @Test
    fun `a card not shown yet has no keycaps, and a change of the keys reaches it when it is shown`() = onKeysPage { page ->
        page.settle()
        val last = page.rows.last()
        assertNotNull(page.rows.first().getChildAt(0).background)
        assertNull("keycaps were made for a card nobody sees", last.getChildAt(0).background)
        page.scrollTo(last)
        val cap = last.getChildAt(0).background
        assertNotNull(cap)
        page.scrollTo(page.rows.first())
        assertFalse(last.shown)
        val s = page.activity.style
        page.activity.update(s.copy(mechanical = !s.mechanical))
        page.scrollTo(last)
        assertNotSame("the card kept its old keys", cap, last.getChildAt(0).background)
    }
    @Test
    fun `only the cards near the screen are drawn, and scrolling brings the others`() = onKeysPage { page ->
        page.settle()
        assertTrue(page.rows.first().shown)
        assertFalse(page.rows.last().shown)
        assertTrue("${page.rows.count { it.shown }} cards are drawn", page.rows.count { it.shown } < page.rows.size / 2)

        page.scrollTo(page.rows.last())
        assertTrue(page.rows.last().shown)
        assertFalse("a card far away stays drawn", page.rows.first().shown)
    }

    @Test
    fun `a shown card is, pixel for pixel, the card drawn at once`() = onKeysPage { page ->
        for (id in listOf(Skins.ALL.first().id, Skins.ALL.last { it.deck != null }.id)) {
            val i = Skins.ALL.indexOfFirst { it.id == id }
            page.scrollTo(page.rows[i])
            val row = page.rows[i]
            // The same keys on the deck as the keyboard renders it.
            val alone = page.activity.skinSample(Skins.ALL[i], KeyboardStyle().withSkin(Skins.ALL[i]))
            alone.measure(exactly(row.width), exactly(row.height))
            alone.layout(0, 0, row.width, row.height)
            assertTrue(id, picture(alone).sameAs(picture(row)))
        }
    }

    @Test
    fun `scrolling the whole list keeps to the limit, and a page not seen holds nothing`() = onKeysPage { page ->
        var most = 0
        for (row in page.rows) {
            page.scrollTo(row)
            most = maxOf(most, page.pictures.heldBytes)
        }
        assertTrue("held $most bytes", most in 1..SkinCardPictures.CACHE_BYTES)
        page.controller.pause().stop()
        idle()
        assertEquals(0, page.pictures.heldBytes)
        page.controller.start().resume()
        page.settle()
        assertTrue("the cards did not come back", page.rows.last().shown)
    }

    @Test
    fun `short of memory, only the cards on the screen keep their decks`() = onKeysPage { page ->
        page.settle()
        val before = page.pictures.heldBytes
        @Suppress("DEPRECATION")
        page.pictures.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        val after = page.pictures.heldBytes
        assertTrue("$before then $after bytes", after in 1 until before)
        assertTrue(page.rows.first().shown)
    }

    private fun exactly(px: Int) = View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY)

    private fun picture(v: View): Bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }

    private inner class Page(val controller: ActivityController<SettingsActivity>) {
        val activity: SettingsActivity = controller.get()
        val root: View = activity.window.decorView
        val rows = descendants(root).filterIsInstance<SampleRow>().toList()
        val pictures: SkinCardPictures = SkinCardPictures.of(rows.first())!!
        private val scroll = descendants(root).filterIsInstance<ScrollView>().first()

        /** The test's window draws no frame by itself. */
        fun frame() {
            idle()
            root.viewTreeObserver.dispatchOnPreDraw()
        }

        /** Frames and renders until nothing more is asked for. */
        fun settle() {
            frame()
            while (queued.isNotEmpty()) {
                queued.removeFirst().run()
                frame()
            }
            assertTrue("a card near the screen is not drawn", pictures.settled)
        }

        fun scrollTo(row: SampleRow) {
            val at = android.graphics.Rect(0, 0, row.width, row.height)
            (scroll.getChildAt(0) as android.view.ViewGroup).offsetDescendantRectToMyCoords(row, at)
            scroll.scrollTo(0, at.top)
            settle()
        }
    }

    private fun onKeysPage(check: (Page) -> Unit) {
        FirstRunHelp.step(app).markShown()
        StylePrefs.save(app, KeyboardStyle())
        val intent = Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.KEYS.name)
        Robolectric.buildActivity(SettingsActivity::class.java, intent).use { controller ->
            controller.setup()
            idle()
            check(Page(controller))
        }
        idle()
    }
}
