package com.github.dm17ryk.smartaikeyboard.ui

import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.engine.TabletKeys
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageButton
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.layout.Accents
import com.github.dm17ryk.smartaikeyboard.layout.KeySpec
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardSpec
import com.github.dm17ryk.smartaikeyboard.layout.ScriptMarks
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader
import com.github.dm17ryk.smartaikeyboard.layout.LargeKeysLayout
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropDrawable
import com.github.dm17ryk.smartaikeyboard.sound.KeySound
import com.github.dm17ryk.smartaikeyboard.sound.KeySoundPlayer
import com.github.dm17ryk.smartaikeyboard.sound.SoundRules
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backlight
import com.github.dm17ryk.smartaikeyboard.ui.theme.CaseDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardCase
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LegendTypefaces
import com.github.dm17ryk.smartaikeyboard.ui.theme.LetterStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.DeckDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.CapEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyOutline
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyRole
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeySpot
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.LegendGlow
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.NewYearOverlay
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.SkinKeyOptions
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.bedUnder
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.haloBed
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.withBed
import com.github.dm17ryk.smartaikeyboard.ui.letters.StyledLegendView
import com.github.dm17ryk.smartaikeyboard.ui.lens.LensController
import com.github.dm17ryk.smartaikeyboard.ui.lens.LensExtrasLook
import com.github.dm17ryk.smartaikeyboard.ui.lens.LensTarget
import com.github.dm17ryk.smartaikeyboard.ui.lens.LensVoice
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.functionLegend
import com.github.dm17ryk.smartaikeyboard.ui.theme.hintLegend
import com.github.dm17ryk.smartaikeyboard.ui.theme.letterLegend
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

