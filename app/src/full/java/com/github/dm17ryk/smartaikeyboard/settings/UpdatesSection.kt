package com.github.dm17ryk.smartaikeyboard.settings

import android.Manifest
import android.app.Activity
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.ActivityCompat
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.update.ReleaseNotes
import com.github.dm17ryk.smartaikeyboard.update.ReleaseUpdates
import com.github.dm17ryk.smartaikeyboard.update.UpdateNotice
import com.github.dm17ryk.smartaikeyboard.update.UpdateOffer
import com.github.dm17ryk.smartaikeyboard.update.UpdatePrefs
import com.github.dm17ryk.smartaikeyboard.update.UpdateStatus
import com.github.dm17ryk.smartaikeyboard.update.UpdateWork
import java.text.DateFormat
import java.util.Date

/** About's Updates when Obtainium installed the keyboard (#457): only a line saying Obtainium updates it. */
internal fun obtainiumUpdates(activity: Activity): View = activity.column {
    addView(activity.section(activity.getString(R.string.updates_title)))
    addView(activity.note(activity.getString(R.string.updates_by_obtainium)))
}

/**
 * About's Updates, in release builds (#335): the new version found, with its notes and Download and
 * install; what the last check came to; Check for updates; and the Beta versions switch.
 * [refresh] rebuilds it when Settings comes back to the screen, and whenever [UpdateWork] says a
 * check or download started or ended. That work is kept for the process, so a section rebuilt by a
 * rotation still shows it running, then its result (Codex on #340).
 */
internal class UpdatesSection(private val activity: Activity) {
    val view: LinearLayout = activity.column {}

    private val watcher = { refresh() }

    init {
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                UpdateWork.watch(watcher)
                // Work may have started or ended while the section was off the screen.
                refresh()
            }

            override fun onViewDetachedFromWindow(v: View) = UpdateWork.unwatch(watcher)
        })
        refresh()
    }

    fun refresh() {
        val ctx = activity
        val prefs = UpdatePrefs(ctx)
        val running = runningText()
        view.removeAllViews()
        view.addView(ctx.section(ctx.getString(R.string.updates_title)))
        ReleaseUpdates.pendingOffer(ctx)?.let { view.addView(offerCard(it, running == null), navRowParams(ctx)) }
        view.addView(TextView(ctx).apply {
            text = running ?: statusText(ReleaseUpdates.status(ctx))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, ctx.dp(2), 0, ctx.dp(4))
        })
        view.addView(ctx.button(ctx.getString(R.string.updates_check)) { check() }.apply { isEnabled = running == null }, fullWidth())
        view.addView(ctx.note(ctx.getString(R.string.updates_note)))
        view.addView(ctx.switch(ctx.getString(R.string.updates_betas), prefs.betas) { on ->
            // Off drops a kept beta at once, even if the check below cannot run (offline).
            ReleaseUpdates.setBetas(ctx, on)
            // Asked again with the new choice; after this callback, since the check rebuilds the switch.
            view.post { check() }
        }.apply { isEnabled = running == null }, fullWidth())
        view.addView(ctx.note(ctx.getString(R.string.updates_betas_note)))
    }

    /** While a check or a download runs: what it is doing, in place of the last status. */
    private fun runningText(): String? = when (UpdateWork.running) {
        UpdateWork.Kind.CHECK -> activity.getString(R.string.updates_checking)
        UpdateWork.Kind.DOWNLOAD -> activity.getString(R.string.updates_downloading)
        UpdateWork.Kind.MOVE -> activity.getString(R.string.move_downloading)
        null -> null
    }

    /** The new version: its name, its notes, and the button that downloads, checks and installs it. */
    private fun offerCard(offer: UpdateOffer, idle: Boolean) = activity.column {
        setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
        background = context.outline()
        addView(TextView(context).apply {
            text = context.getString(
                if (offer.version.isPrerelease) R.string.updates_available_beta else R.string.updates_available,
                offer.version.toString(),
            )
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        })
        val notes = ReleaseNotes.plain(offer.notes, NOTES_MAX)
        if (notes.isNotEmpty()) addView(TextView(context).apply {
            text = notes
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            alpha = 0.85f
            setPadding(0, context.dp(4), 0, context.dp(6))
        })
        addView(context.button(context.getString(R.string.updates_install)) { install() }.apply { isEnabled = idle }, fullWidth())
    }

    /** The page follows through [watcher]: UpdateWork tells it the start and the end. */
    private fun check() {
        askForNotifications()
        ReleaseUpdates.checkNow(activity)
    }

    private fun install() {
        ReleaseUpdates.installNow(activity)
    }

    /** Android 13+: a check from About is the moment to ask whether a new version may be announced. */
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !UpdateNotice.allowed(activity)) {
            ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
    }

    private fun statusText(status: UpdateStatus?): String {
        val ctx = activity
        if (status == null) return ctx.getString(R.string.updates_status_never)
        val at = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(status.at))
        return when (status.kind) {
            UpdateStatus.Kind.UP_TO_DATE -> ctx.getString(R.string.updates_status_up_to_date, status.detail, at)
            UpdateStatus.Kind.FOUND -> ctx.getString(R.string.updates_status_found, status.detail, at)
            UpdateStatus.Kind.CHECK_FAILED -> ctx.getString(R.string.updates_status_check_failed, status.detail)
            UpdateStatus.Kind.DOWNLOAD_FAILED -> ctx.getString(R.string.updates_status_download_failed, status.detail)
            UpdateStatus.Kind.MISMATCH -> ctx.getString(R.string.updates_status_mismatch)
            UpdateStatus.Kind.INSTALLING -> ctx.getString(R.string.updates_status_installing, status.detail)
            UpdateStatus.Kind.INSTALL_FAILED -> ctx.getString(R.string.updates_status_install_failed, status.detail)
        }
    }

    private fun fullWidth() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)

    private companion object {
        const val NOTES_MAX = 600
        const val REQUEST_NOTIFICATIONS = 335
    }
}
