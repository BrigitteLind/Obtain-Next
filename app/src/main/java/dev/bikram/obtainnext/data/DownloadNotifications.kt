package dev.bikram.obtainnext.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import dev.bikram.obtainnext.MainActivity
import dev.bikram.obtainnext.R

const val ACTION_CANCEL_DOWNLOAD = "dev.bikram.obtainnext.action.CANCEL_DOWNLOAD"

/**
 * Pure intent routing for the notification Cancel action: only the explicit action and a
 * non-blank app id may cancel a download. Returns whether a live download was cancelled.
 */
internal fun handleDownloadCancelAction(action: String?, appId: String?): Boolean {
    if (action != ACTION_CANCEL_DOWNLOAD || appId.isNullOrBlank()) return false
    return DownloadRuntime.registry.cancel(appId)
}

/** Ongoing download progress notification with a Cancel action wired to [DownloadCancelReceiver]. */
class DownloadNotificationController(context: Context) {
    private val appContext = context.applicationContext
    private val manager: NotificationManager? by lazy {
        appContext.getSystemService(NotificationManager::class.java)
    }

    fun startOrUpdate(app: TrackedApp, progress: Float?, receivedBytes: Long, totalBytes: Long) {
        if (!UpdateWorker.canNotify(appContext)) return
        val manager = manager ?: return
        try {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_DOWNLOADS,
                    AppStrings.get(R.string.channel_downloads_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = AppStrings.get(R.string.channel_downloads_description)
                    setShowBadge(false)
                },
            )
            val open = PendingIntent.getActivity(
                appContext,
                app.id.hashCode(),
                Intent(appContext, MainActivity::class.java)
                    .setData(Uri.parse("obtainnext://download/${Uri.encode(app.id)}"))
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val cancelIntent = Intent(appContext, DownloadCancelReceiver::class.java)
                // Data makes the PendingIntent identity unique per app even if hashCode() collides.
                .setData(Uri.parse("obtainnext://cancel-download/${Uri.encode(app.id)}"))
                .setAction(ACTION_CANCEL_DOWNLOAD)
                .putExtra(EXTRA_APP_ID, app.id)
            val cancel = PendingIntent.getBroadcast(
                appContext,
                app.id.hashCode(),
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val builder = NotificationCompat.Builder(appContext, CHANNEL_DOWNLOADS)
                .setSmallIcon(R.drawable.ic_update_notification)
                .setContentTitle(
                    AppStrings.get(R.string.notif_downloading_title, app.name.ifBlank { app.id }),
                )
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(0, AppStrings.get(R.string.common_cancel), cancel)
            if (totalBytes > 0) {
                val percent = ((receivedBytes.toFloat() / totalBytes) * 100).toInt().coerceIn(0, 100)
                builder.setContentText("$percent%").setProgress(100, percent, false)
            } else {
                builder.setProgress(100, 0, true)
            }
            manager.notify(notificationId(app.id), builder.build())
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS may be revoked while the download runs; never block the download.
        } catch (_: RuntimeException) {
            // A notification failure must never abort an in-flight APK download.
        }
    }

    fun finish(appId: String) {
        try {
            manager?.cancel(notificationId(appId))
        } catch (_: RuntimeException) {
            // Removing an already-gone notification must not affect download cleanup.
        }
    }

    companion object {
        const val CHANNEL_DOWNLOADS = "app_downloads"

        /** Offset away from UpdateWorker's fixed notification id (1) and default ids. */
        fun notificationId(appId: String): Int = 0x4000_0000 + (appId.hashCode() and 0x0FFF_FFFF)
    }
}

/** Handles the notification Cancel action in-process. */
class DownloadCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appId = intent.getStringExtra(EXTRA_APP_ID) ?: return
        if (!handleDownloadCancelAction(intent.action, appId)) return
        try {
            context.getSystemService(NotificationManager::class.java)
                ?.cancel(DownloadNotificationController.notificationId(appId))
        } catch (_: RuntimeException) {
            // The download is already cancelled even if the notification service is unavailable.
        }
    }
}
