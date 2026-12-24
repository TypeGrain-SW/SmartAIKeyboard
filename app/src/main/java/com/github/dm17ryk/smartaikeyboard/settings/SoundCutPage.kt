package com.github.dm17ryk.smartaikeyboard.settings

import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.RangeInfoCompat
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.Cut
import com.github.dm17ryk.smartaikeyboard.sound.DraftPiece
import com.github.dm17ryk.smartaikeyboard.sound.PartPlayer
import com.github.dm17ryk.smartaikeyboard.sound.PiecePlayer
import com.github.dm17ryk.smartaikeyboard.sound.PieceGroup
import com.github.dm17ryk.smartaikeyboard.sound.RecordingCleanup
import com.github.dm17ryk.smartaikeyboard.sound.SoundDraft
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import java.util.Locale

// The sounds cut from a recording or a file, on its waveform (#702): each can be heard, moved, split, joined, dropped,
// added and put on its keys, before all of them are saved. Opened once the sounds are found, or with none to cut them by
// hand. No live keyboard: the waveform has the room. Saved packs are edited on My sounds, as they have no recording.

fun soundCutPage(host: SettingsHost): PageContent {
    val cuts = MySounds.cuts
    if (cuts == null && !MySounds.working) {
        // The app was stopped meanwhile, or the sounds were saved: there is nothing to cut.
        val empty = host.activity.column()
        empty.post { host.open(SettingsPage.MY_SOUNDS) }
        return PageContent(empty)
    }
    val frame = SoundCutFrame(host)
    return PageContent(frame.root, onStart = frame::render, actions = frame.actions)
}

/** The page while the sounds are cut, then with them, then while they are saved. */
private class SoundCutFrame(private val host: SettingsHost) {
    private val ctx = host.activity
    private val tools = PartTools(ctx)
    private val undo = tools.icon(R.drawable.ic_tb_undo, R.string.part_undo) { screen?.undo() }
    private val redo = tools.icon(R.drawable.ic_tb_redo, R.string.part_redo) { screen?.redo() }
    val actions: List<View> = listOf(undo, redo)
    private var screen: SoundCutScreen? = null
    private val render: () -> Unit = { render() }
    val root: LinearLayout = ctx.column().apply {
        // The page holds its listener, so MySounds (which holds it weakly) stops calling once it is gone.
        tag = render
    }

    init {
        MySounds.listen(render)
        render()
    }

    fun render() {
        val cuts = MySounds.cuts
        val now = screen
        if (cuts != null || MySounds.working) MySounds.newsShown = MySounds.news // said here
        when {
            cuts != null && now?.cuts === cuts -> now.update()
            cuts != null -> {
                screen = SoundCutScreen(host, tools, cuts, undo, redo)
                root.removeAllViews()
                root.addView(checkNotNull(screen).root)
            }
            MySounds.working -> {
                tools.enable(undo, false)
                tools.enable(redo, false)
                root.removeAllViews()
                root.addView(ctx.statusLine(R.string.my_sounds_working).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE })
            }
            // Saved, dropped, or nothing came of it: My sounds says which.
            else -> root.post { host.open(SettingsPage.MY_SOUNDS) }
        }
    }
}

