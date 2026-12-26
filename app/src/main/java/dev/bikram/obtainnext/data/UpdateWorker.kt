package dev.bikram.obtainnext.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.bikram.obtainnext.MainActivity
import dev.bikram.obtainnext.R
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
        // Track-only apps are informational and on-demand apps are checked only when explicitly requested.
        val candidates = store.apps.value.filter { !it.onDemandOnly && !it.trackOnly }
        val results = checkInOrder(candidates) { app ->
            ensureActive()
            if (!store.settings.value.backgroundChecks) return@checkInOrder CheckResult(app, "disabled")
            val release = try {
                val token = if (app.sourceType == SourceType.GITHUB) tokenStore.read() else null
                SourceResolver.fetch(app, token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // SourceException carries localized, sanitized detail; avoid raw parser exceptions.
                val detail = (e as? SourceException)?.message
                val error = detail ?: AppStrings.get(R.string.msg_check_failed_short)
                var report = CheckResult(app, error)
                store.update(app.id) { current ->
                    if (current != app || !store.settings.value.backgroundChecks) return@update current
                    current.copy(
                        lastCheckedAt = System.currentTimeMillis(),
                        lastError = error,
                        consecutiveFailedChecks = current.consecutiveFailedChecks + 1,
                    ).also { report = CheckResult(it, error) }
                }
                return@checkInOrder report
            }
            ensureActive()
            var result = CheckResult(app, "stale")
            store.update(app.id) { current ->
                // Do not overwrite a newer manual check, edit or installation during the fetch.
                if (current != app || !store.settings.value.backgroundChecks) return@update current
                current.withRelease(release, store.settings.value.minUpdateAgeDays).also { result = CheckResult(it, null) }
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
            val pkg = cleanTextOrNull(app.packageName) ?: continue
            val installed = context.packageManager.installedVersionOf(pkg)
            val installedCode = context.packageManager.installedVersionCodeOf(pkg)
            if (app.shouldNotify(installed, history.getString(pkg, null), installedCode, app.installedVersionMatch)) {
                pending[pkg] = app
            }
        }
        ensureActive()
        pending.values.retainAll(store.apps.value.toSet())
        if (pending.isNotEmpty() && store.settings.value.backgroundChecks && postUpdates(pending.values)) {
            val editor = history.edit()
            pending.forEach { (pkg, app) -> editor.putString(pkg, app.notificationVersionKey()) }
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

        internal fun canNotify(context: Context): Boolean = notificationAccess(context) == NotificationAccess.ALLOWED
    }
}

/**
 * The value remembered in the notification history. In versionCode mode the numeric versionCode
 * identifies the release that was announced, otherwise the remote version string does.
 */
internal fun TrackedApp.notificationVersionKey(
    match: InstalledVersionMatch = InstalledVersionMatch.from(installedVersionMatch),
): String? = if (match == InstalledVersionMatch.VERSION_CODE && latestVersionCode != null) {
    latestVersionCode.toString()
} else {
    cleanTextOrNull(latestVersion)
}

/**
 * Whether a background check should announce this app. Uses the same installed-version strategy
 * as the UI: [installedVersionMatch] (or the per-app persisted preference) is honored, "off" never
 * notifies, and versionCode mode compares numbers and de-duplicates by the remote versionCode.
 */
internal fun TrackedApp.shouldNotify(
    installed: String?,
    lastNotified: String?,
    installedVersionCode: Long? = null,
    installedVersionMatch: String? = null,
): Boolean {
    if (trackOnly || onDemandOnly || lastError != null) return false
    val match = InstalledVersionMatch.from(installedVersionMatch ?: this.installedVersionMatch)
    if (match == InstalledVersionMatch.OFF) return false
    val key = notificationVersionKey(match)
    if (key != null && key == cleanTextOrNull(lastNotified)) return false
    return updateStatus(installed, match, installedVersionCode) == UpdateStatus.UPDATE_AVAILABLE
}
