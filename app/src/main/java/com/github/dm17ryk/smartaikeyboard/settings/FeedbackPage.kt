package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.BidiFormatter
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.AiReport
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackDevice
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackKind
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackMessage
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackOutbox
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackPayload
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackRelay
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackResult
import com.github.dm17ryk.smartaikeyboard.feedback.QueuedFeedback
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * The form's state while the app runs (#278): kept in memory so a rebuilt page (the phone turned,
 * a send finished) shows what was typed, and never written to disk. Main thread only.
 */
internal object FeedbackDraft {
    var kind = FeedbackKind.BUG
    var title = ""
    var text = ""
    var contact = ""
    /** "Add the build, phone model and Android version": on by default, for bugs only. */
    var addDevice = true
    /** What the page shows in place of the form after a send ([title] and [text]); null for the form. */
    var result: Pair<String, String>? = null

    /** The report of a bad AI result the form is open for (#676), in place of the kind, title and text; else null. */
    var report: AiReport? = null
        private set

    /**
     * A send is under way: its outcome is not known yet. The form takes no other send meanwhile, so
     * a slow connection never makes two issues (or two kept copies) of one message.
     */
    var sending = false
        private set

    /** The status line under the form: why the last send did not go, or null. Kept across page rebuilds. */
    var status: String? = null
        private set

    /**
     * How many kept messages expired unsent (FeedbackOutbox.EXPIRY_DAYS) that the form says now: only
     * the number, never their text. Kept across page rebuilds; a new opening of the form clears it.
     */
    var expired = 0
        private set

    /** The form page on screen now, told when a send ends; the page built last replaces the one before. */
    private var observer: (() -> Unit)? = null

    /** Which page [observer] belongs to: the one built last. */
    private var page: Any? = null

    /**
     * The last send whose outcome is not known: the relay may have the message even though the answer
     * never came and the phone could not keep it. Sending that same message again reuses its id, so
     * the relay files it once; any edit makes it a new message with a new id.
     */
    private var lastTry: Triple<FeedbackMessage, String, String>? = null

    /** The form for [kind], opened from a feedback row: what was typed stays, an old result goes. */
    fun startWith(kind: FeedbackKind) {
        if (sending) return // the form shows the send under way; its kind stays as sent
        this.kind = kind
        if (report != null) forgetReport()
        result = null
        status = null
        expired = 0
    }

    /** The form for reporting [bad] (#676), opened from the keyboard. A message half written in the form stays for later. */
    fun startReport(bad: AiResult) {
        if (sending) return
        startWith(FeedbackKind.BUG)
        report = AiReport(bad)
    }

    /** The user changed the report on the form. */
    fun editReport(change: (AiReport) -> AiReport) {
        report = report?.let(change)
    }

    /** The settings screen of the [report] closed during its send: the report goes when the send ends. */
    private var left = false

    /**
     * The settings screen that showed the report of [shown] closed for good (Back, Done, a swipe from the
     * recents): the form's copy of the text goes from memory. Not when the phone turns, nor while the screen
     * is only in the background. A newer report, opened before the old screen was gone, stays.
     */
    fun leaveReport(shown: AiResult?) {
        if (shown == null || report?.result !== shown) return
        if (sending) left = true else forgetReport()
    }

    /** Drops the report, the last try of sending it, and the page that shows it. */
    private fun forgetReport() {
        report = null
        lastTry = null
        observer = null
        page = null
    }

    /** [n] more kept messages expired while the form was closed; the form says so. */
    fun addExpired(n: Int) {
        if (n > 0) expired += n
    }

    /**
     * [page] is now on screen, and it ([onChange] rebuilds it) follows the send's outcome. A page
     * rebuilt after the phone turned replaces the old one, so the outcome reaches the screen the user
     * sees.
     */
    fun observe(page: Any, onChange: () -> Unit) {
        this.page = page
        observer = onChange
    }

    /** Whether [page] is the one built last: an answer for an older page is left to the newer one. */
    fun isCurrent(page: Any): Boolean = this.page === page

