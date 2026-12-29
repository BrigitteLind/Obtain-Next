package dev.bikram.obtainnext.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bikram.obtainnext.ObtainXViewModel
import dev.bikram.obtainnext.R
import dev.bikram.obtainnext.data.InstallMethod
import dev.bikram.obtainnext.data.NotificationAccess
import dev.bikram.obtainnext.data.Settings
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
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
    onOpenAppearance: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val pageBackdrop = LocalPageBackdrop.current

    val shizukuStatus by vm.shizukuStatus.collectAsStateWithLifecycle()
    val thirdPartyInstallers by vm.thirdPartyInstallers.collectAsStateWithLifecycle()
    val installMethod = InstallMethod.fromId(settings.installMethod)
    val installMethodOptions = listOf(
        stringResource(R.string.install_method_system),
        stringResource(R.string.install_method_shizuku),
        stringResource(R.string.install_method_third_party),
        stringResource(R.string.install_method_root),
    )
    val installMethodIndex = when (installMethod) {
        InstallMethod.SYSTEM -> 0
        InstallMethod.SHIZUKU -> 1
        InstallMethod.THIRD_PARTY -> 2
        InstallMethod.ROOT -> 3
    }
    val shizukuSummary = when {
        !shizukuStatus.running && !shizukuStatus.installed -> stringResource(R.string.shizuku_status_not_installed)
        !shizukuStatus.running -> stringResource(R.string.shizuku_status_not_running)
        !shizukuStatus.granted -> stringResource(R.string.shizuku_status_not_granted)
        else -> stringResource(R.string.shizuku_status_granted)
    }
    val thirdPartyLabels = listOf(stringResource(R.string.installer_choose_each_time)) +
        thirdPartyInstallers.map { it.label.ifBlank { it.packageName } }
    val thirdPartyIndex = settings.thirdPartyInstallerPackage?.let { pkg ->
        val found = thirdPartyInstallers.indexOfFirst { it.packageName == pkg }
        if (found >= 0) found + 1 else 0
    } ?: 0
    val hasToken by vm.hasGitHubToken.collectAsStateWithLifecycle()
    val minAgeOptions = listOf(0, 1, 3, 7, 14, 30)
    val minAgeLabels = minAgeOptions.map { days ->
        if (days == 0) stringResource(R.string.toggle_off)
        else stringResource(R.string.age_unit_days).let { unit -> "$days $unit" }
    }
    val minAgeIndex = minAgeOptions.indexOf(settings.minUpdateAgeDays).coerceAtLeast(0)
    var showToken by remember { mutableStateOf(false) }
    val permissionState by vm.permissions.state.collectAsStateWithLifecycle()
    val canNotify = permissionState.notifications == NotificationAccess.ALLOWED
    LifecycleResumeEffect(vm) {
        vm.refreshShizukuState()
        vm.refreshThirdPartyInstallers()
        onPauseOrDispose { }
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
            BlurredBar(backdrop = backdrop) {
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
            overscrollEffect = null,
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = bottomPadding + 28.dp,
            ),
        ) {
            // ------------------------------------------------------ appearance
            item(key = "appearance") {
                CardSegment(isFirst = true, isLast = true, outerBottomPadding = 12.dp) {
                    ArrowPreference(
                        title = stringResource(R.string.section_appearance),
                        summary = stringResource(R.string.appearance_summary),
                        onClick = onOpenAppearance,
                    )
                }
            }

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
                                if (enabled) vm.permissions.show(forBackgroundChecks = true)
                                else vm.updateSettings { it.copy(backgroundChecks = false) }
                            },
                        )
                    },
                    CardItem("permissions") {
                        ArrowPreference(
                            title = stringResource(R.string.permissions_title),
                            summary = stringResource(R.string.permissions_summary),
                            onClick = { vm.permissions.show() },
                        )
                    },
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
                    CardItem("minUpdateAgeDays") {
                        GlassDropdownPreference(
                            title = stringResource(R.string.age_setting_title),
                            summary = stringResource(R.string.age_setting_summary),
                            items = minAgeLabels,
                            selectedIndex = minAgeIndex,
                            onSelectedIndexChange = { idx ->
                                val days = minAgeOptions.getOrElse(idx) { 0 }
                                vm.updateSettings { it.copy(minUpdateAgeDays = days) }
                            },
                            backdrop = pageBackdrop,
                        )
                    },
                    CardItem("checkAll") {
                        ArrowPreference(
                            title = stringResource(R.string.setting_check_all_title),
                            summary = stringResource(R.string.setting_check_all_summary),
                            onClick = { vm.refreshAll() },
                        )
                    },
                ),
            )

            // ---------------------------------------------------- installation
            item(key = "installation_title") {
                SmallTitle(text = stringResource(R.string.section_installation))
            }
            groupedCardItems(
                keyPrefix = "settings_installation",
                items = listOf(
                    CardItem("installMethod") {
                        // Conditional method rows expand inside the single card item so the
                        // grouped card keeps stable rounded corners during the transition.
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize(GlassMotion.sizeChangeSpec),
                        ) {
                            GlassDropdownPreference(
                                title = stringResource(R.string.setting_install_method_title),
                                summary = stringResource(R.string.setting_install_method_summary),
                                items = installMethodOptions,
                                selectedIndex = installMethodIndex,
                                onSelectedIndexChange = { idx ->
                                    val selected = when (idx) {
                                        1 -> InstallMethod.SHIZUKU
                                        2 -> InstallMethod.THIRD_PARTY
                                        3 -> InstallMethod.ROOT
                                        else -> InstallMethod.SYSTEM
                                    }
                                    vm.updateSettings {
                                        it.copy(
                                            installMethod = selected.id,
                                            rootInstall = selected == InstallMethod.ROOT,
                                        )
                                    }
                                },
                                backdrop = pageBackdrop,
                            )
                            AnimatedVisibility(
                                visible = installMethod == InstallMethod.SHIZUKU,
                                enter = GlassMotion.expandEnter,
                                exit = GlassMotion.expandExit,
                            ) {
                                ArrowPreference(
                                    title = stringResource(R.string.shizuku_status_title),
                                    summary = shizukuSummary,
                                    onClick = {
                                        if (shizukuStatus.available) {
                                            vm.refreshShizukuState()
                                        } else {
                                            vm.requestShizukuPermission()
                                        }
                                    },
                                )
                            }
                            AnimatedVisibility(
                                visible = installMethod == InstallMethod.THIRD_PARTY,
                                enter = GlassMotion.expandEnter,
                                exit = GlassMotion.expandExit,
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    GlassDropdownPreference(
                                        title = stringResource(R.string.third_party_installer_title),
                                        summary = if (thirdPartyInstallers.isEmpty()) {
                                            stringResource(R.string.third_party_installer_none)
                                        } else {
                                            stringResource(R.string.third_party_installer_summary)
                                        },
                                        items = thirdPartyLabels,
                                        selectedIndex = thirdPartyIndex.coerceIn(0, thirdPartyLabels.lastIndex),
                                        onSelectedIndexChange = { idx ->
                                            vm.updateSettings {
                                                it.copy(
                                                    thirdPartyInstallerPackage = if (idx <= 0) {
                                                        null
                                                    } else {
                                                        thirdPartyInstallers.getOrNull(idx - 1)?.packageName
                                                    },
                                                )
                                            }
                                        },
                                        backdrop = pageBackdrop,
                                    )
                                    ArrowPreference(
                                        title = stringResource(R.string.third_party_refresh_title),
                                        summary = stringResource(R.string.third_party_refresh_summary),
                                        onClick = { vm.refreshThirdPartyInstallers() },
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = installMethod == InstallMethod.ROOT,
                                enter = GlassMotion.expandEnter,
                                exit = GlassMotion.expandExit,
                            ) {
                                ArrowPreference(
                                    title = rootStatus,
                                    summary = stringResource(R.string.root_status_refresh_summary),
                                    onClick = { vm.refreshRootState() },
                                )
                            }
                        }
                    },
                ),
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
        show = showToken,
        backdrop = pageBackdrop,
        title = stringResource(R.string.token_title),
        summary = stringResource(R.string.token_description),
        onDismissRequest = { showToken = false },
    ) {
        TokenEditor(
            active = showToken,
            hasToken = hasToken,
            onDismiss = { if (showToken) showToken = false },
            onSave = { token ->
                if (showToken) {
                    vm.saveGitHubToken(token)
                    showToken = false
                }
            },
        )
    }
}

