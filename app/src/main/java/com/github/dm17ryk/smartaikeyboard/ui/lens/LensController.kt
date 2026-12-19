package com.github.dm17ryk.smartaikeyboard.ui.lens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.ui.GapFrame

/**
 * A key the lens can pick (#401): its [view] (the keycap), what a screen reader says for it ([label]),
 * whether it types a character ([character]: its width sets the lens's), and what a tap on it does ([type]).
 */
class LensTarget(val view: View, val character: Boolean, val label: () -> String, val type: () -> Unit)

/**
 * The lens key (#401): held, a lens opens over the keys; the finger steers it ([LensMotion]); lifted, the
 * key under it is typed as a tap would type it, with its press sound and vibration, unless the lift
 * cancels ([LensGesture]). The key under the lens changing gives a light tick and is read out by a screen
 * reader. The keys come from the keyboard view each time the lens opens.
 */
class LensController(
    /** The keys' container: the lens is drawn in its overlay. */
    private val container: () -> ViewGroup?,
    /** Every key the lens can pick on the page shown. */
    private val targets: () -> List<LensTarget>,
    /** How long the lens key is held before the lens opens, in ms. */
    private val holdMs: () -> Long,
    /** The color behind the keys. */
    private val deck: () -> Int,
    /** A light tick: the key under the lens changed. */
    private val tick: () -> Unit,
    /** A firmer one: the lens opened. */
    private val opened: (View) -> Unit,
    /** What the screen reader says when the finger is back on the lens key, where lifting cancels. */
    private val cancelLabel: () -> String,
    private val size: LensSize = LensSize(),
) {
    /** The lens while it is open. */
    private class Open(
        val session: LensSession,
        val targets: List<LensTarget>,
        val faces: List<LensRect>,
        val drawable: LensDrawable,
        val keys: Bitmap,
        val host: ViewGroup,
        val lensW: Float,
        val lensH: Float,
        val area: LensRect,
        /** Where the lens fits with its rim: [area] inset by half the rim. */
        val lensArea: LensRect,
        val openedAt: Long,
    ) {
        var lastFrame = openedAt
    }

    private var open: Open? = null

    /** Where the finger went down on the lens key, on the screen, and where it is now. */
    private var downX = 0f
    private var downY = 0f
    private var rawX = 0f
    private var rawY = 0f
    private var lensKey: View? = null

    /** Whether this hold lasted the long-press time: a lift then is no tap, even when no lens could open. */
    private var held = false

    private val opener = Runnable {
        held = true
        lensKey?.let(::openLens)
    }
    private val frame = object : Runnable {
        override fun run() = onFrame()
    }

    /** Whether the lens is open. */
    val isOpen: Boolean get() = open != null

    /**
     * The touches of the lens key, or of another view held as one: the Lens tool's button on the toolbar
     * (#401), outside the keys. A lift on [key] before the long-press time is a tap: [tap] runs (the lens
     * key has none).
     */
    fun onTouch(key: View, ev: MotionEvent, tap: (() -> Unit)? = null): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                close()
                lensKey = key
                held = false
                downX = ev.rawX; downY = ev.rawY; rawX = ev.rawX; rawY = ev.rawY
                key.isPressed = true
                key.postDelayed(opener, holdMs())
            }
            MotionEvent.ACTION_MOVE -> {
                rawX = ev.rawX; rawY = ev.rawY
            }
            MotionEvent.ACTION_UP -> {
                rawX = ev.rawX; rawY = ev.rawY
                key.removeCallbacks(opener)
                key.isPressed = false
                if (!held && open == null) {
                    if (ev.x >= 0 && ev.y >= 0 && ev.x < key.width && ev.y < key.height) tap?.invoke()
                } else {
                    lift()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                key.removeCallbacks(opener)
                key.isPressed = false
                close()
            }
        }
        return true
    }

    /**
     * Opens the lens with its centre on [target]'s key, still, for the screenshot tests; false when the keys
     * are not laid out or the key is not found.
     */
    fun showOver(target: (LensTarget) -> Boolean, lensKeyView: View): Boolean {
        lensKey = lensKeyView
        val host = container() ?: return false
        val all = targets()
        val i = all.indexOfFirst(target)
        if (i < 0) return false
        val start = rectIn(host, cellOf(all[i].view)).centre
        val at = IntArray(2).also(host::getLocationOnScreen)
        downX = at[0] + start.x; downY = at[1] + start.y
        rawX = downX; rawY = downY
        return openLens(lensKeyView, start, frames = false)
    }

    /** Closes the lens without typing (the keys are built again, or the keyboard is hidden). */
    fun close() {
        lensKey?.removeCallbacks(opener)
        val o = open ?: return
        open = null
        o.host.removeCallbacks(frame)
        o.host.overlay.remove(o.drawable)
        o.keys.recycle()
    }

    private fun openLens(key: View): Boolean = openLens(key, null, frames = true)

    private fun openLens(key: View, startAt: LensPoint?, frames: Boolean): Boolean {
        val host = container() ?: return false
        if (host.width <= 0 || host.height <= 0) return false
        val all = targets().filter { it.view.isAttachedToWindow && it.view.width > 0 }
        if (all.isEmpty()) return false
        // Picked by its cell (the key with half the gaps around it: the frames tile the rows); drawn by its face.
        val cells = all.map { rectIn(host, cellOf(it.view)) }
        val faces = all.map { rectIn(host, it.view) }
        val chars = all.indices.filter { all[it].character }
        val pitch = LensGeometry.median(chars.map { cells[it].width }, cells.first().width)
        val rowPitch = LensGeometry.median(chars.map { cells[it].height }, cells.first().height)
        val area = LensRect(0f, 0f, host.width.toFloat(), host.height.toFloat())
        val (w, h) = LensGeometry.size(size, pitch, rowPitch, area)
        // It starts over the middle of the character keys: no key is far.
        val middle = chars.map { cells[it] }.reduceOrNull { a, b -> a.union(b) }?.centre ?: area.centre
        val keyCell = rectIn(host, cellOf(key))
        val density = host.resources.displayMetrics.density
        // A key held from the toolbar (#401) is outside the keys: lifting on it, or between it and the
        // keys, counts as on the keyboard, as a lift on the lens key does.
        val keyboard = area.union(keyCell)
        val session = LensSession(cells, LensGesture(keyCell, keyboard), JoystickMotion.forKeys(density, pitch), startAt ?: middle)

        // A picture of the keys as they are now, enlarged in the lens.
        val keys = Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888)
        host.draw(Canvas(keys))
        val drawable = LensDrawable(keys, size.zoom, density, deck()).apply { setBounds(0, 0, host.width, host.height) }
        val now = SystemClock.uptimeMillis()
        val rim = LensDrawable.RIM_OUTER_DP * density / 2f
        val lensArea = LensRect(area.left + rim, area.top + rim, area.right - rim, area.bottom - rim)
        val o = Open(session, all, faces, drawable, keys, host, w, h, area, lensArea, now)
        open = o
        // The lens key comes up: the lift types the key under the lens, with that key's own press.
        key.isPressed = false
        host.overlay.add(drawable)
        show(o)
        if (frames) {
            opened(key)
            announce(o)
            host.postDelayed(frame, FRAME_MS)
        }
        return true
    }

    private fun onFrame() {
        val o = open ?: return
        val now = SystemClock.uptimeMillis()
        val dt = now - o.lastFrame
        o.lastFrame = now
        val wasHome = o.session.home
        val changed = o.session.step(finger(o), rawX - downX, rawY - downY, dt)
        if (changed) {
            tick()
            announce(o)
        }
        if (o.session.home && !wasHome) say(o.host, cancelLabel())
        show(o)
        o.host.postDelayed(frame, FRAME_MS)
    }

    /** The finger left the lens key's gesture: types the key under the lens unless that cancels. */
    private fun lift() {
        val o = open ?: return
        val (outcome, picked) = o.session.release(finger(o))
        val heldMs = SystemClock.uptimeMillis() - o.openedAt
        val changes = o.session.changes
        close()
        DebugLog.event("lens", "outcome" to outcome.id, "ms" to heldMs, "moves" to changes)
        val target = picked?.let { o.targets.getOrNull(it) } ?: return
        // The key's own press and release: its sound and vibration, as a tap.
        target.view.isPressed = true
        target.view.isPressed = false
        target.type()
    }

    /** The finger now, in the container's px. */
    private fun finger(o: Open): LensPoint {
        val at = IntArray(2).also(o.host::getLocationOnScreen)
        return LensPoint(rawX - at[0], rawY - at[1])
    }

    private fun show(o: Open) {
        val s = o.session
        o.drawable.focus = LensGeometry.source(s.focus, o.lensW, o.lensH, size.zoom, o.area)
        o.drawable.frame = LensGeometry.frame(s.focus, o.lensW, o.lensH, o.lensArea)
        o.drawable.selected = o.faces.getOrNull(s.selected)
        o.drawable.home = s.home
        o.drawable.invalidateSelf()
    }

    /** The screen reader says the key under the lens. */
    private fun announce(o: Open) {
        o.targets.getOrNull(o.session.selected)?.let { say(o.host, it.label()) }
    }

    /** Still the way to speak from a keyboard's window, which has no pane title or live region of its own to change. */
    @Suppress("DEPRECATION")
    private fun say(view: View, text: String) {
        val a11y = view.context.getSystemService(AccessibilityManager::class.java)
        if (a11y?.isEnabled == true && text.isNotEmpty()) view.announceForAccessibility(text)
    }

    private val rect = Rect()

    /**
     * The cell of [key]: the [GapFrame] around it, the key with half the gaps at each side (the frames
     * tile the rows), or the key itself outside one.
     */
    private fun cellOf(key: View): View {
        var v: View = key
        while (v !is GapFrame) v = v.parent as? View ?: return key
        return v
    }

    /** Where [view] is in [host], in px; a view outside [host] (the toolbar's Lens button, #401) by their places on the screen. */
    private fun rectIn(host: ViewGroup, view: View): LensRect {
        if (!isInside(host, view)) {
            val h = IntArray(2).also(host::getLocationOnScreen)
            val v = IntArray(2).also(view::getLocationOnScreen)
            val left = (v[0] - h[0]).toFloat()
            val top = (v[1] - h[1]).toFloat()
            return LensRect(left, top, left + view.width, top + view.height)
        }
        rect.set(0, 0, view.width, view.height)
        host.offsetDescendantRectToMyCoords(view, rect)
        return LensRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
    }

    /** Whether [view] is [host] or one of its descendants. */
    private fun isInside(host: ViewGroup, view: View): Boolean {
        var v: View? = view
        while (v != null) {
            if (v === host) return true
            v = v.parent as? View
        }
        return false
    }

    private companion object {
        /**
         * The lens moves a step about 60 times a second. A plain delay, not the next vsync: the step uses
         * the time since the last one, so the pace does not matter, and a delay always lets time pass.
         */
        const val FRAME_MS = 16L
    }
}
