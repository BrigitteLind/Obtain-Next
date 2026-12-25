package dev.bikram.obtainnext.data

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class NotificationAccess { ALLOWED, REQUEST, APP_SETTINGS, CHANNEL_SETTINGS }
internal enum class AppListAccess { READABLE, SYSTEM_ONLY, RESTRICTED }
internal enum class PermissionPrompt { FIRST_RUN, MANAGE, BACKGROUND_CHECKS }

internal data class PermissionState(
    val prompt: PermissionPrompt?,
    val notifications: NotificationAccess,
    val appList: AppListAccess? = null,
) {
    // A grant during onboarding or ordinary permission management must not opt in to background work.
    val enableBackgroundChecks: Boolean get() =
        prompt == PermissionPrompt.BACKGROUND_CHECKS && notifications == NotificationAccess.ALLOWED

    companion object {
        fun onLaunch(guideDismissed: Boolean, notifications: NotificationAccess) = PermissionState(
            prompt = if (guideDismissed) null else PermissionPrompt.FIRST_RUN,
            notifications = notifications,
        )
    }
}

internal fun notificationAccess(
    sdk: Int,
    permissionGranted: Boolean,
    requestedBefore: Boolean,
    appEnabled: Boolean,
    channelBlocked: Boolean,
): NotificationAccess = when {
    sdk >= 33 && !permissionGranted && !requestedBefore -> NotificationAccess.REQUEST
    sdk >= 33 && !permissionGranted || !appEnabled -> NotificationAccess.APP_SETTINGS
    channelBlocked -> NotificationAccess.CHANNEL_SETTINGS
    else -> NotificationAccess.ALLOWED
}

/** Shared with the worker so the guide also detects disabled app notifications and muted channels. */
internal fun notificationAccess(context: Context, requestedBefore: Boolean = false): NotificationAccess = try {
    val manager = context.getSystemService(NotificationManager::class.java)
    notificationAccess(
        sdk = Build.VERSION.SDK_INT,
        permissionGranted = Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        requestedBefore = requestedBefore,
        appEnabled = manager?.areNotificationsEnabled() == true,
        channelBlocked = manager?.getNotificationChannel(UpdateWorker.CHANNEL_ID)?.importance ==
            NotificationManager.IMPORTANCE_NONE,
    )
} catch (_: RuntimeException) {
    NotificationAccess.APP_SETTINGS
}

internal fun appListAccess(hasSelf: Boolean, hasOtherUserApp: Boolean, hasSystemApp: Boolean): AppListAccess = when {
    !hasSelf -> AppListAccess.RESTRICTED
    hasOtherUserApp -> AppListAccess.READABLE
    // A brand new device and a ROM that hides third-party apps can look identical.
    hasSystemApp -> AppListAccess.SYSTEM_ONLY
    else -> AppListAccess.RESTRICTED
}

/**
 * QUERY_ALL_PACKAGES is not a dangerous runtime permission. OEMs can additionally filter the
 * returned list, even when the manifest grant is present. Never retain or export this inventory.
 */
@Suppress("DEPRECATION")
private fun readAppListAccess(context: Context): AppListAccess {
    return try {
        if (Build.VERSION.SDK_INT >= 30) {
            val permission = Manifest.permission.QUERY_ALL_PACKAGES
            if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                return AppListAccess.RESTRICTED
            }
            // Only use public mappings when a ROM exposes one; private MIUI op numbers vary.
            val op = AppOpsManager.permissionToOp(permission)
            if (op != null) {
                val ops = context.getSystemService(AppOpsManager::class.java)
                when (ops?.checkOpNoThrow(op, context.applicationInfo.uid, context.packageName)) {
                    AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> return AppListAccess.RESTRICTED
                }
            }
        }
        val apps = context.packageManager.getInstalledApplications(0)
        appListAccess(
            hasSelf = apps.any { it.packageName == context.packageName },
            hasOtherUserApp = apps.any {
                it.packageName != context.packageName && it.flags and ApplicationInfo.FLAG_SYSTEM == 0
            },
            hasSystemApp = apps.any { it.flags and ApplicationInfo.FLAG_SYSTEM != 0 },
        )
    } catch (_: RuntimeException) {
        // Includes SecurityException and OEM-specific PackageManager failures.
        AppListAccess.RESTRICTED
    }
}

/** Lifecycle is owned by the activity ViewModel. These device-only flags never enter JSON backups. */
internal class PermissionHelper(
    private val app: Context,
    private val scope: CoroutineScope,
    private val enableBackgroundChecks: () -> Unit,
) {
    private val prefs = app.getSharedPreferences("permission_guide", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(PermissionState.onLaunch(prefs.getBoolean(DISMISSED, false), notifications()))
    val state = _state.asStateFlow()
    private var probe: Job? = null

    private fun notifications() = notificationAccess(app, prefs.getBoolean(REQUESTED, false))

    fun show(forBackgroundChecks: Boolean = false) {
        val prompt = if (forBackgroundChecks) PermissionPrompt.BACKGROUND_CHECKS else PermissionPrompt.MANAGE
        _state.update { it.copy(prompt = prompt, appList = null) }
        refresh()
    }

    fun dismiss() {
        probe?.cancel()
        if (_state.value.prompt == PermissionPrompt.FIRST_RUN) prefs.edit().putBoolean(DISMISSED, true).apply()
        _state.update { it.copy(prompt = null, appList = null) }
    }

    fun markNotificationRequested() {
        prefs.edit().putBoolean(REQUESTED, true).apply()
    }

    fun refreshNotifications() {
        _state.update { it.copy(notifications = notifications()) }
        if (_state.value.enableBackgroundChecks) {
            dismiss()
            enableBackgroundChecks()
        }
    }

    fun refresh() {
        refreshNotifications()
        val prompt = _state.value.prompt
        if (prompt != PermissionPrompt.FIRST_RUN && prompt != PermissionPrompt.MANAGE) return
        // Only probe on the permissions screen, never in the background or on ordinary resumes.
        probe?.cancel()
        probe = scope.launch {
            val result = withContext(Dispatchers.IO) { readAppListAccess(app) }
            _state.update { it.copy(appList = result) }
        }
    }

    private companion object {
        const val DISMISSED = "guide_dismissed"
        const val REQUESTED = "notification_requested"
    }
}
