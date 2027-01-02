package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguage
import com.github.dm17ryk.smartaikeyboard.ime.KeyboardLanguages
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import com.github.dm17ryk.smartaikeyboard.voice.AndroidSpeechService
import com.github.dm17ryk.smartaikeyboard.voice.MainVoiceTimer
import com.github.dm17ryk.smartaikeyboard.voice.SpeechService
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSource
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSupport
import com.github.dm17ryk.smartaikeyboard.voice.SpeechSupportCheck
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import com.github.dm17ryk.smartaikeyboard.voice.VoiceRoute
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnVoice
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale

/** The speech recognition the page asks about; the tests bring their own. */
internal var voicePageService: (Context) -> SpeechService = { AndroidSpeechService(it) }

/**
 * Settings > Voice typing (#948): which speech engine, whether audio may leave the phone, the microphone, and
 * what this phone can do for each keyboard language. The languages are asked from the phone each time the
 * page is shown, never kept in a list of ours (#53).
 */
internal fun voicePage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val prefs = VoicePrefs(ctx)
    val languages = VoiceLanguageRows(ctx, prefs)
    val microphone = ctx.column()

    fun showMicrophone() {
        microphone.removeAllViews()
        val on = ctx.voiceMicrophoneAllowed()
        microphone.addView(ctx.statusLine(if (on) R.string.voice_microphone_on else R.string.voice_microphone_off))
        val own = OwnVoice.listens(ctx)
        if (on && !prefs.agreed(own)) {
            val name = ctx.getString(if (own) R.string.voice_engine_own else R.string.voice_engine_phone)
            microphone.addView(ctx.row(
                ctx.statusLine(ctx.getString(R.string.voice_engine_not_set_up, name)),
                ctx.button(R.string.voice_allow) { host.open(SettingsPage.VOICE_CONSENT) },
            ))
        }
        microphone.addView(
            if (on) ctx.button(R.string.voice_microphone_stop) {
                // Android's permission stays, for My sounds; without the consent the keyboard does not listen.
                prefs.disclosureAccepted = false
                prefs.ownDisclosureAccepted = false
                showMicrophone()
            } else ctx.button(R.string.voice_allow) { host.open(SettingsPage.VOICE_CONSENT) },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT),
        )
    }

    val engine = VoiceEngineSection(ctx, prefs) {
        languages.ask()
        showMicrophone() // each engine has a yes of its own
    }
    val root = ctx.column {
        addView(ctx.note(R.string.voice_intro))

        addView(engine.view)

        addView(ctx.section(R.string.voice_microphone_section))
        addView(microphone)
        val typing = TypingPrefs(ctx)
        addView(ctx.switch(R.string.voice_above_keys, typing.micAboveKeys) { typing.micAboveKeys = it }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.note(R.string.voice_above_keys_note))

        addView(ctx.section(R.string.voice_privacy_section))
        addView(onlyOnPhoneSwitch(ctx, prefs) { languages.ask() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.note(R.string.voice_only_phone_note))

        addView(ctx.section(R.string.voice_languages_section))
        addView(ctx.note(R.string.voice_languages_note))
        addView(languages.view)
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) = languages.end()
        })
    }
    showMicrophone()
    languages.ask()
    return PageContent(root, onStart = {
        showMicrophone() // Android's own settings may have changed it meanwhile
        engine.show()
        languages.ask()
    })
}

/** Off only after the user agreed to the warning; back on at once. */
private fun onlyOnPhoneSwitch(ctx: Context, prefs: VoicePrefs, changed: () -> Unit): View {
    var asking = false
    lateinit var switch: com.google.android.material.materialswitch.MaterialSwitch
    switch = ctx.switch(R.string.voice_only_phone, prefs.onlyOnPhone) { on ->
        when {
            asking -> Unit
            on -> {
                prefs.onlyOnPhone = true
                changed()
            }
            else -> {
                // It stays on until the answer.
                asking = true
                switch.isChecked = true
                asking = false
                MaterialAlertDialogBuilder(ctx)
                    .setTitle(R.string.voice_online_title)
                    .setMessage(R.string.voice_online_text)
                    .setNegativeButton(R.string.voice_online_cancel, null)
                    .setPositiveButton(R.string.voice_online_agree) { _, _ ->
                        prefs.onlyOnPhone = false
                        asking = true
                        switch.isChecked = false
                        asking = false
                        changed()
                    }
                    .show()
            }
        }
    }
    return switch
}

