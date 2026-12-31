package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.backup.AppBackupStore
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.backup.BackupException
import com.github.dm17ryk.smartaikeyboard.backup.BackupFile
import com.github.dm17ryk.smartaikeyboard.backup.BackupProblem
import com.github.dm17ryk.smartaikeyboard.backup.RestorePlan
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Saving and restoring the backup file (#58), on the Backup and restore page.
 *
 * Save: ask for an optional password (saying plainly that without one the words are readable), let
 * the user pick where the file goes (ACTION_CREATE_DOCUMENT, no storage permission), then write it.
 * Restore: let the user pick the file (ACTION_OPEN_DOCUMENT), read and check all of it, ask for its
 * password when it has one, say what it holds and that it replaces the current settings and words,
 * and only then restore it, all or nothing ([BackupContents.apply]).
 *
 * The work runs off the main thread; what comes back is shown on the settings screen then on show
 * (turning the phone recreates it meanwhile). The password lives only in memory, as a char array
 * cleared once used.
 */
internal object BackupFlow {
    private val worker by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "backup").apply { isDaemon = true } } }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /**
     * The save the user asked for, between the password dialog and the picked place: null when none
     * is waiting. A process stopped meanwhile loses it, and the picked file is then deleted, never
     * written without the password the user chose.
     */
    private var pending: PendingSave? = null

    private class PendingSave(val password: CharArray?)

    /** Save: asks for a password first, then where the file goes. */
    fun save(host: SettingsHost) {
        val ctx = host.activity
        val first = passwordField(ctx, R.string.backup_password_hint)
        val second = passwordField(ctx, R.string.backup_password_repeat_hint)
        val body = ctx.column {
            setPaddingRelative(ctx.dp(24), ctx.dp(8), ctx.dp(24), 0)
            addView(ctx.note(ctx.getString(R.string.backup_password_note)))
            addView(first, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(second, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(ctx.note(ctx.getString(R.string.backup_password_keep)))
        }
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.backup_password_title)
            .setView(body)
            .setPositiveButton(R.string.backup_save_with_password, null)
            .setNeutralButton(R.string.backup_save_without_password, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            // Set here, not on the builder: a password that does not match keeps the dialog open.
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                when {
                    first.text.isEmpty() -> first.error = ctx.getString(R.string.backup_password_empty)
                    first.text.toString() != second.text.toString() -> second.error = ctx.getString(R.string.backup_password_mismatch)
                    else -> {
                        val password = first.text.takeChars()
                        second.text.takeChars().fill('\u0000')
                        dialog.dismiss()
                        startSave(host, password)
                    }
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                first.text.takeChars().fill('\u0000')
                second.text.takeChars().fill('\u0000')
                dialog.dismiss()
                startSave(host, null)
            }
        }
        dialog.show()
    }

    private fun startSave(host: SettingsHost, password: CharArray?) {
        pending?.password?.fill('\u0000')
        pending = PendingSave(password)
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        host.saveBackupFile("typegrain-backup-$day" + if (password != null) ".tgbackup" else ".zip", password != null)
    }

    /** The place the user picked for the file, or null when they backed out of the picker. */
    fun saveTo(activity: AppCompatActivity, uri: Uri?) {
        val save = pending
        pending = null
        val app = activity.applicationContext
        if (uri == null) {
            save?.password?.fill('\u0000')
            return
        }
        if (save == null) {
            // The process was stopped while the picker was open: the password is gone, so the file
            // the picker made stays empty and is removed rather than written without it.
            worker.execute { runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) } }
            toast(app, R.string.backup_save_interrupted)
            return
        }
        val progress = progress(activity, R.string.backup_saving)
        worker.execute {
            // Null when saved; else what the user is told: the words that could not be read (#751), or the place.
            val failure = try {
                val bytes = BackupFile.write(AppBackupStore.collect(app), save.password)
                // "wt" truncates; a provider without it gets "w" (the file it just made is empty anyway).
                val out = runCatching { app.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
                    ?: app.contentResolver.openOutputStream(uri, "w") ?: error("no stream")
                out.use { it.write(bytes) }
                null
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
                saveMessageFor(e)
            } finally {
                save.password?.fill('\u0000')
            }
            main.post {
                dismiss(progress)
                if (failure == null) {
                    DebugLog.event("backup_saved", "encrypted" to (save.password != null))
                    toast(app, R.string.backup_saved)
                } else {
                    toast(app, failure)
                }
            }
        }
    }

    /** The file the user picked to restore, or null when they backed out of the picker. */
    fun restoreFrom(activity: AppCompatActivity, uri: Uri?) {
        if (uri == null) return
        val app = activity.applicationContext
        val progress = progress(activity, R.string.backup_reading)
        worker.execute {
            val bytes = try {
                val input = app.contentResolver.openInputStream(uri) ?: error("no stream")
                input.use { BackupFile.readAll(it) }
            } catch (e: BackupException) {
                main.post { dismiss(progress); failed(app, e.problem) }
                return@execute
            } catch (e: Exception) {
                main.post { dismiss(progress); toast(app, R.string.backup_error_read) }
                return@execute
            }
            if (BackupFile.isEncrypted(bytes)) {
                main.post { dismiss(progress); askPassword(app, bytes) }
            } else {
                check(app, bytes, null, progress)
            }
        }
    }

    /** Asks for the password of an encrypted backup, then checks the file with it. */
    private fun askPassword(app: Context, bytes: ByteArray) {
        val ctx = SettingsActivity.showing() ?: return
        val field = passwordField(ctx, R.string.backup_password_hint)
        val body = ctx.column {
            setPaddingRelative(ctx.dp(24), ctx.dp(8), ctx.dp(24), 0)
            addView(field, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.backup_open_password_title)
            .setView(body)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.backup_open) { _, _ ->
                val password = field.text.takeChars()
                val progress = SettingsActivity.showing()?.let { progress(it, R.string.backup_reading) }
                worker.execute { check(app, bytes, password, progress) }
            }
            .show()
    }

    /** Reads and checks the whole file (worker thread), then asks before anything changes. */
    private fun check(app: Context, bytes: ByteArray, password: CharArray?, progress: AlertDialog?) {
        val plan = try {
            BackupContents.plan(BackupFile.read(bytes, password, BackupContents.schema))
        } catch (e: BackupException) {
            main.post { dismiss(progress); failed(app, e.problem) }
            return
        } catch (e: Exception) {
            main.post { dismiss(progress); failed(app, BackupProblem.DAMAGED) }
            return
        } finally {
            password?.fill('\u0000')
        }
        main.post { dismiss(progress); confirm(app, plan) }
    }

    /** Says what the backup holds and that it replaces what is on the phone now; restores on yes. */
    private fun confirm(app: Context, plan: RestorePlan) {
        val ctx = SettingsActivity.showing() ?: return
        val made = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(plan.data.createdAt))
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.backup_confirm_title)
            .setMessage(ctx.getString(R.string.backup_confirm_message, made, plan.data.appVersionName, plan.wordCount))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.backup_confirm_yes) { _, _ -> restore(app, plan) }
            .show()
    }

    private fun restore(app: Context, plan: RestorePlan) {
        val progress = SettingsActivity.showing()?.let { progress(it, R.string.backup_restoring) }
        worker.execute {
            val problem = try {
                AppBackupStore.restore(app, plan)
                null
            } catch (e: BackupException) {
                e.problem
            } catch (e: Exception) {
                BackupProblem.NOT_WRITTEN
            }
            main.post {
                dismiss(progress)
                if (problem != null) {
                    failed(app, problem)
                    return@post
                }
                DebugLog.event("backup_restored")
                SettingsActivity.showing()?.reload()
                toast(app, R.string.backup_restored)
            }
        }
    }

    private fun failed(app: Context, problem: BackupProblem) = toast(app, messageFor(problem))

    /** What the user is told when no backup was saved: that, and what to do (#750). */
    @StringRes
    internal fun saveMessageFor(e: Exception): Int =
        if ((e as? BackupException)?.problem == BackupProblem.WORDS_UNREADABLE) R.string.backup_save_words_unreadable else R.string.backup_save_failed

    /** What the user is told for each [BackupProblem]. */
    @StringRes
    fun messageFor(problem: BackupProblem): Int = when (problem) {
        BackupProblem.NOT_A_BACKUP -> R.string.backup_error_not_backup
        BackupProblem.DAMAGED -> R.string.backup_error_damaged
        BackupProblem.NEEDS_PASSWORD, BackupProblem.WRONG_PASSWORD -> R.string.backup_error_wrong_password
        BackupProblem.TOO_LARGE -> R.string.backup_error_too_large
        BackupProblem.NEWER_FORMAT -> R.string.backup_error_newer
        BackupProblem.NOT_WRITTEN -> R.string.backup_error_not_written
        BackupProblem.WORDS_UNREADABLE -> R.string.backup_error_words_unreadable
    }

    private fun passwordField(ctx: Context, @StringRes hint: Int) = EditText(ctx).typedText().apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        this.hint = ctx.getString(hint)
        isSingleLine = true
    }

    /** The typed characters as a char array (no String copy), and the field emptied. */
    private fun Editable.takeChars(): CharArray = CharArray(length).also { TextUtils.getChars(this, 0, length, it, 0); clear() }

    private fun progress(ctx: Context, @StringRes message: Int): AlertDialog =
        MaterialAlertDialogBuilder(ctx).setMessage(message).setCancelable(false).show()

    /** Closes [dialog]; its screen may be gone already (the phone turned meanwhile). */
    private fun dismiss(dialog: AlertDialog?) {
        runCatching { dialog?.dismiss() }
    }

    private fun toast(app: Context, @StringRes message: Int) = Toast.makeText(app, message, Toast.LENGTH_LONG).show()
}
