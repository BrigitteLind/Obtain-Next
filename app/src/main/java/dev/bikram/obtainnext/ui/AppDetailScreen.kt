package dev.bikram.obtainnext.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bikram.obtainnext.ObtainXViewModel
import dev.bikram.obtainnext.R
import dev.bikram.obtainnext.data.AppUiState
import dev.bikram.obtainnext.data.HealthReason
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.UpdateHealthReport
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.InstalledVersionMatch
import dev.bikram.obtainnext.data.VersionSource
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ExpandLess
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AppDetailContent(
    vm: ObtainXViewModel,
    state: AppUiState,
    checking: Boolean,
    downloading: Boolean,
    progress: Float?,
    busy: Boolean,
    rootActive: Boolean,
    bottomPadding: Dp,
    onBack: (() -> Unit)?,
) {
    val settings by vm.settings.collectAsState()
    val icon = rememberEffectiveAppIcon(state.app)
    AppPageIconTheme(enabled = settings.matchAppIconColors, iconBitmap = icon) {
        AppDetailContentBody(
            vm = vm,
            state = state,
            checking = checking,
            downloading = downloading,
            progress = progress,
            busy = busy,
            rootActive = rootActive,
            bottomPadding = bottomPadding,
            onBack = onBack,
        )
    }
}

