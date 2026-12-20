package com.github.dm17ryk.smartaikeyboard.ui.lens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.ui.GapFrame

/**
 * A key the lens can pick (#401): its [view] (the keycap), its [label] (what it types, or its name), the
 * name a voice says for it as a string resource ([nameRes], 0 when [label] is the name), whether it types a
 * character ([character]: its width sets the lens's), its extra characters as its long press offers them
 * now ([extras], empty for none), how one of them is typed ([typeExtra], by its index) and what a tap on
 * it does ([type]).
 */
class LensTarget(
    val view: View,
    val character: Boolean,
    val label: () -> String,
    val nameRes: Int = 0,
    val extras: () -> List<String> = { emptyList() },
    val typeExtra: (Int) -> Unit = {},
    val type: () -> Unit,
)

/**
 * Lens mode (#401): while it is on, a touch on the keys moves a focus instead of typing at once. The focus
 * is the key under the finger, one to one; a lens above the finger ([offsetPx], to the side near the top)
 * shows that part of the keys enlarged with the key in focus outlined. Lifting types the key in focus as
 * its tap, with its press sound and vibration. Holding on a key for the long-press time opens its extra
 * characters, picked the same way; lifting outside them cancels. No gestures: every movement only moves
 * the focus. A focus that changes gives a light tick and, with speech on, is said aloud ([voice]).
 * The keys come from the keyboard view each time a finger goes down.
 */
