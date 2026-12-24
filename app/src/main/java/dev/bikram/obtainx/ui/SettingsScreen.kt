package dev.bikram.obtainx.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bikram.obtainx.ObtainXViewModel
import dev.bikram.obtainx.R
import dev.bikram.obtainx.data.AppLanguageTags
import dev.bikram.obtainx.data.LANGUAGE_SYSTEM
import dev.bikram.obtainx.data.Settings
import dev.bikram.obtainx.data.UpdateWorker
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun SettingsContent(
    vm: ObtainXViewModel,
    settings: Settings,
    rootAvailable: Boolean?,
    bottomPadding: Dp,
) {
    val colors = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    val shaderSupported = remember { isRuntimeShaderSupported() }
    val pageBackdrop = LocalPageBackdrop.current

    val themeOptions = themeModeLabels()
    val paletteOptions = paletteLabels()
    val accentOptions = accentLabels()
    val languageOptions = appLanguageLabels()
    val hasToken by vm.hasGitHubToken.collectAsStateWithLifecycle()
    var showToken by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var canNotify by remember(context) { mutableStateOf(UpdateWorker.canNotify(context)) }
    var showPermissionHelp by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        canNotify = UpdateWorker.canNotify(context)
        onPauseOrDispose { }
    }
    fun enableIfAllowed() {
        canNotify = UpdateWorker.canNotify(context)
        if (canNotify) vm.updateSettings { it.copy(backgroundChecks = true) }
    }
    val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        enableIfAllowed()
        showPermissionHelp = !canNotify
    }
    val notificationSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        enableIfAllowed()
    }

    val rootSummary = when {
        !settings.rootInstall -> stringResource(R.string.setting_root_summary_disabled)
        rootAvailable == null -> stringResource(R.string.setting_root_summary_checking)
        rootAvailable -> stringResource(R.string.setting_root_summary_granted)
        else -> stringResource(R.string.setting_root_summary_unavailable)
    }
    val rootStatus = when (rootAvailable) {
        null -> stringResource(R.string.root_status_checking)
        true -> stringResource(R.string.root_status_granted)
        false -> stringResource(R.string.root_status_unavailable)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        topBar = {
            BlurredBar(backdrop = backdrop, blurActive = blurActive) {
                AdaptiveTopAppBar(
                    title = stringResource(R.string.settings_title),
                    subtitle = stringResource(R.string.settings_subtitle),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                .horizontalCutoutPadding()
                .scrollEndHaptic()
                .overScrollVertical(scrollBehavior)
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = bottomPadding + 28.dp,
            ),
        ) {
            // ------------------------------------------------------ appearance
            item(key = "appearance_title") {
                SmallTitle(text = stringResource(R.string.section_appearance))
            }
            groupedCardItems(
                keyPrefix = "settings_appearance",
                items = listOf(
                    CardItem("theme") {
                        GlassDropdownPreference(
                            title = stringResource(R.string.setting_theme_title),
                            summary = stringResource(R.string.setting_theme_summary),
                            items = themeOptions,
                            selectedIndex = settings.themeMode.coerceIn(0, themeOptions.lastIndex),
                            onSelectedIndexChange = { idx ->
                                vm.updateSettings { it.copy(themeMode = idx) }
                            },
                            backdrop = pageBackdrop,
                        )
                    },
                    CardItem("palette") {
                        GlassDropdownPreference(
                            title = stringResource(R.string.setting_palette_title),
                            summary = stringResource(R.string.setting_palette_summary),
                            items = paletteOptions,
                            selectedIndex = settings.paletteStyle.coerceIn(0, paletteOptions.lastIndex),
                            onSelectedIndexChange = { idx ->
                                vm.updateSettings { it.copy(paletteStyle = idx) }
                            },
                            backdrop = pageBackdrop,
                        )
                    },
                    CardItem("accent") {
                        GlassDropdownPreference(
                            title = stringResource(R.string.setting_accent_title),
                            summary = stringResource(R.string.setting_accent_summary),
                            items = accentOptions,
                            selectedIndex = settings.keyColorIndex.coerceIn(0, accentOptions.lastIndex),
                            onSelectedIndexChange = { idx ->
                                vm.updateSettings { it.copy(keyColorIndex = idx) }
                            },
                            backdrop = pageBackdrop,
                        )
                    },
                    CardItem("language") {
                        GlassDropdownPreference(
                            title = stringResource(R.string.setting_language_title),
                            summary = stringResource(R.string.setting_language_summary),
                            items = languageOptions,
                            selectedIndex = languageIndex(settings.language),
                            onSelectedIndexChange = { idx ->
                                val tag = AppLanguageTags.getOrElse(idx) { LANGUAGE_SYSTEM }
                                vm.updateSettings { it.copy(language = tag) }
                            },
                            backdrop = pageBackdrop,
                        )
                    },
                    CardItem("blur") {
                        SwitchPreference(
                            title = stringResource(R.string.setting_blur_title),
                            summary = stringResource(R.string.setting_blur_summary),
                            checked = settings.blurEnabled && shaderSupported,
                            onCheckedChange = { enabled ->
                                if (shaderSupported) {
                                    vm.updateSettings { it.copy(blurEnabled = enabled) }
                                }
                            },
                            enabled = shaderSupported,
                        )
                    },
                ),
            )

            // --------------------------------------------------------- updates
            item(key = "updates_title") {
                SmallTitle(text = stringResource(R.string.section_updates))
            }
            groupedCardItems(
                keyPrefix = "settings_updates",
                items = listOf(
                    CardItem("checkOnLaunch") {
                        SwitchPreference(
                            title = stringResource(R.string.setting_check_on_launch_title),
                            summary = stringResource(R.string.setting_check_on_launch_summary),
                            checked = settings.checkOnLaunch,
                            onCheckedChange = { value ->
                                vm.updateSettings { it.copy(checkOnLaunch = value) }
                            },
                        )
                    },
                    CardItem("backgroundChecks") {
                        SwitchPreference(
                            title = stringResource(R.string.background_title),
                            summary = stringResource(
                                if (settings.backgroundChecks && !canNotify) R.string.background_blocked
                                else R.string.background_summary,
                            ),
                            checked = settings.backgroundChecks,
                            onCheckedChange = { enabled ->
                                when {
                                    !enabled -> vm.updateSettings { it.copy(backgroundChecks = false) }
                                    UpdateWorker.canNotify(context) -> enableIfAllowed()
                                    Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(
                                        Manifest.permission.POST_NOTIFICATIONS,
                                    ) != PackageManager.PERMISSION_GRANTED ->
                                        requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    else -> showPermissionHelp = true
                                }
                            },
                        )
                    },
                    if (settings.backgroundChecks && !canNotify) CardItem("notificationSettings") {
                        ArrowPreference(
                            title = stringResource(R.string.background_allow),
                            onClick = { showPermissionHelp = true },
                        )
                    } else null,
                    CardItem("githubToken") {
                        ArrowPreference(
                            title = stringResource(R.string.token_title),
                            summary = stringResource(if (hasToken) R.string.token_saved else R.string.token_summary),
                            onClick = { showToken = true },
                        )
                    },
                    CardItem("prereleaseDefault") {
                        SwitchPreference(
                            title = stringResource(R.string.setting_prerelease_default_title),
                            summary = stringResource(R.string.setting_prerelease_default_summary),
                            checked = settings.includePrereleasesDefault,
                            onCheckedChange = { value ->
                                vm.updateSettings { it.copy(includePrereleasesDefault = value) }
                            },
                        )
                    },
                    CardItem("checkAll") {
                        ArrowPreference(
                            title = stringResource(R.string.setting_check_all_title),
                            summary = stringResource(R.string.setting_check_all_summary),
                            onClick = { vm.refreshAll() },
                        )
                    },
                ).filterNotNull(),
            )

            // ---------------------------------------------------- installation
            item(key = "installation_title") {
                SmallTitle(text = stringResource(R.string.section_installation))
            }
            groupedCardItems(
                keyPrefix = "settings_installation",
                items = listOf(
                    CardItem("rootInstall") {
                        SwitchPreference(
                            title = stringResource(R.string.setting_root_title),
                            summary = rootSummary,
                            checked = settings.rootInstall,
                            onCheckedChange = { value ->
                                vm.updateSettings { it.copy(rootInstall = value) }
                                if (value) vm.refreshRootState()
                            },
                        )
                    },
                    if (settings.rootInstall) CardItem("rootStatus") {
                        ArrowPreference(
                            title = rootStatus,
                            summary = stringResource(R.string.root_status_refresh_summary),
                            onClick = { vm.refreshRootState() },
                        )
                    } else null,
                ).filterNotNull(),
            )

            // ----------------------------------------------------------- about
            item(key = "about_title") {
                SmallTitle(text = stringResource(R.string.section_about))
            }
            groupedCardItems(
                keyPrefix = "settings_about",
                items = listOf(
                    CardItem("about") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.about_title),
                                style = MiuixTheme.textStyles.title4,
                                color = colors.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.about_desc),
                                style = MiuixTheme.textStyles.footnote2,
                                color = colors.onSurfaceVariantSummary,
                            )
                        }
                    },
                    CardItem("obtainx") {
                        ArrowPreference(
                            title = stringResource(R.string.link_obtainx_title),
                            summary = stringResource(R.string.link_obtainx_summary),
                            onClick = { vm.openUrl("https://github.com/bikram-agarwal/ObtainX") },
                        )
                    },
                    CardItem("miuix") {
                        ArrowPreference(
                            title = stringResource(R.string.link_miuix_title),
                            summary = stringResource(R.string.link_miuix_summary),
                            onClick = { vm.openUrl("https://github.com/compose-miuix-ui/miuix") },
                        )
                    },
                ),
            )
        }
    }

    GlassDialog(
        show = showPermissionHelp,
        backdrop = pageBackdrop,
        title = stringResource(R.string.background_allow),
        summary = stringResource(R.string.background_permission_summary),
        onDismissRequest = { showPermissionHelp = false },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassDialogTextButton(
                text = stringResource(R.string.common_cancel),
                onClick = { showPermissionHelp = false },
                modifier = Modifier.weight(1f),
            )
            GlassDialogTextButton(
                text = stringResource(R.string.background_open_settings),
                onClick = {
                    showPermissionHelp = false
                    val manager = context.getSystemService(NotificationManager::class.java)
                    val channelBlocked = manager?.areNotificationsEnabled() == true &&
                        manager.getNotificationChannel(UpdateWorker.CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE
                    val action = if (channelBlocked) AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
                    else AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS
                    val intent = Intent(action).apply {
                        putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                        if (channelBlocked) putExtra(AndroidSettings.EXTRA_CHANNEL_ID, UpdateWorker.CHANNEL_ID)
                    }
                    runCatching { notificationSettings.launch(intent) }.recoverCatching {
                        notificationSettings.launch(Intent(
                            AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        ))
                    }.onFailure { showPermissionHelp = true }
                },
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Primary,
            )
        }
    }
    GlassDialog(
        show = showToken,
        backdrop = pageBackdrop,
        title = stringResource(R.string.token_title),
        summary = stringResource(R.string.token_description),
        onDismissRequest = { showToken = false },
    ) {
        if (showToken) TokenEditor(
            hasToken = hasToken,
            onDismiss = { showToken = false },
            onSave = { token ->
                vm.saveGitHubToken(token)
                showToken = false
            },
        )
    }
}

@Composable
private fun TokenEditor(hasToken: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    // Avoid rememberTextFieldState: its Saver would include the token in the saved instance state.
    val input = remember { TextFieldState() }
    val colors = MiuixTheme.colorScheme
    val label = stringResource(R.string.token_input)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text = label, style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary)
        BasicSecureTextField(
            state = input,
            modifier = Modifier.fillMaxWidth()
                .background(colors.secondaryContainer, RoundedCornerShape(14.dp))
                .padding(16.dp)
                .semantics { contentDescription = label },
            textStyle = MiuixTheme.textStyles.body2.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            textObfuscationMode = TextObfuscationMode.Hidden,
        )
        if (hasToken) {
            GlassDialogTextButton(
                text = stringResource(R.string.token_remove),
                modifier = Modifier.fillMaxWidth(),
                onClick = { onSave("") },
                role = GlassDialogButtonRole.Destructive,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassDialogTextButton(
                text = stringResource(R.string.common_cancel),
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            GlassDialogTextButton(
                text = stringResource(R.string.common_save),
                onClick = { onSave(input.text.toString().trim()) },
                enabled = input.text.isNotBlank(),
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Primary,
            )
        }
    }
}