class DynamicKeyboardView(
    private val context: Context,
    /**
     * A skin's deck not drawn before is rendered off the main thread, its colors standing in meanwhile: only
     * for the settings preview (#622), where a pick shows at once. The keyboard itself leaves it off and draws
     * the deck whole from the first frame. Set once, when the view is made.
     */
    val decksInBackground: Boolean = false,
    private val onKey: (KeyEvent) -> Unit
) {
    // ВАЖНО: существующий порядок НЕ меняю, новые ключи ДОБАВЛЕНЫ В КОНЕЦ
    enum class SpecialKey { SHIFT, LANG, SPACE, DELETE, ENTER, LANG_PREV, LANG_NEXT,
        CURSOR_LEFT, CURSOR_RIGHT, DELETE_WORD,
        // Новые режимные клавиши (добавлены в конец, чтобы дифф был чистым)
        MODE_NUM, MODE_SYM, MODE_ALPHA,
        /** Opens the emoji panel (the key next to the mode switch). */
        EMOJI,
        /** Opens the digit pad of a number, phone or date field (#146). */
        MODE_PAD,
        /** Delete with Shift on (#38): deletes the character after the cursor, or the selection. */
        DELETE_FORWARD,
        /** The half-space of Persian (#1291). It only names the key: a tap types U+200C like a letter. */
        HALF_SPACE,
        /**
         * Sliding left from Delete (#38): shows the [KeyEvent.count] words before the cursor selected,
         * the ones the release deletes; 0 puts the cursor back where the slide started.
         */
        SELECT_WORDS,
        /**
         * Sliding up from Delete (#406): shows the [KeyEvent.count] sentences before the cursor selected,
         * the ones the release deletes; 0 puts the cursor back where the slide started, as for [SELECT_WORDS].
         */
        SELECT_SENTENCES,
        /**
         * Deletes [KeyEvent.count] sentences before the cursor (#406, #407): the ones a slide shows
         * selected, or, with no slide shown, one at a time (a hold of Delete).
         */
        DELETE_SENTENCE,
        /** A hold of Delete with Shift on (#407): the word, or the sentence, after the cursor. */
        DELETE_WORD_FORWARD, DELETE_SENTENCE_FORWARD,
        /** Sliding vertically after holding Space (#402). */
        CURSOR_UP, CURSOR_DOWN,
        ;

        /**
         * Which marks this key's worn rim takes (#435): from its name, so they stay while its icon changes
         * (Shift, Enter) and from one build of the app to the next.
         */
        val wearSeed: Int get() = name.hashCode()
    }
    /**
     * [touch]: where a letter key was hit, relative to its centre in key widths (for the corrector), or
     * where a plain tap hit the space bar, relative to the bar's centre in letter-key widths (#304);
     * [holdMs]: how long it was held, from down to up (debug log); [count]: how many words or sentences
     * [SpecialKey.DELETE_WORD] and [SpecialKey.DELETE_SENTENCE] delete or [SpecialKey.SELECT_WORDS] and
     * [SpecialKey.SELECT_SENTENCES] select; [upAt]: when the finger
     * left a tapped letter (SystemClock.uptimeMillis), to tell how long the key waited (#292);
     * [autoCapital]: the letter went out with the Shift auto caps turned on ([setAutoShift]), not
     * one the user pressed (#605).
     */
    data class KeyEvent(
        val text: String? = null,
        val special: SpecialKey? = null,
        val touch: Touch? = null,
        val holdMs: Long? = null,
        val count: Int = 1,
        val upAt: Long? = null,
        val autoCapital: Boolean = false,
    )

    /**
     * Puts a key's long-press options in order and hears which one was picked (#120). [page] is the
     * layout's name ("English", "Symbols"), [key] the key's label as the layout writes it, and every
     * option is as written too, before Shift (so "à" and "À" count as one).
     */
    interface LongPressOrder {
        /** [options] as the popup shows them: the first one over the key. */
        fun order(page: String, key: String, options: List<String>): List<String>
        fun picked(page: String, key: String, option: String)
    }

    /** The order of the long-press options (#120); null keeps every key's own order and counts nothing (the settings' preview). */
    var longPressOrder: LongPressOrder? = null

    /** Opens voice typing, first on the comma's long press (#948); null where it is not offered, and the comma is as it was. */
    var onVoice: (() -> Unit)? = null
        set(value) {
            field = value
            showVoiceMark()
        }

    /** The settings' preview shows the comma's microphone as an ordinary field does (#1281), though nothing listens there. */
    var previewsVoice = false

    /** The microphone in the comma's corner (#1281), on the page shown, and how its key is laid out anew; null where the look has no marks. */
    private var voiceMark: Pair<View, () -> Unit>? = null

    /** Whether [legend] is the comma's with its microphone shown. */
    private fun isVoiceMark(legend: KeyLegend) = legend.corner != null && legend.corner === voiceMark?.first

    private val voiceMarkVisibility get() = if (onVoice != null || previewsVoice) View.VISIBLE else View.INVISIBLE

    /** The mark is there only while the key's menu has the microphone; without it the comma is as if it never had one. */
    private fun showVoiceMark() {
        val (mark, layOut) = voiceMark ?: return
        if (mark.visibility == voiceMarkVisibility) return
        mark.visibility = voiceMarkVisibility
        layOut()
    }

    /** The page shown: its layout's name, else its label; what [LongPressOrder] counts picks under. */
    private var pageName = ""

    /** The page actually on screen, including a fallback to standard keys on wide windows. */
    var largeKeysShown = false
        private set

    /** Whether the drawn row spacing differs from the standard geometry used by the simulator. */
    var stretchedRowsShown = false
        private set

    /**
     * Look and feel of the keys; takes effect on the next [buildInto]. Kept as the keys are drawn
     * ([KeyboardStyle.keysDrawn]): a New Year skin's own keys whatever the shape (#535).
     */
    var style: KeyboardStyle = KeyboardStyle()
        set(value) { field = value.keysDrawn(); skinWorn = field.skinWorn }

    /** Whether the [style] wears a skin, its key options drawn in the skin's colours (#623). */
    private var skinWorn = false

    /** Lighting under the keys; [buildInto] registers every keycap with it. */
    private val lights = KeyLightAnimator()

    /**
     * The row of the keys being built, from the top of the page, and the page's rows, -1 and 0 outside a
     * build: a skin's sculpted caps and its marks on chosen keys follow them (#494).
     */
    private var buildRow = -1
    private var buildRows = 0

    /**
     * A keycap; unless [lit] is false it is registered for lights here (letters register with their label),
     * with [onLegend] taking its legend color as the light changes it ([function] keys keep their legend strength).
     * [sound] is the kind of key it sounds like when pressed (#20).
     */
    private fun keycap(
        palette: KeyPalette,
        lit: Boolean = true,
        isSpaceBar: Boolean = false,
        sound: KeySound = KeySound.LETTER,
        function: Boolean = false,
        /**
         * Which key it is, set once here: a worn rim's marks follow it (#435), the same on every redraw and
         * whatever icon or label the key shows later.
         */
        seed: Int,
        /** What the key is for: a skin's outline, effects and decorations follow it (#494). */
        role: KeyRole = KeyRole.LETTER,
        /** Which letter of its row the key is (Shift not counted), -1 for the other keys: a skin's mark on a chosen key (#494). */
        col: Int = -1,
        /** The character key's label: a "say the letter" sound pack speaks it (#529). */
        letter: String? = null,
        /** Whether the key carries its role's caption: not ABC, which goes back to the letters (#593). */
        captioned: Boolean = true,
        /** The key whose skin cap it wears: its [role]'s, or the Enter's for an accent Shift or Delete (#623). */
        capRole: KeyRole = role,
        onLegend: ((Int) -> Unit)? = null,
    ) = style.keycap(
        palette, context.resources.displayMetrics.density, role, seed,
        spot = if (buildRow >= 0) KeySpot(buildRow, col) else null, rows = buildRows,
        text = if (captioned) { id -> context.getString(id) } else null,
        capRole = capRole,
    ).also { cap ->
        cap.wearSeed = seed
        cap.onLargePage = largeKeysShown
        if (lit) lights.register(cap, palette, function, onLegend)
        // Every key vibrates on its own press and release, by its own size; the space bar may have its own strength.
        cap.onPressChange = { down ->
            if (down) keepDrawn()
            sounds.key(sound, down, letter)
            if (vibrates()) haptics.key(down, cap.bounds.width(), style.keyHapticPct(isSpaceBar))
        }
    }

    private val haptics = KeyHaptics(context)
    private val sounds = KeySoundPlayer.get(context)
    private val entrance = EntranceAnimator(sounds)

    /**
     * Plays the entrance (#49) on the keys shown now, when the style allows: the keycaps snap onto bare
     * switches whose stems take the color of the chosen sound's switch.
     */
    fun playEntrance() {
        val container = root ?: return
        if (style.entrance) entrance.play(container, EntranceTiming.stemColor(sounds.profile, style.theme.accent.top))
    }

    /** Ends a running entrance at once (the keyboard is hidden). */
    fun finishEntrance() = entrance.finish()

    /** Whether the entrance is under way. */
    val entrancePlaying: Boolean get() = entrance.playing

    /** The key views in [container] (the keys of its rows, not a panel's views). */
    fun keyViewsIn(container: LinearLayout): List<View> = EntranceAnimator.keyRows(container).flatten()

    /** Told when an entrance had to be ended because it did not end by itself (#286); see [EntranceAnimator.onStalled]. */
    var onEntranceStalled: ((EntranceAnimator.Stall) -> Unit)?
        get() = entrance.onStalled
        set(value) { entrance.onStalled = value }

    /** The padding each container had before a case added its frame. */
    private val basePadding = java.util.WeakHashMap<View, IntArray>()

    /**
     * Room the system navigation bar needs below the keys (set by the IME from window insets).
     * The case frame is added on top of it, so a rebuild never pushes keys under the bar.
     */
    var bottomInsetPx: Int = 0

    /**
     * The width in px the keys get when narrower than the screen: in one-handed mode (#30) the share the
     * side strip leaves them, on a wide screen the widest they may be (#264)
     * ([com.github.dm17ryk.smartaikeyboard.ime.OneHanded.Split.keysWidthPx]); 0 = the whole screen width.
     * Gaps and vibration are rated against a letter of this narrower row; takes effect on the next build.
     */
    var keysWidthPx: Int = 0

    /** One-handed mode (#30): how much the fixed-width bottom-row keys shrink (1 = not at all). */
    var bottomKeyScale: Float = 1f

    /**
     * The keyboard is a tablet's, both hands on it (#1124). Its keys stand where a phone's do, at the same shares
     * of the width however the tablet is held: the eye looks for a key where it is used to it. So the bottom row's
     * keys take their shares of a phone's row ([phoneShare]) in place of fixed widths. Takes effect on the next build.
     */
    var onTablet: Boolean = false

    /** The share of a phone's bottom row that a key [fixedDp] wide takes there, with the gap beside it. */
    private fun phoneShare(fixedDp: Int): Float = (fixedDp + style.gapDp) / PHONE_ROW_DP

    /** Where a tablet's space bar is on a page with or without the comma and the point; the arrow keys (#1124) are beside it. */
    private fun tabletSpace(comma: Boolean, point: Boolean, halfSpace: Boolean): TabletKeys {
        val arrow = if (style.tabletKeys) phoneShare(ARROW_KEY_DP) else 0f
        val before = phoneShare(MODE_KEY_DP) + (if (emojiKey) phoneShare(EMOJI_KEY_DP) else 0f) + (if (comma) phoneShare(PUNCT_KEY_DP) else 0f) + arrow
        val after = arrow + (if (point) phoneShare(PUNCT_KEY_DP) else 0f) + phoneShare(ENTER_KEY_DP) +
            (if (halfSpace) phoneShare(PUNCT_KEY_DP) else 0f)
        return TabletKeys(before.toDouble(), 1.0 - after)
    }

    /** Where a tablet's keys of the letter page [spec] are, for the corrector (#1124); null on a phone. */
    fun tabletKeys(spec: KeyboardSpec): TabletKeys? =
        if (!onTablet || spec.largeKeys) null else tabletSpace(style.commaKey, style.periodKey, ScriptMarks.of(spec.lang)?.halfSpace == true)

    /**
     * The share of their height the rows keep in a short window (#263, [KeyboardSize.windowFit]); 1 = all
     * of it. Takes effect on the next build.
     */
    var rowFit: Float = 1f

    /** [rowFit] with the usual gap between the rows (#26, [KeyboardSize.usualRowFit]): the keys' width and [rowStretch] follow it. */
    var usualRowFit: Float = 1f

    /**
     * The field has lines to move between (#402): after holding Space, a vertical slide moves the
     * cursor up or down. Read when the hold starts, so it needs no rebuild.
     */
    var cursorLines: Boolean = true

    /** The width of one letter's cell in a full row of keys. */
    private fun letterCellPx(): Int = rowWidthPx() / KeyboardSize.LETTERS_PER_ROW

    private fun rowWidthPx(): Int = keysWidthPx.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels

    /**
     * Whether a large keys layout (#387) with [keysAcross] keys across its rows keeps its keys' shape at
     * the keys' width and height now ([KeyboardSize.largeKeysFit]).
     */
    fun fitsLargeKeys(keysAcross: Int): Boolean = KeyboardSize.largeKeysFit(style, density, usualRowFit, rowWidthPx(), keysAcross)

    /**
     * The letter page drawn from a layout file's [standard] page with the style now (#387): the large keys
     * layout when Large keys for low vision is on and its keys keep their shape here (a phone upright),
     * otherwise the standard one; each with its digit row or without it, as its Number row setting says.
     */
    fun letterPage(standard: KeyboardSpec): KeyboardSpec {
        if (!standard.digitRow || standard.rows.size < 2) return standard
        val large = if (style.largeKeysLayout) {
            LargeKeysLayout.reflow(standard, LargeKeysLayout.Arrangement.EVEN_WIDTH, digitRow = style.numberRowShown(large = true))
                .takeIf { fitsLargeKeys(LargeKeysLayout.keysAcross(it)) }
        } else null
        val page = large ?: if (style.numberRowShown(large = false)) standard else LargeKeysLayout.withoutDigitRow(standard)
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "letterPage requestedLarge=${style.largeKeysLayout} large=${page.largeKeys} " +
                "digits=${page.digitRow} rows=${page.rows.size} width=${rowWidthPx()} fit=$rowFit skin=${style.skin}")
        }
        return page
    }

    /**
     * How much taller than the letter page's own rows the key rows of [spec] are drawn: a page with fewer
     * rows shares the missing ones' room ([KeyboardSize.pageRows]), so its rows are farther apart: the
     * distance from one row's centre to the next (key and gap) against the letter page's own at the usual gap.
     * A row gap the user set (#26) moves the rows apart, or closer, for the corrector as on the screen.
     */
    fun rowStretch(spec: KeyboardSpec): Double {
        val gap = KeyboardSize.rowGapPx(style, density)
        val own = KeyboardSize.keyRowPx(style, density, usualRowFit) + KeyboardSize.usualRowGapPx(style, density)
        val drawn = KeyboardSize.pageRows(style, density, rowFit, keyRows = spec.rows.size).keyRowPx + gap
        return if (own > 0) drawn.toDouble() / own else 1.0
    }

    /** The case frame thickness in px for the current style. */
    fun caseFramePx(): Int = KeyboardSize.caseFramePx(style, density)

    /**
     * The navigation bar under [container] is [insetPx] high (from the window insets): the keys keep
     * room for it and the frame above it, and the case closes above it (#323). The keys do not move. The
     * user's own space under the keyboard (#26) comes on top.
     */
    fun applyBottomInset(container: View, insetPx: Int) {
        bottomInsetPx = insetPx
        container.setPadding(container.paddingLeft, container.paddingTop, container.paddingRight, roomUnderPx() + caseFramePx())
        (container.background as? CaseDrawable)?.bottomInsetPx = roomUnderPx()
    }

    /** What lies under the keyboard's case: the navigation bar and the user's own space (#26). */
    private fun roomUnderPx(): Int = bottomInsetPx + KeyboardSize.spaceUnderPx(style, density)

    /**
     * Draws what the keys have behind them (background, case or the skin's deck) in [container] behind a panel
     * shown there in place of the keys, for the current style (#593): the emoji and clipboard panels let it through.
     */
    fun drawBehindPanel(container: LinearLayout) = applyCase(container)

    /** Draws the background, the case or the plain deck behind the keys and makes room for a case frame. */
    private fun applyCase(container: LinearLayout) {
        val base = basePadding.getOrPut(container) {
            intArrayOf(container.paddingLeft, container.paddingTop, container.paddingRight)
        }
        val frame = caseFramePx()
        container.setPadding(base[0] + frame, base[1] + frame, base[2] + frame, roomUnderPx() + frame)
        // Halos drawn under all the keys (#478) need a layer under them, with or without the skin's deck.
        val halos = haloBed(style.effects)
        when {
            style.backdrop != Backdrop.NONE -> container.background =
                BackdropDrawable(context, style, BackdropDrawable.KEYBOARD_SIDE).withBed(halos, container, density, style.cornerRatio)
            style.case == KeyboardCase.NONE -> style.deck?.let { container.background = DeckDrawable(it, density, decksInBackground).withBed(bedUnder(it, style.effects), container, density, style.cornerRatio) }
                ?: halos?.let { container.background = ColorDrawable(style.theme.deck).withBed(it, container, density, style.cornerRatio) }
                ?: container.setBackgroundColor(style.theme.deck)
            else -> container.background =
                CaseDrawable(style.case, style.theme.deck, style.theme.dark, context.resources.displayMetrics.density)
                    .also { it.bottomInsetPx = roomUnderPx() }
        }
        newYearOverlay(container)
    }

    /**
     * A New Year skin's garland of lights and the special keys' badges lie over all the keys of [container]
     * (#535): in its overlay, under the lens drawn there too (#401). The one there stays for new keys while the
     * pictures are the same (its image is drawn again, not made again); none without a New Year skin.
     */
    private fun newYearOverlay(container: LinearLayout) {
        val decor = style.effects.newYear
        val old = NewYearOverlay.of(container)
        if (old != null && decor != null && old.drawsFor(decor, style.outline, style.cornerRatio, density)) {
            old.keysChanged()
            return
        }
        if (old != null) {
            container.overlay.remove(old)
            old.release()
            container.setTag(R.id.new_year_overlay, null)
        }
        if (decor == null) return
        val overlay = NewYearOverlay(decor, style.outline, style.cornerRatio, density, container, { legendFont() }) { entrance.playing }
        container.setTag(R.id.new_year_overlay, overlay)
        container.overlay.add(overlay)
    }

    /** Stops the light animation while the keyboard is hidden; an open lens (#401) and the keys' bubbles (#894) close. */
    fun pauseLights() {
        lights.stop()
        dropDrawn()
        lens.release()
        popup.release()
    }

    /** Resumes the light animation when the keyboard is shown again. */
    fun resumeLights() = lights.start()

    /** The color of the app being typed in, for the pressed-key color (#48); null when it has none. */
    var appColor: Int?
        get() = lights.appColor
        set(value) { lights.appColor = value }

    /**
     * A soft glow around a letter [legend] on [palette] when the backlight is up (#161); without the backlight's,
     * [own]. No glow clears one left from an earlier style.
     */
    private fun glow(tv: TextView, palette: KeyPalette, legend: Int, own: LegendGlow?) {
        val pct = style.lighting.backlightPct
        val color = Backlight.glow(palette.top, legend, pct)
        // A typewriter skin's outline for the rim (#598) is no glow: it is drawn crisp round the letters, [radiusDp]
        // out, and a glow (#623) goes round it. A letter style's view draws no outline: it keeps it as a thin shadow.
        val rim = style.effects.legendGlow?.takeIf { it.overRim && color == 0 && tv is OutlinedLegendView }
        (tv as? OutlinedLegendView)?.outline(rim?.color ?: 0, (rim?.radiusDp ?: 0f) * density)
        val round = own?.takeUnless { it.overRim && tv is OutlinedLegendView }
        when {
            color != 0 -> tv.setShadowLayer(Backlight.glowRadiusDp(pct) * density, 0f, 0f, color)
            round != null -> tv.setShadowLayer(round.radiusDp * density, 0f, round.dyDp * density, round.color)
            else -> tv.setShadowLayer(0f, 0f, 0f, 0)
        }
    }

    /** A letter under a skin with Glowing spectrum letters on (#623): its key's palette with that legend, its corner symbol, its glow. */
    private class SpectrumLetter(val palette: KeyPalette, val hint: Int, val glow: LegendGlow?)

    /** The [hue] of the spectrum on a skin's [role] key drawn in [own], kept readable on that key's own face as the skin draws it. */
    private fun spectrumLetter(hue: Float, own: KeyPalette, role: KeyRole): SpectrumLetter {
        val face = SkinKeyOptions.faceAsDrawn(own, style.theme, style.effects, role, style.shape)
        val filmed = SkinKeyOptions.filmed(face, style.effects, role, style.shape)
        val lightest = SkinKeyOptions.lightestFace(filmed, style.effects, role, style.shape)
        val worn = SkinKeyOptions.worn(face, own.legend, style.effects, role, style.shape)
        val legend = SkinKeyOptions.spectrumLegend(hue, own.legend, listOf(face, own.top, filmed, worn))
        val glow = SkinKeyOptions.spectrumGlow(style.effects.legendGlow?.takeUnless { it.overRim }, hue, legend, face, if (worn != face) worn else lightest)
        val hint = SkinKeyOptions.spectrumHint(hue, legend, style.theme.hintFor(own), worn)
        return SpectrumLetter(own.copy(legend = legend), hint, glow?.dimmed(style.lighting.backlightPct))
    }

    /** This glow under a backlight turned down to [pct]: it goes out with the letters. */
    private fun LegendGlow.dimmed(pct: Int): LegendGlow {
        if (pct >= Backlight.NEUTRAL) return this
        val alpha = (color ushr 24) * pct.coerceAtLeast(0) / Backlight.NEUTRAL
        return copy(color = (color and 0x00FFFFFF) or (alpha shl 24))
    }

    /**
     * How much larger the legends are for the keys' height (#386, [KeyboardSize.legendScale]): above
     * 100% they grow with the keys, on top of the Letter size setting.
     */
    private val legendScale get() = KeyboardSize.legendScale(style)

    /**
     * A label's size in px: [base] sp at the Letter size setting and the keys' height ([legendScale]). It
     * follows the system font size only up to [LegendFit.MAX_FONT_SCALE]: the keys do not grow with the
     * font, so the labels cannot (#266).
     */
    private fun legendPx(base: Float) =
        base * style.legendPct / 100f * legendScale * density * LegendFit.fontScale(systemFontScale)

    /**
     * A corner hint's or the space bar arrows' size in px: [base] sp at the Letter size and the keys'
     * height ([legendScale]), never grown by the font size (#266).
     */
    private fun hintPx(base: Float) =
        base * style.legendPct / 100f * legendScale * density * LegendFit.hintScale(systemFontScale)

    private val systemFontScale get() = context.resources.configuration.fontScale

    /** Palette of the letter key at position [pos] (in key widths) of a row [width] keys wide. */
    private fun letterPalette(row: Int, pos: Float, width: Float): KeyPalette {
        val x = pos / width
        val p = style.theme.letterAt(row, x)
        // A skin may colour letters and digits apart: there the key takes the spectrum itself ([spectrumLetter], #623).
        if (!style.glowLegends || skinWorn) return p
        val glow = ThemeColors.hsl(spectrumHue(pos, width), 0.95f, if (ThemeColors.isLight(p.top)) 0.38f else 0.68f)
        return p.copy(legend = ThemeColors.legendOn(p.top, glow))
    }

    /** The spectrum's hue at [pos] of a row [width] keys wide: warm on the left to violet on the right. */
    private fun spectrumHue(pos: Float, width: Float): Float = 20f + 280f * pos / width

    /** The hue of a letter there under a worn skin with Glowing spectrum letters on (#623); null when it keeps its colour. */
    private fun skinHue(pos: Float, width: Float): Float? = if (style.glowLegends && skinWorn) spectrumHue(pos, width) else null

    /** Shift and Delete: the accent palette when the style asks for accent keys; a worn skin's own accent (#623). */
    private val editPalette get() = if (style.accentKeys) style.accentKeyPalette else style.theme.function
    /** Поставщик подписей языков для бабла: Triple(prev, current, next) */
    var langPeekProvider: (() -> Triple<String, String, String>)? = null

    /** A finger went down on a key that types [text], or on Space or Enter (null): the key itself comes when it is lifted (#1177). */
    var onKeyDown: ((text: String?) -> Unit)? = null

    // ---------- настройки режима (минимальные поля, без изменения моделей) ----------
    /** Shows the emoji key next to the mode switch in the bottom row. */
    var emojiKey: Boolean = true

    /**
     * Lens mode for low vision (#401), switched by the Lens tool: touches on the keys move a focus under
     * the finger, shown enlarged in a lens above it, and lifting types the key in focus ([LensController]).
     * No gestures meanwhile. Under TalkBack's touch exploration it stays out of the way: the keys work as
     * TalkBack expects. Takes effect at the next touch.
     */
    var lensMode: Boolean = false

    /** What says the lens's focus aloud (#401), or null with speech off. */
    var lensVoice: LensVoice? = null

    /** Every key of the page the lens can pick (#401), as built. */
    private val lensTargets = mutableListOf<LensTarget>()

    /** The lens of [lensMode] (#401). */
    private val lens = LensController(
        container = { root },
        targets = { lensTargets },
        holdMs = { style.lensHoldMs.toLong() },
        offsetPx = { style.lensOffsetDp * density },
        deck = { style.theme.deck },
        extrasLook = {
            LensExtrasLook(style.theme.popup, style.theme.popupText, KeyPopup.SELECTED_COLOR, KeyPopup.OPTION_SP * legendScale * scaledDensity)
        },
        tick = { if (vibrates()) haptics.tick() },
        longPressed = ::doHapticLong,
        voice = { lensVoice },
        unseen = { blankLabels.filter { it.isAttachedToWindow } },
        picturing = { take ->
            reportBlankInk(pictured = true)
            take()
            reportBlankInk(pictured = false)
        },
    )

    private val scaledDensity: Float get() = density * context.resources.configuration.fontScale

    /** Whether a finger is down in lens mode, the lens shown (#401). */
    val lensOpen: Boolean get() = lens.isOpen

    /** The lens's controller, for the tests (#401): where it is drawn, what is in focus. */
    internal val lensForTests: LensController get() = lens

    /** Every key the lens can pick on the page shown, for the tests. */
    internal val lensTargetsForTests: List<LensTarget> get() = lensTargets

    /**
     * Shows the lens with the finger on the key named [label] (a letter as it types, or Shift, Delete,
     * Space, Enter, Emoji), still, for the screenshot tests (#401); with [extra] at 0 or more, that key's
     * extra characters open, the finger on that one. False without such a key.
     */
    fun showLensOver(label: String, extra: Int = -1): Boolean =
        lens.showAt({ it.label() == label || (it.nameRes != 0 && context.getString(it.nameRes) == label) }, extra)

    /** Hides the lens without typing (#401). */
    fun closeLens() = lens.close()

    /** Whether lens mode takes the touches now (#401): on, and TalkBack is not exploring by touch. */
    private fun lensTakesTouches(): Boolean {
        if (!lensMode) return false
        val a11y = context.getSystemService(AccessibilityManager::class.java)
        return !(a11y?.isEnabled == true && a11y.isTouchExplorationEnabled)
    }

    /**
     * The touch a key picked with the lens gives the corrector (#401): its centre, an exact touch, marked as
     * picked so the touch model does not learn it as where the finger lands.
     */
    private val lensTouch = Touch(0f, 0f, picked = true)

    /**
     * The page is the 123 or the symbols page, not letters: it shows the comma and period keys whatever
     * [KeyboardStyle.commaKey] and [KeyboardStyle.periodKey] say, so they stay one tap away (#119).
     */
    var symbolPage: Boolean = false

    /** The keys around the letters of the page's language, which the 123 and the symbols page keep (#1291); null for most languages. */
    var scriptMarks: ScriptMarks? = null

    /** Whether the bottom row shows the comma key: always on [symbolPage], on letters as the user chose. */
    private fun showsComma() = symbolPage || style.commaKey

    /** Whether the bottom row shows the period key: always on [symbolPage], on letters as the user chose. */
    private fun showsPeriod() = symbolPage || style.periodKey

    /** Нижний левый переключатель: текст и спецключ (обычно "123" или "ABC") */
    var bottomModeLabel: String = "123"
    var bottomModeToggle: SpecialKey = SpecialKey.MODE_NUM

    /** Замена шифта в последней строке: текст и спецключ (обычно "{&=" или "123") */
    var leftEdgeLabel: String? = null
    var leftEdgeToggle: SpecialKey? = null

    // ---------- Haptics ----------
    var hapticsEnabled: Boolean = true
    /** Whether any vibration may play: the keyboard allows it and the user's strength is above 0. */
    private fun vibrates() = hapticsEnabled && style.hapticPct > 0
    private fun doHapticLong(v: View) { if (vibrates()) v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }

    // ---------- Shift ----------
    private enum class ShiftMode { OFF, ONE_SHOT, LOCKED }
    private var shiftMode: ShiftMode = ShiftMode.OFF
    private fun setShiftMode(newMode: ShiftMode) {
        autoShifted = false
        if (shiftMode != newMode) { shiftMode = newMode; refreshLabels() }
    }

    private fun consumeOneShot() { if (shiftMode == ShiftMode.ONE_SHOT) setShiftMode(ShiftMode.OFF) }

    /** Whether the current one-shot Shift was turned on by [setAutoShift], not by the user. */
    private var autoShifted = false

    /** Whether the next letter gets its capital from auto caps: the one-shot Shift is [autoShifted]. */
    private fun isAutoShifted(): Boolean = autoShifted && shiftMode == ShiftMode.ONE_SHOT

    /**
     * Capitalizes the next letter at the start of a sentence. Never touches Caps Lock or a Shift
     * the user turned on; only takes back a Shift it turned on itself.
     */
    fun setAutoShift(capitalize: Boolean) {
        when {
            capitalize && shiftMode == ShiftMode.OFF -> { setShiftMode(ShiftMode.ONE_SHOT); autoShifted = true }
            !capitalize && autoShifted && shiftMode == ShiftMode.ONE_SHOT -> setShiftMode(ShiftMode.OFF)
        }
    }

    /** The editor's Enter action (EditorInfo.IME_ACTION_*), shown as the Enter key's icon. */
    var enterAction: Int = EditorInfo.IME_ACTION_UNSPECIFIED
    private fun isShiftActive(): Boolean = shiftMode != ShiftMode.OFF

    /** The language's two-letter code ("En"), for a space bar too narrow for its name (#1267). Set before [langLabel]. */
    var langCode: String? = null

    /** Метка языка — теперь отображается в кастомном SpaceBarView */
    var langLabel: String = "En"
        set(value) {
            field = value
            spaceBar?.setLanguageName(value, langCode)
            specialTextButtons[SpecialKey.SPACE]?.text = value // на случай, если SpaceBarView ещё не создан
        }

    private var root: LinearLayout? = null

    private data class LetterViews(
        val root: FrameLayout,
        val mainLabel: TextView,
        val altLabel: TextView?,
        val base: String,
        val altBase: String?,
        val spec: KeySpec
    )
    private val letterViews = mutableListOf<LetterViews>()

    /** The labels blank keys lay out but do not draw (#50), the comma's and the full stop's too: the lens draws them. */
    private val blankLabels = mutableListOf<TextView>()

    /** The capital's drop each blank label's face would have been told with its box ([reportLegendInk]). */
    private val blankDrops = HashMap<TextView, Int>()
    /** Every key label of the page, fitted to one size clear of the corner hints (#266). */
    private val legends = mutableListOf<KeyLegend>()
    /** The labels of the large keys layout (#387) and how far down each capital is moved now, in px ([dropCapital]). */
    private val capitalShift = HashMap<TextView, Int>()
    /** The keycaps under the large keys layout's labels (#387): where their faces are, for [pageLift]. */
    private val largeCaps = HashMap<TextView, KeycapDrawable>()
    /** How far up every label of the large keys layout is moved now, in px ([pageLift], #669). */
    private var largeLift = 0
    /** Where the large keys' letters reach, once measured for the page ([largeLetters], #768). */
    private var largeLettersAt: RectF? = null
    /** The large keys' letters' and hints' ink per px of their size, once measured for the page ([largeInk], #768). */
    private var largeInkAt: LargeInk? = null

    /** The height of a large page's middle letter and of its middle hint, each per px of its size (#768). */
    private class LargeInk(val letter: Float, val hint: Float)
    /** How much less every capital of the large keys layout drops now, in px ([pageCapitalUp], #669). */
    private var capitalUp = 0
    /** The row of the page each key's label is in, from the top: a large key's (#825), a normal key's (#853). */
    private val keyRow = HashMap<TextView, Int>()
    /** The large keys' labels fitted on a skin's own face (#768), not on a rimmed key's round face (#779). */
    private val onSkinFace = HashSet<TextView>()
    /**
     * Each large letter's share of its size with Shift off and on where the page's letter rows take sizes of their own
     * ([fitLargeRows], #825); empty while the page takes one size.
     */
    private val rowShares = HashMap<TextView, LargeRows.Share>()
    /** How far up each such letter goes, its row's own lift ([pageLift], #825); others take [largeLift]. */
    private val rowLift = HashMap<TextView, Int>()
    /** How much less each such letter's capital drops, its row's own ([pageCapitalUp], #825); others take [capitalUp]. */
    private val rowCapitalUp = HashMap<TextView, Int>()
    /** The place the page's large letters were put in ([chooseLargePlace], [keepLargeFloor]): each row starts from it (#825). */
    private var largePlace = 0
    /** How [keepLargeFloor] held the hints there: their share of their size and the least they give way to; null when it did not. */
    private var floorHints: Pair<Float, Float>? = null
    /** How far up each corner hint of the large keys layout is moved now, in px ([raiseLargeHints], #669). */
    private val hintRaise = HashMap<View, Float>()
    /** Tells a large key's cap where its corner hint is drawn now, raised or not: its washes and a gem's plate follow it (#669). */
    private val placeHint = HashMap<View, () -> Unit>()
    /** The labels whose keycap's shade follows them as drawn (#598): the cap, and how far below the face's middle the label sits. */
    private val legendShades = HashMap<TextView, Pair<KeycapDrawable, Float>>()
    private val specialTextButtons = mutableMapOf<SpecialKey, Button>()
    private val specialIconButtons = mutableMapOf<SpecialKey, AppCompatImageButton>()

    // popup для символов
    private val popup = KeyPopup(context)
    internal val previewForTests: View? get() = popup.previewForTests

    /**
     * How far above the page the previews of its top row reach, on whichever page they reach farthest (#1137), so that the
     * keyboard's window need not grow on the way from page to page; 0 without previews.
     */
    var previewReachPx = 0
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val hidePopupRunnable = Runnable { popup.hideAll() }

    // Space бабл (языки)
    private val langBubble by lazy { LangSwipeBubble(context) }

    // задержка превью
    var defaultSinglePreviewDurationMs: Long = 50L

    private fun dp(v: Int) = (context.resources.displayMetrics.density * v).toInt()

    // ---------- регистр ----------
    /** The capital and small letters of the keyboard's language, never of the phone's (#1100): set before the page is built. */
    var casing: Casing = Casing.PLAIN
    private fun toUpper(s: String) = casing.upper(s)
    private fun toLower(s: String) = casing.small(s)
    /** Whether the shown page has letter case; symbol pages keep π, θ and µ as written. */
    private var cased = true
    /**
     * Whether the shown page is a language's letters (also one without case, as Hebrew), not the digits or
     * symbols page, whose π is a symbol in a letter's place (#593).
     */
    private var letterPage = true
    private fun shifted(): Boolean = cased && isShiftActive()
    private fun displayMain(text: String): String = displayMain(text, shifted())
    /** How a key's [text] is shown, with Shift on or off ([shift]). */
    private fun displayMain(text: String, shift: Boolean): String = when {
        !cased -> text
        shift || style.uppercaseLegends -> toUpper(text)
        else -> toLower(text)
    }

    /** What the option [alt] of a long press types, with Shift as it is now; [ScriptMarks.shown] makes its label. */
    private fun typedAlt(alt: String): String {
        if (!shifted() || alt.isEmpty()) return alt
        val ch = alt.codePointAt(0)
        if (!Character.isLetter(ch)) return alt
        // One letter, possibly followed by combining marks (а + stress mark): the letter takes the case,
        // the marks stay. Longer strings (emoji, "gʹ") stay as written.
        val baseEnd = Character.charCount(ch)
        if (!alt.substring(baseEnd).all(Accents::isCombiningMark)) return alt
        // ß has no single capital (it would become "SS"): keep such letters as they are.
        val upper = toUpper(alt.substring(0, baseEnd))
        return if (upper.codePointCount(0, upper.length) == 1) upper + alt.substring(baseEnd) else alt
    }

    private fun outputFor(base: String): String = if (shifted()) toUpper(base) else base

    // ---------- UI build ----------
    private var spaceBar: SpaceBarView? = null

    fun buildInto(container: LinearLayout, spec: KeyboardSpec, letterRows: Int = spec.rows.size) {
        val rowsH = KeyboardSize.pageRows(style, density, rowFit, keyRows = spec.rows.size, letterRows = letterRows)
        val keyH = rowsH.keyRowPx
        startBuild(container, spec, letterRows, keyH)
        val (rowTop, halfGap) = rowMetrics()
        // The large keys layout (#387): its fewer, wider letters take their size from the key.
        val large = if (spec.largeKeys) largeLegend(keyH) else null

        // The spec's rows and the bottom row.
        buildRows = spec.rows.size + 1

        // Ряд 0 (цифры) — как в текущей логике проекта: это spec.rows.first()
        if (spec.digitRow && spec.rows.isNotEmpty()) {
            buildRow = 0
            val numbers = spec.rows.first()
            val row0 = LinearLayout(context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, keyH)
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            numbers.keys.forEachIndexed { i, k ->
                // The row in the digits' place is the digit row on every page: a skin's digit colors carry
                // over to the symbols there (#593).
                val cell = makeKeyCell(
                    k, defaultSinglePreviewDurationMs, letterPalette(0, i + 0.5f, numbers.keys.size.toFloat()), col = i,
                    hue = skinHue(i + 0.5f, numbers.keys.size.toFloat()),
                    role = KeyRole.DIGIT,
                )
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    leftMargin = halfGap; rightMargin = halfGap
                }
                row0.addView(cell.root, lp); letterViews.add(cell)
            }
            container.addView(row0)
        }
        buildLetterRows(container, spec, rowTop, keyH, halfGap, large)
        buildBottomRow(container, rowTop, halfGap, rowsH.bottomRowPx)
        finishBuild(container)
    }

    /**
     * The legends of the large keys layout (#387) on keys [keyH] px high: the capitals' height
     * [LARGE_LETTER_CAP_SHARE] of the key's, at the Letter size setting and the font size (up to
     * [LegendFit.MAX_FONT_SCALE]). The keys' height is in [keyH] already, so [legendScale] is not applied
     * again. [fitLegends] still keeps every label inside its key, with a margin at each side, and clear of its hint.
     */
    private fun largeLegend(keyH: Int): LargeLegend {
        val paint = Paint().apply { typeface = legendFont(); textSize = MEASURE_PX }
        val bounds = Rect().also { paint.getTextBounds("H", 0, 1, it) }
        val capPerPx = bounds.height() / MEASURE_PX
        val base = if (capPerPx > 0f) keyH * LARGE_LETTER_CAP_SHARE / capPerPx else legendPx(LETTER_LEGEND_SP)
        val labelPx = base * style.legendPct / 100f * LegendFit.fontScale(systemFontScale)
        // Never smaller than the letters of the layout with a digit row.
        val hint = hintPx(LARGE_HINT_LEGEND_SP)
        return LargeLegend(maxOf(labelPx, legendPx(LETTER_LEGEND_SP)), hint, hint * LARGE_LABEL_DROP)
    }

    /**
     * The label's and the hint's size in px on a key of the large keys layout (#387), and how far below
     * the face's centre the label sits, to leave its corner hint room.
     */
    private data class LargeLegend(val labelPx: Float, val hintPx: Float, val labelDropPx: Float)

    /**
     * Builds a digit pad (#146): every row of [spec] in equal key widths, with the function keys
     * where the page puts them ([KeySpec.special]), and no space-bar row below. The rows share the
     * height of the letter page, so the keyboard keeps its size when a pad opens.
     */
    fun buildPadInto(container: LinearLayout, spec: KeyboardSpec, letterRows: Int) {
        val padH = KeyboardSize.padRowsPx(style, density, rowFit, rows = spec.rows.size, letterRows = letterRows)
        startBuild(container, spec, letterRows, padH.first())
        val (rowTop, halfGap) = rowMetrics()
        buildRows = spec.rows.size
        spec.rows.forEachIndexed { r, row ->
            buildRow = r
            val rowView = LinearLayout(context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, padH[r])
                    .apply { if (r > 0) topMargin = rowTop }
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            row.keys.forEachIndexed { i, k -> addPadKey(rowView, k, r, i, row.keys.size, halfGap) }
            container.addView(rowView)
        }
        finishBuild(container)
    }

    /** [onKeyDown] for a Space or Enter that types with a click: the touch still goes to the button. */
    @SuppressLint("ClickableViewAccessibility")
    private fun View.tellsWordEnd() = setOnTouchListener { _, ev ->
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) onKeyDown?.invoke(null)
        false
    }

    private fun addPadKey(row: LinearLayout, k: KeySpec, r: Int, i: Int, count: Int, halfGap: Int) {
        val weighted = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            leftMargin = halfGap; rightMargin = halfGap
        }
        // The pad's function keys can be picked with the lens too (#401), each as its tap.
        when (k.special) {
            PAD_DELETE -> addDeleteColumn(row, halfGap)
            PAD_ENTER -> {
                val b = iconButton(SpecialKey.ENTER, style.theme.accent, KeySound.ENTER).apply {
                    setKeyIcon(enterIcon(enterAction))
                    setOnClickListener { onKey(KeyEvent(special = SpecialKey.ENTER)) }
                    tellsWordEnd()
                }
                row.addView(b, weighted); specialIconButtons[SpecialKey.ENTER] = b
                lensTargets += LensTarget(b, character = false, label = { context.getString(R.string.key_name_enter) }, nameRes = R.string.key_name_enter) {
                    onKey(KeyEvent(special = SpecialKey.ENTER))
                }
            }
            PAD_SPACE -> {
                val b = iconButton(SpecialKey.SPACE, style.theme.function, KeySound.SPACE).apply {
                    setKeyIcon(R.drawable.ic_key_space)
                    setOnClickListener { onKey(KeyEvent(special = SpecialKey.SPACE)) }
                    tellsWordEnd()
                }
                row.addView(b, weighted)
                lensTargets += LensTarget(b, character = false, label = { context.getString(R.string.key_name_space) }, nameRes = R.string.key_name_space) {
                    onKey(KeyEvent(special = SpecialKey.SPACE))
                }
            }
            PAD_ABC -> {
                val label = k.label.ifEmpty { "ABC" }
                val b = textFunctionButton(SpecialKey.MODE_ALPHA, label)
                b.setOnClickListener { onKey(KeyEvent(special = SpecialKey.MODE_ALPHA)) }
                row.addView(b, weighted); specialTextButtons[SpecialKey.MODE_ALPHA] = b
                lensTargets += LensTarget(b, character = false, label = { label }) { onKey(KeyEvent(special = SpecialKey.MODE_ALPHA)) }
            }
            else -> {
                val cell = makeKeyCell(k, defaultSinglePreviewDurationMs, letterPalette(r, i + 0.5f, count.toFloat()), legendSp = PAD_LEGEND_SP, col = i, hue = skinHue(i + 0.5f, count.toFloat()))
                row.addView(cell.root, weighted); letterViews.add(cell)
            }
        }
    }

    /** The gap above a row and the side margin of a key; the rows' heights come from [KeyboardSize]. */
    private fun rowMetrics(): Pair<Int, Int> {
        val rowTop = KeyboardSize.rowGapPx(style, density)
        val gap = dp(style.gapDp)
        // Narrower keys (#138): the part of a letter's cell they do not fill becomes space at each side.
        val cell = letterCellPx()
        val halfGap = gap / 2 + cell * (100 - style.widthPct) / 200
        // The bottom row's keys have fixed widths: narrower keys give up that extra space from the
        // key itself, not from the space bar, which would otherwise shrink to nothing on a small screen.
        bottomNarrowPx = 2 * (halfGap - gap / 2)
        return rowTop to halfGap
    }

    /**
     * Makes every key answer a screen reader or a switch device (#1214): most keys act on touches only, which
     * such a click is not. A finger's touches do not come this way, so no key acts twice.
     */
    private fun offerClicks() = lensTargets.forEach { target ->
        // A character's keycap takes the touches; the screen reader's key is the whole cell, with its name.
        val key = if (target.character) target.view.parent as View else target.view
        key.accessibilityDelegate = KeyClicks(target)
    }

    /**
     * A key's click is its tap, as the lens types it (#401). Its long press's characters are offered as actions
     * by name, since the popup is picked from by sliding; on Shift a long click is Caps Lock, as a hold is.
     */
    private inner class KeyClicks(private val target: LensTarget) : View.AccessibilityDelegate() {
        private val isShift get() = target.view === specialIconButtons[SpecialKey.SHIFT]

        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            // A character's key is named by what it types now, Shift and all.
            if (target.character && info.contentDescription == null) info.contentDescription = target.label()
            info.isClickable = true
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            if (isShift) {
                info.isLongClickable = true
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK)
            }
            OPTION_ACTIONS.zip(target.extras()).forEach { (id, option) ->
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(id, option))
            }
        }

        override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
            val option = OPTION_ACTIONS.indexOf(action)
            when {
                action == AccessibilityNodeInfo.ACTION_CLICK -> {
                    // The key's own press and release: its sound and vibration, as a tap.
                    target.view.isPressed = true
                    target.view.isPressed = false
                    tellWordEnd()
                    target.type()
                }
                action == AccessibilityNodeInfo.ACTION_LONG_CLICK && isShift ->
                    setShiftMode(if (shiftMode == ShiftMode.LOCKED) ShiftMode.OFF else ShiftMode.LOCKED)
                option >= 0 && option < target.extras().size -> {
                    tellWordEnd()
                    target.typeExtra(option)
                }
                else -> return super.performAccessibilityAction(host, action, args)
            }
            host.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
            return true
        }

        /** [onKeyDown] for the keys whose touch calls it: the characters, Space and Enter. */
        private fun tellWordEnd() {
            if (target.character) onKeyDown?.invoke(target.label())
            else if (target.nameRes == R.string.key_name_space || target.nameRes == R.string.key_name_enter) onKeyDown?.invoke(null)
        }
    }

    private fun finishBuild(container: LinearLayout) {
        offerClicks()
        buildRow = -1
        buildRows = 0
        fillGaps(container)
        // Hexagon keys that interlock (#482): only their drawing moves, past their cells, every key keeps its
        // cell. A glow that spreads past a key is a halo drawn under all the keys (CapEffect.Halo.under).
        if (style.outline == KeyOutline.HONEYCOMB) HoneycombRows.lay(container, KeyboardSize.usualRowGapPx(style, density)) else container.clipChildren = true
        addSpaceBelow(container)
        // A New Year skin's snow reaches past the keys' cells (#535); another skin is clipped to the padding again.
        if (style.effects.newYear != null) NewYearWiring.wire(container) else container.clipToPadding = true
        refreshLabels()
        container.post { lights.start() }
    }

    /**
     * Keeps the drawn keys as a picture in the graphics memory, a layer, from the first press until the keyboard goes
     * away (#1143): a frame in which only a preview moves lays it down whole, and a pressed key draws only its own area
     * in it anew. Without it each frame drew all the keys near the change again, too much for an old tablet's processor.
     *
     * At rest there is none: opening the keyboard draws the keys once, straight into the window. None either under a
     * light that never rests, which draws every key anew anyway, nor in a window not drawn by the graphics chip, where
     * a layer is one more bitmap.
     */
    private fun keepDrawn() {
        val container = root ?: return
        if (container.layerType != View.LAYER_TYPE_NONE || style.lights.animated || !container.isHardwareAccelerated) return
        container.setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    /** The keys are drawn straight into the window again (see [keepDrawn]). */
    private fun dropDrawn() {
        root?.let { if (it.layerType != View.LAYER_TYPE_NONE) it.setLayerType(View.LAYER_TYPE_NONE, null) }
    }

    /** Clears [container] and sets up the look, lights and vibration for a new page of keys. */
    private fun startBuild(container: LinearLayout, spec: KeyboardSpec, letterRows: Int, keyHeight: Int) {
        entrance.finish() // gives back the keys' own background before the new keys are built
        lens.release() // it shows the keys being taken away
        lensTargets.clear()
        container.removeAllViews()
        root = null
        root = container
        if (style.lights.animated) dropDrawn()
        // Keys sit where the layout file puts them on screen, in every locale: an RTL system
        // language must not mirror the rows, the corner hints or the popups anchored to keys.
        container.layoutDirection = View.LAYOUT_DIRECTION_LTR
        // Its labels run the way their first letter does, as in the keyboard's own window, and never
        // take the direction of a page the keyboard is shown on: Settings sets the phone's language on
        // its pages, and on a right-to-left phone that would mirror the "[ ]" and "( )" hints.
        container.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        letterViews.clear()
        blankLabels.clear()
        blankDrops.clear()
        legends.clear()
        capitalShift.clear()
        largeCaps.clear()
        largeLift = 0
        largeLettersAt = null
        largeInkAt = null
        largeFitted = false
        // A Large keys page held to a normal key's size holds only itself (#768): never the page built after it.
        largeFloorShare = null
        capitalUp = 0
        keyRow.clear()
        onSkinFace.clear()
        rowShares.clear()
        rowLift.clear()
        rowCapitalUp.clear()
        largeSizeOfNormal = 0f
        largePlace = 0
        floorHints = null
        hintRaise.clear()
        placeHint.clear()
        legendCaps.clear()
        digitLegends.clear()
        markLegends.clear()
        marksOnRim.clear()
        markDrops.clear()
        largeHintsOnTop.clear()
        hintsOnRim = false
        heldByCorners = false
        rimDropShare = 0f
        rimDrops.clear()
        rimRowShares.clear()
        rimShift.clear()
        legendShades.clear()
        specialTextButtons.clear()
        specialIconButtons.clear()
        spaceBar = null
        cased = spec.cased
        letterPage = spec.cased || spec.lang.isNotEmpty()
        largeKeysShown = spec.largeKeys
        val ownHeight = KeyboardSize.keyRowPx(style, density, rowFit)
        stretchedRowsShown = keyHeight != ownHeight
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "build rows=${spec.rows.size} letterRows=$letterRows large=$largeKeysShown " +
                "keyPx=$keyHeight ownPx=$ownHeight stretched=$stretchedRowsShown")
        }
        pageName = spec.name.ifEmpty { spec.label }

        applyCase(container)
        lights.reset(container)
        haptics.host = container
        haptics.strengthPct = style.hapticPct
        haptics.onRelease = style.releaseHaptic
        // About ten letters across a row; other keys are rated against one letter's width.
        haptics.letterWidthPx = letterCellPx()
        lights.setUp(style)
        popup.setColors(style.theme.popup, style.theme.popupText)
        popup.textScale = legendScale
        val topRow = spec.rows.firstOrNull()?.keys.orEmpty().flatMap { listOf(it.label, it.label.uppercase()) }
        previewReachPx = if (style.keyPreview) popup.previewReach(maxOf(keyHeight, tallestKeyPx(letterRows)), topRow) else 0
    }

    /** The keys of the pages with the fewest rows, 123 and the digit pads, which share the height of [letterRows] letter rows. */
    private fun tallestKeyPx(letterRows: Int): Int = maxOf(
        KeyboardSize.pageRows(style, density, rowFit, keyRows = SIGN_PAGE_ROWS, letterRows = letterRows).keyRowPx,
        KeyboardSize.padRowsPx(style, density, rowFit, rows = PAD_ROWS, letterRows = letterRows).first(),
    )

    private fun buildLetterRows(
        container: LinearLayout, spec: KeyboardSpec, rowTop: Int, keyH: Int, halfGap: Int, large: LargeLegend? = null,
    ) {
        // Остальные ряды: последняя строка может иметь Shift или замену (leftEdgeToggle)
        val letterRows = spec.letterRows
        // Without a digit row (#387) the first letter row takes its place, at the top, without the gap above.
        val firstRow = if (spec.digitRow) 1 else 0
        letterRows.forEachIndexed { idx, row ->
            buildRow = idx + firstRow
            val isLastRow = (idx == letterRows.lastIndex)
            val gapAbove = if (buildRow > 0) rowTop else 0
            val rowView = LinearLayout(context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, keyH).apply { topMargin = gapAbove }
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            if (isLastRow) {
                // либо {&=}/123 (toggle), либо стандартный Shift
                val leftEdge = when {
                    leftEdgeToggle != null && !leftEdgeLabel.isNullOrEmpty() -> {
                        addModeEdgeButton(rowView, halfGap, leftEdgeToggle!!, leftEdgeLabel!!); EDGE_KEY_WIDTHS
                    }
                    cased -> { addShiftColumn(rowView, halfGap); EDGE_KEY_WIDTHS }
                    // Letters without capitals (Hebrew, Arabic) have no use for Shift (#272): the row
                    // starts with its letters, which take the room.
                    else -> 0f
                }
                row.keys.forEachIndexed { i, k ->
                    // Shift and Delete take about 1.5 key widths each.
                    val width = row.keys.size + leftEdge + EDGE_KEY_WIDTHS
                    val palette = letterPalette(buildRow, leftEdge + i + 0.5f, width)
                    val cell = makeKeyCell(k, defaultSinglePreviewDurationMs, palette, large = large, col = i, hue = skinHue(leftEdge + i + 0.5f, width))
                    val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        leftMargin = halfGap; rightMargin = halfGap
                    }
                    rowView.addView(cell.root, lp); letterViews.add(cell)
                }
                addDeleteColumn(rowView, halfGap)
            } else {
                row.keys.forEachIndexed { i, k ->
                    val palette = letterPalette(buildRow, i + 0.5f, row.keys.size.toFloat())
                    val cell = makeKeyCell(k, defaultSinglePreviewDurationMs, palette, large = large, col = i, hue = skinHue(i + 0.5f, row.keys.size.toFloat()))
                    val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        leftMargin = halfGap; rightMargin = halfGap
                    }
                    rowView.addView(cell.root, lp); letterViews.add(cell)
                }
            }
            container.addView(rowView)
        }
    }

    private fun buildBottomRow(container: LinearLayout, rowTop: Int, halfGap: Int, rowH: Int) {
        // Нижний ряд: [ 123/ABC ] [ emoji ] [ , ] [ SPACE ] [ . ] [ ENTER ]
        buildRow = buildRows - 1
        val bottom = LinearLayout(context).apply {
            layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH).apply { topMargin = rowTop }
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        addModeBottomButton(bottom, bottomModeToggle, bottomModeLabel, fixedDp = MODE_KEY_DP, leftM = halfGap, rightM = halfGap)
        if (emojiKey) addSpecialFixedIcon(bottom, SpecialKey.EMOJI, R.drawable.ic_tb_emoji, fixedDp = EMOJI_KEY_DP, leftM = halfGap, rightM = halfGap)
        // A key turned off (#119) is not built at all: the space bar, the one key with a weight, takes its room.
        if (showsComma()) addSpecialComa(bottom, fixedDp = PUNCT_KEY_DP, leftM = halfGap, rightM = halfGap)
        val arrows = onTablet && style.tabletKeys
        if (arrows) addArrowKey(bottom, SpecialKey.CURSOR_LEFT, halfGap)
        val halfSpace = !symbolPage && scriptMarks?.halfSpace == true
        val space = if (onTablet) tabletSpace(showsComma(), showsPeriod(), halfSpace).let { (it.spaceEnd - it.spaceStart).toFloat() } else 1f
        addSpaceBar(bottom, weight = space, leftM = halfGap, rightM = halfGap)
        if (halfSpace) addHalfSpace(bottom, halfGap)
        if (arrows) addArrowKey(bottom, SpecialKey.CURSOR_RIGHT, halfGap)
        if (showsPeriod()) addSpecialDot(bottom, fixedDp = PUNCT_KEY_DP, leftM = halfGap, rightM = halfGap)
        addSpecialFixedIcon(bottom, SpecialKey.ENTER, enterIcon(enterAction), fixedDp = ENTER_KEY_DP, leftM = halfGap, rightM = halfGap)
        container.addView(bottom)
    }

    /**
     * Hands the gaps between keys to the keys: every key of every row is wrapped in a [GapFrame]
     * that covers half the gap on each side and half the gap to the rows above and below. The
     * margins become the frames' padding, so the keys keep their size, place and look. The last row
     * gets the room under it ([KeyboardSize.bottomMarginPx], #624), where its keys' rims and glow
     * are drawn whole; a tap there goes to the key above it, as a tap in a gap does.
     */
    private fun fillGaps(container: LinearLayout) {
        val fitted = style.outline == KeyOutline.FITTED
        val material = style.effects.caps.filterIsInstance<CapEffect.Material>().firstOrNull()
        if (material != null || fitted) {
            DebugLog.event("skin_geometry", "finish" to material?.finish?.name, "fitted" to fitted,
                "gapDp" to style.gapDp, "rows" to container.childCount)
        }
        val rows = (0 until container.childCount).mapNotNull { container.getChildAt(it) as? LinearLayout }
        val gapAbove = rows.map { (it.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: 0 }
        val below = KeyboardSize.bottomMarginPx(style, density)
        rows.forEachIndexed { j, row ->
            val top = gapAbove[j] - gapAbove[j] / 2
            val bottom = gapAbove.getOrNull(j + 1)?.let { it / 2 } ?: below
            (row.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.topMargin = 0
                if (lp.height > 0) lp.height += top + bottom
                row.layoutParams = lp
            }
            val keys = (0 until row.childCount).map { row.getChildAt(it) }
            row.removeAllViews()
            keys.forEach { key -> row.addView(wrapInGap(key, top, bottom, fitted || material != null)) }
        }
    }

    /**
     * The room below the keys when they keep their size in a taller keyboard (#25, responsive keys off,
     * [KeyboardSize.spaceBelowPx]): an empty strip under the last row, inside the case and the
     * background, so the keyboard is as tall as with responsive keys and a panel shown in place of the
     * keys takes the same height.
     */
    private fun addSpaceBelow(container: LinearLayout) {
        val below = KeyboardSize.spaceBelowPx(style, density, rowFit)
        if (below <= 0) return
        container.addView(View(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, below))
    }

    private fun wrapInGap(key: View, top: Int, bottom: Int, extendCap: Boolean): View {
        val lp = key.layoutParams as LinearLayout.LayoutParams
        val left = lp.leftMargin
        val right = lp.rightMargin
        // #516. Draw into the existing gap, without moving the key, legend or touch target.
        if (extendCap) {
            val cell = key as? ViewGroup
            val cap = (key.background as? KeycapDrawable) ?: (cell?.getChildAt(0)?.background as? KeycapDrawable)
            if (cap != null) {
                cell?.clipChildren = false
                // The last row's stones reach as far down as the others', whatever room is under them (#624).
                cap.fitBlock(left, top, right, bottom.coerceAtMost(KeyboardSize.rowGapPx(style, density) / 2))
            }
        }
        val frame = GapFrame(context, key, left, top, right, bottom) { dx, dy ->
            DebugLog.event("gap", "dx" to (dx / density).toInt(), "dy" to (dy / density).toInt())
        }
        // A touch during the entrance puts every keycap in place first, then types as usual.
        frame.beforePress = entrance::finish
        // Lens mode (#401): the lens takes the touches on the keys, no key sees them.
        // Each key's touch stays where it went down, to its end, also when lens mode is turned on or off meanwhile.
        frame.interceptTouch = { ev ->
            val takes = lensTakesTouches()
            (lens.busy || takes) && lens.onTouch(frame, ev, mayStart = takes)
        }
        val inner = FrameLayout.LayoutParams(
            if (lp.width == 0) ViewGroup.LayoutParams.MATCH_PARENT else lp.width,
            lp.height,
            Gravity.CENTER,
        )
        frame.addView(key, inner)
        frame.layoutParams = LinearLayout.LayoutParams(
            if (lp.width > 0) lp.width + left + right else lp.width,
            ViewGroup.LayoutParams.MATCH_PARENT,
            lp.weight,
        )
        return frame
    }

    private val density get() = context.resources.displayMetrics.density

    // ---------- буквы ----------
    @SuppressLint("ClickableViewAccessibility")
    private fun makeKeyCell(
        k: KeySpec,
        singlePreviewDurationMs: Long,
        given: KeyPalette = style.theme.letter,
        cornerIcon: Int? = null,
        voice: Boolean = false,
        legendSp: Float = LETTER_LEGEND_SP,
        large: LargeLegend? = null,
        /** Which letter of its row it is (see [keycap]). */
        col: Int = -1,
        /** What the key is for, when not what its label says (the digit row's place, #593). */
        role: KeyRole? = null,
        /** Its hue of the spectrum under a skin ([skinHue]); null for the skin's own colours. */
        hue: Float? = null,
        /** Whether it is the bottom row's comma or full stop ([markLegends], #845). */
        mark: Boolean = false,
    ): LetterViews {
        val altHintRaw = hintFrom(k)
        val altHint = altHintRaw?.let { ScriptMarks.shown(typedAlt(it)) }

        // A skin may color digits and the punctuation keys apart from the letters (#494).
        val keyRole = role ?: KeyRole.ofLabel(k.label)
        val own = style.theme.paletteFor(keyRole, given)
        val spectrum = hue?.let { spectrumLetter(it, own, keyRole) }
        val palette = spectrum?.palette ?: own
        // A skin's marks on chosen keys go to the letters and digits there: a symbol in a letter's place on
        // another page gets none (#593).
        val markCol = if (markable(k.label)) col else -1
        val cap = keycap(palette, lit = false, role = keyRole, seed = k.label.hashCode(), col = markCol, letter = k.label)
        val buttonBg = View(context).apply { background = cap }
        val cell = FrameLayout(context)
        val legend = style.letterLegend(palette)
        val themeHint = spectrum?.hint ?: style.theme.hintFor(palette)
        val hint = style.hintLegend(palette, themeHint)
        val fullPx = large?.labelPx ?: legendPx(legendSp)
        val hintFullPx = large?.hintPx ?: hintPx(HINT_LEGEND_SP)
        val tvMain = labelView().apply {
            setTextColor(legend); setTextSize(TypedValue.COMPLEX_UNIT_PX, fullPx)
            typeface = legendFontFor(k.label); text = k.label; gravity = Gravity.CENTER
            includeFontPadding = false
            glow(this, palette, legend, if (spectrum != null) spectrum.glow else style.effects.legendGlow)
        }
        // A fully round typewriter cap has no free corner: like the real ones, it carries the letter only.
        // Rounded less (#434), it has corners like the other shapes.
        val corners = style.cornerHints && !blankPage()
        val tvAlt = altHint?.takeIf { style.showHints && corners }?.let {
            TextView(context).apply {
                setTextColor(hint); setTextSize(TypedValue.COMPLEX_UNIT_PX, hintFullPx)
                typeface = legendFont(); text = it
                includeFontPadding = false
            }
        }
        // A small icon in the corner instead of a symbol (the microphone on the comma).
        val corner: View? = cornerIcon?.takeIf { style.showHints && corners }?.let { res ->
            ImageView(context).apply {
                setImageResource(res)
                scaleType = ImageView.ScaleType.FIT_CENTER
                imageTintList = ColorStateList.valueOf(hint)
            }
        } ?: tvAlt
        corner?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        if (voice && corner is ImageView) corner.visibility = voiceMarkVisibility
        // The theme's own legend: the animator lights it and applies the backlight last (#161). The corner
        // symbol follows the reflections as much of them as reaches where it sits, so it stays readable too.
        val onHint: ((Int) -> Unit)? = when (corner) {
            is TextView -> corner::setTextColor
            is ImageView -> { c -> corner.imageTintList = ColorStateList.valueOf(c) }
            else -> null
        }
        val hintShare = FloatArray(4)
        lights.register(cap, palette, onLegend = { tvMain.setTextColor(it) }, hint = themeHint, hintShare = hintShare, onHint = onHint)
        // Labels sit on the top surface of the keycap and sink with it.
        // The corner already sits on the resting face, so it moves only by the press travel.
        // A large key's label (#387) sits a little lower, under its corner hint.
        val labelDrop = large?.labelDropPx ?: 0f
        tvMain.translationY = labelDrop
        keyRow[tvMain] = buildRow
        if (large != null) {
            capitalShift[tvMain] = 0
            largeCaps[tvMain] = cap
            cap.largeKey = true
        }
        // A blank label too: it is placed as a drawn one is, which the lens shows (#1178).
        if (cap.followsLegend) legendShades[tvMain] = cap to labelDrop
        if (blankPage()) {
            // Blank keys (#50): the label is laid out as ever and only not drawn, so the page keeps its sizes. A screen
            // reader leaves out what is not drawn: the key itself has the name.
            tvMain.alpha = 0f
            blankLabels += tvMain
            cell.contentDescription = displayMain(k.label)
        }
        // A screen reader takes the key as one thing (#1214, [KeyClicks]), not its label and corner sign each.
        tvMain.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        cap.onFaceMoved = { dy ->
            tvMain.translationY = dy + labelDrop + (capitalShift[tvMain] ?: 0) + (rimShift[tvMain] ?: 0f)
            corner?.translationY = dy - cap.restingFaceOffset() - (hintRaise[corner] ?: 0f)
        }

        // The hint as written and as Shift shows it (a letter becomes a capital).
        val hintForms = altHintRaw?.takeIf { tvAlt != null }?.let { listOf(it, toUpper(it)).distinct() }.orEmpty()
        // Every key's label takes the page's one size, also on keys with nothing in the corner.
        // A large key's label (#387) keeps a margin from the key's sides, so a wide letter never touches them.
        // Its corner digit shrinks less, so it stays readable: the label gives way first.
        val sideMargin = if (large != null) LARGE_LETTER_SIDE_MARGIN else 0f
        val minHint = if (large != null) LARGE_MIN_HINT_SHARE else LegendFit.MIN_HINT_SHARE
        // A large key's wide letter is drawn narrower rather than the page's letters smaller (#768); a ring glyph,
        // laid out by its key, keeps its shape.
        val squeezes = large != null && (tvMain as? StyledLegendView)?.letterStyle != LetterStyle.RINGS
        // A normal key's hint is never larger than [HINT_PER_LETTER] of its letter (#853); a large key's is held apart,
        // and the keys under a Large keys page's letters keep their hints as that page sizes them (#768), but the comma's
        // and the full stop's, never larger than [MARK_HINT_PER_MARK] of their mark and off its line (#845).
        val hintCap = when {
            mark -> MARK_HINT_PER_MARK
            large == null && !largeKeysShown -> HINT_PER_LETTER
            else -> Float.MAX_VALUE
        }
        val fit = KeyLegend(tvMain, corner, labelForms(k.label), hintForms, fullPx, hintFullPx, sideMargin, minHint, labelDrop,
            minScaleX = if (squeezes) LARGE_MIN_SCALE_X else 1f, keepsLine = mark && cornerIcon == null, maxHintPerLabelPx = hintCap)
            .also { legends.add(it) }
        legendCaps[fit] = cap
        if (role == KeyRole.DIGIT) digitLegends += fit
        if (mark) markLegends += fit
        cell.addView(buttonBg, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        cell.addView(tvMain, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        corner?.let { view ->
            val size = if (cornerIcon != null) (dp(CORNER_ICON_DP) * legendScale).roundToInt() else ViewGroup.LayoutParams.WRAP_CONTENT
            cell.addView(view, FrameLayout.LayoutParams(size, size).apply { gravity = Gravity.TOP or Gravity.END })
            // Where it ends up (in the corner, or top centre on round keys) sets how much of each wash reaches it.
            // A gem skin's stone sets a plate under it there, its sparkle clear of it (#611).
            fun place(l: Int, t: Int, r: Int, b: Int) {
                if (cell.width <= 0) return
                // A hidden mark has no plate.
                if (view.visibility != View.VISIBLE) return cap.hintAt(cell.width, cell.height, 0f, 0f, 0f, 0f)
                // A large key's hint may sit higher than laid out (#669).
                val up = hintRaise[view] ?: 0f
                cap.washShares(cell.width, cell.height, l.toFloat(), t - up, r.toFloat(), b - up, hintShare)
                cap.hintAt(cell.width, cell.height, l.toFloat(), t - up, r.toFloat(), b - up)
            }
            view.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ -> place(l, t, r, b) }
            if (large != null || voice) placeHint[view] = { place(view.left, view.top, view.right, view.bottom) }
        }
        // Keep the corner on the face of the keycap, whatever the key's shape and width, the label clear of
        // it (#266) and, on every key, inside the key (#386): a big keyboard's letters grow only that far.
        fun layOutLegends(w: Int, h: Int) {
            corner?.let { placeInCorner(it, cap, w, h, fit) }
            measureLegends(fit, cap, w, h)
            if (mark) lowerMark(fit, cap, w, h)
            fitLegends()
        }
        cell.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) layOutLegends(r - l, b - t)
        }
        if (voice) voiceMark = (corner as? ImageView)?.let { icon ->
            icon to {
                if (cell.width > 0 && cell.height > 0) {
                    layOutLegends(cell.width, cell.height)
                    placeHint[icon]?.invoke()
                }
            }
        }

        var longTriggered = false
        var options: List<String> = emptyList()
        // The key's own options in the order shown, as written (before Shift); empty for a key without any.
        var ordered: List<String> = emptyList()
        val page = pageName
        // The microphone stands before the key's options and is none of them: not typed, counted or moved (#948).
        var mic: (() -> Unit)? = null
        val longPressRunnable = Runnable {
            val raw = optionsFrom(k)
            longTriggered = true
            // The option picked most may come first, over the key (#120); a key without options offers itself.
            ordered = if (raw.isEmpty()) emptyList() else longPressOrder?.order(page, k.label, raw) ?: raw
            options = if (raw.isEmpty()) listOf(outputFor(k.label)) else ordered.map { typedAlt(it) }
            doHapticLong(buttonBg)
            mic = onVoice?.takeIf { voice }
            val shown = options.map(ScriptMarks::shown)
            popup.showMulti(cell, if (mic != null) listOf("") + shown else shown, icon = R.drawable.ic_mic_24.takeIf { mic != null })
        }
        val labelForTap = { outputFor(k.label) }
        // Picked with the lens (#401): typed as a tap on its centre, with no hold or landing to log, as the
        // lens showed it when the finger went down. Its extra characters are the long press's, in the same
        // order; a key without any offers none. What is typed is what the lens showed as they opened, even
        // when Shift changed since; the pick is recorded as written.
        // A capital that auto caps put in is told apart from the user's Shift (#605), as for a finger's tap.
        val typeTapped = { out: String ->
            val auto = isAutoShifted()
            consumeOneShot()
            onKey(KeyEvent(text = out, touch = lensTouch, upAt = SystemClock.uptimeMillis(), autoCapital = auto))
        }
        var lensOrdered: List<String> = emptyList()
        var lensTyped: List<String> = emptyList()
        lensTargets += LensTarget(
            buttonBg, character = true, label = labelForTap,
            extras = {
                val raw = optionsFrom(k)
                lensOrdered = if (raw.isEmpty()) emptyList() else longPressOrder?.order(page, k.label, raw) ?: raw
                lensTyped = lensOrdered.map { typedAlt(it) }
                mic = onVoice?.takeIf { voice }
                val shown = lensTyped.map(ScriptMarks::shown)
                if (mic != null) listOf(VOICE_SIGN) + shown else shown
            },
            typeExtra = { at ->
                val i = at - if (mic != null) 1 else 0
                val option = lensOrdered.getOrNull(i)
                val out = lensTyped.getOrNull(i)
                if (i < 0) mic?.invoke()
                if (option != null && out != null) {
                    longPressOrder?.picked(page, k.label, option)
                    val auto = isAutoShifted()
                    consumeOneShot()
                    onKey(KeyEvent(text = out, autoCapital = auto))
                }
            },
            typeShown = typeTapped,
        ) { typeTapped(labelForTap()) }
        var touch: Touch? = null
        // When this key went down. Not MotionEvent.downTime: with two fingers on two keys, the
        // second key's events keep the downTime of the whole gesture, the first finger's press.
        var pressedAt = 0L
        // The long-press time this press is held against: the setting as the key went down.
        var longAfter = 0L

        buttonBg.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressedAt = ev.eventTime
                    buttonBg.isPressed = true
                    val w = buttonBg.width.toFloat()
                    touch = if (w > 0f) Touch((ev.x - w / 2) / w, (ev.y - buttonBg.height / 2f) / w) else null

                    handler.removeCallbacks(hidePopupRunnable)
                    longTriggered = false; options = emptyList()
                    if (style.keyPreview) popup.showSingle(cell, labelForTap())
                    onKeyDown?.invoke(labelForTap())
                    // The long-press time as set now (#39): a change in Settings needs no rebuild of the keys.
                    longAfter = style.longPressMs.toLong()
                    handler.postDelayed(longPressRunnable, longAfter)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (longTriggered && options.isNotEmpty() && popup.isOpenFor(cell)) popup.selectByTouch(ev.rawX, ev.rawY)
                }
                MotionEvent.ACTION_UP -> {
                    buttonBg.isPressed = false
                    handler.removeCallbacks(longPressRunnable)
                    // The finger left in time, but the release came late, the phone being busy: a tap (#1120).
                    if (longTriggered && ev.eventTime - pressedAt < longAfter) {
                        longTriggered = false
                        popup.hideAll()
                    }
                    if (longTriggered && options.isNotEmpty()) {
                        // Another finger's key closed this grid: there is nothing to pick from any more (#1222).
                        if (!popup.isOpenFor(cell)) return@setOnTouchListener true
                        val open = mic
                        val at = popup.pickedIndex() - if (open != null) 1 else 0
                        // The option itself, not its cell's text: a vowel mark is shown on a stroke that is not typed (#1291).
                        val picked = options.getOrNull(at)
                        if (at >= 0) ordered.getOrNull(at)?.let { longPressOrder?.picked(page, k.label, it) }
                        popup.hideAll()
                        if (open != null && at < 0) {
                            open()
                            return@setOnTouchListener true
                        }
                        // Shift is used up before the key goes out, so the editor's reply
                        // (auto-capitalization) can turn it on again for the next letter.
                        val auto = isAutoShifted()
                        consumeOneShot()
                        picked?.let { onKey(KeyEvent(text = it, autoCapital = auto)) }
                    } else {
                        val out = labelForTap()
                        val auto = isAutoShifted()
                        consumeOneShot()
                        onKey(
                            KeyEvent(
                                text = out, touch = touch, holdMs = ev.eventTime - pressedAt, upAt = ev.eventTime,
                                autoCapital = auto,
                            ),
                        )
                        handler.postDelayed(hidePopupRunnable, singlePreviewDurationMs)
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    buttonBg.isPressed = false
                    handler.removeCallbacks(longPressRunnable)
                    handler.removeCallbacks(hidePopupRunnable)
                    popup.hideAll()
                }
            }
            true
        }

        return LetterViews(cell, tvMain, tvAlt, base = k.label, altBase = altHintRaw, spec = k)
    }

    // ---------- спец‑клавиши ----------
    @SuppressLint("ClickableViewAccessibility")
    private fun addShiftColumn(row: LinearLayout, halfGap: Int) {
        val b = iconButton(SpecialKey.SHIFT, editPalette)
        applyShiftVisual(b)
        val longDelay = 250L
        var pressed = false; var longFired = false
        var pressedAt = 0L
        // Shift as it was before the hold locked or unlocked it.
        var before = ShiftMode.OFF
        val longRunnable = Runnable {
            if (!pressed) return@Runnable
            longFired = true; doHapticLong(b)
            before = shiftMode
            setShiftMode(if (shiftMode == ShiftMode.LOCKED) ShiftMode.OFF else ShiftMode.LOCKED)
        }
        b.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { b.isPressed = true; pressed = true; longFired = false; pressedAt = ev.eventTime; handler.postDelayed(longRunnable, longDelay) }
                MotionEvent.ACTION_UP -> {
                    b.isPressed = false
                    handler.removeCallbacks(longRunnable)
                    // A tap whose release came late, the phone being busy, is no hold (#1120).
                    val late = longFired && ev.eventTime - pressedAt < longDelay
                    if (!longFired || late) when (if (late) before else shiftMode) {
                        ShiftMode.OFF -> setShiftMode(ShiftMode.ONE_SHOT)
                        ShiftMode.ONE_SHOT, ShiftMode.LOCKED -> setShiftMode(ShiftMode.OFF)
                    }
                    pressed = false
                }
                MotionEvent.ACTION_CANCEL -> { b.isPressed = false; handler.removeCallbacks(longRunnable); pressed = false }
            }; true
        }
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = halfGap; rightMargin = halfGap }
        row.addView(b, lp); specialIconButtons[SpecialKey.SHIFT] = b
        // Picked with the lens (#401): as a tap.
        lensTargets += LensTarget(b, character = false, label = { context.getString(R.string.key_name_shift) }, nameRes = R.string.key_name_shift) {
            setShiftMode(if (shiftMode == ShiftMode.OFF) ShiftMode.ONE_SHOT else ShiftMode.OFF)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addModeEdgeButton(row: LinearLayout, halfGap: Int, which: SpecialKey, label: String) {
        val b = textFunctionButton(which, label)
        // As narrow as a letter key: its label keeps the height of the "ABC" below it, drawn narrower (#985).
        (b as FittedButton).narrowest = PAGE_LABEL_NARROWEST
        b.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.isPressed = true }
                MotionEvent.ACTION_UP -> { v.isPressed = false; onKey(KeyEvent(special = which)) }
                MotionEvent.ACTION_CANCEL -> v.isPressed = false
            }
            true
        }
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = halfGap; rightMargin = halfGap }
        row.addView(b, lp)
        lensTargets += LensTarget(b, character = false, label = { label }) { onKey(KeyEvent(special = which)) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addDeleteColumn(row: LinearLayout, halfGap: Int) {
        val b = iconButton(SpecialKey.DELETE, editPalette, KeySound.DELETE).apply { setKeyIcon(R.drawable.ic_key_backspace) }
        var isDown = false
        // Slide left on Backspace to delete whole words, up for sentences (#38, #406); see DeleteSlide.
        var slide = DeleteSlide(0f, 0f, 1, 1, 1)
        var picked = DeleteSlide.Pick.NONE
        // Holding without a slide repeats, faster as it goes on (#407); see DeleteHold.
        var hold = DeleteHold(faster = false, downAt = 0L)
        // A tap deletes on release, so a slide that turns into word delete has not removed a letter first.
        var repeated = false
        // Set once the slide reached word delete: coming back below the threshold cancels, it never taps.
        var slid = false
        // Shift + Delete (#38): a Shift the user turned on (not the sentence-start one) makes this press
        // delete forward, every repeat of it too.
        var forward = false
        // One delete of this press, of a letter, a word or a sentence; a forward one uses up a one-shot
        // Shift, as a letter does.
        fun deleteOnce(unit: DeleteUnit = DeleteUnit.LETTER) {
            if (forward) consumeOneShot()
            val key = when (unit) {
                DeleteUnit.LETTER -> if (forward) SpecialKey.DELETE_FORWARD else SpecialKey.DELETE
                DeleteUnit.WORD -> if (forward) SpecialKey.DELETE_WORD_FORWARD else SpecialKey.DELETE_WORD
                DeleteUnit.SENTENCE -> if (forward) SpecialKey.DELETE_SENTENCE_FORWARD else SpecialKey.DELETE_SENTENCE
            }
            onKey(KeyEvent(special = key))
        }
        val repeatRunnable = object : Runnable {
            override fun run() {
                if (!isDown) return
                repeated = true
                val step = hold.next(SystemClock.uptimeMillis())
                sounds.play(KeySound.DELETE, SoundRules.REPEAT_GAIN)
                // A firmer tick where the repeats move on to words, then sentences.
                if (vibrates() && style.deleteTicks) { if (step.newStage) haptics.stageTick() else haptics.tick() }
                deleteOnce(step.unit)
                handler.postDelayed(this, step.delayMs)
            }
        }
        b.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    b.isPressed = true; isDown = true; picked = DeleteSlide.Pick.NONE; repeated = false; slid = false
                    slide = DeleteSlide(ev.rawX, ev.rawY, dp(WORD_START_DP), dp(WORD_STEP_DP), KeyboardSize.keyRowPx(style, density, rowFit))
                    hold = DeleteHold(style.fasterDelete, ev.eventTime)
                    // Only with a Shift on screen: a page without one (Hebrew, digits) never deletes forward
                    // because of a Shift left on from another page.
                    forward = SpecialKey.SHIFT in specialIconButtons && isShiftActive() && !autoShifted
                    handler.postDelayed(repeatRunnable, DeleteHold.INITIAL_DELAY_MS)
                }
                MotionEvent.ACTION_MOVE -> {
                    // Back on Delete, or up off the keys: nothing, so the release deletes nothing.
                    val now = slide.at(ev.rawX, ev.rawY, aboveKeys(ev.rawY))
                    // The slide takes over: the repeats stop.
                    if (now.count > 0) { handler.removeCallbacks(repeatRunnable); isDown = false; slid = true }
                    if (now != picked) {
                        picked = now
                        sounds.play(KeySound.DELETE, SoundRules.REPEAT_GAIN)
                        if (vibrates() && style.deleteTicks) haptics.tick()
                        // The editor shows the words or sentences the release will delete (#38, #406).
                        val select = if (now.unit == DeleteUnit.SENTENCE) SpecialKey.SELECT_SENTENCES else SpecialKey.SELECT_WORDS
                        onKey(KeyEvent(special = select, count = now.count))
                    }
                }
                MotionEvent.ACTION_UP -> {
                    b.isPressed = false; isDown = false; handler.removeCallbacks(repeatRunnable)
                    if (picked.count > 0) {
                        val delete = if (picked.unit == DeleteUnit.SENTENCE) SpecialKey.DELETE_SENTENCE else SpecialKey.DELETE_WORD
                        onKey(KeyEvent(special = delete, count = picked.count))
                    } else if (!repeated && !slid) {
                        deleteOnce()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    b.isPressed = false; isDown = false; handler.removeCallbacks(repeatRunnable)
                    // Nothing is deleted: the cursor goes back where the slide started.
                    if (picked.count > 0) { picked = DeleteSlide.Pick.NONE; onKey(KeyEvent(special = SpecialKey.SELECT_WORDS, count = 0)) }
                }
            }; true
        }
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = halfGap; rightMargin = halfGap }
        row.addView(b, lp); specialIconButtons[SpecialKey.DELETE] = b
        // Picked with the lens (#401): one delete, forward with a Shift the user turned on, as a tap.
        lensTargets += LensTarget(b, character = false, label = { context.getString(R.string.key_name_delete) }, nameRes = R.string.key_name_delete) {
            forward = SpecialKey.SHIFT in specialIconButtons && isShiftActive() && !autoShifted
            deleteOnce()
        }
    }

    /** Whether the screen point at height [rawY] is above the keys (a slide from Delete left them). */
    private fun aboveKeys(rawY: Float): Boolean {
        val keys = root ?: return false
        val at = IntArray(2)
        keys.getLocationOnScreen(at)
        return rawY < at[1]
    }

    /**
     * Кастомный пробел со стрелками «◀ … ▶» и центровым label, который двигается между стрелками.
     */
    private fun addSpaceBar(parent: LinearLayout, weight: Float, leftM: Int, rightM: Int) {
        spaceBar = null
        spaceBar = SpaceBarView(context).also {
            it.setLanguageName(langLabel, langCode)
            // The letter colors, or a skin's own for the space bar (#494).
            val space = style.theme.paletteFor(KeyRole.SPACE, style.theme.letter)
            it.applyKeycap(
                keycap(space, isSpaceBar = true, sound = KeySound.SPACE, seed = SpecialKey.SPACE.wearSeed, role = KeyRole.SPACE, onLegend = it::setLegendColor),
                style.letterLegend(space),
                style.hintLegend(space, style.theme.hintFor(space)),
                legendPx(SPACE_LEGEND_SP),
                hintPx(SPACE_LEGEND_SP * SpaceBarView.ARROW_SCALE),
                normalPx = legendPx(SPACE_LEGEND_SP) * LegendFit.labelFloor(systemFontScale),
            )
            // A skin's own glow or shadow (#478) on the language name too, as on the page keys' labels (#598).
            style.effects.legendGlow?.let { g -> it.setLegendGlow(g.radiusDp * density, g.dyDp * density, g.color) }
        }

        val controller = SpaceSwipeController(
            spaceView = spaceBar as View,
            langBubble = langBubble,
            peekProvider = { langPeekProvider?.invoke() },
            onSwitchLang = { step ->
                when (step) {
                    -1 -> onKey(KeyEvent(special = SpecialKey.LANG_PREV))
                    +1 -> onKey(KeyEvent(special = SpecialKey.LANG_NEXT))
                    else -> Unit
                }
            },
            // A plain tap says where it landed, for the merge of accidental spaces (#304).
            onSendSpace = { touch, holdMs -> onKey(KeyEvent(special = SpecialKey.SPACE, touch = touch, holdMs = holdMs)) },
            letterWidthPx = ::letterCellPx,
            // Space bar gestures follow the space bar's strength; CLOCK_TICK is a cursor step, with its own switch.
            feedback = { view, kind ->
                if (vibrates() && style.spaceGestureVibrates(cursorStep = kind == HapticFeedbackConstants.CLOCK_TICK)) {
                    view.performHapticFeedback(kind)
                }
            },
            onMoveCursor = if (style.spaceCursor) { key -> onKey(KeyEvent(special = key)) } else null,
            // The same long-press time as the letters (#39), read at each press.
            longPressMs = { style.longPressMs.toLong() },
            cursorLinePx = KeyboardSize.keyRowPx(style, density, rowFit),
            cursorLines = { cursorLines },
            onDown = { onKeyDown?.invoke(null) },
            onSpaceLabelOffset = { /* dx -> spaceBar?.offsetLabel(dx) */ },    // <-- float
            onSpaceLabelReset  = { /* spaceBar?.resetOffset() */ }
        )
        controller.attach()

        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
            leftMargin = leftM; rightMargin = rightM
        }
        parent.addView(spaceBar, lp)
        // Picked with the lens (#401): a tap on its middle, so it is never taken for a slip off a letter (#304).
        spaceBar?.let { bar ->
            lensTargets += LensTarget(bar, character = false, label = { context.getString(R.string.key_name_space) }, nameRes = R.string.key_name_space) {
                onKey(KeyEvent(special = SpecialKey.SPACE, touch = lensTouch))
            }
        }
        // на случай старых обращений по карте:
        specialTextButtons[SpecialKey.SPACE] = Button(context).apply { text = langLabel }
    }

    // нижний ряд helpers
    @SuppressLint("ClickableViewAccessibility")
    private fun addSpecialFixedIcon(parent: LinearLayout, which: SpecialKey, resId: Int, fixedDp: Int, leftM: Int, rightM: Int) {
        val enter = which == SpecialKey.ENTER
        val b = iconButton(which, if (enter) style.theme.accent else style.theme.function, if (enter) KeySound.ENTER else KeySound.FUNCTION).apply {
            setKeyIcon(resId)
            setOnClickListener { onKey(KeyEvent(special = which)) }
            if (enter) tellsWordEnd()
        }
        parent.addView(b, fixedLp(fixedDp, leftM, rightM))
        specialIconButtons[which] = b
        // Enter and the emoji key picked with the lens (#401), as a tap: emoji open from the lens too.
        val name = if (enter) R.string.key_name_enter else R.string.key_name_emoji
        lensTargets += LensTarget(b, character = false, label = { context.getString(name) }, nameRes = name) { onKey(KeyEvent(special = which)) }
    }

    /** The half-space beside the space bar (#1291): typed like a letter of the word, so it goes the way of the letters. */
    @SuppressLint("ClickableViewAccessibility")
    private fun addHalfSpace(parent: LinearLayout, halfGap: Int) {
        val type = { onKey(KeyEvent(text = ScriptMarks.HALF_SPACE)) }
        val b = iconButton(SpecialKey.HALF_SPACE, style.theme.letter, KeySound.LETTER).apply {
            setKeyIcon(R.drawable.ic_key_half_space)
            contentDescription = context.getString(R.string.key_name_half_space)
            // TalkBack and Switch Access click; a finger's touches all go to the touch listener below.
            setOnClickListener { type() }
        }
        // Typed on the release itself, wherever the finger is then, as a letter: a click is lost when the finger slides off
        // the key, and comes as a later message, which the next letter may overtake.
        b.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.isPressed = true; onKeyDown?.invoke(ScriptMarks.HALF_SPACE) }
                MotionEvent.ACTION_UP -> { v.isPressed = false; type() }
                MotionEvent.ACTION_CANCEL -> v.isPressed = false
            }
            true
        }
        parent.addView(b, fixedLp(PUNCT_KEY_DP, halfGap, halfGap))
        specialIconButtons[SpecialKey.HALF_SPACE] = b
        lensTargets += LensTarget(
            b, character = false, label = { context.getString(R.string.key_name_half_space) }, nameRes = R.string.key_name_half_space,
        ) { type() }
    }

    /** A tablet's arrow key beside the space bar (#1124): moves the cursor one letter, held on and on. */
    @SuppressLint("ClickableViewAccessibility")
    private fun addArrowKey(parent: LinearLayout, which: SpecialKey, halfGap: Int) {
        val left = which == SpecialKey.CURSOR_LEFT
        val name = if (left) R.string.key_name_cursor_left else R.string.key_name_cursor_right
        val b = iconButton(which).apply {
            setKeyIcon(if (left) R.drawable.ic_key_arrow_left else R.drawable.ic_key_arrow_right)
            // TalkBack and Switch Access click; a finger's touches all go to the touch listener below.
            setOnClickListener { onKey(KeyEvent(special = which)) }
        }
        val repeat = object : Runnable {
            override fun run() {
                if (vibrates() && style.cursorTicks) haptics.tick()
                onKey(KeyEvent(special = which))
                handler.postDelayed(this, ARROW_REPEAT_MS)
            }
        }
        b.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    onKey(KeyEvent(special = which))
                    handler.postDelayed(repeat, DeleteHold.INITIAL_DELAY_MS)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; handler.removeCallbacks(repeat) }
            }
            true
        }
        // The page may be built again under the finger: the repeats end with the key.
        b.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) = handler.removeCallbacks(repeat)
        })
        parent.addView(b, fixedLp(ARROW_KEY_DP, halfGap, halfGap))
        specialIconButtons[which] = b
        lensTargets += LensTarget(b, character = false, label = { context.getString(name) }, nameRes = name) { onKey(KeyEvent(special = which)) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addModeBottomButton(parent: LinearLayout, which: SpecialKey, label: String, fixedDp: Int, leftM: Int, rightM: Int) {
        val b = textFunctionButton(which, label)
        // As narrow as a letter key: its label keeps the height of the "ABC" below it, drawn narrower (#985).
        (b as FittedButton).narrowest = PAGE_LABEL_NARROWEST
        b.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.isPressed = true }
                MotionEvent.ACTION_UP -> { v.isPressed = false; onKey(KeyEvent(special = which)) }
                MotionEvent.ACTION_CANCEL -> v.isPressed = false
            }
            true
        }
        parent.addView(b, fixedLp(fixedDp, leftM, rightM))
        specialTextButtons[which] = b
        lensTargets += LensTarget(b, character = false, label = { label }) { onKey(KeyEvent(special = which)) }
    }

    fun addSpecialDot(
        parent: LinearLayout,
        fixedDp: Int,
        leftM: Int,
        rightM: Int
    ) {
        val key = scriptMarks?.period ?: KeyboardLoader.load(context, R.xml.special_dot).rows.firstOrNull()?.keys?.firstOrNull()
        val cell = key?.let { makeKeyCell(it, defaultSinglePreviewDurationMs, mark = true) }
        parent.addView(cell?.root, fixedLp(fixedDp, leftM, rightM))
    }

    /** The comma, with a microphone in its corner while its long press offers voice typing (#1281). */
    fun addSpecialComa(parent: LinearLayout, fixedDp: Int, leftM: Int, rightM: Int) {
        val key = scriptMarks?.comma ?: KeyboardLoader.load(context, R.xml.special_comma).rows.firstOrNull()?.keys?.firstOrNull() ?: return
        val cell = makeKeyCell(
            key, defaultSinglePreviewDurationMs,
            cornerIcon = R.drawable.ic_mic_24,
            voice = true,
            mark = true,
        )
        parent.addView(cell.root, fixedLp(fixedDp, leftM, rightM))
    }

    /* ---------- Вспомогательные мини-утилиты (локально, без влияния на проект) ---------- */

    /** A bottom-row key [fixedDp] wide, or on a tablet with that key's share of a phone's row (#1124). */
    private fun fixedLp(fixedDp: Int, leftM: Int, rightM: Int): LinearLayout.LayoutParams {
        val lp = if (onTablet) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, phoneShare(fixedDp))
        else LinearLayout.LayoutParams(bottomKeyWidth(fixedDp), ViewGroup.LayoutParams.MATCH_PARENT)
        return lp.apply { leftMargin = leftM; rightMargin = rightM }
    }

    /** Extra space between bottom-row keys taken from each fixed-width key there (#138). */
    private var bottomNarrowPx = 0

    /**
     * A fixed-width bottom-row key, narrowed by [bottomNarrowPx] so its footprint stays [fixedDp] plus the gap,
     * and by [bottomKeyScale] in one-handed mode, so the space bar keeps its share of a narrower row.
     */
    private fun bottomKeyWidth(fixedDp: Int): Int =
        ((dp(context, fixedDp) * bottomKeyScale).roundToInt() - bottomNarrowPx).coerceAtLeast(dp(context, MIN_BOTTOM_KEY_DP))

    private fun dp(context: Context, v: Int): Int =
        (v * context.resources.displayMetrics.density).toInt()

    private val faceRect = android.graphics.RectF()

    /**
     * Puts a hint just inside the top-right of the keycap's face (a key [w] x [h] px), where the corner's
     * curve allows; on fully rounded keys (see [KeyShape.hintOnTop]) at the top, in the middle.
     */
    private fun placeInCorner(view: View, cap: KeycapDrawable, w: Int, h: Int, legend: KeyLegend) {
        val onTop = style.hintOnTop
        measuredAt(cap, w, h) { cap.restingFace(faceRect, keepToCurve = !onTop) }
        val lp = view.layoutParams as FrameLayout.LayoutParams
        lp.topMargin = faceRect.top.toInt() + dp(CORNER_GAP_DP)
        // A full stop's hint on a face of its own outline goes to its top too (#845): in the corner of the box inside a
        // narrow round face, it stood beside the stop on its line.
        val markOnOutline = legend in markLegends && (cap.restingRoundFace(w, h) != null || cap.restingSkinFace(w, h) != null)
        if (markOnOutline && !onTop) marksOnRim += legend else marksOnRim -= legend
        // A large key's hint on a honeycomb's hexagon goes to its top point (#778): in the corner, under the slanted edge,
        // it held the letters under it to a normal key's size. A lone hexagon (HEX_KEY) keeps it in the corner: there
        // the top point only took room from its letters.
        val hexTop = legend.main in largeCaps && style.outline == KeyOutline.HONEYCOMB && !onTop
        if (hexTop) largeHintsOnTop += legend else largeHintsOnTop -= legend
        if ((hintsOnRim || markOnOutline || hexTop) && !onTop) {
            // A page whose letters the corner holds under [NORMAL_LETTER_LEAST] (#853): the hint at the top of the face.
            lp.topMargin = rimTop(view, cap, w, h, legend)
            lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            lp.rightMargin = 0
            // Over the middle of the face, where a honeycomb's stagger (#482) moved it and its letter with it.
            lp.leftMargin = faceAcross(cap, w, h)
        } else if (onTop) {
            lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            lp.rightMargin = 0
            lp.leftMargin = 0
        } else {
            lp.gravity = Gravity.TOP or Gravity.END
            lp.rightMargin = (w - faceRect.right).toInt() + dp(CORNER_GAP_DP + 1)
            lp.leftMargin = 0
        }
        view.layoutParams = lp
    }

    /**
     * How much lower a capital must sit than a small letter so that capitals grow down from where
     * small letters are and keep clear of the corner hint (the label is centred on its line box).
     */
    private fun capitalDrop(paint: Paint): Int = KeyLegend.capitalDrop(paint)

    /**
     * Whether [shown] is a capital drawn lower than its small letter ([capitalDrop]). Not on a page of capitals
     * at rest whose round faces carry no corner hint (a typewriter cap, #522): its letters never change with
     * Shift and have no hint to clear, so they stay in the middle of the face, and a tail (Ц, Щ, Д) keeps off the rim.
     */
    private fun dropsCapital(shown: String): Boolean =
        shown != toLower(shown) && !(style.uppercaseLegends && !style.cornerHints)

    /** Puts a capital on [tv] lower, at its current size; twice the drop: the label is centred, so top padding moves it down by half of it. */
    private fun dropCapital(tv: TextView) {
        val shown = tv.text.toString()
        // A large key's label goes up with the page's (#669), and its capital drops only as far as its tail leaves room.
        val drop = if (tv in largeCaps) largeDrop(tv, shown) else restDrop(tv, shown)
        reportLegendInk(tv, drop)
        // A large key's label (#387) is moved down instead, by the same amount, so its line keeps the key's whole height.
        // A lifted letter (a negative drop) takes bottom padding instead: centred, it moves up by half of it.
        val shift = capitalShift[tv] ?: run { tv.setPadding(0, 2 * maxOf(drop, 0), 0, 2 * maxOf(-drop, 0)); return }
        tv.translationY += drop - shift
        capitalShift[tv] = drop    }

    /**
     * How much lower [shown] sits on [tv]'s key than a small letter, in px, before a large key's lift ([pageLift]): a
     * capital's [capitalDrop], less a tail's [tailLift]; negative when it sits higher. At [paint]'s size: the label's own by default.
     */
    private fun restDrop(tv: TextView, shown: String, paint: Paint = tv.paint): Int {
        // A ring glyph on a round face (#598) is laid out by the face, not on the text's baseline: Shift leaves it where it is.
        val ringOnFace = (tv as? StyledLegendView)?.ringOnFace == true
        return (if (dropsCapital(shown) && !ringOnFace) capitalDrop(paint) else 0) - tailLift(tv, shown, paint)
    }

    /**
     * Moves the corner hints of the large keys layout (#387) up, all by the same amount, until the highest of their
     * letters is [CORNER_GAP_DP] under the face's top edge, where the top of their line was (#669). A hint's line
     * keeps the room over its letters an accent would take, so they sat lower than the face needs, and the letters
     * under them could not go up. Hints on other keys stay where they are. Every form of a hint counts, the one Shift
     * shows too, so the hints stay where they are when Shift comes and goes.
     */
    private fun raiseLargeHints() {
        // A hint at a hexagon's top point (#778) stays where its slanted edges hold it.
        val large = legends.filter { it.main in largeCaps && it !in largeHintsOnTop && (it.corner as? TextView)?.text?.isNotBlank() == true }
        val r = Rect()
        val raise = large.minOfOrNull { legend ->
            val hint = legend.corner as TextView
            legend.hintForms.ifEmpty { listOf(hint.text.toString()) }.minOf { form ->
                hint.paint.getTextBounds(form, 0, form.length, r)
                // From the top of its line to the top of its letters.
                (r.top - hint.paint.fontMetrics.ascent).coerceAtLeast(0f)
            }
        } ?: 0f
        large.forEach { legend ->
            val hint = legend.corner as TextView
            hint.translationY += (hintRaise[hint] ?: 0f) - raise
            hintRaise[hint] = raise
            // Its washes and a gem skin's plate (#611) follow it to where it is drawn now.
            placeHint[hint]?.invoke()
        }
    }

    /**
     * How far up, in px, every label of the large keys layout (#387) goes (#669). They sat below the middle of their
     * faces, under the room kept for a corner hint, and a tail (ק, ן, у, р) ran onto the face's lower edge, whose
     * colour the letters were not made for. The page's letters go up only as far as that takes: until the lowest ink
     * of any letter keeps [largeTailMargin] of its size above the face's lower edge. A page whose
     * letters all keep it stays where it was. All by the same amount, so the baselines stay even across the page.
     * Measured on the labels as shown with Shift off, at the page's size then ([restShare]), and kept while Shift is
     * on: a Shift press (with each sentence, by itself) moves no small letter's place; a capital's tail takes its
     * room from the capitals' drop, all alike ([pageCapitalUp]). Labels where they were laid out only go up, and never
     * closer to a hint than [KeyFit] keeps them at either size ([KeyFit.liftRoom], [shiftShare] with Shift), the hints
     * raised first ([raiseLargeHints]): the letters keep their size. Labels fitted on a skin's face (#768) or a rimmed
     * key's round face (#779) ([KeyLegend.centredOn]) go instead where their size was measured, the page's letters as far over the face's middle
     * as under it, or [KeyLegend.placedDy] lower: up, or down when that place is lower than where they were laid out.
     * Measured once every key is laid out; till then it stays. Only the labels in [only] count, when given: a letter row
     * of its own size (#825) goes up by its own lift, each letter at its own size ([rowShares]).
     */
    private fun pageLift(restShare: Float, shiftShare: Float, only: Set<TextView>? = null): Int {
        if (largeCaps.isEmpty()) return 0
        if (largeCaps.keys.any { unsized(it) }) return largeLift
        val fits = legends.associateBy { it.main }
        val paint = Paint()
        var need = -Float.MAX_VALUE
        var room = Float.MAX_VALUE
        // The least room over and under the letters of the labels fitted on a skin's face (#768), px, as laid out.
        var over = Float.MAX_VALUE
        var under = Float.MAX_VALUE
        // How far below its face's centre a label fitted on a skin's face (#768) was fitted, px; null with none.
        var placedDy: Float? = null
        for (tv in largeCaps.keys) {
            if (only != null && tv !in only) continue
            val rest = rowShares[tv]?.rest ?: restShare
            val shift = rowShares[tv]?.shift ?: shiftShare
            val legend = fits[tv] ?: continue
            val fit = legend.fit ?: continue
            // A ring glyph is laid out by its face, not on the text's line (#483): it stays where it is.
            if ((tv as? StyledLegendView)?.letterStyle == LetterStyle.RINGS) continue
            val on = legend.centredOn
            // The label as shown with Shift off (a skin with capitals at rest shows them), at its size then.
            val form = displayMain(legend.forms.first(), shift = false)
            if (form.isNotBlank()) {
                paint.set(tv.paint)
                paint.textSize = legend.fullPx * rest
                largeInk(tv, legend, form, paint, restDrop(tv, form, paint))?.let { ink ->
                    need = maxOf(need, ink.bottom + largeTailMargin * paint.textSize - faceRect.bottom)
                    // Only the labels fitted on their faces: the bottom row's keys have faces of their own.
                    if (on != null) {
                        over = minOf(over, ink.top - faceRect.top)
                        under = minOf(under, faceRect.bottom - ink.bottom)
                    }
                }
            }
            // The fit measured its room under the hint from where it put the label, so it has as much more from where
            // the label is laid out (less, when it put it lower): the middle of the page's letters, [on] below the
            // label's centre at full size, on the face's centre and [KeyLegend.placedDy] lower.
            fun above(share: Float) = if (on != null) legend.labelDrop - legend.placedDy + on * share else 0f
            if (on != null) placedDy = legend.placedDy
            // The hint went up first, and left the letters that much more room under it.
            val hintRoom = minOf(fit.liftRoom(rest) + above(rest), fit.liftRoom(shift) + above(shift))
            room = minOf(room, hintRoom + (legend.corner?.let { hintRaise[it] } ?: 0f))
        }
        val dy = placedDy
        if (dy == null || over == Float.MAX_VALUE) return minOf(ceil(maxOf(need, 0f)), room).toInt().coerceAtLeast(0)
        // Labels fitted on a skin's face go where they were fitted (#768), down too: their size needs it. Their letters
        // as drawn, a lifted tail too ([tailLift]), as far over the face's middle as under it, [dy] lower. Higher still
        // only if a tail lacks its room there.
        val at = (over - under) / 2f - dy
        return minOf(maxOf(floor(at), ceil(need)), room).toInt()
    }

    /**
     * Where [form] drawn on [tv]'s large key with [paint], [drop] px lower than a small letter at rest, has its ink,
     * in the key's px; [faceRect] is left holding the key's resting face. Null for a key not of the large keys layout.
     */
    private fun largeInk(tv: TextView, legend: KeyLegend, form: String, paint: Paint, drop: Int): RectF? {
        val cap = largeCaps[tv] ?: return null
        val w = tv.width
        val h = tv.height
        val faceDy = measuredAt(cap, w, h) { cap.restingFace(faceRect, keepToCurve = false); cap.restingFaceOffset() }
        val m = paint.fontMetrics
        // Gravity CENTER, no font padding: the line (ascent to descent) is centred, so its baseline is here.
        val baseline = h / 2f + faceDy + legend.labelDrop + drop - (m.descent - m.ascent) / 2f - m.ascent
        // A skin's own letters (#483) are paths centred on the key; text starts half its width left of the middle.
        val paths = (tv as? StyledLegendView)?.pathsAt(form, paint.textSize, paint.textScaleX)?.bounds
        val ink = paths?.let { RectF(it) }
            ?: RectF().also { val r = Rect(); paint.getTextBounds(form, 0, form.length, r); it.set(r); it.offset(-paint.measureText(form) / 2f, 0f) }
        ink.offset(w / 2f, baseline)
        return ink
    }

    /**
     * Where the letters of [legend]'s corner hint are drawn, in its key's px, at their size now; null with none. Taken
     * from where [placeInCorner] puts it, not from its last layout: the hint is laid out there only after the letters fit.
     */
    private fun hintInk(legend: KeyLegend): RectF? {
        val hint = legend.corner as? TextView ?: return null
        val cell = hint.parent as? View ?: return null
        val lp = hint.layoutParams as? FrameLayout.LayoutParams ?: return null
        val text = hint.text.toString()
        if (text.isBlank() || cell.width <= 0) return null
        val p = hint.paint
        val r = Rect().also { p.getTextBounds(text, 0, text.length, it) }
        // As wide as its text (wrapped), at the top right, or at the top in the middle on round keys.
        val width = ceil(p.measureText(text)) + hint.paddingLeft + hint.paddingRight
        val left = when (Gravity.getAbsoluteGravity(lp.gravity, cell.layoutDirection) and Gravity.HORIZONTAL_GRAVITY_MASK) {
            // Over the middle of the face: a honeycomb's stagger moves it and the letter alike ([faceAcross]), and [largeInk]
            // takes the letter in the middle of the cell.
            Gravity.CENTER_HORIZONTAL -> (cell.width - width) / 2f
            Gravity.LEFT -> lp.leftMargin.toFloat()
            else -> cell.width - lp.rightMargin - width
        }
        // Its line from its top, no font padding, raised as [raiseLargeHints] put it: where it rests. Not its
        // translation now, which follows the face while it moves (onFaceMoved) and may not have reached it yet.
        val baseline = lp.topMargin - (hintRaise[hint] ?: 0f) + hint.paddingTop - p.fontMetrics.ascent
        val x = left + hint.translationX + hint.paddingLeft
        return RectF(x + r.left, baseline + r.top, x + r.right, baseline + r.bottom)
    }

    /**
     * How much lower [shown] sits on [tv]'s large key than a small letter at rest, in px, the page's lift
     * ([largeLift]) taken off (#669). A capital drops as on other keys ([restDrop]), less the page's [capitalUp]:
     * the same for every capital, so a row of them keeps one baseline. A letter row of its own size (#825) takes its
     * own lift and rise ([rowLift], [rowCapitalUp]). At [paint]'s size: the label's own by default.
     */
    private fun largeDrop(tv: TextView, shown: String, paint: Paint = tv.paint): Int {
        val drop = restDrop(tv, shown, paint) - liftOf(tv)
        val capital = if (capitalDrops(tv, shown)) capitalDrop(paint) else 0
        return drop - minOf(rowCapitalUp[tv] ?: capitalUp, capital)
    }

    /** How far up [tv]'s label goes, px: its row's own lift (#825), or the page's. */
    private fun liftOf(tv: TextView): Int = rowLift[tv] ?: largeLift

    /** Whether [shown] on [tv] drops as a capital: not a ring glyph, laid out by its face (#483, #598). */
    private fun capitalDrops(tv: TextView, shown: String): Boolean {
        val styled = tv as? StyledLegendView
        val ring = styled?.ringOnFace == true || styled?.letterStyle == LetterStyle.RINGS
        return dropsCapital(shown) && !ring
    }

    /**
     * How much less, in px, every capital of the large keys layout drops than on other keys (#669): the least that
     * lets the tail of every capital (Щ, Q) keep [largeTailMargin] of its size above its face's lower edge, at
     * the page's size with Shift ([shiftShare]). One amount for the page, so its capitals keep one baseline; never
     * more than a capital's drop, so a Shift press moves a letter between none and its capital's drop, all alike;
     * and never so much that a capital under its corner hint comes closer to it than [hintGapDp], as a small
     * letter keeps ([KeyFit.roomUnderHint]: one beside its hint does not stop them). Measured once every key is laid out.
     * Only the labels in [only] count, when given: a letter row of its own size (#825) takes its own, each letter at its
     * own size ([rowShares]).
     */
    private fun pageCapitalUp(shiftShare: Float, only: Set<TextView>? = null): Int {
        if (largeCaps.isEmpty()) return 0
        if (largeCaps.keys.any { unsized(it) }) return capitalUp
        val paint = Paint()
        var need = 0
        var room = Int.MAX_VALUE
        for (tv in largeCaps.keys) {
            if (only != null && tv !in only) continue
            if (tv.width <= 0 || tv.height <= 0) continue
            val legend = legends.firstOrNull { it.main === tv } ?: continue
            val form = displayMain(legend.forms.first(), shift = true)
            if (form.isBlank() || !capitalDrops(tv, form)) continue
            paint.set(tv.paint)
            paint.textSize = legend.fullPx * (rowShares[tv]?.shift ?: shiftShare)
            room = minOf(room, capitalDrop(paint))
            val ink = largeInk(tv, legend, form, paint, restDrop(tv, form, paint) - liftOf(tv)) ?: continue
            val short = ink.bottom + largeTailMargin * paint.textSize - faceRect.bottom
            if (short > 0f) need = maxOf(need, ceil(short).toInt())
            // Up no further than leaves this capital, when under its hint, as clear of it as a small letter is
            // ([hintGapDp], [KeyFit]). One beside its hint does not stop the page, however near: going up does
            // not bring it nearer.
            val hint = hintInk(legend) ?: continue
            val gap = density * hintGapDp(legend)
            KeyFit.roomUnderHint(KeyFit.Ink(ink.left, ink.top, ink.right, ink.bottom), KeyFit.Ink(hint.left, hint.top, hint.right, hint.bottom), gap)
                ?.let { room = minOf(room, floor(it).toInt()) }
        }
        return minOf(need, room).coerceAtLeast(0)
    }

    /**
     * With no skin and hints on, capitals lifted as far as their hints let them ([pageCapitalUp]) still stood on the
     * lower edge of their faces, Q's tail past it (#729): the size with Shift goes down a little, no lower than
     * [CAPITALS_LEAST] of it, until every capital keeps [LARGE_TAIL_MARGIN_MECHANICAL] of its size under it: the page's
     * one size over its [others] rows, each row of its own size on its own. Small letters and hints stay as they are,
     * and a skin's page is left alone. True when a size changed.
     */
    private fun shrinkLowCapitals(others: Set<TextView>?): Boolean {
        if (style.skin.isNotEmpty()) return false
        var changed = false
        val page = smallerCapitals(largeShiftShare, others) { capitalUp = it }
        for (row in rowShares.keys.groupBy { keyRow[it] }.values) {
            val from = rowShares.getValue(row.first()).shift
            val to = smallerCapitals(from, row.toSet()) { up -> row.forEach { rowCapitalUp[it] = up } }
            if (to == from) continue
            row.forEach { rowShares[it] = LargeRows.Share(rowShares.getValue(it).rest, to) }
            changed = true
        }
        if (page != largeShiftShare) {
            largeShiftShare = page
            changed = true
        }
        return changed
    }

    /** [from], or the share below it at which the capitals of [only] keep off their faces' edge; [rise] takes their rise then. */
    private fun smallerCapitals(from: Float, only: Set<TextView>?, rise: (Int) -> Unit): Float {
        var share = from
        if (!capitalsReach(share, only)) return share
        while (share > from * CAPITALS_LEAST) {
            share -= from * CAPITALS_STEP
            rise(pageCapitalUp(share, only))
            if (!capitalsReach(share, only)) break
        }
        return share
    }

    /**
     * Whether a capital of [only] under a corner hint, at [share] and where Shift shows it, comes within
     * [LARGE_TAIL_MARGIN_MECHANICAL] of its size of its face's lower edge.
     */
    private fun capitalsReach(share: Float, only: Set<TextView>?): Boolean {
        val paint = Paint()
        return largeCaps.keys.any { tv ->
            if (only != null && tv !in only) return@any false
            if (tv.width <= 0 || tv.height <= 0) return@any false
            val legend = legends.firstOrNull { it.main === tv } ?: return@any false
            // Without hints the lift alone keeps the letters on their faces (#669).
            if ((legend.corner as? TextView)?.text.isNullOrBlank()) return@any false
            val form = displayMain(legend.forms.first(), shift = true)
            if (form.isBlank() || !capitalDrops(tv, form)) return@any false
            paint.set(tv.paint)
            paint.textSize = legend.fullPx * share
            val ink = largeInk(tv, legend, form, paint, largeDrop(tv, form, paint)) ?: return@any false
            ink.bottom + LARGE_TAIL_MARGIN_MECHANICAL * paint.textSize > faceRect.bottom
        }
    }

    /**
     * How much higher [shown] sits on [tv]'s key, in px: [TAIL_LIFT_DP] when it has a tail below its baseline (Ц, Щ, Д)
     * and the face keeps clear under tails ([KeycapDrawable.liftsTails], #598), so the tail stays off the face's edge.
     */
    private fun tailLift(tv: TextView, shown: String, paint: Paint = tv.paint): Int {
        if (shown.isEmpty() || legendShades[tv]?.first?.liftsTails != true) return 0
        val r = Rect().also { paint.getTextBounds(shown, 0, shown.length, it) }
        return if (r.bottom >= density * TAIL_BELOW_DP) (density * TAIL_LIFT_DP).roundToInt() else 0
    }

    /**
     * Tells [tv]'s keycap where its label is drawn, at its size now, a capital [drop] px lower (#598): a skin's
     * shade under the legend ([KeycapDrawable.followsLegend]) reaches a large key's larger, lower letters too.
     * The letters' box, from the resting face's middle: the label is centred on it, a large key's lower.
     */
    private fun reportLegendInk(tv: TextView, drop: Int, pictured: Boolean = false) {
        val (cap, labelDrop) = legendShades[tv] ?: return
        // A blank key's face has no letter to make way for, but in the lens's picture ([pictured]).
        val blank = tv in blankLabels
        if (blank) blankDrops[tv] = drop
        val shown = if (pictured || !blank) tv.text.toString() else ""
        val styled = tv as? StyledLegendView
        // A ring glyph is laid out by the key, not on the text's line: the shade keeps its own size.
        if (shown.isEmpty() || styled?.letterStyle == LetterStyle.RINGS) { cap.setLegendInk(0f, 0f, 0f, 0f); return }
        // A label lowered under its hint on the rim (#853) is told where it is drawn: the dial's 6 o'clock mark gives way to it.
        val box = legendBox(tv, shown, tv.paint, drop + labelDrop + (rimShift[tv] ?: 0f), styled?.shownPaths()?.bounds, lookUp = false)
        cap.setLegendInk(box.left, box.top, box.right, box.bottom)
    }

    /**
     * The box of [form]'s letters drawn on [tv] with [paint], [down] px below the middle of its line, from the
     * middle of the key (#598): a skin's own letters ([paths], or with [lookUp] as [tv] would draw [form]) or the text's.
     */
    private fun legendBox(tv: TextView, form: String, paint: Paint, down: Float, paths: RectF? = null, lookUp: Boolean = true): RectF {
        val m = paint.fontMetrics
        // Gravity CENTER, no font padding: the line (ascent to descent) is centred, so its baseline is here.
        val baseline = -(m.descent - m.ascent) / 2f - m.ascent + down
        val b = paths ?: (tv as? StyledLegendView)?.takeIf { lookUp }?.pathsAt(form, paint.textSize, paint.textScaleX)?.bounds?.let { RectF(it) }
        if (b != null) return RectF(b.left, baseline + b.top, b.right, baseline + b.bottom)
        val r = Rect().also { paint.getTextBounds(form, 0, form.length, it) }
        val half = paint.measureText(form) / 2f
        return RectF(r.left - half, baseline + r.top, r.right - half, baseline + r.bottom)
    }

    /** [block] run on [cap] as if drawn [w] x [h] px: a drawable gets its bounds only when drawn. */
    private inline fun <T> measuredAt(cap: KeycapDrawable, w: Int, h: Int, block: () -> T): T {
        val b = cap.bounds
        val saved = android.graphics.Rect(b)
        b.set(0, 0, w, h)
        try {
            return block()
        } finally {
            b.set(saved)
        }
    }

    /** The forms a key's label may be shown in: as written (pages without case), small and capital. */
    private fun labelForms(label: String): List<String> = listOf(label, toLower(label), toUpper(label)).distinct()

    /** Measures where the legends of [fit] are on a key [w] x [h] px, the label on the keycap's face (#266). */
    private fun measureLegends(fit: KeyLegend, cap: KeycapDrawable, w: Int, h: Int) {
        // A key measured anew fits its page anew (#768).
        largeFitted = false
        val faceDy = measuredAt(cap, w, h) { cap.restingFaceOffset() }
        // A typewriter key's label keeps inside the round face, off the metal rim (#598): at rest and with Shift.
        // A label outlined for the rim is larger: its edges reach the rim's inner edge.
        val face = cap.restingRoundFace(w, h)
        val label = fit.forms.first()
        val faceGap = if ((fit.main as? OutlinedLegendView)?.outlined == true) -RoundFace.RIM_REACH_DP else RoundFace.GAP_DP
        // A ring glyph and its letter are laid out on that face; the label's view is moved onto it, a large key's lower.
        // A key too small for both (a narrow one-handed row) shows the plain letter: it never takes the page's labels down to nothing.
        (fit.main as? StyledLegendView)?.let { styled ->
            val ringFace = face?.copy(centerDy = -fit.labelDrop)
            styled.plainText = ringFace != null && !styled.ringFits(ringFace, fit.forms, fit.fullPx, density * faceGap)
            styled.roundFace = ringFace.takeUnless { styled.plainText }
        }
        // A large key's label (#387) on a face a skin draws in its own outline keeps on it too: its larger, lower
        // letters reached past a circle's or a blob's edge onto the plate (#598).
        // Its glow keeps mostly to the face too (#768): only a part of it counts, as a halo may run a little over the edge.
        // It is fitted with the page's letters centred on the face, and lifted there ([pageLift]). A light legend keeps
        // off the top of a gloss and off a glint (#768): there it would read under 4.5:1, so it goes lower first.
        // A rimmed key's round face takes a large key's label as a skin's face does (#779): the page's letters centred
        // on it, with room under their tails. Fitted where it was laid out, low under the room kept for a hint these keys
        // do not have, the face's narrowing foot held a Russian page's letters hardly larger than a normal key's. The rim
        // gap stays as it is, a label outlined for the rim reaching its inner edge. A ring glyph is laid out by the face.
        val ring = (fit.main as? StyledLegendView)?.let { it.letterStyle == LetterStyle.RINGS && !it.plainText } == true
        val centredRound = face != null && fit.labelDrop > 0f && !ring
        // A normal key's letter under a hint on its face's rim (#853) keeps on a skin's face too, lowered with its page's.
        val rim = onRim(fit)
        val rimFace = if (rim && face == null) cap.restingSkinFace(w, h) else null
        val skinFace = when {
            centredRound -> face
            face == null && fit.labelDrop > 0f -> cap.restingSkinFace(w, h, offLights = true)
            else -> rimFace
        }
        val largeOnFace = skinFace != null && !centredRound && rimFace == null
        if (largeOnFace) onSkinFace += fit.main else onSkinFace -= fit.main
        val gapPx = density * faceGap + if (largeOnFace) LARGE_GLOW_ON_FACE * fit.main.shadowRadius else 0f
        val letters = if (largeOnFace || centredRound) largeLetters() else null
        // A large key's hint stays well under its letter (#768): it gives way first. A large letter may stand beside its
        // hint, both measured at full size and drawn far smaller, so a pixel more keeps their rounding off the gap.
        val large = fit.main in largeCaps
        if (large) largeInk()?.let { ink ->
            // ... but stays readable (#768): at least [LARGE_HINT_LEAST_PER_LABEL] of its letter and [LARGE_HINT_LEAST_DP]
            // tall, the letter giving way for it down to a normal key's size.
            val perLabel = ink.letter / ink.hint
            fit.maxHintPerLabelPx = LARGE_HINT_PER_LABEL * perLabel
            fit.minHintPerLabelPx = LARGE_HINT_LEAST_PER_LABEL * perLabel
            fit.minHintPx = LARGE_HINT_LEAST_DP * density / ink.hint
            fit.letterFloorPx = normalLetterPx()
        }
        // An icon in the corner (the microphone over the comma) keeps clear of the label's glow as well.
        val iconGap = if (fit.corner is ImageView) fit.main.shadowRadius else 0f
        // A hint over its letter on the rim (#853) keeps further off it: nearer, it read as the letter's accent (Ц with ^).
        val legendGap = density * (if (rim) RIM_GAP_DP else hintGapDp(fit)) + iconGap + if (large) LARGE_ROUNDING_PX else 0f
        val lowered = if (rim) rimDropOf(fit) * h else 0f
        fit.measure(
            w, h, faceDy, gap = legendGap, face = face.takeUnless { centredRound }, faceGap = gapPx, skinFace = skinFace,
            restForm = displayMain(label, shift = false), shiftForm = displayMain(label, shift = true),
            pageMiddle = letters?.centerY(), footRoom = largeTailMargin * fit.fullPx,
            // A large letter keeps clear of a gem's plate under its hint too (#768), not only of the hint.
            hintPlate = if (large) cap.hintPlatePad else 0f,
            // A large letter keeps its glow off its hint too (#768): its halo lit the hint beside it or over it.
            glowGap = if (large && fit.corner is TextView) fit.main.shadowRadius else 0f,
            lowered = lowered,
        ) { dropsCapital(it) }
        // A letter lowered under a hint on the rim (#853) whose middle leaves its face is fitted on it no more: that drop
        // holds the page's letters to nothing, and the page takes another.
        val area = face ?: rimFace
        if (lowered > 0f && area != null) {
            measuredAt(cap, w, h) { cap.restingFace(faceRect, keepToCurve = false) }
            val onFace = area.holds(w / 2f - faceRect.centerX(), h / 2f + faceDy + lowered - faceRect.centerY(), gapPx)
            if (!onFace) fit.fit = fit.fit?.copy(boxShare = 0f, shiftedBoxShare = 0f)
        }
    }

    /** The room a large key's lowest letter keeps above its face's lower edge, as a share of its size (#669, #768). */
    private val largeTailMargin: Float
        get() = if (style.mechanical) LARGE_TAIL_MARGIN_MECHANICAL else LARGE_TAIL_MARGIN

    /**
     * How tall a large page's middle letter and middle corner hint are, per px of their size (#768): its hints are held
     * between [LARGE_HINT_LEAST_PER_LABEL] and [LARGE_HINT_PER_LABEL] of its letters by these, whatever the font and the
     * letter style. Null without letters or hints. Measured once a page, as its first key is laid out.
     */
    private fun largeInk(): LargeInk? {
        largeInkAt?.let { return it }
        val letters = mutableListOf<Float>()
        val hints = mutableListOf<Float>()
        val paint = Paint()
        val r = Rect()
        for (legend in legends) {
            val tv = legend.main
            if (tv !in largeCaps || legend.fullPx <= 0f) continue
            val form = displayMain(legend.forms.first(), shift = false)
            if (form.isNotBlank()) {
                paint.set(tv.paint)
                paint.textSize = legend.fullPx
                letters += legendBox(tv, form, paint, 0f).height() / legend.fullPx
            }
            val hint = legend.corner as? TextView ?: continue
            val text = hint.text.toString()
            if (text.isBlank() || legend.hintFullPx <= 0f) continue
            paint.set(hint.paint)
            paint.textSize = legend.hintFullPx
            paint.getTextBounds(text, 0, text.length, r)
            if (r.height() > 0) hints += r.height() / legend.hintFullPx
        }
        if (letters.isEmpty() || hints.isEmpty()) return null
        return LargeInk(letters.sorted()[letters.size / 2], hints.sorted()[hints.size / 2]).also { largeInkAt = it }
    }

    /**
     * Where the large keys' letters reach at rest (#768), px from a label's centre at full size, y down: from the top of
     * the highest to the foot of the lowest, as the page shows them with Shift off. Their labels are fitted to a skin's
     * face with its middle on the face's centre or a little lower ([KeyLegend.places]), so a page's tails and its tall
     * letters get alike room. Measured once a page, as its first key is laid out: every label is built by then.
     */
    private fun largeLetters(): RectF? {
        largeLettersAt?.let { return it }
        var top = Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        val paint = Paint()
        for (legend in legends) {
            val tv = legend.main
            if (tv !in largeCaps || (tv as? StyledLegendView)?.letterStyle == LetterStyle.RINGS) continue
            val form = displayMain(legend.forms.first(), shift = false)
            if (form.isBlank()) continue
            paint.set(tv.paint)
            paint.textSize = legend.fullPx
            val box = legendBox(tv, form, paint, if (dropsCapital(form)) capitalDrop(paint).toFloat() else 0f)
            top = minOf(top, box.top)
            bottom = maxOf(bottom, box.bottom)
        }
        if (top > bottom) return null
        return RectF(0f, top, 0f, bottom).also { largeLettersAt = it }
    }

    /**
     * Puts the large keys' labels fitted on a skin's face (#768) in the place of their [KeyLegend.places] their page's
     * letters are largest at with Shift off; of two alike, the higher, nearer the face's middle. All in one place, so the
     * baselines stay even across the page. Each large key's letter is put there as narrow as it may be drawn (#768): the
     * page's size is set by the letters' height and the ordinary letters' width, and [squeezeLarge] then widens each.
     */
    private fun chooseLargePlace() {
        val count = legends.maxOfOrNull { it.squeezed.size } ?: 0
        val floor = LegendFit.labelFloor(systemFontScale)
        var best = 0
        var bestShare = -1f
        // The key that held the last place smallest is asked first: it most likely holds the next one under the best too.
        var tight: KeyLegend? = null
        if (count > 1) for (i in 0 until count) {
            var share = 1f
            var least: KeyLegend? = null
            fun take(legend: KeyLegend) {
                val fit = (legend.squeezed.getOrNull(i) ?: legend.squeezed.lastOrNull())?.fit ?: legend.fit ?: return
                val at = LegendFit.keyShare(fit, floor)
                if (at < share) { share = at; least = legend }
            }
            tight?.let { take(it) }
            for (legend in legends) {
                // A place already held under the best one found is not taken: its other keys need not be measured there
                // (#768), as each place's fit is measured only when asked for.
                if (share <= bestShare * (1f + PLACE_SLACK)) break
                if (legend !== tight) take(legend)
            }
            if (least != null) tight = least
            if (share > bestShare * (1f + PLACE_SLACK)) {
                best = i
                bestShare = share
            }
        }
        legends.forEach { it.choose(best, narrowest = true) }
        largePlace = best
    }

    /**
     * Draws each large key's letter as wide as the page's size allows (#768), with Shift off and on: a letter that fits
     * its key at that size keeps its width, a wider one (Щ, Ж, Ю, M) is drawn narrower, down to [LARGE_MIN_SCALE_X], as
     * tall as the others. The page's size is the one [chooseLargePlace] or [keepLargeFloor] found with them all that
     * narrow.
     */
    private fun squeezeLarge() {
        val rest = labelShare(shifted = false)
        val shift = if (cased) labelShare(shifted = true) else rest
        val floor = LegendFit.labelFloor(systemFontScale)
        // The page's size is the least its keys allow, the others' as they are: only the widened key's own counts.
        for (legend in legends) if (legend.scaleX < 1f) legend.squeeze {
            val fit = legend.fit ?: return@squeeze true
            LegendFit.keyShare(fit, floor) >= rest - SQUEEZE_SLACK &&
                (!cased || LegendFit.keyShare(fit, floor, shifted = true) >= shift - SQUEEZE_SLACK)
        }
    }

    /**
     * Sizes each letter row of the large keys page on its own (#825) where the page needs it ([LargeRows]): its letters
     * are fitted on a skin's own face, and its one size, the less of Shift off and on, stays under
     * [LargeRows.NEEDED_BELOW] of a normal key's letter ([normalLetterPx]). Decided once for both, so a Shift press never
     * changes how the page is laid out. A page that reaches about a normal key's letter keeps one size in all rows, as
     * does a rimmed key's round face (#779). Each row is put in its own place, and each letter drawn as wide as its
     * size there allows ([squeezeLarge]).
     */
    private fun fitLargeRows() {
        rowShares.clear()
        rowLift.clear()
        rowCapitalUp.clear()
        largeSizeOfNormal = 0f
        if (!ownRowSizes) return
        val letters = letterViews.mapTo(HashSet()) { it.mainLabel }
        val labels = legends.filter { it.main in largeCaps && it.main in letters }
        val rows = labels.groupBy { keyRow[it.main] }.values
        if (rows.size < 2 || labels.any { it.main !in onSkinFace }) return
        largeSizeOfNormal = minOf(largeRestShare, largeShiftShare) * labels.maxOf { it.fullPx } / normalLetterPx()
        // Written so that a size not known (no normal letter to weigh it by) keeps one size too.
        if (!(largeSizeOfNormal < LargeRows.NEEDED_BELOW)) return
        val floor = LegendFit.labelFloor(systemFontScale)
        val hints = floorHints
        val shares = LargeRows(
            cased = cased,
            own = { legend, shifted -> legend.fit?.let { LegendFit.keyShare(it, floor, shifted) } ?: 1f },
            put = { row, i ->
                row.forEach { if (hints != null) it.chooseAtFloor(i, hints.first, hints.second) else it.choose(i, narrowest = true) }
            },
            places = legends.maxOf { it.squeezed.size },
            pagePlace = largePlace,
            pageShare = LargeRows.Share(largeRestShare, largeShiftShare),
            floorShare = largeFloorShare,
            floorLeast = largeFloorShare?.let { it * LARGE_FLOOR_LEAST },
        ).fit(rows)
        for ((legend, share) in shares) {
            if (legend.scaleX < 1f) legend.squeeze {
                val fit = legend.fit ?: return@squeeze true
                LegendFit.keyShare(fit, floor) >= share.rest - SQUEEZE_SLACK &&
                    (!cased || LegendFit.keyShare(fit, floor, shifted = true) >= share.shift - SQUEEZE_SLACK)
            }
            rowShares[legend.main] = share
        }
    }

    /** Each letter row of its own size (#825): its own lift, then its capitals' own rise, at its letters' sizes. */
    private fun liftLargeRows() {
        for (row in rowShares.keys.groupBy { keyRow[it] }.values) {
            val only = row.toSet()
            val lift = pageLift(largeRestShare, largeShiftShare, only)
            row.forEach { rowLift[it] = lift }
            val up = pageCapitalUp(largeShiftShare, only)
            row.forEach { rowCapitalUp[it] = up }
        }
    }

    /** Whether a large keys page's letter rows may take sizes of their own (#825); tests turn it off to compare. */
    internal var ownRowSizes = true

    /**
     * The large keys page's one size, the less of Shift off and on, as a share of a normal key's letter, which
     * [fitLargeRows] decides by (#825); 0 for a page it does not weigh. For tests.
     */
    internal var largeSizeOfNormal = 0f
        private set

    /** Whether the large keys page shown sizes its letter rows on their own ([fitLargeRows], #825), for tests. */
    internal val rowsOfOwnSize: Boolean
        get() = rowShares.isNotEmpty()

    /**
     * The share of their size the page's labels are drawn at, Shift [shifted] or not: as large as every key allows
     * ([LegendFit.pageShare]); with the large keys' letters held to a normal key's size ([keepLargeFloor]), never larger
     * than a normal key's letters.
     */
    private fun labelShare(shifted: Boolean): Float {
        val floor = LegendFit.labelFloor(systemFontScale)
        var share = 1f
        // The comma and the full stop take their own size ([markShare], #845): they do not hold the page.
        for (legend in legends) if (legend !in markLegends) legend.fit?.let { share = minOf(share, LegendFit.keyShare(it, floor, shifted)) }
        return largeFloorShare?.takeIf { largeCaps.isNotEmpty() }?.let { minOf(share, it) } ?: share
    }

    /**
     * The share of a large key's letter's size at which it is as large as a normal key's (#768) while the page's
     * letters are held to that size ([keepLargeFloor]); null while they are larger.
     */
    private var largeFloorShare: Float? = null

    /**
     * Keeps the large keys' letters (#387) as large as a normal key's (#768) where their faces, under hints as readable
     * as on a page above that size, hold them smaller, with Shift off or on. Then each hint is no larger than a normal
     * key's ([normalHintPx]) and gives way first, down to [LARGE_FLOOR_HINT_LEAST] of it and no further; then the
     * letters. They stay on their faces, with the room under their tails, in the highest of their places where they
     * reach a normal key's size ([normalLetterPx]) (the face's middle first). Where none does, in the one they are
     * largest at, a lower one only for letters clearly larger ([PLACE_SLACK]) or reaching [LARGE_FLOOR_LEAST] of that
     * size where the higher one did not: a letter a little smaller that sits on its face beats one of a normal key's
     * size on its rim. Where
     * that leaves the letters under [LARGE_FLOOR_SMALLEST] of a normal key's size, as small as the Large keys showed them
     * before (#768), or where most hints keep it anyway while a few give way for larger letters, the hints give way
     * further, down to half a normal key's ([LegendFit.MIN_HINT_SHARE]). A wide letter
     * is drawn narrower first, as on any large page ([squeezeLarge]).
     */
    private fun keepLargeFloor() {
        largeFloorShare = null
        floorHints = null
        val large = legends.filter { it.main in largeCaps }
        val full = large.maxOfOrNull { it.fullPx } ?: return
        val floor = (normalLetterPx() / full).coerceAtMost(1f)
        fun share() = minOf(labelShare(shifted = false), if (cased) labelShare(shifted = true) else 1f)
        if (share() >= floor) return
        largeFloorShare = floor
        val hint = large.firstOrNull { it.hintFullPx > 0f }?.let { normalHintPx() / it.hintFullPx } ?: 1f
        val least = LARGE_FLOOR_LEAST * floor
        val count = large.maxOf { it.squeezed.size }
        // The place the letters take with their hints down to [hintLeast] of a normal key's, and their share there.
        fun place(hintLeast: Float): Pair<Int, Float> {
            var best = 0
            var bestShare = -1f
            for (i in 0 until count) {
                large.forEach { it.chooseAtFloor(i, hint, hintLeast) }
                val share = share()
                if (share >= floor - SQUEEZE_SLACK) return i to share
                // Lower only for letters clearly larger ([PLACE_SLACK]), and always for letters that reach [least] where
                // the higher place left them under it.
                if (share > bestShare * (1f + PLACE_SLACK) || (bestShare < least - SQUEEZE_SLACK && share >= least - SQUEEZE_SLACK)) {
                    best = i
                    bestShare = share
                }
            }
            return best to bestShare
        }
        val (held, heldShare) = place(LARGE_FLOOR_HINT_LEAST)
        // The hints let down to half: taken where the letters come out larger and the page's hints still keep
        // [LARGE_FLOOR_HINT_LEAST] of a normal key's (the middle one: a few keys' hints may give way for their own letters,
        // which honey_light's Russian page needs to keep its letters as large as before), and where the letters would
        // otherwise be as small as before.
        val (freed, freedShare) = place(LegendFit.MIN_HINT_SHARE)
        large.forEach { it.chooseAtFloor(freed, hint, LegendFit.MIN_HINT_SHARE) }
        val rest = labelShare(shifted = false)
        val hints = large.filter { it.hintFullPx > 0f }.mapNotNull { legend -> legend.fit?.hintShare(rest) }.sorted()
        val hintsKept = hints.isEmpty() || hints[hints.size / 2] >= hint * LARGE_FLOOR_HINT_LEAST - SQUEEZE_SLACK
        val free = (freedShare > heldShare + SQUEEZE_SLACK && hintsKept) || heldShare < LARGE_FLOOR_SMALLEST * floor - SQUEEZE_SLACK
        if (!free) large.forEach { it.chooseAtFloor(held, hint, LARGE_FLOOR_HINT_LEAST) }
        largePlace = if (free) freed else held
        floorHints = hint to if (free) LegendFit.MIN_HINT_SHARE else LARGE_FLOOR_HINT_LEAST
    }

    /**
     * The size of a normal key's letters, px, with the size settings Large keys keep aside ([KeyboardStyle.withoutLargeKeys]):
     * the Large keys layout sets its own key height and letter size, so the page's own [legendPx] is larger.
     */
    private fun normalLetterPx(): Float = normalLegendPx(LETTER_LEGEND_SP) * LegendFit.fontScale(systemFontScale)

    /** The size of a normal key's corner hint, px, as [normalLetterPx] measures a normal key's letters. */
    private fun normalHintPx(): Float = normalLegendPx(HINT_LEGEND_SP) * LegendFit.hintScale(systemFontScale)

    /** A normal key's legend of [sp], px, before the font size: the Letter size and the keys' height Large keys keep aside. */
    private fun normalLegendPx(sp: Float): Float {
        val normal = style.withoutLargeKeys()
        return sp * normal.legendPct / 100f * KeyboardSize.legendScale(normal) * density
    }

    /**
     * Draws every label of the page at one size, as large as its keys allow up to the font size, and
     * each hint as large as its label leaves room for (#266); capitals drop by their new height. With
     * Shift on, a typewriter key's round face may leave its capital less room (#598).
     */
    private fun fitLegends() {
        // Each key's layout runs this, and each Shift press. A large keys page (#387) is fitted once, as the last of
        // its keys gets its size (#768): its places, its size and its lift, with Shift off and on alike. Till then
        // nothing of it is drawn; a Shift press then only shows the result for its letters.
        val large = largeCaps.isNotEmpty()
        // Every key of the page counts, the bottom row's comma and full stop as well: they are laid out after the
        // letters, and each would fit the page once more. A key laid out with no room is never measured: it does not hold
        // the page back.
        if (large && (largeCaps.keys.any { unsized(it) } || legends.any { it.fit == null && !laidOutEmpty(it.main) })) return
        val fitNow = large && !largeFitted
        if (fitNow) {
            largeFits++
            chooseLargePlace()
            keepLargeFloor()
            // The wide letters are drawn as wide as they may be once every large key is laid out, as its places are.
            squeezeLarge()
        }
        if (fitNow) {
            largeRestShare = labelShare(shifted = false)
            largeShiftShare = if (cased) labelShare(shifted = true) else largeRestShare
            fitLargeRows()
        }
        // A normal page decides where its hints go once every key of it is measured (#853), before any is drawn.
        if (!large && legends.none { it.fit == null && !laidOutEmpty(it.main) }) hintsToRim()
        val share = if (!large) labelShare(shifted()) else if (shifted()) largeShiftShare else largeRestShare
        // A large key's hint keeps its size with Shift (#768): it is sized to the letters with Shift off.
        val hintFor = if (large) largeRestShare else share
        // The top row's digits on a page its faces held small take their own size (#853): they have no hint.
        val digits = if (heldByCorners) ownShare(digitLegends, shifted()) else null
        val digitPx = if (digits != null) heldDigitPx(share) else Float.MAX_VALUE
        // Draws every label at its size; [share] is the page's.
        fun draw(share: Float) = legends.forEach { legend ->
            val own = rowShares[legend.main]
            val rimRow = rimRowShares[legend]
            when {
                own != null -> legend.apply(if (shifted()) own.shift else own.rest, own.rest)
                rimRow != null -> legend.apply(if (shifted()) rimRow.shift else rimRow.rest)
                digits != null && legend in digitLegends -> legend.apply(minOf(digits, digitPx / legend.fullPx))
                legend in markLegends -> markShare(legend, share).let { legend.apply(it, it) }
                else -> legend.apply(share, hintFor)
            }
        }
        draw(share)
        // A honeycomb's hints at their top points stand on one line in each row (#778).
        evenTopHints()
        // A Large keys page lowers only its full stop under its hint ([lowerMark], #845): its letters keep their places.
        dropUnderRim()
        // One lift with Shift off and on, measured at the page's size with Shift off (#669); each letter row of its own
        // size (#825) its own.
        if (fitNow) {
            raiseLargeHints()
            val others = if (rowShares.isEmpty()) null else largeCaps.keys - rowShares.keys
            largeLift = pageLift(largeRestShare, largeShiftShare, others)
            capitalUp = pageCapitalUp(largeShiftShare, others)
            liftLargeRows()
            // Capitals that reach their faces' edge even so are drawn a little smaller (#729).
            if (cased && shrinkLowCapitals(others) && shifted()) draw(largeShiftShare)
        }
        letterViews.forEach { dropCapital(it.mainLabel) }
        if (fitNow) {
            reportBottomInk()
            reportLegendExtents(largeRestShare, largeShiftShare)
            largeFitted = true
        }
    }

    /**
     * Moves a normal page's hints from their corners to the top of their faces, on the rim, where the corners hold its
     * letters under [NORMAL_LETTER_LEAST] of a plain key's (#853): on a skin's circle or other outline the corner of the
     * box inside it is near a narrow key's middle, and its letters shrank almost to nothing beside it. Kept only where
     * the letters come out larger so; a page whose letters reach that size, or whose faces have no outline of their own
     * ([outlinedFaces]), keeps its hints where they are. Where its
     * letters stay under that size even so, each letter row takes its own size and drop ([fitRimRows]). Asked once a
     * page, once all its keys are measured.
     */
    private fun hintsToRim() {
        if (heldByCorners) return
        val least = NORMAL_LETTER_LEAST * LegendFit.labelFloor(systemFontScale)
        fun share() = minOf(labelShare(shifted = false), if (cased) labelShare(shifted = true) else 1f)
        val inCorners = share()
        if (inCorners >= least) return
        // Only a face of its own outline narrows its corners; a look with its hints on top already only lowers its
        // letters under them. A plain key's hints keep their corners, a narrow plain page its letters as they are.
        if (!style.hintOnTop && !outlinedFaces()) return
        heldByCorners = true
        // A page without hints (a typewriter's round faces show capitals alone) keeps its letters as they are: one size,
        // the measure its Large keys' letters grow from (#779).
        if (legends.none { it.corner != null && it.fit != null }) return
        hintsOnRim = true
        rimDrops.clear()
        // The letters go as far down under the hints as makes them largest, all alike, on their faces; the least drop of
        // the largest.
        var best = -1f
        var bestDrop = 0
        for ((i, drop) in RIM_DROPS.withIndex()) {
            rimDropShare = drop
            measureAgain(placeHints = i == 0)
            val share = share()
            if (share > best + RIM_SLACK) {
                best = share
                bestDrop = i
            }
        }
        rimDropShare = RIM_DROPS[bestDrop]
        if (best > inCorners) {
            measureAgain(placeHints = false)
            if (best < least) fitRimRows(bestDrop)
            return
        }
        hintsOnRim = false
        rimDropShare = 0f
        measureAgain(placeHints = true)
    }

    /**
     * Sizes each letter row of a normal page with its hints on the rim ([hintsToRim]) on its own, as the Large keys do
     * (#825, [LargeRows]), where its one size stays under [NORMAL_LETTER_LEAST] of a plain key's (#853): one row holds
     * such a page, on the Russian page the first, with й, щ and ц, their breve and tails, under their hints. Each row goes
     * as far down under its hints as makes it largest ([RIM_DROPS]), up to three letters of the row that holds the page
     * are drawn a little smaller than it, and no row is larger than [LargeRows.ROW_CAP] times the smallest, so the rows
     * still read as one font. No letter is smaller than the page's one size at [pageDrop], its drop.
     */
    private fun fitRimRows(pageDrop: Int) {
        val letters = letterViews.mapTo(HashSet()) { it.mainLabel }
        val labels = legends.filter { it.fit != null && it.main in letters && onRim(it) }
        val rows = labels.groupBy { keyRow[it.main] }.values
        if (rows.size < 2) return
        val floor = LegendFit.labelFloor(systemFontScale)
        val rest = labelShare(shifted = false)
        val shares = LargeRows(
            cased = cased,
            own = { legend, shifted -> legend.fit?.let { LegendFit.keyShare(it, floor, shifted) } ?: 1f },
            put = { row, i ->
                for (legend in row) {
                    rimDrops[legend] = RIM_DROPS[i]
                    remeasure(legend)
                }
            },
            places = RIM_DROPS.size,
            pagePlace = pageDrop,
            pageShare = LargeRows.Share(rest, if (cased) labelShare(shifted = true) else rest),
            floorShare = null,
            floorLeast = null,
        ).fit(rows)
        rimRowShares.putAll(shares)
    }

    /**
     * Whether the page's keys have faces of their own outline ([rimTop]): a skin's circle, blob or hexagon, or a rimmed
     * key's round face.
     */
    private fun outlinedFaces(): Boolean = legends.any { legend ->
        val cap = legendCaps[legend]
        val w = legend.main.width
        val h = legend.main.height
        cap != null && legend.fit != null && w > 0 && h > 0 && (cap.restingRoundFace(w, h) != null || cap.restingSkinFace(w, h) != null)
    }

    /** How far down, as a share of its key's height, [legend]'s label goes under its hint on the rim (#853). */
    private fun rimDropOf(legend: KeyLegend): Float = markDrops[legend] ?: rimDrops[legend] ?: rimDropShare

    /**
     * Whether [legend]'s label goes under a hint on its face's rim ([hintsOnRim], #853): a normal key's, not a digit's;
     * the comma's and the full stop's on their own ([marksOnRim], #845).
     */
    private fun onRim(legend: KeyLegend): Boolean = when {
        legend in markLegends -> legend in marksOnRim
        else -> hintsOnRim && legend.main !in largeCaps && legend !in digitLegends
    }

    /**
     * Lowers the full stop [legend] under its hint at the top of its face ([marksOnRim], #845) as far as makes it largest,
     * up to a normal key's letter ([normalLetterPx]): the least drop that reaches that, or else the largest it gets.
     */
    private fun lowerMark(legend: KeyLegend, cap: KeycapDrawable, w: Int, h: Int) {
        markDrops -= legend
        if (legend !in marksOnRim) return
        if (isVoiceMark(legend)) {
            // The comma keeps its place, its microphone takes the room left (#1281).
            markDrops[legend] = 0f
            return measureLegends(legend, cap, w, h)
        }
        val floor = LegendFit.labelFloor(systemFontScale)
        val most = normalLetterPx() / legend.fullPx
        var best = -1f
        var bestDrop = 0f
        for (drop in RIM_DROPS) {
            markDrops[legend] = drop
            measureLegends(legend, cap, w, h)
            val share = legend.fit?.let { minOf(LegendFit.keyShare(it, floor), most) } ?: continue
            if (share > best + RIM_SLACK) {
                best = share
                bestDrop = drop
            }
        }
        markDrops[legend] = bestDrop
        measureLegends(legend, cap, w, h)
    }

    /** The full stops whose hint is at the top of their faces, of their own outline (#845), and how far each is lowered. */
    private val marksOnRim = HashSet<KeyLegend>()
    private val markDrops = HashMap<KeyLegend, Float>()

    /** The large keys whose hint is at the top point of their hexagon (#778), not in its corner. */
    private val largeHintsOnTop = HashSet<KeyLegend>()

    /**
     * Measures each measured key's legends again, at the page's drop ([rimDropShare]); with [placeHints], its hint put
     * where the page's hints go now ([hintsOnRim]) first.
     */
    private fun measureAgain(placeHints: Boolean) {
        for (legend in legends) remeasure(legend, placeHints)
    }

    /** Measures [legend] again if it was measured; with [placeHint], its hint put where the page's hints go now first. */
    private fun remeasure(legend: KeyLegend, placeHint: Boolean = false) {
        val cap = legendCaps[legend] ?: return
        val w = legend.main.width
        val h = legend.main.height
        if (legend.fit == null || w <= 0 || h <= 0) return
        if (placeHint) legend.corner?.let { placeInCorner(it, cap, w, h, legend) }
        measureLegends(legend, cap, w, h)
    }

    /** Moves each normal key's label down by its drop under hints on the rim ([rimDropOf], #853). */
    private fun dropUnderRim() {
        for (legend in legends) {
            val tv = legend.main
            if (tv in largeCaps) continue
            val drop = if (onRim(legend)) rimDropOf(legend) * tv.height else 0f
            val was = rimShift[tv] ?: 0f
            if (drop == was) continue
            tv.translationY += drop - was
            rimShift[tv] = drop
        }
    }

    /**
     * How far down, as a share of its key's height, a normal key's label goes under a hint on its face's rim
     * ([hintsToRim], #853), from the face's middle.
     */
    private var rimDropShare = 0f

    /** Each normal letter's own drop where its row takes its own ([fitRimRows], #853); others take [rimDropShare]. */
    private val rimDrops = HashMap<KeyLegend, Float>()

    /** Each normal letter's share of its size with Shift off and on where its row takes its own ([fitRimRows], #853). */
    private val rimRowShares = HashMap<KeyLegend, LargeRows.Share>()

    /** How far down, px, each normal key's label was moved under hints on the rim ([dropUnderRim]). */
    private val rimShift = HashMap<TextView, Float>()

    /**
     * How far down the key [w] x [h] px, px, a hint put at the top of its face, in the middle, sits (#853): as high as
     * the face's own outline (a skin's circle, blob or hexagon, a rimmed key's round face) holds the top corners of the
     * hint at its least size [CORNER_GAP_DP] in; on a face without an outline of its own, at its top.
     */
    private fun rimTop(view: View, cap: KeycapDrawable, w: Int, h: Int, legend: KeyLegend): Int {
        measuredAt(cap, w, h) { cap.restingFace(faceRect, keepToCurve = false) }
        val gap = dp(CORNER_GAP_DP).toFloat()
        val top = faceRect.top
        val atTop = (top + gap).roundToInt()
        val face: FaceArea = cap.restingRoundFace(w, h) ?: cap.restingSkinFace(w, h) ?: return atTop
        // A honeycomb's top hints (#778) all take the top their row's widest allows ([rowHintWidth]): one top per row.
        val half = (if (legend in largeHintsOnTop) rowHintWidth(legend) else hintWidth(view, legend) * legend.minHintShare) / 2f
        // The hint's middle, put over the face's ([faceAcross]).
        val dx = w / 2f + (faceRect.centerX() - w / 2f).roundToInt() - faceRect.centerX()
        val cy = faceRect.centerY()
        fun holds(y: Float) = face.holds(dx - half, y - cy, gap) && face.holds(dx + half, y - cy, gap)
        if (holds(top + gap) || !holds(cy)) return atTop
        var off = top
        var on = cy
        repeat(RIM_STEPS) {
            val mid = (off + on) / 2f
            if (holds(mid)) on = mid else off = mid
        }
        return kotlin.math.ceil(on).toInt()
    }

    /**
     * How far right, px, the middle of the key [w] x [h] px's face at rest is from the middle of its cell: 0 but where a
     * honeycomb's stagger (#482) moves the face, and its letter with it ([HoneycombRows]).
     */
    private fun faceAcross(cap: KeycapDrawable, w: Int, h: Int): Int {
        measuredAt(cap, w, h) { cap.restingFace(faceRect, keepToCurve = false) }
        return (faceRect.centerX() - w / 2f).roundToInt()
    }

    /**
     * The width, px, of the widest hint at its least size of the large keys in [legend]'s row ([rimTop]): a honeycomb's
     * row of hints at their top points (#778) all stand at the top it takes. At their own tops, each as high as its own
     * width allowed, a narrow hint stood up to 2.3 dp higher than a wide one ("-" over п, "№" over х). Their letters
     * fit under them there: about 2 to 3.5% smaller on honey_dark's pages than with each hint at its own top.
     */
    private fun rowHintWidth(legend: KeyLegend): Float {
        val row = keyRow[legend.main]
        return legends.filter { it.main in largeCaps && keyRow[it.main] == row }
            .maxOf { other -> other.corner?.let { hintWidth(it, other) * other.minHintShare } ?: 0f }
    }

    /**
     * Draws the hints at a honeycomb's top points (#778) of each row at one size, the smallest of the row, so they stand
     * on one line: each took the size its own letters left it, all from the row's one top ([rowHintWidth]), so a hint
     * that gave way to a tall letter (the "1" over й's breve, the ";" over b) stood with its foot up to 6 dp higher than
     * its row's. Smaller, a hint only keeps further off its letters. Each Shift press sizes the hints anew, so this
     * follows every fit.
     */
    private fun evenTopHints() {
        for (row in largeHintsOnTop.groupBy { keyRow[it.main] }.values) {
            val hints = row.mapNotNull { it.corner as? TextView }.filter { it.text.isNotBlank() }
            val least = hints.minOfOrNull { it.textSize } ?: continue
            hints.forEach { if (it.textSize != least) it.setTextSize(TypedValue.COMPLEX_UNIT_PX, least) }
        }
    }

    /** The least room, dp, [legend]'s letters keep from its hint: more under a hint at a honeycomb's top point ([HEX_TOP_GAP_DP]). */
    private fun hintGapDp(legend: KeyLegend): Float = if (legend in largeHintsOnTop) HEX_TOP_GAP_DP else LEGEND_GAP_DP

    /** The width, px, of [view] as [legend]'s hint at its full size: its widest form, or an icon's own width. */
    private fun hintWidth(view: View, legend: KeyLegend): Float {
        if (view !is TextView) return view.layoutParams.width.coerceAtLeast(0).toFloat()
        val paint = Paint(view.paint).apply { textSize = legend.hintFullPx }
        return legend.hintForms.ifEmpty { listOf(view.text.toString()) }.maxOf { paint.measureText(it) }
    }

    /**
     * The largest a top row's digit is drawn on a page its faces held small (#853), px: [DIGIT_PER_LETTER] times the
     * page's largest letters, each at its row's size or the page's [share], so the digits do not read as another font
     * over the letters, but never under [DIGIT_LEAST_DP]. Its own fit may hold it smaller still.
     */
    private fun heldDigitPx(share: Float): Float {
        val letters = letterViews.mapTo(HashSet()) { it.mainLabel }
        val largest = legends.filter { it.main in letters && it !in digitLegends }.maxOfOrNull { legend ->
            val row = rimRowShares[legend]
            legend.fullPx * (row?.let { if (shifted()) it.shift else it.rest } ?: share)
        } ?: return Float.MAX_VALUE
        return maxOf(DIGIT_PER_LETTER * largest, density * DIGIT_LEAST_DP)
    }

    /**
     * The share of its size the bottom row's comma or full stop [legend] is drawn at (#845): its own fit, up to a normal
     * key's letter ([normalLetterPx]), never smaller than the page's [share]. At the page's share, held by letters under
     * their hints on a round face, or by a Large keys page's letters, the marks were a third of a normal key's.
     */
    private fun markShare(legend: KeyLegend, share: Float): Float {
        // The comma's microphone (#1281) gives way first: the comma is as large as without it.
        val floor = if (isVoiceMark(legend)) 1f else LegendFit.labelFloor(systemFontScale)
        val own = legend.fit?.let { LegendFit.keyShare(it, floor, shifted()) } ?: return share
        return maxOf(share, minOf(own, normalLetterPx() / legend.fullPx))
    }

    /** The share the labels of [keys] alone are drawn at, Shift [shifted] or not ([LegendFit.keyShare]); null without any. */
    private fun ownShare(keys: Collection<KeyLegend>, shifted: Boolean): Float? {
        val floor = LegendFit.labelFloor(systemFontScale)
        return keys.mapNotNull { legend -> legend.fit?.let { LegendFit.keyShare(it, floor, shifted) } }.minOrNull()
    }

    /** Whether the page's hints sit at the top of their faces, on the rim ([hintsToRim], #853). */
    private var hintsOnRim = false

    /**
     * Whether the page's faces of their own outline held its letters under [NORMAL_LETTER_LEAST] of a plain key's
     * ([hintsToRim]): beside their corner hints, or a typewriter's round faces its capitals. Its top row's digits then
     * take their own size.
     */
    private var heldByCorners = false

    /** Each key's keycap by its legends, to measure them again ([remeasure]). */
    private val legendCaps = HashMap<KeyLegend, KeycapDrawable>()

    /** The top row's digits (the number row's, a symbols page's): on a page its faces held small, they take their own size (#853). */
    private val digitLegends = HashSet<KeyLegend>()

    /** The bottom row's comma and full stop: they take their own size ([markShare], #845), their hint off their line. */
    private val markLegends = HashSet<KeyLegend>()

    /** Whether [view] was laid out with no room (#768): a key of no width is never measured ([measureLegends]). */
    private fun laidOutEmpty(view: View): Boolean = view.isLaidOut && (view.width <= 0 || view.height <= 0)

    /** Whether the large key [tv] waits for its first layout (#768): one laid out with no room does not. */
    private fun unsized(tv: TextView): Boolean = (tv.width <= 0 || tv.height <= 0) && !laidOutEmpty(tv)

    /** The large keys page's letter size with Shift off and on, as fitted at its build ([fitLegends], #768). */
    private var largeRestShare = 1f
    private var largeShiftShare = 1f

    /**
     * Whether the large keys page is fitted for its keys as measured ([fitLegends], #768): a key measured again at
     * another size, or a new page, fits it anew.
     */
    private var largeFitted = false

    /** How many times a large keys page was fitted ([fitLegends]), for tests: once a page build, never for Shift (#768). */
    internal var largeFits = 0
        private set

    /**
     * Tells the faces of the bottom row's character keys (the full stop, the comma) where their labels are on a Large
     * keys page (#768): its letters take its size, larger than a normal page's, and a full stop drawn that large sat
     * low on the soft edge of a shade made for the middle ([KeycapDrawable.onLargePage] centres it on the label).
     */
    private fun reportBottomInk() {
        val letters = letterViews.mapTo(HashSet()) { it.mainLabel }
        for (tv in legendShades.keys) if (tv !in letters) reportLegendInk(tv, 0)
    }

    /** Tells the blank keys' faces where their labels are, or with [pictured] false that none is drawn (#1178). */
    private fun reportBlankInk(pictured: Boolean) {
        for ((tv, drop) in blankDrops) reportLegendInk(tv, drop, pictured)
    }

    /**
     * Tells each large key's face that follows its label ([KeycapDrawable.followsLegend]) the box its label takes
     * with Shift off and on together, each form at its size and place then (#669): a glint's dot keeps clear of
     * both, and does not come and go with Shift.
     */
    private fun reportLegendExtents(restShare: Float, shiftShare: Float) {
        val paint = Paint()
        for (tv in largeCaps.keys) {
            val (cap, labelDrop) = legendShades[tv] ?: continue
            if (tv in blankLabels) continue
            val legend = legends.firstOrNull { it.main === tv } ?: continue
            if ((tv as? StyledLegendView)?.letterStyle == LetterStyle.RINGS) continue
            val box = RectF()
            val own = rowShares[tv]
            for ((shift, share) in listOf(false to (own?.rest ?: restShare), true to (own?.shift ?: shiftShare))) {
                val form = displayMain(legend.forms.first(), shift)
                if (form.isBlank()) continue
                paint.set(tv.paint)
                paint.textSize = legend.fullPx * share
                box.union(legendBox(tv, form, paint, largeDrop(tv, form, paint) + labelDrop))
            }
            cap.setLegendExtent(box.left, box.top, box.right, box.bottom)
        }
    }

    // ---------- виджеты ----------
    /**
     * A function key with an icon for [which]; [palette] is the function or the accent (Enter) palette,
     * [sound] its kind of key sound. Its worn rim (#435) follows [which], so it stays when the icon changes.
     */
    private fun iconButton(which: SpecialKey, given: KeyPalette = style.theme.function, sound: KeySound = KeySound.FUNCTION): AppCompatImageButton = FaceIconButton(context).apply {
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val role = roleOf(which)
        // A skin's own colors for this kind of key (#494); accent Shift and Delete keep the accent.
        val accented = style.accentKeys && (role == KeyRole.SHIFT || role == KeyRole.DELETE)
        val skinAccent = accented && skinWorn
        // Under a skin they are drawn as its Enter (#623): its cap effects too, not the letters' dial or picture.
        val capRole = if (skinAccent && SkinKeyOptions.takesEnter(style.theme)) KeyRole.ENTER else role
        // Their icon in a colour that reads on the face as the skin draws it (a see-through one shows the deck).
        val palette = when {
            skinAccent -> SkinKeyOptions.readable(given, style.theme, style.effects, capRole, style.shape)
            accented -> given
            else -> style.theme.paletteFor(role, given)
        }
        // The light retints the icon, kept readable on the lit face (#48).
        val cap = keycap(palette, sound = sound, function = true, seed = which.wearSeed, role = role, capRole = capRole) {
            imageTintList = ColorStateList.valueOf(it)
        }
        background = cap
        // The key sounds come from the keycap (#20): no extra system click when a click is performed.
        isSoundEffectsEnabled = false
        imageTintList = ColorStateList.valueOf(style.functionLegend(palette))
        // A New Year skin's picture takes the icon's place (#535); the icon is its badge (NewYearOverlay).
        cap.newYearPicture = which in NEW_YEAR_PICTURED
        if (cap.showsPicture) imageAlpha = 0
        setPadding(dp(6), dp(6), dp(6), dp(6))
        setKeyIcon(R.drawable.ic_key_shift)
        followFace(cap)
        // On a round key the icon sits on the face's middle and sinks with it while held, as the labels do (#598).
        followPress(cap)
    }

    /**
     * A skin's sculpted cap or caption (#494) moves a function key's legend onto its face and above the
     * caption, by the key's padding: its icon or text is drawn in the middle of what the padding leaves.
     */
    private fun View.followFace(cap: KeycapDrawable) {
        if (!cap.movesLegend) return
        val top = paddingTop
        val bottom = paddingBottom
        addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            val dy = measuredAt(cap, r - l, b - t) { cap.legendOffset() }.roundToInt()
            val pt = top + maxOf(0, 2 * dy)
            val pb = bottom + maxOf(0, -2 * dy)
            if (v.paddingTop == pt && v.paddingBottom == pb) return@addOnLayoutChangeListener
            v.setPadding(v.paddingLeft, pt, v.paddingRight, pb)
            // An icon is fitted into the padding only when its drawable or frame changes: set it again.
            (v as? ImageView)?.drawable?.let { d -> v.setImageDrawable(null); v.setImageDrawable(d) }
        }
    }

    /**
     * Puts icon [res] on this key, as large as the keys' height makes the legends ([legendScale], #386);
     * the key's CENTER_INSIDE shrinks it into a key too small for it. A screen reader says what the icon shows.
     */
    private fun ImageView.setKeyIcon(res: Int) {
        val scale = legendScale
        if (scale == 1f) setImageResource(res) else setImageDrawable(ScaledIcon.of(context, res, scale))
        contentDescription = iconName(res)?.let(context::getString)
        // A New Year skin shows the icon as a badge over the keys (#535): it is drawn again with the new icon.
        if (style.effects.newYear != null) root?.invalidate()
    }

    /** What a screen reader says of the key that shows [icon] (#1211): what it does, and Shift's state. */
    private fun iconName(icon: Int): Int? = when (icon) {
        R.drawable.ic_key_shift -> R.string.key_name_shift_off
        R.drawable.ic_key_shift_on -> R.string.key_name_shift_on
        R.drawable.ic_key_capslock -> R.string.key_name_caps_lock
        R.drawable.ic_key_backspace -> R.string.key_name_delete
        R.drawable.ic_key_search -> R.string.key_name_search
        R.drawable.ic_key_send -> R.string.key_name_send
        R.drawable.ic_key_go -> R.string.key_name_go
        R.drawable.ic_key_next -> R.string.key_name_next
        R.drawable.ic_key_done -> R.string.key_name_done
        R.drawable.ic_key_enter -> R.string.key_name_enter
        R.drawable.ic_key_space -> R.string.key_name_space
        R.drawable.ic_key_arrow_left -> R.string.key_name_cursor_left
        R.drawable.ic_key_arrow_right -> R.string.key_name_cursor_right
        R.drawable.ic_tb_emoji -> R.string.key_name_emoji
        else -> null
    }

    /** The Enter key's icon for the editor's action: search, send, go, next, done or a plain return. */
    private fun enterIcon(action: Int): Int = when (action) {
        EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_key_search
        EditorInfo.IME_ACTION_SEND -> R.drawable.ic_key_send
        EditorInfo.IME_ACTION_GO -> R.drawable.ic_key_go
        EditorInfo.IME_ACTION_NEXT -> R.drawable.ic_key_next
        EditorInfo.IME_ACTION_DONE -> R.drawable.ic_key_done
        else -> R.drawable.ic_key_enter
    }

    /**
     * A function key with a text label (mode switches such as "123") for [which], as large as its key
     * allows (#386); its worn rim (#435) follows [which].
     */
    private fun textFunctionButton(which: SpecialKey, label: String): Button = FittedButton(context).apply {
        val role = roleOf(which)
        val palette = style.theme.paletteFor(role, style.theme.function)
        text = label
        // A screen reader says where the key leads, not "123" or "{&=" (#1211).
        contentDescription = context.getString(
            when (which) {
                SpecialKey.MODE_ALPHA -> R.string.abc_desc
                SpecialKey.MODE_SYM -> R.string.key_name_more_symbols
                else -> R.string.key_name_numbers
            },
        )
        setTextColor(style.functionLegend(palette))
        fullPx = legendPx(14f)
        typeface = legendFont()
        isAllCaps = false
        // A skin's own glow or shadow (#478) on its page keys' labels too, which may lie on the same light facets (#598).
        style.effects.legendGlow?.let { setShadowLayer(it.radiusDp * density, 0f, it.dyDp * density, it.color) }
        stateListAnimator = null
        minWidth = 0; minimumWidth = 0
        setPadding(0, 0, 0, 0)
        // A page key's caption names the pages of symbols it opens (Industrial's "SYM"): ABC opens the letters (#593).
        // A New Year skin's picture takes the label's place (#535); the label is its badge (NewYearOverlay).
        var pictured = false
        val cap = keycap(
            palette, sound = KeySound.FUNCTION, function = true, seed = which.wearSeed, role = role,
            captioned = which != SpecialKey.MODE_ALPHA,
        ) { if (!pictured) setTextColor(it) }
        cap.newYearPicture = which in NEW_YEAR_PICTURED
        pictured = cap.showsPicture
        if (pictured) setTextColor(Color.TRANSPARENT)
        background = cap
        isSoundEffectsEnabled = false // the keycap sounds (#20)
        followFace(cap)
        // Its label sinks with the face while the key is held, as the letters do (#598).
        followPress(cap)
    }

    /** What a special key is for, as a skin colors and decorates it (#494). */
    private fun roleOf(which: SpecialKey): KeyRole = when (which) {
        SpecialKey.SHIFT -> KeyRole.SHIFT
        SpecialKey.DELETE -> KeyRole.DELETE
        SpecialKey.ENTER -> KeyRole.ENTER
        SpecialKey.SPACE -> KeyRole.SPACE
        SpecialKey.EMOJI -> KeyRole.EMOJI
        else -> KeyRole.MODE
    }

    private fun legendFont(): Typeface = LegendTypefaces.get(context, style.font, style.legendWeight, style.legendItalic)

    /**
     * The view of a key's label: plain text in the legend font, or the letter drawn in the chosen letter
     * style (#487). Popups and corner symbols stay in the font.
     */
    private fun labelView(): TextView = when {
        // The letter styles draw the letters of a letters page: on the symbols page π stays a symbol (#593).
        style.letterStyle != LetterStyle.NORMAL && letterPage -> StyledLegendView(context, style.letterStyle)
        // A typewriter skin's letters are outlined where they reach onto the rim (#598).
        style.effects.legendGlow?.overRim == true -> OutlinedLegendView(context)
        else -> TextView(context)
    }

    /**
     * Whether a key typing [label] may carry a skin's mark on a chosen key (#494): a digit, or a letter of a
     * letters page. A symbol in a letter's place on the digits or symbols page gets none (#593).
     */
    private fun markable(label: String): Boolean {
        if (label.isEmpty() || label.codePointCount(0, label.length) != 1) return false
        val cp = label.codePointAt(0)
        return Character.isDigit(cp) || (letterPage && Character.isLetter(cp))
    }

    /**
     * The legend font of a key typing [label]: the style's own, except that a key typing neither a letter
     * nor a digit takes the font's [LegendFont.symbolFont] when it has one (a script's hairline symbols, #593).
     */
    private fun legendFontFor(label: String): Typeface {
        val symbols = style.font.symbolFont ?: return legendFont()
        if (label.any { Character.isLetterOrDigit(it) }) return legendFont()
        return LegendTypefaces.get(context, symbols, symbols.nearest(style.legendWeight), style.legendItalic)
    }

    private companion object {
        const val TAG = "DynamicKeyboardView"
        /**
         * The keys a New Year skin draws a picture on (#535): Shift, Delete, Enter, the emoji key and the page
         * switches. The other function keys (the language key, the cursor keys) keep their own legend.
         */
        val NEW_YEAR_PICTURED = setOf(
            SpecialKey.SHIFT, SpecialKey.DELETE, SpecialKey.ENTER, SpecialKey.EMOJI,
            SpecialKey.MODE_NUM, SpecialKey.MODE_SYM, SpecialKey.MODE_ALPHA, SpecialKey.MODE_PAD,
        )
        const val LED_ON = 0xFF3BE36B.toInt()
        const val LED_LOCK = 0xFFFFB020.toInt()
        /** How far to slide left on Backspace before it deletes words, and how much more per word. */
        const val WORD_START_DP = 24
        const val WORD_STEP_DP = 28
        /** Bottom row: the mode switch ("123") and the emoji key next to it. */
        const val MODE_KEY_DP = 48
        const val EMOJI_KEY_DP = 40
        /** The comma and period keys beside the space bar. */
        const val PUNCT_KEY_DP = 32
        const val ENTER_KEY_DP = 64
        /** The row of a phone 411 dp wide between its side paddings: a tablet's bottom row has its proportions (#1124). */
        const val PHONE_ROW_DP = 399f
        /** A tablet's arrow keys beside the space bar (#1124), on that row: 47 dp with the gap on the smallest tablet; and how fast one held repeats. */
        const val ARROW_KEY_DP = 28
        const val ARROW_REPEAT_MS = 50L
        const val CORNER_ICON_DP = 12
        /** The microphone among the lens's extra characters, which are texts (#948). */
        private const val VOICE_SIGN = "🎤"

        /** One action id for each long-press character a screen reader can pick (#1214). */
        private val OPTION_ACTIONS = intArrayOf(
            R.id.key_option_0,
            R.id.key_option_1,
            R.id.key_option_2,
            R.id.key_option_3,
            R.id.key_option_4,
            R.id.key_option_5,
            R.id.key_option_6,
            R.id.key_option_7,
            R.id.key_option_8,
            R.id.key_option_9,
            R.id.key_option_10,
            R.id.key_option_11,
            R.id.key_option_12,
            R.id.key_option_13,
            R.id.key_option_14,
            R.id.key_option_15,
            R.id.key_option_16,
            R.id.key_option_17,
            R.id.key_option_18,
            R.id.key_option_19,
            R.id.key_option_20,
            R.id.key_option_21,
            R.id.key_option_22,
            R.id.key_option_23,
        ).toList()
        const val CORNER_GAP_DP = 2
        /** Where the colour of a theme's letters falls: Shift and Delete count as about 1.5 keys each. */
        const val EDGE_KEY_WIDTHS = 1.5f
        /** The narrowest a fixed-width bottom-row key (comma, dot, Enter) gets with narrow keys. */
        const val MIN_BOTTOM_KEY_DP = 16
        /** [KeySpec.special] values on the digit pads (#146). */
        const val PAD_DELETE = "delete"
        const val PAD_ENTER = "enter"
        const val PAD_SPACE = "space"
        const val PAD_ABC = "abc"
        /** Digits on a pad are larger than letters: the keys are wider and taller. */
        const val PAD_LEGEND_SP = 26f
        /** The rows of the 123 and the symbols page above the space bar's, and those of a digit pad (res/xml). */
        const val SIGN_PAGE_ROWS = 3
        const val PAD_ROWS = 4
        /** A key's label and the hint in its corner, before the Letter size and the font size (#266). */
        const val LETTER_LEGEND_SP = 20f
        const val HINT_LEGEND_SP = 10f
        /** The space bar's language name. */
        const val SPACE_LEGEND_SP = 14f
        /** The least room between a key's label and its corner hint. */
        const val LEGEND_GAP_DP = 1f
        /**
         * The least share of a plain key's letter a normal page's letters keep before its hints leave their corners
         * for the rim ([hintsToRim], #853).
         */
        const val NORMAL_LETTER_LEAST = 0.85f
        /** The largest a normal key's hint is, as a share of its letter's size (#853): never larger than about that. */
        const val HINT_PER_LETTER = 0.6f
        /** The largest the full stop's hint ("!") is, as a share of the stop's size (#845), on every page: as on a plain key. */
        const val MARK_HINT_PER_MARK = 0.7f
        /**
         * The least room, dp, between a large key's letter and its hint over it at a honeycomb's top point (#778): nearer,
         * "1" over "й" read as one sign. Its letters' accents and tall strokes (й, ё, ф, б) count.
         */
        private const val HEX_TOP_GAP_DP = 2f
        /** How large a top row's digit is drawn, at most, per the page's largest letter, where its faces held it small (#853). */
        private const val DIGIT_PER_LETTER = 1.35f
        /** How small that cap takes a top row's digit, at least, dp (#853). */
        private const val DIGIT_LEAST_DP = 15f
        /** The least room between a normal key's label and its hint over it on the rim (#853). */
        private const val RIM_GAP_DP = 3f
        /** How many halvings find the top of a face's outline for a hint put on its rim ([rimTop]). */
        private const val RIM_STEPS = 12
        /** How far down, as shares of the key's height, a normal page's letters may go under hints on the rim (#853). */
        private val RIM_DROPS = List(9) { it * 0.025f }
        /** How much larger a lower place must make the letters to be taken ([hintsToRim]). */
        private const val RIM_SLACK = 0.005f
        /** How far below its baseline a letter's ink reaches for it to count as having a tail (Ц, Щ, Д, #598). */
        const val TAIL_BELOW_DP = 1f
        /** How much higher a letter with a tail sits on a face that keeps clear under tails (#598). */
        const val TAIL_LIFT_DP = 1f
        /** The large keys layout (#387): its capitals' height as a share of the key's, at Letter size 100%. */
        const val LARGE_LETTER_CAP_SHARE = 0.6f
        /** The share of a large key's width its label keeps clear at each side. */
        const val LARGE_LETTER_SIDE_MARGIN = 0.06f
        /** The large keys layout's corner hint (the digits on its top keys), a little larger to be read. */
        const val LARGE_HINT_LEGEND_SP = 12f
        /** The least share of its size a large key's corner hint shrinks to beside its label. */
        const val LARGE_MIN_HINT_SHARE = 0.55f
        /**
         * The narrowest a large key's wide letter is drawn, as a share of its width (#768): Щ, Ш, Ж, Ю on a row of 12
         * keys are drawn narrower, as tall as the others, before the page's letters get smaller.
         */
        const val LARGE_MIN_SCALE_X = 0.8f

        /** As narrow as the narrow page key's label is drawn before it is made smaller (#985). */
        const val PAGE_LABEL_NARROWEST = 0.75f
        /** How tall a large key's corner hint is at most, as a share of its page's letters' height (#768). */
        const val LARGE_HINT_PER_LABEL = 0.6f
        /**
         * How tall a large key's corner hint is at least, as a share of its page's letters' height, and in dp (#768): at
         * a third of a large letter, as round faces left it, a hint ('@' on Laser) was hardly more than a dot. 6.5 dp is
         * about a normal key's hint, 10 sp in a common font, its ink a little over 6.5 dp tall.
         */
        const val LARGE_HINT_LEAST_PER_LABEL = 0.4f
        const val LARGE_HINT_LEAST_DP = 6.5f
        /**
         * How much of a large key's legend glow is kept inside its skin's face (#768): a halo running a little over
         * the face's edge reads as light, a letter shrunk to keep all of it inside reads as small.
         */
        const val LARGE_GLOW_ON_FACE = 0.25f
        /**
         * The share of a normal key's letter size for which a page whose faces hold its letters no larger than a normal
         * key's takes a lower place where a higher one leaves them under it (#768), as tests hold every page but a few
         * round faces to it: a letter a little smaller on its face beats one of a normal key's size on its rim.
         */
        const val LARGE_FLOOR_LEAST = 0.92f
        /**
         * The least share of a normal key's hint a large key's hint gives way to its letter down to, on a page whose faces
         * hold its letters no larger than a normal key's (#768): about 8 dp of text, still read; at half, it was not.
         */
        const val LARGE_FLOOR_HINT_LEAST = 0.8f
        /**
         * The least share of a normal key's letter size a large page's letters keep with its hints at
         * [LARGE_FLOOR_HINT_LEAST] (#768): under it, as small as the Large keys showed them before (0.38 to 0.55 on the
         * smallest round faces), the hints give way further, down to half a normal key's, so the letters are never
         * smaller than they were. No page comes under it now; the least is 0.57 (Pearl rose, mechanical, Russian).
         */
        const val LARGE_FLOOR_SMALLEST = 0.5f
        /** How much larger a page's letters must be in a lower place to be put there (#768), as its rows' ([LargeRows]). */
        private const val PLACE_SLACK = LargeRows.PLACE_SLACK
        /** How much a wider letter may take off the page's size, as a share, and still count as fitting it ([squeezeLarge]). */
        private const val SQUEEZE_SLACK = LargeRows.SLACK
        /**
         * The px a large key's label keeps from its hint beyond [LEGEND_GAP_DP] (#768): both are measured at full size in
         * whole px and drawn at a fraction of it, which can bring a letter beside its hint a pixel nearer than measured.
         */
        private const val LARGE_ROUNDING_PX = 1f
        /** How far a large key's label sits below the face's centre, in its hint's sizes. */
        const val LARGE_LABEL_DROP = 0.25f
        /**
         * The room a large key's lowest letter keeps above its face's lower edge, as a share of the letters' size
         * (#669). The letters go up no further than that takes: a face's gloss lies at its top, and letters with a
         * stem up (ל, d, i) reached into it when they went higher.
         */
        const val LARGE_TAIL_MARGIN = 0.10f

        /**
         * [LARGE_TAIL_MARGIN] on a mechanical key's face (#768): a tenth of the letters' size was a deal of its deep
         * face kept clear under every page's tails, and held a Russian page with hints to a normal key's size.
         */
        /** How small capitals may get to keep off their faces' edge (#729), of their size, and the step there. */
        const val CAPITALS_LEAST = 0.85f
        const val CAPITALS_STEP = 0.02f

        const val LARGE_TAIL_MARGIN_MECHANICAL = 0.05f
        /** The text size the font's capital height is measured at. */
        const val MEASURE_PX = 100f
    }

    /** The character keys being built carry no legend (#50): on the letters page only, the symbols have to be found. */
    private fun blankPage(): Boolean = style.blankKeys && letterPage

    // ---------- перерисовка ----------
    private fun refreshLabels() {
        // Shift may change the page's label size: a typewriter key's capital may need a smaller one (#598).
        val fits = legends.isNotEmpty() && legends.all { it.fit != null || laidOutEmpty(it.main) }
        // A normal page's fit always ends by dropping the capitals, at their new size: once is enough (#1120).
        val dropsWithFit = fits && largeCaps.isEmpty()
        letterViews.forEach { v ->
            v.mainLabel.showText(displayMain(v.base))
            if (v.root.contentDescription != null) v.root.contentDescription = v.mainLabel.text
            if (!dropsWithFit) dropCapital(v.mainLabel)
            v.altLabel?.let { altTv -> v.altBase?.takeIf { it.isNotEmpty() }?.let { altTv.showText(ScriptMarks.shown(typedAlt(it))) } }
        }
        if (fits) fitLegends()
        specialIconButtons[SpecialKey.SHIFT]?.let { applyShiftVisual(it) }
        spaceBar?.setLanguageName(langLabel, langCode)
    }

    /** Sets [shown] only when it is another text: laying a label out again for the same one costs time at each Shift (#1120). */
    private fun TextView.showText(shown: String) { if (!text.contentEquals(shown)) text = shown }

    private fun applyShiftVisual(shiftBtn: AppCompatImageButton) {
        (shiftBtn.background as? KeycapDrawable)?.let { cap ->
            cap.led = when (shiftMode) {
                ShiftMode.OFF -> null
                ShiftMode.ONE_SHOT -> LED_ON
                ShiftMode.LOCKED -> LED_LOCK
            }
            lights.keepLit(cap, shiftMode != ShiftMode.OFF)
        }
        when (shiftMode) {
            ShiftMode.OFF -> shiftBtn.setKeyIcon(R.drawable.ic_key_shift)
            ShiftMode.ONE_SHOT -> shiftBtn.setKeyIcon(R.drawable.ic_key_shift_on)
            ShiftMode.LOCKED -> shiftBtn.setKeyIcon(R.drawable.ic_key_capslock)
        }
    }

    // ---------- alt из XML ----------
    private fun hintFrom(k: KeySpec): String? = k.hintText

    /** The key's own alternatives, then the accented forms of its letter. */
    private fun optionsFrom(k: KeySpec?): List<String> =
        if (k == null) emptyList() else (k.options + Accents.of(k.label)).distinct()
}