class LensController(
    /** The keys' container: the lens is drawn in its overlay. */
    private val container: () -> ViewGroup?,
    /** Every key the lens can pick on the page shown. */
    private val targets: () -> List<LensTarget>,
    /** How long a key is held before its extra characters open, in ms. */
    private val holdMs: () -> Long,
    /** How far above the finger the lens's bottom edge is, in px. */
    private val offsetPx: () -> Float,
    /** The color behind the keys. */
    private val deck: () -> Int,
    /** The extra characters' colors and size, as the long-press popup's. */
    private val extrasLook: () -> LensExtrasLook,
    /** A light tick: the focus changed. */
    private val tick: () -> Unit,
    /** The long-press feedback: the extra characters opened over [View]. */
    private val longPressed: (View) -> Unit,
    /** What says the focus aloud, or null with speech off. */
    private val voice: () -> LensVoice?,
    private val size: LensSize = LensSize(),
) {
    /** The lens while a finger is down. */
    private class Open(
        val session: LensSession,
        /** The view whose touches these are: other fingers are ignored meanwhile. */
        val source: View?,
        /** The finger that opened the lens: only its moves and its lift count, also within [source]. */
        val pointer: Int,
        val host: ViewGroup,
        val targets: List<LensTarget>,
        val faces: List<LensRect>,
        val drawable: LensDrawable,
        val area: LensRect,
        /** Where the lens fits with its rim: [area] inset by half the rim. */
        val lensArea: LensRect,
        val lensW: Float,
        val lensH: Float,
        val density: Float,
        val openedAt: Long,
    ) {
        var extras: LensExtrasDrawable? = null
        var extraOptions: List<String> = emptyList()
    }

    private var open: Open? = null

    /**
     * The frame whose touch the lens took, until that touch ends: when the lens's finger lifts while another
     * finger stays down on the same frame, the rest of the touch is swallowed, not left to the key.
     */
    private var owner: View? = null

    /** The picture of the keys, kept from one touch to the next while the keys' size stays. */
    private var picture: Bitmap? = null

    private val holder = Runnable { hold() }

    /** Whether a finger is down in lens mode, the lens shown. */
    val isOpen: Boolean get() = open != null

    /** Where the lens is drawn now, in the keys' container's px; null while it is closed. For the tests. */
    val frame: LensRect? get() = open?.drawable?.frame

    /** The label of the key in focus, or null. For the tests. */
    val focusedLabel: String? get() = open?.let { o -> o.targets.getOrNull(o.session.focused)?.label?.invoke() }

    /** Whether the extra characters are open, and the one in focus (else null). For the tests. */
    val extrasOpen: Boolean get() = open?.extras != null
    val focusedExtra: String? get() = open?.let { o -> o.extraOptions.getOrNull(o.session.extraFocused) }

    /** The extra characters' cells, in the keys' container's px; empty while none are open. For the tests. */
    val extraCells: List<LensRect> get() = open?.session?.extras?.cells.orEmpty()

    /**
     * A touch on the keys in lens mode, from [source] (the key's frame). True when lens mode took it: a
     * finger down starts the lens; its moves, its lift and any other finger while it is down are the lens's.
     * Only the finger that went down first counts, also when a second one lands on the same key (the space
     * bar): its moves move the focus, and its own lift types or cancels. A touch that began before lens mode
     * (no lens open) is left to the key.
     */
    fun onTouch(source: View, ev: MotionEvent): Boolean {
        val o = open
        // Another finger while one is down: ignored (its own frame sees it as a finger down).
        if (o != null && source !== o.source && o.source?.isAttachedToWindow == true) return true
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            close()
            owner = null
            val started = start(source, local(ev.rawX, ev.rawY) ?: return false, ev.getPointerId(0))
            if (started) owner = source
            return started
        }
        if (o == null || source !== o.source) {
            // The rest of a touch whose lens has ended, its finger lifted while another stayed down: swallowed.
            if (source !== owner) return false
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) owner = null
            return true
        }
        val index = ev.findPointerIndex(o.pointer)
        // A lift the system cancelled (a palm rejected, Android 13+) types nothing.
        val cancelled = (ev.flags and FLAG_CANCELED) != 0
        when (action) {
            MotionEvent.ACTION_MOVE -> if (index >= 0) pointAt(ev, index)?.let(::move)
            MotionEvent.ACTION_POINTER_UP -> if (ev.actionIndex == index) {
                if (cancelled) close() else pointAt(ev, index)?.let(::lift) ?: close()
            }
            MotionEvent.ACTION_UP -> {
                owner = null
                if (index >= 0 && !cancelled) pointAt(ev, index)?.let(::lift) ?: close() else close()
            }
            MotionEvent.ACTION_CANCEL -> {
                owner = null
                close()
            }
        }
        return true
    }

    /** Where [ev]'s pointer at [index] is, in the keys' container's px (raw coordinates of any pointer). */
    private fun pointAt(ev: MotionEvent, index: Int): LensPoint? =
        local(ev.rawX - ev.x + ev.getX(index), ev.rawY - ev.y + ev.getY(index))

    /**
     * Shows the lens with the finger on [target]'s key, still, for the screenshot tests; with [extra] at 0 or
     * more, the key's extra characters open and the finger on that one. False when the keys are not laid
     * out, the key is not found, or it has no such extra character.
     */
    fun showAt(target: (LensTarget) -> Boolean, extra: Int = -1): Boolean {
        close()
        val host = container() ?: return false
        val key = targets().firstOrNull(target) ?: return false
        if (!start(null, rectIn(host, cellOf(key.view)).centre, pointer = 0, timed = false)) return false
        if (extra < 0) return true
        val o = open ?: return false
        openExtras(o)
        val cell = o.session.extras?.cells?.getOrNull(extra) ?: return false.also { close() }
        move(cell.centre)
        return true
    }

    /** Hides the lens without typing (the keys are built again, or the keyboard is hidden). */
    fun close() {
        val o = open ?: return
        open = null
        o.host.removeCallbacks(holder)
        o.host.overlay.remove(o.drawable)
        o.extras?.let(o.host.overlay::remove)
    }

    /** Closes the lens and lets go of the keys' picture (the keys are taken away). */
    fun release() {
        close()
        picture?.recycle()
        picture = null
    }

    private fun start(source: View?, at: LensPoint, pointer: Int, timed: Boolean = true): Boolean {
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
        val density = host.resources.displayMetrics.density
        val drawable = LensDrawable(snapshot(host), size.zoom, density, deck()).apply { setBounds(0, 0, host.width, host.height) }
        val rim = LensDrawable.RIM_OUTER_DP * density / 2f
        val lensArea = LensRect(area.left + rim, area.top + rim, area.right - rim, area.bottom - rim)
        // Lifting outside the key rows cancels; the room below them (a keyboard taller than its keys) is not keys.
        val rows = LensRect(cells.minOf { it.left }, cells.minOf { it.top }, cells.maxOf { it.right }, cells.maxOf { it.bottom })
        val session = LensSession(cells, rows, at)
        val o = Open(
            session, source, pointer, host, all, faces, drawable, area, lensArea, w, h,
            density = density, openedAt = SystemClock.uptimeMillis(),
        )
        open = o
        host.overlay.add(drawable)
        show(o)
        if (timed) {
            focusChanged(o)
            host.postDelayed(holder, holdMs())
        }
        return true
    }

    private fun move(p: LensPoint) {
        val o = open ?: return
        when (o.session.move(p)) {
            LensChange.KEY -> {
                focusChanged(o)
                // The hold is on the key in focus: a new key starts it again.
                o.host.removeCallbacks(holder)
                o.host.postDelayed(holder, holdMs())
            }
            LensChange.EXTRA -> o.extraOptions.getOrNull(o.session.extraFocused)?.let { text ->
                tick()
                voice()?.extraFocused(text)
            }
            LensChange.NONE -> Unit
        }
        show(o)
    }

    /** The hold lasted the long-press time on the key in focus: its extra characters open, if it has any. */
    private fun hold() {
        val o = open ?: return
        if (o.session.extras != null || o.session.outside) return
        openExtras(o)
        if (o.extras == null) return
        o.targets.getOrNull(o.session.focused)?.view?.let(longPressed)
        voice()?.extrasOpened()
        o.extraOptions.getOrNull(o.session.extraFocused)?.let { voice()?.extraFocused(it) }
        show(o)
    }

    private fun openExtras(o: Open) {
        val i = o.session.focused
        val options = o.targets.getOrNull(i)?.extras?.invoke().orEmpty()
        if (options.isEmpty()) return
        val face = o.faces[i]
        val pad = EXTRAS_PAD_DP * o.density
        val grid = LensExtrasGrid.layout(options.size, face, face.width, face.height, pad, o.area)
        val drawable = LensExtrasDrawable(grid, options, extrasLook(), o.density).apply { setBounds(0, 0, o.host.width, o.host.height) }
        o.session.openExtras(grid)
        o.extras = drawable
        o.extraOptions = options
        o.drawable.extras = drawable
        // Under the lens: the lens is drawn over everything else in the overlay.
        o.host.overlay.remove(o.drawable)
        o.host.overlay.add(drawable)
        o.host.overlay.add(o.drawable)
    }

    /** The finger was lifted at [p]: types the key or extra character in focus, unless the lift cancels. */
    private fun lift(p: LensPoint) {
        val o = open ?: return
        val (outcome, picked) = o.session.release(p)
        val heldMs = SystemClock.uptimeMillis() - o.openedAt
        val changes = o.session.changes
        close()
        // Never what was typed: the outcome, the time and the moves only.
        DebugLog.event("lens", "outcome" to outcome.id, "ms" to heldMs, "moves" to changes)
        when (outcome) {
            LensOutcome.TYPE -> o.targets.getOrNull(picked ?: return)?.let { target ->
                // The key's own press and release: its sound and vibration, as a tap.
                target.view.isPressed = true
                target.view.isPressed = false
                target.type()
            }
            LensOutcome.EXTRA -> o.targets.getOrNull(o.session.focused)?.typeExtra?.invoke(picked ?: return)
            LensOutcome.CANCEL_OUTSIDE, LensOutcome.CANCEL_EXTRAS -> Unit
        }
    }

    private fun focusChanged(o: Open) {
        val target = o.targets.getOrNull(o.session.focused) ?: return
        tick()
        voice()?.keyFocused(target.label(), target.nameRes)
    }

    private fun show(o: Open) {
        val s = o.session
        val frame = LensGeometry.place(
            s.finger, o.lensW, o.lensH, offsetPx(), maxOf(offsetPx(), MIN_SIDE_GAP_DP * o.density), o.lensArea,
        )
        o.drawable.frame = frame
        o.drawable.focus = LensGeometry.source(s.finger, frame.width, frame.height, size.zoom, o.area)
        o.drawable.selected = if (s.extras != null) s.extras?.cells?.getOrNull(s.extraFocused) else o.faces.getOrNull(s.focused)
        o.drawable.cancelling = s.outside
        o.extras?.let {
            it.focused = s.extraFocused
            it.invalidateSelf()
        }
        o.drawable.invalidateSelf()
    }

    /** A picture of the keys as they are now, enlarged in the lens; the same bitmap while their size stays. */
    private fun snapshot(host: ViewGroup): Bitmap {
        val kept = picture?.takeIf { !it.isRecycled && it.width == host.width && it.height == host.height }
        val bitmap = kept ?: Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888).also {
            picture?.recycle()
            picture = it
        }
        bitmap.eraseColor(0)
        host.draw(Canvas(bitmap))
        return bitmap
    }

    /** The screen point ([rawX], [rawY]) in the keys' container's px; null without the container. */
    private fun local(rawX: Float, rawY: Float): LensPoint? {
        val host = container() ?: return null
        val at = IntArray(2).also(host::getLocationOnScreen)
        return LensPoint(rawX - at[0], rawY - at[1])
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

    /** Where [view], one of [host]'s descendants, is in [host], in px. */
    private fun rectIn(host: ViewGroup, view: View): LensRect {
        rect.set(0, 0, view.width, view.height)
        host.offsetDescendantRectToMyCoords(view, rect)
        return LensRect(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
    }

    private companion object {
        /** Beside the finger (the top rows), the lens keeps at least this far from it, in dp. */
        const val MIN_SIDE_GAP_DP = 16f
        /** The room around the extra characters, as the popup's. */
        const val EXTRAS_PAD_DP = 6f
        /** MotionEvent.FLAG_CANCELED (API 33): the pointer's lift was cancelled, as a rejected palm. */
        const val FLAG_CANCELED = 0x20
    }
}
