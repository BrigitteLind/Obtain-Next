package dev.bikram.obtainnext.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bikram.obtainnext.ObtainXViewModel
import dev.bikram.obtainnext.R
import dev.bikram.obtainnext.data.AppListAccess
import dev.bikram.obtainnext.data.NotificationAccess
import dev.bikram.obtainnext.data.PermissionPrompt
import dev.bikram.obtainnext.data.UpdateWorker
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** One root host keeps the same result launchers across tab changes and activity recreation. */
@Composable
internal fun PermissionDialog(vm: ObtainXViewModel) {
    val permissions = vm.permissions
    val state by permissions.state.collectAsStateWithLifecycle()
    val appId = LocalContext.current.packageName
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var settingsUnavailable by remember(state.prompt) { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // A grant alone does not guarantee the app and its update channel can post notifications.
        permissions.refreshNotifications()
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // MainActivity.onResume normally handles this. Multi-window may keep it resumed throughout.
        if (lifecycle.currentState == Lifecycle.State.RESUMED) {
            permissions.refresh()
            vm.refreshInstalledVersions()
        }
    }

    fun launch(intent: Intent): Boolean = try {
        settings.launch(intent)
        true
    } catch (_: RuntimeException) {
        false // A ROM can remove or protect a particular settings activity.
    }

    fun openAppDetails() {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", appId, null))
        settingsUnavailable = !launch(details) && !launch(Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))
    }

    fun manageNotifications() {
        settingsUnavailable = false
        if (state.notifications == NotificationAccess.REQUEST) {
            permissions.markNotificationRequested()
            try {
                request.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            } catch (_: RuntimeException) {
                permissions.refreshNotifications()
            }
        }
        if (state.notifications == NotificationAccess.CHANNEL_SETTINGS) {
            val channel = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, appId)
                .putExtra(Settings.EXTRA_CHANNEL_ID, UpdateWorker.CHANNEL_ID)
            if (launch(channel)) return
        }
        val app = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, appId)
        if (!launch(app)) openAppDetails()
    }

    val backgroundOnly = state.prompt == PermissionPrompt.BACKGROUND_CHECKS
    val firstRun = state.prompt == PermissionPrompt.FIRST_RUN
    GlassDialog(
        show = state.prompt != null,
        backdrop = LocalPageBackdrop.current,
        title = stringResource(if (backgroundOnly) R.string.background_allow else R.string.permissions_title),
        onDismissRequest = permissions::dismiss,
    ) {
        // Keep every action reachable on short landscape windows and with large fonts.
        Column(
            modifier = Modifier.fillMaxWidth()
                .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.65f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (firstRun) PermissionNote(R.string.permissions_first_run)
            PermissionHeading(
                when (state.notifications) {
                    NotificationAccess.ALLOWED -> R.string.permissions_notification_on
                    NotificationAccess.CHANNEL_SETTINGS -> R.string.permissions_notification_channel
                    else -> R.string.permissions_notification_off
                },
            )
            PermissionNote(if (backgroundOnly) R.string.background_permission_summary else R.string.permissions_notification_reason)
            GlassDialogTextButton(
                text = stringResource(
                    if (state.notifications == NotificationAccess.REQUEST) R.string.permissions_request_notifications
                    else R.string.permissions_notification_settings,
                ),
                onClick = ::manageNotifications,
                modifier = Modifier.fillMaxWidth(),
                role = if (backgroundOnly) GlassDialogButtonRole.Primary else GlassDialogButtonRole.Normal,
            )
            if (!backgroundOnly) {
                PermissionHeading(
                    when (state.appList) {
                        null -> R.string.permissions_apps_checking
                        AppListAccess.READABLE -> R.string.permissions_apps_readable
                        AppListAccess.SYSTEM_ONLY -> R.string.permissions_apps_system_only
                        AppListAccess.RESTRICTED -> R.string.permissions_apps_restricted
                    },
                )
                PermissionNote(R.string.permissions_apps_reason)
                GlassDialogTextButton(
                    text = stringResource(R.string.permissions_app_details),
                    onClick = ::openAppDetails,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (settingsUnavailable) PermissionNote(R.string.permissions_unavailable)
            GlassDialogTextButton(
                text = stringResource(when {
                    firstRun -> R.string.permissions_finish
                    backgroundOnly -> R.string.common_cancel
                    else -> R.string.permissions_done
                }),
                onClick = permissions::dismiss,
                modifier = Modifier.fillMaxWidth(),
                role = if (backgroundOnly) GlassDialogButtonRole.Normal else GlassDialogButtonRole.Primary,
            )
        }
    }
}

@Composable
private fun PermissionHeading(text: Int) {
    Text(text = stringResource(text), style = MiuixTheme.textStyles.title4)
}

@Composable
private fun PermissionNote(text: Int) {
    Text(
        text = stringResource(text),
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}
