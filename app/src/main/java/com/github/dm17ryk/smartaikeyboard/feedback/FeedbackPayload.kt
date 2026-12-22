package com.github.dm17ryk.smartaikeyboard.feedback

import java.util.UUID

/** What a feedback message is about (#278), with the name the relay takes ([wire]). */
enum class FeedbackKind(val wire: String) {
    BUG("bug"),
    FEATURE("feature"),
    IDEA("idea"),
    QUESTION("question");

    companion object {
        fun byWire(wire: String?): FeedbackKind? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * The phone details a bug report may carry, and nothing else: the app's [build], the phone's
 * [model] (maker and model) and its [android] version.
 */
data class FeedbackDevice(val build: String, val model: String, val android: String) {
    companion object {
        /** From [CrashCatcher.version] ("1.4.0 (build 10400)") and [CrashCatcher.device] ("samsung SM-S938B, Android 16 (API 36)"). */
        fun of(version: String, device: String): FeedbackDevice {
            val phone = RelayPayload.Phone.parse(device)
            return FeedbackDevice(version, "${phone.maker} ${phone.model}".trim(), phone.android)
        }
    }
}

/** One message from the feedback form, as the user wrote it. [contact] and [device] are optional. */
data class FeedbackMessage(
    val kind: FeedbackKind,
    val title: String,
    val text: String,
    val contact: String? = null,
    val device: FeedbackDevice? = null,
)

/**
 * The feedback form's request body (#278, schema 1 of server/crash-relay/src/feedback.js). Pure
 * logic, tested on the JVM. [clean] gives the message exactly as it will be sent: the preview
 * shows that, and [json] sends that, so what the user sees is what goes. Every field is cut to the
 * relay's caps and cleared of what the relay refuses, so a message is never refused for its form.
 *
 * Nothing else goes: no logs, no typed text from other apps, no settings. The only fields the user
 * did not write are two random ids: the form's ([FeedbackPrefs.formId]), the relay's per-install
 * limit key, which the preview shows too; and the message's own ([newMessageId]), made at Send so
 * the relay can tell a retry from a new message.
 */
object FeedbackPayload {
    const val SCHEMA = 1
    const val MAX_TITLE_CHARS = 120
    const val MAX_TEXT_CHARS = 5000
    const val MAX_CONTACT_CHARS = 100
    const val MAX_DEVICE_FIELD_CHARS = 100
    private const val UNKNOWN = "unknown"

    /** The message as it will be sent: cleaned and cut; a contact left empty is none. */
    fun clean(message: FeedbackMessage): FeedbackMessage = FeedbackMessage(
        kind = message.kind,
        title = line(message.title, MAX_TITLE_CHARS),
        text = text(message.text),
        contact = message.contact?.let { line(it, MAX_CONTACT_CHARS) }?.takeIf { it.isNotEmpty() },
        device = message.device?.let { d ->
            FeedbackDevice(deviceLine(d.build), deviceLine(d.model), deviceLine(d.android))
        },
    )

    /** Whether [message] can be sent: a title and a text that are not empty once cleaned. */
    fun isComplete(message: FeedbackMessage): Boolean = clean(message).let { it.title.isNotEmpty() && it.text.isNotEmpty() }

    /** A new message id ([fields]): made once, when the user taps Send. */
    fun newMessageId(): String = UUID.randomUUID().toString()

    /**
     * The fields of the body, in order: schema, [messageId], kind, title, text, the contact and the
     * device only when given, and [installId]. Null when [message] is not [isComplete] or an id is
     * not one the relay takes.
     *
     * [messageId] is made once per message ([newMessageId]) and stays in the body kept for a retry,
     * so the relay knows a retry of a message it already has (its 202 was lost) and files it once.
     */
    fun fields(message: FeedbackMessage, installId: String, messageId: String): List<Pair<String, Any>>? {
        val sent = clean(message)
        if (sent.title.isEmpty() || sent.text.isEmpty() || !INSTALL_ID.matches(installId) || !MESSAGE_ID.matches(messageId)) return null
        return listOf(
            "schema" to SCHEMA,
            "messageId" to messageId,
            "kind" to sent.kind.wire,
            "title" to sent.title,
            "text" to sent.text,
        ) + listOfNotNull(
            sent.contact?.let { "contact" to it },
            sent.device?.let { d -> "device" to listOf("build" to d.build, "model" to d.model, "android" to d.android) },
        ) + ("installId" to installId)
    }

    /** The JSON body for [message], or null when it cannot be sent ([fields]). */
    fun json(message: FeedbackMessage, installId: String, messageId: String): String? =
        fields(message, installId, messageId)?.let { RelayPayload.objectOf(it) }

    /** A one-line field: control characters become spaces, reordering characters go, then trimmed and cut. */
    fun line(text: String, max: Int): String =
        cutTo(wholeChars(text).replace(CONTROL, " ").replace(REORDERING, "").trim(), max).trim()

    /**
     * The text: line ends become "\n", control characters but tabs and line ends go, and so do
     * reordering characters; trimmed and cut to [max].
     */
    fun text(text: String, max: Int = MAX_TEXT_CHARS): String =
        cutTo(
            wholeChars(text).replace("\r\n", "\n").replace('\r', '\n').replace(CONTROL_BUT_LINES, "").replace(REORDERING, "").trim(),
            max,
        ).trim()

    private fun deviceLine(text: String) = line(text, MAX_DEVICE_FIELD_CHARS).ifEmpty { UNKNOWN }

    /** A half of a surrogate pair on its own becomes U+FFFD, as the JSON would carry it anyway. */
    private fun wholeChars(text: String): String {
        if (text.none { it.isSurrogate() }) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
                out.append(c).append(text[i + 1])
                i += 2
                continue
            }
            out.append(if (c.isSurrogate()) '�' else c)
            i++
        }
        return out.toString()
    }

    /** The first [n] characters of [text], never splitting a surrogate pair. */
    private fun cutTo(text: String, n: Int): String {
        if (text.length <= n) return text
        val end = if (n > 0 && text[n - 1].isHighSurrogate()) n - 1 else n
        return text.substring(0, end.coerceAtLeast(0))
    }

    private val CONTROL = Regex("[\\u0000-\\u001f\\u007f]")
    private val CONTROL_BUT_LINES = Regex("[\\u0000-\\u0008\\u000b-\\u001f\\u007f]")
    /** Bidi embeddings, overrides and isolates, and the BOM: the relay refuses them. Joiners and direction marks stay. */
    private val REORDERING = Regex("[\\u202a-\\u202e\\u2066-\\u2069\\ufeff]")
    val INSTALL_ID = Regex("[A-Za-z0-9_-]{8,64}")
    /** A UUID as [UUID.toString] writes it: the relay's check of messageId. */
    val MESSAGE_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
}
