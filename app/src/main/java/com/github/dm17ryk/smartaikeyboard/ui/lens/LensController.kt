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
 * it does ([type]). A key that types its label has [typeShown]: the lens gives it the label as the lens
 * showed it when the finger went down, so the case typed is the case seen even when Shift changed since.
 */
class LensTarget(
    val view: View,
    val character: Boolean,
    val label: () -> String,
    val nameRes: Int = 0,
    val extras: () -> List<String> = { emptyList() },
    val typeExtra: (Int) -> Unit = {},
    val typeShown: ((String) -> Unit)? = null,
    val type: () -> Unit,
)

/**
 * Lens mode (#401): while it is on, a touch on the keys moves a focus instead of typing at once. The focus
 * is the key under the finger, one to one; a lens above the finger ([offsetPx], to the side near the top)
 * shows that part of the keys enlarged with the key in focus outlined. Lifting types the key in focus as
 * its tap, with its press sound and vibration. Holding on a key for the lens's own time ([holdMs]) opens its
 * extra characters, picked the same way; lifting outside them cancels. No gestures: every movement only moves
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
    /** The labels the keys lay out but do not draw (blank keys, #50): the lens shows them all the same. */
    private val unseen: () -> List<View> = { emptyList() },
    /** Runs the taking of the keys' picture, the keys dressed for those labels while it lasts. */
    private val picturing: (take: () -> Unit) -> Unit = { it() },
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
        /** Each target's label as the lens's picture shows it: taken with the picture. */
        val shown: List<String>,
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
     * The frames whose touch the lens took, each until that touch ends (its lift or cancel): the one the lens
     * opened on, also after the lens closed while another finger stays down on it, and any other key a
     * finger went down on while the lens was open. A touch that went down to a key itself (before lens mode
     * was on) is never here: it stays the key's to its end, so a held Delete always sees its lift.
     */
    private val taken = mutableSetOf<View>()

    /** The picture of the keys, kept from one touch to the next while the keys' size stays. */
    private var picture: Bitmap? = null

    private val holder = Runnable { hold() }

    /** Whether a finger is down in lens mode, the lens shown. */
    val isOpen: Boolean get() = open != null

    /** Whether the lens must see the keys' touches now: it is open, or a touch it took has not ended yet. */
    val busy: Boolean get() = open != null || taken.isNotEmpty()

    /** Where the lens is drawn now, in the keys' container's px; null while it is closed. For the tests. */
    val frame: LensRect? get() = open?.drawable?.frame

    /** The part of the keys the lens shows now, in the keys' container's px; null while closed. For the tests. */
    val shownArea: LensRect?
        get() = open?.let { o ->
            val f = o.drawable.frame
            val c = o.drawable.focus
            val halfW = f.width / (2f * size.zoom)
            val halfH = f.height / (2f * size.zoom)
            LensRect(c.x - halfW, c.y - halfH, c.x + halfW, c.y + halfH)
        }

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
     * bar): its moves move the focus, and its own lift types or cancels. Each key's touch is routed as it
     * goes down and stays so to its end: one that went down to the key (before lens mode) stays the key's.
     * A finger down starts the lens only when [mayStart] (lens mode is on and takes the touches).
     */
    fun onTouch(source: View, ev: MotionEvent, mayStart: Boolean = true): Boolean {
        val o = open
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            // A new touch on this frame: whatever it had before has ended (frames taken away have too).
            taken.removeAll { it === source || !it.isAttachedToWindow }
            // Another finger on another key while one is down: its whole touch is ignored.
            if (o != null && source !== o.source && o.source?.isAttachedToWindow == true) {
                taken += source
                return true
            }
            close()
            if (!mayStart) return false
            val started = start(source, local(ev.rawX, ev.rawY) ?: return false, ev.getPointerId(0))
            if (started) taken += source
            return started
        }
        val ends = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (o == null || source !== o.source) {
            // A touch the key had from its start stays the key's; the rest of one the lens took is swallowed.
            if (source !in taken) return false
            if (ends) taken -= source
            return true
        }
        if (ends) taken -= source
        val index = ev.findPointerIndex(o.pointer)
        // A lift the system cancelled (a palm rejected, Android 13+) types nothing.
        val cancelled = (ev.flags and FLAG_CANCELED) != 0
        when (action) {
            MotionEvent.ACTION_MOVE -> if (index >= 0) pointAt(ev, index)?.let(::move)
            MotionEvent.ACTION_POINTER_UP -> if (ev.actionIndex == index) {
                if (cancelled) cancel() else pointAt(ev, index)?.let(::lift) ?: cancel()
            }
            MotionEvent.ACTION_UP -> if (index >= 0 && !cancelled) pointAt(ev, index)?.let(::lift) ?: cancel() else cancel()
            MotionEvent.ACTION_CANCEL -> cancel()
        }
        return true
    }

    /** The touch ended without typing: the lens closes and nothing more is said. */
    private fun cancel() {
        if (open == null) return
        close()
        voice()?.stop()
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
        taken.clear()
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
            session, source, pointer, host, all, all.map { it.label() }, faces, drawable, area, lensArea, w, h,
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
            LensChange.EXTRA -> {
                val text = o.extraOptions.getOrNull(o.session.extraFocused)
                if (text != null) {
                    tick()
                    voice()?.extraFocused(text)
                } else {
                    // Off the extra characters: what was said of the last one is no longer in focus. They
                    // are still open, so their announcement is said to its end.
                    voice()?.focusLost()
                }
            }
            LensChange.NONE -> Unit
        }
        show(o)
    }

    /** The hold lasted [holdMs] on the key in focus: its extra characters open, if it has any. */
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

    /**
     * The finger was lifted at [p]: types the key or extra character in focus there, unless the lift cancels.
     * Where the lift is on another key than the last move, the focus moves there first, as a move does (its
     * outline, tick and voice), so what is typed is what was shown and said.
     */
    private fun lift(p: LensPoint) {
        move(p)
        val o = open ?: return
        val (outcome, picked) = o.session.release(p)
        val heldMs = SystemClock.uptimeMillis() - o.openedAt
        val changes = o.session.changes
        close()
        // Never what was typed: the outcome, the time and the moves only.
        DebugLog.event("lens", "outcome" to outcome.id, "ms" to heldMs, "moves" to changes)
        when (outcome) {
            LensOutcome.TYPE -> {
                val i = picked ?: return
                val target = o.targets.getOrNull(i) ?: return
                // The key's own press and release: its sound and vibration, as a tap.
                target.view.isPressed = true
                target.view.isPressed = false
                // A key that types its label types it as the lens showed it.
                val typeShown = target.typeShown
                val shown = o.shown.getOrNull(i)
                if (typeShown != null && shown != null) typeShown(shown) else target.type()
            }
            LensOutcome.EXTRA -> o.targets.getOrNull(o.session.focused)?.typeExtra?.invoke(picked ?: return)
            LensOutcome.CANCEL_OUTSIDE, LensOutcome.CANCEL_EXTRAS -> voice()?.stop()
        }
    }

    private fun focusChanged(o: Open) {
        // Off the keys: nothing in focus, so nothing of the last key is said (also once the engine starts).
        val target = o.targets.getOrNull(o.session.focused)
        if (target == null) {
            voice()?.focusLost()
            return
        }
        tick()
        voice()?.keyFocused(target.label(), target.nameRes)
    }

    private fun show(o: Open) {
        val s = o.session
        // Beside the finger the clearance is the fingertip's, not the offset above it (up to 96 dp): a large
        // offset would leave the side lens a sliver on a narrow keyboard.
        val frame = LensGeometry.place(s.finger, o.lensW, o.lensH, offsetPx(), SIDE_GAP_DP * o.density, o.lensArea)
        o.drawable.frame = frame
        val selected = if (s.extras != null) s.extras?.cells?.getOrNull(s.extraFocused) else o.faces.getOrNull(s.focused)
        // Picked under the finger, framed by the key: its label stays in the lens near the key's edge too.
        o.drawable.focus = LensGeometry.source(s.finger, frame.width, frame.height, size.zoom, o.area, selected)
        o.drawable.selected = selected
        o.drawable.cancelling = s.cancelling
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
        val canvas = Canvas(bitmap)
        // Into the picture only (#1178): the views stay as they are, so nothing shows on the keyboard and a screen
        // reader hears of no change.
        picturing {
            host.draw(canvas)
            unseen().forEach { view ->
                canvas.save()
                canvas.moveTo(view, host)
                view.draw(canvas)
                canvas.restore()
            }
        }
        return bitmap
    }

    /** Moves this canvas of [host] to where [view], one of its descendants, draws itself, as its parents would. */
    private fun Canvas.moveTo(view: View, host: View) {
        val parent = view.parent as? View ?: return
        if (parent !== host) moveTo(parent, host)
        translate((view.left - parent.scrollX).toFloat(), (view.top - parent.scrollY).toFloat())
        concat(view.matrix)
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
        /** Beside the finger (the top rows), the lens keeps this far from the touch point, in dp: about half a fingertip. */
        const val SIDE_GAP_DP = 24f
        /** The room around the extra characters, as the popup's. */
        const val EXTRAS_PAD_DP = 6f
        /** MotionEvent.FLAG_CANCELED (API 33): the pointer's lift was cancelled, as a rejected palm. */
        const val FLAG_CANCELED = 0x20
    }
}
