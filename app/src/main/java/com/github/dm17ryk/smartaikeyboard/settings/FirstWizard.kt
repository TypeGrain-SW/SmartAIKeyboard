package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.AgeState
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.feedback.RelayPrefs
import java.util.Locale

/** The pages of the first start's wizard (#1180), in order. */
enum class WizardPage {
    /** Turn the keyboard on and choose it. */
    KEYBOARD,
    LANGUAGES,
    /** Sound, vibration, key size and skin. */
    FEEL,
    /** Crash reports, typing stats and corrected words, asked with one tap. Only in a build with a crash relay. */
    HELP,
    /** A field to try the keyboard, and what is on. */
    READY;

    companion object {
        fun of(relayAvailable: Boolean): List<WizardPage> = entries.filter { it != HELP || relayAvailable }
    }
}

/**
 * The first start's wizard (#1180): when it opens by itself, and on which page. It stands in place of the three
 * pages that opened by themselves before it (the tutorial #114, the help step #260, the typing logs' step #455)
 * and reads their states, so an install or a move from before it (#456) needs no conversion:
 *
 * - all three waiting, a fresh install: the wizard from its first page, or from the page it was left on when the
 *   app was closed in the middle;
 * - the tutorial seen but a later step still waiting: only that part, [WizardPage.HELP], once the keyboard is
 *   turned on and chosen, as those steps did. With nothing left to ask there, the first start is over;
 * - nothing waiting: never. So nobody who already uses the keyboard is interrupted.
 *
 * It is over ([finish]) when its last page is reached: [WizardPage.HELP] was answered then, with Not now too. Left with
 * Back before that ([leave]), only that page is still asked, at the next start. Seen and left without an answer on two
 * visits ([HelpAsked]), it counts as Not now.
 */
class FirstWizard(private val store: Store) {

    interface Store : HelpStep.Store, LogsOffer.Store, TutorialStep.Store {
        /** The page the wizard was on, while it is not over. */
        var wizardPage: WizardPage?

        /** How far asking [WizardPage.HELP] has come; null while it was not seen yet. */
        var helpAsked: HelpAsked?

        /**
         * The languages are still to be set from the phone's ([WizardPage.LANGUAGES]); false for a keyboard that was in
         * use before the wizard, null while it has not looked. Kept here, as the app may be closed on the way.
         */
        var languagesDue: Boolean?
    }

    /** [WizardPage.HELP] was seen on a visit; left without an answer then; seen on another visit too. */
    enum class HelpAsked { SEEN, LEFT, SEEN_AGAIN }

    /** Something of the first start is still to be shown. */
    val waits: Boolean get() = store.state == HelpStep.State.PENDING || store.logsOffer == LogsOffer.State.PENDING

    /**
     * The page to open on now, or null. [helpOpen]: the build can send, and something on [WizardPage.HELP] is
     * not on yet.
     */
    fun start(keyboardReady: Boolean, helpOpen: Boolean): WizardPage? {
        if (!waits) return null
        // A new visit: the last one ended without an answer.
        when (store.helpAsked) {
            HelpAsked.SEEN -> store.helpAsked = HelpAsked.LEFT
            HelpAsked.SEEN_AGAIN -> {
                finish()
                return null
            }
            HelpAsked.LEFT, null -> Unit
        }
        if (store.state == HelpStep.State.PENDING && store.tutorial == TutorialStep.State.PENDING) {
            // Decided on the first look: later the wizard's own first page has turned the keyboard on.
            if (store.languagesDue == null) store.languagesDue = !keyboardReady
            return store.wizardPage ?: WizardPage.KEYBOARD
        }
        if (!keyboardReady) return null
        if (helpOpen) return WizardPage.HELP
        finish()
        return null
    }

    /** True once, when the languages are still to be set. */
    fun takeLanguagesDue(): Boolean = (store.languagesDue == true).also { if (it) store.languagesDue = false }

    /** The wizard shows [page]: a later start goes on from there; the last page ends it. */
    fun shown(page: WizardPage) {
        if (!waits) return
        if (page == WizardPage.HELP) {
            store.helpAsked = when (store.helpAsked) {
                null, HelpAsked.SEEN -> HelpAsked.SEEN
                HelpAsked.LEFT, HelpAsked.SEEN_AGAIN -> HelpAsked.SEEN_AGAIN
            }
        }
        if (page == WizardPage.READY) finish() else store.wizardPage = page
    }

