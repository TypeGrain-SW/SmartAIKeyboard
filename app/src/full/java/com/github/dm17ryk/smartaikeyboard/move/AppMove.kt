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
import android.provider.Settings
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
import com.github.dm17ryk.smartaikeyboard.backup.BackupFile
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.debug.DevChannel
import com.github.dm17ryk.smartaikeyboard.debug.DevLatest
import com.github.dm17ryk.smartaikeyboard.feedback.CrashRelay
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsReset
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
    private const val REQUEST_HAND_OVER = 456
    private const val NOTIFICATION_ID = 456
    private const val CHANNEL = "updates"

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

    fun installed(context: Context, pkg: String): Boolean = signers(context.packageManager, pkg) != null

    /** The new app is installed and signed with a pinned certificate: the backup may go to it. */
    private fun newAppReady(context: Context): Boolean =
        signers(context.packageManager, BuildConfig.NEW_APP_ID)?.let { CertPins.matches(it, toPins) } == true

    // ------------------------------------------------------------------ the bridge

    /** Move now: downloads, checks and installs the new app, unless it is in already. False when work already runs. */
    fun start(context: Context): Boolean {
        val app = context.applicationContext
        return UpdateWork.start(UpdateWork.Kind.MOVE) { fetchAndInstall(app) }
    }

    private fun fetchAndInstall(app: Context) {
        val prefs = MovePrefs(app)
        prefs.requested = true
        prefs.status = null
        if (newAppReady(app)) {
            log(app, "ready")
            return // the hand-over follows on the screen (UpdateWork tells the card)
        }
        if (toPins.isEmpty()) {
            prefs.status = MoveStatus(MoveStatus.Kind.NO_PINS)
            log(app, "no_pins")
            return
        }
        val apk = File(app.cacheDir, APK_FILE)
        val http = GithubHttp(token = null)
        try {
            val failed = if (BuildConfig.DEBUG) fromRelay(http, apk) else fromRelease(app, http, apk)
            if (failed != null) {
                apk.delete()
                prefs.status = failed
                log(app, failed.kind.name.lowercase())
                return
            }
            val (pkg, signers) = archive(app.packageManager, apk)
            if (!MoveDownload.acceptable(pkg, signers, BuildConfig.NEW_APP_ID, toPins)) {
                apk.delete()
                prefs.status = MoveStatus(MoveStatus.Kind.CHECK_FAILED)
                log(app, "wrong_app")
                return
            }
            prefs.status = MoveStatus(MoveStatus.Kind.INSTALLING)
            log(app, "installing")
            ApkInstaller.install(app, apk, ApkInstaller.Channel.MOVE, BuildConfig.NEW_APP_ID)
        } catch (e: IOException) {
            Log.w(TAG, "download failed", e)
            apk.delete()
            prefs.status = MoveStatus(MoveStatus.Kind.DOWNLOAD_FAILED, e.message.orEmpty())
            log(app, "download_failed")
        } catch (e: SecurityException) {
            prefs.status = MoveStatus(MoveStatus.Kind.INSTALL_FAILED, e.message.orEmpty())
            log(app, "install_failed")
        } catch (e: org.json.JSONException) {
            prefs.status = MoveStatus(MoveStatus.Kind.DOWNLOAD_FAILED, e.message.orEmpty())
            log(app, "download_failed")
        }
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

    /** A dev bridge: the relay's newest dev build (#338) into [apk], checked against its size and SHA-256. */
    private fun fromRelay(http: GithubHttp, apk: File): MoveStatus? {
        val latest = DevChannel.latestUrl(CrashRelay.url).ifEmpty { return MoveStatus(MoveStatus.Kind.NOT_FOUND) }
        val (code, text) = http.request("GET", latest)
        val build = when (val answer = DevChannel.answerOf(code, text)) {
            is DevLatest.Found -> answer.build
            is DevLatest.Failed -> return MoveStatus(MoveStatus.Kind.DOWNLOAD_FAILED, answer.reason)
            else -> return MoveStatus(MoveStatus.Kind.NOT_FOUND)
        }
        val url = DevChannel.apkUrl(latest, build) ?: return MoveStatus(MoveStatus.Kind.NOT_FOUND)
        http.download(url, apk, build.size)
        return if (DevChannel.verify(apk, build) == ApkChecksum.Verdict.OK) null else MoveStatus(MoveStatus.Kind.CHECK_FAILED)
    }

    /** Android's installer answered for the new app (InstallResultReceiver). */
    internal fun installResult(context: Context, success: Boolean, message: String) {
        val prefs = MovePrefs(context)
        if (success) {
            prefs.status = null // installed: the hand-over follows when Settings is on the screen
            log(context, "installed")
        } else {
            prefs.requested = false
            prefs.status = MoveStatus(MoveStatus.Kind.INSTALL_FAILED, message)
            log(context, "install_failed")
        }
        File(context.cacheDir, APK_FILE).delete()
        UpdateWork.changed()
    }

    /** The card's line: what the move is doing, or what it came to; null before Move now. */
    fun statusText(context: Context): String? {
        if (UpdateWork.running == UpdateWork.Kind.MOVE) return context.getString(R.string.move_downloading)
        val prefs = MovePrefs(context)
        val status = prefs.status
        val ready = (status == null || status.kind == MoveStatus.Kind.INSTALLING) && prefs.requested && newAppReady(context)
        if (ready) return context.getString(R.string.move_handing_over)
        status ?: return null
        val reason = when (status.kind) {
            MoveStatus.Kind.INSTALLING -> return context.getString(R.string.move_installing)
            MoveStatus.Kind.HANDED_OVER -> return context.getString(R.string.move_handed_over)
            MoveStatus.Kind.NOT_FOUND -> context.getString(R.string.move_failed_not_found)
            MoveStatus.Kind.CHECK_FAILED -> context.getString(R.string.move_failed_check)
            MoveStatus.Kind.NO_PINS -> context.getString(R.string.move_failed_no_pins)
            MoveStatus.Kind.DOWNLOAD_FAILED -> context.getString(R.string.move_failed_download, status.detail)
            MoveStatus.Kind.INSTALL_FAILED -> context.getString(R.string.move_failed_install, status.detail)
            MoveStatus.Kind.HAND_OVER_FAILED -> context.getString(R.string.move_failed_hand_over, status.detail)
        }
        return context.getString(R.string.move_failed, reason)
    }

    /** The keyboard hid, in the bridge: a reminder of the move, at most once a day, until it is done. */
    fun onKeyboardHidden(context: Context) {
        val app = context.applicationContext
        val prefs = MovePrefs(app)
        if (prefs.status?.kind == MoveStatus.Kind.HANDED_OVER) return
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
     * a pinned certificate. [activity] is on the screen: the new app's screen opens from it.
     */
    fun handOverIfReady(activity: Activity) {
        if (!isBridge || activity.isFinishing) return
        val app = activity.applicationContext
        val prefs = MovePrefs(app)
        if (!prefs.requested || UpdateWork.running == UpdateWork.Kind.MOVE || !newAppReady(app)) return
        if (!handing.compareAndSet(false, true)) return
        worker.execute {
            // Made now, not at Move now: the words typed while the new app installed go along.
            val made = runCatching { writeBackup(app) }
            activity.runOnUiThread {
                handing.set(false)
                val uri = made.getOrElse { e ->
                    Log.w(TAG, "backup failed", e)
                    prefs.status = MoveStatus(MoveStatus.Kind.HAND_OVER_FAILED, e.message.orEmpty())
                    UpdateWork.changed()
                    return@runOnUiThread
                }
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                val intent = Intent()
                    .setClassName(BuildConfig.NEW_APP_ID, IN_ACTIVITY)
                    .setDataAndType(uri, "application/zip")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    // For a result, so that Android tells the new app which app started it (getCallingPackage).
                    activity.startActivityForResult(intent, REQUEST_HAND_OVER)
                    prefs.requested = false
                    prefs.status = MoveStatus(MoveStatus.Kind.HANDED_OVER)
                    log(app, "handed_over")
                } catch (e: ActivityNotFoundException) {
                    prefs.status = MoveStatus(MoveStatus.Kind.HAND_OVER_FAILED, e.message.orEmpty())
                }
                UpdateWork.changed()
            }
        }
    }

    /** Where the bridge keeps the move's backup: files/move, private to the app. */
    internal fun backupFile(context: Context): File = File(File(context.filesDir, MOVE_DIR), MOVE_FILE)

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
     * Reads the backup at [uri], checks all of it, and restores it with [BackupContents.moveExtras],
     * all or nothing; then records the move. Throws on any problem, with nothing changed.
     */
    fun takeOver(context: Context, uri: Uri) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { BackupFile.readAll(it) }
            ?: throw IOException("cannot open the backup")
        val plan = BackupContents.plan(BackupFile.read(bytes, null, BackupContents.moveSchema), move = true)
        AppBackupStore.restore(context, plan)
        MovePrefs(context).markMoved(BuildConfig.OLD_APP_ID, System.currentTimeMillis())
        log(context, "taken")
    }

    /**
     * After a move: this app's Settings in a task of its own, with Android's keyboard settings on top
     * to turn its keyboard on.
     */
    fun arrived(context: Context) {
        val app = context.applicationContext
        val settings = Intent(app, SettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        app.startActivities(arrayOf(settings, Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)))
        Toast.makeText(app, R.string.move_done, Toast.LENGTH_LONG).show()
    }

    /** Settings came to the screen: the bridge's hand-over, or the new app's request to remove the old one. */
    fun onSettingsResumed(activity: Activity) {
        if (isBridge) {
            handOverIfReady(activity)
            return
        }
        val moved = MovePrefs(activity).movedFrom != null
        if (!moved) return // no package lookups for the ones that never moved
        val old = BuildConfig.OLD_APP_ID
        if (!MoveReminder.shouldAsk(moved, installed(activity, old), askedThisStart)) return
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
    }

    /** An `app_move` event (Debug mode only): what the move did, no words. */
    private fun log(context: Context, result: String) {
        DebugLog.ensureInit(context)
        DebugLog.event("app_move", "result" to result, "role" to role.name.lowercase())
    }
}
