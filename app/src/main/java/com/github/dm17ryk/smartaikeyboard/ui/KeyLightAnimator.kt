package com.github.dm17ryk.smartaikeyboard.ui

import android.graphics.Rect
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import com.github.dm17ryk.smartaikeyboard.ui.theme.Backlight
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyLights
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyPalette
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeycapDrawable
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightEffect
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightPress
import com.github.dm17ryk.smartaikeyboard.ui.theme.LightingStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.PressColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.Reflections

/**
 * Runs the key lights in one pass per frame (about 30 per second): the effect under each key from
 * [KeyLights], the pressed-key color (#48) that lights a key while held and fades after release, and the
 * reflections every colored or lit key casts on its neighbours ([Reflections]). It hands each key's light
 * and reflection to its [KeycapDrawable], which redraws only when they changed; legends (letters, function-key
 * icons and labels, the space bar's) take on the light while staying readable on the face as drawn, and keep
 * the backlight and function-legend strength (#161). It runs only while the keyboard is shown and something
 * moves or fades.
 */
class KeyLightAnimator {

    private class Lit(
        val cap: KeycapDrawable,
        val onLegend: ((Int) -> Unit)?,
        val palette: KeyPalette,
        val glow: Int,
        val function: Boolean,
        /** The theme's corner-symbol color (before the backlight), how much of each wash reaches it, and who sets it; see [register]. */
        val hint: Int,
        val hintShare: FloatArray,
        val onHint: ((Int) -> Unit)?,
    ) {
        /** Center as a share of the keyboard, for the effects; -1 until laid out. */
        var x = -1f
        var y = -1f
        /** Center and size in px, for the reflections. */
        var cx = 0f
        var cy = 0f
        var w = 0f
        var h = 0f
        var down = false
        /** Kept lit while up (Shift while it is on, see [keepLit]). */
        var kept = false
        var releasedAt = 0L
        /** The legend color last handed to [onLegend]; [register] starts it at the legend the key is built with. */
        var legend = palette.legend
        /** The corner-symbol color last handed to [onHint]. */
        var hintShown = hint
        /** The corner symbol as the key is built ([builtHint]). */
        var hintBuilt = hint
        /** The last answer of [legendOf] and what it was asked for: most keys keep theirs from frame to frame (#1120). */
        var legendKnown = false
        var knownLight = 0
        var knownDown = false
        var knownLegend = 0
        val lit get() = down || kept
    }

    var effect: LightEffect = LightEffect.NONE
        private set
    /** 0..1 scale of the effect lights. */
    private var brightness = 0.8f
    /** The effect's speed in percent (#51); it changes what a frame shows, never how many are drawn. */
    private var speedPct = 100
    private var lighting = LightingStyle()
    /** The accent palette: keys drawn with it (Enter, accent Shift and Delete) cast their color. */
    private var accent: KeyPalette? = null
    /** The pressed-key color, opaque; 0 when pressed keys do not light. */
    private var pressColor = 0

    /** The color of the app being typed in, for [LightingStyle.pressFrom] APP; null when it has none. */
    var appColor: Int? = null
        set(value) {
            if (field == value) return
            field = value
            resolvePress()
            start()
        }

    private var root: View? = null
    private val keys = ArrayList<Lit>()
    private var hasGlow = false
    private val presses = ArrayList<LightPress>()
    private var running = false
    private var lastFrameMs = 0L
    private var frames = 0
    private var laidOutW = 0
    private var laidOutH = 0

    private var map: Reflections.Map? = null
    private var emit = IntArray(0)
    private var shine = IntArray(0)
    private val scratch = FloatArray(16)

    private val frame = Choreographer.FrameCallback { tick() }

    /** Starts over for a freshly built keyboard in [root]. */
    fun reset(root: View) {
        stop()
        clearLights()
        this.root = root
        keys.clear()
        presses.clear()
        hasGlow = false
        map = null
        laidOutW = 0; laidOutH = 0
    }

    /** Takes the effect, brightness and #48 / #161 settings of [style]; call before registering keys. */
    fun setUp(style: KeyboardStyle) {
        effect = style.lights
        brightness = style.lightPct / 100f
        speedPct = style.lightSpeedPct
        lighting = style.lighting
        // What the keys were told with the settings before does not hold any more.
        for (k in keys) { k.legendKnown = false; k.hintBuilt = builtHint(k) }
        accent = style.theme.accent
        resolvePress()
    }

    private fun resolvePress() {
        val l = lighting
        pressColor = if (l.pressColor) PressColors.choose(l.pressFrom, l.pressSwatch, accent?.top ?: WHITE, appColor) else 0
    }