    /**
     * The message id for sending [message] with the form's id [formId]: the id of the last try when it
     * was this same message and its outcome is unknown, else [newId] made for it.
     */
    fun messageIdFor(message: FeedbackMessage, formId: String, newId: () -> String): String {
        lastTry?.let { (lastMessage, lastForm, id) -> if (lastMessage == message && lastForm == formId) return id }
        return newId().also { lastTry = Triple(message, formId, it) }
    }

    /** Starts a send; false when one is already under way, and then nothing is sent. */
    fun beginSend(): Boolean {
        if (sending) return false
        sending = true
        status = null
        return true
    }

    /**
     * The send started by [beginSend] ended. With a [result] (the message went, or was kept to go
     * later) the form is emptied and the result shows in its place; without one the message stays in
     * the form and [status] says why it did not go. [uncertain]: the relay may have the message (no
     * answer came, and it was not kept), so sending it again unchanged reuses its id
     * ([messageIdFor]); otherwise the next send is a new message. The page on screen is then rebuilt.
     */
    fun finishSend(result: Pair<String, String>?, status: String?, uncertain: Boolean = false) {
        sending = false
        if (!uncertain) lastTry = null
        val tell = observer
        val reportOver = report != null && (result != null || left)
        if (result != null) {
            clearMessage()
            this.result = result
            this.status = null
        } else {
            this.status = status
        }
        left = false
        if (reportOver) forgetReport()
        tell?.invoke()
    }

    /** After a message went (or was kept to go later): an empty form for the next one. A report leaves the other message as it was. */
    fun clearMessage() {
        if (report == null) {
            title = ""
            text = ""
        }
        report = null
        contact = ""
        addDevice = true
        lastTry = null
    }

    /** The [report] as a message, with [device] only with the switch on; null while no problem is chosen. */
    fun reportMessage(device: FeedbackDevice): FeedbackMessage? = report?.message(contact, device.takeIf { addDevice })

    /** The message as the form holds it, with [device] only for a bug with the switch on. */
    fun message(device: FeedbackDevice): FeedbackMessage = message(kind, title, text, contact, addDevice, device)

    /** [FeedbackMessage] from the form's fields: the phone details only for a bug, and only when [addDevice]. */
    fun message(kind: FeedbackKind, title: String, text: String, contact: String, addDevice: Boolean, device: FeedbackDevice) =
        FeedbackMessage(kind, title, text, contact.ifBlank { null }, device.takeIf { kind == FeedbackKind.BUG && addDevice })
}

/**
 * The text fields' IME options: never learn from them (#278). Typegrain then also pauses DebugLog,
 * so neither their key events nor their text are logged (LlmKeyboardService.applyLearning); other
 * keyboards that honour the flag do not learn either.
 */
internal const val FEEDBACK_FIELD_IME_OPTIONS = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING

/** Side padding of the kind buttons. */
private const val KIND_PADDING_DP = 4

/** Opens the feedback form for [kind] (#278). */
internal fun SettingsHost.openFeedback(kind: FeedbackKind) {
    FeedbackDraft.startWith(kind)
    open(SettingsPage.FEEDBACK)
}

/**
 * Send feedback (#278): a bug, a feature request, an idea or a question, sent privately to the
 * developer through the crash relay, no GitHub account needed. The user picks the kind (preselected
 * from the row tapped), writes a title, the text and an optional contact; for a bug, the build, the
 * phone model and the Android version are added unless switched off, and the page shows exactly
 * what they are. Preview shows the whole message as it will go, and Send sends it. A message that
 * cannot go now is kept on the phone and goes later ([FeedbackOutbox]); every outcome is said.
 * Open on GitHub stays as the other way. In a build without the relay, only that way is offered.
 * Opened from the keyboard for a bad AI result (#676), it asks what is wrong with it instead of the
 * kind, the title and the text ([aiReportFields]); the rest is the same.
 */