@Composable
private fun AppDetailContentBody(
    vm: ObtainXViewModel,
    state: AppUiState,
    checking: Boolean,
    downloading: Boolean,
    progress: Float?,
    busy: Boolean,
    rootActive: Boolean,
    bottomPadding: Dp,
    onBack: (() -> Unit)?,
) {
    val app = state.app
    val installedVersion = state.installedVersion
    val colors = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    var showEdit by remember { mutableStateOf(false) }
    var editSession by remember { mutableStateOf(0) }
    var showDelete by remember { mutableStateOf(false) }
    var showSignature by remember { mutableStateOf(false) }
    val healthReports by vm.healthReports.collectAsState()
    val settings by vm.settings.collectAsState()
    val activeDownloads by vm.activeDownloads.collectAsState()
    val customIconVersions by vm.customIconVersions.collectAsState()
    val hasCustomIcon = remember(app.packageName, app.url, app.id, customIconVersions) {
        vm.hasCustomIcon(app)
    }
    val iconPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri -> if (uri != null) vm.setCustomIconFromUri(app, uri) }
    val health = healthReports[app.id]
    // busyInstalling is reserved at enqueue time, so a queued item is "busy" too.
    val queued = activeDownloads.contains(app.id) && !downloading
    // Subtle per-app entrance (alpha + 4 dp float). It also covers wide-pane app swaps,
    // where only the app id changes and the pane itself does not transition.
    val enterProgress = remember { Animatable(0f) }
    LaunchedEffect(app.id) {
        enterProgress.snapTo(0f)
        enterProgress.animateTo(1f, animationSpec = GlassMotion.screenInSpec)
    }
    // Smooth the byte-count progress; never springy so the bar only ever moves forward.
    val animatedProgress by animateFloatAsState(
        targetValue = (progress ?: 0f).coerceIn(0f, 1f),
        animationSpec = GlassMotion.progressSpec,
        label = "downloadProgress",
    )
    // Discrete mode so progress ticks never restart the action-area transition.
    val actionMode = when {
        downloading -> DetailActionMode.Downloading
        queued -> DetailActionMode.Queued
        busy -> DetailActionMode.Installing
        else -> DetailActionMode.Actions
    }

    val subtitle = when {
        installedVersion != null ->
            stringResource(R.string.detail_subtitle_installed, installedVersion)

        app.latestVersion != null ->
            stringResource(R.string.detail_subtitle_latest, app.latestVersion)

        else -> ""
    }
    val noApkLink = app.latestApkUrl.isNullOrBlank()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = enterProgress.value
                translationY = (1f - enterProgress.value) * 4.dp.toPx()
            },
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            topBar = {
                BlurredBar(backdrop = backdrop, blurActive = blurActive) {
                    AdaptiveTopAppBar(
                        title = app.name,
                        subtitle = subtitle,
                        scrollBehavior = scrollBehavior,
                        navigationIcon = { if (onBack != null) BackNavigationIcon(onClick = onBack) },
                        actions = {
                            TopBarIconButton(
                                onClick = { vm.refreshApp(app.id) },
                                icon = AppSymbols.Refresh,
                                contentDescription = stringResource(R.string.cd_check_updates),
                                enabled = !checking,
                                isLoading = checking,
                            )
                        },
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
                // ------------------------------------------------------- header
                item(key = "header") {
                    CardSegment(
                        isFirst = true,
                        isLast = true,
                        insidePadding = PaddingValues(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppIcon(app, 64.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = app.name,
                                    style = MiuixTheme.textStyles.title2,
                                    color = colors.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = listOfNotNull(
                                        app.author.takeIf { it.isNotBlank() },
                                        app.sourceType.localizedLabel(),
                                    ).joinToString(" · "),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = colors.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (app.trackOnly) {
                                        StatusBadge(
                                            text = stringResource(R.string.track_badge_only),
                                            container = colors.secondaryContainer,
                                            content = colors.onSecondaryContainer,
                                        )
                                    }
                                    if (app.onDemandOnly) {
                                        StatusBadge(
                                            text = stringResource(R.string.track_badge_on_demand),
                                            container = colors.secondaryContainer,
                                            content = colors.onSecondaryContainer,
                                        )
                                    }
                                    when (state.status) {
                                        UpdateStatus.UPDATE_AVAILABLE -> StatusBadge(
                                            text = stringResource(R.string.status_update_available),
                                            container = colors.primaryContainer,
                                            content = colors.onPrimaryContainer,
                                        )

                                        UpdateStatus.UP_TO_DATE -> StatusBadge(
                                            text = stringResource(R.string.status_up_to_date),
                                            container = colors.secondaryContainer,
                                            content = colors.onSecondaryContainer,
                                        )

                                        UpdateStatus.NOT_INSTALLED -> StatusBadge(
                                            text = stringResource(R.string.status_not_installed),
                                            container = colors.tertiaryContainer,
                                            content = colors.onTertiaryContainer,
                                        )
                                    }
                                    if (health != null && !health.dismissed) {
                                        health.activeReasons.firstOrNull { it.needsAttention }?.let { reason ->
                                            StatusBadge(
                                                text = healthBadge(reason),
                                                container = colors.errorContainer,
                                                content = colors.onErrorContainer,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ----------------------------------------------------- versions
                item(key = "versions") {
                    CardSegment(
                        isFirst = true,
                        isLast = true,
                        insidePadding = PaddingValues(16.dp),
                    ) {
                        DetailRow(
                            label = stringResource(R.string.label_installed_version),
                            value = installedVersion ?: stringResource(R.string.not_installed),
                        )
                        DetailRow(
                            label = stringResource(R.string.label_latest_version),
                            value = app.latestVersion ?: stringResource(R.string.unknown),
                        )
                        DetailRow(
                            label = stringResource(R.string.label_released),
                            value = app.latestReleaseDate ?: stringResource(R.string.dash),
                        )
                        DetailRow(
                            label = stringResource(R.string.label_package),
                            value = app.packageName ?: stringResource(R.string.unknown),
                        )
                        app.latestApkSize?.let { size ->
                            DetailRow(
                                label = stringResource(R.string.label_apk_size),
                                value = formatBytes(size),
                            )
                        }
                        DetailRow(
                            label = stringResource(R.string.label_last_checked),
                            value = app.lastCheckedAt?.let {
                                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(it))
                            } ?: stringResource(R.string.never),
                        )

                        AnimatedVisibility(
                            visible = rootActive,
                            enter = GlassMotion.expandEnter,
                            exit = GlassMotion.expandExit,
                        ) {
                            Column {
                                Spacer(Modifier.height(8.dp))
                                StatusBadge(
                                    text = stringResource(R.string.badge_root_install),
                                    container = colors.primaryContainer,
                                    content = colors.onPrimaryContainer,
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // Keyed on the discrete action mode only, so progress ticks do not
                        // restart this transition while download / install states cross-fade.
                        AnimatedContent(
                            targetState = actionMode,
                            transitionSpec = { GlassMotion.stateIn togetherWith GlassMotion.stateOut },
                            label = "detailActionMode",
                        ) { mode ->
                            when (mode) {
                                DetailActionMode.Downloading -> Column {
                                    Text(
                                        text = if (progress != null) {
                                            stringResource(R.string.downloading_progress, (animatedProgress * 100).toInt())
                                        } else {
                                            stringResource(R.string.downloading)
                                        },
                                        style = MiuixTheme.textStyles.body2,
                                        color = colors.primary,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    LinearProgressIndicator(
                                        progress = if (progress != null) animatedProgress else null,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        TextButton(
                                            text = stringResource(R.string.common_cancel),
                                            onClick = { vm.cancelDownload(app.id) },
                                            textStyle = MiuixTheme.textStyles.footnote1,
                                        )
                                        AnimatedVisibility(
                                            visible = activeDownloads.any { it != app.id },
                                            enter = GlassMotion.expandEnter,
                                            exit = GlassMotion.expandExit,
                                        ) {
                                            TextButton(
                                                text = stringResource(R.string.cancel_download_queue),
                                                onClick = { vm.cancelAllDownloads() },
                                                textStyle = MiuixTheme.textStyles.footnote1,
                                            )
                                        }
                                    }
                                }

                                DetailActionMode.Queued -> Column {
                                    Text(
                                        text = stringResource(R.string.download_queued),
                                        style = MiuixTheme.textStyles.body2,
                                        color = colors.primary,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        TextButton(
                                            text = stringResource(R.string.common_cancel),
                                            onClick = { vm.cancelDownload(app.id) },
                                            textStyle = MiuixTheme.textStyles.footnote1,
                                        )
                                        AnimatedVisibility(
                                            visible = activeDownloads.any { it != app.id },
                                            enter = GlassMotion.expandEnter,
                                            exit = GlassMotion.expandExit,
                                        ) {
                                            TextButton(
                                                text = stringResource(R.string.cancel_download_queue),
                                                onClick = { vm.cancelAllDownloads() },
                                                textStyle = MiuixTheme.textStyles.footnote1,
                                            )
                                        }
                                    }
                                }

                                DetailActionMode.Installing -> Column {
                                    Text(
                                        text = stringResource(R.string.installing),
                                        style = MiuixTheme.textStyles.body2,
                                        color = colors.primary,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }

                                DetailActionMode.Actions -> Column {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        when (state.status) {
                                            UpdateStatus.UPDATE_AVAILABLE -> {
                                                Button(
                                                    onClick = { vm.downloadAndInstall(app.id) },
                                                    modifier = Modifier.weight(1f),
                                                    enabled = !noApkLink && !app.trackOnly,
                                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                                ) {
                                                    Text(
                                                        text = stringResource(
                                                            R.string.action_update_to,
                                                            app.latestVersion.orEmpty(),
                                                        ),
                                                        style = MiuixTheme.textStyles.button,
                                                        color = colors.onPrimary,
                                                    )
                                                }
                                            }

                                            UpdateStatus.NOT_INSTALLED -> {
                                                Button(
                                                    onClick = { vm.downloadAndInstall(app.id) },
                                                    modifier = Modifier.weight(1f),
                                                    enabled = !noApkLink && !app.trackOnly,
                                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                                ) {
                                                    Text(
                                                        text = if (app.latestVersion != null) {
                                                            stringResource(R.string.action_install_version, app.latestVersion)
                                                        } else {
                                                            stringResource(R.string.action_install)
                                                        },
                                                        style = MiuixTheme.textStyles.button,
                                                        color = if (!noApkLink) colors.onPrimary else colors.disabledOnPrimaryButton,
                                                    )
                                                }
                                            }

                                            UpdateStatus.UP_TO_DATE -> {
                                                Button(
                                                    onClick = { vm.openApp(app.packageName) },
                                                    modifier = Modifier.weight(1f),
                                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.action_open),
                                                        style = MiuixTheme.textStyles.button,
                                                        color = colors.onPrimary,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        TextButton(
                                            text = stringResource(
                                                if (checking) R.string.action_checking else R.string.action_check_now,
                                            ),
                                            onClick = { vm.refreshApp(app.id) },
                                            modifier = Modifier.weight(1f),
                                            enabled = !checking,
                                            textStyle = MiuixTheme.textStyles.body2,
                                        )
                                        if (installedVersion != null) {
                                            TextButton(
                                                text = stringResource(R.string.action_uninstall),
                                                onClick = { vm.uninstallApp(app.packageName) },
                                                modifier = Modifier.weight(1f),
                                                textStyle = MiuixTheme.textStyles.body2,
                                            )
                                        }
                                    }
                                    AnimatedVisibility(
                                        visible = noApkLink,
                                        enter = GlassMotion.expandEnter,
                                        exit = GlassMotion.expandExit,
                                    ) {
                                        Column {
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = stringResource(R.string.no_apk_hint),
                                                style = MiuixTheme.textStyles.footnote2,
                                                color = colors.onSurfaceVariantSummary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // -------------------------------------------------------- error
                // Items stay in the list with a stable key so show/hide animates
                // instead of popping; the last non-null value keeps content visible
                // while the exit transition is running.
                item(key = "error") {
                    val shownError = rememberLastNonNull(app.lastError)
                    AnimatedVisibility(
                        visible = app.lastError != null,
                        enter = GlassMotion.expandEnter,
                        exit = GlassMotion.expandExit,
                    ) {
                        if (shownError != null) {
                            CardSegment(
                                isFirst = true,
                                isLast = true,
                                color = colors.errorContainer,
                                contentColor = colors.onErrorContainer,
                                insidePadding = PaddingValues(16.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.error_check_failed_title),
                                    style = MiuixTheme.textStyles.title4,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = shownError,
                                    style = MiuixTheme.textStyles.body2,
                                )
                            }
                        }
                    }
                }

                // -------------------------------------------------- health
                val healthVisible = health != null && (health.activeReasons.isNotEmpty() || health.dismissed)
                item(key = "health_title") {
                    AnimatedVisibility(
                        visible = healthVisible,
                        enter = GlassMotion.expandEnter,
                        exit = GlassMotion.expandExit,
                    ) {
                        SmallTitle(text = stringResource(R.string.health_section_title))
                    }
                }
                item(key = "health") {
                    val shownHealth = rememberLastNonNull(health)
                    AnimatedVisibility(
                        visible = healthVisible,
                        enter = GlassMotion.expandEnter,
                        exit = GlassMotion.expandExit,
                    ) {
                        if (shownHealth != null) {
                            CardSegment(
                                isFirst = true,
                                isLast = true,
                                color = if (shownHealth.needsAttention) colors.errorContainer else colors.surfaceVariant,
                                contentColor = if (shownHealth.needsAttention) colors.onErrorContainer else colors.onSurface,
                                insidePadding = PaddingValues(16.dp),
                            ) {
                                if (shownHealth.dismissed) {
                                    Text(
                                        text = stringResource(R.string.health_msg_dismissed, app.latestVersion.orEmpty()),
                                        style = MiuixTheme.textStyles.body2,
                                    )
                                } else {
                                    shownHealth.reasons.forEach { reason ->
                                        Text(
                                            text = reasonText(reason, shownHealth),
                                            style = MiuixTheme.textStyles.body2,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                    }
                                    if (app.latestVersion != null) {
                                        Spacer(Modifier.height(8.dp))
                                        TextButton(
                                            text = stringResource(R.string.health_action_dismiss),
                                            onClick = { vm.dismissHealth(app.id) },
                                            textStyle = MiuixTheme.textStyles.body2,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ------------------------------------------------ release notes
                val notesVisible = !app.latestNotes.isNullOrBlank()
                item(key = "notes_title") {
                    AnimatedVisibility(
                        visible = notesVisible,
                        enter = GlassMotion.expandEnter,
                        exit = GlassMotion.expandExit,
                    ) {
                        SmallTitle(text = stringResource(R.string.section_release_notes))
                    }
                }
                item(key = "notes") {
                    val shownNotes = rememberLastNonNull(app.latestNotes?.takeIf { it.isNotBlank() })
                    var notesExpanded by remember(app.id) { mutableStateOf(false) }
                    var notesOverflow by remember(app.id, app.latestNotes) { mutableStateOf(false) }
                    AnimatedVisibility(
                        visible = notesVisible,
                        enter = GlassMotion.expandEnter,
                        exit = GlassMotion.expandExit,
                    ) {
                        if (shownNotes != null) {
                            CardSegment(
                                isFirst = true,
                                isLast = true,
                                insidePadding = PaddingValues(16.dp),
                            ) {
                                Column(modifier = Modifier.animateContentSize(GlassMotion.sizeChangeSpec)) {
                                    Text(
                                        text = shownNotes,
                                        style = MiuixTheme.textStyles.body2,
                                        color = colors.onSurface,
                                        maxLines = if (notesExpanded) Int.MAX_VALUE else 14,
                                        overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { layout ->
                                            if (!notesExpanded && layout.hasVisualOverflow) {
                                                notesOverflow = true
                                            }
                                        },
                                    )
                                    AnimatedVisibility(
                                        visible = notesOverflow || notesExpanded,
                                        enter = GlassMotion.expandEnter,
                                        exit = GlassMotion.expandExit,
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { notesExpanded = !notesExpanded }
                                                .padding(top = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.Center,
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    if (notesExpanded) R.string.action_collapse_less else R.string.action_expand_more,
                                                ),
                                                style = MiuixTheme.textStyles.footnote1,
                                                color = colors.primary,
                                            )
                                            Spacer(Modifier.width(2.dp))
                                            Icon(
                                                imageVector = if (notesExpanded) ExpandLessIcon else ExpandMoreIcon,
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                                tint = colors.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ------------------------------------------------------ options
                item(key = "options_title") {
                    SmallTitle(text = stringResource(R.string.section_options))
                }
                groupedCardItems(
                    keyPrefix = "detail_options",
                    items = listOf(
                        CardItem("prerelease") {
                            SwitchPreference(
                                title = stringResource(R.string.option_prerelease_title),
                                summary = stringResource(R.string.option_prerelease_summary),
                                checked = app.includePrereleases,
                                onCheckedChange = { vm.setIncludePrereleases(app.id, it) },
                            )
                        },
                        CardItem("pin") {
                            SwitchPreference(
                                title = stringResource(R.string.option_pin_title),
                                summary = stringResource(R.string.option_pin_summary),
                                checked = app.pinned,
                                onCheckedChange = { vm.togglePin(app.id) },
                            )
                        },
                        CardItem("track_only") {
                            SwitchPreference(
                                title = stringResource(R.string.track_only_title),
                                summary = stringResource(R.string.track_only_summary),
                                checked = app.trackOnly,
                                onCheckedChange = { vm.setTrackOnly(app.id, it) },
                            )
                        },
                        CardItem("on_demand") {
                            SwitchPreference(
                                title = stringResource(R.string.track_on_demand_title),
                                summary = stringResource(R.string.track_on_demand_summary),
                                checked = app.onDemandOnly,
                                onCheckedChange = { vm.setOnDemandOnly(app.id, it) },
                            )
                        },
                        CardItem("apk_invert") {
                            SwitchPreference(
                                title = stringResource(R.string.apk_filter_invert_title),
                                summary = stringResource(R.string.apk_filter_invert_summary),
                                checked = app.apkFilterInvert,
                                onCheckedChange = { vm.setApkFilterInvert(app.id, it) },
                            )
                        },
                        CardItem("apk_fallback") {
                            SwitchPreference(
                                title = stringResource(R.string.apk_fallback_older_title),
                                summary = stringResource(R.string.apk_fallback_older_summary),
                                checked = app.fallbackToOlderReleases,
                                onCheckedChange = { vm.setFallbackToOlderReleases(app.id, it) },
                            )
                        },
                        CardItem("health_dismiss") {
                            SwitchPreference(
                                title = stringResource(R.string.health_dismiss_title),
                                summary = stringResource(R.string.health_dismiss_summary),
                                checked = health?.dismissed == true,
                                onCheckedChange = {
                                    if (it) vm.dismissHealth(app.id) else vm.undismissHealth(app.id)
                                },
                                enabled = app.latestVersion != null,
                            )
                        },
                        CardItem("signature") {
                            ArrowPreference(
                                title = stringResource(R.string.signature_trusted_hashes),
                                summary = app.allowedSigningCertHashes ?: stringResource(R.string.none),
                                onClick = { showSignature = true },
                            )
                        },
                        CardItem("change_icon") {
                            ArrowPreference(
                                title = stringResource(R.string.action_change_icon),
                                summary = stringResource(R.string.action_change_icon_summary),
                                onClick = { iconPicker.launch("image/*") },
                            )
                        },
                        CardItem("reset_icon") {
                            ArrowPreference(
                                title = stringResource(R.string.action_reset_icon),
                                summary = stringResource(R.string.action_reset_icon_summary),
                                onClick = { vm.resetCustomIcon(app) },
                                enabled = hasCustomIcon,
                            )
                        },
                        CardItem("edit") {
                            ArrowPreference(
                                title = stringResource(R.string.option_edit_title),
                                summary = stringResource(
                                    R.string.option_edit_summary,
                                    app.versionRegex ?: stringResource(R.string.none),
                                    app.apkFilterRegex ?: stringResource(R.string.none),
                                ),
                                onClick = { editSession += 1; showEdit = true },
                            )
                        },
                        CardItem("skip") {
                            ArrowPreference(
                                title = stringResource(R.string.option_skip_title),
                                summary = app.skipVersion?.let {
                                    stringResource(R.string.option_skip_summary_skipped, it)
                                } ?: stringResource(R.string.option_skip_summary),
                                onClick = { vm.skipVersion(app.id) },
                                enabled = app.latestVersion != null,
                            )
                        },
                    ),
                )

                // ------------------------------------------------------- source
                item(key = "source_title") {
                    SmallTitle(text = stringResource(R.string.section_source))
                }
                groupedCardItems(
                    keyPrefix = "detail_source",
                    items = listOf(
                        CardItem("info") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                Text(
                                    text = app.sourceType.localizedLabel(),
                                    style = MiuixTheme.textStyles.body1,
                                    color = colors.onSurface,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = app.url,
                                    style = MiuixTheme.textStyles.footnote2,
                                    color = colors.onSurfaceVariantSummary,
                                )
                            }
                        },
                        CardItem("browser") {
                            ArrowPreference(
                                title = stringResource(R.string.source_open_browser_title),
                                summary = stringResource(R.string.source_open_browser_summary),
                                onClick = { vm.openUrl(app.url) },
                            )
                        },
                        CardItem("copy") {
                            ArrowPreference(
                                title = stringResource(R.string.source_copy_apk_title),
                                summary = app.latestApkUrl ?: stringResource(R.string.source_copy_apk_summary_none),
                                enabled = !noApkLink,
                                onClick = { app.latestApkUrl?.let { vm.copyApkLink(it) } },
                            )
                        },
                    ),
                )

                // ------------------------------------------------------- delete
                item(key = "delete") {
                    CardSegment(
                        isFirst = true,
                        isLast = true,
                        color = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.action_remove_app),
                            style = MiuixTheme.textStyles.button,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showDelete = true }
                                .padding(vertical = 16.dp),
                        )
                    }
                }
            }
        }

        // ------------------------------------------------------------ dialogs
        GlassDialog(
            show = showSignature,
            backdrop = LocalPageBackdrop.current,
            title = stringResource(R.string.signature_reset_title),
            summary = stringResource(R.string.signature_reset_summary),
            onDismissRequest = { showSignature = false },
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = app.allowedSigningCertHashes ?: stringResource(R.string.none),
                    style = MiuixTheme.textStyles.body2,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GlassDialogTextButton(
                        text = stringResource(R.string.common_cancel),
                        enabled = showSignature,
                        onClick = { showSignature = false },
                        modifier = Modifier.weight(1f),
                    )
                    GlassDialogTextButton(
                        text = stringResource(R.string.common_remove),
                        enabled = showSignature,
                        onClick = {
                            vm.setAllowedSigningCertHashes(app.id, null)
                            showSignature = false
                        },
                        modifier = Modifier.weight(1f),
                        role = GlassDialogButtonRole.Destructive,
                    )
                }
            }
        }
        GlassDialog(
            show = showEdit,
            backdrop = LocalPageBackdrop.current,
            title = stringResource(R.string.edit_dialog_title),
            onDismissRequest = { showEdit = false },
        ) {
            EditOptionsDialog(
                app = app,
                resetKey = editSession,
                active = showEdit,
                globalMinAgeDays = settings.minUpdateAgeDays,
                onDismiss = { showEdit = false },
                onSave = { name, versionRegex, apkFilterRegex, includePrereleases, versionSource,
                    installedVersionMatch, minUpdateAgeDays, apkFilterInvert, fallbackToOlderReleases,
                    trackOnly, onDemandOnly ->
                    vm.updateOptions(
                        id = app.id,
                        name = name,
                        versionRegex = versionRegex,
                        apkFilterRegex = apkFilterRegex,
                        includePrereleases = includePrereleases,
                        versionSource = versionSource,
                        installedVersionMatch = installedVersionMatch,
                        minUpdateAgeDays = minUpdateAgeDays,
                        apkFilterInvert = apkFilterInvert,
                        fallbackToOlderReleases = fallbackToOlderReleases,
                        trackOnly = trackOnly,
                        onDemandOnly = onDemandOnly,
                    )
                    showEdit = false
                },
            )
        }

        GlassDialog(
            show = showDelete,
            backdrop = LocalPageBackdrop.current,
            title = stringResource(R.string.delete_dialog_title, app.name),
            summary = stringResource(R.string.delete_dialog_summary),
            onDismissRequest = { showDelete = false },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassDialogTextButton(
                    text = stringResource(R.string.common_cancel),
                    enabled = showDelete,
                    onClick = { showDelete = false },
                    modifier = Modifier.weight(1f),
                )
                GlassDialogTextButton(
                    text = stringResource(R.string.common_remove),
                    enabled = showDelete,
                    onClick = {
                        showDelete = false
                        vm.deleteApp(app.id)
                    },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Destructive,
                )
            }
        }
    }
}

@Composable
private fun EditOptionsDialog(
    app: TrackedApp,
    resetKey: Any?,
    active: Boolean,
    globalMinAgeDays: Int,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        versionRegex: String,
        apkFilterRegex: String,
        includePrereleases: Boolean,
        versionSource: String?,
        installedVersionMatch: String?,
        minUpdateAgeDays: Int?,
        apkFilterInvert: Boolean,
        fallbackToOlderReleases: Boolean,
        trackOnly: Boolean,
        onDemandOnly: Boolean,
    ) -> Unit,
) {
    key(resetKey) {
        val nameState = rememberTextFieldState(app.name)
        val versionState = rememberTextFieldState(app.versionRegex.orEmpty())
        val apkFilterState = rememberTextFieldState(app.apkFilterRegex.orEmpty())
        val minAgeState = rememberTextFieldState(app.minUpdateAgeDays?.toString().orEmpty())
        var includePre by remember { mutableStateOf(app.includePrereleases) }
        var versionSourceIndex by remember {
            mutableStateOf(VersionSource.entries.indexOfFirst { it.id == app.versionSource }.coerceAtLeast(0))
        }
        var installedMatchIndex by remember {
            mutableStateOf(InstalledVersionMatch.entries.indexOfFirst { it.id == app.installedVersionMatch }.coerceAtLeast(0))
        }
        var apkInvert by remember { mutableStateOf(app.apkFilterInvert) }
        var fallbackOlder by remember { mutableStateOf(app.fallbackToOlderReleases) }
        var trackOnly by remember { mutableStateOf(app.trackOnly) }
        var onDemandOnly by remember { mutableStateOf(app.onDemandOnly) }
        val versionSourceLabels = listOf(
            stringResource(R.string.version_source_source),
            stringResource(R.string.version_source_release_title),
            stringResource(R.string.version_source_release_date),
            stringResource(R.string.version_source_apk),
            stringResource(R.string.version_source_pseudo),
        )
        val installedMatchLabels = listOf(
            stringResource(R.string.version_match_version_name),
            stringResource(R.string.version_match_version_code),
            stringResource(R.string.version_match_off),
        )

        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 480.dp)
                .overScrollVertical()
                .verticalScroll(rememberScrollState(), overscrollEffect = null),
        ) {
            GlassTextField(
                state = nameState,
                readOnly = !active,
                label = stringResource(R.string.field_display_name),
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
            )
            Spacer(Modifier.height(10.dp))
            GlassTextField(
                state = versionState,
                readOnly = !active,
                label = stringResource(R.string.field_version_regex),
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
            )
            Spacer(Modifier.height(10.dp))
            GlassTextField(
                state = apkFilterState,
                readOnly = !active,
                label = stringResource(R.string.field_apk_filter),
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
            )
            Spacer(Modifier.height(10.dp))
            SwitchPreference(
                title = stringResource(R.string.option_prerelease_title),
                checked = includePre,
                onCheckedChange = { includePre = it },
            )
            Spacer(Modifier.height(10.dp))
            GlassDropdownPreference(
                title = stringResource(R.string.version_source_title),
                summary = stringResource(R.string.version_source_summary),
                items = versionSourceLabels,
                selectedIndex = versionSourceIndex,
                onSelectedIndexChange = { versionSourceIndex = it },
                backdrop = LocalPageBackdrop.current,
            )
            Spacer(Modifier.height(10.dp))
            GlassDropdownPreference(
                title = stringResource(R.string.version_match_title),
                summary = stringResource(R.string.version_match_summary),
                items = installedMatchLabels,
                selectedIndex = installedMatchIndex,
                onSelectedIndexChange = { installedMatchIndex = it },
                backdrop = LocalPageBackdrop.current,
            )
            Spacer(Modifier.height(10.dp))
            GlassTextField(
                state = minAgeState,
                readOnly = !active,
                label = stringResource(R.string.age_option_title),
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
            )
            Text(
                text = stringResource(R.string.age_option_follow_global, globalMinAgeDays),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(10.dp))
            SwitchPreference(
                title = stringResource(R.string.apk_filter_invert_title),
                summary = stringResource(R.string.apk_filter_invert_summary),
                checked = apkInvert,
                onCheckedChange = { apkInvert = it },
            )
            SwitchPreference(
                title = stringResource(R.string.apk_fallback_older_title),
                summary = stringResource(R.string.apk_fallback_older_summary),
                checked = fallbackOlder,
                onCheckedChange = { fallbackOlder = it },
            )
            SwitchPreference(
                title = stringResource(R.string.track_only_title),
                summary = stringResource(R.string.track_only_summary),
                checked = trackOnly,
                onCheckedChange = { trackOnly = it },
            )
            SwitchPreference(
                title = stringResource(R.string.track_on_demand_title),
                summary = stringResource(R.string.track_on_demand_summary),
                checked = onDemandOnly,
                onCheckedChange = { onDemandOnly = it },
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassDialogTextButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = onDismiss,
                    enabled = active,
                    modifier = Modifier.weight(1f),
                )
                GlassDialogTextButton(
                    text = stringResource(R.string.common_save),
                    enabled = active,
                    onClick = {
                        onSave(
                            nameState.text.toString(),
                            versionState.text.toString(),
                            apkFilterState.text.toString(),
                            includePre,
                            VersionSource.entries.getOrNull(versionSourceIndex)?.id,
                            InstalledVersionMatch.entries.getOrNull(installedMatchIndex)?.id,
                            minAgeState.text.toString().trim().toIntOrNull()?.coerceAtLeast(0),
                            apkInvert,
                            fallbackOlder,
                            trackOnly,
                            onDemandOnly,
                        )
                    },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Primary,
                )
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = colors.onSurfaceVariantSummary,
            modifier = Modifier.width(128.dp),
        )
        Text(
            text = value,
            style = MiuixTheme.textStyles.body2,
            color = colors.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

@Composable
private fun healthBadge(reason: HealthReason): String = when (reason) {
    HealthReason.FAILED_CHECKS, HealthReason.ARCHIVED, HealthReason.FILTERED_RELEASES,
    HealthReason.MISSING_CERT_HASH -> stringResource(R.string.health_badge_failing)
    HealthReason.STALE_VERSION -> stringResource(R.string.health_badge_stale)
    HealthReason.STALE_RELEASE -> stringResource(R.string.health_badge_stale)
}

@Composable
private fun reasonText(reason: HealthReason, health: UpdateHealthReport): String = when (reason) {
    HealthReason.FAILED_CHECKS -> stringResource(
        R.string.health_reason_failures,
        health.consecutiveFailedChecks.coerceAtLeast(1),
    )
    HealthReason.ARCHIVED -> stringResource(R.string.health_reason_archived)
    HealthReason.FILTERED_RELEASES -> stringResource(R.string.health_reason_filtered_releases)
    HealthReason.MISSING_CERT_HASH -> stringResource(R.string.health_reason_missing_cert_hash)
    HealthReason.STALE_VERSION -> if (health.noSuccessfulCheck) {
        stringResource(R.string.health_reason_no_success)
    } else {
        stringResource(R.string.health_reason_stale_days, health.daysSinceVersionChange ?: 0)
    }
    HealthReason.STALE_RELEASE -> stringResource(R.string.health_reason_stale_days, health.daysSinceRelease ?: 0)
}

private enum class DetailActionMode { Downloading, Queued, Installing, Actions }

private val ExpandMoreIcon by lazy { MiuixIcons.Symbol.ExpandMore.toImageVector(defaultSize = 20.dp) }
private val ExpandLessIcon by lazy { MiuixIcons.Symbol.ExpandLess.toImageVector(defaultSize = 20.dp) }
