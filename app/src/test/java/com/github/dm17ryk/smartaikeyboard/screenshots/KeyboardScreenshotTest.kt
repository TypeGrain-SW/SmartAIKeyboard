package com.github.dm17ryk.smartaikeyboard.screenshots

import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.engine.Emoticons
import com.github.dm17ryk.smartaikeyboard.ime.ArtChoices
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardMode
import com.github.dm17ryk.smartaikeyboard.ime.TestPacks
import com.github.dm17ryk.smartaikeyboard.ime.Tool
import com.github.dm17ryk.smartaikeyboard.ime.Tools
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import com.github.dm17ryk.smartaikeyboard.translate.Luma
import com.github.dm17ryk.smartaikeyboard.ui.ToolsGridView
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyShape
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.StylePrefs
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/** What the keyboard shows in an image, and in which layout language. */
enum class KeyboardScreen(
    val id: String,
    val language: String = "en",
    val keys: Boolean = true,
    /** The app of the field the keyboard opens in. */
    val app: String = KeyboardHarness.NOTES_APP,
    /** The comma and period keys beside the space bar (#119), as set in Typing. */
    val commaKey: Boolean = true,
    val periodKey: Boolean = true,
    /** The keyboard's height and whether the keys follow it (#25), as set in Keys & look or by the grabber. */
    val heightPct: Int = 100,
    val responsiveKeys: Boolean = true,
    /** The Letter size setting, in percent. */
    val legendPct: Int = 100,
    /** The large keys layout (#387), as set on the Size page. */
    val largeKeysLayout: Boolean = false,
    /** The Number row setting of the usual layout and of the large keys layout (#387). */
    val numberRow: Boolean = true,
    val largeNumberRow: Boolean = false,
    /** The sign kept on the currency key (#41), as set in Typing; null is Automatic, by the language. */
    val currencyKey: String? = null,
    /** The picture behind the keys (#163), with its see-through glass keys. */
    val backdrop: Backdrop = Backdrop.NONE,
    /** The key shape picked in Keys & look; null keeps the default. */
    val shape: KeyShape? = null,
    /** Realistic mechanical keycaps, as set in Keys & look. */
    val mechanical: Boolean = false,
    /** Lens mode for low vision (#401), as the Lens tool switches it. */
    val lensMode: Boolean = false,
    /** The finger in lens mode on the key labelled or named so (#401), the lens above it; null for none. */
    val lensOver: String? = null,
    /** With [lensOver], that key's extra characters open and the finger on this one of them (#401); -1 for none. */
    val lensExtra: Int = -1,
    /** Downloaded languages (#981) that are on after the bundled ones: a page has the letters of all of its alphabet. */
    val packs: List<String> = emptyList(),
    /** The split keyboard (#1123): two halves at the edges. */
    val split: Boolean = false,
    /** The skin worn (#494), by its id; null for none. */
    val skin: String? = null,
) {
    LETTERS_EN("letters_en"),
    LETTERS_HE("letters_he", language = "he"),
    LETTERS_RU("letters_ru", language = "ru"),
    DIGITS("digits"),
    SYMBOLS("symbols"),
    ONE_HANDED("one_handed"),
    EMOJI("emoji", keys = false),
    /** Every tool as a tile: the toolbar's grid button. */
    TOOLS("tools", keys = false),
    /** The same with lens mode on (#401): the Lens tile filled, as a switch that is on. */
    TOOLS_LENS_ON("tools_lens_on", keys = false, lensMode = true),
    /** The same in Russian (#600): the tool names are translated, and fit their tiles. */
    TOOLS_RU("tools_ru", language = "ru", keys = false),
    /** The keyboard's modes as tiles (#1123), the one in use filled: the Keyboard mode tool. */
    MODES("modes", keys = false),
    /** The open tool row above the keys: X, the pinned tools (#289's defaults), More, Hide. */
    TOOL_ROW("tool_row"),
    /** One tool's panel in place of the keys: the editing panel. */
    EDIT_PANEL("edit_panel", keys = false),
    /** The clipboard panel (#22) with three cards, one pinned, and its bar: ABC as a key (#462), the note, Clear. */
    CLIPBOARD("clipboard", keys = false),
    /**
     * The same on a picture theme (#462): ABC in the function keys' palette. The harness draws no picture
     * behind the keys, so nothing shows through the glass here; AbcButtonTest checks it is see-through.
     */
    CLIPBOARD_PICTURE("clipboard_picture", keys = false, backdrop = Backdrop.SUNSET),
    /** The same with SA keycaps drawn as realistic mechanical ones: ABC takes the keys' shape (#462). */
    CLIPBOARD_SHAPE("clipboard_shape", keys = false, shape = KeyShape.SA, mechanical = true),
    /** The strip offering the text forms of 🙂 on the Hebrew keys: ":)" reads left to right (#288). */
    EMOTICON_OFFER_HE("emoticon_offer_he", language = "he"),
    /** The Fix & style panel with "Your own" chosen (#328): the field and the recent instructions. */
    STYLE_OWN("style_own", keys = false),
    /** The same panel in Russian after a model that did not load (#883): the message on as many lines as it needs. */
    STYLE_FAILED_RU("style_failed_ru", language = "ru", keys = false),
    /** The Translate panel in Hebrew asking for a language pack (#883): the message, its button and the Wi-Fi switch. */
    TRANSLATE_PACK_HE("translate_pack_he", language = "he", keys = false),
    /** Picture to art in Telegram (#300): its defaults, 24 columns in a code block, and the width slider. */
    PICTURE_ART("picture_art", keys = false, app = "org.telegram.messenger"),
    /** Picture to art 128 columns wide without a code block (#300): the status line warns the lines may wrap. */
    PICTURE_ART_WIDE("picture_art_wide", keys = false),
    /** The letters without the comma key (#119): the space bar reaches the emoji key. */
    NO_COMMA("no_comma", commaKey = false),
    /** The letters without the period key (#119): the space bar reaches Enter. */
    NO_PERIOD("no_period", periodKey = false),
    /** The letters without both (#119): the space bar fills the row between the emoji key and Enter. */
    NO_COMMA_PERIOD("no_comma_period", commaKey = false, periodKey = false),
    /** The same three on the Hebrew letters, right to left (#119). */
    NO_COMMA_HE("no_comma_he", language = "he", commaKey = false),
    NO_PERIOD_HE("no_period_he", language = "he", periodKey = false),
    NO_COMMA_PERIOD_HE("no_comma_period_he", language = "he", commaKey = false, periodKey = false),
    /** The 123 page with both turned off on the letters (#119): it keeps the comma and the period. */
    DIGITS_NO_COMMA_PERIOD("digits_no_comma_period", commaKey = false, periodKey = false),
    /** A keyboard at 130% with responsive keys (#25): the keys take all of it. */
    TALL("tall", heightPct = 130),
    /** The same height with responsive keys off (#25): the keys keep their size, the room is below them. */
    TALL_KEPT_KEYS("tall_kept_keys", heightPct = 130, responsiveKeys = false),
    /**
     * The tallest keyboard (#386): larger letters and icons on its taller keys, and on a wide window
     * wider keys; English, Hebrew right to left, and Russian, whose rows have the most letters.
     */
    LARGE_KEYS("large_keys", heightPct = 140),
    LARGE_KEYS_HE("large_keys_he", language = "he", heightPct = 140),
    LARGE_KEYS_RU("large_keys_ru", language = "ru", heightPct = 140),
    /** The tallest keyboard's other pages (#386): 123, symbols, the emoji panel, one-handed. */
    LARGE_DIGITS("large_digits", heightPct = 140),
    LARGE_SYMBOLS("large_symbols", heightPct = 140),
    LARGE_EMOJI("large_emoji", keys = false, heightPct = 140),
    LARGE_ONE_HANDED("large_one_handed", heightPct = 140),
    /** The Size page's Large keys preset (#386): 130% high, letters at 115% on top of the height's growth. */
    LARGE_KEYS_PRESET("large_keys_preset", heightPct = KeyboardStyle.LARGE_KEYS_HEIGHT_PCT, legendPct = KeyboardStyle.LARGE_KEYS_LEGEND_PCT),
    /**
     * The large keys layout (#387): no digit row, the letters in four rows of fewer, wider keys, the digits
     * in the top keys' corners; at 100% and with the Large keys preset, in English, Russian and Hebrew.
     * Where its keys would be too wide (a phone turned, a tablet) the standard layout stays.
     */
    LARGE_LAYOUT_EN("large_layout_en", largeKeysLayout = true),
    LARGE_LAYOUT_RU("large_layout_ru", language = "ru", largeKeysLayout = true),
    LARGE_LAYOUT_HE("large_layout_he", language = "he", largeKeysLayout = true),
    LARGE_LAYOUT_PRESET_EN("large_layout_preset_en", heightPct = KeyboardStyle.LARGE_KEYS_HEIGHT_PCT,
        legendPct = KeyboardStyle.LARGE_KEYS_LEGEND_PCT, largeKeysLayout = true),
    LARGE_LAYOUT_PRESET_RU("large_layout_preset_ru", language = "ru", heightPct = KeyboardStyle.LARGE_KEYS_HEIGHT_PCT,
        legendPct = KeyboardStyle.LARGE_KEYS_LEGEND_PCT, largeKeysLayout = true),
    LARGE_LAYOUT_PRESET_HE("large_layout_preset_he", language = "he", heightPct = KeyboardStyle.LARGE_KEYS_HEIGHT_PCT,
        legendPct = KeyboardStyle.LARGE_KEYS_LEGEND_PCT, largeKeysLayout = true),
    /** The same with Shift on: its capitals, the largest letters, moved down like the standard layout's. */
    LARGE_LAYOUT_CAPS_EN("large_layout_caps_en", heightPct = KeyboardStyle.LARGE_KEYS_HEIGHT_PCT,
        legendPct = KeyboardStyle.LARGE_KEYS_LEGEND_PCT, largeKeysLayout = true),
    LARGE_LAYOUT_CAPS_RU("large_layout_caps_ru", language = "ru", heightPct = KeyboardStyle.LARGE_KEYS_HEIGHT_PCT,
        legendPct = KeyboardStyle.LARGE_KEYS_LEGEND_PCT, largeKeysLayout = true),
    /** The large keys layout with its Number row on: the digit row above the four letter rows, the keyboard taller. */
    LARGE_LAYOUT_NUMBER_ROW_EN("large_layout_number_row_en", heightPct = KeyboardStyle.LARGE_KEYS_HEIGHT_PCT,
        legendPct = KeyboardStyle.LARGE_KEYS_LEGEND_PCT, largeKeysLayout = true, largeNumberRow = true),
    /** The usual layout with its Number row off: three letter rows, taller, the digits in the top keys' corners. */
    NO_NUMBER_ROW_EN("no_number_row_en", numberRow = false),
    NO_NUMBER_ROW_HE("no_number_row_he", language = "he", numberRow = false),
    /** The 123 page typing Russian, its currency key Automatic (#41): ₽ between # and _. */
    DIGITS_RU("digits_ru", language = "ru"),
    /** The 123 page typing Hebrew, Automatic (#41): ₪. */
    DIGITS_HE("digits_he", language = "he"),
    /** The 123 page typing English with € kept on the currency key (#41). */
    DIGITS_EURO("digits_euro", currencyKey = "€"),
    /**
     * Lens mode (#401): the finger on a letter of the lowest letter row, the lens above it showing the keys
     * twice their size with that key outlined; in English and in Hebrew, right to left. The emoji key is
     * in its place.
     */
    LENS_EN("lens_en", lensMode = true, lensOver = "b"),
    LENS_HE("lens_he", language = "he", lensMode = true, lensOver = "ב"),
    /** The finger on the top letter row: no room above it, so the lens is beside the finger. */
    LENS_TOP_EN("lens_top_en", lensMode = true, lensOver = "t"),
    /** A hold on "c" opened its extra characters, the finger on the second, enlarged in the lens. */
    LENS_EXTRAS_EN("lens_extras_en", lensMode = true, lensOver = "c", lensExtra = 1),
    /** The English page with Spanish, French, Polish and Swedish on (#981): what a long press of "a" offers, the finger on "à". */
    SHARED_EN("shared_en", lensMode = true, lensOver = "a", lensExtra = 2, packs = listOf("es", "fr", "pl", "sv")),
    /** The Russian page with Ukrainian on: "і" and "ї" on "и". */
    SHARED_RU("shared_ru", language = "ru", lensMode = true, lensOver = "и", lensExtra = 1, packs = listOf("uk")),
    /** The split keyboard (#1123): rows of 10, 12 and 9 letters, the middle ones on both halves, and the other pages. */
    SPLIT_EN("split_en", split = true),
    SPLIT_RU("split_ru", language = "ru", split = true),
    SPLIT_HE("split_he", language = "he", split = true),
    SPLIT_DIGITS("split_digits", split = true),
    SPLIT_SYMBOLS("split_symbols", split = true),
    /** The tools panel over the whole width, and two skins on the halves. */
    SPLIT_TOOLS("split_tools", keys = false, split = true),
    SPLIT_SKIN_SPACE("split_skin_space", split = true, skin = "space_mission"),
    SPLIT_SKIN_STONE("split_skin_stone", language = "ru", split = true, skin = "carved_stone"),
    /** Split chosen on a phone held upright (#1123): too narrow, so the standard keys are shown. */
    SPLIT_NARROW("split_narrow", split = true),
}

