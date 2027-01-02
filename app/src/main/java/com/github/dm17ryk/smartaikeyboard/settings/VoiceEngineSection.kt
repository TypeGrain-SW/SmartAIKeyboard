package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.RadioButton
import androidx.annotation.StringRes
import androidx.core.text.BidiFormatter
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnVoice
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModel
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels.Problem
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels.State
import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels.Unfit
import com.github.dm17ryk.smartaikeyboard.voice.own.isWithinReach
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale

/**
 * Settings > Voice typing (#999): the speech engine, and Typegrain's own models with what each can do, its size,
 * Download and Remove. Own recognition can be chosen once a model that this phone can run is here or can be
 * downloaded. The list of what can be downloaded comes on a tap (#997), and is kept for the next time.
 */
internal class VoiceEngineSection(private val host: SettingsHost, private val prefs: VoicePrefs, private val changed: () -> Unit) {
    private val ctx: Context = host.activity
    private val models = OwnVoice.models(ctx)
    private val phone = engine(R.string.voice_engine_phone) { choose(own = false) }
    private val own = engine(R.string.voice_engine_own) { choose(own = true) }
    private val engineNote = ctx.note("")
    private val cards = ctx.column()
    private val list = ctx.column()
    private var drawnList = false to null as Problem?

    /** The states drawn: a download that only went on changes its bar in place, so that the page does not jump. */
    private var drawn = emptyMap<SpeechModel, State>()
    private val downloads = HashMap<SpeechModel, (State.Downloading) -> Unit>()

    val view: View = ctx.column {
        addView(ctx.section(R.string.voice_engine_section))
        addView(phone)
        addView(own)
        addView(engineNote)
        addView(ctx.section(R.string.voice_models_section))
        addView(list)
        addView(cards)
        val listener = { update() }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                models.listener = listener
                show()
            }

