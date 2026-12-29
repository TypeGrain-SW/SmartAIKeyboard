package com.github.dm17ryk.smartaikeyboard.llm.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.progressText

/**
 * Keeps model downloads going with the screen off (#327): a foreground service (data sync) with a
 * notification of the progress, a partial wake lock while it runs, and a watch on the network so
 * waiting downloads go on when Wi-Fi comes back. It stops itself when nothing is left to download.
 * The transfers themselves run in [ModelDownloads]' queue; this only keeps the process awake for them.
 */
class DownloadService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var callback: ConnectivityManager.NetworkCallback? = null

    private val tick = object : Runnable {
        override fun run() {
            val queue = ModelDownloads.queue(this@DownloadService)
            if (queue.activeCount() == 0) {
                stop()
                return
            }
            notify(DownloadNotice.of(this@DownloadService, queue.items()))
            main.postDelayed(this, TICK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val queue = ModelDownloads.queue(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, build(DownloadNotice.of(this, queue.items())), type)
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Typegrain:model-download")
                ?.apply { acquire(WAKE_LIMIT_MS) }
        }
        watchNetwork()
        getSystemService(NotificationManager::class.java)?.cancel(HELD_NOTIFICATION_ID)
        main.removeCallbacks(tick)
        main.post(tick)
        return START_NOT_STICKY
    }

    /**
     * Android 15+ gives a data sync service 6 hours a day in the background (a long download, or one
     * waiting all night for Wi-Fi). At the limit it must stop within seconds or the app is killed: the
     * downloads go back to the queue with what they have, and a notice says how to go on.
     */
    override fun onTimeout(startId: Int, fgsType: Int) = timedOut()

    /** Android 14's form of [onTimeout] (short services); stopped the same way should it ever come. */
    override fun onTimeout(startId: Int) = timedOut()

    private fun timedOut() {
        ModelDownloads.queue(this).hold()
        DebugLog.event("model_download", "action" to "service_timeout")
        stop()
        getSystemService(NotificationManager::class.java)?.notify(HELD_NOTIFICATION_ID, heldNotice())
    }

    /** "Model downloads stopped for now": tapping it opens Downloads, where they go on. */
    private fun heldNotice(): android.app.Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(getString(R.string.model_downloads_held))
            .setContentText(getString(R.string.model_downloads_held_text))
            .setAutoCancel(true)
            .setContentIntent(openDownloads())
            .build()

    override fun onDestroy() {
        main.removeCallbacks(tick)
        callback?.let { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) }
        callback = null
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    private fun stop() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** A new or changed network: waiting downloads try again (Wi-Fi came back, mobile data turned on). */
    private fun watchNetwork() {
        if (callback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = ModelDownloads.queue(this@DownloadService).kick()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = ModelDownloads.queue(this@DownloadService).kick()
        }.also { cm.registerDefaultNetworkCallback(it) }
    }

    private fun notify(notice: DownloadNotice) {
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(notice))
    }

    private fun build(notice: DownloadNotice): android.app.Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager?.getNotificationChannel(CHANNEL)?.name != getString(R.string.model_downloads)) {
            // Made again when the phone's language changed: only the channel's name follows.
            manager?.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.model_downloads), NotificationManager.IMPORTANCE_LOW))
        }
        val pending = openDownloads()
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setProgress(PERCENT, notice.percent.coerceAtLeast(0), notice.percent < 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .build()
    }

    /** Opens Settings at Downloads. */
    private fun openDownloads(): PendingIntent {
        val open = Intent(this, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_PAGE, SettingsPage.DOWNLOADS.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        private const val CHANNEL = "model_downloads"
        private const val NOTIFICATION_ID = 327
        /** The notice that the time limit stopped the downloads; its own, so stopping the service keeps it. */
        internal const val HELD_NOTIFICATION_ID = 328
        private const val TICK_MS = 1_000L
        private const val PERCENT = 100
        /** A wake lock is never held forever: a stuck download gives the phone back its sleep after this. */
        private const val WAKE_LIMIT_MS = 6L * 60 * 60 * 1000
    }
}

/** What the downloads notification says: the first running download, and how many are waiting. */
data class DownloadNotice(val title: String, val text: String, val percent: Int) {
    companion object {
        fun of(context: Context, items: List<DownloadItem>): DownloadNotice {
            val active = items.filter { it.active }
            val first = active.firstOrNull { it.state == DownloadItem.State.RUNNING } ?: active.firstOrNull()
                ?: return DownloadNotice(context.getString(R.string.model_downloads), context.getString(R.string.model_downloads_none), 0)
            val more = active.size - 1
            val what = when (first.state) {
                DownloadItem.State.WAITING_WIFI -> context.getString(R.string.model_downloads_wifi)
                DownloadItem.State.WAITING_NETWORK -> context.getString(R.string.model_downloads_network)
                DownloadItem.State.CHECKING -> context.getString(R.string.model_downloads_checking)
                DownloadItem.State.QUEUED -> context.getString(R.string.downloads_queued)
                else -> context.progressText(first)
            }
            val text = if (more > 0) context.getString(R.string.model_downloads_more, what, more) else what
            return DownloadNotice(context.getString(R.string.model_downloads_title, first.name), text, first.percent)
        }
    }
}
