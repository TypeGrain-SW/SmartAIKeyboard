package com.github.dm17ryk.smartaikeyboard.settings

import android.graphics.Outline
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.AppLanguages
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardMode
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardModes
import com.github.dm17ryk.smartaikeyboard.ime.ScreenTurn
import com.github.dm17ryk.smartaikeyboard.layout.LargeKeysLayout
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardSize
import com.github.dm17ryk.smartaikeyboard.ui.KeyboardWindow
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backdrop
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropGroup
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropKeys
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropPhoto
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropRenderer
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import com.google.android.material.slider.Slider

fun backgroundPage(host: SettingsHost): PageContent {
    val gallery = BackdropGallery(host)
    return PageContent(gallery.view) { gallery.onStyle(it) }
}

/**
 * The background gallery (#163): every background as a card with keys in its matching colors on it,
 * and the user's own photo with its frame, zoom, dim and blur. Picking a background also gives the
 * keys colors that suit it; any theme can still be picked for the keys afterwards.
 */
internal class BackdropGallery(private val host: SettingsHost) {
    private val ctx = host.activity
    private val typing = TypingPrefs(ctx)
    private val languages by lazy { KeyboardLanguages(ctx).pages() }
    private val appLanguages by lazy { AppLanguages.of(ctx) }
    private val keysAcross = mutableMapOf<String, Int>()

    /** A photo can be positioned without an editor. Use the keyboard's opening language for a new app. */
    private fun largeKeysAcross(): Int {
        val code = appLanguages.startLanguage(typing.startLanguage, typing.fixedLanguage, null, languages.flatMap { page -> page.all.map { it.id } })
            ?: ctx.resources.configuration.locales[0].language
        val language = languages.firstOrNull { it.types(code) } ?: languages.first()
        return keysAcross.getOrPut(language.id) {
            LargeKeysLayout.keysAcross(LargeKeysLayout.reflow(language.spec, LargeKeysLayout.Arrangement.EVEN_WIDTH, digitRow = true))
        }
    }

    private val plain = ctx.column()
    private val materials = ctx.column()
    private val moods = ctx.column()
    private val photoCard = ctx.column()
    private val photoControls = ctx.column()
    private val matchButton = ctx.button(R.string.backdrop_match_button) {
        host.update(host.style.withBackdrop(host.style.backdrop))
    }

    val view: View = ctx.column {
        addView(ctx.note(R.string.backdrop_match_note))
        addView(matchButton)
        addView(plain)
        addView(ctx.section(R.string.common_materials))
        addView(materials)
        addView(ctx.section(R.string.backdrop_section_moods))
        addView(moods)
        addView(ctx.section(R.string.backdrop_section_photo))
        addView(photoCard)
        addView(photoControls)
    }

    /** The look the cards were drawn in; they are redrawn only when it changes. */
    private var drawn: KeyboardStyle? = null
    /** The photo the controls were built for (-1: none yet). */
    private var controlsFor = -1L
    private var frame: PhotoFrameView? = null
    private val sliders = LinkedHashMap<String, View>()

    init { onStyle(host.style) }

    fun onStyle(s: KeyboardStyle) {
        val d = drawn
        val keysChanged = d == null || s.shape != d.shape || s.mechanical != d.mechanical || s.skin != d.skin ||
            s.cornerRatio != d.cornerRatio || s.depthDp != d.depthDp || s.backdrop != d.backdrop || s.theme != d.theme ||
            s.rimColor != d.rimColor || s.rimFinish != d.rimFinish
        val photoChanged = d == null || s.photoZoomPct != d.photoZoomPct || s.photoXPct != d.photoXPct ||
            s.photoYPct != d.photoYPct || s.photoDimPct != d.photoDimPct || s.photoBlurPct != d.photoBlurPct ||
            s.photoTint != d.photoTint || controlsFor != BackdropPhoto.version(ctx)
        if (keysChanged) renderCards(s)
        if (keysChanged || photoChanged) renderPhotoCard(s)
        renderPhotoControls(s)
        matchButton.visibility = if (s.backdrop != Backdrop.NONE && s.theme.id != matchingId(s.backdrop)) View.VISIBLE else View.GONE
        drawn = s
    }

    private fun matchingId(b: Backdrop) = if (b == Backdrop.PHOTO) BackdropKeys.PHOTO_ID else BackdropKeys.PREFIX + b.name

    private fun renderCards(s: KeyboardStyle) {
        plain.removeAllViews()
        plain.addView(ctx.twoColumns(listOf(card(Backdrop.NONE, s))))
        materials.removeAllViews()
        materials.addView(ctx.twoColumns(Backdrop.BUILT_IN.filter { it.group == BackdropGroup.MATERIALS }.map { card(it, s) }))
        moods.removeAllViews()
        moods.addView(ctx.twoColumns(Backdrop.BUILT_IN.filter { it.group == BackdropGroup.MOODS }.map { card(it, s) }))
    }