/** A line for each keyboard language, with what this phone's recognizers say about it. */
private class VoiceLanguageRows(private val ctx: Context, private val prefs: VoicePrefs) {
    val view = ctx.column()

    /** The app's own languages, and those of the language packs that are on (#945). */
    private val codes = (KeyboardLanguage.all(ctx) + KeyboardLanguages(ctx).enabled()).map { it.id }.distinct()
    private val lines = codes.associateWith { code ->
        ctx.statusLine(rowText(code, R.string.voice_lang_checking)).also { view.addView(it) }
    }
    private var questions = emptyList<() -> Unit>()
    private var run = 0

    /** Asks each recognizer once: its answer lists every language it has. */
    fun ask() {
        end()
        val mine = run
        val service = voicePageService(ctx)
        val check = SpeechSupportCheck(service, MainVoiceTimer())
        val answers = mutableMapOf<SpeechSource, SpeechSupport>()
        val wanted = VoiceRoute.wantedTag(codes.firstOrNull() ?: return, Locale.getDefault(), AndroidSpeechService::regionOf)
        val open = mutableListOf<() -> Unit>()
        // With "Only on this phone" on the default service is not opened, not even to ask: it may go online. That it is there is said.
        val asked = if (prefs.onlyOnPhone) listOf(SpeechSource.ON_DEVICE) else SpeechSource.entries
        if (prefs.onlyOnPhone) {
            answers[SpeechSource.DEFAULT] = if (service.available(SpeechSource.DEFAULT)) SpeechSupport.Unknown else SpeechSupport.None
        }
        for (source in asked) {
            open += check.ask(source, wanted) { support ->
                if (mine != run) return@ask
                answers[source] = support
                if (answers.size == SpeechSource.entries.size) show(answers)
            }
        }
        questions = open
    }

    fun end() {
        run++
        questions.forEach { it() }
        questions = emptyList()
    }

    private fun show(answers: Map<SpeechSource, SpeechSupport>) {
        val here = answers.getValue(SpeechSource.ON_DEVICE)
        val default = answers.getValue(SpeechSource.DEFAULT)
        for ((code, line) in lines) {
            val route = VoiceRoute.choose(code, here, default, !prefs.onlyOnPhone, regionOf = AndroidSpeechService::regionOf)
            line.text = rowText(code, if (OwnVoice.listensTo(ctx, code)) R.string.voice_lang_own else voiceLanguageText(route))
        }
    }

    private fun rowText(code: String, @StringRes state: Int): String {
        val locale = ctx.resources.configuration.locales[0]
        val name = TranslateLogic.localName(code, locale).replaceFirstChar { it.titlecase(locale) }
        return ctx.getString(R.string.voice_lang_row, name, ctx.getString(state))
    }
}

/** What the page says about a language that voice typing would take [route] for. */
@StringRes
internal fun voiceLanguageText(route: VoiceRoute): Int = when (route) {
    is VoiceRoute.Listen -> when {
        !route.sure -> R.string.voice_lang_unknown
        route.source == SpeechSource.ON_DEVICE -> R.string.voice_lang_ready
        else -> R.string.voice_lang_online
    }
    is VoiceRoute.Download -> if (route.running) R.string.voice_lang_downloading else R.string.voice_lang_download
    VoiceRoute.NeedsOnline -> R.string.voice_lang_online_maybe
    VoiceRoute.NoLanguage, VoiceRoute.NoRecognizer -> R.string.voice_lang_none
}
