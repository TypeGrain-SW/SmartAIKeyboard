package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.graphics.Rect
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.backup.AppBackupStore
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.backup.BackupFile
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardWindow
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode

/** The gap between the rows and the empty space under the keyboard (#26), in every shape of the keyboard. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF) // the JVM's JCE for the backup, see BackupFileTest
class RowGapAndSpaceBelowTest {

    private val app: Context = ApplicationProvider.getApplicationContext()

    /** A screen, a hand and the style both settings are tried on. */
    private data class Shape(val name: String, val device: Device, val style: KeyboardStyle = plain, val hand: OneHandedMode = OneHandedMode.OFF)

    private val shapes = listOf(
        Shape("phone", Device.PHONE),
        Shape("sideways", Device.PHONE_LAND),
        Shape("one hand", Device.PHONE, hand = OneHandedMode.RIGHT),
        Shape("large keys", Device.PHONE, plain.withLargeKeys()),
        Shape("kept keys", Device.PHONE, plain.copy(responsiveKeys = false, heightPct = 130)),
        Shape("case", Device.PHONE, plain.withCase(KeyboardCase.WOOD)),
        Shape("tablet", Device.TABLET8),
        Shape("tablet sideways", Device.TABLET8_LAND),
        Shape("large tablet sideways", Device.TABLET10_LAND),
    )

    /** What is measured of a keyboard: the rows' centres, the keys' width, and what the corrector is told. */
    private class Seen(val centres: List<Double>, val widthPx: Int, val stretch: Double, val heightPx: Int)

    private fun seen(shape: Shape, style: KeyboardStyle, nav: Int = 0): Seen {
        applyScreen(shape.device, Look.LIGHT)
        StylePrefs.save(app, style)
        return KeyboardHarness(Look.LIGHT).use { k ->
            k.start("en", shape.hand)
            val keys = k.keysContainer
            ViewCompat.dispatchApplyWindowInsets(
                k.input, WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, nav)).build(),
            )
            k.input.requestLayout()
            idle()
            val density = keys.resources.displayMetrics.density
            val space = (style.spaceBelowDp * density).toInt()
            assertEquals("${shape.name}: the room under the keys", nav + space + KeyboardSize.caseFramePx(style, density), keys.paddingBottom)
            val rows = (0 until keys.childCount).mapNotNull { keys.getChildAt(it) as? ViewGroup }
            assertTrue("${shape.name}: a key is in the space below", rows.last().bottom <= keys.height - keys.paddingBottom)
            // The settings' photo frame measures the same area; the bar here is told to the keys only, not to the display.
            val window = KeyboardWindow.area(k.window).copy(navBottomPx = 0)
            if (shape.hand == OneHandedMode.OFF) {
                assertEquals("${shape.name}: frame's height", KeyboardSize.backdropHeightPx(style, density, window, 0), keys.height - nav)
                assertEquals("${shape.name}: frame's width", KeyboardSize.backdropWidthPx(style, density, window), keys.width)
            }
            val centres = rows.map { row ->
                val label = descendants(row).filterIsInstance<TextView>().first { it.text.isNotEmpty() }
                var key: ViewGroup = label.parent as ViewGroup
                while (key.parent !== row) key = key.parent as ViewGroup
                val cap = key.getChildAt(0)
                val at = Rect(0, 0, cap.width, cap.height)
                keys.offsetDescendantRectToMyCoords(cap, at)
                (at.top + at.bottom) / 2.0
            }
            Seen(centres, keys.width, k.keyboardView.rowStretch(k.keyboardView.letterPage(TestData.spec("en"))), keys.height)
        }
    }

    @Test
    fun `the corrector has the rows as far apart as the screen draws them`() {
        for (shape in shapes) {
            val usual = seen(shape, shape.style)
            for (gap in if (shape.name == "phone") listOf(0, 3, 10, 16) else listOf(0, 16)) {
                val now = seen(shape, shape.style.withRowGap(gap))
                val what = "${shape.name}, rows $gap dp apart"
                assertEquals("$what: the keys keep their width", usual.widthPx, now.widthPx)
                // The first two rows of letters, below the digits where they are shown: rows of equal height.
                val drawn = (now.centres[2] - now.centres[1]) / (usual.centres[2] - usual.centres[1])
                val told = now.stretch / usual.stretch
                assertEquals("$what: drawn $drawn, the corrector's $told", drawn, told, 0.02)
                assertTrue("$what moved the wrong way", if (gap > 6) drawn > 0.99 else drawn < 1.01)
            }
        }
    }

    @Test
    fun `the space below lifts the keys over the navigation bar's room and covers none`() {
        for (shape in shapes) for (nav in listOf(0, 63)) {
            val usual = seen(shape, shape.style, nav)
            val now = seen(shape, shape.style.copy(spaceBelowDp = 40), nav)
            assertEquals("${shape.name}: rows", usual.centres.size, now.centres.size)
            assertTrue("${shape.name}: the keyboard is not taller", now.heightPx > usual.heightPx)
        }
    }

    @Test
    fun `every skin puts the rows where the plain keys are`() {
        val phone = shapes.first()
        fun set(s: KeyboardStyle) = s.copy(entrance = false, spaceBelowDp = 24).withRowGap(14)
        val plainCentres = seen(phone, set(plain)).centres
        for (skin in Skins.ALL) {
            val style = set(KeyboardStyle().withSkin(skin))
            val frame = KeyboardSize.caseFramePx(style, app.resources.displayMetrics.density)
            assertEquals(skin.id, plainCentres.map { it + frame }, seen(phone, style).centres)
        }
    }

    @Test
    fun `at first the rows follow the space between keys and nothing is below`() {
        val fresh = KeyboardStyle.fromMap(emptyMap())
        assertEquals(0, fresh.spaceBelowDp)
        for (gap in KeyboardStyle.GAP_RANGE) {
            val s = fresh.copy(gapDp = gap)
            assertEquals(gap + 2, s.rowGapShownDp)
            assertTrue(s.rowGapShownDp in KeyboardStyle.ROW_GAP_RANGE)
            assertEquals("the usual gap picked again follows the keys", s, s.withRowGap(12.coerceAtMost(gap + 9)).withRowGap(gap + 2))
        }
    }

    @Test
    fun `both are kept, and a backup brings them back`() {
        val mine = KeyboardStyle(gapDp = 5, rowGapDp = 12, spaceBelowDp = 30)
        StylePrefs.save(app, mine)
        assertEquals(mine, StylePrefs.load(app))
        val bytes = BackupFile.write(AppBackupStore.collect(app), null)
        StylePrefs.save(app, KeyboardStyle())
        AppBackupStore.restore(app, BackupContents.plan(BackupFile.read(bytes, null, BackupContents.schema)))
        assertEquals(mine, StylePrefs.load(app))
        // A value from elsewhere becomes one the sliders offer.
        val odd = KeyboardStyle.fromMap(mapOf(KeyboardStyle.ROW_GAP to "99", KeyboardStyle.SPACE_BELOW to "31"))
        assertEquals(16, odd.rowGapDp)
        assertEquals(30, odd.spaceBelowDp)
    }

    private companion object {
        val plain = KeyboardStyle(entrance = false)
    }
}