package dev.bikram.obtainx.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.bikram.obtainx.MainActivity
import dev.bikram.obtainx.R
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val store = AppStore.get(context)
        if (!store.settings.value.backgroundChecks || !canNotify(context)) return@withContext Result.success()

        // WorkManager may start the process before MainActivity and its ViewModel exist.
        AppStrings.init(context)
        AppStrings.setLanguage(store.settings.value.language)
        val tokenStore = GitHubTokenStore(context)
        val results = checkInOrder(store.apps.value) { app ->
            ensureActive()
            if (!store.settings.value.backgroundChecks) return@checkInOrder CheckResult(app, "disabled")
            val release = try {
                val token = if (app.sourceType == SourceType.GITHUB) tokenStore.read() else null
                SourceResolver.fetch(app, token)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Never put raw request/response details into persistent worker state.
                null
            }
            ensureActive()
            val error = if (release == null) AppStrings.get(R.string.msg_check_failed_short) else null
            var result = CheckResult(app, "stale")
            store.update(app.id) { current ->
                // Do not overwrite a newer manual check, edit or installation during the fetch.
                if (current != app || !store.settings.value.backgroundChecks) return@update current
                val updated = if (release != null) current.withRelease(release)
                else current.copy(lastCheckedAt = System.currentTimeMillis(), lastError = error)
                result = CheckResult(updated, error)
                updated
            }
            result
        }
        ensureActive()
        if (!store.settings.value.backgroundChecks || !canNotify(context)) return@withContext Result.success()
        val current = store.apps.value.associateBy { it.id }
        val history = context.getSharedPreferences("update_notifications", Context.MODE_PRIVATE)
        val pending = linkedMapOf<String, TrackedApp>()
        for ((app, error) in results) {
            if (error != null || current[app.id] != app) continue
            val pkg = app.packageName?.takeIf { it.isNotBlank() } ?: continue
            // Never substitute a cached installedVersion: the package may have been removed.
            @Suppress("DEPRECATION")
            val installed = try {
                context.packageManager.getPackageInfo(pkg, 0).versionName
            } catch (_: PackageManager.NameNotFoundException) {
                null
            } catch (_: SecurityException) {
                null
            }
            if (app.shouldNotify(installed, history.getString(pkg, null))) pending[pkg] = app
        }
        ensureActive()
        pending.values.retainAll(store.apps.value.toSet())
        if (pending.isNotEmpty() && store.settings.value.backgroundChecks && postUpdates(pending.values)) {
            val editor = history.edit()
            pending.forEach { (pkg, app) -> editor.putString(pkg, app.latestVersion) }
            editor.apply()
        }
        // A temporary outage may affect all sources. Avoid a retry loop on permanent failures.
        if (runAttemptCount == 0 && results.isNotEmpty() && results.all { it.app.lastError != null && it.error != null }) {
            Result.retry()
        } else Result.success()
    }

    private fun postUpdates(updates: Collection<TrackedApp>): Boolean {
        val context = applicationContext
        if (!canNotify(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, AppStrings.get(R.string.background_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val openApp = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val lines = updates.map { AppStrings.get(R.string.msg_app_update_available, it.name, it.latestVersion) }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_update_notification)
            .setContentTitle(AppStrings.get(R.string.status_update_available))
            .setContentText(lines.first())
            .setStyle(NotificationCompat.InboxStyle().also { style -> lines.take(7).forEach { style.addLine(it) } })
            .setNumber(lines.size)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        return try {
            manager.notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            // The user may revoke POST_NOTIFICATIONS while the checks run.
            false
        }
    }

    companion object {
        private const val UNIQUE_NAME = "background-update-checks"
        private const val NOTIFICATION_ID = 1
        internal const val CHANNEL_ID = "app-updates"

        fun schedule(context: Context, enabled: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!enabled) {
                work.cancelUniqueWork(UNIQUE_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
            work.enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        internal fun canNotify(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return false
            val manager = context.getSystemService(NotificationManager::class.java) ?: return false
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
        }
    }
}

internal fun TrackedApp.shouldNotify(installed: String?, lastNotified: String?): Boolean =
    !packageName.isNullOrBlank() && !installed.isNullOrBlank() && lastError == null &&
        latestVersion != lastNotified && updateStatus(installed) == UpdateStatus.UPDATE_AVAILABLE
