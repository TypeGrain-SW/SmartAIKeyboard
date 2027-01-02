package com.github.dm17ryk.smartaikeyboard.move

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.github.dm17ryk.smartaikeyboard.BuildConfig
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.backup.AppBackupStore
import com.github.dm17ryk.smartaikeyboard.backup.BackupContents
import com.github.dm17ryk.smartaikeyboard.backup.BackupException
import com.github.dm17ryk.smartaikeyboard.backup.BackupFile
import com.github.dm17ryk.smartaikeyboard.backup.BackupProblem
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.DevChannel
import com.github.dm17ryk.smartaikeyboard.debug.DevLatest
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.openKeyboardList
import com.github.dm17ryk.smartaikeyboard.settings.SettingsReset
import com.github.dm17ryk.smartaikeyboard.settings.askFullConsentIfPending
import com.github.dm17ryk.smartaikeyboard.settings.askLogsAgainIfPending
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.update.ApkChecksum
import com.github.dm17ryk.smartaikeyboard.update.ApkInstaller
import com.github.dm17ryk.smartaikeyboard.update.GithubHttp
import com.github.dm17ryk.smartaikeyboard.update.ReleaseChoice
import com.github.dm17ryk.smartaikeyboard.update.ReleaseFeed
import com.github.dm17ryk.smartaikeyboard.update.ReleaseUpdates
import com.github.dm17ryk.smartaikeyboard.update.UpdateNotice
import com.github.dm17ryk.smartaikeyboard.update.UpdatePrefs
import com.github.dm17ryk.smartaikeyboard.update.UpdateThrottle
import com.github.dm17ryk.smartaikeyboard.update.UpdateWork
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Serves the bridge's move backup (#456), and nothing else: one file, read only. Not exported; the
 * new app reads it only through the permission the hand-over grants it (FLAG_GRANT_READ_URI_PERMISSION).
 */
class MoveFileProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = AppMove.backupFile(context ?: throw FileNotFoundException("no context"))
        if (mode != "r" || uri.pathSegments != listOf(file.name) || !file.isFile) throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "application/zip"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

/**
 * The move from the old application id to the new one (#456), in the full builds only (the Play
 * build has only the new id, and nothing to move to it).
 *
 * **The bridge** is the old id's last release: this code built with -PlegacyAppId and installed over
 * the old app as an update. Its home page offers Move now ([moveCard]); the keyboard reminds of it
 * once a day. Move now:
 * 1. downloads the new app: the newest release of the new id ([ReleaseChoice.moveTarget]) with its
 *    `.sha256sum`, or in a dev build the relay's latest dev build with its size and SHA-256
 *    ([DevChannel]); checks the file, then that it is the new id signed with a certificate pinned in
 *    MOVE_TO_CERTS ([MoveDownload]); installs it through the updater's installer ([ApkInstaller]).
 * 2. Once the new app is installed with a pinned certificate, and Settings is on the screen, makes
 *    a backup with [BackupContents.moveExtras] and hands it to the new app's [MoveInActivity] as a
 *    content address of [MoveFileProvider], readable by that app only, for a result, so Android
 *    tells the new app who sent it.
 *
 * **The new app** takes the backup only from the old id signed with a certificate pinned in
 * MOVE_FROM_CERTS ([checkSender]), restores it, opens its Settings with Android's keyboard settings
 * on top, then, while the old app is installed, asks once per start to remove it (ACTION_DELETE).
 */
object AppMove {
    private const val TAG = "AppMove"

    /** The move's FileProvider authority: the app's id with this after it. */
    const val AUTHORITY_SUFFIX = ".move"

