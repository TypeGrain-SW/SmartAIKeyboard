package com.github.dm17ryk.smartaikeyboard.update

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage

/**
 * The notification that a new version is out (#335): its version and notes, and a tap opens
 * Settings > About, where it is installed. Shown only when the user allows notifications.
 */
object UpdateNotice {
    private const val CHANNEL = "updates"
    private const val NOTIFICATION_ID = 335
    private const val NOTES_MAX = 400

    /** Whether a notification can be shown: allowed for the app and, on Android 13+, the permission granted. */
    fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    // allowed() checks POST_NOTIFICATIONS (Android 13+) before anything is posted.
    @SuppressLint("MissingPermission")
    fun show(context: Context, offer: UpdateOffer) {
        if (!allowed(context)) return
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.updates_channel))
                .build(),
        )
        val about = Intent(context, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.ABOUT.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val open = PendingIntent.getActivity(context, NOTIFICATION_ID, about, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = context.getString(
            if (offer.version.isPrerelease) R.string.updates_available_beta else R.string.updates_available,
            offer.version.toString(),
        )
        val notes = ReleaseNotes.plain(offer.notes, NOTES_MAX)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(context.getString(R.string.updates_notification_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(notes.ifEmpty { context.getString(R.string.updates_notification_text) }))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    /** Takes the notification away when its version is no longer offered. */
    fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
}
