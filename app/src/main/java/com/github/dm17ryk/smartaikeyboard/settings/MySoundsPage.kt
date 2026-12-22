package com.github.dm17ryk.smartaikeyboard.settings

import android.annotation.SuppressLint
import android.graphics.Rect
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.KeySound
import com.github.dm17ryk.smartaikeyboard.sound.KeySoundPlayer
import com.github.dm17ryk.smartaikeyboard.sound.LengthLimit
import com.github.dm17ryk.smartaikeyboard.sound.PieceGroup
import com.github.dm17ryk.smartaikeyboard.sound.PiecePlayer
import com.github.dm17ryk.smartaikeyboard.sound.RecordingCleanup
import com.github.dm17ryk.smartaikeyboard.sound.SoundChoice
import com.github.dm17ryk.smartaikeyboard.sound.SoundDraft
import com.github.dm17ryk.smartaikeyboard.sound.SoundPack
import com.github.dm17ryk.smartaikeyboard.sound.UserPacks
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale

// My sounds (#542): the user's own key sounds. Saved packs with Use, Rename, Edit and Delete; a new one from
// a recording or a sound file, cleaned and cut into sounds, each played and put on Letters, Space, Enter or
// Delete before it is saved. Opened from Sound & vibration.

fun mySoundsPage(host: SettingsHost): PageContent {
    val screen = MySoundsScreen(host)
    // Back from another app (the file picker), or a turn of the phone: show the state as it is now.
    return PageContent(screen.root, onStart = screen::render)
}

private class MySoundsScreen(private val host: SettingsHost) {
    private val ctx = host.activity
    private val prefs = SoundPrefs(ctx)
    private val render: () -> Unit = { render() }

