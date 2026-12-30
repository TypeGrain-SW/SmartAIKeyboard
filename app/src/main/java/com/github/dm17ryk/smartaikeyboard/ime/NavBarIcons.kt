package com.github.dm17ryk.smartaikeyboard.ime

import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import androidx.core.view.WindowCompat
import com.github.dm17ryk.smartaikeyboard.ui.theme.BackdropKeys
import com.github.dm17ryk.smartaikeyboard.ui.theme.PicturedGround
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.KeyBedDrawable
import kotlin.math.ln

/**
 * The system's icons on the navigation bar under the keyboard (the hide arrow, the keyboard switcher), dark
 * or light by the color drawn under them (#1084). Android's own theme for keyboards, which the window has (a
 * service takes no theme from the manifest), leaves them white on every skin.
 *
 * Follows [area], the view that has the keys or a panel and reaches down behind the bar. Before each frame it
 * looks whether what is drawn there is still the same, so a new skin, a background picture that was ready
 * later and a new height all count, whoever changed them; the color is worked out only when something did.
 */
class NavBarIcons private constructor(
    private val window: Window,
    private val area: View,
    private val deck: () -> Int,
    private val insetPx: () -> Int,
) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {

    /** All that decides the color under the icons. */
    private data class Seen(
        val background: Drawable?, val picture: Bitmap?, val deck: Int, val bar: Int, val w: Int, val h: Int, val inset: Int,
        val left: Int, val windowWidth: Int,
    )

    private val place = IntArray(2)

    private var seen: Seen? = null
    private var observer: ViewTreeObserver? = null

    override fun onViewAttachedToWindow(v: View) {
        observer = v.viewTreeObserver.also { it.addOnPreDrawListener(this) }
    }

    /** The input view was built anew: the window lives on, and only the new view may decide. */
    override fun onViewDetachedFromWindow(v: View) {
        observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
        observer = null
        seen = null
    }

    override fun onPreDraw(): Boolean {
        val w = area.width
        val h = area.height
        if (w <= 0 || h <= 0) return true
        val background = area.background
        // As the view itself does right before it draws: a picture is chosen by its size.
        if (background != null && (background.bounds.width() != w || background.bounds.height() != h)) background.setBounds(0, 0, w, h)
        val ground = background?.let(::groundOf)
        @Suppress("DEPRECATION") // Transparent where Android draws the app edge to edge; older versions paint this color.
        val bar = window.navigationBarColor
        area.getLocationInWindow(place)
        val now = Seen(background, (ground as? PicturedGround)?.picture, deck(), bar, w, h, insetPx(), place[0], area.rootView.width)
        if (now == seen) return true
        seen = now
        val drawn = edgeColor(ground, now.picture, now.deck, now.inset.toFloat() / h)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars =
            darkIconsOn(grounds(now.left, now.left + w, now.windowWidth, drawn, now.deck).map { underIcons(bar, it) })
        return true
    }

    companion object {
        private const val BLACK = 0xFF000000.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        /** Android's dark icons are black at this strength (its DARK_MODE_ICON_COLOR_SINGLE_TONE), the light ones plain white. */
        private const val DARK_ICON_ALPHA = 0.6f
        /** At most so many pixels of a picture are looked at, across and down. */
        private const val SAMPLES_ACROSS = 64
        private const val SAMPLES_DOWN = 12

        /** Lets the icons of [window] follow what [area] draws; [deck] is the skin's plain color, [insetPx] the bar's height. */
        fun follow(window: Window, area: View, deck: () -> Int, insetPx: () -> Int) {
            // Android would lay a white or black veil over the skin behind a bar with three buttons.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
            val icons = NavBarIcons(window, area, deck, insetPx)
            area.addOnAttachStateChangeListener(icons)
            if (area.isAttachedToWindow) icons.onViewAttachedToWindow(area)
        }

        /** Where the icons are, as shares of the window's width: the hide arrow, the buttons between, the keyboard switcher. */
        private val ICONS_AT = floatArrayOf(0.15f, 0.5f, 0.85f)

        /**
         * The color at each icon's place in a window [width] wide: [drawn] over the keys' area, from [left] to
         * [right], and the plain [deck] beside it, in one-handed mode and on a wide screen.
         */
        fun grounds(left: Int, right: Int, width: Int, drawn: Int, deck: Int): List<Int> =
            ICONS_AT.map { if (it * width >= left && it * width < right) drawn else deck }

        /** Whether the dark icons read better on [ground] than the white ones. */
        fun darkIconsOn(ground: Int): Boolean = darkIconsOn(listOf(ground))

        /** The same for icons on several [grounds]: they all get one color, the one that reads better over all of them. */
        fun darkIconsOn(grounds: List<Int>): Boolean = grounds.sumOf {
            ln(ThemeColors.contrast(ThemeColors.mix(it, BLACK, DARK_ICON_ALPHA), it)) - ln(ThemeColors.contrast(WHITE, it))
        } > 0

        /** The color under the icons: the system's own [bar] color, as far as it covers what the keyboard [drawn] there. */
        fun underIcons(bar: Int, drawn: Int): Int = ThemeColors.mix(drawn, bar, (bar ushr 24) / 255f)

        /** The mean color of the lowest [share] (0..1) of [picture]. */
        fun lowerEdge(picture: Bitmap, share: Float): Int {
            val rows = (picture.height * share).toInt().coerceIn(1, picture.height)
            val down = minOf(rows, SAMPLES_DOWN)
            val across = minOf(picture.width, SAMPLES_ACROSS)
            val top = picture.height - rows
            return BackdropKeys.Range.of(
                IntArray(down * across) { i ->
                    picture.getPixel((i % across) * picture.width / across, top + (i / across) * rows / down)
                },
            ).mean
        }

        /** What is drawn behind the keys, without the layers that leave its lower edge as it is (key beds, the entrance). */
        private tailrec fun groundOf(d: Drawable): Drawable = when {
            d is KeyBedDrawable -> groundOf(d.deck)
            d is LayerDrawable && d.numberOfLayers > 0 -> groundOf(d.getDrawable(0))
            else -> d
        }

        /** The lower edge of [ground]; a case ends above the bar and leaves the plain [deck] there (#323). */
        private fun edgeColor(ground: Drawable?, picture: Bitmap?, deck: Int, share: Float): Int = when {
            picture != null -> lowerEdge(picture, share)
            ground is PicturedGround -> ground.plainEdge
            ground is ColorDrawable && ground.color ushr 24 == 0xFF -> ground.color
            else -> deck
        }
    }
}
