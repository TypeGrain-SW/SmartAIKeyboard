package com.github.dm17ryk.smartaikeyboard.move

// The move from the old application id to the new one (#456), the decisions without Android: which
// side a build is, whose certificate is trusted, whether a hand-off is taken, when to ask to remove
// the old app. Tested on the JVM; AppMove is the Android side.

/** Which side of the move a build is. */
enum class MoveRole {
    /** Built with the old id (-PlegacyAppId): the bridge, which offers the move and hands its backup over. */
    BRIDGE,

    /** The new id: takes the bridge's backup, then asks to remove the old app. */
    NEW,
    ;

    companion object {
        fun of(applicationId: String, oldAppId: String): MoveRole = if (applicationId == oldAppId) BRIDGE else NEW
    }
}

/** The signing certificates a side trusts, each as its SHA-256 in lowercase hex (BuildConfig.MOVE_*_CERTS). */
object CertPins {
    private val HEX = Regex("[0-9a-f]{64}")

    /** The comma-separated pins as a set; colons and case do not matter, anything else is dropped. */
    fun parse(text: String): Set<String> =
        text.split(',').map { it.trim().replace(":", "").lowercase() }.filter { HEX.matches(it) }.toSet()

    /** Whether every one of [signers], an app's current signing certificates, is pinned: none is never enough. */
    fun matches(signers: Set<String>, pins: Set<String>): Boolean =
        signers.isNotEmpty() && pins.isNotEmpty() && signers.all { it in pins }
}

/** Whether the new app takes a hand-off, and why not. */
enum class SenderVerdict {
    OK,

    /** This build pins no certificate (a local build without -PmoveFromCerts): it trusts nobody. */
    NO_PINS,

    /** Not started by the old app, or not for a result, so Android does not say who started it. */
    WRONG_PACKAGE,

    /** The old app is not installed. */
    NOT_INSTALLED,

    /** The old app is signed with a certificate that is not pinned: someone else's build of it. */
    WRONG_CERT,

    /** The backup is not the old app's own file (another provider, or not a content address). */
    WRONG_SOURCE,
}

object MoveSender {
    /**
     * Whether a hand-off may be taken: [caller] (Activity.getCallingPackage) is [expected], the old
     * app; it is installed, signed only with certificates in [pins] ([signersOf] gives null for a
     * package that is not installed); and the backup's address is served by that same package
     * ([uriOwner], the package of its provider's authority).
     */
    fun check(
        caller: String?,
        expected: String,
        pins: Set<String>,
        uriOwner: String?,
        signersOf: (String) -> Set<String>?,
    ): SenderVerdict {
        if (pins.isEmpty()) return SenderVerdict.NO_PINS
        if (caller != expected) return SenderVerdict.WRONG_PACKAGE
        val signers = signersOf(expected) ?: return SenderVerdict.NOT_INSTALLED
        if (!CertPins.matches(signers, pins)) return SenderVerdict.WRONG_CERT
        if (uriOwner != expected) return SenderVerdict.WRONG_SOURCE
        return SenderVerdict.OK
    }
}

/** Why the new app does not take a backup from the right sender ([MoveTakeOver.refusal]). */
enum class TakeOverRefusal {
    /** It already took an earlier move's backup: a second one would replace what was learned since. */
    ALREADY_MOVED,

    /** It has words of its own (saved, learned or Never suggest): the backup would replace them. */
    IN_USE,
}

object MoveTakeOver {
    /** The refusal, or null when the backup may replace this app's words and settings. */
    fun refusal(alreadyMoved: Boolean, hasOwnWords: Boolean): TakeOverRefusal? = when {
        alreadyMoved -> TakeOverRefusal.ALREADY_MOVED
        hasOwnWords -> TakeOverRefusal.IN_USE
        else -> null
    }
}

object MoveHandOver {
    /**
     * How long the bridge waits for the new app's answer before it calls a hand-over not taken and deletes
     * its backup. The new app may still be reading it when the bridge's Settings comes back without a
     * result (its process was stopped and started again): a restore takes seconds, so this leaves room.
     */
    const val ANSWER_WAIT_MS = 10 * 60 * 1000L

    /**
     * Whether a hand-over started at [startedAt] has had its time to answer by [now]. A clock set back
     * (now before startedAt) or no start time ends the wait too, so a backup is never kept for good.
     */
    fun unanswered(startedAt: Long, now: Long): Boolean =
        startedAt <= 0L || now < startedAt || now - startedAt >= ANSWER_WAIT_MS
}

object MoveReminder {
    /**
     * Whether the new app asks now to remove the old one: after a move ([moved]), while the old app is
     * still installed, at most once per start of the app ([askedThisStart]).
     */
    fun shouldAsk(moved: Boolean, oldInstalled: Boolean, askedThisStart: Boolean): Boolean =
        moved && oldInstalled && !askedThisStart
}

/**
 * What the bridge checks in the downloaded new app before it installs it: its package is the new id,
 * and its signers, when Android can read them from the file (API 28+; [signers] null before), are pinned.
 * The installed app is checked again before the backup goes to it ([CertPins.matches]).
 */
object MoveDownload {
    fun acceptable(packageName: String?, signers: Set<String>?, newAppId: String, pins: Set<String>): Boolean =
        packageName == newAppId && pins.isNotEmpty() && (signers == null || CertPins.matches(signers, pins))
}