    /**
     * Adds a key. [palette] holds the theme's own legend; [onLegend], if given, gets the legend color whenever
     * the light changes it (a label's text color, an icon's tint). A [function] key's legend keeps the
     * function-legend strength. [onHint], if given, does the same for the key's corner symbol, whose theme
     * color is [hint], against the reflections that reach it: [hintShare] holds, per side (left, top, right,
     * bottom), the share of that side's wash at the symbol ([KeycapDrawable.washShares]); the caller keeps it
     * up to date as the symbol is laid out, and all zero means no reflection reaches it.
     */
    fun register(
        cap: KeycapDrawable,
        palette: KeyPalette,
        function: Boolean = false,
        onLegend: ((Int) -> Unit)? = null,
        hint: Int = 0,
        hintShare: FloatArray = FloatArray(4),
        onHint: ((Int) -> Unit)? = null,
    ) {
        val glow = if (palette == accent) Reflections.surfaceGlow(palette.top) else 0
        val lit = Lit(cap, onLegend, palette, glow, function, hint, hintShare, onHint)
        lit.legend = legendOf(lit, 0)
        lit.hintBuilt = builtHint(lit)
        lit.hintShown = lit.hintBuilt
        if (glow != 0) hasGlow = true
        keys += lit
        cap.onLightPress = { down -> pressed(lit, down) }
    }

    /** Keeps the key drawn by [cap] lit while [on] (Shift while it is on), when the user asked for it. */
    fun keepLit(cap: KeycapDrawable, on: Boolean) {
        val lit = keys.firstOrNull { it.cap === cap } ?: return
        val keep = PressColors.keepsShiftLit(lighting.keepShiftLit, on)
        if (lit.kept == keep) return
        lit.kept = keep
        if (!keep) lit.releasedAt = SystemClock.uptimeMillis()
        if (pressColor != 0) redrawSoon()
    }

    private fun pressed(lit: Lit, down: Boolean) {
        val now = SystemClock.uptimeMillis()
        lit.down = down
        if (!down) lit.releasedAt = now
        if (down && effect.reactive) {
            locate()
            if (lit.x >= 0f) presses += LightPress(lit.x, lit.y, now)
        }
        // Any light: the press darkens the lit face, so the legend's contrast is worked out again.
        if (active()) redrawSoon()
    }

    /** Draws on the next frame (a press should show at once) and keeps going while anything fades. */
    private fun redrawSoon() {
        lastFrameMs = 0L
        start()
    }

    /** Whether anything lights at all: an effect, the pressed-key color, or reflections from a colored key. */
    private fun active() = effect != LightEffect.NONE || pressColor != 0 || (lighting.reflectionStrength > 0f && hasGlow)

    /** Begins drawing; call after the keys are laid out or when the keyboard is shown again. */
    fun start() {
        if (!active()) { clearLights(); return }
        if (running || root == null) return
        running = true
        lastFrameMs = 0L
        frames = 0
        Choreographer.getInstance().postFrameCallback(frame)
    }