fun feedbackPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    if (!FeedbackRelay.available) return PageContent(unavailable(ctx))
    FeedbackDraft.result?.let { (title, text) -> return PageContent(resultView(host, title, text)) }

    val draft = FeedbackDraft
    val device = FeedbackRelay.device(ctx)
    val waiting = ctx.column()
    val showWaiting = { list: List<QueuedFeedback> -> ctx.onUi { fillWaiting(ctx, waiting, list) } }

    lateinit var deviceSwitch: View
    lateinit var deviceNote: TextView
    fun updateDevice() {
        val bug = draft.kind == FeedbackKind.BUG
        deviceSwitch.visibility = if (bug) View.VISIBLE else View.GONE
        deviceNote.visibility = if (bug) View.VISIBLE else View.GONE
        val sent = FeedbackPayload.clean(draft.message(device)).device
        deviceNote.text = if (sent != null) {
            ctx.getString(R.string.feedback_form_device_adds, isolated(sent.build), isolated(sent.model), isolated(sent.android))
        } else {
            ctx.getString(R.string.feedback_form_device_none)
        }
    }

    val statusText = if (draft.sending) ctx.getString(R.string.feedback_sending) else draft.status
    val status = ctx.note(statusText.orEmpty()).apply { visibility = if (statusText == null) View.GONE else View.VISIBLE }
    // Messages that expired unsent while the form was closed: how many, never what they said.
    val expiredNote = ctx.note("")
    fun showExpired() {
        val n = draft.expired
        expiredNote.visibility = if (n > 0) View.VISIBLE else View.GONE
        if (n > 0) expiredNote.text = ctx.resources.getQuantityString(R.plurals.feedback_expired_notice, n, n)
    }
    showExpired()
    val root = ctx.column {
        addView(ctx.note(ctx.getString(R.string.feedback_form_intro)))
        addView(expiredNote)
        val about = draft.report?.let { aiReportFields(ctx, it, device) } ?: messageFields(ctx, device) { updateDevice() }
        addView(about.view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val contact = ctx.formField(
            ctx.getString(R.string.feedback_form_contact_hint), draft.contact, FeedbackPayload.MAX_CONTACT_CHARS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, multiLine = false,
        ) { draft.contact = it }.apply { helperText = ctx.getString(R.string.feedback_form_contact_help) }
        addView(contact, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })

        deviceSwitch = ctx.switch(ctx.getString(R.string.feedback_form_device_switch), draft.addDevice) {
            draft.addDevice = it
            updateDevice()
        }
        addView(deviceSwitch, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
        deviceNote = ctx.note("")
        addView(deviceNote)
        updateDevice()

        addView(ctx.note(ctx.getString(if (draft.report == null) R.string.feedback_form_privacy else R.string.ai_report_privacy)))
        addView(status)
        addView(ctx.button(ctx.getString(R.string.feedback_form_preview)) {
            if (!draft.sending) about.message()?.let { preview(host, it) }
        }.apply { isEnabled = !draft.sending }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
        // While a send is under way the message is fixed: what went is what the form shows.
        if (draft.sending) (about.controls + contact + deviceSwitch).forEach { it.isEnabled = false }

        addView(ctx.navRow("🐙", ctx.getString(R.string.feedback_form_open_github), ctx.getString(R.string.feedback_form_open_github_desc)) {
            about.openGithub()
        }, navRowParams(ctx).apply { topMargin = ctx.dp(16) })

        addView(waiting)
    }
    // This page, not the one a send started on, shows the outcome: after the phone turns, the new page
    // is the one on screen. A page no longer shown (the user went elsewhere) leaves it for next time.
    draft.observe(root) { if (!ctx.isDestroyed && root.isAttachedToWindow) host.open(SettingsPage.FEEDBACK) }
    // Opening the form tries the messages still waiting, then lists what is left.
    FeedbackRelay.flush(ctx, showWaiting)
    // The count of expired messages is forgotten only once a page has shown it: a page replaced before
    // the count came (the phone turned) leaves it to the newer page, which asks for it too.
    FeedbackRelay.expiredCount(ctx) { n ->
        if (n > 0) {
            Handler(Looper.getMainLooper()).post {
                if (ctx.isDestroyed || !draft.isCurrent(root)) return@post
                draft.addExpired(n)
                showExpired()
                FeedbackRelay.ackExpired(ctx, n)
            }
        }
    }
    return PageContent(root, onStart = { FeedbackRelay.pending(ctx, showWaiting) })
}

/**
 * The form's part that says what the message is about: its [view], its [controls] (off while a send is
 * under way), what Open on GitHub opens ([openGithub]), and the [message] it makes, or null when something
 * is missing, which it then points out.
 */
internal class FormFields(val view: View, val controls: List<View>, val openGithub: () -> Unit, val message: () -> FeedbackMessage?)

/** The kind, the title and the text (#278). [onKind] follows a change of the kind. */
private fun messageFields(ctx: Activity, device: FeedbackDevice, onKind: () -> Unit): FormFields {
    val draft = FeedbackDraft
    val kinds = FeedbackKind.entries
    val kindRow = ctx.choiceRow(kinds.map { kindLabel(ctx, it) }, kinds.indexOf(draft.kind)) { i ->
        draft.kind = kinds[i]
        onKind()
    }
    val buttons = (0 until kindRow.childCount).map { kindRow.getChildAt(it) }
    // Four in a row: the buttons' wide default side padding would cut "Feature" and "Question" on a phone.
    buttons.forEach { it.setPaddingRelative(ctx.dp(KIND_PADDING_DP), it.paddingTop, ctx.dp(KIND_PADDING_DP), it.paddingBottom) }
    val title = ctx.formField(
        ctx.getString(R.string.feedback_form_title_hint), draft.title, FeedbackPayload.MAX_TITLE_CHARS,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = false,
    ) { draft.title = it }
    val text = ctx.formField(
        ctx.getString(R.string.feedback_form_text_hint), draft.text, FeedbackPayload.MAX_TEXT_CHARS,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE, multiLine = true,
    ) { draft.text = it }
    val view = ctx.column {
        addView(ctx.subheading(ctx.getString(R.string.feedback_form_kind)))
        addView(kindRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        listOf(title, text).forEach { addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) }) }
    }
    return FormFields(view, buttons + title + text, openGithub = { openOnGithub(ctx, draft.kind) }) {
        val message = draft.message(device)
        val sent = FeedbackPayload.clean(message)
        val incomplete = ctx.getString(R.string.feedback_form_incomplete)
        title.error = incomplete.takeIf { sent.title.isEmpty() }
        text.error = incomplete.takeIf { sent.text.isEmpty() }
        message.takeIf { FeedbackPayload.isComplete(it) }
    }
}