    /**
     * The play buttons of the sounds being made: they change nothing, so they stay on while the sounds are saved.
     * Above [init], as what follows: it draws the page at once, on sounds being made or recorded.
     */
    private val plays = mutableListOf<View>()
    /** The line with the seconds recorded, while [MySounds.recording]; null otherwise. */
    private var recordingLine: TextView? = null
    /** What the page tells the user now (#691): the last message, or what was found; null for none. */
    private var newsLine: TextView? = null
    /** The [MySounds.news] shown last: what is newer is brought into view, once. */
    private var newsShown = if (MySounds.working) -1 else MySounds.news // the work begun on the part's page is news here
    private val showNews = Runnable { showNews() }
    /** When the finger last touched Stop (#665): the tap is heard from then on. */
    private var stopTouchedAt: Long? = null
    val root: LinearLayout = ctx.column().apply {
        // The page holds its listener, so MySounds (which holds it weakly) stops calling once it is gone.
        tag = render
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            // The microphone is used only while the page is on screen.
            override fun onViewDetachedFromWindow(v: View) {
                MySounds.stopRecording()
                // A turn of the phone makes the page anew: that is not leaving it.
                if (!ctx.isChangingConfigurations) MySounds.pageLeft()
            }
        })
    }

    init {
        MySounds.listen(render)
        // Back from choosing a file's part without cutting it: the file is let go.
        if (MySounds.draft == null && !MySounds.working && !MySounds.partWaits) MySounds.closePart()
        MySounds.pageOpened(ctx)
        render()
    }

    fun render() {
        // Each second only the time changes: a page made anew would take Stop from under the finger on it, and that
        // tap would be left in the recording as a sound (#665).
        val line = recordingLine
        if (MySounds.recording && MySounds.draft == null && line != null) {
            line.text = recordingText()
            return
        }
        if (MySounds.takeOpenPart()) {
            // Posted: this may be called while a page is being built.
            root.post { host.open(SettingsPage.SOUND_PART) }
        }
        recordingLine = null
        newsLine = null
        root.removeAllViews()
        val draft = MySounds.draft
        if (draft != null) renderDraft(draft) else renderHome()
        if (newsShown != MySounds.news) {
            newsShown = MySounds.news
            // Work that ends at once has its result to show by now: only that.
            root.removeCallbacks(showNews)
            root.post(showNews)
        }
    }

    /**
     * Brings the news into view (#691): the keyboard at the bottom of the page would hide it, and it looked as if
     * nothing had happened. TalkBack reads it, but for the time of a recording: that would be recorded.
     * At once, not sliding: a button is not to move under the finger. Posted, so that the page is laid out.
     */
    private fun showNews() {
        val line = newsLine
        // New sounds with their heading: from the top of the page to the line saying how many.
        val top = if (MySounds.draft != null && !hasStatus) 0 else (line ?: recordingLine ?: return).top
        val bottom = (line ?: recordingLine ?: root.getChildAt(0) ?: return).bottom
        root.requestRectangleOnScreen(Rect(0, top, root.width, bottom + ctx.dp(8)), true)
        // Made live only now: TalkBack is told as a line on the page becomes live, not as a live one is added.
        line?.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    // The saved packs, then a new one.

    private fun renderHome() {
        val packs = UserPacks.list(UserPacks.root(ctx))
        if (packs.isNotEmpty()) {
            root.addView(ctx.section(ctx.getString(R.string.my_sounds_yours)))
            packs.forEach { root.addView(packCard(it), cardParams()) }
        }
        root.addView(ctx.section(ctx.getString(R.string.my_sounds_make)))
        root.addView(ctx.note(ctx.getString(R.string.my_sounds_how)))
        root.addView(ctx.subheading(ctx.getString(R.string.my_sounds_length)))
        root.addView(lengthRow(MySounds.limit) { MySounds.limit = it })
        if (MySounds.recording) {
            stopTouchedAt = null
            root.addView(ctx.button(ctx.getString(R.string.my_sounds_stop)) { MySounds.stopRecording(stopTouchedAt) }.apply(::noteTouch))
            root.addView(ctx.statusLine(recordingText()).also { recordingLine = it })
        } else {
            val record = ctx.button(ctx.getString(R.string.my_sounds_record)) {
                host.askForMicrophone { allowed -> if (allowed) MySounds.record(ctx) else MySounds.noMicrophone() }
            }
            val pick = ctx.button(ctx.getString(R.string.my_sounds_pick_file)) { host.pickSoundFile() }
            listOf(record, pick).forEach { it.isEnabled = !MySounds.working }
            root.addView(ctx.row(record, pick))
        }
        addStatus()
        root.addView(ctx.note(ctx.getString(R.string.my_sounds_privacy)))
    }

    private fun recordingText() = ctx.getString(R.string.my_sounds_recording, MySounds.seconds, RecordingCleanup.MAX_SECONDS)

    /** Keeps when the finger comes down on [stop]: the click comes only as it lifts, a tenth of a second later. */
    @SuppressLint("ClickableViewAccessibility") // only looks: the button handles the touch and clicks itself
    private fun noteTouch(stop: View) = stop.setOnTouchListener { _, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> stopTouchedAt = e.eventTime
            MotionEvent.ACTION_CANCEL -> stopTouchedAt = null
        }
        false
    }

    private fun packCard(pack: SoundPack): View = ctx.column {
        setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(6))
        background = ctx.outline()
        val title = pack.name ?: ctx.getString(R.string.my_sounds_default_name)
        val count = pack.sounds.filterKeys { PieceGroup.of(it) != null }.values.sumOf { it.files.size }
        val inUse = prefs.choice == pack.id
        val line = ctx.resources.getQuantityString(R.plurals.my_sounds_count, count, count) +
            if (inUse) " · " + ctx.getString(R.string.my_sounds_in_use) else ""
        addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        })
        addView(ctx.note(line))
        val use = ctx.button(ctx.getString(R.string.my_sounds_use)) {
            prefs.choice = pack.id
            KeySoundPlayer.get(ctx).preview(KeySound.LETTER)
            render()
        }.apply { isEnabled = !inUse }
        val rename = ctx.button(ctx.getString(R.string.my_sounds_rename)) { askName(pack) }
        val edit = ctx.button(ctx.getString(R.string.my_sounds_edit)) { MySounds.edit(ctx, pack.id) }
        val delete = ctx.button(ctx.getString(R.string.my_sounds_delete)) { confirmDelete(pack, title) }
        listOf(rename, edit, delete).forEach { it.isEnabled = !MySounds.working && !MySounds.recording }
        addView(ctx.twoColumns(listOf(use, rename, edit, delete)))
    }

    private fun askName(pack: SoundPack) {
        val field = nameField(pack.name ?: ctx.getString(R.string.my_sounds_default_name))
        val box = FrameLayout(ctx).apply {
            setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(20), 0)
            addView(field)
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.my_sounds_name)
            .setView(box)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                UserPacks.rename(UserPacks.root(ctx), pack.id, field.text.toString())
                render()
            }
            .show()
    }

    private fun confirmDelete(pack: SoundPack, title: String) {
        MaterialAlertDialogBuilder(ctx)
            .setMessage(ctx.getString(R.string.my_sounds_delete_confirm, title))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.my_sounds_delete) { _, _ ->
                val chosen = prefs.choice == pack.id
                UserPacks.delete(UserPacks.root(ctx), pack.id)
                if (chosen) prefs.choice = SoundChoice.FOLLOW_SKIN
                KeySoundPlayer.get(ctx).packChanged()
                render()
            }
            .show()
    }

    // The sounds being made.

    private fun renderDraft(d: SoundDraft) {
        val draftFrom = root.childCount
        plays.clear()
        val heading = if (d.editing != null) MySounds.name.ifBlank { ctx.getString(R.string.my_sounds_default_name) } else ctx.getString(R.string.my_sounds_new)
        root.addView(ctx.section(heading))
        if (d.noPause) {
            root.addView(ctx.note(ctx.getString(R.string.my_sounds_no_pause)).also { newsLine = it })
            root.addView(ctx.button(ctx.getString(R.string.my_sounds_even_cut)) {
                MySounds.update(d.cutEvenly())
                render()
            })
        } else if (d.editing == null) {
            val n = d.pieces.size
            root.addView(ctx.statusLine(ctx.resources.getQuantityString(R.plurals.my_sounds_found, n, n)).also { newsLine = it })
        }
        if (d.audio != null && MySounds.part != null) {
            root.addView(ctx.outlinedButton(R.string.part_choose) { host.open(SettingsPage.SOUND_PART) })
        }
        d.audio?.let { audio ->
            val ink = TextView(ctx).currentTextColor
            root.addView(WaveformView(ctx, ink, host.style.theme.accent.top).apply {
                show(audio, d.cuts)
                contentDescription = ctx.getString(R.string.my_sounds_waveform)
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
            root.addView(ctx.subheading(ctx.getString(R.string.my_sounds_length)))
            root.addView(lengthRow(d.limit) { limit ->
                MySounds.limit = limit
                MySounds.update((MySounds.draft ?: return@lengthRow).withLimit(limit))
                render()
            })
        }
        d.pieces.indices.forEach { root.addView(pieceCard(d, it), cardParams()) }
        if (d.pieces.isNotEmpty()) root.addView(ctx.note(ctx.getString(R.string.my_sounds_turns)))
        root.addView(ctx.subheading(ctx.getString(R.string.my_sounds_name)))
        root.addView(nameField(MySounds.name).apply {
            hint = ctx.getString(R.string.my_sounds_default_name)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    MySounds.name = s?.toString().orEmpty()
                }
            })
        })
        val save = ctx.button(ctx.getString(R.string.my_sounds_save)) { MySounds.save(ctx, MySounds.name) }
        val discard = ctx.button(ctx.getString(R.string.my_sounds_discard)) { MySounds.discard() }
        save.isEnabled = d.pieces.isNotEmpty() && !MySounds.working
        root.addView(ctx.row(save, discard))
        // While the sounds are saved, they stay as they were sent to be saved: nothing on them can be changed or
        // dropped, or the pack saved and chosen would not be what the page showed (#577 review).
        if (MySounds.working) {
            for (i in draftFrom until root.childCount) disableAll(root.getChildAt(i))
        }
        addStatus()
    }

    /** [view] and everything in it made inactive, but the [plays]. */
    private fun disableAll(view: View) {
        if (view in plays) return
        view.isEnabled = false
        if (view is ViewGroup) for (i in 0 until view.childCount) disableAll(view.getChildAt(i))
    }

    private fun pieceCard(d: SoundDraft, i: Int): View = ctx.column {
        setPadding(ctx.dp(10), ctx.dp(6), ctx.dp(10), ctx.dp(8))
        background = ctx.outline()
        val seconds = String.format(Locale.getDefault(), "%.2f", d.ms(i) / 1000f)
        val label = TextView(context).apply {
            text = ctx.getString(R.string.my_sounds_piece, i + 1, seconds)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER_VERTICAL
        }
        val play = iconButton("▶", ctx.getString(R.string.my_sounds_play) + ". " + label.text) {
            PiecePlayer.play(d.pieces[i].samples, d.rate)
        }.also { plays += it }
        val remove = iconButton("✕", ctx.getString(R.string.my_sounds_remove) + ". " + label.text) {
            MySounds.update((MySounds.draft ?: return@iconButton).without(i))
            render()
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(play, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = ctx.dp(8) })
            addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(remove, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })
        val groups = ctx.choiceRow(GROUP_LABELS.map(ctx::getString), d.pieces[i].group.ordinal) { g ->
            MySounds.update((MySounds.draft ?: return@choiceRow).withGroup(i, PieceGroup.entries[g]))
        }
        addView(tight(groups))
    }

    /** A small borderless button showing [glyph], read out as [description]. */
    private fun iconButton(glyph: String, description: String, onClick: () -> Unit): View =
        MaterialButton(ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            text = glyph
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            minWidth = ctx.dp(48)
            minimumWidth = ctx.dp(48)
            setPaddingRelative(ctx.dp(8), paddingTop, ctx.dp(8), paddingBottom)
            contentDescription = description
            setOnClickListener { onClick() }
        }

    // Shared bits.

    private fun lengthRow(selected: LengthLimit, onPick: (LengthLimit) -> Unit): View =
        tight(ctx.choiceRow(LENGTH_LABELS.map(ctx::getString), selected.ordinal) { onPick(LengthLimit.entries[it]) })

    /** [row] with less padding than a usual choice: four words such as "Letters" fit a phone's width (#711). */
    private fun tight(row: ViewGroup): View = row.apply {
        for (b in 0 until childCount) {
            getChildAt(b).apply {
                minimumWidth = 0
                setPaddingRelative(ctx.dp(4), paddingTop, ctx.dp(4), paddingBottom)
            }
        }
    }

    private fun nameField(text: String): EditText = EditText(ctx).typedText().apply {
        setText(text)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        isSingleLine = true
        filters = arrayOf(android.text.InputFilter.LengthFilter(SoundPack.MAX_NAME))
    }

    private val hasStatus: Boolean get() = MySounds.working || MySounds.message != 0

    /** What is going on, or the last message. */
    private fun addStatus() {
        val text = when {
            MySounds.working -> ctx.getString(R.string.my_sounds_working)
            MySounds.message != 0 -> ctx.getString(MySounds.message, MySounds.messageArg)
            else -> return
        }
        root.addView(ctx.statusLine(text).also { newsLine = it })
    }

    private fun cardParams() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.dp(8) }

    companion object {
        /** In the order of [LengthLimit]. */
        val LENGTH_LABELS = listOf(
            R.string.my_sounds_length_short, R.string.my_sounds_length_medium,
            R.string.my_sounds_length_long, R.string.my_sounds_length_whole,
        )
        /** In the order of [PieceGroup]. */
        val GROUP_LABELS = listOf(
            R.string.my_sounds_group_letters, R.string.my_sounds_group_space,
            R.string.my_sounds_group_enter, R.string.my_sounds_group_delete,
        )
    }
}