    fun stop() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(frame)
    }

    private fun tick() {
        if (!running) return
        val r = root
        if (r == null || !r.isShown) { running = false; return }
        val now = SystemClock.uptimeMillis()
        if (now - lastFrameMs >= FRAME_MS) {
            lastFrameMs = now
            draw(now)
        }
        // Layout may not be done on the first frames: keep going until every key has a place.
        val unplaced = ++frames < PLACE_FRAMES && anyUnplaced()
        val keepGoing = unplaced || effect.animated || (effect.reactive && KeyLights.anyAlive(presses, now)) || anyFading(now)
        if (keepGoing) {
            Choreographer.getInstance().postFrameCallback(frame)
        } else {
            running = false
            presses.clear()
            draw(now) // settles the last fade at its end
        }
    }

    private fun draw(now: Long) {
        locate()
        for (i in presses.lastIndex downTo 0) if (now - presses[i].atMs > KeyLights.PRESS_LIFE_MS) presses.removeAt(i)
        val n = keys.size
        if (emit.size < n) { emit = IntArray(n); shine = IntArray(4 * n) }
        for (i in 0 until n) {
            val k = keys[i]
            if (k.x < 0f) { emit[i] = 0; continue }
            val fx = if (effect == LightEffect.NONE) 0 else KeyLights.scaled(KeyLights.light(effect, k.x, k.y, now, presses, speedPct), brightness)
            val press = if (pressColor == 0) 0 else KeyLights.scaled(pressColor, PressColors.level(k.lit, k.releasedAt, now))
            val light = KeyLights.combine(fx, press)
            k.cap.light = light
            k.onLegend?.let { set ->
                // Lit first, backlight and strength last: a light cannot undo a dimmed legend.
                val c = legendOf(k, light)
                if (c != k.legend) { k.legend = c; set(c) }
            }
            emit[i] = KeyLights.combine(k.glow, light)
        }
        val m = map
        val strength = lighting.reflectionStrength
        if (strength > 0f && m != null && m.count == n) {
            Reflections.shine(m, emit, strength, shine, scratch)
            for (i in 0 until n) {
                val k = keys[i]
                k.cap.setReflection(shine, 4 * i)
                k.onHint?.let { set ->
                    // The wash is strongest at the edges, near the corner symbol: keep it readable where it sits.
                    // With no wash on the key it is the hint the key is built with.
                    val washed = (shine[4 * i] or shine[4 * i + 1] or shine[4 * i + 2] or shine[4 * i + 3]) != 0
                    val c = if (!washed) k.hintBuilt
                        else KeyLights.reflectedHint(k.palette, k.hint, lighting.backlightPct, k.down, shine, 4 * i, k.hintShare)
                    if (c != k.hintShown) { k.hintShown = c; set(c) }
                }
            }
        }
    }

    private fun anyUnplaced(): Boolean {
        for (i in keys.indices) if (keys[i].x < 0f) return true
        return false
    }

    private fun anyFading(now: Long): Boolean {
        if (pressColor == 0) return false
        for (i in keys.indices) {
            val k = keys[i]
            if (PressColors.fading(k.lit, k.releasedAt, now)) return true
        }
        return false
    }

    /** Finds each key's place on the keyboard, again whenever the keyboard is resized. */
    private fun locate() {
        val r = root ?: return
        if (r.width == 0 || r.height == 0) return
        if (r.width == laidOutW && r.height == laidOutH && !anyUnplaced()) return
        laidOutW = r.width; laidOutH = r.height
        val group = r as? ViewGroup ?: return
        val rect = Rect()
        for (k in keys) {
            val v = k.cap.callback as? View ?: continue
            if (v.width == 0 || !inside(v, group)) continue
            // The layout place, without translation or scale: the entrance (#49) may still be dropping the
            // caps in, and these places are kept until the keyboard is rebuilt or resized.
            rect.set(0, 0, v.width, v.height)
            group.offsetDescendantRectToMyCoords(v, rect)
            k.cx = rect.exactCenterX()
            k.cy = rect.exactCenterY()
            k.w = v.width.toFloat()
            k.h = v.height.toFloat()
            k.x = (k.cx / r.width).coerceIn(0f, 1f)
            k.y = (k.cy / r.height).coerceIn(0f, 1f)
        }
        buildMap()
    }

    /** Whether [v] is still in [root] (a key of a replaced layout is not). */
    private fun inside(v: View, root: ViewGroup): Boolean {
        var p = v.parent
        while (p != null) {
            if (p === root) return true
            p = p.parent
        }
        return false
    }

    /** Which keys light which (see [Reflections.map]); rebuilt only when the layout changes. */
    private fun buildMap() {
        if (lighting.reflectionStrength <= 0f) { map = null; return }
        val n = keys.size
        val cx = FloatArray(n); val cy = FloatArray(n); val w = FloatArray(n); val h = FloatArray(n)
        var unit = Float.MAX_VALUE
        for (i in 0 until n) {
            val k = keys[i]
            if (k.x < 0f) continue
            cx[i] = k.cx; cy[i] = k.cy; w[i] = k.w; h[i] = k.h
            if (k.h > 0f && k.h < unit) unit = k.h
        }
        map = if (unit == Float.MAX_VALUE) null else Reflections.map(cx, cy, w, h, n, unit)
    }

    private fun clearLights() {
        for (k in keys) {
            k.cap.light = 0
            k.cap.clearReflection()
            k.legend = legendOf(k, 0)
            k.onLegend?.invoke(k.legend)
            k.hintShown = builtHint(k)
            k.onHint?.invoke(k.hintShown)
        }
    }

    /** The corner symbol of [k] as the key is built: the theme's hint with the backlight (#161). */
    private fun builtHint(k: Lit) = Backlight.legend(k.palette.top, k.hint, lighting.backlightPct)

    /** The legend of [k] under [light], readable on its face as drawn (pressed or not), with the #161 settings. */
    private fun legendOf(k: Lit, light: Int): Int {
        if (k.legendKnown && k.knownLight == light && k.knownDown == k.down) return k.knownLegend
        val strength = if (k.function) lighting.functionLegendPct else FULL
        val legend = KeyLights.backlitLegend(k.palette, light, lighting.backlightPct, k.down, strength)
        k.knownLegend = legend; k.knownLight = light; k.knownDown = k.down; k.legendKnown = true
        return legend
    }

    private companion object {
        const val FRAME_MS = 33L
        /** Frames to wait for layout before giving up on keys that never get a size. */
        const val PLACE_FRAMES = 60
        const val WHITE = 0xFFFFFFFF.toInt()
        /** Letter legends are never weakened (see [Backlight.weaken]). */
        const val FULL = 100
    }
}
