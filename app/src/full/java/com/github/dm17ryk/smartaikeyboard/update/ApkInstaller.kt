package com.github.dm17ryk.smartaikeyboard.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import java.io.File

/**
 * Installs a downloaded APK over this app through PackageInstaller: Debug mode's development builds
 * (DebugSync) and, in release builds, the published releases (#335). Signed with the same key as the
 * installed build, it installs as an update and keeps the settings, dictionaries and models.
 */
object ApkInstaller {
    /** Where the APK came from: says where a failed install is reported. */
    enum class Channel { DEV, RELEASE }

    const val EXTRA_CHANNEL = "update_channel"

    fun install(context: Context, apk: File, channel: Channel) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            // After the first update made by this app, later ones install without a prompt.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("update.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; session.fsync(out) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val intent = Intent(context, InstallResultReceiver::class.java).putExtra(EXTRA_CHANNEL, channel.name)
            val result = PendingIntent.getBroadcast(context, id, intent, flags)
            session.commit(result.intentSender)
        }
    }
}

/** Result of an update install; asks the user to confirm when Android requires it. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
            if (intent.getStringExtra(ApkInstaller.EXTRA_CHANNEL) == ApkInstaller.Channel.RELEASE.name) {
                ReleaseUpdates.installFailed(context, message)
            } else {
                DebugPrefs(context).status = "Update not installed: $message"
            }
        }
    }
}