    private fun renderPhotoCard(s: KeyboardStyle) {
        photoCard.removeAllViews()
        if (BackdropPhoto.exists(ctx)) photoCard.addView(ctx.twoColumns(listOf(card(Backdrop.PHOTO, s))))
    }

    /** The plain card shows the theme the keys get back without a background. */
    private fun plainTheme(s: KeyboardStyle): KeyboardTheme =
        if (s.theme.id.startsWith(BackdropKeys.PREFIX)) Themes.GRAPHITE else s.theme

    /** A card: the background with three keys in its matching colors on it, then its name. */
    private fun card(b: Backdrop, s: KeyboardStyle): View {
        val radius = ctx.dp(12).toFloat()
        val face = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(ctx.dp(10), ctx.dp(10), ctx.dp(10), ctx.dp(10))
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
            clipToOutline = true
        }
        when (b) {
            Backdrop.NONE -> plainTheme(s).let { t -> face.setBackgroundColor(t.deck); addKeys(face, t, s) }
            Backdrop.PHOTO -> {
                face.background = BackdropDrawable(ctx, s.copy(backdrop = b), BackdropDrawable.CARD_SIDE)
                addKeys(face, BackdropKeys.forPhoto(s.photoTint, s.photoDimPct), s)
            }
            else -> {
                face.background = BackdropDrawable(ctx, s.copy(backdrop = b), BackdropDrawable.CARD_SIDE)
                // The matching colors are worked out from the picture: off the main thread.
                BackdropRenderer.work({ BackdropKeys.forBackdrop(b) }) { t -> if (t != null && !ctx.isDestroyed) addKeys(face, t, s) }
            }
        }
        val chosen = b == s.backdrop
        return ctx.column {
            setPadding(ctx.dp(5), ctx.dp(5), ctx.dp(5), ctx.dp(5))
            background = ctx.outline(if (chosen) s.theme.accent.top or (0xFF shl 24) else OUTLINE, if (chosen) 2 else 1)
            addView(face, LinearLayout.LayoutParams(MATCH_PARENT, ctx.dp(CARD_HEIGHT_DP)))
            addView(TextView(ctx).apply {
                text = b.label(ctx)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPaddingRelative(ctx.dp(4), ctx.dp(6), 0, ctx.dp(2))
            })
            contentDescription = b.label(ctx)
            setOnClickListener { host.update(host.style.withBackdrop(b)) }
        }
    }

    /**
     * A letter, Shift and Enter in [t]'s colors and the style's key shape, drawn as the keys would be in [t]:
     * a skin still worn draws its own keys (#623).
     */
    private fun addKeys(face: LinearLayout, t: KeyboardTheme, style: KeyboardStyle) {
        val density = ctx.resources.displayMetrics.density
        val s = style.copy(theme = t).keysDrawn()
        fun key(p: KeyPalette, label: String, weight: Float) {
            face.addView(TextView(ctx).apply {
                text = label
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(p.legend)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                background = KeycapDrawable(p, s.shape, t.dark, density, KeyboardStyle.releaseMs(s.springPct),
                    t.morph, s.mechanical, s.rimColor.metal ?: t.metal, cornerRatio = s.cornerRatio, depthDp = s.depthDp, finish = s.rimFinish)
                isClickable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(0, ctx.dp(40), weight).apply { setMargins(ctx.dp(3), 0, ctx.dp(3), 0) })
        }
        key(t.function, "⇧", 1f)
        key(t.letter, "A", 1f)
        key(t.accent, "↵", 1.5f)
    }

    /** Choose or replace the photo; with one, its frame and sliders. Rebuilt only for a new photo. */
    private fun renderPhotoControls(s: KeyboardStyle) {
        val version = BackdropPhoto.version(ctx)
        if (version == controlsFor) {
            // Key height, gaps and case change the keyboard's shape: the frame follows them too.
            frame?.show(s.photoZoomPct, s.photoXPct, s.photoYPct, keyboardAspect(s))
            sliders[ZOOM]?.setSlider(s.photoZoomPct)
            sliders[DIM]?.setSlider(s.photoDimPct)
            sliders[BLUR]?.setSlider(s.photoBlurPct)
            return
        }
        controlsFor = version
        photoControls.removeAllViews()
        frame = null
        sliders.clear()
        if (!BackdropPhoto.exists(ctx)) {
            photoControls.addView(ctx.note(R.string.backdrop_photo_pick_note))
            photoControls.addView(ctx.button(R.string.backdrop_choose_photo) { host.pickPhoto() })
            return
        }
        val frameHolder = ctx.column()
        photoControls.addView(ctx.note(R.string.backdrop_frame_note))
        photoControls.addView(frameHolder, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val app = ctx.applicationContext
        BackdropRenderer.work({ BackdropPhoto.load(app, FRAME_PHOTO_SIDE) }) { photo ->
            if (photo == null || ctx.isDestroyed || controlsFor != version) return@work
            val st = host.style
            val v = PhotoFrameView(ctx, photo, { keyboardAspect(host.style) }, st.photoZoomPct, st.photoXPct, st.photoYPct) { z, x, y ->
                host.update(host.style.copy(photoZoomPct = z, photoXPct = x, photoYPct = y))
            }
            frame = v
            frameHolder.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
        }
        sliders[ZOOM] = releaseSlider(ctx.getString(R.string.backdrop_zoom), KeyboardStyle.PHOTO_ZOOM_RANGE, s.photoZoomPct, "%") {
            host.update(host.style.copy(photoZoomPct = it))
        }
        sliders[DIM] = releaseSlider(ctx.getString(R.string.backdrop_dim), KeyboardStyle.PHOTO_DIM_RANGE, s.photoDimPct, "%") {
            host.update(host.style.withPhotoDim(it))
        }
        sliders[BLUR] = releaseSlider(ctx.getString(R.string.backdrop_blur), KeyboardStyle.PHOTO_BLUR_RANGE, s.photoBlurPct, "%") {
            host.update(host.style.copy(photoBlurPct = it))
        }
        sliders.values.forEach { photoControls.addView(it) }
        photoControls.addView(ctx.row(
            ctx.button(R.string.backdrop_choose_another) { host.pickPhoto() },
            ctx.button(R.string.backdrop_remove_photo) { removePhoto() },
        ))
    }

    private fun removePhoto() {
        BackdropPhoto.delete(ctx)
        val s = host.style
        if (s.backdrop == Backdrop.PHOTO) host.update(s.withBackdrop(Backdrop.NONE)) else onStyle(s)
    }

    /**
     * Width over height of the area the keyboard draws the photo on (the keys, not the suggestion
     * strip), from the style as the keyboard lays itself out, so the frame matches what it crops. A short
     * screen (a phone turned sideways) gets shorter rows of keys (#263), as on the keyboard. The screen is
     * the keyboard's window ([KeyboardWindow]), not this page's: in split screen the page has half of it.
     */
    private fun keyboardAspect(s: KeyboardStyle): Float {
        val dm = ctx.resources.displayMetrics
        val window = KeyboardWindow.area(ctx)
        // The keyboard keeps room for the navigation bar under its keys, and its background covers it.
        // The display's bar, under the keyboard ([KeyboardWindow]); this page's own only where the display
        // is not known: in the top half of a split screen the page has none under it.
        val ownNav = ViewCompat.getRootWindowInsets(ctx.window.decorView)
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        // One-handed mode (#30) narrows the keys, and the background behind them, to one side; the mode is
        // the one kept for the way the screen is held (#1123).
        val mode = KeyboardModes.shown(typing.keyboardMode(ScreenTurn.of(window.widthPx, window.heightPx)), window.widthPx / dm.density)
        if (mode == KeyboardMode.SPLIT) return KeyboardSize.backdropAspect(s, window, dm.density, ownNav, split = true)
        val side = mode.side
        return if (s.largeKeysLayout && s.largeNumberRow) {
            KeyboardSize.backdropAspect(s, window, dm.density, ownNav, side, largeKeysAcross())
        } else KeyboardSize.backdropAspect(s, window, dm.density, ownNav, side)
    }

    /**
     * A slider that applies its value when the finger lifts: each value means drawing the photo
     * again, so not on every step of a drag. Built like [slider], so [setSlider] works on it.
     */
    private fun releaseSlider(label: String, range: IntRange, value: Int, unit: String, onSet: (Int) -> Unit): View {
        val caption = TextView(ctx)
        fun show(v: Int) { caption.text = "$label: $v$unit" }
        show(value)
        val slider = Slider(ctx).apply {
            valueFrom = range.first.toFloat()
            valueTo = range.last.toFloat()
            stepSize = 1f
            this.value = value.toFloat()
            var dragging = false
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(slider: Slider) { dragging = true }
                override fun onStopTrackingTouch(slider: Slider) { dragging = false; onSet(slider.value.toInt()) }
            })
            // Keys and accessibility actions move it without a touch: those apply at once.
            addOnChangeListener { _, v, fromUser -> show(v.toInt()); if (fromUser && !dragging) onSet(v.toInt()) }
        }
        return ctx.column {
            addView(caption)
            addView(slider)
        }
    }

    private companion object {
        const val CARD_HEIGHT_DP = 92
        /** The photo in the frame view: enough for a sharp picture across the screen. */
        const val FRAME_PHOTO_SIDE = 900
        const val ZOOM = "zoom"
        const val DIM = "dim"
        const val BLUR = "blur"
    }
}
