package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.backup.AppBackupStore
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.backup.BackupFile
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.ui.lens.LensDrawable
import com.github.dm17ryk.smartaikeyboard.ime.OneHandedMode
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** Blank keys (#50): no legend on the letters page, in every shape and skin; the function keys and the names stay. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF) // the JVM's JCE for the backup, see BackupFileTest
class BlankKeysTest {

    private val app: Context = ApplicationProvider.getApplicationContext()
    private val plain = KeyboardStyle(entrance = false)

    private fun on(style: KeyboardStyle, device: Device = Device.PHONE, language: String = "en", hand: OneHandedMode = OneHandedMode.OFF, check: (KeyboardHarness) -> Unit) {
        applyScreen(device, Look.LIGHT)
        StylePrefs.save(app, style)
        KeyboardHarness(Look.LIGHT).use { it.start(language, hand); check(it) }
    }

    /** What the keys show, as drawn: the texts, and how many icons. */
    private fun texts(k: KeyboardHarness): List<String> =
        descendants(k.keysContainer).filterIsInstance<TextView>().filter { it.alpha > 0f && it.text.isNotBlank() }.map { it.text.toString() }.toList()
    /** The legends among them: the space bar has the language and its arrows, and one key the way to the digits. */
    private fun legends(k: KeyboardHarness, language: String = "en"): List<String> = texts(k) - setOf("123", "‹", "›", mapOf("en" to "English", "ru" to "Русский", "he" to "עברית").getValue(language))
    private fun icons(k: KeyboardHarness): Int = descendants(k.keysContainer).filterIsInstance<ImageView>().count { it.alpha > 0f && it.drawable != null }
    /** The comma's small microphone (#1281): a mark as the other keys' small symbols, so blank keys have none. */
    private fun marks(k: KeyboardHarness): Int = descendants(k.keysContainer).filterIsInstance<ImageView>().count { icon ->
        val key = icon.parent as ViewGroup
        (0 until key.childCount).any { (key.getChildAt(it) as? TextView)?.text?.toString() == "," }
    }

    /** Every key's place in the keyboard. */
    private fun places(k: KeyboardHarness): List<List<Int>> = descendants(k.keysContainer).filter { it.background != null && it !== k.keysContainer }
        .map { v -> IntArray(2).also(v::getLocationInWindow).toList() + listOf(v.width, v.height) }.toList()

    private fun names(k: KeyboardHarness): List<String> =
        descendants(k.keysContainer).filter { it is ViewGroup }.mapNotNull { it.contentDescription?.toString() }.toList()

    private fun blank(what: String, style: KeyboardStyle, device: Device = Device.PHONE, language: String = "en", hand: OneHandedMode = OneHandedMode.OFF) {
        var before = emptyList<List<Int>>(); var iconsBefore = 0
        on(style, device, language, hand) { before = places(it); iconsBefore = icons(it) - marks(it); assertEquals("$what: the mark", 1, marks(it)) }
        on(style.copy(blankKeys = true), device, language, hand) { k ->
            assertEquals("$what: legends", emptyList<String>(), legends(k, language))
            assertTrue("$what: the page key", "123" in texts(k))
            assertEquals("$what: icons", iconsBefore, icons(k))
            assertEquals("$what: no mark", 0, marks(k))
            assertEquals("$what: places", before, places(k))
            val letters = TestData.spec(language).letterRows.flatMap { row -> row.keys.map { it.label } }
            assertEquals("$what: names", emptyList<String>(), letters - names(k).map { it.lowercase() }.toSet())
        }
    }

    @Test
    fun `no key has a letter, in every shape of the keyboard`() {
        for (language in listOf("en", "ru", "he")) blank("phone $language", plain, language = language)
        blank("sideways", plain, Device.PHONE_LAND)
        blank("one hand", plain, hand = OneHandedMode.LEFT)
        blank("large keys", plain.withLargeKeys())
        blank("large keys with digits", plain.withLargeKeys().withNumberRow(true))
        blank("tablet", plain, Device.TABLET8)
        blank("tablet sideways", plain, Device.TABLET8_LAND)
    }

    @Test
    fun `no key has a letter in any skin`() {
        for (skin in Skins.ALL) on(plain.withSkin(skin).copy(blankKeys = true)) { k ->
            assertEquals(skin.id, emptyList<String>(), legends(k))
            assertTrue(skin.id, icons(k) >= 4)
        }
    }

    @Test
    fun `the symbols pages keep their symbols`() = on(plain.copy(blankKeys = true)) { k ->
        k.showDigits(); idle()
        assertTrue(texts(k).size > 20)
        k.showSymbols(); idle()
        assertTrue(texts(k).size > 20)
        k.showLetters(); idle()
        assertEquals(emptyList<String>(), legends(k))
    }

    @Test
    fun `a screen reader has every key's name, a capital with Shift on`() = on(plain.copy(blankKeys = true)) { k ->
        val before = names(k)
        assertTrue(before.containsAll(listOf("1", "0", ",", ".")))
        k.keyboardView.setAutoShift(true); idle()
        val after = names(k)
        assertEquals(before.size, after.size)
        assertTrue("$before then $after", ("q" in before) != ("q" in after) && ("Q" in before) != ("Q" in after))
    }

    /** What the lens shows with the finger on each key it can pick, and the lettering left on the keys meanwhile. */
    private fun lenses(style: KeyboardStyle, device: Device, language: String): Pair<List<Pair<String, IntArray>>, List<String>> {
        var seen: Pair<List<Pair<String, IntArray>>, List<String>>? = null
        on(style, device, language) { k ->
            val keys = k.keysContainer
            fun drawn(): IntArray {
                val picture = Bitmap.createBitmap(keys.width, keys.height, Bitmap.Config.ARGB_8888)
                keys.draw(Canvas(picture))
                return IntArray(keys.width * keys.height).also { picture.getPixels(it, 0, keys.width, 0, 0, keys.width, keys.height) }
            }
            val before = drawn()
            val shown = k.keyboardView.lensTargetsForTests.toList().map { target ->
                assertTrue(k.keyboardView.lensForTests.showAt({ it === target }))
                val frame = checkNotNull(k.keyboardView.lensForTests.frame)
                val picture = Bitmap.createBitmap(keys.width, keys.height, Bitmap.Config.ARGB_8888)
                keys.draw(Canvas(picture))
                // Inside the rim and the round corners: around them the keys themselves show.
                val radius = minOf(frame.width, frame.height) * LensDrawable.CORNER_SHARE
                val inset = (0.3f * radius + LensDrawable.RIM_OUTER_DP * keys.resources.displayMetrics.density).toInt() + 1
                val w = frame.width.toInt() - 2 * inset
                val h = frame.height.toInt() - 2 * inset
                val pixels = IntArray(w * h).also { picture.getPixels(it, 0, w, frame.left.toInt() + inset, frame.top.toInt() + inset, w, h) }
                target.label() to pixels
            }
            k.keyboardView.closeLens()
            assertArrayEquals("the keys after the lens", before, drawn())
            seen = shown to legends(k, language)
        }
        return checkNotNull(seen)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // the keys' pixels
    fun `the lens shows the letter of every blank key, and the keys stay blank`() {
        // Without the corner hints, which blank keys do not have either: the lens then looks the same with and without.
        val lettered = plain.copy(showHints = false)
        val shapes = listOf(
            Triple(Device.PHONE, "en", lettered),
            Triple(Device.PHONE, "ru", lettered),
            Triple(Device.PHONE, "he", lettered),
            Triple(Device.TABLET8, "en", lettered),
            Triple(Device.PHONE, "en", lettered.withLargeKeys().withNumberRow(true)),
            // Skins whose faces make way for a letter, and lift one with a tail (#598).
            Triple(Device.PHONE, "ru", lettered.withSkin(checkNotNull(Skins.byId("watch_dial")))),
            Triple(Device.PHONE, "ru", lettered.withSkin(checkNotNull(Skins.byId("pearl_rose")))),
        )
        for ((device, language, style) in shapes) {
            val what = "$device $language large=${style.largeKeysLayout} ${style.skin}"
            val (with, _) = lenses(style, device, language)
            val (blank, left) = lenses(style.copy(blankKeys = true), device, language)
            assertTrue("$what: the comma and the full stop are picked too", with.map { it.first }.containsAll(listOf(",", ".")))
            assertEquals(what, with.map { it.first }, blank.map { it.first })
            assertEquals("$what: keys the lens shows otherwise", emptyList<String>(), with.indices.filterNot { with[it].second.contentEquals(blank[it].second) }.map { with[it].first })
            assertEquals(what, emptyList<String>(), left)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // the keys' pixels
    fun `the keyboard stays blank while the lens is open, and a gem key keeps its stones`() {
        for (id in listOf("", "diamond_platinum")) {
            val style = (Skins.byId(id)?.let { plain.withSkin(it) } ?: plain).copy(blankKeys = true)
            on(style) { k ->
                val keys = k.keysContainer
                fun drawn() = Bitmap.createBitmap(keys.width, keys.height, Bitmap.Config.ARGB_8888).also { keys.draw(Canvas(it)) }
                fun built() = descendants(keys).mapNotNull { it.background as? KeycapDrawable }.sumOf { it.gemBuilds }
                val before = drawn()
                val targets = k.keyboardView.lensTargetsForTests.toList()
                fun tour() = targets.forEach { target ->
                    assertTrue(k.keyboardView.lensForTests.showAt({ it === target }))
                    assertEquals("$id ${target.label()}: letters on the keys", emptyList<String>(), legends(k))
                    val frame = checkNotNull(k.keyboardView.lensForTests.frame)
                    val open = drawn()
                    // Everything but the lens, with its rim and shadow, and the key under the finger's own row.
                    val far = (LENS_ROUND_DP * keys.resources.displayMetrics.density).toInt()
                    val end = (frame.top.toInt() - far).coerceIn(0, keys.height)
                    val from = (frame.top + frame.height).toInt() + far + keys.height / 4
                    for (y in (0 until end) + (from until keys.height)) for (x in 0 until keys.width step 3) {
                        assertEquals("$id ${target.label()}: at $x, $y", before.getPixel(x, y), open.getPixel(x, y))
                    }
                    k.keyboardView.closeLens()
                    assertTrue("$id ${target.label()}: as before the lens", before.sameAs(drawn()))
                }
                tour()
                val once = built()
                tour()
                assertEquals("$id: stones built on a second round (#1203)", once, built())
                assertTrue("$id: $once stones", (id == "") == (once == 0))
            }
        }
    }

    @Test
    fun `the setting is off at first, kept, and a backup brings it back`() {
        assertFalse(KeyboardStyle.fromMap(emptyMap()).blankKeys)
        val mine = KeyboardStyle(blankKeys = true)
        StylePrefs.save(app, mine)
        assertEquals(mine, StylePrefs.load(app))
        val bytes = BackupFile.write(AppBackupStore.collect(app), null)
        StylePrefs.save(app, KeyboardStyle())
        AppBackupStore.restore(app, BackupContents.plan(BackupFile.read(bytes, null, BackupContents.schema)))
        assertEquals(mine, StylePrefs.load(app))
        on(KeyboardStyle(entrance = false)) { k -> assertTrue("as before without it", names(k).none { it == "q" || it == "Q" } && texts(k).size > 30) }
    }

    private companion object {
        /** How far round the lens its rim and shadow reach, generously. */
        const val LENS_ROUND_DP = 24f
    }
}