    /** Left with Back out of its first page: the rest counts as seen, and [WizardPage.HELP] is asked at a later start. */
    fun leave() {
        if (!waits) return
        store.tutorial = TutorialStep.State.DONE
        store.wizardPage = null
        // Dismissed: the keyboard is used with what it has, and opening the wizard again later changes nothing by itself.
        store.languagesDue = false
    }

    /** The first start is over: the wizard never opens by itself again. */
    fun finish() {
        store.state = HelpStep.State.DONE
        store.logsOffer = LogsOffer.State.DONE
        store.tutorial = TutorialStep.State.DONE
        store.wizardPage = null
        store.helpAsked = null
        store.languagesDue = false
    }
}

/** What [WizardPage.HELP] asks for. */
enum class HelpKind { CRASHES, STATS, WORDS }

/**
 * The wizard's consents (#1180). They write what the switches of Help & feedback and their dialogs write, through
 * the same calls: the page itself says what is sent, so no dialog follows. Only [agree] turns anything on. What the
 * page offered (all that [isOn] denies) and the answer does not take is switched off, also where a switch was left on
 * from an older consent: otherwise a newer consent to another kind would set it going again.
 */
internal object WizardConsents {

    /** Whether [kind] is on, under the consent asked today: one agreed to in an older version is asked again. */
    fun isOn(context: Context, kind: HelpKind): Boolean = when (kind) {
        HelpKind.CRASHES -> RelayPrefs(context).let { it.autoSend && it.consent }
        HelpKind.STATS -> RelayLogs.statsOn(context) && !RelayLogs.needsStatsConsent(context)
        HelpKind.WORDS -> RelayLogs.wordsSent(context)
    }

    /** Whether the user said they are too young, or Google Play says so: nothing can be turned on here then. */
    fun blocked(context: Context): Boolean = AgeGate.blocked(context)

    /**
     * The user tapped the button that says they agree and are old enough: stores the age answer and turns on
     * [kinds]; one already on stays as it was, and one offered but not in [kinds] is switched off first. The corrected
     * words go on top of the stats, never alone. False, and nothing on, when the age check does not allow it.
     */
    fun agree(context: Context, kinds: Set<HelpKind>): Boolean {
        if (!RelayLogs.available || kinds.isEmpty() || blocked(context)) return false
        if (AgeGate.state(context) != AgeState.OLD_ENOUGH) AgeGate.answer(context, oldEnough = true)
        if (!AgeGate.allowsOptIn(context)) return false
        switchOff(context, offered(context) - kinds)
        if (HelpKind.CRASHES in kinds && !isOn(context, HelpKind.CRASHES)) turnOnCrashReports(context)
        if (HelpKind.STATS in kinds && !isOn(context, HelpKind.STATS)) {
            RelayLogs.setStats(context, true)
            FirstRunHelp.logsOffer(context).noteStatsOn()
        }
        if (HelpKind.WORDS in kinds && isOn(context, HelpKind.STATS) && !isOn(context, HelpKind.WORDS)) RelayLogs.setWords(context, true)
        return true
    }

    /** "Not now": nothing the page offered goes from now on; what was on already stays. */
    fun notNow(context: Context) = switchOff(context, offered(context))

    /** What the page asks about: everything not on under today's consent. */
    private fun offered(context: Context): Set<HelpKind> = HelpKind.entries.filter { !isOn(context, it) }.toSet()

    /**
     * Switches [kinds] off as their own switches in Help & feedback do: their logs waiting on the phone are deleted,
     * and crashes kept only to be sent by themselves. The words first: the stats take them along anyway.
     */
    private fun switchOff(context: Context, kinds: Set<HelpKind>) {
        if (HelpKind.WORDS in kinds) RelayLogs.setWords(context, false)
        if (HelpKind.STATS in kinds) RelayLogs.setStats(context, false)
        if (HelpKind.CRASHES in kinds && RelayPrefs(context).autoSend) turnOffCrashReports(context)
    }

    /** The user said they are younger: stored as the age question stores it, which keeps everything off. */
    fun younger(context: Context) = AgeGate.answer(context, oldEnough = false)
}

/** What agreeing to "Send crash reports automatically" writes, in Help & feedback and in the wizard (#1180) alike. */
internal fun turnOnCrashReports(context: Context) {
    val prefs = RelayPrefs(context)
    prefs.consent = true
    // Only crashes from now on are sent by themselves (#248).
    prefs.autoSendSince = System.currentTimeMillis()
    prefs.autoSend = true
}

/**
 * The languages the wizard turns on for a new user: the phone's own that the keyboard has ([available], ids), in
 * the phone's order, and English after them, as addresses and passwords need Latin letters.
 */
