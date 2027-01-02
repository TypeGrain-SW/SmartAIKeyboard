package com.github.dm17ryk.smartaikeyboard.voice.own

import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.Casing

/**
 * What [OwnSpeech] tells while it listens. Every [Began] is followed by one [Final], unless listening is
 * cancelled or fails. The texts are not in toString, so that no log can hold them by mistake.
 */
sealed interface SpeechEvent {
    /** The user began to speak. */
    data object Began : SpeechEvent

    /** The piece being spoken, as understood so far; only from models with live text. */
    class Live(val text: String) : SpeechEvent {
        override fun toString() = "Live"
    }

    /** The piece is complete. Blank when nothing was understood: a cough, a door. */
    class Final(val text: String) : SpeechEvent {
        override fun toString() = "Final"
    }

    /**
     * Nobody has spoken for [OwnSpeech.SILENCE_MS], by the speech detector, or the microphone gave nothing but zeros for
     * [OwnSpeech.DEAD_MS], or no new text has come of the speech for [OwnSpeech.NO_TEXT_MS], and no more sound waits; told
     * once until the next [Began]. Listening goes on.
     */
    data object Silence : SpeechEvent

    /** Everything said before [Listening.finish] is told. The last event. */
    data object Ended : SpeechEvent

    /** It did not work. The last event. */
    data class Failed(val why: Refusal) : SpeechEvent
}

/** Why own recognition cannot be used. */
enum class Refusal {
    /** The phone has another processor, or the app came without the library: never on this phone. */
    NO_LIBRARY,

    /** The phone has too little memory for the model: never on this phone. */
    SMALL_PHONE,

    /** Too little memory is free now. */
    NO_MEMORY_NOW,

    /** A file of the model is not there. */
    NO_MODEL,

    /** A file of the model is not the one it should be. */
    WRONG_FILES,

    /** The model did not load, or stopped working. */
    BROKEN,

    /** The phone is too slow: more than [OwnSpeech.BEHIND_MS] of speech waits to be recognized. */
    TOO_SLOW,
}

/** One time of listening. The calls return at once, on any thread. */
interface Listening {
    /** The next sound of the microphone: 16,000 samples a second, one channel, -1 to 1. It is copied. */
    fun feed(samples: FloatArray, count: Int = samples.size)

    /** The same as 16-bit samples, as AudioRecord gives them. */
    fun feed(samples: ShortArray, count: Int = samples.size)

    /** The user is done: what was said is still recognized and told, then [SpeechEvent.Ended]. */
    fun finish()

    /** Ends at once. Called on the thread of the events, no event comes after it. */
    fun cancel()
}

/**
 * The user's own words, which the recognizer should know. [read] is called once at most, off the main thread. The
 * words that are [blocked] (Never suggest) are left out, also those that came on that list since (#1222).
 */
class Hints(
    read: () -> List<String> = { emptyList() },
    private val casing: Casing = Casing.PLAIN,
    private val blocked: () -> BlockedWords = { BlockedWords.EMPTY },
    /** Whether a word, in small letters, is in the dictionary: such a word is never replaced. Called off the main thread. */
    val isWord: (String) -> Boolean = { true },
) {
    constructor(words: List<String>, blocked: () -> BlockedWords = { BlockedWords.EMPTY }, isWord: (String) -> Boolean = { true }) :
        this({ words }, blocked = blocked, isWord = isWord)

    /** With the blocked ones: what the user says is still a word. */
    val learned: List<String> by lazy(read)
    private var left: List<String>? = null
    private var leftFor: BlockedWords? = null

    /** What a recognizer may prefer or put in now; the same list until it has other words. */
    val words: List<String>
        @Synchronized get() {
            val now = blocked()
            val before = left
            if (before != null && now === leftFor) return before
            leftFor = now
            val next = learned.filterNot { now.hits(it, casing) }
            return if (next == before) before else next.also { left = it }
        }

    fun isBlocked(word: String): Boolean = blocked().hits(word, casing)
}
