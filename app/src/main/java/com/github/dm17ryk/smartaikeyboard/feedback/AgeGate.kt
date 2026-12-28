package com.github.dm17ryk.smartaikeyboard.feedback

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.settings.TypingPrefs
import java.util.concurrent.Executors

/** Where the age check (#451) stands for the opt-in data switches. */
enum class AgeState {
    /** Never answered, or answered for another age than the one asked now: the switches wait for it. */
    UNANSWERED,

    /** The user said they are at least the age asked: the switches can be turned on. */
    OLD_ENOUGH,

    /** The user said they are younger: the switches stay off until the answer is changed. */
    YOUNGER,

    /** Google Play says the user is under the age, whatever was answered: the switches stay off. */
    PLAY_UNDER_AGE,
}

/**
 * The age rule (#451): from what age the opt-in data switches may be turned on. Today one age
 * everywhere, 16, the highest age of consent in the EU (GDPR art. 8), with no per-country logic. A
 * per-country table would go in [minAgeFor] alone: every other part asks it.
 */
object AgeRule {
    /** The one age used everywhere today. */
    const val MIN_AGE = 16

    /** The age from which [country] (an ISO 3166 code, or null when not known) lets a user consent. */
    @Suppress("UNUSED_PARAMETER")
    fun minAgeFor(country: String?): Int = MIN_AGE

    /**
     * Where the check stands: [answer] and [askedAge] as stored ([RelayPrefs.ageAnswer],
     * [RelayPrefs.ageAsked]), [minAge] the age asked now, [playUnder] Google Play's signal (null: none).
     * "Old enough" holds while the age asked then is at least [minAge]; "younger" while it is at most
     * [minAge]. Any other answer counts as never given, so a changed age asks again.
     */
    fun state(answer: String?, askedAge: Int, minAge: Int, playUnder: Boolean?): AgeState = when {
        playUnder == true -> AgeState.PLAY_UNDER_AGE
        answer == RelayPrefs.AGE_OLD_ENOUGH && askedAge >= minAge -> AgeState.OLD_ENOUGH
        answer == RelayPrefs.AGE_YOUNGER && askedAge in 1..minAge -> AgeState.YOUNGER
        else -> AgeState.UNANSWERED
    }
}

/**
 * Google Play's age signal (#451): whether Play knows the user is under [minAge]. Null when it gives
 * no signal: outside Play, where no law asks for one, or before it answered.
 *
 * TODO(#451): Google Play Age Signals API. No dependency is added yet: wire it here, in the Play build
 * only, once it is available to this app and checked; a true result then forces every opt-in data
 * switch off ([AgeGate.enforce]), whatever the user declared.
 */
fun interface PlayAgeSignal {
    fun isUnder(minAge: Int): Boolean?

    companion object {
        /** No signal: the only one today. */
        val NONE = PlayAgeSignal { null }
    }
}

/**
 * The age check before the opt-in data switches (#451): "Send crash reports automatically",
 * "Anonymous typing stats", "Also send corrected words" and Debug mode's full log. None of them can be
 * turned on before the user said they are [AgeRule.MIN_AGE] or older; "younger", or Google Play saying
 * they are under it, turns them off and keeps them off. Typing itself never asks.
 *
 * An install that turned a switch on before this check keeps it as it was until it answers: Settings
 * asks once when Help & feedback opens ([needsQuestion]).
 *
 * The answer stays on the phone ([RelayPrefs]): it is never sent and never logged.
 */
object AgeGate {
    /** Google Play's age signal; tests set their own. See [PlayAgeSignal]. */
    @Volatile
    var playSignal: PlayAgeSignal = PlayAgeSignal.NONE

    /** Crash files are deleted off the main thread. */
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "age-gate").apply { isDaemon = true } }

    /** The age asked now. No country is used yet ([AgeRule.minAgeFor]). */
    @Suppress("UNUSED_PARAMETER")
    fun minAge(context: Context): Int = AgeRule.minAgeFor(country = null)

    fun state(context: Context): AgeState {
        val prefs = RelayPrefs(context)
        val min = minAge(context)
        return AgeRule.state(prefs.ageAnswer, prefs.ageAsked, min, playSignal.isUnder(min))
    }

    /** Whether an opt-in data switch may be turned on now. */
    fun allowsOptIn(context: Context): Boolean = state(context) == AgeState.OLD_ENOUGH

    /** Whether the switches are kept off: the user said "younger", or Google Play says so. */
    fun blocked(context: Context): Boolean = state(context).let { it == AgeState.YOUNGER || it == AgeState.PLAY_UNDER_AGE }

    /** Whether any opt-in data switch is on. */
    fun anyOn(context: Context): Boolean {
        val relay = RelayPrefs(context)
        return relay.autoSend || RelayLogs.statsOn(context) || DebugPrefs(context).enabled
    }

    /** An install with a switch on that never answered (one from before #451): Settings asks it once. */
    fun needsQuestion(context: Context): Boolean = state(context) == AgeState.UNANSWERED && anyOn(context)

    /** Stores the answer, for the age asked now; "younger" turns every switch off. */
    fun answer(context: Context, oldEnough: Boolean) {
        val prefs = RelayPrefs(context)
        prefs.ageAsked = minAge(context)
        prefs.ageAnswer = if (oldEnough) RelayPrefs.AGE_OLD_ENOUGH else RelayPrefs.AGE_YOUNGER
        enforce(context)
    }

    /**
     * Turns every opt-in data switch off when they must stay off ([blocked]); true when one was on.
     * Each goes off as its own switch turns it off: logs not sent yet are deleted, and so are crashes
     * kept only to be sent by themselves. "Suggest rude words" (#907), for adults, goes off too; it sends
     * nothing, so it does not count as one of the data switches.
     */
    fun enforce(context: Context): Boolean {
        if (!blocked(context)) return false
        TypingPrefs(context).apply { if (offerRudeWords) offerRudeWords = false }
        if (!anyOn(context)) return false
        val app = context.applicationContext
        val relay = RelayPrefs(app)
        if (relay.autoSend) {
            relay.autoSend = false
            work.execute { CrashCatcher.forgetUnoffered(app) }
        }
        if (RelayPrefs(app).logsAutoSend) RelayLogs.setStats(app, false)
        if (DebugPrefs(app).enabled) DebugLog.setEnabled(app, false)
        return true
    }
}