internal fun languagesForPhone(phone: List<Locale>, available: List<String>): List<String> =
    (phone.map { it.toLanguageTag().substringBefore('-') } + "en").distinct().filter { it in available }

/** Where the open wizard stands; kept in the screen's saved state, for a rotation or a process stopped meanwhile. */
object WizardUi {
    var page = WizardPage.KEYBOARD
        private set

    /** The page this visit began on: Back goes no further back, to pages dismissed on an earlier visit. */
    private var first = WizardPage.KEYBOARD

    /** Choose was tapped on [WizardPage.HELP], and what is ticked there. */
    internal var choosing = false
    internal val ticked = mutableSetOf<HelpKind>()

    /** The strengths of sound and vibration before [WizardPage.FEEL] switched them off; 0 when it did not. */
    internal var volumeBefore = 0
    internal var hapticBefore = 0

    /** When the open page came. */
    private var cameAt = 0L

    internal fun pageCame() {
        cameAt = SystemClock.uptimeMillis()
    }

    /** False for a moment after a page came: the second tap of a double tap must not act on what the first one brought. */
    internal val settled: Boolean get() = SystemClock.uptimeMillis() - cameAt >= SETTLE_MS

    /** Android's list of keyboards was opened from [WizardPage.KEYBOARD]: its picker opens by itself, once, when the keyboard is on. */
    internal var pickerDue = false

    /** Android's list of keyboards was opened and the keyboard is not on yet (#1243): [WizardPage.KEYBOARD] says what to tap there. */
    internal var listOpened = false

    val pages: List<WizardPage> get() = WizardPage.of(CrashRelay.available)

    fun open(at: WizardPage) {
        go(at)
        first = page
        volumeBefore = 0
        hapticBefore = 0
    }

    /** To [to]; nothing stays ticked from an earlier visit of a page. A page this build does not have gives way to the last. */
    internal fun go(to: WizardPage) {
        page = to.takeIf { it in pages } ?: WizardPage.READY
        // A page before the first, reached from the last page's button, is part of the visit from now on.
        if (page < first) first = page
        choosing = false
        pickerDue = false
        ticked.clear()
    }

    /** Back under Choose: the boxes give way to the cards, and nothing stays ticked. False when they were not open. */
    internal fun closeChoose(): Boolean {
        if (!choosing) return false
        choosing = false
        ticked.clear()
        return true
    }

    internal val next: WizardPage? get() = pages.getOrNull(pages.indexOf(page) + 1)
    internal val previous: WizardPage? get() = pages.getOrNull(pages.indexOf(page) - 1)?.takeIf { it >= first }

    fun save(out: Bundle) {
        out.putString(KEY_PAGE, page.name)
        out.putString(KEY_FIRST, first.name)
        out.putBoolean(KEY_CHOOSING, choosing)
        out.putStringArray(KEY_TICKED, ticked.map { it.name }.toTypedArray())
        out.putBoolean(KEY_PICKER_DUE, pickerDue)
        out.putBoolean(KEY_LIST_OPENED, listOpened)
        out.putInt(KEY_VOLUME_BEFORE, volumeBefore)
        out.putInt(KEY_HAPTIC_BEFORE, hapticBefore)
    }

    fun restore(saved: Bundle?) {
        val at = saved?.getString(KEY_PAGE)?.let { name -> WizardPage.entries.firstOrNull { it.name == name } } ?: return
        open(at)
        first = WizardPage.entries.firstOrNull { it.name == saved.getString(KEY_FIRST) } ?: at
        choosing = saved.getBoolean(KEY_CHOOSING)
        pickerDue = saved.getBoolean(KEY_PICKER_DUE)
        listOpened = saved.getBoolean(KEY_LIST_OPENED)
        volumeBefore = saved.getInt(KEY_VOLUME_BEFORE)
        hapticBefore = saved.getInt(KEY_HAPTIC_BEFORE)
        val names = saved.getStringArray(KEY_TICKED).orEmpty()
        HelpKind.entries.filterTo(ticked) { it.name in names }
    }

    private const val KEY_PAGE = "wizard_page"
    private const val KEY_FIRST = "wizard_first"
    private const val KEY_CHOOSING = "wizard_choosing"
    private const val KEY_TICKED = "wizard_ticked"
    private const val KEY_PICKER_DUE = "wizard_picker_due"
    private const val KEY_LIST_OPENED = "wizard_list_opened"
    private const val KEY_VOLUME_BEFORE = "wizard_volume_before"
    private const val KEY_HAPTIC_BEFORE = "wizard_haptic_before"
}