@Composable
private fun TokenEditor(active: Boolean, hasToken: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    // Avoid rememberTextFieldState: its Saver would include the token in the saved instance state.
    val input = remember { TextFieldState() }
    val colors = MiuixTheme.colorScheme
    val label = stringResource(R.string.token_input)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text = label, style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary)
        BasicSecureTextField(
            state = input,
            modifier = Modifier.fillMaxWidth()
                .background(colors.secondaryContainer, top.yukonga.miuix.kmp.squircle.rememberSquircleShape(RoundedCornerShape(14.dp)))
                .padding(16.dp)
                .semantics { contentDescription = label },
            textStyle = MiuixTheme.textStyles.body2.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            textObfuscationMode = TextObfuscationMode.Hidden,
        )
        AnimatedVisibility(
            visible = hasToken,
            enter = GlassMotion.expandEnter,
            exit = GlassMotion.expandExit,
        ) {
            GlassDialogTextButton(
                text = stringResource(R.string.token_remove),
                enabled = active,
                modifier = Modifier.fillMaxWidth(),
                onClick = { onSave("") },
                role = GlassDialogButtonRole.Destructive,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassDialogTextButton(
                text = stringResource(R.string.common_cancel),
                onClick = onDismiss,
                enabled = active,
                modifier = Modifier.weight(1f),
            )
            GlassDialogTextButton(
                text = stringResource(R.string.common_save),
                onClick = { onSave(input.text.toString().trim()) },
                enabled = active && input.text.isNotBlank(),
                modifier = Modifier.weight(1f),
                role = GlassDialogButtonRole.Primary,
            )
        }
    }
}
