package com.github.dm17ryk.smartaikeyboard.feedback

import android.content.Context
import android.util.Log
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/**
 * The feedback form's own random id (#278): the relay's per-install limit key and nothing else. It
 * is not Debug mode's install id and says nothing about the phone or its owner. Made the first time
 * the form shows a preview; kept out of backups, so a restored or new phone gets its own.
 */
class FeedbackPrefs(context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** The id, made now if there is none yet (or the stored one is damaged). */
    fun formId(): String = synchronized(LOCK) {
        prefs.getString(KEY_ID, null)?.takeIf { FeedbackPayload.INSTALL_ID.matches(it) }
            ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_ID, it).apply() }
    }

    companion object {
        /** Shared-preferences file; excluded from backup (backup_rules.xml, data_extraction_rules.xml). */
        const val FILE = "feedback_form"
        private const val KEY_ID = "id"
        private val LOCK = Any()
    }
}

/**
 * Feedback without a GitHub account (#278): the form's messages go to the crash relay's
 * /v1/feedback, which files each as an issue in the developer's private repo. Its address is the
 * crash relay's with the feedback path ([feedbackUrl]); a build without a relay has none, and Help &
 * feedback then opens GitHub as before.
 *
 * Sending happens only in the keyboard and settings process, off the main thread, one request at a
 * time. Messages that could not go wait in the [FeedbackOutbox] and go at the next start.
 */
object FeedbackRelay {
    private const val TAG = "FeedbackRelay"
    private const val CRASH_PATH = "/v1/crash"
    const val FEEDBACK_PATH = "/v1/feedback"

    /**
     * The feedback address for the crash relay at [crashUrl] (the build's -PcrashRelayUrl, which ends
     * in /v1/crash): the same Worker, path /v1/feedback. Empty when there is no relay.
     */
    fun feedbackUrl(crashUrl: String): String {
        val base = crashUrl.trim()
        if (base.isEmpty()) return ""
        return base.removeSuffix(CRASH_PATH).trimEnd('/') + FEEDBACK_PATH
    }

    /** The address from the build; empty when this build has no relay. */
    val url: String get() = feedbackUrl(CrashRelay.url)

    /** Whether this build can send feedback through the relay at all. */
    val available: Boolean get() = url.isNotEmpty()

    /** One request at a time, in the order asked. */
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "feedback-relay").apply { isDaemon = true } }

    /** Takes the messages in place of the relay in a test, so no test ever posts one. */
    @Volatile
    internal var senderForTests: FeedbackSender? = null

    fun outbox(context: Context) = FeedbackOutbox(
        File(context.applicationContext.filesDir, FeedbackOutbox.DIR), senderForTests ?: RelayFeedbackSender(url),
    )

    /** The build, the phone model and the Android version: all a bug report may add. */
    fun device(context: Context): FeedbackDevice = FeedbackDevice.of(CrashCatcher.version(context), CrashCatcher.device())

    /** The form's id ([FeedbackPrefs]); reads or writes a small prefs file. */
    fun formId(context: Context): String = FeedbackPrefs(context.applicationContext).formId()

    /**
     * Sends [json] (the preview's message, with its [messageId]) for a message of [kind] titled
     * [title] and calls [done] with the outcome on the sending thread. When the relay took it, older
     * waiting messages go too.
     */
    fun submit(
        context: Context, kind: FeedbackKind, title: String, messageId: String, json: String, done: (FeedbackOutbox.Outcome) -> Unit,
    ) {
        val app = context.applicationContext
        work.execute {
            val outcome = try {
                val box = outbox(app)
                box.submit(kind, title, messageId, json).also { if (it == FeedbackOutbox.Outcome.Sent) box.flush() }
            } catch (e: RuntimeException) {
                Log.w(TAG, "feedback not sent", e)
                FeedbackOutbox.Outcome.NotQueued(FeedbackResult.Failed(e.message ?: e.javaClass.simpleName), queueFull = false)
            }
            done(outcome)
        }
    }

    /** The kept messages, oldest first, given to [done] on the sending thread (after any send under way). */
    fun pending(context: Context, done: (List<QueuedFeedback>) -> Unit) {
        val app = context.applicationContext
        work.execute { done(guarded(emptyList()) { outbox(app).pending() }) }
    }

    /** Tries the waiting messages now, then gives what is still kept to [done]. */
    fun flush(context: Context, done: (List<QueuedFeedback>) -> Unit) {
        if (!available) return
        val app = context.applicationContext
        work.execute {
            val box = outbox(app)
            guarded(0) { box.flush() }
            done(guarded(emptyList()) { box.pending() })
        }
    }

    /** Deletes the kept message [id], then gives what is still kept to [done]. */
    fun delete(context: Context, id: String, done: (List<QueuedFeedback>) -> Unit) {
        val app = context.applicationContext
        work.execute {
            val box = outbox(app)
            guarded(false) { box.delete(id) }
            done(guarded(emptyList()) { box.pending() })
        }
    }

    /**
     * How many kept messages expired (FeedbackOutbox.EXPIRY_DAYS) that the form has not said yet, given
     * to [done] on the sending thread (after any send under way). The count stays until [ackExpired].
     */
    fun expiredCount(context: Context, done: (Int) -> Unit) {
        val app = context.applicationContext
        work.execute { done(guarded(0) { outbox(app).expiredCount() }) }
    }

    /** The form has shown [n] expired messages: they are no longer counted. */
    fun ackExpired(context: Context, n: Int) {
        val app = context.applicationContext
        work.execute { guarded(Unit) { outbox(app).ackExpired(n) } }
    }

    /** At a start of the app or the keyboard: sends the messages still waiting, if any. */
    fun sendAtStart(context: Context) {
        if (!available) return
        val app = context.applicationContext
        work.execute {
            try {
                if (!CrashCatcher.isMainProcess(app)) return@execute
                val box = outbox(app)
                if (!box.hasWaiting()) return@execute
                val sent = box.flush()
                if (sent > 0) Log.i(TAG, "sent $sent waiting feedback messages")
            } catch (e: RuntimeException) {
                Log.w(TAG, "waiting feedback not sent at start", e)
            }
        }
    }

    private inline fun <T> guarded(fallback: T, block: () -> T): T = try {
        block()
    } catch (e: RuntimeException) {
        Log.w(TAG, "feedback outbox", e)
        fallback
    }
}
