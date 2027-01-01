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

        /** The user has read what the microphone is for, and Android allows it. */
        val microphoneAllowed: Boolean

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

        /** Stopped by the user: the last words are still on their way. */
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
    private var questions = mutableListOf<() -> Unit>()

    /** The language the user was last listened to in ("tr-TR"); null before that. The keyboard's own may have changed since. */
    var spoken: String? = null
        private set

    /** What the recognizers said last, while the keyboard runs: with the language in it, listening starts at once. */
    private val known = mutableMapOf<SpeechSource, SpeechSupport.Known>()

    /** The [SpeechService.setup] that [known] is of. */
    private var knownSetup: Any = service.setup

    /** Every start is a new one: what an older one still hears of is let go. */
    private var run = 0

    /** Whether voice typing is offered in this field at all. */
    val offered: Boolean get() = host.privacy.voice

    private val onlineAllowed: Boolean get() = host.onlineConsent && !host.incognito && host.privacy.remembers

    /** Whether [source] may listen as things are now: they may have changed since the mic was tapped. */
    private fun mayListen(source: SpeechSource): Boolean =
        offered && host.microphoneAllowed && (source != SpeechSource.DEFAULT || onlineAllowed)

    /** The mic was tapped: listens in the keyboard's language, or says what is missing. */
    fun start() {
        drop()
        if (!offered) return tell(State.Off)
        if (!host.microphoneAllowed) return tell(State.NeedsPermission)
        val mine = ++run
        val language = host.language
        tell(State.Starting)
        val online = onlineAllowed
        val setup = service.setup
        if (setup != knownSetup) known.clear()
        knownSetup = setup
        val here = known[SpeechSource.ON_DEVICE]
        if (here != null) {
            val route = route(language, here, SpeechSupport.None, false)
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
                decide(language, answers, online && onlineAllowed)
            }
            if (mine == run && session == null) questions += end else end()
        }
    }

    private fun route(language: String, onDevice: SpeechSupport, default: SpeechSupport, online: Boolean) =
        VoiceRoute.choose(language, onDevice, default, online, regionOf = regionOf)

    private fun decide(language: String, answers: Map<SpeechSource, SpeechSupport>, online: Boolean) {
        val here = answers[SpeechSource.ON_DEVICE] ?: return
        val default = answers[SpeechSource.DEFAULT]
        val route = if (default != null) route(language, here, default, online) else {
            // The default service has not answered yet; it is not needed when the phone's own will do.
            route(language, here, SpeechSupport.None, false).takeIf { it is VoiceRoute.Listen } ?: return
        }
        // Otherwise a second answer may still bring the language.
        if (route is VoiceRoute.Listen) listen(route) else tell(State.Unavailable(route))
    }

    private fun listen(route: VoiceRoute.Listen) {
        endQuestions()
        if (!mayListen(route.source)) return cancel()
        val mine = run
        source = route.source
        spoken = route.language
        val started = VoiceSession(service, timer, route.source, route.language, object : VoiceSession.Listener {
            override fun onListening() {
                if (mine == run && state !is State.Finishing) tell(State.Listening(""))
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
                // The recognizer's list was wrong, or is out of date: it is asked again next time.
                if (error == SpeechError.LANGUAGE_NOT_SUPPORTED || error == SpeechError.LANGUAGE_NOT_DOWNLOADED) known.clear()
                tell(if (error == null) State.Off else State.Failed(error))
            }
        }, mayListen = { mayListen(route.source) }, log = log)
        session = started
        started.start()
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
}
