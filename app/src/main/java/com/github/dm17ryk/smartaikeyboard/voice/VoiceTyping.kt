package com.github.dm17ryk.smartaikeyboard.voice

import com.github.dm17ryk.smartaikeyboard.ime.FieldPrivacy

/**
 * Voice typing in the open field (#947): from the tap on the mic, through the question what this phone can
 * do, to each segment put into the text. It holds no text itself but the words being spoken, for the panel
 * ([State.Listening]); a segment goes to [Host.insert] at once.
 *
 * - Never in a password field.
 * - The default service, which may go online, only with the user's consent, and never in incognito or in a
 *   field that asks for no learning (a browser's private tab, a secret chat): there only on this phone.
 * - It ends with its field ([fieldGone]): what was being said is dropped, never written into another one.
 */
class VoiceTyping(
    private val service: SpeechService,
    private val timer: VoiceTimer,
    private val host: Host,
    private val regionOf: (String) -> String = { "" },
    private val log: (List<Pair<String, Any?>>) -> Unit = {},
) {
    interface Host {
        /** The keyboard's language now ("en"). */
        val language: String
        val privacy: FieldPrivacy
        val incognito: Boolean

        /** The user agreed that the audio may leave the phone ("Only on this phone" is off). */
        val onlineConsent: Boolean

        /**
         * The user has read what the microphone is for, with the engine that [listens], or that would listen to [language] when
         * nobody does yet, and Android allows it.
         */
        fun microphoneAllowed(language: String, listens: Recognizer?): Boolean

        /** The screen is on: with it off nobody sees that the microphone is. */
        val screenOn: Boolean get() = true

        /** Puts a segment into the field at the cursor; false when there is none to write to. */
        fun insert(segment: String): Boolean

        fun changed(state: State)
    }

    sealed interface State {
        data object Off : State

        /** The microphone is not allowed yet. */
        data object NeedsPermission : State

        /** This phone is asked what it can do, or the microphone opens. */
        data object Starting : State

        /** The user may speak; [text] is what was understood of the segment so far. */
        class Listening(val text: String) : State

        /** Stopped by the user, or the microphone was taken away: the last words are still on their way. */
        class Finishing(val text: String) : State

        /** It cannot listen: [route] says why, and what would help. */
        data class Unavailable(val route: VoiceRoute) : State

        data class Failed(val error: SpeechError) : State
    }

    var state: State = State.Off
        private set

    private val check = SpeechSupportCheck(service, timer)
    private var session: VoiceSession? = null
    private var source: SpeechSource? = null

    /** Who listens now; null while nobody does. */
    var recognizer: Recognizer? = null
        private set

    /** Who listened last, also once it ended. */
    private var heardBy: Recognizer? = null

    /** The phone's recognizer is of no use for the language: Typegrain's own would help, unless it is the one that failed. */
    val phoneIsStuck: Boolean get() = when (val now = state) {
        is State.Failed -> now.error in STUCK && heardBy != Recognizer.Own
        is State.Unavailable -> now.route == VoiceRoute.NoLanguage || now.route == VoiceRoute.NeedsOnline
        else -> false
    }

    /** How many listenings in a row gave sound to the same recognizer of the phone, in the same language, and got no word back. */
    private var mute = 0
    private var muteOf: Pair<Recognizer, String>? = null
    private var questions = mutableListOf<() -> Unit>()

    /** The language the user was last listened to in ("tr-TR"); null before that. The keyboard's own may have changed since. */
    var spoken: String? = null
        private set

    /** What the recognizers said last, while the keyboard runs: with the language in it, listening starts at once. */
    private val known = mutableMapOf<SpeechSource, SpeechSupport.Known>()

    /**
     * The languages that the phone's own recognizer turned out not to have, where it does not say what it has (before
     * Android 13, or no answer), and when: another way is taken at once. Forgotten after [MISSING_MS], or when there is no
     * other way, as the user may have added the language since.
     */
    private val missing = mutableMapOf<String, Long>()

    /** The [SpeechService.setup] that [known] is of. */
    private var knownSetup: Any = service.setup

    /** Every start is a new one: what an older one still hears of is let go. */
    private var run = 0

    /** Whether voice typing is offered in this field at all. */
    val offered: Boolean get() = host.privacy.voice

    private val onlineAllowed: Boolean get() = host.onlineConsent && !host.incognito && host.privacy.remembers

    /** Whether [source] may listen as things are now: they may have changed since the mic was tapped. */
    private fun mayListen(source: SpeechSource): Boolean =
        offered && host.microphoneAllowed(host.language, recognizer) && host.screenOn && (source != SpeechSource.DEFAULT || onlineAllowed)

    /** The mic was tapped: listens in the keyboard's language, or says what is missing. */
    fun start() = start(without = null)

    /** [without]: the language in which the phone's own recognizer just failed at this tap, so it is not taken again. */
    private fun start(without: String?) {
        drop()
        if (!offered) return tell(State.Off)
        if (!host.microphoneAllowed(host.language, null)) return tell(State.NeedsPermission)
        val mine = ++run
        val language = host.language
        tell(State.Starting)
        val online = onlineAllowed
        val setup = service.setup
        if (setup != knownSetup) {
            known.clear()
            missing.clear()
        }
        knownSetup = setup
        val here = known[SpeechSource.ON_DEVICE]
        if (here != null) {
            val route = route(language, here, SpeechSupport.None, false, without)
            if (route is VoiceRoute.Listen) return listen(route)
        }
        val answers = mutableMapOf<SpeechSource, SpeechSupport>()
        // Not asked about when it may not be used; that it is there is still said.
        if (!online) {
            answers[SpeechSource.DEFAULT] = if (service.available(SpeechSource.DEFAULT)) SpeechSupport.Unknown else SpeechSupport.None
        }
        val asked = if (online) SpeechSource.entries else listOf(SpeechSource.ON_DEVICE)
        for (source in asked) {
            if (mine != run || session != null) return
            val end = check.ask(source, VoiceRoute.wantedTag(language, java.util.Locale.getDefault(), regionOf)) { support ->
                if (mine != run || session != null) return@ask
                answers[source] = support
                if (support is SpeechSupport.Known) known[source] = support
                // What was allowed at the tap may not be any more (incognito was switched on meanwhile).
                decide(language, answers, online && onlineAllowed, without)
            }
            if (mine == run && session == null) questions += end else end()
        }
    }

    private fun route(language: String, onDevice: SpeechSupport, default: SpeechSupport, online: Boolean, without: String?): VoiceRoute {
        val wanted = VoiceRoute.wantedTag(language, java.util.Locale.getDefault(), regionOf)
        val isMissing = onDevice == SpeechSupport.Unknown && missing[wanted].let { it != null && timer.now() - it < MISSING_MS }
        fun choose(onDevice: SpeechSupport) = VoiceRoute.choose(language, onDevice, default, online, regionOf = regionOf)
        val route = choose(onDevice)
        val isHere = route is VoiceRoute.Listen && route.source == SpeechSource.ON_DEVICE
        return if (isHere && (isMissing || wanted == without)) choose(SpeechSupport.Known(SpeechLanguages())) else route
    }

    private fun decide(language: String, answers: Map<SpeechSource, SpeechSupport>, online: Boolean, without: String?) {
        val here = answers[SpeechSource.ON_DEVICE] ?: return
        val default = answers[SpeechSource.DEFAULT]
        val route = if (default != null) route(language, here, default, online, without) else {
            // The default service has not answered yet; it is not needed when the phone's own will do.
            route(language, here, SpeechSupport.None, false, without).takeIf { it is VoiceRoute.Listen } ?: return
        }
        if (route == VoiceRoute.NoLanguage) missing.clear()
        // Otherwise a second answer may still bring the language.
        if (route is VoiceRoute.Listen) listen(route) else tell(State.Unavailable(route))
    }

    private fun listen(route: VoiceRoute.Listen) {
        endQuestions()
        val who = service.recognizer(route.source, route.language)
        recognizer = who
        if (!mayListen(route.source)) return cancel()
        val mine = run
        source = route.source
        spoken = route.language
        heardBy = who
        var ending: VoiceSession? = null
        val started = VoiceSession(service, timer, route.source, route.language, object : VoiceSession.Listener {
            override fun onListening() {
                if (mine == run && state !is State.Finishing) tell(State.Listening(""))
            }

            override fun onReopening() {
                if (mine == run) tell(State.Starting)
            }

            override fun onWriting() {
                if (mine == run) tell(State.Finishing((state as? State.Listening)?.text.orEmpty()))
            }

            override fun onPartial(text: String) {
                if (mine != run) return
                tell(if (state is State.Finishing) State.Finishing(text) else State.Listening(text))
            }

            override fun onSegment(text: String) {
                if (mine != run) return
                if (!host.insert(text)) return cancel()
                if (mine == run && state is State.Listening) tell(State.Listening(""))
            }

            override fun onEnd(error: SpeechError?) {
                if (mine != run) return
                session = null
                source = null
                recognizer = null
                val told = if (ending?.let { isMute(it, who, route.language, error) } == true) SpeechError.NOT_ANSWERING else error
                // The recognizer's list was wrong, or is out of date: it is asked again next time.
                if (error == SpeechError.LANGUAGE_NOT_SUPPORTED || error == SpeechError.LANGUAGE_NOT_DOWNLOADED) {
                    known.clear()
                    if (!route.sure && route.source == SpeechSource.ON_DEVICE) {
                        missing[route.language] = timer.now()
                        // The same tap goes on another way, if there is one; not when the user is done already.
                        if (state !is State.Finishing) return start(without = route.language)
                    }
                }
                tell(if (told == null) State.Off else State.Failed(told))
            }
        }, mayListen = { mayListen(route.source) }, recognizer = who, log = log)
        ending = started
        session = started
        started.start()
    }

    /**
     * Notes how [ended] went; true when the phone's recognizer does not answer: [MUTE_LISTENINGS] in a row had sound
     * and no word. The user's own stop is such an end too; an error with another reason is not, nor is silence.
     */
    private fun isMute(ended: VoiceSession, who: Recognizer, language: String, error: SpeechError?): Boolean {
        val isMute = who is Recognizer.Phone && ended.sound && !ended.wrote && (error == null || error == SpeechError.NOTHING_HEARD)
        val of = who to language
        mute = if (!isMute) 0 else if (of == muteOf) mute + 1 else 1
        muteOf = of
        return mute >= MUTE_LISTENINGS
    }

    /** The recognizer listening now may send the audio away. */
    val online: Boolean get() = source == SpeechSource.DEFAULT

    /** Whether going online is ruled out here whatever the consent: in incognito and in private fields. */
    val onlyHere: Boolean get() = host.incognito || !host.privacy.remembers

    /** The user wants the language the panel offers. It is said to download only once the phone says so ([DownloadReport]). */
    fun download() {
        val route = (state as? State.Unavailable)?.route as? VoiceRoute.Download ?: return
        if (route.running) return
        val mine = run
        tell(State.Unavailable(route.copy(asked = true)))
        val asked = service.download(route.source, route.language) { if (mine == run) downloadReported(route, it) }
        if (!asked) tell(State.Failed(SpeechError.SERVICE))
    }

    private fun downloadReported(route: VoiceRoute.Download, report: DownloadReport) {
        when (report) {
            DownloadReport.RUNNING -> tell(State.Unavailable(route.copy(running = true, asked = false)))
            DownloadReport.FAILED -> tell(State.Unavailable(route.copy(running = false, asked = false)))
            DownloadReport.DONE -> {
                known.clear()
                missing.clear()
                tell(State.Off) // it listens at a tap, never by itself
            }
        }
    }

    /** The user is done: the last words still come. */
    fun stop() {
        val running = session ?: return cancel()
        val shown = state
        if (shown is State.Listening) tell(State.Finishing(shown.text))
        running.stop()
    }

    /** Ends at once; words not yet in the text are dropped. */
    fun cancel() {
        drop()
        tell(State.Off)
    }

    /** The field closed, changed, or the keyboard went out of sight: the microphone is off from here on. */
    fun fieldGone() = cancel()

    /**
     * Incognito, the consent or the field's privacy changed: listening that is no longer allowed ends. While
     * the phone is still asked, the answers are judged by what is allowed when they come ([decide]).
     */
    fun privacyChanged() {
        if (state == State.Off) return
        if (!mayListen(source ?: SpeechSource.ON_DEVICE)) cancel()
    }

    private fun drop() {
        run++
        endQuestions()
        session?.cancel()
        session = null
        source = null
        recognizer = null
    }

    private fun endQuestions() {
        val open = questions
        questions = mutableListOf()
        open.forEach { it() }
    }

    private fun tell(next: State) {
        if (next == state) return
        state = next
        host.changed(next)
    }

    internal companion object {
        /** One may be a mumble. */
        private const val MUTE_LISTENINGS = 2

        /** How long a language is taken for missing: the user may be adding it in the phone's settings. */
        const val MISSING_MS = 5 * 60_000L

        private val STUCK = setOf(SpeechError.NOT_ANSWERING, SpeechError.LANGUAGE_NOT_SUPPORTED, SpeechError.LANGUAGE_NOT_DOWNLOADED)
    }
}