private class SoundCutScreen(
    private val host: SettingsHost,
    private val tools: PartTools,
    val cuts: SoundCuts,
    private val undo: View,
    private val redo: View,
) : BandsView.Actions {
    private val ctx = host.activity
    private val main = Handler(Looper.getMainLooper())
    private val colors = tools.colors

    /** The phone would not play the last time: that is said until something else is done. */
    private var refused = false
    /** What came of the last "Split up", when there is something to say; until something else is done. */
    private var finerSaid: String? = null
    /** An edge is on its way: what changes is said once it is there. */
    private var dragging = false
    private val found = ctx.note("")
    private val even = ctx.outlinedButton(R.string.my_sounds_even_cut) { change(cuts.draft.cutEvenly(), 0) }
    private val wave = BandsView(ctx, cuts, colors, this)
    private val play = tools.play(::playOrPause)

    private val title = TextView(ctx).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f) }
    private val titleLine = LiveLine(title)
    /** After its edges moved, the picked sound is heard as its keys will play it; the big button plays the recording. */
    private val hear = tools.icon(R.drawable.ic_part_play, R.string.cut_hear) {
        stop()
        playPicked()
        update()
    }
    private val start = tools.edge(R.string.part_start, cuts.rate / 100, R.string.cut_earlier, R.string.cut_later, ::nudgeStart, ::settled)
    private val end = tools.edge(R.string.part_end, cuts.rate / 100, R.string.cut_earlier, R.string.cut_later, ::nudgeEnd, ::settled)
    private val keys = keysRow()
    private val split = tools.soft(R.string.cut_split) { change(cuts.draft.split(cuts.picked, cuts.marker)) }
    private val join = tools.soft(R.string.cut_join) { change(cuts.draft.joined(cuts.picked)) }
    private val delete = tools.soft(R.string.cut_delete) {
        val i = cuts.picked
        val at = cuts.draft.cuts[i].start
        change(cuts.draft.without(i), minOf(i, cuts.draft.pieces.size - 2))
        if (cuts.picked < 0) cuts.pickFree(at)
        update()
    }
    private val addAnother = tools.soft(R.string.cut_add) {
        stop()
        freeNear(cuts.marker)?.let {
            cuts.pickFree(it)
            cuts.marker = cuts.range?.start ?: it
            cuts.track.bringIntoView(cuts.marker)
        }
        update()
    }
    private val add = ctx.button(R.string.cut_add) {
        stop()
        if (cuts.add()) {
            playPicked()
        }
        update()
    }
    private val pickedTools = tools.pairs(split, join, delete, addAnother)
    private val finerOne = tools.soft(R.string.cut_finer_one) { finer(cuts.picked) }.saying(R.string.cut_finer_hint)
    private val finerAll = tools.soft(R.string.cut_finer_all) { finer(null) }.saying(R.string.cut_finer_hint)
    /** A line for each sound left out (#696): a click is too narrow a band to find on the waveform alone. */
    private val leftOut = ctx.column()
    private var leftOutShown: List<Cut?> = emptyList()
    private val turns = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(10))
        background = GradientDrawable().also {
            it.cornerRadius = ctx.dp(12).toFloat()
            it.setColor(colors.faint)
        }
    }
    private val length = MySoundsLook.lengthRow(ctx, cuts.draft.limit) { limit ->
        if (limit != cuts.draft.limit) {
            MySounds.limit = limit
            change(cuts.draft.withLimit(limit))
        }
    }
    private val name = MySoundsLook.nameField(ctx, MySounds.name).apply {
        hint = ctx.getString(R.string.my_sounds_default_name)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                MySounds.name = s?.toString().orEmpty()
            }
        })
    }
    private val status = ctx.statusLine("").apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    private val save = ctx.button(R.string.my_sounds_save) {
        stop()
        MySounds.save(ctx, MySounds.name)
    }
    private val drop = ctx.outlinedButton(R.string.cut_drop) {
        stop()
        MySoundsLook.drop(ctx)
    }

    val root: LinearLayout = ctx.column {
        addView(found)
        addView(even)
        addView(wave, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(6) })
        addView(tools.controls(::zoom, R.string.cut_previous, { step(-1) }, play, R.string.cut_next, { step(1) }))
        addView(leftOut)
        addView(ctx.column {
            background = ctx.outline()
            setPadding(ctx.dp(10), 0, ctx.dp(10), ctx.dp(8)) // the button gives the first line its room
            addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(hear, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)))
            })
            addView(tools.sideBySide(start.view, end.view))
            addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
        })
        addView(add, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(6) })
        addView(pickedTools, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
        addView(tools.sideBySide(finerOne, finerAll, leftToRight = false))
        addView(ctx.note(R.string.cut_finer_hint))
        addView(turns, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
        if (MySounds.part != null) addView(ctx.outlinedButton(R.string.part_choose) { host.open(SettingsPage.SOUND_PART) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(6) })
        addView(ctx.subheading(R.string.my_sounds_length))
        addView(length)
        addView(ctx.note(R.string.cut_length_note))
        addView(ctx.subheading(R.string.my_sounds_name))
        addView(name)
        addView(status)
        addView(tools.sideBySide(save, drop, leftToRight = false))
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                // Made live only on the page: TalkBack is told as a line there becomes live, not as a live one is added (#691).
                found.post { found.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
            }

            override fun onViewDetachedFromWindow(v: View) = stop()
        })
    }

    private val follow = object : Runnable {
        override fun run() {
            val at = PartPlayer.position()
            if (at == null) {
                update()
                return
            }
            cuts.marker = at
            cuts.track.bringIntoView(at)
            wave.invalidate()
            main.postDelayed(this, FOLLOW_MS)
        }
    }

    init {
        markerWithoutTouch()
        update()
    }

    // The waveform's gestures.

    override fun onDrag(start: Int?, end: Int?) {
        stop()
        dragging = true
        cuts.during(start, end)
        update()
    }

    override fun onDragEnd() = settled()

    override fun onTouched(at: Int) {
        stop()
        cuts.marker = at
        val i = cuts.draft.indexAt(at)
        if (i < 0) cuts.pickFree(at) else if (i != cuts.picked) {
            cuts.pick(i)
            playPicked()
        }
        update()
    }

    override fun onLeftOut(click: DraftPiece) {
        stop()
        cuts.marker = click.extent!!.start
        PiecePlayer.play(click.samples, cuts.rate)
        update()
    }

    override fun onWindow() = wave.invalidate()

    // The buttons.

    fun undo() = back { cuts.undo() }
    fun redo() = back { cuts.redo() }

    private fun back(go: () -> Unit) {
        stop()
        go()
        MySounds.limit = cuts.draft.limit // the next cut is as the page shows
        cuts.edges?.let { cuts.track.bringIntoView(it.start) }
        update()
    }

    private fun change(next: SoundDraft, picked: Int = cuts.picked) {
        stop()
        cuts.step(next, picked)
        update()
    }

    /** Parts the sound [only], or all, at the dips in their loudness; says so when nothing came of it. */
    private fun finer(only: Int?) {
        val was = cuts.draft
        val at = cuts.edges?.start
        val range = cuts.range
        val next = was.finer(only)
        change(next.draft, if (next.draft === was) cuts.picked else at?.let(next.draft::indexAt) ?: 0)
        if (range != null) {
            cuts.keepFree(range)
            update()
        }
        finerSaid = when {
            next.full -> ctx.getString(R.string.cut_finer_full, RecordingCleanup.MAX_PIECES)
            next.draft === was -> ctx.getString(R.string.cut_finer_none)
            else -> return
        }
        update()
        found.requestRectangleOnScreen(Rect(0, 0, found.width, found.height), true)
    }

    private fun nudgeStart(by: Int) = nudge(start = by)
    private fun nudgeEnd(by: Int) = nudge(end = by)

    private fun nudge(start: Int = 0, end: Int = 0) {
        val e = cuts.edges ?: return
        onDrag((e.start + start).takeIf { start != 0 }, (e.end + end).takeIf { end != 0 })
        cuts.edges?.let { cuts.track.bringIntoView(if (start != 0) it.start else it.end) }
    }

    /** A drag or a held button ended: one step. */
    private fun settled() {
        dragging = false
        cuts.done()
        update()
    }

    /** Picks the sound before or after, and plays it. */
    private fun step(by: Int) {
        stop()
        val d = cuts.draft
        if (d.pieces.isEmpty()) return
        val i = if (cuts.picked >= 0) cuts.picked + by
        else if (by > 0) d.cuts.indexOfFirst { it.start >= cuts.marker } else d.cuts.indexOfLast { it.end <= cuts.marker }
        if (i !in d.pieces.indices) return
        cuts.pick(i)
        cuts.marker = d.cuts[i].start
        cuts.track.bringIntoView(d.cuts[i].end)
        cuts.track.bringIntoView(d.cuts[i].start)
        playPicked()
        update()
    }

    /** A free place at [at] or the nearest one after or before it, or null. */
    private fun freeNear(at: Int): Int? {
        val d = cuts.draft
        val places = listOf(at) + d.cuts.map { it.end }.sortedBy { kotlin.math.abs(it - at) } + 0
        return places.firstOrNull { d.freeAt(it) != null }
    }

    private fun zoom(by: Float) {
        val w = cuts.track.shown
        val around = cuts.edges?.let { (it.start + it.end) / 2 }?.takeIf { it in w.start..w.end } ?: (w.start + w.length / 2)
        cuts.track.zoom(by, around)
        wave.invalidate()
    }

    /** The sound picked as its keys will play it: levelled, with its fades. */
    private fun playPicked() {
        val i = cuts.picked
        if (i >= 0) PiecePlayer.play(cuts.draft.pieces[i].samples, cuts.rate)
    }

    private fun stop() {
        PiecePlayer.stop()
        refused = false
        finerSaid = null
        // The marker stays where the sound stops: there a sound can be split.
        if (!PartPlayer.playing) return
        PartPlayer.position()?.let { cuts.marker = it }
        PartPlayer.stop()
        main.removeCallbacks(follow)
    }

    /** Plays from the marker to the end of what is picked, the marker going along: where to split is heard. */
    private fun playOrPause() {
        if (PartPlayer.playing) {
            stop()
            update()
            return
        }
        stop()
        val e = cuts.edges ?: Cut(0, cuts.audio.size)
        val from = cuts.marker.takeIf { it >= e.start && it < e.end - cuts.draft.minLength } ?: e.start
        PartPlayer.play(ctx, cuts.source, cuts.rate, listOf(Cut(from, e.end)), cuts.gain) { end ->
            refused = end == PartPlayer.End.BUSY
            cuts.marker = e.start
            update()
        }
        update()
        main.post(follow)
    }

    fun update() {
        val d = cuts.draft
        val n = d.pieces.size
        val i = cuts.picked
        val busy = MySounds.working
        val first = when {
            d.noPause -> ctx.getString(R.string.my_sounds_no_pause)
            n == 0 -> ctx.getString(R.string.cut_none_yet)
            else -> ctx.resources.getQuantityString(R.plurals.cut_found, n, n)
        }
        val left = d.leftOut.size
        val said = listOfNotNull(
            first,
            if (left > 0) ctx.resources.getQuantityString(R.plurals.cut_left_count, left, left) else null,
            if (d.covered > 0) ctx.resources.getQuantityString(R.plurals.cut_covered_count, d.covered, d.covered) else null,
            if (d.limited) ctx.getString(R.string.cut_limit, RecordingCleanup.MAX_PIECES) else null,
            finerSaid,
        ).joinToString(" ")
        // Not on the way: an edge may go over a click and back, and the page must stay still under the finger.
        if (!dragging) {
            if (found.text.toString() != said) found.text = said
            showLeftOut()
        }
        even.visibility = if (d.noPause) View.VISIBLE else View.GONE
        tools.enable(undo, cuts.canUndo && !busy)
        tools.enable(redo, cuts.canRedo && !busy)
        val e = cuts.edges
        val picked = when {
            i >= 0 -> ctx.getString(R.string.my_sounds_piece, i + 1, seconds(d.pieces[i].length))
            e != null -> ctx.getString(R.string.cut_new, seconds(e.length))
            // Nothing to add: the pack is full, or no sound fits between those on both sides.
            !d.hasRoom -> ctx.getString(R.string.cut_most, RecordingCleanup.MAX_PIECES)
            else -> ctx.getString(R.string.cut_full)
        }
        titleLine.show(picked, speak = !dragging)
        start.show(PartTime.hundredths(e?.start ?: 0, cuts.rate), speak = !dragging)
        end.show(PartTime.hundredths(e?.end ?: 0, cuts.rate), speak = !dragging)
        if (!dragging) ViewCompat.setStateDescription(wave, ctx.getString(R.string.cut_marker) + " " + PartTime.hundredths(cuts.marker, cuts.rate) + ". " + picked)
        check(length, d.limit.ordinal)
        check(keys, GroupLook.of(if (i >= 0) d.pieces[i].group else cuts.addTo).ordinal)
        add.visibility = if (i >= 0) View.GONE else View.VISIBLE
        add.isEnabled = e != null
        pickedTools.visibility = if (i >= 0) View.VISIBLE else View.GONE
        hear.visibility = if (i >= 0) View.VISIBLE else View.INVISIBLE
        split.isEnabled = d.canSplit(i, cuts.marker)
        join.isEnabled = d.canJoin(i)
        addAnother.isEnabled = d.hasRoom && freeNear(cuts.marker) != null
        turns.text = turnsText()
        val text = when {
            busy -> ctx.getString(R.string.my_sounds_working)
            MySounds.message != 0 -> ctx.getString(MySounds.message, MySounds.messageArg)
            refused -> ctx.getString(R.string.part_busy)
            else -> ""
        }
        // Its line is always there: coming up and changing at once, it would be read twice.
        if (status.text.toString() != text) {
            status.text = text
            if (text.isNotEmpty()) status.post { status.requestRectangleOnScreen(Rect(0, 0, status.width, status.height), true) }
        }
        val playing = PartPlayer.playing
        play.setImageResource(if (playing) R.drawable.ic_part_pause else R.drawable.ic_part_play)
        play.contentDescription = ctx.getString(if (playing) R.string.part_pause else R.string.part_play)
        wave.contentDescription = ctx.resources.getQuantityString(R.plurals.cut_wave_desc, n, n)
        // While the sounds are saved, they stay as they were sent to be saved (#577 review).
        enableAll(root, !busy)
        if (!busy) {
            save.isEnabled = n > 0
            add.isEnabled = e != null
            split.isEnabled = d.canSplit(i, cuts.marker)
            join.isEnabled = d.canJoin(i)
            addAnother.isEnabled = d.hasRoom && freeNear(cuts.marker) != null
            finerOne.isEnabled = i >= 0
            finerAll.isEnabled = n > 0 || d.noPause
            // Each line's last view is its "Take it back".
            for (k in 0 until leftOut.childCount) (leftOut.getChildAt(k) as ViewGroup).let { it.getChildAt(it.childCount - 1).isEnabled = d.hasRoom }
        }
        wave.invalidate()
    }

    /** The sounds left out, each to be heard and taken back. */
    private fun showLeftOut() {
        val now = cuts.draft.leftOut.map { it.extent }
        if (now == leftOutShown) return
        leftOutShown = now
        leftOut.removeAllViews()
        cuts.draft.leftOut.forEach { p ->
            val text = ctx.getString(R.string.cut_left_out, PartTime.hundredths(p.extent!!.start, cuts.rate))
            val line = LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(tools.icon(R.drawable.ic_part_play, R.string.part_play) { onLeftOut(p) }.apply { contentDescription = ctx.getString(R.string.part_play) + ". " + text }, LinearLayout.LayoutParams(ctx.dp(48), ctx.dp(48)))
                addView(TextView(ctx).apply {
                    this.text = text
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            val back = tools.soft(R.string.cut_take_back) {
                val at = p.extent.start
                val next = cuts.draft.takenBack(p)
                change(next, next.indexAt(at))
                playPicked()
            }.apply { contentDescription = ctx.getString(R.string.cut_take_back) + ". " + text }
            leftOut.addView(tools.lineWithButton(line, back))
        }
    }

    /** For TalkBack: its name, then what it does. */
    private fun MaterialButton.saying(hint: Int) = apply { contentDescription = "$text. ${ctx.getString(hint)}" }

    private fun enableAll(view: View, on: Boolean) {
        view.isEnabled = on
        if (view is ViewGroup) for (k in 0 until view.childCount) enableAll(view.getChildAt(k), on)
    }

    private fun seconds(samples: Int) = String.format(Locale.getDefault(), "%.2f", samples.toFloat() / cuts.rate)

    /**
     * The marker without touch (TalkBack): on the waveform a swipe up or down, or a volume key, moves it by a tenth of a
     * second, and two actions by a hundredth. As under a finger, it picks the sound it comes to, or a free place, so a
     * sound can be split or added there.
     */
    private fun markerWithoutTouch() {
        ViewCompat.setAccessibilityDelegate(wave, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = SeekBar::class.java.name
                val all = cuts.audio.size.toFloat() / cuts.rate
                info.rangeInfo = RangeInfoCompat.obtain(RangeInfoCompat.RANGE_TYPE_FLOAT, 0f, all, cuts.marker.toFloat() / cuts.rate)
                info.addAction(AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
                info.addAction(AccessibilityActionCompat.ACTION_SCROLL_BACKWARD)
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean = when (action) {
                AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD -> moveMarker(cuts.rate / 10)
                AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD -> moveMarker(-cuts.rate / 10)
                else -> super.performAccessibilityAction(host, action, args)
            }
        })
        val name = ctx.getString(R.string.cut_marker)
        ViewCompat.addAccessibilityAction(wave, ctx.getString(R.string.cut_earlier, name)) { _, _ -> moveMarker(-cuts.rate / 100) }
        ViewCompat.addAccessibilityAction(wave, ctx.getString(R.string.cut_later, name)) { _, _ -> moveMarker(cuts.rate / 100) }
    }

    private fun moveMarker(by: Int): Boolean {
        val at = (cuts.marker + by).coerceIn(0, cuts.audio.size - 1)
        if (!wave.isEnabled || at == cuts.marker) return false
        cuts.track.bringIntoView(at)
        onTouched(at)
        return true
    }

    /** Which sounds play on which keys: several on one kind of keys take turns, and a kind without one plays a letter's. */
    private fun turnsText(): String {
        val by = cuts.draft.pieces.indices.groupBy { cuts.draft.pieces[it].group }
        fun numbers(g: PieceGroup) = by[g].orEmpty().joinToString(", ") { (it + 1).toString() }
        val letters = by[PieceGroup.LETTERS].orEmpty().size
        val first = when (letters) {
            0 -> ctx.getString(R.string.cut_no_letters)
            1 -> ctx.resources.getQuantityString(R.plurals.cut_letters, 1, 1, numbers(PieceGroup.LETTERS))
            else -> ctx.resources.getQuantityString(R.plurals.cut_letters, letters, letters, numbers(PieceGroup.LETTERS)) + " " + ctx.getString(R.string.cut_turns)
        }
        val others = GroupLook.entries.filter { it != GroupLook.LETTERS }.map { look ->
            val k = by[look.group].orEmpty().size
            val name = ctx.getString(look.label)
            when (k) {
                0 -> ctx.getString(R.string.cut_as_letters, name)
                1 -> ctx.getString(R.string.cut_on_key, name, numbers(look.group))
                else -> ctx.getString(R.string.cut_on_keys, name, numbers(look.group))
            }
        }
        return (listOf(first) + others).joinToString("\n")
    }

    // The keys a sound plays on: a sign and a word each.

    private var checking = false

    private fun keysRow(): MaterialButtonToggleGroup {
        val row = ctx.choiceRow(GroupLook.entries.map { ctx.getString(it.label) }, 0) { k ->
            if (checking) return@choiceRow
            val group = GroupLook.entries[k].group
            val i = cuts.picked
            if (i >= 0) change(cuts.draft.withGroup(i, group)) else cuts.addTo = group
        }
        MySoundsLook.tight(row)
        GroupLook.entries.forEachIndexed { k, look ->
            (row.getChildAt(k) as MaterialButton).apply {
                icon = look.icon(ctx)
                iconTint = ColorStateList.valueOf(look.color(GroupLook.dark(colors.ink)))
                iconGravity = MaterialButton.ICON_GRAVITY_TOP
                iconSize = ctx.dp(20)
                iconPadding = ctx.dp(1)
                minimumHeight = ctx.dp(KEYS_DP)
                setPaddingRelative(paddingStart, ctx.dp(9), paddingEnd, ctx.dp(5))
            }
        }
        return row
    }

    private fun check(row: MaterialButtonToggleGroup, k: Int) {
        val id = row.getChildAt(k).id
        if (row.checkedButtonId == id) return
        checking = true
        row.check(id)
        checking = false
    }

    private companion object {
        const val FOLLOW_MS = 30L
        /** The height of the buttons with a sign above its word. */
        const val KEYS_DP = 64
    }
}