/** The preview: exactly what will be sent, where it goes, then Send or Edit. */
private fun preview(host: SettingsHost, message: FeedbackMessage) {
    val ctx = host.activity
    val id = FeedbackRelay.formId(ctx)
    if (!FeedbackPayload.isComplete(message)) return
    val sent = FeedbackPayload.clean(message)
    MaterialAlertDialogBuilder(ctx)
        .setTitle(R.string.feedback_preview_title)
        .setMessage(previewText(ctx, sent, id))
        .setPositiveButton(R.string.feedback_preview_send) { _, _ -> send(host, sent, id) }
        .setNegativeButton(R.string.feedback_preview_edit, null)
        .show()
}

/** The message as it will go, field by field, with where it goes and the form's id. */
private fun previewText(ctx: Context, sent: FeedbackMessage, id: String): String = buildString {
    append(ctx.getString(R.string.feedback_preview_private)).append("\n\n")
    append(ctx.getString(R.string.feedback_preview_kind, kindLabel(ctx, sent.kind))).append('\n')
    append(ctx.getString(R.string.feedback_preview_title_line, isolated(sent.title))).append("\n\n")
    append(ctx.getString(R.string.feedback_preview_text)).append('\n').append(sent.text).append("\n\n")
    append(sent.contact?.let { ctx.getString(R.string.feedback_preview_contact, isolated(it)) } ?: ctx.getString(R.string.feedback_preview_no_contact))
    append('\n')
    append(sent.device?.let { ctx.getString(R.string.feedback_preview_device, isolated(it.build), isolated(it.model), isolated(it.android)) }
        ?: ctx.getString(R.string.feedback_preview_no_device))
    append("\n\n").append(ctx.getString(R.string.feedback_preview_id, isolated(id)))
}