    /** files/move: the folder of the one file the move's provider serves; out of Android's backup. */
    const val MOVE_DIR = SettingsReset.APP_MOVE_DIR
    private const val MOVE_FILE = "typegrain-move.zip"
    private const val APK_FILE = "move-new-app.apk"
    private const val IN_ACTIVITY = "com.github.dm17ryk.smartaikeyboard.move.MoveInActivity"
    private const val API = "https://api.github.com/repos/${ReleaseUpdates.REPO}"
    private const val MAX_APK_BYTES = 512L * 1024 * 1024
    private const val MAX_CHECKSUM_BYTES = 4 * 1024
    @VisibleForTesting
    internal const val REQUEST_HAND_OVER = 456
    private const val NOTIFICATION_ID = 456
    private const val CHANNEL = "updates"

    /** [MoveInActivity]'s answer when this app already took an earlier move's backup. */
    const val RESULT_ALREADY_MOVED = Activity.RESULT_FIRST_USER + 1

    /** [MoveInActivity]'s answer when this app has words of its own, which the backup would replace. */
    const val RESULT_IN_USE = Activity.RESULT_FIRST_USER + 2

    /** In place of this build's role, for tests only (tests run as the new id). */
    @VisibleForTesting
    @Volatile
    var roleForTests: MoveRole? = null

    /** In place of both sides' pinned certificates, for tests only. */
    @VisibleForTesting
    @Volatile
    var pinsForTests: Set<String>? = null

    val role: MoveRole get() = roleForTests ?: MoveRole.of(BuildConfig.APPLICATION_ID, BuildConfig.OLD_APP_ID)

    /** This build is the bridge: the old id's last release, which offers the move. */
    val isBridge: Boolean get() = role == MoveRole.BRIDGE

    private val fromPins: Set<String> get() = pinsForTests ?: CertPins.parse(BuildConfig.MOVE_FROM_CERTS)
    private val toPins: Set<String> get() = pinsForTests ?: CertPins.parse(BuildConfig.MOVE_TO_CERTS)

    /** The new app asked to remove the old one in this process already (main thread only). */
    private var askedThisStart = false

    /**
     * The Settings screen that asks the consents after the move (#474) now, or null (main thread only).
     * Its dialogs go with it, unanswered, when it is made again (the phone turned): a screen that is gone
     * no longer counts, and the next resume asks again.
     */
    private var consentsShownIn: WeakReference<Activity>? = null

    /** The full-log consent was answered in this round, a Not now too: a new screen goes on with the words. */
    private var fullConsentAnswered = false

    /** What the pages left to the round (#474), run when it ends: Typing logs shows its switches again. */
    private val afterConsents = mutableListOf<() -> Unit>()

