package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme
import com.github.dm17ryk.smartaikeyboard.voice.Recognizer
import com.github.dm17ryk.smartaikeyboard.voice.SpeechError
import com.github.dm17ryk.smartaikeyboard.voice.VoiceRoute
import com.github.dm17ryk.smartaikeyboard.voice.VoiceTyping.State

/**
 * The listening panel of voice typing (#948), in place of the keys: what is going on, the words as they are
 * understood, who listens (#1222), and one large button that starts and stops listening. When it cannot listen
 * it says why, with the one thing that helps ([VoiceMessage.help]) as a button. ABC goes back to the keys.
 */
class VoicePanelView(context: Context) : LinearLayout(context) {

    /** The large button: start, or stop when it listens. */
    var onMic: () -> Unit = {}
    var onHelp: (VoiceHelp) -> Unit = {}
    var onAbc: () -> Unit = {}
    /** Plays the tap vibration if the keyboard's vibration is on. */
    var feedback: (View) -> Unit = {}

    private var colors = PanelColors.DEFAULT
    private var active = false
    private var help: VoiceHelp? = null

    // Read out when it changes: "Listening" and every reason why not. The words themselves are not: a
    // screen reader speaking them would talk into the microphone.
    private val status = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = 4
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val words = TextView(context).apply {
        gravity = Gravity.CENTER
        textDirection = TEXT_DIRECTION_FIRST_STRONG
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.START // the newest words stay in sight
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_NONE
    }
    private val mic = ImageView(context).apply {
        setImageResource(R.drawable.ic_mic_24)
        scaleType = ImageView.ScaleType.CENTER
        setOnClickListener { feedback(it); onMic() }
    }
    private val helpButton = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        minHeight = dp(PanelControl.TOUCH_DP)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setOnClickListener { v -> help?.let { feedback(v); onHelp(it) } }
        PanelControl.describeAs(this, "android.widget.Button")
    }
    private val note = BarNote(context, mostLines = 3)
    private val abc = AbcButton(context) { feedback(it); onAbc() }

    init {
        orientation = VERTICAL
        val middle = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(6), dp(16), dp(2))
            addView(status, LayoutParams(MATCH, WRAP))
            addView(words, LayoutParams(MATCH, 0, 1f))
            addView(helpButton, LayoutParams(WRAP, dp(PanelControl.TOUCH_DP)))
            addView(mic, LayoutParams(dp(MIC_DP), dp(MIC_DP)))
        }
        addView(middle, LayoutParams(MATCH, 0, 1f))
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(BAR_DP)
            addView(abc, LayoutParams(WRAP, dp(BAR_DP)))
            addView(note, LayoutParams(0, WRAP, 1f))
        }, LayoutParams(MATCH, WRAP)) // higher with a large font: who listens is never cut short
        show(State.Off, "", onlyHere = false, online = false)
    }

    /**
     * Shows [state] for [language], a name as written inside a sentence. [onlyHere]: going online is ruled out in
     * this field whatever the settings say; [online]: the recognizer in use may send the audio. [recognizer]:
     * who listens, null while nobody does. [offer]: the size ("248 MB") of
     * Typegrain's own model for the language, when the user chose own recognition and does not have it yet (#999); it is
     * offered while nobody speaks and nothing else has to be done first. [ownReady]: such a model is on the phone, and
     * could take over from a recognizer of the phone that does not answer.
     */
    fun show(
        state: State, language: String, onlyHere: Boolean, online: Boolean, offer: String? = null,
        recognizer: Recognizer? = null, ownReady: Boolean = false,
    ) {
        val message = VoiceMessage.of(state, onlyHere)
        val text = context.getString(message.text, language)
        if (status.text.toString() != text) status.text = text
        words.text = when (state) {
            is State.Listening -> state.text
            is State.Finishing -> state.text
            else -> ""
        }
        val busy = state is State.Starting || state is State.Listening || state is State.Finishing
        help = message.help ?: when {
            ownReady && state == State.Failed(SpeechError.NOT_ANSWERING) -> VoiceHelp.USE_OWN
            offer != null && !busy -> VoiceHelp.OWN_MODEL
            else -> null
        }
        helpButton.visibility = if (help == null) GONE else VISIBLE
        help?.let { helpButton.text = if (it == VoiceHelp.OWN_MODEL) context.getString(it.label, offer) else context.getString(it.label) }
        // Something else has to be done first: no microphone to tap in vain.
        mic.visibility = if (message.canListen) VISIBLE else GONE
        active = state is State.Starting || state is State.Listening
        mic.isEnabled = state !is State.Finishing
        mic.contentDescription = context.getString(if (active) R.string.voice_stop else R.string.voice_start)
        note.text = if (!busy || recognizer == null) "" else {
            context.getString(if (online) R.string.voice_online_note else R.string.voice_on_phone_note, nameOf(recognizer))
        }
        paint()
    }

    private fun nameOf(recognizer: Recognizer): String = when (recognizer) {
        Recognizer.Own -> context.getString(R.string.app_name)
        is Recognizer.Phone -> recognizer.label ?: context.getString(R.string.voice_phone_recognizer)
    }

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle) {
        setBackgroundColor(theme.deck)
        colors = PanelColors.of(theme)
        abc.applyTheme(theme, keys)
        paint()
    }

    private fun paint() {
        status.setTextColor(colors.text)
        words.setTextColor(colors.text)
        note.setTextColor(colors.hint)
        helpButton.setTextColor(colors.accentText)
        PanelControl.setFace(
            helpButton, PanelControl.outline(helpButton, colors.accent, 0, filled = true), PanelControl.FILLED_PAD_DP,
        )
        mic.imageTintList = ColorStateList.valueOf(if (active) colors.accentText else colors.text)
        mic.alpha = if (mic.isEnabled) 1f else PanelControl.DISABLED_ALPHA
        val soft = colors.text and 0x00FFFFFF
        mic.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), circle(soft or 0x40000000))
            addState(intArrayOf(), circle(if (active) colors.accent else soft or 0x1A000000))
        }
    }

    private fun circle(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun dp(v: Int) = PanelControl.dp(this, v)

    private companion object {
        const val BAR_DP = 44
        const val MIC_DP = 64
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}

/** What the panel's second button does. */
enum class VoiceHelp(@StringRes val label: Int) {
    /** The page that says what the microphone is for, and asks for it. */
    ALLOW(R.string.voice_allow),
    DOWNLOAD(R.string.voice_download),
    SETTINGS(R.string.voice_open_settings),

    /** Typegrain's own model for the language can be downloaded: the settings page, where its Download is (#999). */
    OWN_MODEL(R.string.voice_own_offer),

    /** From the phone's recognizer, which does not answer, to Typegrain's own, whose model is here (#1222). */
    USE_OWN(R.string.voice_use_own),
}

/** What the panel says for a state ([text] may name the language), and what the user can do about it. */
internal data class VoiceMessage(@StringRes val text: Int, val help: VoiceHelp? = null, val canListen: Boolean = true) {
    companion object {
        fun of(state: State, onlyHere: Boolean): VoiceMessage = when (state) {
            State.Off -> VoiceMessage(R.string.voice_tap_to_speak)
            State.Starting -> VoiceMessage(R.string.voice_starting)
            is State.Listening -> VoiceMessage(R.string.voice_listening)
            is State.Finishing -> VoiceMessage(R.string.voice_finishing)
            State.NeedsPermission -> NEEDS_PERMISSION
            is State.Unavailable -> of(state.route, onlyHere)
            is State.Failed -> of(state.error)
        }

        private fun of(route: VoiceRoute, onlyHere: Boolean): VoiceMessage = when (route) {
            is VoiceRoute.Listen -> VoiceMessage(R.string.voice_starting)
            is VoiceRoute.Download ->
                if (route.running) VoiceMessage(R.string.voice_downloading)
                // Download asks again, after a Cancel too.
                else if (route.asked) VoiceMessage(R.string.voice_download_asked, VoiceHelp.DOWNLOAD, canListen = false)
                else VoiceMessage(R.string.voice_download_offer, VoiceHelp.DOWNLOAD, canListen = false)
            VoiceRoute.NeedsOnline ->
                if (onlyHere) VoiceMessage(R.string.voice_private_only_phone, canListen = false)
                else VoiceMessage(R.string.voice_needs_online, VoiceHelp.SETTINGS, canListen = false)
            VoiceRoute.NoLanguage -> VoiceMessage(R.string.voice_no_language, canListen = false)
            VoiceRoute.NoRecognizer -> VoiceMessage(R.string.voice_no_recognizer, canListen = false)
        }

        private fun of(error: SpeechError): VoiceMessage = when (error) {
            SpeechError.NOTHING_HEARD -> VoiceMessage(R.string.voice_nothing_heard)
            SpeechError.NOT_ANSWERING -> VoiceMessage(R.string.voice_not_answering)
            SpeechError.NO_NETWORK -> VoiceMessage(R.string.voice_no_network)
            SpeechError.LANGUAGE_NOT_SUPPORTED, SpeechError.LANGUAGE_NOT_DOWNLOADED ->
                VoiceMessage(R.string.voice_no_language, VoiceHelp.SETTINGS)
            SpeechError.NO_PERMISSION -> NEEDS_PERMISSION
            SpeechError.MICROPHONE -> VoiceMessage(R.string.voice_microphone_busy)
            SpeechError.BUSY -> VoiceMessage(R.string.voice_busy)
            SpeechError.NO_RECOGNIZER -> VoiceMessage(R.string.voice_no_recognizer)
            SpeechError.CUT_SHORT -> VoiceMessage(R.string.voice_cut_short)
            SpeechError.SERVICE -> VoiceMessage(R.string.voice_failed)
        }

        private val NEEDS_PERMISSION = VoiceMessage(R.string.voice_needs_permission, VoiceHelp.ALLOW, canListen = false)
    }
}