/**
 * [value] marked as one run in its own direction, for the screen only (what is sent is unchanged): in
 * Hebrew, "0.1.0-dev (build 1)" or an e-mail address would otherwise be split and reordered around
 * the sentence it sits in.
 */
internal fun isolated(value: String): String = BidiFormatter.getInstance().unicodeWrap(value)

/**
 * Sends the preview's message [sent] with the form's id [formId], at most one at a time
 * ([FeedbackDraft.beginSend]). Its message id is made at Send and goes into the body that a retry
 * sends again, so the relay files it once; Send again after an unknown outcome reuses it while the
 * message is unchanged ([FeedbackDraft.messageIdFor]). The outcome goes into [FeedbackDraft], whose
 * page on screen then shows it: a thank-you, kept for later, or why not. It never goes through the
 * screen the send started on, which may be gone.
 */
private fun send(host: SettingsHost, sent: FeedbackMessage, formId: String) {
    if (FeedbackDraft.sending) return
    val messageId = FeedbackDraft.messageIdFor(sent, formId, FeedbackPayload::newMessageId)
    val json = FeedbackPayload.json(sent, formId, messageId) ?: return
    if (!FeedbackDraft.beginSend()) return
    // The app's context, not the screen's: the screen may be rebuilt before the answer comes.
    val app = host.activity.applicationContext
    host.open(SettingsPage.FEEDBACK) // shows "Sending…" with the form locked
    FeedbackRelay.submit(app, sent.kind, sent.title, messageId, json) { outcome ->
        Handler(Looper.getMainLooper()).post {
            when (outcome) {
                FeedbackOutbox.Outcome.Sent ->
                    FeedbackDraft.finishSend(app.getString(R.string.feedback_thanks_title) to app.getString(R.string.feedback_thanks_text), null)
                is FeedbackOutbox.Outcome.Queued ->
                    FeedbackDraft.finishSend(app.getString(R.string.feedback_kept_title) to queuedText(app, outcome.result), null)
                is FeedbackOutbox.Outcome.Rejected ->
                    FeedbackDraft.finishSend(null, app.getString(R.string.feedback_rejected, outcome.result.reason))
                // The relay may have it (its answer lost): Send again keeps the id while the message is unchanged.
                is FeedbackOutbox.Outcome.NotQueued -> FeedbackDraft.finishSend(
                    null,
                    if (outcome.queueFull) {
                        app.getString(R.string.feedback_not_queued_full, FeedbackOutbox.MAX_QUEUED)
                    } else {
                        app.getString(R.string.feedback_not_queued, reasonOf(outcome.result))
                    },
                    uncertain = true,
                )
            }
        }
    }
}

/** Why a message is kept for later: a limit (and when a place frees) or no connection. */
internal fun queuedText(ctx: Context, result: FeedbackResult): String {
    if (result !is FeedbackResult.RateLimited) return ctx.getString(R.string.feedback_queued_offline)
    val after = result.retryAfterSeconds?.let { seconds ->
        android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(System.currentTimeMillis() + seconds * 1000))
    } ?: ctx.getString(R.string.feedback_queued_later)
    return when (result.code) {
        FeedbackResult.DAILY_CAP -> ctx.getString(R.string.feedback_queued_daily_cap, after)
        else -> ctx.getString(R.string.feedback_queued_install_limit, after)
    }
}

private fun reasonOf(result: FeedbackResult): String = when (result) {
    is FeedbackResult.Failed -> result.reason
    is FeedbackResult.Rejected -> result.reason
    is FeedbackResult.RateLimited -> result.code ?: "429"
    FeedbackResult.Sent -> ""
}