data class KeyboardCase(val screen: KeyboardScreen, val device: Device, val look: Look) {
    /** The image, under app/src/test/screenshots. */
    val image: String get() = "keyboard/${screen.id}/${device.id}_${look.id}"

    override fun toString() = image
}

/**
 * The keyboard as it looks on phones and tablets, upright and turned, in split screen, light and
 * dark, in Hebrew (right to left) and with a large font (#261). See docs/screenshot-tests.md.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardScreenshotTest(private val case: KeyboardCase) {

    @get:Rule
    val relay = RelayShown()

    @Test
    fun keyboard() {
        applyScreen(case.device, case.look)
        // The strings follow the phone's language; the other Russian screens only need its layout.
        if (case.screen == KeyboardScreen.TOOLS_RU || case.screen == KeyboardScreen.STYLE_FAILED_RU) {
            RuntimeEnvironment.setQualifiers("+ru")
            Locale.setDefault(Locale.forLanguageTag("ru-RU"))
        }
        val screen = case.screen
        val style = KeyboardStyle(
            commaKey = screen.commaKey, periodKey = screen.periodKey,
            heightPct = screen.heightPct, responsiveKeys = screen.responsiveKeys, legendPct = screen.legendPct,
            largeKeysLayout = screen.largeKeysLayout, numberRow = screen.numberRow, largeNumberRow = screen.largeNumberRow,
        ).let { if (screen.backdrop != Backdrop.NONE) it.withBackdrop(screen.backdrop) else it }
            .let { s -> screen.shape?.let { s.withShape(it) } ?: s }
            .let { if (screen.mechanical) it.copy(mechanical = true) else it }
            .let { s -> screen.skin?.let { s.withSkin(Skins.byId(it)!!) } ?: s }
        if (style != KeyboardStyle()) StylePrefs.save(ApplicationProvider.getApplicationContext(), style)
        screen.currencyKey?.let { TypingPrefs(ApplicationProvider.getApplicationContext()).currencyKey = it }
        if (screen.lensMode) TypingPrefs(ApplicationProvider.getApplicationContext()).lensMode = true
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        if (screen.packs.isNotEmpty()) {
            TestPacks.install(context, *screen.packs.toTypedArray())
            for (id in screen.packs) check(KeyboardLanguages(context).setOn(id, true)) { "no $id" }
        }
        try {
            // Closed after the image, also when it or a check fails: the service's threads stop.
            KeyboardHarness(case.look).use { draw(it) }
        } finally {
            if (screen.packs.isNotEmpty()) TestPacks.clear(context)
        }
    }

    private fun draw(keyboard: KeyboardHarness) {
        keyboard.start(
            language = case.screen.language,
            app = case.screen.app,
            mode = when {
                case.screen.split -> KeyboardMode.SPLIT
                case.screen in ONE_HANDED_SCREENS -> KeyboardMode.ONE_HANDED_RIGHT
                else -> KeyboardMode.STANDARD
            },
        )
        when (case.screen) {
            KeyboardScreen.DIGITS, KeyboardScreen.DIGITS_NO_COMMA_PERIOD, KeyboardScreen.LARGE_DIGITS,
            KeyboardScreen.DIGITS_RU, KeyboardScreen.DIGITS_HE, KeyboardScreen.DIGITS_EURO, KeyboardScreen.SPLIT_DIGITS -> keyboard.showDigits()
            KeyboardScreen.SYMBOLS, KeyboardScreen.SPLIT_SYMBOLS, KeyboardScreen.LARGE_SYMBOLS -> keyboard.showSymbols()
            KeyboardScreen.EMOJI, KeyboardScreen.LARGE_EMOJI -> keyboard.openEmoji()
            KeyboardScreen.LARGE_LAYOUT_CAPS_EN, KeyboardScreen.LARGE_LAYOUT_CAPS_RU -> {
                keyboard.keyboardView.setAutoShift(true)
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
            }
            KeyboardScreen.TOOLS, KeyboardScreen.TOOLS_LENS_ON, KeyboardScreen.TOOLS_RU, KeyboardScreen.SPLIT_TOOLS -> keyboard.openTools()
            KeyboardScreen.MODES -> keyboard.useTool(Tool.KEYBOARD_MODE)
            KeyboardScreen.TOOL_ROW -> keyboard.openToolRow()
            KeyboardScreen.EDIT_PANEL -> keyboard.useTool(Tool.EDIT)
            KeyboardScreen.CLIPBOARD, KeyboardScreen.CLIPBOARD_PICTURE, KeyboardScreen.CLIPBOARD_SHAPE -> keyboard.openClipboard(if (case.look.rtl) CLIPS_HE else CLIPS, pinned = 1)
            KeyboardScreen.EMOTICON_OFFER_HE ->
                keyboard.showSwapOffer(Emoticons.offerFor("🙂", fieldStart = true, emojiJustPut = true)!!)
            KeyboardScreen.STYLE_OWN -> keyboard.openStyleOwn(
                if (case.look == Look.RTL) listOf("תקצר ותהיה מנומס", "turn into a haiku", "explain like to a child")
                else listOf("make it shorter and polite", "turn into a haiku", "explain like to a child", "write a reply that says no"),
            )
            KeyboardScreen.STYLE_FAILED_RU -> keyboard.openStyleFailed()
            KeyboardScreen.TRANSLATE_PACK_HE -> keyboard.openTranslateNeedsPack()
            KeyboardScreen.PICTURE_ART -> keyboard.openPictureArt(smiley())
            KeyboardScreen.PICTURE_ART_WIDE -> {
                ArtChoices.of(keyboard.service).rememberForApp(case.screen.app, ArtChoices.PerApp(WIDE_ART, codeBlock = false))
                keyboard.openPictureArt(smiley())
            }
            else -> Unit
        }
        // The finger on a key in lens mode (#401), still; or its extra characters open, the finger on one.
        case.screen.lensOver?.let { label ->
            check(keyboard.keyboardView.showLensOver(label, case.screen.lensExtra)) { "no lens over \"$label\" in ${case.image}" }
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        val density = keyboard.input.resources.displayMetrics.density
        val window = keyboard.input.parent as android.view.View
        println(
            "keyboard-share ${case.image}: ${(keyboard.input.height / density).toInt()}dp of " +
                "${(window.height / density).toInt()}dp (${100 * keyboard.input.height / window.height}%)",
        )
        val problems = LayoutChecks.fitsWindow(keyboard.input) +
            // One-handed (#268): the side buttons next to the keys; nothing to check with the strip hidden.
            LayoutChecks.sideButtons(keyboard.input as android.view.ViewGroup, density) +
            (if (case.screen.keys) LayoutChecks.keys(keyboard.keysContainer, density)
            else LayoutChecks.clipped(keyboard.keysContainer) + LayoutChecks.texts(keyboard.keysContainer)) +
            if (case.screen in TILE_SCREENS) toolTiles(keyboard, density) else emptyList()

        capture(keyboard.window, case.image)
        // Once drawn: the labels sit on the keycaps' faces only after the keycaps are drawn.
        val overlaps = if (case.screen.keys) LayoutChecks.cornerHints(keyboard.keysContainer) else emptyList()
        assertEquals("layout problems in ${case.image}", emptyList<String>(), problems + overlaps)
    }

    /** Every tool has a tile, whole on screen or once scrolled to (#267); the grid's layout is printed. */
    private fun toolTiles(keyboard: KeyboardHarness, density: Float): List<String> {
        val grid = descendants(keyboard.keysContainer).filterIsInstance<ToolsGridView>().firstOrNull()
        val scroll = grid?.parent as? android.view.View
        if (grid != null && scroll != null) {
            val layout = grid.grid
            println(
                "tools-grid ${case.image}: ${layout.columns} columns x ${layout.rows} rows, tiles " +
                    "${(layout.tileHeight / density).toInt()}dp tall in ${(scroll.height / density).toInt()}dp" +
                    (if (layout.height + grid.paddingTop + grid.paddingBottom > scroll.height) ", scrolls" else ""),
            )
        }
        // Each tile is read as its tool's description, translated for the tools that have one (#289); a
        // switch with its state (#401): the Lens tile is on while lens mode is.
        val context = keyboard.keysContainer.context
        val labels = Tool.entries.map { tool ->
            if (tool in Tools.SWITCHES) tool.switchDescription(context, tool == Tool.LENS && case.screen.lensMode)
            else tool.description(context)
        }
        return LayoutChecks.toolTiles(keyboard.keysContainer, labels, density)
    }

    companion object {
        /** The width of [KeyboardScreen.PICTURE_ART_WIDE]: a stop of the slider's coarse part. */
        private const val WIDE_ART = 128

        /** The clipboard panel's cards, newest first: fixed texts, so the images stay the same. */
        private val CLIPS = listOf("Meet at the north entrance at 7", "https://example.com/tickets/4821", "Thanks, see you tomorrow!")
        private val CLIPS_HE = listOf("נפגשים בכניסה הצפונית ב-7", "https://example.com/tickets/4821", "תודה, נתראה מחר!")

        /** The screens drawn in one-handed mode (#30), the keys on the right. */
        private val ONE_HANDED_SCREENS = setOf(KeyboardScreen.ONE_HANDED, KeyboardScreen.LARGE_ONE_HANDED)

        /** The screens showing the tools panel, whose tiles are checked. */
        private val TILE_SCREENS = setOf(KeyboardScreen.TOOLS, KeyboardScreen.TOOLS_LENS_ON, KeyboardScreen.TOOLS_RU)

        /** A smiling face drawn in black lines on white: a picture that draws the same everywhere. */
        fun smiley(): Luma {
            val w = 200
            val h = 160
            fun inside(x: Int, y: Int, cx: Int, cy: Int, r: Int) = (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r
            return Luma(w, h, FloatArray(w * h) { i ->
                val x = i % w
                val y = i / w
                val outline = inside(x, y, 100, 80, 76) && !inside(x, y, 100, 80, 64)
                val eye = inside(x, y, 75, 60, 11) || inside(x, y, 125, 60, 11)
                val mouth = inside(x, y, 100, 84, 44) && !inside(x, y, 100, 80, 34) && y > 92
                if (outline || eye || mouth) 0f else 1f
            })
        }

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<KeyboardCase> {
            // The letters in full: every device, light, dark, a large font and the largest; Hebrew right to left.
            val letters = Device.ALL.flatMap { d ->
                listOf(Look.LIGHT, Look.DARK, Look.LARGE_FONT, Look.LARGEST_FONT).map { KeyboardCase(KeyboardScreen.LETTERS_EN, d, it) } +
                    KeyboardCase(KeyboardScreen.LETTERS_HE, d, Look.RTL)
            }
            // Cyrillic and Hebrew letters with their corner hints in a large font and the largest (#266):
            // on a phone and on the shortest keys, a short screen's.
            val bigFonts = listOf(Device.PHONE, Device.SPLIT).flatMap { d ->
                listOf(Look.LARGE_FONT, Look.LARGEST_FONT).map { KeyboardCase(KeyboardScreen.LETTERS_RU, d, it) } +
                    listOf(Look.RTL_LARGE_FONT, Look.RTL_LARGEST_FONT).map { KeyboardCase(KeyboardScreen.LETTERS_HE, d, it) }
            }
            // The rest on fewer devices, light and dark, so the images stay reviewable.
            // The bottom row without its comma, period or both (#119): English on a light phone, Hebrew
            // right to left, and the 123 page that keeps them.
            val spaceKeysEn = listOf(KeyboardScreen.NO_COMMA, KeyboardScreen.NO_PERIOD, KeyboardScreen.NO_COMMA_PERIOD, KeyboardScreen.DIGITS_NO_COMMA_PERIOD)
            val spaceKeysHe = listOf(KeyboardScreen.NO_COMMA_HE, KeyboardScreen.NO_PERIOD_HE, KeyboardScreen.NO_COMMA_PERIOD_HE)
            val spaceKeys = spaceKeysEn.map { KeyboardCase(it, Device.PHONE, Look.LIGHT) } +
                spaceKeysHe.map { KeyboardCase(it, Device.PHONE, Look.RTL) }
            // The height with and without responsive keys (#25): a phone both ways and a large tablet turned, light.
            val height = listOf(KeyboardScreen.TALL, KeyboardScreen.TALL_KEPT_KEYS)
                .flatMap { s -> Device.FEW.map { KeyboardCase(s, it, Look.LIGHT) } }
            // The tallest keyboard (#386): phone, phone turned and a large tablet turned, light and Hebrew right to
            // left, against letters_en and letters_he at 100%; Russian, a large font and the other pages on fewer.
            val largeLetters = Device.FEW.flatMap { d ->
                listOf(KeyboardCase(KeyboardScreen.LARGE_KEYS, d, Look.LIGHT), KeyboardCase(KeyboardScreen.LARGE_KEYS_HE, d, Look.RTL))
            }
            val largePages = listOf(KeyboardScreen.LARGE_DIGITS, KeyboardScreen.LARGE_SYMBOLS, KeyboardScreen.LARGE_EMOJI, KeyboardScreen.LARGE_ONE_HANDED)
            val large = largeLetters + listOf(
                KeyboardCase(KeyboardScreen.LARGE_KEYS_RU, Device.PHONE, Look.LIGHT),
                KeyboardCase(KeyboardScreen.LARGE_KEYS, Device.PHONE, Look.LARGE_FONT),
                KeyboardCase(KeyboardScreen.LARGE_KEYS_PRESET, Device.PHONE, Look.LIGHT),
            ) + largePages.flatMap { s -> listOf(Device.PHONE, Device.TABLET10_LAND).map { KeyboardCase(s, it, Look.LIGHT) } }
            // The large keys layout (#387): each language on a phone, Hebrew right to left; English also dark,
            // in the largest font, and on a phone turned and a large tablet turned, where the standard layout stays.
            val largeLayout = listOf(
                KeyboardScreen.LARGE_LAYOUT_EN, KeyboardScreen.LARGE_LAYOUT_RU, KeyboardScreen.LARGE_LAYOUT_PRESET_EN, KeyboardScreen.LARGE_LAYOUT_PRESET_RU,
                KeyboardScreen.LARGE_LAYOUT_CAPS_EN, KeyboardScreen.LARGE_LAYOUT_CAPS_RU,
                KeyboardScreen.LARGE_LAYOUT_NUMBER_ROW_EN, KeyboardScreen.NO_NUMBER_ROW_EN,
            ).map { KeyboardCase(it, Device.PHONE, Look.LIGHT) } +
                listOf(KeyboardScreen.LARGE_LAYOUT_HE, KeyboardScreen.LARGE_LAYOUT_PRESET_HE, KeyboardScreen.NO_NUMBER_ROW_HE)
                    .map { KeyboardCase(it, Device.PHONE, Look.RTL) } +
                listOf(Look.DARK, Look.LARGEST_FONT).map { KeyboardCase(KeyboardScreen.LARGE_LAYOUT_EN, Device.PHONE, it) } +
                (Device.FEW - Device.PHONE).map { KeyboardCase(KeyboardScreen.LARGE_LAYOUT_EN, it, Look.LIGHT) }
            // The currency key (#41): Russian and English with € on a light phone, Hebrew right to left.
            val currency = listOf(
                KeyboardCase(KeyboardScreen.DIGITS_RU, Device.PHONE, Look.LIGHT),
                KeyboardCase(KeyboardScreen.DIGITS_HE, Device.PHONE, Look.RTL),
                KeyboardCase(KeyboardScreen.DIGITS_EURO, Device.PHONE, Look.LIGHT),
            )
            // Lens mode (#401): the lens above the finger in English, light, and Hebrew right to left; beside it
            // on the top row, and over the extra characters picked with it, light.
            val lens = listOf(KeyboardScreen.LENS_EN, KeyboardScreen.LENS_TOP_EN, KeyboardScreen.LENS_EXTRAS_EN)
                .map { KeyboardCase(it, Device.PHONE, Look.LIGHT) } +
                KeyboardCase(KeyboardScreen.LENS_HE, Device.PHONE, Look.RTL) +
                // The letters of several languages on one page (#981).
                listOf(Look.LIGHT, Look.LARGEST_FONT, Look.RTL).map { KeyboardCase(KeyboardScreen.SHARED_EN, Device.PHONE, it) } +
                KeyboardCase(KeyboardScreen.SHARED_RU, Device.PHONE, Look.DARK)
            // The split keyboard (#1123): a small tablet turned, as the owner's, and upright, a phone and a large tablet turned.
            val split = listOf(KeyboardScreen.SPLIT_EN, KeyboardScreen.SPLIT_RU).flatMap { s ->
                listOf(Device.PHONE_LAND, Device.TABLET7, Device.TABLET7_LAND, Device.TABLET10_LAND).map { KeyboardCase(s, it, Look.LIGHT) }
            } + listOf(Device.PHONE_LAND, Device.TABLET7_LAND).map { KeyboardCase(KeyboardScreen.SPLIT_HE, it, Look.RTL) } +
                KeyboardCase(KeyboardScreen.SPLIT_EN, Device.TABLET7_LAND, Look.DARK) +
                listOf(KeyboardScreen.SPLIT_DIGITS, KeyboardScreen.SPLIT_SYMBOLS, KeyboardScreen.SPLIT_TOOLS, KeyboardScreen.SPLIT_SKIN_SPACE, KeyboardScreen.SPLIT_SKIN_STONE)
                    .map { KeyboardCase(it, Device.TABLET7_LAND, Look.LIGHT) } +
                KeyboardCase(KeyboardScreen.SPLIT_NARROW, Device.PHONE, Look.LIGHT)
            val own = split.map { it.screen }.toSet() + setOf(
                KeyboardScreen.LETTERS_EN, KeyboardScreen.LETTERS_HE, KeyboardScreen.EMOTICON_OFFER_HE, KeyboardScreen.STYLE_OWN,
                KeyboardScreen.STYLE_FAILED_RU, KeyboardScreen.TRANSLATE_PACK_HE,
                KeyboardScreen.CLIPBOARD, KeyboardScreen.CLIPBOARD_PICTURE, KeyboardScreen.CLIPBOARD_SHAPE,
                KeyboardScreen.TOOLS_LENS_ON, KeyboardScreen.TOOLS_RU,
            ) +
                spaceKeysEn + spaceKeysHe + listOf(KeyboardScreen.TALL, KeyboardScreen.TALL_KEPT_KEYS) +
                large.map { it.screen } + largeLayout.map { it.screen } + currency.map { it.screen } + lens.map { it.screen }
            val rest = KeyboardScreen.entries.filter { it !in own }
                .flatMap { s -> Device.FEW.flatMap { d -> Look.LIGHT_DARK.map { KeyboardCase(s, d, it) } } }
            // The tools grid follows the window (#267): also the shortest window, right to left, and a
            // large font, whose rows do not all fit and scroll. The tool row in Hebrew too, right to left,
            // with its translated labels and the one-tap tools (#289).
            val tools = listOf(
                KeyboardCase(KeyboardScreen.TOOLS, Device.SPLIT, Look.LIGHT),
                KeyboardCase(KeyboardScreen.TOOLS, Device.PHONE, Look.RTL),
                KeyboardCase(KeyboardScreen.TOOLS, Device.PHONE, Look.LARGE_FONT),
                // The Lens tile on (#401): filled with the accent, light and dark.
                KeyboardCase(KeyboardScreen.TOOLS_LENS_ON, Device.PHONE, Look.LIGHT),
                KeyboardCase(KeyboardScreen.TOOLS_LENS_ON, Device.PHONE, Look.DARK),
                KeyboardCase(KeyboardScreen.TOOLS_RU, Device.PHONE, Look.LIGHT),
                KeyboardCase(KeyboardScreen.TOOLS_RU, Device.SPLIT, Look.LIGHT),
                KeyboardCase(KeyboardScreen.TOOLS_RU, Device.PHONE, Look.LARGE_FONT),
                KeyboardCase(KeyboardScreen.MODES, Device.PHONE, Look.RTL),
                KeyboardCase(KeyboardScreen.TOOL_ROW, Device.PHONE, Look.RTL),
                // The narrower pinned tools with Clipboard among them (#463): a short screen, and the fonts
                // (the row's icons keep their size; the rest of the keyboard grows).
                KeyboardCase(KeyboardScreen.TOOL_ROW, Device.SPLIT, Look.LIGHT),
                KeyboardCase(KeyboardScreen.TOOL_ROW, Device.SPLIT, Look.DARK),
                KeyboardCase(KeyboardScreen.TOOL_ROW, Device.PHONE, Look.LARGE_FONT),
                KeyboardCase(KeyboardScreen.TOOL_ROW, Device.PHONE, Look.LARGEST_FONT),
            )
            // ABC as one key on one line (#462): the clipboard panel light, dark, right to left and in the
            // largest font, on a picture theme's glass, and the emoji panel's bar right to left and in the largest font.
            val abc = listOf(Look.LIGHT, Look.DARK, Look.RTL, Look.LARGEST_FONT).map { KeyboardCase(KeyboardScreen.CLIPBOARD, Device.PHONE, it) } +
                KeyboardCase(KeyboardScreen.CLIPBOARD_PICTURE, Device.PHONE, Look.LIGHT) +
                KeyboardCase(KeyboardScreen.CLIPBOARD_SHAPE, Device.PHONE, Look.LIGHT) +
                listOf(Look.RTL, Look.LARGEST_FONT).map { KeyboardCase(KeyboardScreen.EMOJI, Device.PHONE, it) }
            // The strip's emoticon offer, where it could turn around: Hebrew, right to left.
            val emoticonOffer = KeyboardCase(KeyboardScreen.EMOTICON_OFFER_HE, Device.PHONE, Look.RTL)
            // The Fix & style panel's own instruction (#328): light, dark and Hebrew, right to left.
            val styleOwn = listOf(Look.LIGHT, Look.DARK, Look.RTL).map { KeyboardCase(KeyboardScreen.STYLE_OWN, Device.PHONE, it) }
            // The panels' longer messages (#883): Russian, also in a large font, and Hebrew, right to left.
            val messages = listOf(Look.LIGHT, Look.LARGE_FONT).map { KeyboardCase(KeyboardScreen.STYLE_FAILED_RU, Device.PHONE, it) } +
                KeyboardCase(KeyboardScreen.TRANSLATE_PACK_HE, Device.PHONE, Look.RTL)
            return letters + bigFonts + rest + tools + abc + emoticonOffer + styleOwn + messages + spaceKeys + height + large + largeLayout + currency + lens + split
        }
    }
}
