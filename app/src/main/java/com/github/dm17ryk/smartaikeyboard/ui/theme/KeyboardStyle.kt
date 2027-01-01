package com.github.dm17ryk.smartaikeyboard.ui.theme

import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapSculpt
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckLook
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyEffects
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeySpot
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skin
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.SkinKeyOptions
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins
import kotlin.math.roundToInt

/** The size settings Large keys for low vision replaces (#387), as they were before it was turned on. */
data class SizeBefore(val heightPct: Int, val responsiveKeys: Boolean, val legendPct: Int)

/**
 * Everything the user can set about how the keyboard looks and feels. Pure data: [toMap] and
 * [fromMap] are how it is stored (see StylePrefs), so stored values are checked and clamped here.
 */
data class KeyboardStyle(
    val theme: KeyboardTheme = Themes.GRAPHITE,
    val shape: KeyShape = KeyShape.CYLINDRICAL,
    /**
     * Keyboard height, percent of the default; the slider sets it, and so does the toolbar's grabber
     * (#25). The keys take all of it with [responsiveKeys].
     */
    val heightPct: Int = 100,
    /**
     * The keys grow and shrink with [heightPct] (#25), as they always did. Off, they keep their size and
     * a taller keyboard has room below them instead (see KeyboardSize.keysPct).
     */
    val responsiveKeys: Boolean = true,
    /** Letter size, percent of the default. */
    val legendPct: Int = 100,
    /**
     * Large keys for low vision (#386, #387): the large keys layout, the letters in four rows of fewer,
     * wider keys, only where its keys keep their shape (a phone upright); turned on with the size preset
     * ([withLargeKeys]) and off with the sizes given back ([withoutLargeKeys]).
     */
    val largeKeysLayout: Boolean = false,
    /** The Number row setting on the standard layout (#387): off, the digits are on the top keys' long press and corners. */
    val numberRow: Boolean = true,
    /** The Number row setting on the large keys layout (#387): on, the digit row is above its four rows of letters. */
    val largeNumberRow: Boolean = false,
    /** The size settings as they were when [largeKeysLayout] was turned on, given back when it is turned off. */
    val sizeBeforeLargeKeys: SizeBefore? = null,
    /**
     * Lens mode for low vision (#401, switched by the Lens tool): how far above the finger the lens's
     * bottom edge is, in dp ([LENS_OFFSET_RANGE]); fingers differ.
     */
    val lensOffsetDp: Int = DEFAULT_LENS_OFFSET_DP,
    /**
     * Lens mode: how long the finger rests on a key before its extra characters open (#682), in ms. Its own
     * time, not [longPressMs]: the finger moves slowly there and rests on a key while the user reads it.
     * One of [LENS_HOLD_RANGE] in steps of [LENS_HOLD_STEP].
     */
    val lensHoldMs: Int = DEFAULT_LENS_HOLD_MS,
    /** Lens mode (#401): says the key in focus aloud, and the extra characters as they open and get focus. */
    val lensSpeech: Boolean = false,
    /** How fast a key pops back after release: 0 slow and soft, 100 snappy. */
    val springPct: Int = 70,
    /** Gap between keys, dp. */
    val gapDp: Int = 4,
    /** Gap between the rows of keys, dp (#26); [OWN] follows [gapDp], as it always did (see [rowGapShownDp]). */
    val rowGapDp: Int = OWN,
    /** Empty space under the keyboard, dp (#26), on top of the room kept for the navigation bar. */
    val spaceBelowDp: Int = 0,
    /** Key vibration strength; 0 turns it off. */
    val hapticPct: Int = 60,
    /** Vibrate when a key comes back up too, like a switch returning. */
    val releaseHaptic: Boolean = true,
    /** The space bar uses [spaceHapticPct] instead of following [hapticPct]. */
    val spaceHapticOwn: Boolean = false,
    /** Space bar vibration strength when [spaceHapticOwn]; 0 keeps the space bar silent. */
    val spaceHapticPct: Int = 60,
    /** A light tick for each step while sliding the cursor on the space bar. */
    val cursorTicks: Boolean = true,
    /** A light tick for each repeat while holding Delete, and each word while sliding on it. */
    val deleteTicks: Boolean = true,
    /** Holding Delete speeds up from letters to words to sentences (#407); off, it repeats letters only. */
    val fasterDelete: Boolean = true,
    /**
     * How long a key is held before it counts as a long press (#39), in ms: a letter's other characters
     * pop up, and a held space bar starts moving the cursor. One of [LONG_PRESS_RANGE] in steps of
     * [LONG_PRESS_STEP]; the default keeps the 300 ms the keyboard always had.
     */
    val longPressMs: Int = DEFAULT_LONG_PRESS_MS,
    val uppercaseLegends: Boolean = false,
    val showHints: Boolean = true,
    /** How large the words in the suggestion bar are, and how high the bar is (#27). */
    val suggestionSize: SuggestionSize = SuggestionSize.DEFAULT,
    val keyPreview: Boolean = true,
    /** Nothing is written on the character keys of the letters page (#50); the function keys keep their icons. */
    val blankKeys: Boolean = false,
    /** Shift and Delete use the accent color, like Enter. */
    val accentKeys: Boolean = false,
    /** Letter legends glow in a spectrum from left to right. */
    val glowLegends: Boolean = false,
    /** Lighting effect under the keys. */
    val lights: LightEffect = LightEffect.NONE,
    /** Brightness of the lights in percent. */
    val lightPct: Int = 80,
    /** Speed of the lights that move ([LightEffect.moves], #51) in percent of their own. */
    val lightSpeedPct: Int = 100,
    /** Start sentences with a capital letter where the field allows it. */
    val autoCaps: Boolean = true,
    /** Two quick spaces after a word type ". ". */
    val doubleSpacePeriod: Boolean = true,
    /** Hold the space bar and slide to move the cursor. */
    val spaceCursor: Boolean = true,
    /**
     * The comma key left of the space bar and the period key right of it, on the letters pages (#119);
     * off, the space bar takes the key's room. The 123 and symbols pages always show both.
     */
    val commaKey: Boolean = true,
    val periodKey: Boolean = true,
    /** On a tablet (#1124): an arrow key at each side of the space bar. A phone never has them. */
    val tabletKeys: Boolean = true,
    /** Keys look and move like real mechanical keycaps (see [KeycapDrawable]). */
    val mechanical: Boolean = false,
    /** The body drawn around the keys. */
    val case: KeyboardCase = KeyboardCase.NONE,
    /** What is drawn behind the keys (#163); [Backdrop.NONE] leaves the deck or the [case]. */
    val backdrop: Backdrop = Backdrop.NONE,
    /** Own photo (#163): zoom in percent of "fills the keyboard", and the point of the photo at the centre, in percent. */
    val photoZoomPct: Int = 100,
    val photoXPct: Int = 50,
    val photoYPct: Int = 50,
    /** Own photo: how much darker it is drawn, and how soft. */
    val photoDimPct: Int = 30,
    val photoBlurPct: Int = 0,
    /** Own photo: its average color, for the matching keys (see [BackdropKeys.forPhoto]). */
    val photoTint: Int = DEFAULT_TINT,
    /**
     * Own photo: which photo it is (see [BackdropPhoto.version]). A new photo always changes the style,
     * even with the same colors and frame, so the keyboard draws it again.
     */
    val photoRev: Long = 0L,
    /** Font of the key legends. */
    val font: LegendFont = LegendFont.SANS,
    /** Weight of the key legends as chosen; drawn as the [font]'s nearest (see [legendWeightShown]). */
    val legendWeight: LegendWeight = LegendWeight.MEDIUM,
    /** Corner rounding, percent of fully round (#138); [OWN] keeps the [shape]'s own. */
    val cornerPct: Int = OWN,
    /** How tall the key's side looks, percent of [MAX_DEPTH_DP] (#138); [OWN] keeps the [shape]'s own. */
    val depthPct: Int = OWN,
    /** How much of its cell a key fills across (#138); the rest is extra space between keys. */
    val widthPct: Int = 100,
    /** The keycaps snap onto bare switches when the keyboard opens (#49). */
    val entrance: Boolean = true,
    /** Legend backlight, reflections and the pressed-key color (#48, #161). */
    val lighting: LightingStyle = LightingStyle(),
    /** Light, dark, AMOLED, or the phone's own dark mode (#46); what it does to [theme] is in [ThemeModes]. */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** The metal of round keys' rims and walls (#435); [RimColor.THEME] keeps the theme's own. */
    val rimColor: RimColor = RimColor.THEME,
    /** How that metal is finished (#435); [RimFinish.THEME] keeps the polish round keys always had. */
    val rimFinish: RimFinish = RimFinish.THEME,
    /** How the letters on the keys are drawn (#487); [LetterStyle.NORMAL] is the legend [font]. */
    val letterStyle: LetterStyle = LetterStyle.NORMAL,
    /** The skin last chosen (#494, [Skin.id]); empty for none. Its parts are the fields below and the others it set. */
    val skin: String = "",
    /** The keys' outline (#494); [KeyOutline.ROUNDED] is the [shape]'s own rounded rectangle. */
    val outline: KeyOutline = KeyOutline.ROUNDED,
    /** The [skin]'s decorations and cap effects on the keys (#494); [KeyEffects.NONE] when turned off. */
    val effects: KeyEffects = KeyEffects.NONE,
    /** The [skin]'s deck behind the keys (#494); null draws the theme's plain deck color. */
    val deck: DeckLook? = null,
    /** Slanted legends, as a skin's font may ask (#494). */
    val legendItalic: Boolean = false,
    /** The launcher icon takes the color of the theme's Enter key (#183, see LauncherIcon); off keeps the Sky icon. */
    val iconFollowsEnter: Boolean = false,
) {
    /**
     * The corner as a share of the shorter key side (0.5 is fully round), after the user's setting. Round
     * keys (Typewriter, Antique) take it too (#434): less than fully round makes their cap a rounded square.
     */
    val cornerRatio: Float
        get() = if (cornerPct == OWN) shape.cornerRatio else cornerPct * FULL_ROUND / 100f

    /** The height of the key's side in dp, after the user's setting; a round key's metal wall (#434). */
    val depthDp: Float
        get() = if (depthPct == OWN) shape.depthDp else depthPct * MAX_DEPTH_DP / 100f

    /** The gap between the rows in dp: the user's, or a little more than the gap between keys (#26). */
    val rowGapShownDp: Int get() = if (rowGapDp == OWN) usualRowGapDp else rowGapDp

    /** The gap between the rows that goes with [gapDp]. */
    val usualRowGapDp: Int get() = gapDp + ROW_GAP_EXTRA_DP

    /** This style with the rows [dp] apart (#26); the usual gap follows [gapDp] again. */
    fun withRowGap(dp: Int): KeyboardStyle = copy(rowGapDp = if (dp == usualRowGapDp) OWN else dp)

    /** The metal drawn for round keys: the chosen one, or the [theme]'s own. */
    val metal: Metal get() = rimColor.metal ?: theme.metal

    /**
     * Whether letters may carry a symbol in a corner of the key. A fully round key (Typewriter, Antique at
     * their own rounding) has no free corner and carries the letter only, like the real ones; rounded less
     * (#434), it has corners like the other shapes.
     */
    val cornerHints: Boolean get() = !shape.rimmed || cornerRatio < KeyShape.ROUND_ENOUGH

    /** The slider positions for [cornerRatio] and [depthDp], also when they follow the shape. */
    val cornerSliderPct: Int get() = (cornerRatio / FULL_ROUND * 100).roundToInt().coerceIn(CORNER_RANGE)
    val depthSliderPct: Int get() = (depthDp / MAX_DEPTH_DP * 100).roundToInt().coerceIn(DEPTH_RANGE)

    /**
     * Fully rounded ends: no corner has room for a hint next to the letter, so the hint sits at the
     * top, in the middle (see [KeyShape.hintOnTop]; this one follows the corner setting too).
     */
    val hintOnTop: Boolean get() = !shape.rimmed && cornerRatio >= KeyShape.ROUND_ENOUGH

    /** The legend weight drawn: the chosen one, or the nearest the [font] has. */
    val legendWeightShown: LegendWeight get() = font.nearest(legendWeight)

    /**
     * This style as the keyboard shows it while the phone's dark mode is [systemNight]: [theme] after
     * the [themeMode] (see [ThemeModes.resolve]). The chosen [theme] is what is stored and marked in the
     * gallery; only the shown one changes with the mode.
     */
    fun shown(systemNight: Boolean): KeyboardStyle = copy(theme = ThemeModes.resolve(theme, themeMode, systemNight))

    /** This style with another key [shape], drawn as that shape is designed: the corner and depth settings reset. */
    fun withShape(shape: KeyShape) = copy(shape = shape, cornerPct = OWN, depthPct = OWN, outline = KeyOutline.ROUNDED)

    /**
     * A keycap of this style in [palette]: its shape, corner, height, mechanical body, metal and spring, as
     * the keyboard draws its keys, and the panels their ABC key (#462). [role] and [seed] (which key it is)
     * give it the skin's outline, effects and decorations for that kind of key (#494); [spot] (where it is,
     * on a page of [rows] rows) its row's sculpted cap and a mark on a chosen key, and [text] a caption's words.
     */
    fun keycap(
        palette: KeyPalette,
        density: Float,
        role: KeyRole = KeyRole.LETTER,
        seed: Int = 0,
        spot: KeySpot? = null,
        rows: Int = 0,
        text: ((Int) -> String)? = null,
        /** The key whose skin cap effects it wears: its [role]'s, or the Enter's for an accent Shift or Delete (#623). */
        capRole: KeyRole = role,
    ): KeycapDrawable = keysDrawn().run {
        KeycapDrawable(
            palette, shape, theme.dark, density, releaseMs(springPct), theme.morph, mechanical, metal,
            cornerRatio = cornerRatio, depthDp = depthDp, finish = rimFinish,
            // A worn skin's cap goes on a mechanical keycap's face too (#623); without one it keeps its plain face.
            look = CapLook.of(outline, effects, role, seed, plainCap = !theme.morph && !shape.rimmed && (!mechanical || skinWorn),
                spot = spot, text = text, sculpt = sculpt?.at(spot?.row ?: -1, rows), roundCap = shape.rimmed && !theme.morph,
                outlines = roleOutlines, capRole = capRole, typeCap = ownRoundKeys),
        )
    }

    /**
     * Whether round keys look as the skin worn draws them: its corner, the shape's own height, the theme's rim
     * metal and finish. A skin's typewriter cap (#522) draws only that look, so once the user changes any of
     * them the keys are the round keys that follow those settings (#522 review).
     */
    internal val ownRoundKeys: Boolean
        get() = depthPct == OWN && rimColor == RimColor.THEME && rimFinish == RimFinish.THEME &&
            cornerPct == (chosenSkin?.let { skinCornerPct(it) } ?: OWN)

    /**
     * The style the keys are drawn in: every place that draws keys, panels or their samples goes through it.
     *
     * A worn skin ([skinWorn]) keeps the user's key options (#623): glowing letters take the spectrum, kept
     * readable on its faces, and accent Shift and Delete take its accent, not the app's ([SkinKeyOptions]). Realistic mechanical keycaps scale the skin's own cap onto their smaller top
     * ([KeycapDrawable]). A New Year skin (#535) paints its baubles or snow caps over its own cap, which a rimmed
     * shape would replace: its keys also keep the skin's shape, outline (the ornaments' circle: a shape chosen
     * later resets it) and corner. Any other style is itself.
     */
    fun keysDrawn(): KeyboardStyle {
        val skin = chosenSkin?.takeIf { wears(it) } ?: return this
        if (effects.newYear == null || (shape == skin.shape && outline == skin.outline)) return this
        val corner = if (shape == skin.shape) cornerPct else skinCornerPct(skin)
        val depth = if (shape == skin.shape) depthPct else OWN
        return copy(shape = skin.shape, outline = skin.outline, cornerPct = corner, depthPct = depth)
    }

    /**
     * Whether a skin is worn (#623): chosen, and its theme still on. Glowing spectrum
     * letters are then fitted to its faces, and accent Shift and Delete take its accent ([SkinKeyOptions]).
     */
    val skinWorn: Boolean get() = chosenSkin?.let { wears(it) } == true

    /** Shift and Delete's palette with accent keys on: a worn skin's own accent (#623, [SkinKeyOptions.accent]), else the theme's. */
    val accentKeyPalette: KeyPalette get() = if (skinWorn) SkinKeyOptions.accent(theme) else theme.accent

    /** Whether keys drawn in [drawn] (a keyboard's [keysDrawn] style) are this style's: the keyboard need not be built again. */
    fun drawnAs(drawn: KeyboardStyle): Boolean = keysDrawn() == drawn

    /**
     * The chosen skin's own outlines for some kinds of key (#612, [Skin.outlines]: a pill Enter among round keys),
     * while its [outline] is the one drawn. They go with the outline, not with the [effects]: turning the
     * decorations off keeps them, and a new shape ([withShape], also from a theme's own shape) drops them.
     */
    val roleOutlines: Map<KeyRole, KeyOutline>
        get() = chosenSkin?.takeIf { it.outline == outline }?.outlines.orEmpty()

    /**
     * The chosen skin's sculpted caps (#494), while the keys are its own: the skin worn, its shape and its
     * height (a 3D height set by the user draws the shape's plain cap). Null otherwise.
     */
    val sculpt: CapSculpt?
        get() = chosenSkin?.takeIf { depthPct == OWN && it.shape == shape && wears(it) }?.sculpt

    /**
     * This style in [skin] (#494): its theme, shape, corner, outline, effects, deck, font and letter style,
     * all at once. A skin draws its own deck, so the case and the background go; the rim follows the theme.
     */
    fun withSkin(skin: Skin): KeyboardStyle = withShape(skin.shape).copy(
        cornerPct = skinCornerPct(skin),
        theme = skin.theme, skin = skin.id, outline = skin.outline, effects = skin.effects, deck = skin.deck,
        font = skin.font.font, legendWeight = skin.font.weight, legendItalic = skin.font.italic,
        uppercaseLegends = skin.font.uppercase, letterStyle = skin.letterStyle,
        case = KeyboardCase.NONE, backdrop = Backdrop.NONE, rimColor = RimColor.THEME, rimFinish = RimFinish.THEME,
    )

    /** [skin]'s own corner as a corner setting; [OWN] for its shape's. */
    private fun skinCornerPct(skin: Skin): Int =
        skin.corner?.let { (it / FULL_ROUND * 100).roundToInt().coerceIn(CORNER_RANGE) } ?: OWN

    /** The chosen skin (#494); null for none. */
    val chosenSkin: Skin? get() = Skins.byId(skin)

    /** Whether [skin] is the one in use: chosen, and its theme still on. */
    fun wears(skin: Skin): Boolean = this.skin == skin.id && theme.id == skin.theme.id

    /**
     * This style with [theme]; a theme with a [KeyboardTheme.skin] also brings its key shape, font and
     * case (a case replaces the background), and its own rim metal and finish (#435).
     */
    fun withTheme(theme: KeyboardTheme): KeyboardStyle {
        val skin = theme.skin ?: return copy(theme = theme)
        val bg = if (skin.case != KeyboardCase.NONE) Backdrop.NONE else backdrop
        return withShape(skin.shape).copy(
            theme = theme, font = skin.font, legendWeight = skin.font.defaultWeight, case = skin.case, backdrop = bg,
            rimColor = RimColor.THEME, rimFinish = RimFinish.THEME,
        )
    }

    /**
     * This style with [b] behind the keys and the keys in its matching colors (#163). A background
     * replaces the case; [Backdrop.NONE] gives the keys a plain theme back if they wore a background's.
     */
    fun withBackdrop(b: Backdrop): KeyboardStyle = when {
        b == Backdrop.NONE -> copy(backdrop = b, theme = if (theme.id.startsWith(BackdropKeys.PREFIX)) Themes.GRAPHITE else theme)
        // A background replaces a skin's deck too (#494).
        b == Backdrop.PHOTO -> copy(backdrop = b, case = KeyboardCase.NONE, deck = null, theme = BackdropKeys.forPhoto(photoTint, photoDimPct))
        else -> copy(backdrop = b, case = KeyboardCase.NONE, deck = null, theme = BackdropKeys.forBackdrop(b))
    }

    /**
     * This style with Large keys for low vision turned on (#386, #387): the large keys layout, and the
     * height, responsive keys and the Letter size of the preset, as their own settings would set them;
     * the letters then grow with the keys' height too (KeyboardSize.legendScale), on top of that size.
     * The sizes it replaces are kept for [withoutLargeKeys]. Already on, the style stays as it is.
     */
    fun withLargeKeys(): KeyboardStyle = if (largeKeysLayout) this else copy(
        sizeBeforeLargeKeys = SizeBefore(heightPct, responsiveKeys, legendPct),
        heightPct = LARGE_KEYS_HEIGHT_PCT, responsiveKeys = true, legendPct = LARGE_KEYS_LEGEND_PCT, largeKeysLayout = true,
    )

    /**
     * This style with Large keys for low vision turned off: the standard layout, and each size setting as
     * it was before [withLargeKeys], unless the user has changed it since (then it stays as they set it).
     * Already off, the style stays as it is.
     */
    fun withoutLargeKeys(): KeyboardStyle {
        if (!largeKeysLayout) return this
        val before = sizeBeforeLargeKeys
        return copy(
            largeKeysLayout = false, sizeBeforeLargeKeys = null,
            heightPct = if (before != null && heightPct == LARGE_KEYS_HEIGHT_PCT) before.heightPct else heightPct,
            responsiveKeys = if (before != null && responsiveKeys) before.responsiveKeys else responsiveKeys,
            legendPct = if (before != null && legendPct == LARGE_KEYS_LEGEND_PCT) before.legendPct else legendPct,
        )
    }

    /** The Number row setting of the layout chosen now ([largeKeysLayout] or the standard one), as its switch shows it. */
    val numberRowSetting: Boolean get() = if (largeKeysLayout) largeNumberRow else numberRow

    /** This style with the Number row setting of the layout chosen now set to [on]; the other layout keeps its own. */
    fun withNumberRow(on: Boolean): KeyboardStyle = if (largeKeysLayout) copy(largeNumberRow = on) else copy(numberRow = on)

    /** Whether the digit row is shown on the letter page drawn now: the large keys layout's ([large]) or the standard one's. */
    fun numberRowShown(large: Boolean): Boolean = if (large) largeNumberRow else numberRow

    /** This style with the case [c]; a case replaces the background and a skin's deck (#494). */
    fun withCase(c: KeyboardCase): KeyboardStyle = when {
        c == KeyboardCase.NONE -> copy(case = c)
        backdrop == Backdrop.NONE -> copy(case = c, deck = null)
        else -> withBackdrop(Backdrop.NONE).copy(case = c)
    }

    /**
     * This style with the photo dimmed by [dimPct]; keys that match the photo follow, so their
     * legends stay readable.
     */
    fun withPhotoDim(dimPct: Int): KeyboardStyle {
        val s = copy(photoDimPct = dimPct.coerceIn(PHOTO_DIM_RANGE))
        return if (theme.id == BackdropKeys.PHOTO_ID) s.copy(theme = BackdropKeys.forPhoto(photoTint, s.photoDimPct)) else s
    }

    /** This style with a newly chosen photo [rev] of average color [tint], framed whole, behind the keys. */
    fun withNewPhoto(tint: Int, rev: Long): KeyboardStyle =
        copy(photoTint = tint or (0xFF shl 24), photoRev = rev, photoZoomPct = 100, photoXPct = 50, photoYPct = 50)
            .withBackdrop(Backdrop.PHOTO)

    fun toMap(): Map<String, String> = mapOf(
        THEME to theme.id,
        SHAPE to shape.name,
        HEIGHT to heightPct.toString(),
        RESPONSIVE_KEYS to responsiveKeys.toString(),
        LEGEND to legendPct.toString(),
        LARGE_KEYS_LAYOUT to largeKeysLayout.toString(),
        NUMBER_ROW to numberRow.toString(),
        LARGE_NUMBER_ROW to largeNumberRow.toString(),
        // Empty when there is nothing to give back, so a value kept from before does not linger.
        BEFORE_HEIGHT to (sizeBeforeLargeKeys?.heightPct?.toString() ?: ""),
        BEFORE_RESPONSIVE to (sizeBeforeLargeKeys?.responsiveKeys?.toString() ?: ""),
        BEFORE_LEGEND to (sizeBeforeLargeKeys?.legendPct?.toString() ?: ""),
        LENS_OFFSET to lensOffsetDp.toString(),
        LENS_HOLD to lensHoldMs.toString(),
        LENS_SPEECH to lensSpeech.toString(),
        SPRING to springPct.toString(),
        GAP to gapDp.toString(),
        ROW_GAP to rowGapDp.toString(),
        SPACE_BELOW to spaceBelowDp.toString(),
        HAPTIC to hapticPct.toString(),
        RELEASE_HAPTIC to releaseHaptic.toString(),
        SPACE_HAPTIC_OWN to spaceHapticOwn.toString(),
        SPACE_HAPTIC_PCT to spaceHapticPct.toString(),
        CURSOR_TICKS to cursorTicks.toString(),
        DELETE_TICKS to deleteTicks.toString(),
        FASTER_DELETE to fasterDelete.toString(),
        LONG_PRESS to longPressMs.toString(),
        UPPERCASE to uppercaseLegends.toString(),
        HINTS to showHints.toString(),
        SUGGESTION_SIZE to suggestionSize.name,
        PREVIEW to keyPreview.toString(),
        BLANK_KEYS to blankKeys.toString(),
        ACCENT_KEYS to accentKeys.toString(),
        GLOW to glowLegends.toString(),
        LIGHTS to lights.name,
        LIGHT_PCT to lightPct.toString(),
        LIGHT_SPEED to lightSpeedPct.toString(),
        AUTO_CAPS to autoCaps.toString(),
        DOUBLE_SPACE to doubleSpacePeriod.toString(),
        SPACE_CURSOR to spaceCursor.toString(),
        COMMA_KEY to commaKey.toString(),
        PERIOD_KEY to periodKey.toString(),
        TABLET_KEYS to tabletKeys.toString(),
        MECHANICAL to mechanical.toString(),
        CASE to case.name,
        BACKDROP to backdrop.name,
        PHOTO_ZOOM to photoZoomPct.toString(),
        PHOTO_X to photoXPct.toString(),
        PHOTO_Y to photoYPct.toString(),
        PHOTO_DIM to photoDimPct.toString(),
        PHOTO_BLUR to photoBlurPct.toString(),
        PHOTO_TINT to Integer.toHexString(photoTint),
        PHOTO_REV to photoRev.toString(),
        FONT to font.name,
        WEIGHT to legendWeight.name,
        CORNER to cornerPct.toString(),
        DEPTH to depthPct.toString(),
        WIDTH to widthPct.toString(),
        ENTRANCE to entrance.toString(),
        THEME_MODE to themeMode.name,
        RIM_COLOR to rimColor.name,
        RIM_FINISH to rimFinish.name,
        LETTER_STYLE to letterStyle.name,
        SKIN to skin,
        OUTLINE to outline.name,
        // A skin's effects and deck are its own: stored as on or off, and taken from the skin when read.
        SKIN_EFFECTS to (!effects.isEmpty).toString(),
        SKIN_DECK to (deck != null).toString(),
        ITALIC to legendItalic.toString(),
        ICON_FOLLOWS_ENTER to iconFollowsEnter.toString(),
    ) + lighting.toMap()

    /** Vibration strength for a key press: the space bar may have its own. */
    fun keyHapticPct(isSpaceBar: Boolean): Int = if (isSpaceBar && spaceHapticOwn) spaceHapticPct else hapticPct

    /**
     * Whether a space bar gesture may vibrate (hold, language swipe, or a [cursorStep] while sliding the
     * cursor): the space bar's strength is above 0 and, for a cursor step, cursor ticks are on.
     * Whether the keyboard vibrates at all (system switch, main strength) is checked by the caller.
     */
    fun spaceGestureVibrates(cursorStep: Boolean): Boolean =
        keyHapticPct(isSpaceBar = true) > 0 && (!cursorStep || cursorTicks)

    companion object {
        const val THEME = "theme"
        const val SHAPE = "shape"
        const val HEIGHT = "height_pct"
        const val RESPONSIVE_KEYS = "responsive_keys"
        const val LEGEND = "legend_pct"
        const val LARGE_KEYS_LAYOUT = "large_keys_layout"
        const val NUMBER_ROW = "number_row"
        const val LARGE_NUMBER_ROW = "large_number_row"
        const val BEFORE_HEIGHT = "large_keys_before_height"
        const val BEFORE_RESPONSIVE = "large_keys_before_responsive"
        const val BEFORE_LEGEND = "large_keys_before_legend"
        const val LENS_OFFSET = "lens_offset_dp"
        const val LENS_HOLD = "lens_hold_ms"
        const val LENS_SPEECH = "lens_speech"
        /**
         * The lens key's setting before lens mode (#401): no longer read, and removed from the stored
         * settings when they are loaded.
         */
        const val LEGACY_LENS_KEY = "lens_key"
        const val SPRING = "spring_pct"
        const val GAP = "gap_dp"
        const val ROW_GAP = "row_gap_dp"
        const val SPACE_BELOW = "space_below_dp"
        const val HAPTIC = "haptic_pct"
        const val RELEASE_HAPTIC = "release_haptic"
        const val SPACE_HAPTIC_OWN = "space_haptic_own"
        const val SPACE_HAPTIC_PCT = "space_haptic_pct"
        const val CURSOR_TICKS = "cursor_ticks"
        const val DELETE_TICKS = "delete_ticks"
        const val FASTER_DELETE = "faster_delete"
        const val LONG_PRESS = "long_press_ms"
        const val UPPERCASE = "uppercase_legends"
        const val HINTS = "show_hints"
        const val SUGGESTION_SIZE = "suggestion_size"
        const val PREVIEW = "key_preview"
        const val BLANK_KEYS = "blank_keys"
        const val ACCENT_KEYS = "accent_keys"
        const val GLOW = "glow_legends"
        const val LIGHTS = "lights"
        const val LIGHT_PCT = "light_pct"
        const val LIGHT_SPEED = "light_speed_pct"
        const val AUTO_CAPS = "auto_caps"
        const val DOUBLE_SPACE = "double_space_period"
        const val SPACE_CURSOR = "space_cursor"
        const val COMMA_KEY = "comma_key"
        const val PERIOD_KEY = "period_key"
        const val TABLET_KEYS = "tablet_keys"
        const val MECHANICAL = "mechanical"
        const val CASE = "case"
        const val BACKDROP = "backdrop"
        const val PHOTO_ZOOM = "photo_zoom_pct"
        const val PHOTO_X = "photo_x_pct"
        const val PHOTO_Y = "photo_y_pct"
        const val PHOTO_DIM = "photo_dim_pct"
        const val PHOTO_BLUR = "photo_blur_pct"
        const val PHOTO_TINT = "photo_tint"
        const val PHOTO_REV = "photo_rev"
        const val FONT = "legend_font"
        const val WEIGHT = "legend_weight"
        const val CORNER = "corner_pct"
        const val DEPTH = "depth_pct"
        const val WIDTH = "width_pct"
        const val ENTRANCE = "entrance_animation"
        const val THEME_MODE = "theme_mode"
        const val RIM_COLOR = "rim_color"
        const val RIM_FINISH = "rim_finish"
        const val LETTER_STYLE = "letter_style"
        const val SKIN = "skin"
        const val OUTLINE = "key_outline"
        const val SKIN_EFFECTS = "skin_effects"
        const val SKIN_DECK = "skin_deck"
        const val ITALIC = "legend_italic"
        const val ICON_FOLLOWS_ENTER = "icon_follows_enter"

        /** [cornerPct] and [depthPct]: follow the key shape. */
        const val OWN = -1
        const val FULL_ROUND = 0.5f
        const val MAX_DEPTH_DP = 10f

        /**
         * The Large keys preset (#386, [withLargeKeys]): the keyboard's height and the Letter size, in
         * percent. The height already grows the letters 1.3 times; the Letter size takes them to about 1.5
         * times their size, as large as a phone's keys hold them with the corner symbols still clear.
         */
        const val LARGE_KEYS_HEIGHT_PCT = 130
        const val LARGE_KEYS_LEGEND_PCT = 115

        val HEIGHT_RANGE = 70..140
        val CORNER_RANGE = 0..100
        val DEPTH_RANGE = 0..100
        val WIDTH_RANGE = 60..100
        val LEGEND_RANGE = 70..150
        val SPRING_RANGE = 0..100
        val GAP_RANGE = 0..10

        /** The gap between the rows (#26): the usual one is [ROW_GAP_EXTRA_DP] more than the gap between keys. */
        val ROW_GAP_RANGE = 0..16
        private const val ROW_GAP_EXTRA_DP = 2

        /** The empty space under the keyboard (#26), in steps of [SPACE_BELOW_STEP]. */
        val SPACE_BELOW_RANGE = 0..60
        const val SPACE_BELOW_STEP = 2

        val HAPTIC_RANGE = 0..100
        val LIGHT_RANGE = 10..100

        /** The light effects' speed (#51), in steps of [LIGHT_SPEED_STEP]: a quarter to twice their own. */
        val LIGHT_SPEED_RANGE = 25..200
        const val LIGHT_SPEED_STEP = 25

        val PHOTO_ZOOM_RANGE = 100..400
        val PHOTO_POS_RANGE = 0..100
        val PHOTO_DIM_RANGE = 0..85
        val PHOTO_BLUR_RANGE = 0..100

        /**
         * How far above the finger the lens is (#401): 0 to 96 dp in steps of 4, 24 dp by default, a little
         * more than a fingertip's half so the key under the finger stays in sight.
         */
        val LENS_OFFSET_RANGE = 0..96
        const val LENS_OFFSET_STEP = 4
        const val DEFAULT_LENS_OFFSET_DP = 24

        /** [dp] as a lens offset the slider offers: clamped to [LENS_OFFSET_RANGE], to the nearest step. */
        fun lensOffsetStep(dp: Int): Int {
            val from = LENS_OFFSET_RANGE.first
            val steps = ((dp.coerceIn(LENS_OFFSET_RANGE) - from) / LENS_OFFSET_STEP.toFloat()).roundToInt()
            return from + steps * LENS_OFFSET_STEP
        }

        /** The hold time in lens mode (#682): 0.5 to 3 seconds in steps of 0.1, 1 second by default. */
        val LENS_HOLD_RANGE = 500..3000
        const val LENS_HOLD_STEP = 100
        const val DEFAULT_LENS_HOLD_MS = 1000

        /** [ms] as a lens hold time the slider offers: clamped to [LENS_HOLD_RANGE], to the nearest step. */
        fun lensHoldStep(ms: Int): Int {
            val from = LENS_HOLD_RANGE.first
            val steps = ((ms.coerceIn(LENS_HOLD_RANGE) - from) / LENS_HOLD_STEP.toFloat()).roundToInt()
            return from + steps * LENS_HOLD_STEP
        }

        const val DEFAULT_TINT = 0xFF303030.toInt()

        /** The long-press time (#39): 150 to 800 ms in steps of 50, 300 ms as before the setting. */
        val LONG_PRESS_RANGE = 150..800
        const val LONG_PRESS_STEP = 50
        const val DEFAULT_LONG_PRESS_MS = 300

        /** [ms] as a long-press time the slider offers: clamped to [LONG_PRESS_RANGE], to the nearest step. */
        fun longPressStep(ms: Int): Int {
            val from = LONG_PRESS_RANGE.first
            val steps = ((ms.coerceIn(LONG_PRESS_RANGE) - from) / LONG_PRESS_STEP.toFloat()).roundToInt()
            return from + steps * LONG_PRESS_STEP
        }

        /** Missing or broken values fall back to the defaults. */
        fun fromMap(m: Map<String, String?>): KeyboardStyle {
            val d = KeyboardStyle()
            fun int(key: String, range: IntRange, default: Int) =
                m[key]?.toIntOrNull()?.coerceIn(range) ?: default
            fun bool(key: String, default: Boolean) = m[key]?.toBooleanStrictOrNull() ?: default
            /** A setting that may follow the shape: [OWN], or a value in [range]. */
            fun ownOr(key: String, range: IntRange) =
                m[key]?.toIntOrNull()?.let { if (it == OWN) OWN else it.coerceIn(range) } ?: OWN
            val font = LegendFont.byName(m[FONT])
            val tint = m[PHOTO_TINT]?.toLongOrNull(16)?.toInt()?.or(0xFF shl 24) ?: DEFAULT_TINT
            val dim = int(PHOTO_DIM, PHOTO_DIM_RANGE, d.photoDimPct)
            val skin = Skins.byId(m[SKIN])
            return KeyboardStyle(
                theme = BackdropKeys.byId(m[THEME], tint, dim) ?: Themes.byId(m[THEME]),
                shape = KeyShape.byName(m[SHAPE]),
                heightPct = int(HEIGHT, HEIGHT_RANGE, d.heightPct),
                responsiveKeys = bool(RESPONSIVE_KEYS, d.responsiveKeys),
                legendPct = int(LEGEND, LEGEND_RANGE, d.legendPct),
                largeKeysLayout = bool(LARGE_KEYS_LAYOUT, d.largeKeysLayout),
                numberRow = bool(NUMBER_ROW, d.numberRow),
                largeNumberRow = bool(LARGE_NUMBER_ROW, d.largeNumberRow),
                sizeBeforeLargeKeys = run {
                    val height = m[BEFORE_HEIGHT]?.toIntOrNull()?.coerceIn(HEIGHT_RANGE)
                    val responsive = m[BEFORE_RESPONSIVE]?.toBooleanStrictOrNull()
                    val legend = m[BEFORE_LEGEND]?.toIntOrNull()?.coerceIn(LEGEND_RANGE)
                    if (height != null && responsive != null && legend != null) SizeBefore(height, responsive, legend) else null
                },
                lensOffsetDp = m[LENS_OFFSET]?.toIntOrNull()?.let(::lensOffsetStep) ?: d.lensOffsetDp,
                lensHoldMs = m[LENS_HOLD]?.toIntOrNull()?.let(::lensHoldStep) ?: d.lensHoldMs,
                lensSpeech = bool(LENS_SPEECH, d.lensSpeech),
                springPct = int(SPRING, SPRING_RANGE, d.springPct),
                gapDp = int(GAP, GAP_RANGE, d.gapDp),
                rowGapDp = ownOr(ROW_GAP, ROW_GAP_RANGE),
                // To a step of the slider, which takes no other value.
                spaceBelowDp = int(SPACE_BELOW, SPACE_BELOW_RANGE, d.spaceBelowDp) / SPACE_BELOW_STEP * SPACE_BELOW_STEP,
                hapticPct = int(HAPTIC, HAPTIC_RANGE, d.hapticPct),
                releaseHaptic = bool(RELEASE_HAPTIC, d.releaseHaptic),
                spaceHapticOwn = bool(SPACE_HAPTIC_OWN, d.spaceHapticOwn),
                spaceHapticPct = int(SPACE_HAPTIC_PCT, HAPTIC_RANGE, d.spaceHapticPct),
                cursorTicks = bool(CURSOR_TICKS, d.cursorTicks),
                deleteTicks = bool(DELETE_TICKS, d.deleteTicks),
                fasterDelete = bool(FASTER_DELETE, d.fasterDelete),
                longPressMs = m[LONG_PRESS]?.toIntOrNull()?.let(::longPressStep) ?: d.longPressMs,
                uppercaseLegends = bool(UPPERCASE, d.uppercaseLegends),
                showHints = bool(HINTS, d.showHints),
                suggestionSize = SuggestionSize.byName(m[SUGGESTION_SIZE]),
                keyPreview = bool(PREVIEW, d.keyPreview),
                blankKeys = bool(BLANK_KEYS, d.blankKeys),
                accentKeys = bool(ACCENT_KEYS, d.accentKeys),
                glowLegends = bool(GLOW, d.glowLegends),
                lights = LightEffect.byName(m[LIGHTS]),
                lightPct = int(LIGHT_PCT, LIGHT_RANGE, d.lightPct),
                // To a step of the slider, which takes no other value.
                lightSpeedPct = int(LIGHT_SPEED, LIGHT_SPEED_RANGE, d.lightSpeedPct) / LIGHT_SPEED_STEP * LIGHT_SPEED_STEP,
                autoCaps = bool(AUTO_CAPS, d.autoCaps),
                doubleSpacePeriod = bool(DOUBLE_SPACE, d.doubleSpacePeriod),
                spaceCursor = bool(SPACE_CURSOR, d.spaceCursor),
                commaKey = bool(COMMA_KEY, d.commaKey),
                periodKey = bool(PERIOD_KEY, d.periodKey),
                tabletKeys = bool(TABLET_KEYS, d.tabletKeys),
                mechanical = bool(MECHANICAL, d.mechanical),
                case = KeyboardCase.byName(m[CASE]),
                backdrop = Backdrop.byName(m[BACKDROP]),
                photoZoomPct = int(PHOTO_ZOOM, PHOTO_ZOOM_RANGE, d.photoZoomPct),
                photoXPct = int(PHOTO_X, PHOTO_POS_RANGE, d.photoXPct),
                photoYPct = int(PHOTO_Y, PHOTO_POS_RANGE, d.photoYPct),
                photoDimPct = dim,
                photoBlurPct = int(PHOTO_BLUR, PHOTO_BLUR_RANGE, d.photoBlurPct),
                photoTint = tint,
                photoRev = m[PHOTO_REV]?.toLongOrNull() ?: d.photoRev,
                font = font,
                // Saved before weights existed: the font's own weight, so the keys look as they did.
                legendWeight = LegendWeight.byName(m[WEIGHT]) ?: font.defaultWeight,
                cornerPct = ownOr(CORNER, CORNER_RANGE),
                depthPct = ownOr(DEPTH, DEPTH_RANGE),
                widthPct = int(WIDTH, WIDTH_RANGE, d.widthPct),
                entrance = bool(ENTRANCE, d.entrance),
                lighting = LightingStyle.fromMap(m),
                // Saved before modes existed: the mode that draws the saved theme as it was (#46).
                themeMode = m[THEME_MODE]?.let(ThemeMode::byName) ?: ThemeModes.keepingLook(m[THEME]),
                // Saved before #435: the theme's own rim, as round keys always had.
                rimColor = RimColor.byName(m[RIM_COLOR]),
                rimFinish = RimFinish.byName(m[RIM_FINISH]),
                letterStyle = LetterStyle.byName(m[LETTER_STYLE]),
                // An unknown skin (saved by a newer version) is none: no effects, no deck.
                skin = skin?.id ?: "",
                outline = KeyOutline.byName(m[OUTLINE]),
                effects = if (skin != null && bool(SKIN_EFFECTS, false)) skin.effects else KeyEffects.NONE,
                deck = if (skin != null && bool(SKIN_DECK, false)) skin.deck else null,
                legendItalic = bool(ITALIC, d.legendItalic),
                iconFollowsEnter = bool(ICON_FOLLOWS_ENTER, d.iconFollowsEnter),
            )
        }

        /** Release animation length for [springPct]: 260 ms at 0, 60 ms at 100. */
        fun releaseMs(springPct: Int): Long = (260 - 2 * springPct.coerceIn(SPRING_RANGE)).toLong()
    }
}