/** After a send: thank you (or kept for later), then Done or Send another. */
private fun resultView(host: SettingsHost, title: String, text: String): View {
    val ctx = host.activity
    return ctx.column {
        addView(TextView(ctx).apply {
            this.text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, ctx.dp(16), 0, ctx.dp(8))
        })
        addView(TextView(ctx).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(0, 0, 0, ctx.dp(16))
        })
        addView(ctx.button(ctx.getString(R.string.feedback_done)) {
            FeedbackDraft.result = null
            ctx.onBackPressedDispatcher.onBackPressed()
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.button(ctx.getString(R.string.feedback_send_another)) {
            FeedbackDraft.result = null
            host.open(SettingsPage.FEEDBACK)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
    }
}

/** A build without the relay: only GitHub. */
private fun unavailable(ctx: Activity): View = ctx.column {
    addView(ctx.note(ctx.getString(R.string.feedback_form_unavailable)))
    FeedbackDraft.report?.let {
        addView(aiReportGithub(ctx, it))
        return@column
    }
    addView(ctx.navRow("🐙", ctx.getString(R.string.feedback_form_open_github), ctx.getString(R.string.feedback_form_open_github_desc)) {
        openOnGithub(ctx, FeedbackDraft.kind)
    }, navRowParams(ctx))
}

/** The messages kept on the phone: each with its title, why it waits (if refused), and Delete. */
private fun fillWaiting(ctx: Activity, box: LinearLayout, list: List<QueuedFeedback>) {
    box.removeAllViews()
    if (list.isEmpty()) return
    box.addView(ctx.section(ctx.getString(R.string.feedback_waiting_section)))
    box.addView(ctx.note(ctx.getString(R.string.feedback_waiting_note)))
    val refill = { left: List<QueuedFeedback> -> ctx.onUi { fillWaiting(ctx, box, left) } }
    list.forEach { item ->
        val label = item.kind?.let { "${kindLabel(ctx, it)}: ${isolated(item.title)}" } ?: item.title
        box.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ctx.column {
                addView(TextView(ctx).apply { text = label; setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f) })
                item.refused?.let { addView(ctx.note(ctx.getString(R.string.feedback_waiting_refused, it))) }
                val days = FeedbackOutbox.daysLeft(item, System.currentTimeMillis())
                addView(ctx.note(ctx.resources.getQuantityString(R.plurals.feedback_waiting_days_left, days, days)))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(MaterialButton(ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                text = ctx.getString(R.string.feedback_waiting_delete)
                contentDescription = ctx.getString(R.string.feedback_waiting_delete_desc, isolated(item.title))
                setOnClickListener { FeedbackRelay.delete(ctx, item.id, refill) }
            })
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
    if (list.any { it.refused == null }) {
        box.addView(ctx.button(ctx.getString(R.string.feedback_waiting_try)) { FeedbackRelay.flush(ctx, refill) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
}

/** The kind's short name: Bug, Feature, Idea, Question. */
private fun kindLabel(ctx: Context, kind: FeedbackKind): String = ctx.getString(
    when (kind) {
        FeedbackKind.BUG -> R.string.feedback_kind_bug
        FeedbackKind.FEATURE -> R.string.feedback_kind_feature
        FeedbackKind.IDEA -> R.string.feedback_kind_idea
        FeedbackKind.QUESTION -> R.string.feedback_kind_question
    },
)

/**
 * A text field of the form: [hint] above, at most [max] characters with a counter, never learned
 * from or logged ([FEEDBACK_FIELD_IME_OPTIONS]) and left out of autofill. [onChange] gets each edit.
 */
internal fun Context.formField(
    hint: String, value: String, max: Int, inputType: Int, multiLine: Boolean, onChange: (String) -> Unit,
): TextInputLayout {
    val layout = TextInputLayout(this).apply {
        this.hint = hint
        isCounterEnabled = true
        counterMaxLength = max
    }
    val edit = TextInputEditText(layout.context).typedText().apply {
        this.inputType = inputType
        imeOptions = FEEDBACK_FIELD_IME_OPTIONS or (if (multiLine) EditorInfo.IME_ACTION_NONE else EditorInfo.IME_ACTION_NEXT)
        filters = arrayOf(InputFilter.LengthFilter(max))
        if (multiLine) {
            minLines = 4
            maxLines = 12
            isSingleLine = false
        } else {
            isSingleLine = true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setText(value)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                onChange(s?.toString().orEmpty())
                layout.error = null
            }
        })
    }
    layout.addView(edit, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    return layout
}

/** Runs [block] on the main thread unless the screen is gone. */
private fun Activity.onUi(block: () -> Unit) = runOnUiThread { if (!isDestroyed) block() }