            override fun onViewDetachedFromWindow(v: View) {
                // The next page may have come first.
                if (models.listener === listener) models.listener = null
            }
        })
    }

    init {
        show()
    }

    private fun update() {
        val now = models.all.associateWith(models::state)
        val same = drawnList == models.checking to models.listProblem && now.keys == drawn.keys && now.all { (model, state) -> state == drawn[model] || state is State.Downloading && drawn[model] is State.Downloading }
        if (same) now.forEach { (model, state) -> if (state is State.Downloading) downloads[model]?.invoke(state) } else {
            show()
            changed()
        }
    }

    fun show() {
        drawn = models.all.associateWith(models::state)
        drawnList = models.checking to models.listProblem
        downloads.clear()
        val within = models.all.any(models::isWithinReach)
        own.isChecked = prefs.ownEngine && within
        own.isEnabled = within
        phone.isChecked = !own.isChecked
        engineNote.text = engineText(within)
        engineNote.visibility = if (engineNote.text.isEmpty()) View.GONE else View.VISIBLE
        showList()
        cards.removeAllViews()
        for (model in models.all) {
            cards.addView(card(model, within), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.dp(8) })
        }
    }

    /** Whether there is a catalogue whose models were not seen yet. */
    private fun unasked(): Boolean = models.canCheck && models.all.none { models.offer(it) != null }

    /** The button that asks for the catalogue, as on the Languages page. */
    private fun showList() {
        list.removeAllViews()
        if (!models.canCheck) return
        list.setPadding(0, 0, 0, ctx.dp(8))
        if (models.checking) {
            list.addView(progressBar(ctx, -1, running = true))
            return
        }
        models.listProblem?.let { list.addProblem(host, text(it)) }
        list.addView(ctx.note(R.string.language_packs_ask_note))
        list.addView(ctx.button(if (models.listProblem == null) R.string.voice_models_ask else R.string.downloads_retry) { models.check() })
    }

    private fun choose(own: Boolean) {
        prefs.ownEngine = own
        if (!own) OwnVoice.release()
        show()
        changed()
    }

    private fun engine(@StringRes label: Int, onChoose: () -> Unit) = RadioButton(ctx).apply {
        setText(label)
        minHeight = ctx.dp(48)
        setOnClickListener { onChoose() }
    }

    private fun engineText(within: Boolean): String {
        if (within) return ctx.getString(R.string.voice_own_note)
        val fit = models.all.any { models.unfit(it) == null }
        if (fit && unasked()) return "" // the button below asks for what can be downloaded
        return ctx.getString(if (fit) R.string.voice_own_not_yet else R.string.voice_own_unfit) // each card says why
    }

    private fun unfitText(model: SpeechModel): String? = when (models.unfit(model)) {
        Unfit.PROCESSOR -> ctx.getString(R.string.voice_model_processor)
        Unfit.VERSION -> ctx.getString(R.string.voice_model_version)
        Unfit.MEMORY -> ctx.getString(R.string.voice_model_memory, ctx.voiceUnits(ctx.getString(R.string.voice_model_gb, model.phoneGb)))
        null -> null
    }

    /** [within]: some model can be had, so one that cannot be says it itself; otherwise the note above the cards does. */
    private fun card(model: SpeechModel, within: Boolean): View = ctx.card {
        val name = model.title
        addView(ctx.cardTitle(name))
        addView(ctx.note(model.does))
        val here = models.state(model).let { it is State.Installed || it == State.Removing || it is State.Downloading && it.isUpdate }
        addView(ctx.note(ctx.getString(if (here) R.string.voice_model_takes else R.string.voice_model_will_take, ctx.voiceSize(model.bytes))))
        val unfit = unfitText(model)
        when (val state = models.state(model)) {
            is State.Absent -> {
                val offer = models.offer(model).takeIf { unfit == null }
                when {
                    unfit != null -> addView(ctx.note(unfit))
                    offer != null -> {
                        if (state.missing > 0) addView(ctx.note(ctx.noRoom(state.missing))) else state.problem?.let { addProblem(host, text(it)) }
                        if (state.partial > 0) addView(ctx.note(figures(State.Downloading(state.partial, offer))))
                        val label = when {
                            state.problem != null -> ctx.getString(R.string.downloads_retry)
                            state.partial > 0 -> ctx.getString(R.string.downloads_resume)
                            else -> ctx.getString(R.string.voice_model_download, ctx.voiceSize(offer))
                        }
                        addView(action(label, name) { models.download(model) })
                    }
                    within && !unasked() -> addView(ctx.note(R.string.voice_model_not_yet))
                }
                // What is here of a download that did not end, also of one that can no longer be had.
                if (state.partial > 0) addView(action(R.string.language_packs_remove, name) { models.remove(model) })
            }
            is State.Downloading -> {
                val bar = progressBar(ctx, percent(state), running = true)
                val figures = ctx.note(figures(state))
                downloads[model] = { now ->
                    bar.isIndeterminate = false
                    bar.progress = percent(now)
                    figures.text = figures(now)
                }
                addView(bar)
                addView(figures)
                addView(action(R.string.common_cancel, name) { models.cancel(model) })
            }
            is State.Installed -> {
                addView(ctx.note(unfit ?: ctx.getString(R.string.voice_model_here)))
                if (state.missing > 0) addView(ctx.note(ctx.noRoom(state.missing))) else state.problem?.let { addProblem(host, text(it)) }
                models.update(model)?.let { bytes ->
                    addView(action("${ctx.getString(R.string.language_packs_update)} · ${ctx.voiceSize(bytes)}", name) { models.download(model) })
                }
                addView(action(R.string.language_packs_remove, name) { askRemove(model, name) })
            }
            State.Removing -> addView(ctx.note(R.string.voice_model_removing))
        }
    }

    private fun action(@StringRes label: Int, name: String, onClick: () -> Unit) = action(ctx.getString(label), name, onClick)

    private fun action(label: String, name: String, onClick: () -> Unit) = ctx.button(label, onClick).apply {
        contentDescription = ctx.getString(R.string.language_packs_named, text, name)
    }

    private fun askRemove(model: SpeechModel, name: String) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(ctx.getString(R.string.voice_model_remove_title, name))
            .setMessage(ctx.getString(R.string.voice_model_remove_text, ctx.voiceSize(model.bytes)))
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(R.string.language_packs_remove) { _, _ -> models.remove(model) }
            .show()
    }

    private fun percent(state: State.Downloading): Int =
        if (state.total > 0) (state.done * PERCENT / state.total).toInt().coerceIn(0, PERCENT) else 0

    private fun figures(state: State.Downloading): String =
        if (state.done == 0L) ctx.getString(R.string.packs_downloading)
        else ctx.getString(R.string.downloads_figures, ctx.voiceSize(state.done), ctx.voiceSize(state.total), percent(state))

    @StringRes
    private fun text(problem: Problem): Int = when (problem) {
        Problem.NETWORK -> R.string.language_packs_network
        Problem.NO_SPACE -> R.string.language_packs_space
        Problem.BROKEN -> R.string.language_packs_broken
        Problem.NOT_REMOVED -> R.string.language_packs_not_removed
        Problem.SERVER -> R.string.language_packs_server
        Problem.WIFI -> R.string.language_packs_wifi
        Problem.OFFLINE -> R.string.language_packs_offline
        Problem.NEW_APP -> R.string.language_packs_new_app
        Problem.LIST_REFUSED -> R.string.language_packs_list_refused
        Problem.UNAVAILABLE -> R.string.voice_models_unavailable
    }

    /** A model only the catalogue knows has its name, and its languages, author and licence for what it does. */
    private val SpeechModel.title: String
        get() = when (this) {
            SpeechModel.RUSSIAN_ENGLISH -> ctx.getString(R.string.voice_model_ru_en)
            SpeechModel.RUSSIAN_ENGLISH_LIGHT -> ctx.getString(R.string.voice_model_ru_en_light)
            SpeechModel.HEBREW -> ctx.getString(R.string.voice_model_he)
            else -> ctx.voiceUnits(name)
        }

    private val SpeechModel.does: String
        get() = when (this) {
            SpeechModel.RUSSIAN_ENGLISH -> ctx.getString(R.string.voice_model_ru_en_does)
            SpeechModel.RUSSIAN_ENGLISH_LIGHT -> ctx.getString(R.string.voice_model_ru_en_light_does)
            SpeechModel.HEBREW -> ctx.getString(R.string.voice_model_he_does)
            else -> {
                val spoken = languages.joinToString { Locale.forLanguageTag(it).getDisplayLanguage(ctx.resources.configuration.locales[0]) }
                ctx.voiceUnits("$spoken · $author · $license")
            }
        }
    private companion object {
        const val PERCENT = 100
    }
}

/** "248 MB", so wrapped that it stays so in a Hebrew line. */
internal fun Context.voiceSize(bytes: Long): String = voiceUnits(size(bytes))

private fun Context.voiceUnits(text: String): String =
    BidiFormatter.getInstance(resources.configuration.locales[0]).unicodeWrap(text)