    /** A hand-over is being prepared (one at a time). */
    private val handing = AtomicBoolean(false)
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "app-move").apply { isDaemon = true } }

    // ------------------------------------------------------------------ certificates

    /** The SHA-256 of [pkg]'s current signing certificates, or null when it is not installed. */
    fun signers(pm: PackageManager, pkg: String): Set<String>? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            if (info == null) emptySet() else currentSigners(info)
        } else {
            @Suppress("DEPRECATION")
            digests(pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures)
        }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** The signers that sign now: all of a multi-signer app, else the last of the rotation history. */
    @RequiresApi(Build.VERSION_CODES.P)
    private fun currentSigners(info: android.content.pm.SigningInfo): Set<String> =
        if (info.hasMultipleSigners()) digests(info.apkContentsSigners)
        else digests(info.signingCertificateHistory?.takeLast(1)?.toTypedArray())

    private fun digests(signatures: Array<Signature>?): Set<String> = signatures.orEmpty().map { sig ->
        MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
    }.toSet()

    /**
     * The package name of the APK [apk] and its signers. The signers are null when Android cannot read
     * them from a file (before API 28, which reads only v1 signatures); the installed app is checked then.
     */
    private fun archive(pm: PackageManager, apk: File): Pair<String?, Set<String>?> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES) ?: return null to null
            return info.packageName to info.signingInfo?.let(::currentSigners)
        }
        return pm.getPackageArchiveInfo(apk.path, 0)?.packageName to null
    }

    /** Whether [pkg] is installed: no signing certificates read, so cheap enough for the main thread. */
    fun installed(context: Context, pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** The new app is installed and signed with a pinned certificate: the backup may go to it. Off the main thread. */
    private fun newAppReady(context: Context): Boolean =
        signers(context.packageManager, BuildConfig.NEW_APP_ID)?.let { CertPins.matches(it, toPins) } == true

    // ------------------------------------------------------------------ the bridge

    /**
     * Move now: downloads, checks and installs the new app, unless it is in already. False when work
     * already runs, or while the new app may still be reading the last backup ([handOverPending]): a new
     * start would delete that backup under it.
     */
    fun start(context: Context): Boolean {
        val app = context.applicationContext
        if (handOverPending(app)) return false
        return UpdateWork.start(UpdateWork.Kind.MOVE) { fetchAndInstall(app) }
    }

    /** A hand-over is out and may still be answered: its wait ([MoveHandOver.ANSWER_WAIT_MS]) has not run out. */
    fun handOverPending(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        val prefs = MovePrefs(context)
        return prefs.status?.kind == MoveStatus.Kind.HANDING_OVER && !MoveHandOver.unanswered(prefs.handOverAt, now)
    }

    private fun fetchAndInstall(app: Context) {
        val prefs = MovePrefs(app)
        prefs.requested = true
        prefs.status = null
        deleteBackup(app) // a fresh start: the hand-over writes a new one
        if (newAppReady(app)) {
            log(app, "ready")
            return // the hand-over follows on the screen (UpdateWork tells the card)
        }
        if (toPins.isEmpty()) return stop(app, MoveStatus(MoveStatus.Kind.NO_PINS))
        // Someone else's build under the new id: Android would not install ours over it, and nothing goes to it.
        if (installed(app, BuildConfig.NEW_APP_ID)) return stop(app, MoveStatus(MoveStatus.Kind.WRONG_SIGNER))
        val apk = File(app.cacheDir, APK_FILE)
        val http = GithubHttp(token = null)
        try {
            val failed = if (BuildConfig.DEBUG) fromRelay(http, apk) else fromRelease(app, http, apk)
            if (failed != null) {
                apk.delete()
                return stop(app, failed)
            }
            val (pkg, signers) = archive(app.packageManager, apk)
            if (!MoveDownload.acceptable(pkg, signers, BuildConfig.NEW_APP_ID, toPins)) {
                apk.delete()
                return stop(app, MoveStatus(MoveStatus.Kind.CHECK_FAILED), "wrong_app")
            }
        } catch (e: IOException) {
            Log.w(TAG, "download failed", e)
            apk.delete()
            return stop(app, MoveStatus(MoveStatus.Kind.DOWNLOAD_FAILED, e.message.orEmpty()))
        } catch (e: org.json.JSONException) {
            apk.delete()
            return stop(app, MoveStatus(MoveStatus.Kind.DOWNLOAD_FAILED, e.message.orEmpty()))
        }
        prefs.status = MoveStatus(MoveStatus.Kind.INSTALLING)
        log(app, "installing")
        try {
            ApkInstaller.install(app, apk, ApkInstaller.Channel.MOVE, BuildConfig.NEW_APP_ID)
        } catch (e: IOException) {
            installFailed(app, apk, e)
        } catch (e: RuntimeException) {
            // createSession and commit throw IllegalStateException, SecurityException and the like.
            installFailed(app, apk, e)
        }
    }

    private fun installFailed(app: Context, apk: File, e: Exception) {
        Log.w(TAG, "install failed", e)
        apk.delete()
        stop(app, MoveStatus(MoveStatus.Kind.INSTALL_FAILED, e.message ?: e.javaClass.simpleName))
    }

    /** The move stopped at [status]: only a fresh Move now tries again, so nothing retries in a loop. */
    private fun stop(app: Context, status: MoveStatus, result: String = status.kind.name.lowercase()) {
        val prefs = MovePrefs(app)
        prefs.requested = false
        prefs.status = status
        log(app, result)
    }

    /** The new id's newest release into [apk], checked against its `.sha256sum`; null when it is in, else why not. */
    private fun fromRelease(app: Context, http: GithubHttp, apk: File): MoveStatus? {
        val (code, text) = http.request("GET", "$API/releases?per_page=30")
        if (code != 200) return MoveStatus(MoveStatus.Kind.DOWNLOAD_FAILED, "GitHub answered $code")
        // A beta bridge, or Beta versions on, takes a beta of the new app too.
        val prereleases = ReleaseUpdates.installedVersion()?.let { ReleaseChoice.offersPrereleases(it, UpdatePrefs(app).betas) } ?: true
        val target = ReleaseChoice.moveTarget(ReleaseFeed.parse(text), prereleases) ?: return MoveStatus(MoveStatus.Kind.NOT_FOUND)
        http.download("$API/releases/assets/${target.apk.id}", apk, MAX_APK_BYTES)
        val sums = http.downloadText("$API/releases/assets/${target.checksum.id}", MAX_CHECKSUM_BYTES)
        return if (ApkChecksum.verify(apk, sums, target.apk.name) == ApkChecksum.Verdict.OK) null
        else MoveStatus(MoveStatus.Kind.CHECK_FAILED)
    }

    /**
     * A dev bridge: the relay's newest dev build of the new id (#338, its own slot) into [apk], checked
     * against its size and SHA-256.
     */
    private fun fromRelay(http: GithubHttp, apk: File): MoveStatus? {
        val latest = DevChannel.latestUrl(CrashRelay.url, BuildConfig.NEW_APP_ID, BuildConfig.OLD_APP_ID)
            .ifEmpty { return MoveStatus(MoveStatus.Kind.NOT_FOUND) }
        val (code, text) = http.request("GET", latest)
        val build = when (val answer = DevChannel.answerOf(code, text)) {
            is DevLatest.Found -> answer.build
            is DevLatest.Failed -> return MoveStatus(MoveStatus.Kind.DOWNLOAD_FAILED, answer.reason)
            else -> return MoveStatus(MoveStatus.Kind.NOT_FOUND)
        }
        if (!DevChannel.isFor(build, BuildConfig.NEW_APP_ID)) return MoveStatus(MoveStatus.Kind.NOT_FOUND)
        val url = DevChannel.apkUrl(latest, build) ?: return MoveStatus(MoveStatus.Kind.NOT_FOUND)
        http.download(url, apk, build.size)
        return if (DevChannel.verify(apk, build) == ApkChecksum.Verdict.OK) null else MoveStatus(MoveStatus.Kind.CHECK_FAILED)
    }

    /** Android's installer answered for the new app (InstallResultReceiver). */
    internal fun installResult(context: Context, success: Boolean, message: String) {
        when {
            // Installed and signed with a pinned key: the hand-over follows when Settings is on the screen.
            success && newAppReady(context) -> {
                MovePrefs(context).status = null
                log(context, "installed")
            }
            // Android 7 to 8.1 cannot read a file's signer before the install (archive): the installed
            // app is checked instead, and nothing goes to someone else's build.
            success -> stop(context, MoveStatus(MoveStatus.Kind.WRONG_SIGNER))
            else -> stop(context, MoveStatus(MoveStatus.Kind.INSTALL_FAILED, message))
        }
        File(context.cacheDir, APK_FILE).delete()
        UpdateWork.changed()
    }

    /** The card's line: what the move is doing, or what it came to; null before Move now. */
    fun statusText(context: Context): String? {
        if (UpdateWork.running == UpdateWork.Kind.MOVE) return context.getString(R.string.move_downloading)
        val prefs = MovePrefs(context)
        val status = prefs.status
        // Installed (a cheap look; its signer was checked when it installed, and is again before the hand-over).
        val ready = (status == null || status.kind == MoveStatus.Kind.INSTALLING) && prefs.requested &&
            installed(context, BuildConfig.NEW_APP_ID)
        if (ready) return context.getString(R.string.move_handing_over)
        status ?: return null
        val reason = when (status.kind) {
            MoveStatus.Kind.INSTALLING -> return context.getString(R.string.move_installing)
            MoveStatus.Kind.HANDING_OVER -> return context.getString(R.string.move_handing_over)
            MoveStatus.Kind.HANDED_OVER -> return context.getString(R.string.move_handed_over)
            MoveStatus.Kind.ALREADY_MOVED -> return context.getString(R.string.move_already_moved)
            MoveStatus.Kind.NEW_APP_IN_USE -> return context.getString(R.string.move_new_app_in_use)
            MoveStatus.Kind.NOT_FOUND -> context.getString(R.string.move_failed_not_found)
            MoveStatus.Kind.CHECK_FAILED -> context.getString(R.string.move_failed_check)
            MoveStatus.Kind.NO_PINS -> context.getString(R.string.move_failed_no_pins)
            MoveStatus.Kind.WRONG_SIGNER -> context.getString(R.string.move_failed_signer)
            MoveStatus.Kind.NOT_TAKEN -> context.getString(R.string.move_failed_not_taken)
            MoveStatus.Kind.DOWNLOAD_FAILED -> context.getString(R.string.move_failed_download, status.detail)
            MoveStatus.Kind.INSTALL_FAILED -> context.getString(R.string.move_failed_install, status.detail)
            // The detail is an exception's English text: logged, never put in a translated sentence (#751).
            MoveStatus.Kind.HAND_OVER_FAILED -> context.getString(R.string.move_failed_hand_over)
            MoveStatus.Kind.WORDS_UNREADABLE -> context.getString(R.string.move_failed_words_unreadable)
        }
        return context.getString(R.string.move_failed, reason)
    }

    /** The keyboard hid, in the bridge: a reminder of the move, at most once a day, until it is done. */
    fun onKeyboardHidden(context: Context) {
        val app = context.applicationContext
        // A backup left by a hand-over nobody answered goes even if Settings is never opened again.
        settleHandOver(app)
        val prefs = MovePrefs(app)
        val kind = prefs.status?.kind
        if (kind == MoveStatus.Kind.HANDED_OVER || kind == MoveStatus.Kind.ALREADY_MOVED) return
        val now = System.currentTimeMillis()
        if (!UpdateThrottle.due(now, prefs.lastNoticeAt)) return
        prefs.lastNoticeAt = now
        showNotice(app)
    }

    // allowed() checks POST_NOTIFICATIONS (Android 13+) before anything is posted.
    @SuppressLint("MissingPermission")
    private fun showNotice(context: Context) {
        if (!UpdateNotice.allowed(context)) return
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.updates_channel))
                .build(),
        )
        val home = Intent(context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val open = PendingIntent.getActivity(context, NOTIFICATION_ID, home, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.move_title))
            .setContentText(context.getString(R.string.move_notice_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    /**
     * The bridge hands its backup to the new app when Move now was tapped and the new app is in, with
     * a pinned certificate. [activity] is on the screen: the new app's screen opens from it, for a
     * result ([onActivityResult]). A failure stops the move ([stop]): only a fresh Move now tries again.
     */
    fun handOverIfReady(activity: Activity) {
        if (!isBridge || activity.isFinishing) return
        val app = activity.applicationContext
        val prefs = MovePrefs(app)
        if (!prefs.requested || UpdateWork.running == UpdateWork.Kind.MOVE) return
        if (!handing.compareAndSet(false, true)) return
        worker.execute {
            // Off the main thread: the signing lookup, then the backup, made now and not at Move now, so
            // the words typed while the new app installed go along.
            val made = if (newAppReady(app)) runCatching { writeBackup(app) } else null
            activity.runOnUiThread {
                handing.set(false)
                made ?: return@runOnUiThread // not installed yet: installResult tells the card
                val uri = made.getOrElse { e ->
                    handOverFailed(app, e)
                    return@runOnUiThread
                }
                if (activity.isFinishing || activity.isDestroyed) {
                    deleteBackup(app) // the next Settings on the screen makes it again
                    return@runOnUiThread
                }
                val intent = Intent()
                    .setClassName(BuildConfig.NEW_APP_ID, IN_ACTIVITY)
                    .setDataAndType(uri, "application/zip")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    // For a result, so that Android tells the new app which app started it (getCallingPackage).
                    activity.startActivityForResult(intent, REQUEST_HAND_OVER)
                    prefs.requested = false
                    prefs.handOverAt = System.currentTimeMillis()
                    // Not "handed over" yet: only the new app's RESULT_OK says so (onActivityResult).
                    prefs.status = MoveStatus(MoveStatus.Kind.HANDING_OVER)
                    log(app, "handing_over")
                } catch (e: ActivityNotFoundException) {
                    handOverFailed(app, e) // the new app has no MoveInActivity (a Play install)
                } catch (e: SecurityException) {
                    handOverFailed(app, e)
                }
                UpdateWork.changed()
            }
        }
    }

    private fun handOverFailed(app: Context, e: Throwable) {
        Log.w(TAG, "hand-over failed", e)
        deleteBackup(app)
        val unreadable = (e as? BackupException)?.problem == BackupProblem.WORDS_UNREADABLE
        stop(app, if (unreadable) MoveStatus(MoveStatus.Kind.WORDS_UNREADABLE) else MoveStatus(MoveStatus.Kind.HAND_OVER_FAILED, e.message ?: e.javaClass.simpleName))
        UpdateWork.changed()
    }

    /**
     * The new app's answer to the hand-over (Settings' onActivityResult): taken only with RESULT_OK.
     * The backup, the words in plain text, is deleted whatever the answer. False for another request.
     */
    fun onActivityResult(context: Context, requestCode: Int, resultCode: Int): Boolean {
        if (!isBridge || requestCode != REQUEST_HAND_OVER) return false
        deleteBackup(context)
        val kind = when (resultCode) {
            Activity.RESULT_OK -> MoveStatus.Kind.HANDED_OVER
            RESULT_ALREADY_MOVED -> MoveStatus.Kind.ALREADY_MOVED
            RESULT_IN_USE -> MoveStatus.Kind.NEW_APP_IN_USE
            else -> MoveStatus.Kind.NOT_TAKEN
        }
        MovePrefs(context).status = MoveStatus(kind)
        log(context, kind.name.lowercase())
        UpdateWork.changed()
        return true
    }

    /**
     * Settings came back in the bridge, or the keyboard hid: no answered hand-over keeps its backup. A
     * hand-over with no answer yet (the bridge's process was stopped and started again while the new app
     * had its screen) may still be read and answered, so it is called not taken, and its backup deleted,
     * only once it had [MoveHandOver.ANSWER_WAIT_MS] to answer. An answer that comes later still counts
     * ([onActivityResult]). Nothing is touched while a hand-over is being prepared (Move now tapped).
     */
    @VisibleForTesting
    internal fun settleHandOver(context: Context, now: Long = System.currentTimeMillis()) {
        val prefs = MovePrefs(context)
        if (handing.get() || prefs.requested) return // its backup is being made, or about to be
        when (prefs.status?.kind) {
            MoveStatus.Kind.HANDING_OVER -> if (MoveHandOver.unanswered(prefs.handOverAt, now)) {
                deleteBackup(context)
                prefs.status = MoveStatus(MoveStatus.Kind.NOT_TAKEN)
                log(context, "not_taken")
                UpdateWork.changed()
            }
            null, MoveStatus.Kind.INSTALLING -> Unit // a hand-over may still follow
            else -> deleteBackup(context)
        }
    }

    /** Where the bridge keeps the move's backup: files/move, private to the app. */
    internal fun backupFile(context: Context): File = File(File(context.filesDir, MOVE_DIR), MOVE_FILE)

    /** The backup holds the words in plain text: it lives only from the hand-over to the new app's answer. */
    private fun deleteBackup(context: Context) {
        val file = backupFile(context)
        if (file.exists() && !file.delete()) Log.w(TAG, "cannot delete the move's backup")
    }

    /** The move's backup, with [BackupContents.moveExtras], in [backupFile]; its content address ([MoveFileProvider]). */
    @VisibleForTesting
    internal fun writeBackup(app: Context): Uri {
        val bytes = BackupFile.write(AppBackupStore.collect(app, move = true), password = null)
        val file = backupFile(app)
        val dir = file.parentFile!!
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot make $MOVE_DIR")
        file.writeBytes(bytes)
        return Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(app.packageName + AUTHORITY_SUFFIX)
            .appendPath(MOVE_FILE).build()
    }

    // ------------------------------------------------------------------ the new app

    /** Whether the new app takes the hand-off from [caller] of [uri]: see [MoveSender.check]. */
    fun checkSender(context: Context, caller: String?, uri: Uri?): SenderVerdict {
        val authority = BuildConfig.OLD_APP_ID + AUTHORITY_SUFFIX
        val owner = uri?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT && it.authority == authority }
            ?.let { context.packageManager.resolveContentProvider(authority, 0)?.packageName }
        return MoveSender.check(caller, BuildConfig.OLD_APP_ID, fromPins, owner) { signers(context.packageManager, it) }
    }

    /**
     * Why this app does not take a move's backup now, or null when it does (off the main thread: it
     * reads the word files). A backup replaces the words and settings, so it goes only to an app that
     * never took one and has no words of its own: a second Move now, or one after this app was used,
     * would wipe the words learned here. Refusing is the safe choice: nothing is lost on either side,
     * and both apps keep their words; the old app's card and this app's message say what to do.
     */
    fun refusal(context: Context): TakeOverRefusal? = MoveTakeOver.refusal(
        alreadyMoved = MovePrefs(context).movedFrom != null,
        hasOwnWords = BackupContents.hasOwnWords(AppBackupStore(context)),
    )

    /** For tests: runs after the backup is read and checked, just before the restore goes to the personal data's thread. */
    @VisibleForTesting
    @Volatile
    var beforeRestoreForTests: (() -> Unit)? = null

    /**
     * Reads the backup at [uri], checks all of it, and restores it with [BackupContents.moveExtras],
     * all or nothing; then records the move. Returns null when taken, or the refusal when this app got
     * words of its own, or a move, while the backup was read ([refusal], checked again under the
     * personal data's thread, in one step with the restore: a word the keyboard saves meanwhile is never replaced).
     * Throws on any problem, with nothing changed.
     */
    fun takeOver(context: Context, uri: Uri): TakeOverRefusal? {
        val bytes = context.contentResolver.openInputStream(uri)?.use { BackupFile.readAll(it) }
            ?: throw IOException("cannot open the backup")
        val plan = BackupContents.plan(BackupFile.read(bytes, null, BackupContents.moveSchema), move = true)
        beforeRestoreForTests?.invoke()
        // On the personal data's own thread, where the keyboard's saves run too (#736): no word is saved
        // between the check and the restore. Its reads and the import inside run at once there.
        val refused = PersonalData.of(context).exclusive {
            refusal(context) ?: run {
                AppBackupStore.restore(context, plan)
                MovePrefs(context).markMoved(BuildConfig.OLD_APP_ID, System.currentTimeMillis())
                null
            }
        }
        log(context, if (refused == null) "taken" else "refused_${refused.name.lowercase()}")
        return refused
    }

    /**
     * After a move: this app's Settings in a task of its own, with Android's keyboard settings on top
     * to turn its keyboard on.
     */
    fun arrived(context: Context) {
        val app = context.applicationContext
        val settings = Intent(app, SettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        app.openKeyboardList { list ->
            app.startActivities(arrayOf(settings, list))
            // First of the two messages: what to tap stays up while the list is looked at.
            Toast.makeText(app, R.string.move_done, Toast.LENGTH_LONG).show()
        }
    }

    /** Settings came to the screen: the bridge's hand-over, or the new app's request to remove the old one. */
    fun onSettingsResumed(activity: Activity) {
        if (isBridge) {
            settleHandOver(activity.applicationContext)
            handOverIfReady(activity)
            return
        }
        val prefs = MovePrefs(activity)
        if (prefs.movedFrom == null) return // no package lookups for the ones that never moved
        when {
            prefs.consentsAsked -> askRemoveOld(activity)
            consentsShowing() -> Unit // the request to remove the old app follows the last answer
            else -> askConsents(activity)
        }
    }

    /**
     * Whether the round of consents after the move (#474) is still to come, or under way: a page then
     * leaves its own prompt for them to the round, so one consent dialog shows at a time, the full log's
     * before the words'. When true, [after] runs once the round ends, to show what was answered.
     */
    fun asksConsents(activity: Activity, after: () -> Unit = {}): Boolean {
        if (isBridge) return false
        val prefs = MovePrefs(activity)
        if (prefs.movedFrom == null || prefs.consentsAsked) return false
        afterConsents += after
        return true
    }

    /** A screen asks the consents now; one that is gone (made again, or closed) took its dialogs with it. */
    private fun consentsShowing(): Boolean = consentsShownIn?.get()?.let { !it.isFinishing && !it.isDestroyed } == true

    /**
     * Once after the move (#474): the consents the move does not carry, one after another, then the request
     * to remove the old app, so Android's uninstall screen never covers a consent dialog. Counted as asked
     * only after the last answer: a round cut short by a new screen or a new start is asked again.
     */
    private fun askConsents(activity: Activity) {
        consentsShownIn = WeakReference(activity)
        afterConsents.clear() // left by a screen that is gone; this one's page adds its own
        askConsentsThen(activity) {
            consentsShownIn = null
            fullConsentAnswered = false
            MovePrefs(activity).consentsAsked = true
            afterConsents.toList().also { afterConsents.clear() }.forEach { it() }
            askRemoveOld(activity)
        }
    }

    /**
     * Asks Debug mode's relay consent when it waits and was not answered in this round, then the words'
     * consent when it waits, with the dialogs the Debug and Typing logs pages use. Not now keeps its logs
     * unsent as there. [then] runs once, after the last answer, at once when nothing is pending.
     */
    private fun askConsentsThen(activity: Activity, then: () -> Unit) {
        fun words() {
            fullConsentAnswered = true
            if (!activity.askLogsAgainIfPending(then)) then()
        }
        if (fullConsentAnswered || !activity.askFullConsentIfPending(done = ::words)) words()
    }

    private fun askRemoveOld(activity: Activity) {
        val old = BuildConfig.OLD_APP_ID
        if (!MoveReminder.shouldAsk(true, installed(activity, old), askedThisStart)) return
        askedThisStart = true
        Toast.makeText(activity, R.string.move_remove_old, Toast.LENGTH_LONG).show()
        try {
            activity.startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", old, null)))
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "no uninstaller", e)
        }
    }

    /** For tests: a new start of the app (the reminder asks again). */
    @VisibleForTesting
    fun resetStartForTests() {
        askedThisStart = false
        consentsShownIn = null
        fullConsentAnswered = false
        afterConsents.clear()
    }

    /** An `app_move` event (Debug mode only): what the move did, no words. */
    private fun log(context: Context, result: String) {
        DebugLog.ensureInit(context)
        DebugLog.event("app_move", "result" to result, "role" to role.name.lowercase())
    }
}
